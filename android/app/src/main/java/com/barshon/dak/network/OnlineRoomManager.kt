package com.barshon.dak.network

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.barshon.dak.BuildConfig
import com.barshon.dak.engine.PendingSeatSwapRequest
import com.barshon.dak.engine.PrivateFormat
import com.barshon.dak.engine.SeatId
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Low-latency Firebase Realtime Database Online Room Manager (`rooms/{code}`):
 * - Explicit regional `DATABASE_URL` (`asia-southeast1`) + 10s connect timeout
 * - Zero-lag move-only delta streaming under `moves/{seq}` (`ChildEventListener`) + compact checkpoint `gameState`
 * - Open Lobby free seat selection, non-blocking Swap Requests, Team Shuffle & match-start hard-lock
 * - Automatic Host Migration via Firebase RTDB atomic transaction on `hostId`
 * - Multiplayer Protocol Version Lock (`appVersionCode`) blocking mismatched versions gracefully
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
        botSeats: Set<SeatId>,
        hostSeat: SeatId,
        hostId: String,
        teamXName: String,
        teamYName: String,
        format: PrivateFormat,
    ) -> Unit,
    private val onMoveAdded: (seq: Long, json: String) -> Unit = { _, _ -> },
    private val onRoomStatusChanged: (status: String) -> Unit = {},
    private val onSwapRequestReceived: (PendingSeatSwapRequest?) -> Unit = {},
    private val onHostMigrated: (newHostId: String, newHostSeat: SeatId) -> Unit = { _, _ -> },
    private val onQuickChatReceived: (chatId: String, seat: SeatId, text: String) -> Unit = { _, _, _ -> },
    private val onScreenshotAlertReceived: (alertId: String, username: String, timestamp: Long) -> Unit = { _, _, _ -> },
    private val onRoomDismissed: (reason: String) -> Unit = {},
    private val onVersionMismatch: (String) -> Unit = {},
    private val onActionRejected: (String) -> Unit = {},
    private val onError: (String) -> Unit,
) {
    companion object {
        private const val DATABASE_URL = "https://dak-be904-default-rtdb.asia-southeast1.firebasedatabase.app/"
        private const val CONNECTION_TIMEOUT_MS = 10_000L
        private const val AUTH_TIMEOUT_MS = 5_000L
        private const val ROOM_EXPIRY_MS = 2 * 60 * 60 * 1000L
    }

    init {
        // Never let Firebase init crash the app: a missing/invalid google-services.json
        // must only disable online play, never kill launch.
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
        }
    }

    /**
     * Firebase Realtime Database references, resolved lazily and null when Firebase
     * cannot start (missing google-services.json, bad config). Lazy so a broken
     * Firebase can never crash app construction / first launch; every caller
     * null-checks before use (online play just reports unavailable).
     */
    private val db: DatabaseReference? by lazy {
        runCatching { FirebaseDatabase.getInstance(DATABASE_URL).reference.child("rooms") }.getOrNull()
    }
    private val serverOffsetRef: DatabaseReference? by lazy {
        runCatching { FirebaseDatabase.getInstance(DATABASE_URL).getReference(".info/serverTimeOffset") }.getOrNull()
    }
    private val connectedRef: DatabaseReference? by lazy {
        runCatching { FirebaseDatabase.getInstance(DATABASE_URL).getReference(".info/connected") }.getOrNull()
    }
    @Volatile private var serverTimeOffsetMs: Long = 0L
    private var serverOffsetListener: ValueEventListener? = null
    private var connectedListener: ValueEventListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // Lobby-sync work (players extraction + cached dispatch) runs on ONE thread:
    // Firebase delivers snapshots in order, but bgScope is Dispatchers.Default
    // (multi-threaded), so a stale snapshot's coroutine could finish AFTER a
    // fresh one and overwrite fresh presence with stale `online=false` — the
    // host would see the "Reconnecting..." pill flap with zero socket drops.
    private val lobbySyncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    private var activeRoomRef: DatabaseReference? = null
    private var activePlayerPresenceRef: DatabaseReference? = null
    private var statusRef: DatabaseReference? = null
    private var statusListener: ValueEventListener? = null
    private var hostIdRef: DatabaseReference? = null
    private var hostIdListener: ValueEventListener? = null
    private var hostSeatRef: DatabaseReference? = null
    private var hostSeatListener: ValueEventListener? = null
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
    private var movesRef: DatabaseReference? = null
    private var movesListener: ChildEventListener? = null
    private var swapReqRef: DatabaseReference? = null
    private var swapReqListener: ValueEventListener? = null
    private var quickChatRef: DatabaseReference? = null
    private var quickChatListener: ValueEventListener? = null
    private var privateHandRef: DatabaseReference? = null
    private var privateHandListener: ValueEventListener? = null
    private var lastActionRef: DatabaseReference? = null
    private var lastActionListener: ChildEventListener? = null
    private var actionRejectionsRef: DatabaseReference? = null
    private var actionRejectionsListener: ChildEventListener? = null
    private var alertsRef: DatabaseReference? = null
    private var alertsListener: ChildEventListener? = null

    private val seenAlertKeys = HashSet<String>()
    private val seenMoveKeys = HashSet<String>()
    private var listenStartedServerMs: Long = 0L
    private var lastSeenQuickChatId: String? = null
    private var lastDispatchedStateJson: String? = null
    private var dismissedNotified = AtomicBoolean(false)

    @Volatile private var activeRoomCode: String = ""
    @Volatile private var currentPlayerId: String = ""
    @Volatile private var currentIsHost: Boolean = false
    @Volatile private var currentLocalSeat: SeatId = SeatId.SOUTH
    @Volatile private var cachedFormat: PrivateFormat = PrivateFormat.TWO_FRIENDS_TWO_BOTS
    @Volatile private var cachedTeamXName: String = "Team X"
    @Volatile private var cachedTeamYName: String = "Team Y"
    @Volatile private var cachedHostSeat: SeatId = SeatId.SOUTH
    @Volatile private var cachedHostId: String = ""
    @Volatile private var cachedBotSeats: Set<SeatId> = setOf(SeatId.NORTH, SeatId.EAST)
    @Volatile private var cachedPlayers: Map<SeatId, String> = emptyMap()
    @Volatile private var cachedPresence: Map<SeatId, Boolean> = emptyMap()
    @Volatile private var cachedAvatars: Map<SeatId, String> = emptyMap()
    @Volatile private var cachedPlayerIdsBySeat: Map<SeatId, String> = emptyMap()

    fun currentServerTimeMs(): Long = System.currentTimeMillis() + serverTimeOffsetMs

    /**
     * Silently ensures an anonymous Firebase Auth session before online room
     * operations, so Realtime Database rules can require authentication later.
     * Never blocks play: proceeds immediately when already signed in, and on
     * BOTH success and failure (or after [AUTH_TIMEOUT_MS]) otherwise — while
     * rules are not yet deployed, auth must not break online rooms. No UI and
     * no uid/token logging; the continuation runs exactly once.
     */
    private fun ensureAnonymousSignIn(continuation: () -> Unit) {
        val proceeded = AtomicBoolean(false)
        fun proceedOnce() {
            if (proceeded.compareAndSet(false, true)) {
                continuation()
            }
        }
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                proceedOnce()
                return
            }
            val auth = FirebaseAuth.getInstance()
            if (auth.currentUser != null) {
                proceedOnce()
                return
            }
            mainHandler.postDelayed({ proceedOnce() }, AUTH_TIMEOUT_MS)
            auth.signInAnonymously().addOnCompleteListener { proceedOnce() }
        }.onFailure { proceedOnce() }
    }

    private fun getOrCreatePlayerToken(): String? {
        return runCatching {
            val preferences = context.getSharedPreferences("dak_device_identity_prefs", Context.MODE_PRIVATE)
            preferences.getString("player_token", null)?.takeIf { it.isNotBlank() }?.let { return@runCatching it }
            val token = UUID.randomUUID().toString()
            if (preferences.edit().putString("player_token", token).commit()) token else null
        }.getOrNull()
    }

    private fun isRoomExpired(snapshot: DataSnapshot): Boolean {
        val expiresAt = snapshot.child("expiresAt").getValue(Long::class.java)
            ?: snapshot.child("createdAt").getValue(Long::class.java)?.plus(ROOM_EXPIRY_MS)
            ?: return false
        return expiresAt <= currentServerTimeMs()
    }

    fun createRoom(
        hostId: String,
        hostName: String,
        avatarBase64: String? = null,
        format: PrivateFormat,
        teamXName: String,
        teamYName: String,
        onCreated: (String) -> Unit,
    ) {
        ensureAnonymousSignIn {
            createRoomInternal(hostId, hostName, avatarBase64, format, teamXName, teamYName, onCreated)
        }
    }

    private fun createRoomInternal(
        hostId: String,
        hostName: String,
        avatarBase64: String? = null,
        format: PrivateFormat,
        teamXName: String,
        teamYName: String,
        onCreated: (String) -> Unit,
    ) {
        val playerToken = getOrCreatePlayerToken()
        if (playerToken == null) {
            onError("Unable to securely save this device's room token")
            return
        }
        val cleanHostName = hostName.trim().ifBlank { "Host" }
        val mode = if (format == PrivateFormat.FOUR_FRIENDS) "4_HUMANS" else "2_HUMANS_2_BOTS"

        val roomsDb = db ?: run {
            onError("Online play is unavailable right now (Firebase could not start).")
            return
        }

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
                "appVersionCode" to BuildConfig.VERSION_CODE,
                "playerToken" to playerToken,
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

        val attemptedCodes = mutableSetOf<String>()
        fun attemptCreate(retriesRemaining: Int) {
            if (completed.get()) return
            var code = Random.nextInt(1000, 10000).toString()
            while (!attemptedCodes.add(code)) {
                code = Random.nextInt(1000, 10000).toString()
            }
            val ref = roomsDb.child(code)
            val createdAt = currentServerTimeMs()
            val roomData = mapOf(
                "hostId" to hostId,
                "hostSeat" to SeatId.SOUTH.name,
                "mode" to mode,
                "status" to "LOBBY",
                "appVersionCode" to BuildConfig.VERSION_CODE,
                "teamXName" to teamXName.ifBlank { "Team X" },
                "teamYName" to teamYName.ifBlank { "Team Y" },
                "createdAt" to createdAt,
                "expiresAt" to createdAt + ROOM_EXPIRY_MS,
                "players" to initialPlayers,
            )

            try {
                ref.runTransaction(object : Transaction.Handler {
                    override fun doTransaction(currentData: MutableData): Transaction.Result {
                        val existing = currentData.value
                        val status = currentData.child("status").getValue(String::class.java)
                        val existingExpiresAt = currentData.child("expiresAt").getValue(Long::class.java)
                            ?: currentData.child("createdAt").getValue(Long::class.java)?.plus(ROOM_EXPIRY_MS)
                        val isActive = existing != null &&
                            status != "DISMISSED" &&
                            (existingExpiresAt == null || existingExpiresAt > createdAt)
                        if (isActive) return Transaction.abort()
                        currentData.value = roomData
                        return Transaction.success(currentData)
                    }

                    override fun onComplete(
                        error: DatabaseError?,
                        committed: Boolean,
                        currentData: DataSnapshot?,
                    ) {
                        if (completed.get()) return
                        when {
                            error != null -> {
                                if (completed.compareAndSet(false, true)) {
                                    mainHandler.removeCallbacks(timeoutRunnable)
                                    onError(error.message)
                                }
                            }
                            committed -> {
                                if (!completed.compareAndSet(false, true)) return
                                mainHandler.removeCallbacks(timeoutRunnable)
                                cachedHostId = hostId
                                cachedHostSeat = SeatId.SOUTH
                                cachedBotSeats = if (mode == "4_HUMANS") emptySet() else setOf(SeatId.NORTH, SeatId.EAST)
                                listenToRoom(code, isHost = true, localSeat = SeatId.SOUTH, playerId = hostId)
                                onCreated(code)
                            }
                            retriesRemaining > 0 -> attemptCreate(retriesRemaining - 1)
                            else -> {
                                if (completed.compareAndSet(false, true)) {
                                    mainHandler.removeCallbacks(timeoutRunnable)
                                    onError("Unable to generate a unique room code after 5 retries")
                                }
                            }
                        }
                    }
                }, false)
            } catch (e: Exception) {
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onError(e.localizedMessage ?: e.message ?: e.toString())
                }
            }
        }

        attemptCreate(retriesRemaining = 5)
    }

    fun joinRoom(
        code: String,
        playerId: String,
        playerName: String,
        avatarBase64: String? = null,
        onJoined: (assignedSeat: SeatId, hostSeat: SeatId, hostId: String) -> Unit,
    ) {
        ensureAnonymousSignIn {
            joinRoomInternal(code, playerId, playerName, avatarBase64, onJoined)
        }
    }

    private fun joinRoomInternal(
        code: String,
        playerId: String,
        playerName: String,
        avatarBase64: String? = null,
        onJoined: (assignedSeat: SeatId, hostSeat: SeatId, hostId: String) -> Unit,
    ) {
        val cleanCode = code.trim()
        if (cleanCode.length != 4 || cleanCode.any { !it.isDigit() }) {
            onError("Enter a valid 4-digit Room Code")
            return
        }
        val playerToken = getOrCreatePlayerToken()
        if (playerToken == null) {
            onError("Unable to securely save this device's room token")
            return
        }
        val cleanPlayerName = playerName.trim().ifBlank { "Friend" }
        val roomsDb = db ?: run {
            onError("Online play is unavailable right now (Firebase could not start).")
            return
        }
        val ref = roomsDb.child(cleanCode)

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

                if (isRoomExpired(snap)) {
                    ref.removeValue()
                    if (completed.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        onError("Room #$cleanCode has expired")
                    }
                    return@addOnSuccessListener
                }

                val roomVersionCode = snap.child("appVersionCode").getValue(Int::class.java) ?: 0
                if (roomVersionCode != BuildConfig.VERSION_CODE) {
                    if (completed.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        val msg = if (BuildConfig.VERSION_CODE < roomVersionCode) {
                            "Room #$cleanCode requires a newer version of DAK (v$roomVersionCode vs your v${BuildConfig.VERSION_CODE}). Please tap Update App to update on Google Play."
                        } else if (roomVersionCode <= 0) {
                            "Room #$cleanCode was created on an older version of DAK. All players must update the app on Google Play to play together."
                        } else {
                            "Room #$cleanCode is running an older version of DAK (v$roomVersionCode vs your v${BuildConfig.VERSION_CODE}). All players must update the app on Google Play."
                        }
                        onVersionMismatch(msg)
                    }
                    return@addOnSuccessListener
                }

                val mode = snap.child("mode").getValue(String::class.java) ?: "2_HUMANS_2_BOTS"
                val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
                val hostId = snap.child("hostId").getValue(String::class.java).orEmpty()
                val hostSeatName = snap.child("hostSeat").getValue(String::class.java)
                val parsedHostSeat = hostSeatName?.let { runCatching { SeatId.valueOf(it) }.getOrNull() } ?: SeatId.SOUTH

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
                    val storedPlayerToken = existingSelf.child("playerToken").getValue(String::class.java)
                    if (storedPlayerToken != playerToken) {
                        if (completed.compareAndSet(false, true)) {
                            mainHandler.removeCallbacks(timeoutRunnable)
                            onError("This device is not authorized to reclaim that seat")
                        }
                        return@addOnSuccessListener
                    }
                    val seatName = existingSelf.child("seatName").getValue(String::class.java) ?: SeatId.WEST.name
                    val assignedSeat = runCatching { SeatId.valueOf(seatName) }.getOrDefault(SeatId.WEST)
                    val playerRef = ref.child("players").child(playerId)
                    val rejoinUpdates = mutableMapOf<String, Any?>(
                        "name" to cleanPlayerName,
                        "online" to true,
                        "disconnectedAt" to null,
                        "appVersionCode" to BuildConfig.VERSION_CODE,
                        "avatarBase64" to avatarBase64?.takeIf { it.isNotBlank() },
                    )
                    playerRef.updateChildren(rejoinUpdates).addOnSuccessListener {
                        if (!completed.compareAndSet(false, true)) return@addOnSuccessListener
                        mainHandler.removeCallbacks(timeoutRunnable)
                        cachedHostId = hostId
                        cachedHostSeat = parsedHostSeat
                        onJoined(assignedSeat, parsedHostSeat, hostId)
                        listenToRoom(cleanCode, isHost = (hostId == playerId), localSeat = assignedSeat, playerId = playerId)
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

                // 2. Find an open seat (checks ALL 4 seats because host/humans can move freely in Lobby!)
                val occupiedSeats = mutableSetOf<SeatId>()
                val botKeysBySeat = mutableMapOf<SeatId, String>()
                for (child in playersSnap.children) {
                    val pid = child.key ?: continue
                    val parsed = parseSeatSnapshot(child) ?: continue
                    val isBot = child.child("isBot").getValue(Boolean::class.java) ?: pid.startsWith("bot_")
                    occupiedSeats.add(parsed)
                    if (isBot) {
                        botKeysBySeat[parsed] = pid
                    }
                }

                val preferredOrder = listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST, SeatId.SOUTH)
                val openSeat = preferredOrder.firstOrNull { it !in occupiedSeats }
                if (openSeat == null) {
                    if (completed.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        onError("Room #$cleanCode is full")
                    }
                    return@addOnSuccessListener
                }

                // Enforce max 2 humans in 2_HUMANS_2_BOTS
                val humanCount = playersSnap.children.count { child ->
                    val pid = child.key.orEmpty()
                    !(child.child("isBot").getValue(Boolean::class.java) ?: pid.startsWith("bot_"))
                }
                if (mode == "2_HUMANS_2_BOTS" && humanCount >= 2) {
                    if (completed.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        onError("Room #$cleanCode is full (2 Humans + 2 Bots)")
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
                    "appVersionCode" to BuildConfig.VERSION_CODE,
                    "playerToken" to playerToken,
                )
                if (!avatarBase64.isNullOrBlank()) {
                    playerData["avatarBase64"] = avatarBase64
                }
                playerRef.setValue(playerData).addOnSuccessListener {
                    if (!completed.compareAndSet(false, true)) return@addOnSuccessListener
                    mainHandler.removeCallbacks(timeoutRunnable)
                    cachedHostId = hostId
                    cachedHostSeat = parsedHostSeat
                    onJoined(openSeat, parsedHostSeat, hostId)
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
        onResult: (
            isActive: Boolean,
            status: String,
            isDismissed: Boolean,
            dismissReason: String?,
            seat: SeatId?,
            hostId: String?,
            hostSeat: SeatId?,
        ) -> Unit,
    ) {
        ensureAnonymousSignIn {
            checkRoomActiveInternal(code, playerId, onResult)
        }
    }

    private fun checkRoomActiveInternal(
        code: String,
        playerId: String,
        onResult: (
            isActive: Boolean,
            status: String,
            isDismissed: Boolean,
            dismissReason: String?,
            seat: SeatId?,
            hostId: String?,
            hostSeat: SeatId?,
        ) -> Unit,
    ) {
        val cleanCode = code.trim()
        if (cleanCode.length != 4) {
            onResult(false, "", false, null, null, null, null)
            return
        }
        val roomsDb = db ?: run {
            onResult(false, "", false, null, null, null, null)
            return
        }
        val completed = AtomicBoolean(false)
        val timeoutRunnable = Runnable {
            if (completed.compareAndSet(false, true)) {
                onResult(false, "", false, null, null, null, null)
            }
        }
        mainHandler.postDelayed(timeoutRunnable, 6_000L)

        runCatching {
            roomsDb.child(cleanCode).get()
                .addOnSuccessListener { snap ->
                    if (!completed.compareAndSet(false, true)) return@addOnSuccessListener
                    mainHandler.removeCallbacks(timeoutRunnable)
                    if (!snap.exists()) {
                        onResult(false, "", false, null, null, null, null)
                        return@addOnSuccessListener
                    }
                    val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
                    if (status == "DISMISSED") {
                        val reason = snap.child("dismissReason").getValue(String::class.java)
                            ?.takeIf { it.isNotBlank() } ?: "Match was dismissed"
                        onResult(false, status, true, reason, null, null, null)
                        return@addOnSuccessListener
                    }
                    val playerSnap = snap.child("players").child(playerId)
                    if (!playerSnap.exists()) {
                        onResult(false, status, false, null, null, null, null)
                        return@addOnSuccessListener
                    }
                    val seat = parseSeatSnapshot(playerSnap)
                    val hostId = snap.child("hostId").getValue(String::class.java)
                    val hostSeat = snap.child("hostSeat").getValue(String::class.java)
                        ?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                    onResult(true, status, false, null, seat, hostId, hostSeat)
                }
                .addOnFailureListener {
                    if (!completed.compareAndSet(false, true)) return@addOnFailureListener
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onResult(false, "", false, null, null, null, null)
                }
        }.onFailure {
            if (completed.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                onResult(false, "", false, null, null, null, null)
            }
        }
    }

    data class RejoinRoomPayload(
        val status: String,
        val isHost: Boolean,
        val localSeat: SeatId,
        val hostSeat: SeatId,
        val hostId: String,
        val stateJson: String?,
        val handsBySeatJson: Map<SeatId, String>,
        val moves: List<Pair<Long, String>>,
        val authorityHiddenTrumpCode: String?,
        val format: PrivateFormat,
        val teamX: String,
        val teamY: String,
        val players: Map<SeatId, String>,
        val presence: Map<SeatId, Boolean>,
        val avatars: Map<SeatId, String>,
        val playerIdsBySeat: Map<SeatId, String>,
        val botSeats: Set<SeatId>,
    )

    /**
     * Unified Host / Client rejoin & background-resume snapshot loader.
     * Respects `hostId` on the server so a migrating host is never overwritten!
     */
    fun rejoinRoom(
        code: String,
        playerId: String,
        playerName: String,
        avatarBase64: String? = null,
        onRejoined: (RejoinRoomPayload) -> Unit,
    ) {
        ensureAnonymousSignIn {
            rejoinRoomInternal(code, playerId, playerName, avatarBase64, onRejoined)
        }
    }

    private fun rejoinRoomInternal(
        code: String,
        playerId: String,
        playerName: String,
        avatarBase64: String? = null,
        onRejoined: (RejoinRoomPayload) -> Unit,
    ) {
        val cleanCode = code.trim()
        val playerToken = getOrCreatePlayerToken()
        if (playerToken == null) {
            onError("Unable to securely save this device's room token")
            return
        }
        val roomsDb = db ?: run {
            onError("Online play is unavailable right now (Firebase could not start).")
            return
        }
        val ref = roomsDb.child(cleanCode)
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
            if (isRoomExpired(snap)) {
                ref.removeValue()
                onError("Room #$cleanCode has expired")
                return@addOnSuccessListener
            }
            val roomVersionCode = snap.child("appVersionCode").getValue(Int::class.java) ?: 0
            if (roomVersionCode != BuildConfig.VERSION_CODE) {
                val msg = if (BuildConfig.VERSION_CODE < roomVersionCode) {
                    "Room #$cleanCode requires a newer version of DAK (v$roomVersionCode vs your v${BuildConfig.VERSION_CODE}). Please tap Update App to update on Google Play."
                } else {
                    "Room #$cleanCode is running an older version of DAK. All players must update the app on Google Play."
                }
                onVersionMismatch(msg)
                return@addOnSuccessListener
            }
            val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
            if (status == "DISMISSED") {
                val reason = snap.child("dismissReason").getValue(String::class.java) ?: "Match was dismissed"
                onRoomDismissed(reason)
                return@addOnSuccessListener
            }

            val playerSnapshot = snap.child("players").child(playerId)
            if (!playerSnapshot.exists() ||
                playerSnapshot.child("playerToken").getValue(String::class.java) != playerToken
            ) {
                onError("This device is not authorized to reclaim that seat")
                return@addOnSuccessListener
            }

            val serverHostId = snap.child("hostId").getValue(String::class.java).orEmpty()
            val actualIsHost = serverHostId == playerId
            val extracted = extractPlayersAndPresence(snap.child("players"))
            val mySeat = extracted.playerIdsBySeat.entries.firstOrNull { it.value == playerId }?.key
                ?: snap.child("players").child(playerId).let(::parseSeatSnapshot)
                ?: SeatId.SOUTH
            val hostSeatFromIds = extracted.playerIdsBySeat.entries.firstOrNull { it.value == serverHostId }?.key
            val serverHostSeat = hostSeatFromIds
                ?: snap.child("hostSeat").getValue(String::class.java)?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                ?: SeatId.SOUTH

            val cleanName = playerName.trim().ifBlank { "Player" }
            ref.child("players").child(playerId).updateChildren(
                mapOf(
                    "name" to cleanName,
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
            val authorityHiddenTrump = snap.child("authorityHiddenTrump").getValue(String::class.java)
                ?.takeIf { it.isNotBlank() && it != "null" }

            val handsMap = mutableMapOf<SeatId, String>()
            for (seat in SeatId.entries) {
                snap.child("privateHands").child(seat.name).getValue(String::class.java)?.let {
                    handsMap[seat] = it
                }
            }

            val movesList = mutableListOf<Pair<Long, String>>()
            snap.child("moves").children.forEach { moveSnap ->
                val seq = moveSnap.key?.toLongOrNull() ?: 0L
                val json = moveSnap.getValue(String::class.java)
                if (!json.isNullOrBlank()) {
                    movesList.add(seq to json)
                }
            }
            movesList.sortBy { it.first }

            cachedHostId = serverHostId
            cachedHostSeat = serverHostSeat
            cachedBotSeats = extracted.botSeats

            listenToRoom(cleanCode, isHost = actualIsHost, localSeat = mySeat, playerId = playerId)
            onRejoined(
                RejoinRoomPayload(
                    status = status,
                    isHost = actualIsHost,
                    localSeat = mySeat,
                    hostSeat = serverHostSeat,
                    hostId = serverHostId,
                    stateJson = stateJson,
                    handsBySeatJson = handsMap,
                    moves = movesList,
                    authorityHiddenTrumpCode = authorityHiddenTrump,
                    format = format,
                    teamX = teamX,
                    teamY = teamY,
                    players = extracted.players,
                    presence = extracted.presence,
                    avatars = extracted.avatars,
                    playerIdsBySeat = extracted.playerIdsBySeat,
                    botSeats = extracted.botSeats,
                )
            )
        }.addOnFailureListener { err ->
            if (!completed.compareAndSet(false, true)) return@addOnFailureListener
            mainHandler.removeCallbacks(timeoutRunnable)
            onError(err.localizedMessage ?: err.message ?: err.toString())
        }
    }

    fun dismissRoom(code: String, reason: String) {
        if (code.length != 4) return
        val ref = db?.child(code) ?: return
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
        db?.child(code)?.child("players")?.child(playerId)?.updateChildren(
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
        if (code.length != 4) return
        val mode = if (format == PrivateFormat.FOUR_FRIENDS) "4_HUMANS" else "2_HUMANS_2_BOTS"
        val ref = db?.child(code) ?: return
        ref.get().addOnSuccessListener { snap ->
            if (!snap.exists()) return@addOnSuccessListener
            val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
            if (status != "LOBBY") return@addOnSuccessListener

            val updates = mutableMapOf<String, Any?>(
                "mode" to mode,
                "teamXName" to teamXName.ifBlank { "Team X" },
                "teamYName" to teamYName.ifBlank { "Team Y" },
                "players/$hostId/name" to hostName.ifBlank { "Host" },
            )

            val playersSnap = snap.child("players")
            val humanSeats = mutableSetOf<SeatId>()
            val existingBots = mutableListOf<String>()
            for (child in playersSnap.children) {
                val pid = child.key ?: continue
                val isBot = child.child("isBot").getValue(Boolean::class.java) ?: pid.startsWith("bot_")
                val seat = parseSeatSnapshot(child)
                if (isBot) {
                    existingBots.add(pid)
                } else if (seat != null) {
                    humanSeats.add(seat)
                }
            }
            existingBots.forEach { botKey ->
                updates["players/$botKey"] = null
            }
            if (mode == "2_HUMANS_2_BOTS") {
                val preferredBotSeats = listOf(SeatId.NORTH, SeatId.EAST, SeatId.WEST, SeatId.SOUTH)
                    .filter { it !in humanSeats }
                    .take(2)
                preferredBotSeats.forEachIndexed { idx, seat ->
                    val botKey = if (idx == 0) "bot_1" else "bot_2"
                    updates["players/$botKey"] = mapOf(
                        "name" to "Bot",
                        "seat" to seat.seatIndex,
                        "seatName" to seat.name,
                        "online" to true,
                        "isBot" to true,
                    )
                }
            }
            ref.updateChildren(updates)
        }
    }

    /**
     * Moves `playerId` cleanly into an empty seat or swaps with a Bot seat in Lobby.
     * Blocked once `status != "LOBBY"`.
     */
    fun moveSeatInLobby(
        code: String,
        playerId: String,
        toSeat: SeatId,
        onResult: (moved: Boolean, occupiedByHumanId: String?, occupiedByHumanSeat: SeatId?) -> Unit,
    ) {
        if (code.length != 4) {
            onResult(false, null, null)
            return
        }
        val ref = db?.child(code) ?: run {
            onResult(false, null, null)
            return
        }
        ref.get().addOnSuccessListener { snap ->
            if (!snap.exists()) {
                onResult(false, null, null)
                return@addOnSuccessListener
            }
            val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
            if (status != "LOBBY") {
                onResult(false, null, null)
                return@addOnSuccessListener
            }

            val hostId = snap.child("hostId").getValue(String::class.java).orEmpty()
            val playersSnap = snap.child("players")
            val selfSnap = playersSnap.child(playerId)
            val fromSeat = parseSeatSnapshot(selfSnap)
            if (fromSeat == null || fromSeat == toSeat) {
                onResult(false, null, null)
                return@addOnSuccessListener
            }

            var targetKey: String? = null
            var targetIsBot = false
            for (child in playersSnap.children) {
                val pid = child.key ?: continue
                if (pid == playerId) continue
                val seat = parseSeatSnapshot(child) ?: continue
                if (seat == toSeat) {
                    targetKey = pid
                    targetIsBot = child.child("isBot").getValue(Boolean::class.java) ?: pid.startsWith("bot_")
                    break
                }
            }

            if (targetKey != null && !targetIsBot) {
                onResult(false, targetKey, toSeat)
                return@addOnSuccessListener
            }

            val updates = mutableMapOf<String, Any?>(
                "players/$playerId/seat" to toSeat.seatIndex,
                "players/$playerId/seatName" to toSeat.name,
            )
            if (playerId == hostId) {
                updates["hostSeat"] = toSeat.name
            }
            if (targetKey != null && targetIsBot) {
                updates["players/$targetKey/seat"] = fromSeat.seatIndex
                updates["players/$targetKey/seatName"] = fromSeat.name
            }
            ref.updateChildren(updates)
                .addOnSuccessListener {
                    if (playerId == currentPlayerId) {
                        updateLocalSeatListener(toSeat)
                    }
                    onResult(true, null, null)
                }
                .addOnFailureListener {
                    onResult(false, null, null)
                }
        }.addOnFailureListener {
            onResult(false, null, null)
        }
    }

    fun sendSwapRequest(code: String, targetPlayerId: String, request: PendingSeatSwapRequest) {
        if (code.length != 4 || targetPlayerId.isBlank()) return
        db?.child(code)?.child("swapRequests")?.child(targetPlayerId)?.setValue(
            mapOf(
                "requestId" to request.requestId,
                "fromSeat" to request.fromSeat.name,
                "toSeat" to request.toSeat.name,
                "fromPlayerId" to request.fromPlayerId,
                "fromPlayerName" to request.fromPlayerName,
            )
        )
    }

    fun clearSwapRequest(code: String, targetPlayerId: String) {
        if (code.length != 4 || targetPlayerId.isBlank()) return
        db?.child(code)?.child("swapRequests")?.child(targetPlayerId)?.removeValue()
    }

    fun acceptSwapRequest(
        code: String,
        targetPlayerId: String,
        request: PendingSeatSwapRequest,
        onDone: (Boolean) -> Unit,
    ) {
        if (code.length != 4) {
            onDone(false)
            return
        }
        val ref = db?.child(code) ?: run {
            onDone(false)
            return
        }
        ref.get().addOnSuccessListener { snap ->
            if (!snap.exists()) {
                onDone(false)
                return@addOnSuccessListener
            }
            val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
            if (status != "LOBBY") {
                onDone(false)
                return@addOnSuccessListener
            }
            val hostId = snap.child("hostId").getValue(String::class.java).orEmpty()
            val playersSnap = snap.child("players")
            val fromSeatNow = parseSeatSnapshot(playersSnap.child(request.fromPlayerId))
            val targetSeatNow = parseSeatSnapshot(playersSnap.child(targetPlayerId))
            if (fromSeatNow == null || targetSeatNow == null || fromSeatNow == targetSeatNow) {
                ref.child("swapRequests").child(targetPlayerId).removeValue()
                onDone(false)
                return@addOnSuccessListener
            }
            val updates = mutableMapOf<String, Any?>(
                "players/${request.fromPlayerId}/seat" to targetSeatNow.seatIndex,
                "players/${request.fromPlayerId}/seatName" to targetSeatNow.name,
                "players/$targetPlayerId/seat" to fromSeatNow.seatIndex,
                "players/$targetPlayerId/seatName" to fromSeatNow.name,
                "swapRequests/$targetPlayerId" to null,
            )
            if (request.fromPlayerId == hostId) {
                updates["hostSeat"] = targetSeatNow.name
            } else if (targetPlayerId == hostId) {
                updates["hostSeat"] = fromSeatNow.name
            }
            ref.updateChildren(updates)
                .addOnSuccessListener { onDone(true) }
                .addOnFailureListener { onDone(false) }
        }.addOnFailureListener { onDone(false) }
    }

    fun shuffleSeatsInLobby(code: String, onDone: (Boolean) -> Unit = {}) {
        if (code.length != 4) {
            onDone(false)
            return
        }
        val ref = db?.child(code) ?: run {
            onDone(false)
            return
        }
        ref.get().addOnSuccessListener { snap ->
            if (!snap.exists()) {
                onDone(false)
                return@addOnSuccessListener
            }
            val status = snap.child("status").getValue(String::class.java) ?: "LOBBY"
            if (status != "LOBBY") {
                onDone(false)
                return@addOnSuccessListener
            }
            val hostId = snap.child("hostId").getValue(String::class.java).orEmpty()
            val playerKeys = snap.child("players").children.mapNotNull { it.key }
            if (playerKeys.size < 2) {
                onDone(false)
                return@addOnSuccessListener
            }
            val shuffledSeats = SeatId.entries.shuffled()
            val updates = mutableMapOf<String, Any?>("swapRequests" to null)
            playerKeys.forEachIndexed { idx, pid ->
                val seat = shuffledSeats[idx % shuffledSeats.size]
                updates["players/$pid/seat"] = seat.seatIndex
                updates["players/$pid/seatName"] = seat.name
                if (pid == hostId) {
                    updates["hostSeat"] = seat.name
                }
            }
            ref.updateChildren(updates)
                .addOnSuccessListener { onDone(true) }
                .addOnFailureListener { onDone(false) }
        }.addOnFailureListener { onDone(false) }
    }

    fun markMatchStarted(code: String, hostId: String) {
        val ref = db?.child(code) ?: return
        ref.onDisconnect().cancel()
        val hostRef = ref.child("players").child(hostId)
        hostRef.onDisconnect().updateChildren(
            mapOf(
                "online" to false,
                "disconnectedAt" to ServerValue.TIMESTAMP,
            )
        )
        hostRef.updateChildren(mapOf("online" to true, "disconnectedAt" to null))
        ref.updateChildren(
            mapOf(
                "status" to "PLAYING",
                "swapRequests" to null,
            )
        )
    }

    fun clearMovesForNewRound(code: String) {
        if (code.length != 4) return
        db?.child(code)?.updateChildren(
            mapOf(
                "moves" to null,
                "authorityHiddenTrump" to null,
            )
        )
    }

    fun appendMove(code: String, seq: Long, moveJson: String) {
        if (code.length != 4) return
        val key = seq.toString().padStart(10, '0')
        db?.child(code)?.child("moves")?.child(key)?.setValue(moveJson)
    }

    fun storeAuthorityHiddenTrump(code: String, cardCode: String?) {
        if (code.length != 4) return
        db?.child(code)?.child("authorityHiddenTrump")?.setValue(cardCode)
    }

    /**
     * Atomic Firebase transaction claiming Host role if the current `hostId` is still `expectedOldHostId`.
     */
    fun tryMigrateHost(
        code: String,
        expectedOldHostId: String,
        newHostId: String,
        newHostSeat: SeatId,
        onResult: (success: Boolean, authorityHiddenTrumpCode: String?, moves: List<Pair<Long, String>>) -> Unit,
    ) {
        ensureAnonymousSignIn {
            tryMigrateHostInternal(code, expectedOldHostId, newHostId, newHostSeat, onResult)
        }
    }

    private fun tryMigrateHostInternal(
        code: String,
        expectedOldHostId: String,
        newHostId: String,
        newHostSeat: SeatId,
        onResult: (success: Boolean, authorityHiddenTrumpCode: String?, moves: List<Pair<Long, String>>) -> Unit,
    ) {
        if (code.length != 4 || newHostId.isBlank()) {
            onResult(false, null, emptyList())
            return
        }
        val ref = db?.child(code) ?: run {
            onResult(false, null, emptyList())
            return
        }
        ref.child("hostId").runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                val cur = currentData.getValue(String::class.java).orEmpty()
                if (expectedOldHostId.isNotBlank() && cur != expectedOldHostId && cur != newHostId) {
                    return Transaction.abort()
                }
                currentData.value = newHostId
                return Transaction.success(currentData)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {
                val finalHost = currentData?.getValue(String::class.java)
                if (error != null || (!committed && finalHost != newHostId)) {
                    onResult(false, null, emptyList())
                    return
                }
                val updates = mutableMapOf<String, Any?>(
                    "hostId" to newHostId,
                    "hostSeat" to newHostSeat.name,
                    "players/$newHostId/online" to true,
                    "players/$newHostId/disconnectedAt" to null,
                )
                if (expectedOldHostId.isNotBlank() && expectedOldHostId != newHostId) {
                    updates["players/$expectedOldHostId/online"] = false
                }
                ref.updateChildren(updates).addOnCompleteListener {
                    ref.get().addOnSuccessListener { snap ->
                        val hiddenCode = snap.child("authorityHiddenTrump").getValue(String::class.java)
                            ?.takeIf { it.isNotBlank() && it != "null" }
                        val movesList = mutableListOf<Pair<Long, String>>()
                        snap.child("moves").children.forEach { m ->
                            val seq = m.key?.toLongOrNull() ?: 0L
                            val json = m.getValue(String::class.java)
                            if (!json.isNullOrBlank()) movesList.add(seq to json)
                        }
                        movesList.sortBy { it.first }
                        switchToHostRole(code, newHostId, newHostSeat)
                        onResult(true, hiddenCode, movesList)
                    }.addOnFailureListener {
                        switchToHostRole(code, newHostId, newHostSeat)
                        onResult(true, null, emptyList())
                    }
                }
            }
        })
    }

    private fun switchToHostRole(code: String, newHostId: String, newHostSeat: SeatId) {
        val ref = activeRoomRef ?: db?.child(code) ?: return
        currentIsHost = true
        currentLocalSeat = newHostSeat
        cachedHostId = newHostId
        cachedHostSeat = newHostSeat

        gameStateListener?.let { gameStateRef?.removeEventListener(it) }
        gameStateListener = null
        gameStateRef = null
        privateHandListener?.let { privateHandRef?.removeEventListener(it) }
        privateHandListener = null
        privateHandRef = null
        movesListener?.let { movesRef?.removeEventListener(it) }
        movesListener = null
        movesRef = null

        actionRejectionsListener?.let { actionRejectionsRef?.removeEventListener(it) }
        actionRejectionsListener = null
        actionRejectionsRef = null

        attachHostActionListener(ref)
    }

    /**
     * Host writes ONLY the changed child nodes (`gameState` checkpoint + changed `privateHands`),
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
        db?.child(code)?.updateChildren(updates)
    }

    fun sendPacket(code: String, key: String, jsonPayload: String) {
        db?.child(code)?.child("lastAction")?.child(key)?.setValue(jsonPayload)
    }

    /**
     * Host -> one guest: a rejected move, with the reason.
     * Written under `actionRejections/{pushKey}`; the addressed guest reads
     * it once and deletes it, mirroring the guest -> host `lastAction`
     * channel. Other seats ignore it by seat. Covered by the generic
     * `$node` rule in `database.rules.json`, like `lastAction`/`moves`.
     */
    fun sendActionRejected(code: String, seat: SeatId, rejectedSeq: Long, reason: String) {
        if (code.length != 4) return
        val json = DakSyncCodec.encodeActionRejected(seat, rejectedSeq, reason)
        db?.child(code)?.child("actionRejections")?.push()?.setValue(json)
    }

    fun sendQuickChat(code: String, chatId: String, seat: SeatId, text: String) {
        if (code.length != 4) return
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        db?.child(code)?.child("quickChat")?.setValue(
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
        db?.child(code)?.child("alerts")?.push()?.setValue(payload)
    }

    fun updateLocalSeatListener(newSeat: SeatId) {
        if (currentLocalSeat == newSeat) return
        currentLocalSeat = newSeat
        val ref = activeRoomRef ?: return
        if (!currentIsHost) {
            attachPrivateHandListener(ref, newSeat)
        }
    }

    private fun parseSeatSnapshot(child: DataSnapshot?): SeatId? {
        if (child == null || !child.exists()) return null
        val sName = child.child("seatName").getValue(String::class.java)
        val sIdx = child.child("seat").getValue(Int::class.java)
        return sName?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
            ?: when (sIdx) {
                0 -> SeatId.SOUTH
                1 -> SeatId.EAST
                2 -> SeatId.NORTH
                3 -> SeatId.WEST
                else -> null
            }
    }

    private data class ExtractedPlayers(
        val players: Map<SeatId, String>,
        val presence: Map<SeatId, Boolean>,
        val avatars: Map<SeatId, String>,
        val playerIdsBySeat: Map<SeatId, String>,
        val botSeats: Set<SeatId>,
    )

    private fun extractPlayersAndPresence(playersSnapshot: DataSnapshot): ExtractedPlayers {
        val players = mutableMapOf<SeatId, String>()
        val presence = mutableMapOf<SeatId, Boolean>()
        val avatars = mutableMapOf<SeatId, String>()
        val idsBySeat = mutableMapOf<SeatId, String>()
        val botSeats = mutableSetOf<SeatId>()
        for (child in playersSnapshot.children) {
            val pid = child.key ?: continue
            val seat = parseSeatSnapshot(child) ?: continue
            val isBot = child.child("isBot").getValue(Boolean::class.java) ?: pid.startsWith("bot_")
            val name = child.child("name").getValue(String::class.java)?.takeIf { it.isNotBlank() }
                ?: if (isBot) "Bot" else seat.name
            val online = child.child("online").getValue(Boolean::class.java) ?: true
            val avatarB64 = child.child("avatarBase64").getValue(String::class.java)?.takeIf { it.isNotBlank() }
            players[seat] = name
            presence[seat] = online
            idsBySeat[seat] = pid
            if (isBot) {
                botSeats.add(seat)
            }
            if (avatarB64 != null) {
                avatars[seat] = avatarB64
            }
        }
        return ExtractedPlayers(players, presence, avatars, idsBySeat, botSeats)
    }

    private fun dispatchCachedLobbySync() {
        val resolvedHostSeat = cachedPlayerIdsBySeat.entries
            .firstOrNull { it.value == cachedHostId }?.key
            ?: cachedHostSeat
        cachedHostSeat = resolvedHostSeat
        onLobbyPlayersChanged(
            cachedPlayers,
            cachedPresence,
            cachedAvatars,
            cachedPlayerIdsBySeat,
            cachedBotSeats,
            resolvedHostSeat,
            cachedHostId,
            cachedTeamXName,
            cachedTeamYName,
            cachedFormat,
        )
    }

    private fun attachHostActionListener(ref: DatabaseReference) {
        lastActionListener?.let { lastActionRef?.removeEventListener(it) }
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
    }

    private fun attachPrivateHandListener(ref: DatabaseReference, localSeat: SeatId) {
        privateHandListener?.let { privateHandRef?.removeEventListener(it) }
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

    private fun attachClientGameplayListeners(ref: DatabaseReference, localSeat: SeatId) {
        // Checkpoint listener (round start, summary, reconnect sync)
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

        // Private hand fallback listener
        attachPrivateHandListener(ref, localSeat)

        // Zero-lag compact move listener
        seenMoveKeys.clear()
        val mvRef = ref.child("moves")
        movesRef = mvRef
        val mvListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val key = snapshot.key ?: return
                if (!seenMoveKeys.add(key)) return
                val moveJson = snapshot.getValue(String::class.java) ?: return
                val seq = key.toLongOrNull() ?: 0L
                bgScope.launch {
                    onMoveAdded(seq, moveJson)
                }
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {
                snapshot.key?.let { seenMoveKeys.remove(it) }
            }
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        movesListener = mvListener
        mvRef.addChildEventListener(mvListener)

        // Host -> guest rejected-move channel (`ACTION_REJECTED` with a reason).
        // One-shot delivery, mirroring the host-side `lastAction` listener:
        // each child is removed after dispatch so a reconnect never replays it.
        val arRef = ref.child("actionRejections")
        actionRejectionsRef = arRef
        val arListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val json = snapshot.getValue(String::class.java) ?: return
                snapshot.ref.removeValue()
                bgScope.launch {
                    onActionRejected(json)
                }
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        actionRejectionsListener = arListener
        arRef.addChildEventListener(arListener)
    }

    private fun listenToRoom(
        code: String,
        isHost: Boolean,
        localSeat: SeatId,
        playerId: String,
    ) {
        disconnect()
        dismissedNotified.set(false)
        activeRoomCode = code
        currentIsHost = isHost
        currentPlayerId = playerId
        currentLocalSeat = localSeat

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
        serverOffsetRef?.addValueEventListener(offsetListener)

        val ref = db?.child(code) ?: return
        activeRoomRef = ref
        val playerPresenceRef = ref.child("players").child(playerId)
        activePlayerPresenceRef = playerPresenceRef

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
        connectedRef?.addValueEventListener(connListener)

        // 1. Targeted Status listener (LOBBY -> PLAYING -> DISMISSED)
        val stRef = ref.child("status")
        statusRef = stRef
        val stListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val status = snapshot.getValue(String::class.java) ?: return
                bgScope.launch { onRoomStatusChanged(status) }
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

        // Host ID & Seat listeners for Host Migration
        val hidRef = ref.child("hostId")
        hostIdRef = hidRef
        val hidListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val newHostId = snapshot.getValue(String::class.java) ?: return
                if (newHostId.isBlank()) return
                val prevHost = cachedHostId
                cachedHostId = newHostId
                val resolvedSeat = cachedPlayerIdsBySeat.entries
                    .firstOrNull { it.value == newHostId }?.key ?: cachedHostSeat
                cachedHostSeat = resolvedSeat
                if (prevHost.isNotBlank() && prevHost != newHostId) {
                    lobbySyncScope.launch {
                        onHostMigrated(newHostId, resolvedSeat)
                        dispatchCachedLobbySync()
                    }
                } else {
                    lobbySyncScope.launch { dispatchCachedLobbySync() }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        hostIdListener = hidListener
        hidRef.addValueEventListener(hidListener)

        val hSeatRef = ref.child("hostSeat")
        hostSeatRef = hSeatRef
        val hSeatListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val sName = snapshot.getValue(String::class.java) ?: return
                val parsed = runCatching { SeatId.valueOf(sName) }.getOrNull() ?: return
                cachedHostSeat = parsed
                lobbySyncScope.launch { dispatchCachedLobbySync() }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        hostSeatListener = hSeatListener
        hSeatRef.addValueEventListener(hSeatListener)

        // 2. Targeted Lobby Players & Settings listeners
        val mRef = ref.child("mode")
        modeRef = mRef
        val mListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val mode = snapshot.getValue(String::class.java) ?: return
                lobbySyncScope.launch {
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
                lobbySyncScope.launch {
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
                lobbySyncScope.launch {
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
                lobbySyncScope.launch {
                    val extracted = extractPlayersAndPresence(snapshot)
                    cachedPlayers = extracted.players
                    cachedPresence = extracted.presence
                    cachedAvatars = extracted.avatars
                    cachedPlayerIdsBySeat = extracted.playerIdsBySeat
                    cachedBotSeats = extracted.botSeats
                    extracted.playerIdsBySeat.entries.firstOrNull { it.value == currentPlayerId }?.key?.let { mySeat ->
                        updateLocalSeatListener(mySeat)
                    }
                    dispatchCachedLobbySync()
                }
            }
            override fun onCancelled(error: DatabaseError) = onError(error.message)
        }
        playersListener = plListener
        plRef.addValueEventListener(plListener)

        // Incoming Swap Request listener for this player
        val srRef = ref.child("swapRequests").child(playerId)
        swapReqRef = srRef
        val srListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    bgScope.launch { onSwapRequestReceived(null) }
                    return
                }
                val reqId = snapshot.child("requestId").getValue(String::class.java).orEmpty()
                val fromSeat = snapshot.child("fromSeat").getValue(String::class.java)
                    ?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                val toSeat = snapshot.child("toSeat").getValue(String::class.java)
                    ?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                val fromPid = snapshot.child("fromPlayerId").getValue(String::class.java).orEmpty()
                val fromName = snapshot.child("fromPlayerName").getValue(String::class.java).orEmpty()
                if (reqId.isNotBlank() && fromSeat != null && toSeat != null && fromPid.isNotBlank()) {
                    bgScope.launch {
                        onSwapRequestReceived(
                            PendingSeatSwapRequest(
                                requestId = reqId,
                                fromSeat = fromSeat,
                                toSeat = toSeat,
                                fromPlayerId = fromPid,
                                fromPlayerName = fromName.ifBlank { "Player" },
                            )
                        )
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        swapReqListener = srListener
        srRef.addValueEventListener(srListener)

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
            attachHostActionListener(ref)
        } else {
            attachClientGameplayListeners(ref, localSeat)
        }
    }

    fun disconnect() {
        statusListener?.let { statusRef?.removeEventListener(it) }
        hostIdListener?.let { hostIdRef?.removeEventListener(it) }
        hostSeatListener?.let { hostSeatRef?.removeEventListener(it) }
        playersListener?.let { playersRef?.removeEventListener(it) }
        modeListener?.let { modeRef?.removeEventListener(it) }
        teamXListener?.let { teamXRef?.removeEventListener(it) }
        teamYListener?.let { teamYRef?.removeEventListener(it) }
        gameStateListener?.let { gameStateRef?.removeEventListener(it) }
        movesListener?.let { movesRef?.removeEventListener(it) }
        swapReqListener?.let { swapReqRef?.removeEventListener(it) }
        quickChatListener?.let { quickChatRef?.removeEventListener(it) }
        privateHandListener?.let { privateHandRef?.removeEventListener(it) }
        lastActionListener?.let { lastActionRef?.removeEventListener(it) }
        actionRejectionsListener?.let { actionRejectionsRef?.removeEventListener(it) }
        alertsListener?.let { alertsRef?.removeEventListener(it) }
        serverOffsetListener?.let { serverOffsetRef?.removeEventListener(it) }
        connectedListener?.let { connectedRef?.removeEventListener(it) }
        runCatching { activePlayerPresenceRef?.onDisconnect()?.cancel() }
        statusListener = null
        hostIdListener = null
        hostSeatListener = null
        playersListener = null
        modeListener = null
        teamXListener = null
        teamYListener = null
        gameStateListener = null
        movesListener = null
        swapReqListener = null
        quickChatListener = null
        privateHandListener = null
        lastActionListener = null
        actionRejectionsListener = null
        alertsListener = null
        serverOffsetListener = null
        connectedListener = null
        activeRoomRef = null
        activePlayerPresenceRef = null
        statusRef = null
        hostIdRef = null
        hostSeatRef = null
        playersRef = null
        modeRef = null
        teamXRef = null
        teamYRef = null
        gameStateRef = null
        movesRef = null
        swapReqRef = null
        quickChatRef = null
        privateHandRef = null
        lastActionRef = null
        actionRejectionsRef = null
        alertsRef = null
        seenAlertKeys.clear()
        seenMoveKeys.clear()
        lastSeenQuickChatId = null
        lastDispatchedStateJson = null
        activeRoomCode = ""
        currentPlayerId = ""
        currentIsHost = false
        currentLocalSeat = SeatId.SOUTH
        cachedHostSeat = SeatId.SOUTH
        cachedHostId = ""
        cachedBotSeats = setOf(SeatId.NORTH, SeatId.EAST)
        cachedPlayers = emptyMap()
        cachedPresence = emptyMap()
        cachedAvatars = emptyMap()
        cachedPlayerIdsBySeat = emptyMap()
        dismissedNotified.set(false)
    }
}
