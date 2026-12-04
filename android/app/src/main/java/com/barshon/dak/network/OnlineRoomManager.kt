package com.barshon.dak.network

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.barshon.dak.engine.PrivateFormat
import com.barshon.dak.engine.SeatId
import com.google.firebase.FirebaseApp
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Low-latency Firebase Realtime Database Online Room Manager (`rooms/{code}`):
 * - Explicit regional `DATABASE_URL` (`asia-southeast1`) + 10s connect timeout
 * - Child-level listeners (`gameState`, `privateHands/{seat}`, `players`, `lastAction`, `status`, `quickChat`, `alerts`)
 *   so gameplay turns NEVER re-download `players/{id}/avatarBase64` or rewrite the entire `rooms/{code}` node!
 * - Background `Dispatchers.Default` snapshot & JSON processing (`onDataChange` never blocks `Dispatchers.Main`)
 * - Proper `.info/connected` + `onDisconnect()` presence tracking & 45s rejoin support
 */
class OnlineRoomManager(
    private val context: Context,
    private val onStateReceived: (String) -> Unit,
    private val onPrivateHandReceived: (String) -> Unit,
    private val onPacketReceived: (String) -> Unit,
    private val onLobbyPlayersChanged: (
        players: Map<SeatId, String>,
        presence: Map<SeatId, Boolean>,
        avatars: Map<SeatId, String>,
        playerIdsBySeat: Map<SeatId, String>,
        teamXName: String,
        teamYName: String,
        format: PrivateFormat,
    ) -> Unit,
    private val onQuickChatReceived: (chatId: String, seat: SeatId, text: String) -> Unit = { _, _, _ -> },
    private val onScreenshotAlertReceived: (alertId: String, username: String, timestamp: Long) -> Unit = { _, _, _ -> },
    private val onRoomDismissed: (reason: String) -> Unit = {},
    private val onError: (String) -> Unit,
) {
    companion object {
        private const val DATABASE_URL = "https://dak-be904-default-rtdb.asia-southeast1.firebasedatabase.app/"
        private const val CONNECTION_TIMEOUT_MS = 10_000L
    }

    init {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
    }

    private val db = FirebaseDatabase.getInstance(DATABASE_URL).reference.child("rooms")
    private val serverOffsetRef = FirebaseDatabase.getInstance(DATABASE_URL).getReference(".info/serverTimeOffset")
    private val connectedRef = FirebaseDatabase.getInstance(DATABASE_URL).getReference(".info/connected")
    @Volatile private var serverTimeOffsetMs: Long = 0L
    private var serverOffsetListener: ValueEventListener? = null
    private var connectedListener: ValueEventListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var activeRoomRef: DatabaseReference? = null
    private var activePlayerPresenceRef: DatabaseReference? = null
    private var statusRef: DatabaseReference? = null
    private var statusListener: ValueEventListener? = null
    private var playersRef: DatabaseReference? = null
    private var playersListener: ValueEventListener? = null
    private var modeRef: DatabaseReference? = null
    private var modeListener: ValueEventListener? = null
    private var teamXRef: DatabaseReference? = null
    private var teamXListener: ValueEventListener? = null
    private var teamYRef: DatabaseReference? = null
    private var teamYListener: ValueEventListener? = null
    private var gameStateRef: DatabaseReference? = null
    private var gameStateListener: ValueEventListener? = null
    private var quickChatRef: DatabaseReference? = null
    private var quickChatListener: ValueEventListener? = null
    private var privateHandRef: DatabaseReference? = null
    private var privateHandListener: ValueEventListener? = null
    private var lastActionRef: DatabaseReference? = null
    private var lastActionListener: ChildEventListener? = null
    private var alertsRef: DatabaseReference? = null
    private var alertsListener: ChildEventListener? = null

    private val seenAlertKeys = HashSet<String>()
    private var listenStartedServerMs: Long = 0L
    private var lastSeenQuickChatId: String? = null
    private var lastDispatchedStateJson: String? = null
    private var dismissedNotified = AtomicBoolean(false)

    @Volatile private var cachedFormat: PrivateFormat = PrivateFormat.TWO_FRIENDS_TWO_BOTS
    @Volatile private var cachedTeamXName: String = "Team X"
    @Volatile private var cachedTeamYName: String = "Team Y"
    @Volatile private var cachedPlayers: Map<SeatId, String> = emptyMap()
    @Volatile private var cachedPresence: Map<SeatId, Boolean> = emptyMap()
    @Volatile private var cachedAvatars: Map<SeatId, String> = emptyMap()
    @Volatile private var cachedPlayerIdsBySeat: Map<SeatId, String> = emptyMap()

    fun currentServerTimeMs(): Long = System.currentTimeMillis() + serverTimeOffsetMs

    fun createRoom(
        hostId: String,
        hostName: String,
        avatarBase64: String? = null,
        format: PrivateFormat,
        teamXName: String,
        teamYName: String,
        onCreated: (String) -> Unit,
    ) {
        val cleanHostName = hostName.trim().ifBlank { "Host" }
        val mode = if (format == PrivateFormat.FOUR_FRIENDS) "4_HUMANS" else "2_HUMANS_2_BOTS"
        val code = Random.nextInt(1000, 10000).toString()
        val ref = db.child(code)

        val completed = AtomicBoolean(false)
        val timeoutRunnable = Runnable {
            if (completed.compareAndSet(false, true)) {
                onError("Timed out (10s) creating room. Check internet & Firebase Realtime Database.")
            }
        }
        mainHandler.postDelayed(timeoutRunnable, CONNECTION_TIMEOUT_MS)

        val initialPlayers = mutableMapOf<String, Any>(
            hostId to mutableMapOf<String, Any>(
                "name" to cleanHostName,
                "seat" to 0,
                "seatName" to SeatId.SOUTH.name,
                "online" to true,
                "isBot" to false,
            ).apply {
                if (!avatarBase64.isNullOrBlank()) put("avatarBase64", avatarBase64)
            }
        )
        if (mode == "2_HUMANS_2_BOTS") {
            initialPlayers["bot_north"] = mapOf(
                "name" to "Bot",
                "seat" to 2,
                "seatName" to SeatId.NORTH.name,
                "online" to true,
                "isBot" to true,
            )
            initialPlayers["bot_east"] = mapOf(
                "name" to "Bot",
                "seat" to 1,
                "seatName" to SeatId.EAST.name,
                "online" to true,
                "isBot" to true,
            )
        }

        val roomData = mapOf(
            "hostId" to hostId,
            "mode" to mode,
            "status" to "LOBBY",
            "teamXName" to teamXName.ifBlank { "Team X" },
            "teamYName" to teamYName.ifBlank { "Team Y" },
            "createdAt" to System.currentTimeMillis(),
            "players" to initialPlayers,
        )

        try {
            ref.setValue(roomData)
                .addOnSuccessListener {
                    if (!completed.compareAndSet(false, true)) return@addOnSuccessListener
                    mainHandler.removeCallbacks(timeoutRunnable)
                    listenToRoom(code, isHost = true, localSeat = SeatId.SOUTH, playerId = hostId)
                    onCreated(code)
                }
                .addOnFailureListener { err ->
                    if (!completed.compareAndSet(false, true)) return@addOnFailureListener
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onError(err.localizedMessage ?: err.message ?: err.toString())
                }
        } catch (e: Exception) {
            if (completed.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                onError(e.localizedMessage ?: e.message ?: e.toString())
            }
        }
    }

    fun joinRoom(
        code: String,
        playerId: String,
        playerName: String,
        avatarBase64: String? = null,
        onJoined: (assignedSeat: SeatId) -> Unit,
    ) {
        val cleanCode = code.trim()
        if (cleanCode.length != 4 || cleanCode.any { !it.isDigit() }) {
            onError("Enter a valid 4-digit Room Code")
            return
        }
        val cleanPlayerName = playerName.trim().ifBlank { "Friend" }
        val ref = db.child(cleanCode)

        val completed = AtomicBoolean(false)
        val timeoutRunnable = Runnable {
            if (completed.compareAndSet(false, true)) {
                onError("Timed out (10s) joining Room #$cleanCode. Check internet & Firebase Realtime Database.")
            }
        }
        mainHandler.postDelayed(timeoutRunnable, CONNECTION_TIMEOUT_MS)

        try {
            ref.get().addOnSuccessListener { snap ->
                if (completed.get()) return@addOnSuccessListener
                if (!snap.exists()) {
                    if (completed.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        onError("Room #$cleanCode not found")
                    }
                    return@addOnSuccessListener
                }

                val mode = snap.child("mode").getValue(String::class.java) ?: "2_HUMANS_2_BOTS"
                val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
                if (status == "DISMISSED") {
                    val reason = snap.child("dismissReason").getValue(String::class.java) ?: "Match was dismissed"
                    if (completed.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        onError(reason)
                    }
                    return@addOnSuccessListener
                }
                val playersSnap = snap.child("players")

                // 1. Automatic Seat Rejoin if same playerId was already seated in this room
                val existingSelf = playersSnap.child(playerId)
                if (existingSelf.exists()) {
                    val seatName = existingSelf.child("seatName").getValue(String::class.java) ?: SeatId.WEST.name
                    val assignedSeat = runCatching { SeatId.valueOf(seatName) }.getOrDefault(SeatId.WEST)
                    val playerRef = ref.child("players").child(playerId)
                    val rejoinUpdates = mutableMapOf<String, Any?>(
                        "name" to cleanPlayerName,
                        "online" to true,
                        "disconnectedAt" to null,
                        "avatarBase64" to avatarBase64?.takeIf { it.isNotBlank() },
                    )
                    playerRef.updateChildren(rejoinUpdates).addOnSuccessListener {
                        if (!completed.compareAndSet(false, true)) return@addOnSuccessListener
                        mainHandler.removeCallbacks(timeoutRunnable)
                        onJoined(assignedSeat)
                        listenToRoom(cleanCode, isHost = false, localSeat = assignedSeat, playerId = playerId)
                    }.addOnFailureListener { err ->
                        if (!completed.compareAndSet(false, true)) return@addOnFailureListener
                        mainHandler.removeCallbacks(timeoutRunnable)
                        onError(err.localizedMessage ?: err.message ?: err.toString())
                    }
                    return@addOnSuccessListener
                }

                if (status != "LOBBY") {
                    if (completed.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        onError("Match in Room #$cleanCode has already started")
                    }
                    return@addOnSuccessListener
                }

                // 2. Find an open human seat based on room mode
                val occupiedSeats = mutableSetOf<SeatId>()
                for (child in playersSnap.children) {
                    val sName = child.child("seatName").getValue(String::class.java)
                    val sIdx = child.child("seat").getValue(Int::class.java)
                    val parsed = sName?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                        ?: when (sIdx) {
                            0 -> SeatId.SOUTH
                            1 -> SeatId.EAST
                            2 -> SeatId.NORTH
                            3 -> SeatId.WEST
                            else -> null
                        }
                    if (parsed != null) occupiedSeats.add(parsed)
                }

                val candidateSeats = if (mode == "4_HUMANS") {
                    listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST)
                } else {
                    listOf(SeatId.WEST)
                }
                val openSeat = candidateSeats.firstOrNull { it !in occupiedSeats }
                if (openSeat == null) {
                    if (completed.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        onError("Room #$cleanCode is full")
                    }
                    return@addOnSuccessListener
                }

                val seatIndex = openSeat.seatIndex
                val playerRef = ref.child("players").child(playerId)
                val playerData = mutableMapOf<String, Any>(
                    "name" to cleanPlayerName,
                    "seat" to seatIndex,
                    "seatName" to openSeat.name,
                    "online" to true,
                    "isBot" to false,
                )
                if (!avatarBase64.isNullOrBlank()) {
                    playerData["avatarBase64"] = avatarBase64
                }
                playerRef.setValue(playerData).addOnSuccessListener {
                    if (!completed.compareAndSet(false, true)) return@addOnSuccessListener
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onJoined(openSeat)
                    listenToRoom(cleanCode, isHost = false, localSeat = openSeat, playerId = playerId)
                }.addOnFailureListener { err ->
                    if (!completed.compareAndSet(false, true)) return@addOnFailureListener
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onError(err.localizedMessage ?: err.message ?: err.toString())
                }
            }.addOnFailureListener { err ->
                if (!completed.compareAndSet(false, true)) return@addOnFailureListener
                mainHandler.removeCallbacks(timeoutRunnable)
                onError(err.localizedMessage ?: err.message ?: err.toString())
            }
        } catch (e: Exception) {
            if (completed.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                onError(e.localizedMessage ?: e.message ?: e.toString())
            }
        }
    }

    fun checkRoomActive(
        code: String,
        playerId: String,
        onResult: (isActive: Boolean, status: String, isDismissed: Boolean, dismissReason: String?, seat: SeatId?) -> Unit,
    ) {
        val cleanCode = code.trim()
        if (cleanCode.length != 4) {
            onResult(false, "", false, null, null)
            return
        }
        val completed = AtomicBoolean(false)
        val timeoutRunnable = Runnable {
            if (completed.compareAndSet(false, true)) {
                onResult(false, "", false, null, null)
            }
        }
        mainHandler.postDelayed(timeoutRunnable, 6_000L)

        runCatching {
            db.child(cleanCode).get()
                .addOnSuccessListener { snap ->
                    if (!completed.compareAndSet(false, true)) return@addOnSuccessListener
                    mainHandler.removeCallbacks(timeoutRunnable)
                    if (!snap.exists()) {
                        onResult(false, "", false, null, null)
                        return@addOnSuccessListener
                    }
                    val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
                    if (status == "DISMISSED") {
                        val reason = snap.child("dismissReason").getValue(String::class.java)
                            ?.takeIf { it.isNotBlank() } ?: "Match was dismissed"
                        onResult(false, status, true, reason, null)
                        return@addOnSuccessListener
                    }
                    val playerSnap = snap.child("players").child(playerId)
                    if (!playerSnap.exists()) {
                        onResult(false, status, false, null, null)
                        return@addOnSuccessListener
                    }
                    val seatName = playerSnap.child("seatName").getValue(String::class.java)
                    val seat = seatName?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                    onResult(true, status, false, null, seat)
                }
                .addOnFailureListener {
                    if (!completed.compareAndSet(false, true)) return@addOnFailureListener
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onResult(false, "", false, null, null)
                }
        }.onFailure {
            if (completed.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                onResult(false, "", false, null, null)
            }
        }
    }

    fun rejoinAsHost(
        code: String,
        hostId: String,
        hostName: String,
        avatarBase64: String? = null,
        onRejoined: (
            stateJson: String?,
            handsBySeatJson: Map<SeatId, String>,
            format: PrivateFormat,
            teamX: String,
            teamY: String,
            players: Map<SeatId, String>,
            presence: Map<SeatId, Boolean>,
            avatars: Map<SeatId, String>,
            playerIdsBySeat: Map<SeatId, String>,
        ) -> Unit,
    ) {
        val cleanCode = code.trim()
        val ref = db.child(cleanCode)
        val completed = AtomicBoolean(false)
        val timeoutRunnable = Runnable {
            if (completed.compareAndSet(false, true)) {
                onError("Timed out (10s) rejoining Room #$cleanCode.")
            }
        }
        mainHandler.postDelayed(timeoutRunnable, CONNECTION_TIMEOUT_MS)

        ref.get().addOnSuccessListener { snap ->
            if (!completed.compareAndSet(false, true)) return@addOnSuccessListener
            mainHandler.removeCallbacks(timeoutRunnable)
            if (!snap.exists()) {
                onError("Room #$cleanCode is no longer available")
                return@addOnSuccessListener
            }
            val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
            if (status == "DISMISSED") {
                val reason = snap.child("dismissReason").getValue(String::class.java) ?: "Match was dismissed"
                onRoomDismissed(reason)
                return@addOnSuccessListener
            }

            val cleanHostName = hostName.trim().ifBlank { "Host" }
            val hostPlayerRef = ref.child("players").child(hostId)
            hostPlayerRef.updateChildren(
                mapOf(
                    "name" to cleanHostName,
                    "online" to true,
                    "disconnectedAt" to null,
                    "avatarBase64" to avatarBase64?.takeIf { it.isNotBlank() },
                )
            )
            runCatching { ref.onDisconnect().cancel() }

            val mode = snap.child("mode").getValue(String::class.java) ?: "2_HUMANS_2_BOTS"
            val format = if (mode == "4_HUMANS") PrivateFormat.FOUR_FRIENDS else PrivateFormat.TWO_FRIENDS_TWO_BOTS
            val teamX = snap.child("teamXName").getValue(String::class.java) ?: "Team X"
            val teamY = snap.child("teamYName").getValue(String::class.java) ?: "Team Y"
            val stateJson = snap.child("gameState").getValue(String::class.java)
                ?: snap.child("stateJson").getValue(String::class.java)

            val handsMap = mutableMapOf<SeatId, String>()
            for (seat in SeatId.entries) {
                snap.child("privateHands").child(seat.name).getValue(String::class.java)?.let {
                    handsMap[seat] = it
                }
            }
            val extracted = extractPlayersAndPresence(snap.child("players"))

            listenToRoom(cleanCode, isHost = true, localSeat = SeatId.SOUTH, playerId = hostId)
            onRejoined(
                stateJson,
                handsMap,
                format,
                teamX,
                teamY,
                extracted.players,
                extracted.presence,
                extracted.avatars,
                extracted.playerIdsBySeat,
            )
        }.addOnFailureListener { err ->
            if (!completed.compareAndSet(false, true)) return@addOnFailureListener
            mainHandler.removeCallbacks(timeoutRunnable)
            onError(err.localizedMessage ?: err.message ?: err.toString())
        }
    }

    fun dismissRoom(code: String, reason: String) {
        if (code.length != 4) return
        val ref = db.child(code)
        runCatching { ref.onDisconnect().cancel() }
        ref.updateChildren(
            mapOf(
                "status" to "DISMISSED",
                "dismissReason" to reason,
            )
        )
    }

    fun updatePlayerProfile(code: String, playerId: String, playerName: String, avatarBase64: String?) {
        if (code.length != 4) return
        db.child(code).child("players").child(playerId).updateChildren(
            mapOf(
                "name" to playerName.trim().ifBlank { "Player" },
                "avatarBase64" to avatarBase64?.takeIf { it.isNotBlank() },
            )
        )
    }

    fun updateRoomSettings(
        code: String,
        hostId: String,
        hostName: String,
        format: PrivateFormat,
        teamXName: String,
        teamYName: String,
    ) {
        val mode = if (format == PrivateFormat.FOUR_FRIENDS) "4_HUMANS" else "2_HUMANS_2_BOTS"
        val ref = db.child(code)
        ref.updateChildren(
            mapOf(
                "mode" to mode,
                "teamXName" to teamXName.ifBlank { "Team X" },
                "teamYName" to teamYName.ifBlank { "Team Y" },
            )
        )
        ref.child("players").child(hostId).child("name").setValue(hostName.ifBlank { "Host" })
        if (mode == "2_HUMANS_2_BOTS") {
            ref.child("players").child("bot_north").setValue(
                mapOf(
                    "name" to "Bot",
                    "seat" to 2,
                    "seatName" to SeatId.NORTH.name,
                    "online" to true,
                    "isBot" to true,
                )
            )
            ref.child("players").child("bot_east").setValue(
                mapOf(
                    "name" to "Bot",
                    "seat" to 1,
                    "seatName" to SeatId.EAST.name,
                    "online" to true,
                    "isBot" to true,
                )
            )
        } else {
            ref.child("players").child("bot_north").removeValue()
            ref.child("players").child("bot_east").removeValue()
        }
    }

    fun markMatchStarted(code: String, hostId: String) {
        val ref = db.child(code)
        ref.onDisconnect().cancel()
        val hostRef = ref.child("players").child(hostId)
        hostRef.onDisconnect().updateChildren(
            mapOf(
                "online" to false,
                "disconnectedAt" to ServerValue.TIMESTAMP,
            )
        )
        hostRef.updateChildren(mapOf("online" to true, "disconnectedAt" to null))
        ref.child("status").setValue("PLAYING")
    }

    /**
     * Host writes ONLY the changed child nodes (`gameState` + only seats whose hand changed under `privateHands`),
     * never rewriting the entire `rooms/{code}` tree or touching `players/{id}/avatarBase64`.
     */
    fun broadcastSanitizedState(
        code: String,
        publicStateJson: String,
        changedPrivateHandsBySeat: Map<SeatId, String>,
    ) {
        val updates = HashMap<String, Any>(1 + changedPrivateHandsBySeat.size)
        updates["gameState"] = publicStateJson
        changedPrivateHandsBySeat.forEach { (seat, handJson) ->
            updates["privateHands/${seat.name}"] = handJson
        }
        db.child(code).updateChildren(updates)
    }

    /**
     * Clients write ONLY their lightweight action JSON under `lastAction/{key}`.
     */
    fun sendPacket(code: String, key: String, jsonPayload: String) {
        db.child(code).child("lastAction").child(key).setValue(jsonPayload)
    }

    fun sendQuickChat(code: String, chatId: String, seat: SeatId, text: String) {
        if (code.length != 4) return
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        db.child(code).child("quickChat").setValue(
            mapOf(
                "id" to chatId,
                "ts" to currentServerTimeMs(),
                "seat" to seat.name,
                "text" to cleanText,
            )
        )
    }

    fun sendScreenshotAlert(code: String, username: String) {
        if (code.length != 4) return
        val cleanUser = username.trim().ifBlank { "A player" }
        val payload = mapOf(
            "type" to "SCREENSHOT_ALERT",
            "username" to cleanUser,
            "timestamp" to currentServerTimeMs(),
        )
        db.child(code).child("alerts").push().setValue(payload)
    }

    private data class ExtractedPlayers(
        val players: Map<SeatId, String>,
        val presence: Map<SeatId, Boolean>,
        val avatars: Map<SeatId, String>,
        val playerIdsBySeat: Map<SeatId, String>,
    )

    private fun extractPlayersAndPresence(playersSnapshot: DataSnapshot): ExtractedPlayers {
        val players = mutableMapOf<SeatId, String>()
        val presence = mutableMapOf<SeatId, Boolean>()
        val avatars = mutableMapOf<SeatId, String>()
        val idsBySeat = mutableMapOf<SeatId, String>()
        for (child in playersSnapshot.children) {
            val pid = child.key ?: continue
            val sName = child.child("seatName").getValue(String::class.java)
            val sIdx = child.child("seat").getValue(Int::class.java)
            val seat = sName?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                ?: when (sIdx) {
                    0 -> SeatId.SOUTH
                    1 -> SeatId.EAST
                    2 -> SeatId.NORTH
                    3 -> SeatId.WEST
                    else -> null
                } ?: continue
            val name = child.child("name").getValue(String::class.java)?.takeIf { it.isNotBlank() } ?: seat.name
            val online = child.child("online").getValue(Boolean::class.java) ?: true
            val avatarB64 = child.child("avatarBase64").getValue(String::class.java)?.takeIf { it.isNotBlank() }
            players[seat] = name
            presence[seat] = online
            idsBySeat[seat] = pid
            if (avatarB64 != null) {
                avatars[seat] = avatarB64
            }
        }
        return ExtractedPlayers(players, presence, avatars, idsBySeat)
    }

    private fun dispatchCachedLobbySync() {
        onLobbyPlayersChanged(
            cachedPlayers,
            cachedPresence,
            cachedAvatars,
            cachedPlayerIdsBySeat,
            cachedTeamXName,
            cachedTeamYName,
            cachedFormat,
        )
    }

    private fun listenToRoom(
        code: String,
        isHost: Boolean,
        localSeat: SeatId,
        playerId: String,
    ) {
        disconnect()
        dismissedNotified.set(false)
        val offsetListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val offset = snapshot.getValue(Long::class.java)
                    ?: (snapshot.getValue(Double::class.java)?.toLong())
                    ?: 0L
                serverTimeOffsetMs = offset
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        serverOffsetListener = offsetListener
        serverOffsetRef.addValueEventListener(offsetListener)

        val ref = db.child(code)
        activeRoomRef = ref
        val playerPresenceRef = ref.child("players").child(playerId)
        activePlayerPresenceRef = playerPresenceRef

        // Proper Firebase Presence via .info/connected
        val connListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val connected = snapshot.getValue(Boolean::class.java) ?: false
                if (connected) {
                    runCatching { ref.onDisconnect().cancel() }
                    playerPresenceRef.onDisconnect().updateChildren(
                        mapOf(
                            "online" to false,
                            "disconnectedAt" to ServerValue.TIMESTAMP,
                        )
                    )
                    playerPresenceRef.updateChildren(
                        mapOf(
                            "online" to true,
                            "disconnectedAt" to null,
                        )
                    )
                }
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        connectedListener = connListener
        connectedRef.addValueEventListener(connListener)

        // 1. Targeted Status listener (only fires on LOBBY -> PLAYING -> DISMISSED)
        val stRef = ref.child("status")
        statusRef = stRef
        val stListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val status = snapshot.getValue(String::class.java) ?: return
                if (status == "DISMISSED" && dismissedNotified.compareAndSet(false, true)) {
                    ref.child("dismissReason").get().addOnSuccessListener { reasonSnap ->
                        val reason = reasonSnap.getValue(String::class.java)
                            ?.takeIf { it.isNotBlank() } ?: "A player left the match"
                        bgScope.launch { onRoomDismissed(reason) }
                    }.addOnFailureListener {
                        bgScope.launch { onRoomDismissed("A player left the match") }
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) = onError(error.message)
        }
        statusListener = stListener
        stRef.addValueEventListener(stListener)

        // 2. Targeted Lobby Players & Settings listeners (NEVER fire during card plays!)
        val mRef = ref.child("mode")
        modeRef = mRef
        val mListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val mode = snapshot.getValue(String::class.java) ?: return
                bgScope.launch {
                    cachedFormat = if (mode == "4_HUMANS") PrivateFormat.FOUR_FRIENDS else PrivateFormat.TWO_FRIENDS_TWO_BOTS
                    dispatchCachedLobbySync()
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        modeListener = mListener
        mRef.addValueEventListener(mListener)

        val txRef = ref.child("teamXName")
        teamXRef = txRef
        val txListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = snapshot.getValue(String::class.java) ?: return
                bgScope.launch {
                    cachedTeamXName = name
                    dispatchCachedLobbySync()
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        teamXListener = txListener
        txRef.addValueEventListener(txListener)

        val tyRef = ref.child("teamYName")
        teamYRef = tyRef
        val tyListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = snapshot.getValue(String::class.java) ?: return
                bgScope.launch {
                    cachedTeamYName = name
                    dispatchCachedLobbySync()
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        teamYListener = tyListener
        tyRef.addValueEventListener(tyListener)

        val plRef = ref.child("players")
        playersRef = plRef
        val plListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                bgScope.launch {
                    val extracted = extractPlayersAndPresence(snapshot)
                    cachedPlayers = extracted.players
                    cachedPresence = extracted.presence
                    cachedAvatars = extracted.avatars
                    cachedPlayerIdsBySeat = extracted.playerIdsBySeat
                    dispatchCachedLobbySync()
                }
            }
            override fun onCancelled(error: DatabaseError) = onError(error.message)
        }
        playersListener = plListener
        plRef.addValueEventListener(plListener)

        // 3. Targeted QuickChat listener
        listenStartedServerMs = currentServerTimeMs()
        val qcRef = ref.child("quickChat")
        quickChatRef = qcRef
        val qcListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) return
                val chatId = snapshot.child("id").getValue(String::class.java) ?: return
                val chatTs = snapshot.child("ts").getValue(Long::class.java)
                    ?: snapshot.child("ts").getValue(Double::class.java)?.toLong()
                    ?: 0L
                val chatSeatName = snapshot.child("seat").getValue(String::class.java)
                val chatText = snapshot.child("text").getValue(String::class.java)
                bgScope.launch {
                    if (chatId != lastSeenQuickChatId && chatTs >= listenStartedServerMs - 2_000L) {
                        lastSeenQuickChatId = chatId
                        val chatSeat = chatSeatName?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                        if (chatSeat != null && !chatText.isNullOrBlank()) {
                            onQuickChatReceived(chatId, chatSeat, chatText)
                        }
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        quickChatListener = qcListener
        qcRef.addValueEventListener(qcListener)

        // 4. Screenshot Alerts listener
        seenAlertKeys.clear()
        val aRef = ref.child("alerts")
        alertsRef = aRef
        val aListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val key = snapshot.key ?: return
                if (!seenAlertKeys.add(key)) return
                val type = snapshot.child("type").getValue(String::class.java) ?: return
                if (type != "SCREENSHOT_ALERT") return
                val username = snapshot.child("username").getValue(String::class.java)
                    ?.takeIf { it.isNotBlank() } ?: "A player"
                val ts = snapshot.child("timestamp").getValue(Long::class.java)
                    ?: snapshot.child("timestamp").getValue(Double::class.java)?.toLong()
                    ?: currentServerTimeMs()
                if (ts < listenStartedServerMs - 6_000L) return
                bgScope.launch {
                    onScreenshotAlertReceived(key, username, ts)
                }
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        alertsListener = aListener
        aRef.limitToLast(5).addChildEventListener(aListener)

        if (isHost) {
            // Host listens ONLY to client actions under `lastAction`
            val actRef = ref.child("lastAction")
            lastActionRef = actRef
            val actListener = object : ChildEventListener {
                override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                    val payload = snapshot.getValue(String::class.java) ?: return
                    snapshot.ref.removeValue()
                    bgScope.launch {
                        onPacketReceived(payload)
                    }
                }
                override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
                override fun onChildRemoved(snapshot: DataSnapshot) {}
                override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
                override fun onCancelled(error: DatabaseError) {}
            }
            lastActionListener = actListener
            actRef.addChildEventListener(actListener)
        } else {
            // Client listens ONLY to tiny `<600B` `gameState` node & its own `privateHands/{localSeat}` node
            val gsRef = ref.child("gameState")
            gameStateRef = gsRef
            val gsListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val stateJson = snapshot.getValue(String::class.java) ?: return
                    if (stateJson.isBlank() || stateJson == lastDispatchedStateJson) return
                    lastDispatchedStateJson = stateJson
                    bgScope.launch {
                        onStateReceived(stateJson)
                    }
                }
                override fun onCancelled(error: DatabaseError) = onError(error.message)
            }
            gameStateListener = gsListener
            gsRef.addValueEventListener(gsListener)

            val hRef = ref.child("privateHands").child(localSeat.name)
            privateHandRef = hRef
            val hListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val json = snapshot.getValue(String::class.java) ?: return
                    bgScope.launch {
                        onPrivateHandReceived(json)
                    }
                }
                override fun onCancelled(error: DatabaseError) {}
            }
            privateHandListener = hListener
            hRef.addValueEventListener(hListener)
        }
    }

    fun disconnect() {
        statusListener?.let { statusRef?.removeEventListener(it) }
        playersListener?.let { playersRef?.removeEventListener(it) }
        modeListener?.let { modeRef?.removeEventListener(it) }
        teamXListener?.let { teamXRef?.removeEventListener(it) }
        teamYListener?.let { teamYRef?.removeEventListener(it) }
        gameStateListener?.let { gameStateRef?.removeEventListener(it) }
        quickChatListener?.let { quickChatRef?.removeEventListener(it) }
        privateHandListener?.let { privateHandRef?.removeEventListener(it) }
        lastActionListener?.let { lastActionRef?.removeEventListener(it) }
        alertsListener?.let { alertsRef?.removeEventListener(it) }
        serverOffsetListener?.let { serverOffsetRef.removeEventListener(it) }
        connectedListener?.let { connectedRef.removeEventListener(it) }
        runCatching { activePlayerPresenceRef?.onDisconnect()?.cancel() }
        statusListener = null
        playersListener = null
        modeListener = null
        teamXListener = null
        teamYListener = null
        gameStateListener = null
        quickChatListener = null
        privateHandListener = null
        lastActionListener = null
        alertsListener = null
        serverOffsetListener = null
        connectedListener = null
        activeRoomRef = null
        activePlayerPresenceRef = null
        statusRef = null
        playersRef = null
        modeRef = null
        teamXRef = null
        teamYRef = null
        gameStateRef = null
        quickChatRef = null
        privateHandRef = null
        lastActionRef = null
        alertsRef = null
        seenAlertKeys.clear()
        lastSeenQuickChatId = null
        lastDispatchedStateJson = null
        cachedPlayers = emptyMap()
        cachedPresence = emptyMap()
        cachedAvatars = emptyMap()
        cachedPlayerIdsBySeat = emptyMap()
        dismissedNotified.set(false)
    }
}
