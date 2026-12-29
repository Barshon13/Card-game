package com.barshon.dak.network

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline Bluetooth / Nearby transport (Google Nearby Connections,
 * `Strategy.P2P_STAR`). Hardening (audit P1-7/P1-8, platform P1-25/26):
 * - The Nearby client is created lazily and guarded: a device with broken
 *   or missing Play services can still launch and play solo/online; only
 *   Bluetooth entry points report the failure.
 * - As host, a connection is NOT auto-accepted: [onConnectionApprovalRequested]
 *   surfaces the guest name + Nearby authentication digits and the host
 *   must approve (30s timeout = reject). As guest we initiated the
 *   connection by tapping the host, so that side accepts immediately.
 * - Radio pre-flight gives specific Bluetooth-off / Location-off errors,
 *   discovery times out instead of scanning forever, and the host can
 *   re-advertise mid-match so a disconnected guest can rejoin its seat.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyBluetoothManager(
    context: Context,
    private val onHostFound: (endpointId: String, hostName: String) -> Unit,
    private val onHostLost: (endpointId: String) -> Unit = {},
    private val onPeerConnected: (endpointId: String, peerName: String) -> Unit,
    private val onPeerDisconnected: (endpointId: String) -> Unit = {},
    private val onPacketReceived: (endpointId: String, json: String) -> Unit,
    private val onLatencyMeasured: (endpointId: String, rttMs: Int) -> Unit = { _, _ -> },
    private val onConnectionApprovalRequested: (
        endpointId: String,
        peerName: String,
        authenticationDigits: String,
    ) -> Unit = { _, _, _ -> },
    private val onAuthenticationDigits: (peerName: String, digits: String) -> Unit = { _, _ -> },
    private val onDiscoveryTimeout: () -> Unit = {},
    /**
     * Host mid-match rejoin: true when this endpoint name belongs to a
     * disconnected seat holder, so the connection is accepted without
     * waiting for a manual approval tap (the reclaim token still gates
     * the seat itself). Without this, a rejoining guest hit the 30s
     * approval timeout while the host was playing and was disconnected
     * again and again.
     */
    private val shouldAutoApproveRejoin: (peerName: String) -> Boolean = { false },
    private val onError: (String) -> Unit,
) {
    companion object {
        const val SERVICE_ID = "com.barshon.dak"
        const val MAX_HOST_PEERS = 3
        const val DISCOVERY_TIMEOUT_MS = 60_000L
        const val APPROVAL_TIMEOUT_MS = 30_000L

        /** Silence (no PONG/packet) after which a connected endpoint is
         * treated as stalled and dropped so rejoin can start. PING runs
         * every 2s, so 20s is ~10 missed round-trips. */
        const val ENDPOINT_STALL_MS = 20_000L

        /**
         * Runtime permissions actually needed per Android version.
         * Android 13+: BLUETOOTH_* (neverForLocation) + NEARBY_WIFI_DEVICES
         * (neverForLocation) — no location permission at all; Dak never
         * uses GPS. Android 12: BLUETOOTH_* + FINE (Nearby Wi-Fi discovery
         * still required it). Android 11-: FINE only.
         */
        fun requiredPermissions(): Array<String> {
            return when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.NEARBY_WIFI_DEVICES,
                )
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
                else -> arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            }
        }
    }

    private val appContext = context.applicationContext

    // Lazy + guarded (P1-25): constructing this manager (ViewModel init)
    // must never touch Play services, so solo launch cannot crash on a
    // device where Nearby is unavailable.
    private val clientOrNull: ConnectionsClient? by lazy {
        runCatching { Nearby.getConnectionsClient(appContext) }.getOrNull()
    }

    private fun client(): ConnectionsClient? {
        val c = clientOrNull
        if (c == null) {
            onError("Bluetooth Nearby is unavailable on this device (Google Play services missing or disabled). Online and Solo modes still work.")
        }
        return c
    }

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // Serial receive (M10): payloads must reach the ViewModel in arrival
    // order — on the multi-thread bgScope a PlayCard n+1 could be handled
    // before n and the seq gate then dropped the earlier move. PING/PONG
    // stay synchronous in the callback so RTT never queues behind game
    // packets.
    private val receiveDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val receiveScope = CoroutineScope(SupervisorJob() + receiveDispatcher)
    private val sendDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val sendScope = CoroutineScope(SupervisorJob() + sendDispatcher)
    private val connectedEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val pendingEndpointNames = ConcurrentHashMap<String, String>()
    private val pendingApprovals = ConcurrentHashMap<String, Job>()
    private val endpointSendChannels = ConcurrentHashMap<String, Channel<ByteArray>>()
    private val endpointLastSeenElapsedMs = ConcurrentHashMap<String, Long>()
    @Volatile private var isHostRole: Boolean = false
    // Guest: the ONLY endpoint we tapped (connectToHost). Any other
    // initiator is rejected, never auto-accepted (a nearby stranger
    // could otherwise connect to a discovering guest and inject packets).
    @Volatile private var expectedGuestEndpointId: String? = null
    @Volatile private var hostAdvertisedName: String = ""
    @Volatile private var isAdvertising: Boolean = false
    private var pingLoopJob: Job? = null
    private var discoveryTimeoutJob: Job? = null
    private var readvertiseJob: Job? = null

    /** Specific, actionable radio errors instead of a generic failure. */
    private fun radioPreflightError(): String? {
        val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = runCatching { bluetoothManager?.adapter }.getOrNull()
        if (adapter == null) return "This device has no Bluetooth adapter, so Offline Nearby play is unavailable."
        val btOn = runCatching { adapter.isEnabled }.getOrDefault(false)
        if (!btOn) return "Bluetooth is OFF. Turn Bluetooth on, then try again."
        // Location services gate Nearby discovery only where a location
        // permission is still part of the flow (Android 12 and below).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val locationOn = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    locationManager?.isLocationEnabled == true
                } else {
                    locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                        locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
                }
            }.getOrDefault(true)
            if (!locationOn) {
                return "Location is OFF. Android ${Build.VERSION.RELEASE} requires Location ON for Nearby Bluetooth discovery (Dak does not use your GPS position). Turn Location on, then try again."
            }
        }
        return null
    }

    private fun ensureEndpointSendChannel(endpointId: String): Channel<ByteArray> {
        return endpointSendChannels.computeIfAbsent(endpointId) { ep ->
            // Bounded queue (M9 BT part): UNLIMITED retained every
            // broadcast for a slow/dead peer until the stall watchdog
            // fired. DROP_OLDEST keeps memory bounded and favours the
            // freshest state; a dropped intermediate is healed by the
            // next public checkpoint / private-hand resync.
            Channel<ByteArray>(
                capacity = BluetoothProtocol.SEND_QUEUE_CAPACITY,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            ).also { channel ->
                sendScope.launch {
                    for (bytes in channel) {
                        if (ep !in connectedEndpoints) continue
                        runCatching {
                            clientOrNull?.sendPayload(ep, Payload.fromBytes(bytes))
                                ?.addOnFailureListener { err ->
                                    android.util.Log.w(
                                        "DakNearby",
                                        "sendPayload failed (${bytes.size}B): ${err.message}",
                                    )
                                }
                        }
                    }
                }
            }
        }
    }

    private fun closeEndpointSendChannel(endpointId: String) {
        endpointSendChannels.remove(endpointId)?.close()
    }

    private fun enqueuePayloadBytes(endpointId: String, bytes: ByteArray) {
        if (endpointId !in connectedEndpoints) return
        ensureEndpointSendChannel(endpointId).trySend(bytes)
    }

    /**
     * Control packets (PING/PONG) bypass the per-endpoint FIFO queue.
     * Queued behind game-state payloads, a PONG waited for every unsent
     * broadcast ahead of it, so the measured RTT included our own send
     * backlog — guests looked permanently slow while the host (whose
     * queue drains into multiple endpoints) looked fine.
     */
    private fun sendControlBytes(endpointId: String, bytes: ByteArray) {
        if (endpointId !in connectedEndpoints) return
        runCatching { clientOrNull?.sendPayload(endpointId, Payload.fromBytes(bytes)) }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            // Mismatched/unknown sender: only connected (host-approved or
            // tapped-host) endpoints may deliver payloads.
            if (endpointId !in connectedEndpoints) return
            if (payload.type != Payload.Type.BYTES) return
            val bytes = payload.asBytes() ?: return
            endpointLastSeenElapsedMs[endpointId] = SystemClock.elapsedRealtime()
            // PING/PONG synchronous (M10): answered inline, never queued
            // behind game packets on the serial receive dispatcher.
            val text = String(bytes, Charsets.UTF_8)
            if (text.contains("\"type\":\"PING\"")) {
                val ts = runCatching { JSONObject(text).optLong("ts", 0L) }.getOrDefault(0L)
                if (ts > 0L) {
                    sendControlBytes(endpointId, "{\"type\":\"PONG\",\"ts\":$ts}".toByteArray(Charsets.UTF_8))
                }
                return
            }
            if (text.contains("\"type\":\"PONG\"")) {
                val ts = runCatching { JSONObject(text).optLong("ts", 0L) }.getOrDefault(0L)
                if (ts > 0L) {
                    val rtt = PingMath.rttMs(ts, SystemClock.elapsedRealtime())
                    onLatencyMeasured(endpointId, rtt)
                }
                return
            }
            receiveScope.launch {
                onPacketReceived(endpointId, text)
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private fun acceptEndpoint(endpointId: String) {
        clientOrNull?.acceptConnection(endpointId, payloadCallback)
            ?.addOnFailureListener {
                android.util.Log.w("DakNearby", "accept failed: ${it.message}")
                onError("Failed to accept the nearby connection — please try again.")
            }
    }

    /** Host decision for a pending guest (see [onConnectionApprovalRequested]). */
    fun respondToConnectionApproval(endpointId: String, approved: Boolean) {
        // Strict: only an endpoint actually awaiting approval can be
        // accepted through here; anything else is rejected outright.
        val approvalJob = pendingApprovals.remove(endpointId)
        if (approvalJob == null) {
            pendingEndpointNames.remove(endpointId)
            runCatching { clientOrNull?.rejectConnection(endpointId) }
            return
        }
        approvalJob.cancel()
        if (approved) {
            acceptEndpoint(endpointId)
        } else {
            pendingEndpointNames.remove(endpointId)
            runCatching { clientOrNull?.rejectConnection(endpointId) }
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            if (isHostRole && connectedEndpoints.size + pendingApprovals.size >= MAX_HOST_PEERS) {
                // Evict a stale endpoint (silent > stall window) instead
                // of rejecting the rejoining guest who needs its slot.
                val nowMs = SystemClock.elapsedRealtime()
                val stale = connectedEndpoints.firstOrNull { ep ->
                    BluetoothProtocol.isEndpointStalled(
                        endpointLastSeenElapsedMs[ep] ?: 0L, nowMs, ENDPOINT_STALL_MS,
                    )
                }
                if (stale != null) {
                    runCatching { clientOrNull?.disconnectFromEndpoint(stale) }
                    handleEndpointGone(stale)
                } else {
                    runCatching { clientOrNull?.rejectConnection(endpointId) }
                    return
                }
            }
            pendingEndpointNames[endpointId] = info.endpointName
            if (isHostRole && shouldAutoApproveRejoin(info.endpointName)) {
                acceptEndpoint(endpointId)
            } else if (isHostRole) {
                // No auto-accept (P1-7): the host sees who is asking plus
                // the Nearby authentication digits (the guest sees the
                // same digits) and must approve. Silence = reject.
                pendingApprovals[endpointId] = bgScope.launch {
                    delay(APPROVAL_TIMEOUT_MS)
                    if (pendingApprovals.remove(endpointId) != null) {
                        pendingEndpointNames.remove(endpointId)
                        runCatching { clientOrNull?.rejectConnection(endpointId) }
                        onError("Connection request from ${info.endpointName} timed out and was rejected.")
                    }
                }
                onConnectionApprovalRequested(
                    endpointId,
                    info.endpointName,
                    runCatching { info.authenticationDigits }.getOrDefault(""),
                )
            } else if (endpointId != expectedGuestEndpointId) {
                // Guest side, but NOT the host we tapped: reject the
                // mismatched initiator instead of auto-accepting it.
                pendingEndpointNames.remove(endpointId)
                runCatching { clientOrNull?.rejectConnection(endpointId) }
                android.util.Log.w("DakNearby", "Rejected unexpected initiator $endpointId")
            } else {
                // Guest side: we tapped this host ourselves. Surface the
                // authentication digits so the player can confirm they
                // match the digits on the host's approval prompt.
                onAuthenticationDigits(
                    info.endpointName,
                    runCatching { info.authenticationDigits }.getOrDefault(""),
                )
                acceptEndpoint(endpointId)
            }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            pendingApprovals.remove(endpointId)?.cancel()
            val expected = expectedGuestEndpointId
            if (!isHostRole && expected != null && endpointId == expected) {
                expectedGuestEndpointId = null
            }
            if (result.status.isSuccess &&
                ((!isHostRole && endpointId != expected) ||
                    (isHostRole && !pendingEndpointNames.containsKey(endpointId)))
            ) {
                // Success for an endpoint we never tapped (guest) or never
                // approved/auto-approved (host): drop it, do not register.
                pendingEndpointNames.remove(endpointId)
                runCatching { clientOrNull?.disconnectFromEndpoint(endpointId) }
                return
            }
            if (!result.status.isSuccess &&
                ((!isHostRole && endpointId != expected) ||
                    (isHostRole && !pendingEndpointNames.containsKey(endpointId)))
            ) {
                // Rejected mismatched/unknown endpoint: no user error.
                pendingEndpointNames.remove(endpointId)
                return
            }
            if (result.status.isSuccess) {
                connectedEndpoints.add(endpointId)
                endpointLastSeenElapsedMs[endpointId] = SystemClock.elapsedRealtime()
                ensureEndpointSendChannel(endpointId)
                if (!isHostRole) {
                    discoveryTimeoutJob?.cancel()
                    runCatching { clientOrNull?.stopDiscovery() }
                }
                val peerName = pendingEndpointNames[endpointId] ?: "Friend"
                ensurePingLoopStarted()
                onPeerConnected(endpointId, peerName)
            } else {
                pendingEndpointNames.remove(endpointId)
                onError("Connection rejected or failed")
            }
        }

        override fun onDisconnected(endpointId: String) {
            handleEndpointGone(endpointId)
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            onHostFound(endpointId, info.endpointName)
        }

        override fun onEndpointLost(endpointId: String) {
            onHostLost(endpointId)
        }
    }

    private fun beginAdvertising(hostName: String, onStarted: () -> Unit) {
        if (isAdvertising) { onStarted(); return }
        val c = client() ?: return
        val options = AdvertisingOptions.Builder()
            .setStrategy(Strategy.P2P_STAR)
            .build()
        c.startAdvertising(
            hostName.ifBlank { "DAK Host" },
            SERVICE_ID,
            connectionLifecycleCallback,
            options,
        ).addOnSuccessListener {
            isAdvertising = true
            onStarted()
        }.addOnFailureListener { err ->
            // ALREADY_ADVERTISING means the host IS discoverable; the
            // old code flipped isAdvertising=false and the rejoin
            // retry loop then fought a live advertisement forever.
            if (err.message?.contains("ALREADY_ADVERTISING", true) == true ||
                err.message?.contains("8001") == true
            ) {
                isAdvertising = true
                onStarted()
                return@addOnFailureListener
            }
            isAdvertising = false
            android.util.Log.w("DakNearby", "advertising failed: ${err.message}")
            onError("Bluetooth / Nearby advertising failed — check Bluetooth and try again.")
        }
    }

    /** HOST: start advertising a fresh lobby table. */
    fun startHosting(hostName: String, onStarted: () -> Unit = {}) {
        radioPreflightError()?.let { onError(it); return }
        stopAll()
        isHostRole = true
        hostAdvertisedName = hostName.ifBlank { "DAK Host" }
        beginAdvertising(hostAdvertisedName, onStarted)
    }

    /**
     * HOST mid-match: re-advertise after a guest disconnect WITHOUT
     * dropping the guests still connected, so the disconnected guest can
     * rediscover this table and reclaim its seat with its token (P1-8).
     */
    fun resumeAdvertisingForRejoin() {
        if (!isHostRole) return
        // Retry through the seat-hold grace window: one failed/stale
        // startAdvertising previously left the host undiscoverable
        // forever and rejoin always timed out.
        if (readvertiseJob?.isActive == true) return
        readvertiseJob = bgScope.launch {
            repeat(12) {
                if (!isHostRole) return@launch
                if (!isAdvertising && radioPreflightError() == null) {
                    beginAdvertising(hostAdvertisedName) {}
                }
                delay(10_000L)
            }
        }
    }

    /** CLIENT: discover nearby hosts (60s timeout, then stop + report). */
    fun startDiscovery(onStarted: () -> Unit = {}) {
        radioPreflightError()?.let { onError(it); return }
        stopAll()
        beginDiscovery(onStarted)
    }

    /**
     * CLIENT mid-match rejoin: discover again WITHOUT tearing down match
     * state (the caller keeps the table; [stopAll] is not called).
     */
    fun startDiscoveryForRejoin(onStarted: () -> Unit = {}) {
        radioPreflightError()?.let { onError(it); return }
        isHostRole = false
        beginDiscovery(onStarted)
    }

    private fun beginDiscovery(onStarted: () -> Unit) {
        val c = client() ?: return
        isHostRole = false
        val options = DiscoveryOptions.Builder()
            .setStrategy(Strategy.P2P_STAR)
            .build()
        c.startDiscovery(
            SERVICE_ID,
            endpointDiscoveryCallback,
            options,
        ).addOnSuccessListener {
            discoveryTimeoutJob?.cancel()
            discoveryTimeoutJob = bgScope.launch {
                delay(DISCOVERY_TIMEOUT_MS)
                runCatching { clientOrNull?.stopDiscovery() }
                onDiscoveryTimeout()
            }
            onStarted()
        }.addOnFailureListener {
            android.util.Log.w("DakNearby", "scan failed: ${it.message}")
            onError("Bluetooth / Nearby scan failed — check Bluetooth and try again.")
        }
    }

    /** CLIENT: request connection to a discovered host endpoint. */
    fun connectToHost(playerName: String, endpointId: String) {
        val c = client() ?: return
        isHostRole = false
        // Record the tapped endpoint BEFORE requesting: onConnectionInitiated
        // auto-accepts this endpointId and no other.
        expectedGuestEndpointId = endpointId
        // ROOT CAUSE (v54 field report): requestConnection while discovery
        // is still running fails immediately on many devices
        // (STATUS_ALREADY_DISCOVERING / radio busy) — guest saw
        // "Connect request failed" although the host was found.
        // Stop discovery first, then request; retry twice for the
        // radio handover instead of giving up on the first failure.
        discoveryTimeoutJob?.cancel()
        runCatching { c.stopDiscovery() }
        requestConnectionWithRetry(c, playerName, endpointId, attempt = 0)
    }

    private fun requestConnectionWithRetry(
        c: ConnectionsClient, playerName: String, endpointId: String, attempt: Int,
    ) {
        if (expectedGuestEndpointId != endpointId) return
        c.requestConnection(
            playerName.ifBlank { "Friend" },
            endpointId,
            connectionLifecycleCallback,
        ).addOnFailureListener { err ->
            android.util.Log.w("DakNearby", "connect attempt $attempt failed: ${err.message}")
            if (expectedGuestEndpointId != endpointId) return@addOnFailureListener
            if (attempt < 2) {
                bgScope.launch {
                    delay(700L * (attempt + 1))
                    requestConnectionWithRetry(c, playerName, endpointId, attempt + 1)
                }
            } else {
                expectedGuestEndpointId = null
                onError("Connect request failed — stay close to the host and try again.")
            }
        }
    }

    /** Stops advertising & discovery (match start / all seats filled). */
    fun stopLobbyDiscoveryAndAdvertising() {
        isAdvertising = false
        discoveryTimeoutJob?.cancel()
        runCatching { clientOrNull?.stopAdvertising() }
        runCatching { clientOrNull?.stopDiscovery() }
    }

    fun sendJsonTo(endpointId: String, json: String) {
        if (endpointId !in connectedEndpoints) return
        val bytes = json.toByteArray(Charsets.UTF_8)
        // Oversized guard (M10): Nearby BYTES caps at 32,768B; an
        // oversized payload previously failed inside sendPayload as a
        // log line only and guests froze. Drop it here, loudly in the
        // log — callers that can shrink (lobby sync avatars) already do.
        if (!BluetoothProtocol.payloadFitsNearby(bytes.size)) {
            android.util.Log.w(
                "DakNearby",
                "sendJsonTo dropped oversized payload (${bytes.size}B > Nearby cap)",
            )
            return
        }
        enqueuePayloadBytes(endpointId, bytes)
    }

    val connectedCount: Int
        get() = connectedEndpoints.size

    fun broadcastJson(json: String) {
        if (connectedEndpoints.isEmpty()) return
        val bytes = json.toByteArray(Charsets.UTF_8)
        if (!BluetoothProtocol.payloadFitsNearby(bytes.size)) {
            android.util.Log.w(
                "DakNearby",
                "broadcastJson dropped oversized payload (${bytes.size}B > Nearby cap)",
            )
            return
        }
        connectedEndpoints.forEach { ep ->
            enqueuePayloadBytes(ep, bytes)
        }
    }

    /**
     * One cleanup path for a gone endpoint, whether Nearby reported it
     * or our stall watchdog declared it. Guarded so a late Nearby
     * onDisconnected after a watchdog drop cannot notify twice.
     */
    private fun handleEndpointGone(endpointId: String) {
        if (expectedGuestEndpointId == endpointId) expectedGuestEndpointId = null
        val wasConnected = connectedEndpoints.remove(endpointId)
        pendingEndpointNames.remove(endpointId)
        pendingApprovals.remove(endpointId)?.cancel()
        endpointLastSeenElapsedMs.remove(endpointId)
        closeEndpointSendChannel(endpointId)
        if (wasConnected) onPeerDisconnected(endpointId)
    }

    private fun ensurePingLoopStarted() {
        if (pingLoopJob?.isActive == true) return
        pingLoopJob = bgScope.launch {
            while (isActive) {
                delay(2_000L)
                if (connectedEndpoints.isNotEmpty()) {
                    val now = SystemClock.elapsedRealtime()
                    // Stall watchdog: a silently-dead endpoint (radio
                    // switch, app frozen, out of range without a clean
                    // disconnect) otherwise stays "connected" forever —
                    // the guest's match froze and no rejoin was offered.
                    // Dropping it here runs the normal disconnect path:
                    // host re-advertises + holds the seat, guest gets
                    // the Reconnect option.
                    connectedEndpoints.toList().forEach { ep ->
                        val lastSeen = endpointLastSeenElapsedMs[ep] ?: now
                        if (BluetoothProtocol.isEndpointStalled(lastSeen, now, ENDPOINT_STALL_MS)) {
                            runCatching { clientOrNull?.disconnectFromEndpoint(ep) }
                            handleEndpointGone(ep)
                        }
                    }
                    val bytes = "{\"type\":\"PING\",\"ts\":${SystemClock.elapsedRealtime()}}".toByteArray(Charsets.UTF_8)
                    connectedEndpoints.forEach { ep ->
                        sendControlBytes(ep, bytes)
                    }
                }
            }
        }
    }

    fun disconnectEndpoint(endpointId: String) {
        if (expectedGuestEndpointId == endpointId) expectedGuestEndpointId = null
        connectedEndpoints.remove(endpointId)
        pendingEndpointNames.remove(endpointId)
        pendingApprovals.remove(endpointId)?.cancel()
        endpointLastSeenElapsedMs.remove(endpointId)
        closeEndpointSendChannel(endpointId)
        runCatching { clientOrNull?.disconnectFromEndpoint(endpointId) }
    }

    fun stopAll() {
        readvertiseJob?.cancel()
        readvertiseJob = null
        pingLoopJob?.cancel()
        pingLoopJob = null
        discoveryTimeoutJob?.cancel()
        discoveryTimeoutJob = null
        isAdvertising = false
        pendingApprovals.values.forEach { it.cancel() }
        pendingApprovals.clear()
        runCatching { clientOrNull?.stopAdvertising() }
        runCatching { clientOrNull?.stopDiscovery() }
        runCatching { clientOrNull?.stopAllEndpoints() }
        endpointSendChannels.keys.toList().forEach { closeEndpointSendChannel(it) }
        endpointLastSeenElapsedMs.clear()
        connectedEndpoints.clear()
        pendingEndpointNames.clear()
        expectedGuestEndpointId = null
        isHostRole = false
    }
}
