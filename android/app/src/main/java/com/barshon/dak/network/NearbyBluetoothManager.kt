package com.barshon.dak.network

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * High-speed Offline Bluetooth / Nearby transport powered by Google Nearby Connections
 * (`com.google.android.gms:play-services-nearby:19.3.0`) using `Strategy.P2P_STAR`:
 * - Host advertises via `P2P_STAR` and stops advertising/discovery the moment `startGame()` runs.
 * - ALL `PayloadCallback.onPayloadReceived` JSON parsing runs on `Dispatchers.Default`.
 * - ALL outgoing `Payload.fromBytes(...)` sends are queued sequentially via a dedicated `Channel`
 *   per endpoint processed on a single-thread `sendDispatcher`.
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
    private val onError: (String) -> Unit,
) {
    companion object {
        const val SERVICE_ID = "com.barshon.dak"
        const val MAX_HOST_PEERS = 3

        fun requiredPermissions(): Array<String> {
            return when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.NEARBY_WIFI_DEVICES,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
                else -> arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            }
        }
    }

    private val client = Nearby.getConnectionsClient(context.applicationContext)
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sendDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val sendScope = CoroutineScope(SupervisorJob() + sendDispatcher)
    private val connectedEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val pendingEndpointNames = ConcurrentHashMap<String, String>()
    private val endpointSendChannels = ConcurrentHashMap<String, Channel<ByteArray>>()
    private var isHostRole: Boolean = false
    private var pingLoopJob: Job? = null

    private fun ensureEndpointSendChannel(endpointId: String): Channel<ByteArray> {
        return endpointSendChannels.computeIfAbsent(endpointId) { ep ->
            Channel<ByteArray>(Channel.UNLIMITED).also { channel ->
                sendScope.launch {
                    for (bytes in channel) {
                        if (ep !in connectedEndpoints) continue
                        runCatching {
                            client.sendPayload(ep, Payload.fromBytes(bytes))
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

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type != Payload.Type.BYTES) return
            val bytes = payload.asBytes() ?: return
            bgScope.launch {
                val text = String(bytes, Charsets.UTF_8)
                if (text.contains("\"type\":\"PING\"")) {
                    val ts = runCatching { JSONObject(text).optLong("ts", 0L) }.getOrDefault(0L)
                    if (ts > 0L) {
                        enqueuePayloadBytes(endpointId, "{\"type\":\"PONG\",\"ts\":$ts}".toByteArray(Charsets.UTF_8))
                    }
                    return@launch
                }
                if (text.contains("\"type\":\"PONG\"")) {
                    val ts = runCatching { JSONObject(text).optLong("ts", 0L) }.getOrDefault(0L)
                    if (ts > 0L) {
                        val rtt = (SystemClock.elapsedRealtime() - ts).toInt().coerceIn(1, 2500)
                        onLatencyMeasured(endpointId, rtt)
                    }
                    return@launch
                }
                onPacketReceived(endpointId, text)
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            if (isHostRole && connectedEndpoints.size >= MAX_HOST_PEERS) {
                client.rejectConnection(endpointId)
                return
            }
            pendingEndpointNames[endpointId] = info.endpointName
            client.acceptConnection(endpointId, payloadCallback)
                .addOnFailureListener { onError(it.message ?: "Failed to accept nearby connection") }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                connectedEndpoints.add(endpointId)
                ensureEndpointSendChannel(endpointId)
                if (!isHostRole) {
                    client.stopDiscovery()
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
            connectedEndpoints.remove(endpointId)
            pendingEndpointNames.remove(endpointId)
            closeEndpointSendChannel(endpointId)
            onPeerDisconnected(endpointId)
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

    /**
     * 1. HOST: Starts `Strategy.P2P_STAR` advertising so nearby friends see this table.
     */
    fun startHosting(hostName: String, onStarted: () -> Unit = {}) {
        stopAll()
        isHostRole = true
        val options = AdvertisingOptions.Builder()
            .setStrategy(Strategy.P2P_STAR)
            .build()
        client.startAdvertising(
            hostName.ifBlank { "DAK Host" },
            SERVICE_ID,
            connectionLifecycleCallback,
            options,
        ).addOnSuccessListener {
            onStarted()
        }.addOnFailureListener {
            isHostRole = false
            onError(it.message ?: "Bluetooth / Nearby advertising failed")
        }
    }

    /**
     * 2. CLIENT: Starts `Strategy.P2P_STAR` discovery to find nearby DAK Hosts.
     */
    fun startDiscovery(onStarted: () -> Unit = {}) {
        stopAll()
        isHostRole = false
        val options = DiscoveryOptions.Builder()
            .setStrategy(Strategy.P2P_STAR)
            .build()
        client.startDiscovery(
            SERVICE_ID,
            endpointDiscoveryCallback,
            options,
        ).addOnSuccessListener {
            onStarted()
        }.addOnFailureListener {
            onError(it.message ?: "Bluetooth / Nearby scan failed")
        }
    }

    /**
     * 3. CLIENT: Requests 1-tap connection to a discovered Host endpoint.
     */
    fun connectToHost(playerName: String, endpointId: String) {
        isHostRole = false
        client.requestConnection(
            playerName.ifBlank { "Friend" },
            endpointId,
            connectionLifecycleCallback,
        ).addOnFailureListener {
            onError(it.message ?: "Connect request failed")
        }
    }

    /**
     * Stops advertising & discovery immediately when match begins so 100% of radio bandwidth goes to gameplay.
     */
    fun stopLobbyDiscoveryAndAdvertising() {
        runCatching { client.stopAdvertising() }
        runCatching { client.stopDiscovery() }
    }

    /**
     * Queues a JSON payload sequentially to a specific connected peer via its dedicated FIFO Channel.
     */
    fun sendJsonTo(endpointId: String, json: String) {
        if (endpointId !in connectedEndpoints) return
        enqueuePayloadBytes(endpointId, json.toByteArray(Charsets.UTF_8))
    }

    val connectedCount: Int
        get() = connectedEndpoints.size

    /**
     * Queues a JSON packet sequentially to every connected peer via each endpoint's FIFO Channel.
     */
    fun broadcastJson(json: String) {
        if (connectedEndpoints.isEmpty()) return
        val bytes = json.toByteArray(Charsets.UTF_8)
        connectedEndpoints.forEach { ep ->
            enqueuePayloadBytes(ep, bytes)
        }
    }

    private fun ensurePingLoopStarted() {
        if (pingLoopJob?.isActive == true) return
        pingLoopJob = bgScope.launch {
            while (isActive) {
                delay(4_000L)
                if (connectedEndpoints.isNotEmpty()) {
                    val bytes = "{\"type\":\"PING\",\"ts\":${SystemClock.elapsedRealtime()}}".toByteArray(Charsets.UTF_8)
                    connectedEndpoints.forEach { ep ->
                        enqueuePayloadBytes(ep, bytes)
                    }
                }
            }
        }
    }

    fun disconnectEndpoint(endpointId: String) {
        connectedEndpoints.remove(endpointId)
        pendingEndpointNames.remove(endpointId)
        closeEndpointSendChannel(endpointId)
        runCatching { client.disconnectFromEndpoint(endpointId) }
    }

    fun stopAll() {
        pingLoopJob?.cancel()
        pingLoopJob = null
        runCatching { client.stopAdvertising() }
        runCatching { client.stopDiscovery() }
        runCatching { client.stopAllEndpoints() }
        endpointSendChannels.keys.toList().forEach { closeEndpointSendChannel(it) }
        connectedEndpoints.clear()
        pendingEndpointNames.clear()
        isHostRole = false
    }
}
