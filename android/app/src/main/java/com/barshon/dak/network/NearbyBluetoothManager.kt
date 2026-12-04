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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline Bluetooth / Nearby 1-tap multiplayer transport powered by Google Nearby Connections
 * (`com.google.android.gms:play-services-nearby:19.3.0`) using `Strategy.P2P_STAR`:
 * - Host calls `startAdvertising()` and auto-accepts up to 3 nearby peers.
 * - Clients call `startDiscovery()`, display discovered Hosts in a live list, and tap to connect.
 * - Transmits the exact same JSON game packets (`DakSyncCodec`) via `Payload.fromBytes(...)`.
 */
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

        /**
         * Returns the exact Android runtime permissions required before calling
         * `startAdvertising()` or `startDiscovery()` on the current Android API level.
         */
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
    private val connectedEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val pendingEndpointNames = ConcurrentHashMap<String, String>()
    private var isHostRole: Boolean = false
    private var pingLoopJob: Job? = null

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) {
                val bytes = payload.asBytes() ?: return
                val text = String(bytes, Charsets.UTF_8)
                if (text.contains("\"type\":\"PING\"")) {
                    val ts = runCatching { JSONObject(text).optLong("ts", 0L) }.getOrDefault(0L)
                    if (ts > 0L) {
                        sendJsonTo(endpointId, "{\"type\":\"PONG\",\"ts\":$ts}")
                    }
                    return
                }
                if (text.contains("\"type\":\"PONG\"")) {
                    val ts = runCatching { JSONObject(text).optLong("ts", 0L) }.getOrDefault(0L)
                    if (ts > 0L) {
                        val rtt = (SystemClock.elapsedRealtime() - ts).toInt().coerceIn(1, 2500)
                        onLatencyMeasured(endpointId, rtt)
                    }
                    return
                }
                bgScope.launch {
                    onPacketReceived(endpointId, text)
                }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            // Auto-accept up to 3 nearby peers on Host; reject if lobby is full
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
                if (!isHostRole) {
                    // Client connected to Host -> stop scanning to save radio bandwidth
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
     * Sends a sanitized JSON payload to a specific connected peer (e.g. per-seat private hand).
     */
    fun sendJsonTo(endpointId: String, json: String) {
        if (endpointId !in connectedEndpoints) return
        bgScope.launch {
            val payload = Payload.fromBytes(json.toByteArray(Charsets.UTF_8))
            client.sendPayload(endpointId, payload)
        }
    }

    /**
     * Current number of connected nearby peer endpoints.
     */
    val connectedCount: Int
        get() = connectedEndpoints.size

    /**
     * Broadcasts a JSON game packet to all connected peers (Host -> Clients or Client -> Host).
     */
    fun broadcastJson(json: String) {
        if (connectedEndpoints.isEmpty()) return
        val targets = connectedEndpoints.toList()
        bgScope.launch {
            val payload = Payload.fromBytes(json.toByteArray(Charsets.UTF_8))
            client.sendPayload(targets, payload)
        }
    }

    private fun ensurePingLoopStarted() {
        if (pingLoopJob?.isActive == true) return
        pingLoopJob = bgScope.launch {
            while (isActive) {
                delay(4_000L)
                if (connectedEndpoints.isNotEmpty()) {
                    val payload = Payload.fromBytes("{\"type\":\"PING\",\"ts\":${SystemClock.elapsedRealtime()}}".toByteArray(Charsets.UTF_8))
                    client.sendPayload(connectedEndpoints.toList(), payload)
                }
            }
        }
    }

    fun stopAll() {
        pingLoopJob?.cancel()
        pingLoopJob = null
        runCatching { client.stopAdvertising() }
        runCatching { client.stopDiscovery() }
        runCatching { client.stopAllEndpoints() }
        connectedEndpoints.clear()
        pendingEndpointNames.clear()
        isHostRole = false
    }
}
