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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Low-latency Firebase Realtime Database Online Room Manager (`rooms/{code}`).
 *
 * Security model (P0-1..P0-4, protocol v2 — see OnlineProtocol and
 * docs/ONLINE_SECURITY.md):
 * - Identity IS the anonymous Firebase Auth uid. Online create/join/rejoin
 *   fail with a clear error when sign-in fails; there is no fallback to a
 *   forgeable locally generated id, and no plaintext reclaim token is ever
 *   written to the readable tree. Seat reclaim is bound to the uid.
 * - Guest writes are scoped to uid-owned nodes (`lastAction/{uid}/...`,
 *   `quickChat/{uid}`, `alerts/{uid}/...`, `players/{uid}`); the host
 *   derives the sender's seat from the uid path, never from packet fields.
 * - Private hands live under `private/{uid}` (own hand only); the full
 *   authoritative snapshot lives under `escrow`, readable per rules only
 *   by the host (or a seated player while the host is offline, for
 *   migration). The round seed and the hidden trump card are never sent
 *   to guests. Residual: the host device necessarily knows every hand
 *   (host-authoritative, no server) — see docs.
 * - Room codes are 6 unambiguous alphanumeric chars (~887M possibilities).
 * - Rooms carry `protocolVersion`; join accepts a supported range, not an
 *   exact app-version lock. Old-protocol rooms get a clear mismatch error.
 * - Seat claims are transactional on `seats/{SEAT}`; host migration is a
 *   transaction on `hostId`.
 */
class OnlineRoomManager(
    private val context: Context,
    private val onStateReceived: (String) -> Unit,
    private val onPrivateHandReceived: (String) -> Unit,
    private val onPacketReceived: (senderUid: String, json: String) -> Unit,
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
    private val onIdentityResolved: (uid: String) -> Unit = {},
    private val onError: (String) -> Unit,
) {
    companion object {
        private const val DATABASE_URL = "https://dak-be904-default-rtdb.asia-southeast1.firebasedatabase.app/"
        private const val CONNECTION_TIMEOUT_MS = 10_000L
        private const val AUTH_TIMEOUT_MS = 10_000L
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
    // Nested per-uid child listeners (lastAction/{uid}/..., alerts/{uid}/...)
    private val nestedListeners = mutableMapOf<String, Pair<DatabaseReference, ChildEventListener>>()
    private val seenQuickChatIds = HashSet<String>()

    private val seenAlertKeys = HashSet<String>()
    private val seenMoveKeys = HashSet<String>()
    private var listenStartedServerMs: Long = 0L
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

    /** The signed-in anonymous uid, or null when there is no session yet. */
    fun currentUid(): String? = runCatching {
        if (FirebaseApp.getApps(context).isEmpty()) null
        else FirebaseAuth.getInstance().currentUser?.uid?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * Ensures an anonymous Firebase Auth session and reports the uid.
     * The uid IS the online identity (P0-2/P0-3/P0-4): callers must fail
     * the operation when this reports null instead of falling back to a
     * locally generated, forgeable id. The continuation runs exactly once;
     * a sign-in that completes after the timeout still resolves the
     * identity for the next attempt.
     */
    private fun ensureAnonymousSignIn(continuation: (uid: String?) -> Unit) {
        val proceeded = AtomicBoolean(false)
        fun proceedOnce(uid: String?) {
            if (uid != null) onIdentityResolved(uid)
            if (proceeded.compareAndSet(false, true)) {
                continuation(uid)
            }
        }
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                proceedOnce(null)
                return
            }
            val auth = FirebaseAuth.getInstance()
            val existing = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            if (existing != null) {
                proceedOnce(existing)
                return
            }
            mainHandler.postDelayed({ proceedOnce(currentUid()) }, AUTH_TIMEOUT_MS)
            auth.signInAnonymously().addOnCompleteListener { task ->
                proceedOnce(
                    if (task.isSuccessful) {
                        task.result?.user?.uid?.takeIf { it.isNotBlank() } ?: currentUid()
                    } else {
                        null
                    },
                )
            }
        }.onFailure { proceedOnce(null) }
    }

    /** Runs [block] with the uid, or reports a clear sign-in error. */
    private fun requireUid(block: (uid: String) -> Unit) {
        ensureAnonymousSignIn { uid ->
            if (uid == null) {
                onError(
                    "Online play needs a secure guest sign-in, which failed. " +
                        "Check your internet connection and try again.",
                )
            } else {
                block(uid)
            }
        }
    }

    /**
     * Targeted multi-child read: fetches each named child of [ref]
     * individually instead of the whole room, so database rules never need
     * a whole-room read grant (which would expose private hands/escrow).
     * A failed child (e.g. rules deny escrow to a guest) arrives as null.
     */
    private fun fetchChildren(
        ref: DatabaseReference,
        names: List<String>,
        onDone: (Map<String, DataSnapshot?>) -> Unit,
    ) {
        if (names.isEmpty()) {
            onDone(emptyMap())
            return
        }
        val results = mutableMapOf<String, DataSnapshot?>()
        val remaining = AtomicInteger(names.size)
        val finished = AtomicBoolean(false)
        fun oneDone(name: String, snap: DataSnapshot?) {
            synchronized(results) { results[name] = snap }
            if (remaining.decrementAndGet() == 0 && finished.compareAndSet(false, true)) {
                onDone(synchronized(results) { results.toMap() })
            }
        }
        names.forEach { name ->
            runCatching {
                ref.child(name).get()
                    .addOnSuccessListener { snap -> oneDone(name, snap) }
                    .addOnFailureListener { oneDone(name, null) }
            }.onFailure { oneDone(name, null) }
        }
    }

    /** Public room metadata + roster, read without touching private nodes. */
    private data class RoomMeta(
        val exists: Boolean,
        val status: String,
        val hostId: String,
        val hostSeat: SeatId,
        val mode: String,
        val appVersionCode: Int,
        val protocolVersion: Int,
        val teamXName: String,
        val teamYName: String,
        val createdAt: Long?,
        val expiresAt: Long?,
        val dismissReason: String?,
        val playersSnap: DataSnapshot?,
        val seatsSnap: DataSnapshot?,
    ) {
        fun isExpired(nowMs: Long): Boolean {
            val expiry = expiresAt ?: createdAt?.plus(ROOM_EXPIRY_MS) ?: return false
            return expiry <= nowMs
        }
    }

    private fun fetchRoomMeta(
        ref: DatabaseReference,
        includeRoster: Boolean = true,
        onDone: (RoomMeta) -> Unit,
    ) {
        val names = mutableListOf(
            "status", "hostId", "hostSeat", "mode", "appVersionCode",
            "protocolVersion", "teamXName", "teamYName", "createdAt",
            "expiresAt", "dismissReason",
        )
        if (includeRoster) {
            names.add("players")
            names.add("seats")
        }
        fetchChildren(ref, names) { map ->
            fun str(name: String): String? =
                map[name]?.takeIf { it.exists() }?.getValue(String::class.java)
            fun long(name: String): Long? =
                map[name]?.takeIf { it.exists() }?.getValue(Long::class.java)
            val status = str("status")
            val hostId = str("hostId")
            onDone(
                RoomMeta(
                    exists = status != null || hostId != null,
                    status = status ?: "LOBBY",
                    hostId = hostId.orEmpty(),
                    hostSeat = str("hostSeat")?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                        ?: SeatId.SOUTH,
                    mode = str("mode") ?: "2_HUMANS_2_BOTS",
                    appVersionCode = map["appVersionCode"]?.takeIf { it.exists() }
                        ?.getValue(Int::class.java) ?: 0,
                    protocolVersion = map["protocolVersion"]?.takeIf { it.exists() }
                        ?.getValue(Int::class.java) ?: 0,
                    teamXName = str("teamXName") ?: "Team X",
                    teamYName = str("teamYName") ?: "Team Y",
                    createdAt = long("createdAt"),
                    expiresAt = long("expiresAt"),
                    dismissReason = str("dismissReason"),
                    playersSnap = map["players"]?.takeIf { it.exists() },
                    seatsSnap = map["seats"]?.takeIf { it.exists() },
                ),
            )
        }
    }

    private fun protocolMismatchMessage(code: String, roomProtocol: Int): String =
        if (roomProtocol > OnlineProtocol.MAX_SUPPORTED_PROTOCOL) {
            "Room #$code uses a newer online protocol (v$roomProtocol). " +
                "Please update DAK on Google Play to join."
        } else {
            "Room #$code was created by an older version of DAK with an " +
                "incompatible online protocol. Ask the host to update DAK " +
                "and create a new room."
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
        // The claimed hostId is ignored: identity is the auth uid (P0-2).
        requireUid { uid ->
            createRoomInternal(uid, hostName, avatarBase64, format, teamXName, teamYName, onCreated)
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

        fun fail(message: String) {
            if (completed.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                onError(message)
            }
        }

        val initialPlayers = mutableMapOf<String, Any>(
            hostId to mutableMapOf<String, Any>(
                "name" to cleanHostName,
                "seat" to 0,
                "seatName" to SeatId.SOUTH.name,
                "online" to true,
                "isBot" to false,
                "appVersionCode" to BuildConfig.VERSION_CODE,
                "joinedAt" to currentServerTimeMs(),
            ).apply {
                if (!avatarBase64.isNullOrBlank()) put("avatarBase64", avatarBase64)
            },
        )
        val initialSeats = mutableMapOf<String, Any>(SeatId.SOUTH.name to hostId)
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
            initialSeats[SeatId.NORTH.name] = "bot_north"
            initialSeats[SeatId.EAST.name] = "bot_east"
        }

        val attemptedCodes = mutableSetOf<String>()
        fun attemptCreate(retriesRemaining: Int) {
            if (completed.get()) return
            var code = OnlineProtocol.generateRoomCode()
            while (!attemptedCodes.add(code)) {
                code = OnlineProtocol.generateRoomCode()
            }
            val ref = roomsDb.child(code)
            val createdAt = currentServerTimeMs()
            val roomData = mapOf(
                "hostId" to hostId,
                "hostSeat" to SeatId.SOUTH.name,
                "mode" to mode,
                "status" to "LOBBY",
                "appVersionCode" to BuildConfig.VERSION_CODE,
                "protocolVersion" to OnlineProtocol.PROTOCOL_VERSION,
                "teamXName" to teamXName.ifBlank { "Team X" },
                "teamYName" to teamYName.ifBlank { "Team Y" },
                "createdAt" to createdAt,
                "expiresAt" to createdAt + ROOM_EXPIRY_MS,
                "players" to initialPlayers,
                "seats" to initialSeats,
            )
            // No whole-room transaction: rules must never grant a whole-room
            // read. Check the public meta first; the write itself is
            // create-only under the rules (an active room cannot be
            // overwritten), and 6-char codes make collisions negligible.
            fetchRoomMeta(ref, includeRoster = false) { meta ->
                if (completed.get()) return@fetchRoomMeta
                val isActive = meta.exists &&
                    meta.status != "DISMISSED" &&
                    !meta.isExpired(createdAt)
                if (isActive) {
                    if (retriesRemaining > 0) {
                        attemptCreate(retriesRemaining - 1)
                    } else {
                        fail("Unable to generate a unique room code after 5 retries")
                    }
                    return@fetchRoomMeta
                }
                ref.setValue(roomData)
                    .addOnSuccessListener {
                        if (!completed.compareAndSet(false, true)) return@addOnSuccessListener
                        mainHandler.removeCallbacks(timeoutRunnable)
                        cachedHostId = hostId
                        cachedHostSeat = SeatId.SOUTH
                        cachedBotSeats = if (mode == "4_HUMANS") {
                            emptySet()
                        } else {
                            setOf(SeatId.NORTH, SeatId.EAST)
                        }
                        listenToRoom(code, isHost = true, localSeat = SeatId.SOUTH, playerId = hostId)
                        onCreated(code)
                    }
                    .addOnFailureListener { err ->
                        if (retriesRemaining > 0 && !completed.get()) {
                            attemptCreate(retriesRemaining - 1)
                        } else {
                            fail(err.localizedMessage ?: err.message ?: err.toString())
                        }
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
        // The claimed playerId is ignored: identity is the auth uid (P0-2).
        requireUid { uid ->
            joinRoomInternal(code, uid, playerName, avatarBase64, onJoined)
        }
    }

    private fun joinRoomInternal(
        code: String,
        playerId: String,
        playerName: String,
        avatarBase64: String? = null,
        onJoined: (assignedSeat: SeatId, hostSeat: SeatId, hostId: String) -> Unit,
    ) {
        val cleanCode = OnlineProtocol.normalizeRoomCode(code)
        if (!OnlineProtocol.isValidRoomCode(cleanCode)) {
            onError("Enter a valid 6-character Room Code")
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

        fun fail(message: String) {
            if (completed.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                onError(message)
            }
        }
        fun succeed(assignedSeat: SeatId, hostSeat: SeatId, hostId: String) {
            if (!completed.compareAndSet(false, true)) return
            mainHandler.removeCallbacks(timeoutRunnable)
            cachedHostId = hostId
            cachedHostSeat = hostSeat
            onJoined(assignedSeat, hostSeat, hostId)
            listenToRoom(cleanCode, isHost = (hostId == playerId), localSeat = assignedSeat, playerId = playerId)
        }

        fetchRoomMeta(ref) { meta ->
            if (completed.get()) return@fetchRoomMeta
            if (!meta.exists) {
                fail("Room #$cleanCode not found")
                return@fetchRoomMeta
            }
            if (meta.isExpired(currentServerTimeMs())) {
                ref.removeValue()
                fail("Room #$cleanCode has expired")
                return@fetchRoomMeta
            }
            if (!OnlineProtocol.isProtocolCompatible(meta.protocolVersion)) {
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onVersionMismatch(protocolMismatchMessage(cleanCode, meta.protocolVersion))
                }
                return@fetchRoomMeta
            }
            if (meta.status == "DISMISSED") {
                fail(meta.dismissReason ?: "Match was dismissed")
                return@fetchRoomMeta
            }
            val playersSnap = meta.playersSnap

            // 1. Seat reclaim: the uid already owns a seat in this room.
            // No token check — rules only let this uid write players/{uid}.
            val existingSelf = playersSnap?.child(playerId)
            if (existingSelf != null && existingSelf.exists()) {
                val assignedSeat = parseSeatSnapshot(existingSelf) ?: SeatId.WEST
                val updates = mutableMapOf<String, Any?>(
                    "players/$playerId/name" to cleanPlayerName,
                    "players/$playerId/online" to true,
                    "players/$playerId/disconnectedAt" to null,
                    "players/$playerId/appVersionCode" to BuildConfig.VERSION_CODE,
                    "players/$playerId/avatarBase64" to avatarBase64?.takeIf { it.isNotBlank() },
                    // Repair the seat claim if it ever drifted.
                    "seats/${assignedSeat.name}" to playerId,
                )
                ref.updateChildren(updates)
                    .addOnSuccessListener { succeed(assignedSeat, meta.hostSeat, meta.hostId) }
                    .addOnFailureListener { err ->
                        fail(err.localizedMessage ?: err.message ?: err.toString())
                    }
                return@fetchRoomMeta
            }

            if (meta.status != "LOBBY") {
                fail("Match in Room #$cleanCode has already started")
                return@fetchRoomMeta
            }

            // Occupancy from both the roster and the transactional seat map.
            val occupiedSeats = mutableSetOf<SeatId>()
            val joinedAtByUid = mutableMapOf<String, Long>()
            playersSnap?.children?.forEach { child ->
                val pid = child.key ?: return@forEach
                parseSeatSnapshot(child)?.let { occupiedSeats.add(it) }
                val isBot = child.child("isBot").getValue(Boolean::class.java) ?: pid.startsWith("bot_")
                if (!isBot) {
                    joinedAtByUid[pid] =
                        child.child("joinedAt").getValue(Long::class.java) ?: 0L
                }
            }
            meta.seatsSnap?.children?.forEach { child ->
                child.key?.let { name ->
                    runCatching { SeatId.valueOf(name) }.getOrNull()?.let { occupiedSeats.add(it) }
                }
            }
            val openSeat = OnlineProtocol.chooseOpenSeat(occupiedSeats)
            if (openSeat == null) {
                fail("Room #$cleanCode is full")
                return@fetchRoomMeta
            }
            val humanCap = if (meta.mode == "2_HUMANS_2_BOTS") 2 else 4
            if (joinedAtByUid.size >= humanCap) {
                fail(
                    if (humanCap == 2) {
                        "Room #$cleanCode is full (2 Humans + 2 Bots)"
                    } else {
                        "Room #$cleanCode is full"
                    },
                )
                return@fetchRoomMeta
            }

            // 2. Transactional seat claim on seats/{SEAT}: two joiners can
            // never take the same seat, even racing (audit P1-2).
            val seatRef = ref.child("seats").child(openSeat.name)
            seatRef.runTransaction(object : Transaction.Handler {
                override fun doTransaction(currentData: MutableData): Transaction.Result {
                    val current = currentData.getValue(String::class.java)
                    if (!current.isNullOrBlank() && current != playerId) {
                        return Transaction.abort()
                    }
                    currentData.value = playerId
                    return Transaction.success(currentData)
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?,
                ) {
                    if (completed.get()) return
                    val holder = currentData?.getValue(String::class.java)
                    if (error != null || (!committed && holder != playerId)) {
                        fail("That seat was just taken — please try joining again")
                        return
                    }
                    val joinedAt = currentServerTimeMs()
                    val playerData = mutableMapOf<String, Any>(
                        "name" to cleanPlayerName,
                        "seat" to openSeat.seatIndex,
                        "seatName" to openSeat.name,
                        "online" to true,
                        "isBot" to false,
                        "appVersionCode" to BuildConfig.VERSION_CODE,
                        "joinedAt" to joinedAt,
                    )
                    if (!avatarBase64.isNullOrBlank()) {
                        playerData["avatarBase64"] = avatarBase64
                    }
                    ref.child("players").child(playerId).setValue(playerData)
                        .addOnSuccessListener {
                            // 3. Post-claim re-check: the match may have
                            // started, or a racing joiner may have pushed
                            // the room over its human cap. Roll back our
                            // own claim deterministically if so.
                            fetchRoomMeta(ref) { after ->
                                if (completed.get()) return@fetchRoomMeta
                                val afterJoined = mutableMapOf<String, Long>()
                                after.playersSnap?.children?.forEach { child ->
                                    val pid = child.key ?: return@forEach
                                    val isBot = child.child("isBot")
                                        .getValue(Boolean::class.java) ?: pid.startsWith("bot_")
                                    if (!isBot) {
                                        afterJoined[pid] = child.child("joinedAt")
                                            .getValue(Long::class.java) ?: 0L
                                    }
                                }
                                val afterCap = if (after.mode == "2_HUMANS_2_BOTS") 2 else 4
                                val mustRollback = after.status != "LOBBY" ||
                                    OnlineProtocol.shouldRollbackJoin(afterJoined, afterCap, playerId)
                                if (mustRollback) {
                                    ref.child("players").child(playerId).removeValue()
                                    seatRef.runTransaction(object : Transaction.Handler {
                                        override fun doTransaction(
                                            currentData: MutableData,
                                        ): Transaction.Result {
                                            if (currentData.getValue(String::class.java) == playerId) {
                                                currentData.value = null
                                                return Transaction.success(currentData)
                                            }
                                            return Transaction.abort()
                                        }

                                        override fun onComplete(
                                            error: DatabaseError?,
                                            committed: Boolean,
                                            currentData: DataSnapshot?,
                                        ) = Unit
                                    })
                                    fail(
                                        if (after.status != "LOBBY") {
                                            "Match in Room #$cleanCode has already started"
                                        } else {
                                            "Room #$cleanCode is full"
                                        },
                                    )
                                } else {
                                    succeed(openSeat, after.hostSeat, after.hostId)
                                }
                            }
                        }
                        .addOnFailureListener { err ->
                            fail(err.localizedMessage ?: err.message ?: err.toString())
                        }
                }
            })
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
        ensureAnonymousSignIn { uid ->
            if (uid == null) {
                onResult(false, "", false, null, null, null, null)
            } else {
                checkRoomActiveInternal(code, uid, onResult)
            }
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
        val cleanCode = OnlineProtocol.normalizeRoomCode(code)
        if (!OnlineProtocol.isValidRoomCode(cleanCode)) {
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

        fetchRoomMeta(roomsDb.child(cleanCode)) { meta ->
            if (!completed.compareAndSet(false, true)) return@fetchRoomMeta
            mainHandler.removeCallbacks(timeoutRunnable)
            if (!meta.exists) {
                onResult(false, "", false, null, null, null, null)
                return@fetchRoomMeta
            }
            if (meta.status == "DISMISSED") {
                onResult(
                    false,
                    meta.status,
                    true,
                    meta.dismissReason?.takeIf { it.isNotBlank() } ?: "Match was dismissed",
                    null,
                    null,
                    null,
                )
                return@fetchRoomMeta
            }
            val playerSnap = meta.playersSnap?.child(playerId)
            if (playerSnap == null || !playerSnap.exists()) {
                onResult(false, meta.status, false, null, null, null, null)
                return@fetchRoomMeta
            }
            onResult(
                true,
                meta.status,
                false,
                null,
                parseSeatSnapshot(playerSnap),
                meta.hostId.takeIf { it.isNotBlank() },
                meta.hostSeat,
            )
        }
    }

    data class RejoinRoomPayload(
        val status: String,
        val isHost: Boolean,
        val localSeat: SeatId,
        val hostSeat: SeatId,
        val hostId: String,
        val stateJson: String?,
        /** Only this player's own hand (`private/{uid}`), never anyone else's. */
        val ownHandJson: String?,
        /** Full authoritative snapshot; non-null only for the host (rules-gated). */
        val escrowJson: String?,
        val moves: List<Pair<Long, String>>,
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
     * Reads only targeted nodes: public meta/roster, the public checkpoint,
     * the public move stream, this uid's private hand, and — for the host
     * only — the escrow snapshot. Respects `hostId` on the server so a
     * migrating host is never overwritten.
     */
    fun rejoinRoom(
        code: String,
        playerId: String,
        playerName: String,
        avatarBase64: String? = null,
        onRejoined: (RejoinRoomPayload) -> Unit,
    ) {
        requireUid { uid ->
            rejoinRoomInternal(code, uid, playerName, avatarBase64, onRejoined)
        }
    }

    private fun rejoinRoomInternal(
        code: String,
        playerId: String,
        playerName: String,
        avatarBase64: String? = null,
        onRejoined: (RejoinRoomPayload) -> Unit,
    ) {
        val cleanCode = OnlineProtocol.normalizeRoomCode(code)
        if (!OnlineProtocol.isValidRoomCode(cleanCode)) {
            onError("Room #$cleanCode is no longer available")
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

        fetchRoomMeta(ref) { meta ->
            if (completed.get()) return@fetchRoomMeta
            if (!meta.exists) {
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onError("Room #$cleanCode is no longer available")
                }
                return@fetchRoomMeta
            }
            if (meta.isExpired(currentServerTimeMs())) {
                ref.removeValue()
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onError("Room #$cleanCode has expired")
                }
                return@fetchRoomMeta
            }
            if (!OnlineProtocol.isProtocolCompatible(meta.protocolVersion)) {
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onVersionMismatch(protocolMismatchMessage(cleanCode, meta.protocolVersion))
                }
                return@fetchRoomMeta
            }
            if (meta.status == "DISMISSED") {
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onRoomDismissed(meta.dismissReason ?: "Match was dismissed")
                }
                return@fetchRoomMeta
            }
            val playersSnap = meta.playersSnap
            val playerSnapshot = playersSnap?.child(playerId)
            if (playerSnapshot == null || !playerSnapshot.exists()) {
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onError("This device is not authorized to reclaim that seat")
                }
                return@fetchRoomMeta
            }

            val actualIsHost = meta.hostId == playerId
            val extracted = playersSnap?.let { extractPlayersAndPresence(it) }
                ?: ExtractedPlayers(emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptySet())
            val mySeat = extracted.playerIdsBySeat.entries
                .firstOrNull { it.value == playerId }?.key
                ?: parseSeatSnapshot(playerSnapshot)
                ?: SeatId.SOUTH
            val serverHostSeat = extracted.playerIdsBySeat.entries
                .firstOrNull { it.value == meta.hostId }?.key
                ?: meta.hostSeat

            val cleanName = playerName.trim().ifBlank { "Player" }
            ref.child("players").child(playerId).updateChildren(
                mapOf(
                    "name" to cleanName,
                    "online" to true,
                    "disconnectedAt" to null,
                    "avatarBase64" to avatarBase64?.takeIf { it.isNotBlank() },
                ),
            )
            runCatching { ref.onDisconnect().cancel() }

            val format = if (meta.mode == "4_HUMANS") {
                PrivateFormat.FOUR_FRIENDS
            } else {
                PrivateFormat.TWO_FRIENDS_TWO_BOTS
            }
            // Escrow is fetched only when we are the host; rules deny it to
            // guests while the host is online, so don't even ask.
            val extraNames = mutableListOf("gameState", "moves", "private/$playerId")
            if (actualIsHost) extraNames.add("escrow")
            fetchChildren(ref, extraNames) { map ->
                if (!completed.compareAndSet(false, true)) return@fetchChildren
                mainHandler.removeCallbacks(timeoutRunnable)
                val stateJson = map["gameState"]?.takeIf { it.exists() }
                    ?.getValue(String::class.java)
                val ownHandJson = map["private/$playerId"]?.takeIf { it.exists() }
                    ?.getValue(String::class.java)
                val escrowJson = map["escrow"]?.takeIf { it.exists() }
                    ?.getValue(String::class.java)?.takeIf { it.isNotBlank() && it != "null" }
                val movesList = mutableListOf<Pair<Long, String>>()
                map["moves"]?.takeIf { it.exists() }?.children?.forEach { moveSnap ->
                    val seq = moveSnap.key?.toLongOrNull() ?: 0L
                    val json = moveSnap.getValue(String::class.java)
                    if (!json.isNullOrBlank()) {
                        movesList.add(seq to json)
                    }
                }
                movesList.sortBy { it.first }

                cachedHostId = meta.hostId
                cachedHostSeat = serverHostSeat
                cachedBotSeats = extracted.botSeats

                listenToRoom(cleanCode, isHost = actualIsHost, localSeat = mySeat, playerId = playerId)
                onRejoined(
                    RejoinRoomPayload(
                        status = meta.status,
                        isHost = actualIsHost,
                        localSeat = mySeat,
                        hostSeat = serverHostSeat,
                        hostId = meta.hostId,
                        stateJson = stateJson,
                        ownHandJson = ownHandJson,
                        escrowJson = escrowJson,
                        moves = movesList,
                        format = format,
                        teamX = meta.teamXName,
                        teamY = meta.teamYName,
                        players = extracted.players,
                        presence = extracted.presence,
                        avatars = extracted.avatars,
                        playerIdsBySeat = extracted.playerIdsBySeat,
                        botSeats = extracted.botSeats,
                    ),
                )
            }
        }
    }

    /**
     * Dismiss is a seated-player action: it requires a signed-in uid and
     * rules only accept it from a seated uid (or the host). The reason is
     * display text only; receivers derive who left from presence/seats.
     */
    fun dismissRoom(code: String, reason: String) {
        val cleanCode = OnlineProtocol.normalizeRoomCode(code)
        if (!OnlineProtocol.isValidRoomCode(cleanCode)) return
        ensureAnonymousSignIn { uid ->
            if (uid == null) return@ensureAnonymousSignIn
            val ref = db?.child(cleanCode) ?: return@ensureAnonymousSignIn
            runCatching { ref.onDisconnect().cancel() }
            ref.updateChildren(
                mapOf(
                    "status" to "DISMISSED",
                    "dismissReason" to reason.take(200),
                ),
            )
        }
    }

    fun updatePlayerProfile(code: String, playerId: String, playerName: String, avatarBase64: String?) {
        if (!OnlineProtocol.isValidRoomCode(code)) return
        // Own node only: a claimed id that is not our uid is ignored.
        if (currentUid() != playerId) return
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("players")?.child(playerId)?.updateChildren(
                mapOf(
                    "name" to playerName.trim().ifBlank { "Player" }.take(64),
                    "avatarBase64" to avatarBase64?.takeIf { it.isNotBlank() },
                ),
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
        if (!OnlineProtocol.isValidRoomCode(code)) return
        if (currentUid() != hostId) return
        val mode = if (format == PrivateFormat.FOUR_FRIENDS) "4_HUMANS" else "2_HUMANS_2_BOTS"
        val ref = db?.child(OnlineProtocol.normalizeRoomCode(code)) ?: return
        fetchRoomMeta(ref) { meta ->
            if (!meta.exists || meta.status != "LOBBY" || meta.hostId != hostId) return@fetchRoomMeta
            val updates = mutableMapOf<String, Any?>(
                "mode" to mode,
                "teamXName" to teamXName.ifBlank { "Team X" }.take(32),
                "teamYName" to teamYName.ifBlank { "Team Y" }.take(32),
                "players/$hostId/name" to hostName.ifBlank { "Host" }.take(64),
            )
            val humanSeats = mutableSetOf<SeatId>()
            val existingBots = mutableListOf<Pair<String, SeatId?>>()
            meta.playersSnap?.children?.forEach { child ->
                val pid = child.key ?: return@forEach
                val isBot = child.child("isBot").getValue(Boolean::class.java) ?: pid.startsWith("bot_")
                val seat = parseSeatSnapshot(child)
                if (isBot) {
                    existingBots.add(pid to seat)
                } else if (seat != null) {
                    humanSeats.add(seat)
                }
            }
            existingBots.forEach { (botKey, botSeat) ->
                updates["players/$botKey"] = null
                if (botSeat != null) updates["seats/${botSeat.name}"] = null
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
                    updates["seats/${seat.name}"] = botKey
                }
            }
            ref.updateChildren(updates)
        }
    }

    /**
     * Moves the caller's own seat into an empty seat or swaps with a Bot
     * seat in Lobby. Blocked once `status != "LOBBY"`. Only the uid owner
     * (or, for the bot side, the host rules path) can move a seat.
     */
    fun moveSeatInLobby(
        code: String,
        playerId: String,
        toSeat: SeatId,
        onResult: (moved: Boolean, occupiedByHumanId: String?, occupiedByHumanSeat: SeatId?) -> Unit,
    ) {
        if (!OnlineProtocol.isValidRoomCode(code) || currentUid() != playerId) {
            onResult(false, null, null)
            return
        }
        val ref = db?.child(OnlineProtocol.normalizeRoomCode(code)) ?: run {
            onResult(false, null, null)
            return
        }
        fetchRoomMeta(ref) { meta ->
            if (!meta.exists || meta.status != "LOBBY") {
                onResult(false, null, null)
                return@fetchRoomMeta
            }
            val playersSnap = meta.playersSnap
            val fromSeat = playersSnap?.child(playerId)?.let { parseSeatSnapshot(it) }
            if (fromSeat == null || fromSeat == toSeat) {
                onResult(false, null, null)
                return@fetchRoomMeta
            }
            var targetKey: String? = null
            var targetIsBot = false
            playersSnap?.children?.forEach { child ->
                val pid = child.key ?: return@forEach
                if (pid == playerId) return@forEach
                if (parseSeatSnapshot(child) == toSeat) {
                    targetKey = pid
                    targetIsBot = child.child("isBot").getValue(Boolean::class.java)
                        ?: pid.startsWith("bot_")
                }
            }
            if (targetKey != null && !targetIsBot) {
                onResult(false, targetKey, toSeat)
                return@fetchRoomMeta
            }
            val updates = mutableMapOf<String, Any?>(
                "players/$playerId/seat" to toSeat.seatIndex,
                "players/$playerId/seatName" to toSeat.name,
                "seats/${toSeat.name}" to playerId,
                "seats/${fromSeat.name}" to targetKey?.takeIf { targetIsBot },
            )
            if (playerId == meta.hostId) {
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
        }
    }

    fun sendSwapRequest(code: String, targetPlayerId: String, request: PendingSeatSwapRequest) {
        if (!OnlineProtocol.isValidRoomCode(code) || targetPlayerId.isBlank()) return
        val uid = currentUid() ?: return
        // Sender identity is the uid; any claimed fromPlayerId is replaced.
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("swapRequests")?.child(targetPlayerId)?.setValue(
                mapOf(
                    "requestId" to request.requestId.take(128),
                    "fromSeat" to request.fromSeat.name,
                    "toSeat" to request.toSeat.name,
                    "fromPlayerId" to uid,
                    "fromPlayerName" to request.fromPlayerName.take(64),
                ),
            )
    }

    fun clearSwapRequest(code: String, targetPlayerId: String) {
        if (!OnlineProtocol.isValidRoomCode(code)) return
        // Only the addressed player clears their own swap-request node.
        if (currentUid() != targetPlayerId) return
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("swapRequests")?.child(targetPlayerId)?.removeValue()
    }

    fun acceptSwapRequest(
        code: String,
        targetPlayerId: String,
        request: PendingSeatSwapRequest,
        onDone: (Boolean) -> Unit,
    ) {
        if (!OnlineProtocol.isValidRoomCode(code) || currentUid() != targetPlayerId) {
            onDone(false)
            return
        }
        val ref = db?.child(OnlineProtocol.normalizeRoomCode(code)) ?: run {
            onDone(false)
            return
        }
        fetchChildren(ref, listOf("status", "hostId", "players", "swapRequests/$targetPlayerId")) { map ->
            val status = map["status"]?.getValue(String::class.java) ?: "LOBBY"
            if (status != "LOBBY") {
                onDone(false)
                return@fetchChildren
            }
            // The stored request must match the one being accepted, and the
            // requester must actually sit at the claimed fromSeat.
            val stored = map["swapRequests/$targetPlayerId"]
            val storedFromId = stored?.child("fromPlayerId")?.getValue(String::class.java)
            if (stored == null || !stored.exists() || storedFromId != request.fromPlayerId) {
                onDone(false)
                return@fetchChildren
            }
            val hostId = map["hostId"]?.getValue(String::class.java).orEmpty()
            val playersSnap = map["players"]
            val fromSeatNow = playersSnap?.child(request.fromPlayerId)?.let { parseSeatSnapshot(it) }
            val targetSeatNow = playersSnap?.child(targetPlayerId)?.let { parseSeatSnapshot(it) }
            if (fromSeatNow == null || targetSeatNow == null || fromSeatNow == targetSeatNow) {
                ref.child("swapRequests").child(targetPlayerId).removeValue()
                onDone(false)
                return@fetchChildren
            }
            val updates = mutableMapOf<String, Any?>(
                "players/${request.fromPlayerId}/seat" to targetSeatNow.seatIndex,
                "players/${request.fromPlayerId}/seatName" to targetSeatNow.name,
                "players/$targetPlayerId/seat" to fromSeatNow.seatIndex,
                "players/$targetPlayerId/seatName" to fromSeatNow.name,
                "seats/${targetSeatNow.name}" to request.fromPlayerId,
                "seats/${fromSeatNow.name}" to targetPlayerId,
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
        }
    }

    fun shuffleSeatsInLobby(code: String, onDone: (Boolean) -> Unit = {}) {
        if (!OnlineProtocol.isValidRoomCode(code) || !currentIsHost) {
            onDone(false)
            return
        }
        val ref = db?.child(OnlineProtocol.normalizeRoomCode(code)) ?: run {
            onDone(false)
            return
        }
        fetchRoomMeta(ref) { meta ->
            if (!meta.exists || meta.status != "LOBBY" || meta.hostId != currentUid()) {
                onDone(false)
                return@fetchRoomMeta
            }
            val playerKeys = meta.playersSnap?.children?.mapNotNull { it.key }.orEmpty()
            if (playerKeys.size < 2) {
                onDone(false)
                return@fetchRoomMeta
            }
            val shuffledSeats = SeatId.entries.shuffled()
            val updates = mutableMapOf<String, Any?>("swapRequests" to null)
            playerKeys.forEachIndexed { idx, pid ->
                val seat = shuffledSeats[idx % shuffledSeats.size]
                updates["players/$pid/seat"] = seat.seatIndex
                updates["players/$pid/seatName"] = seat.name
                updates["seats/${seat.name}"] = pid
                if (pid == meta.hostId) {
                    updates["hostSeat"] = seat.name
                }
            }
            ref.updateChildren(updates)
                .addOnSuccessListener { onDone(true) }
                .addOnFailureListener { onDone(false) }
        }
    }

    fun markMatchStarted(code: String, hostId: String) {
        if (!OnlineProtocol.isValidRoomCode(code) || currentUid() != hostId) return
        val ref = db?.child(OnlineProtocol.normalizeRoomCode(code)) ?: return
        ref.onDisconnect().cancel()
        val hostRef = ref.child("players").child(hostId)
        hostRef.onDisconnect().updateChildren(
            mapOf(
                "online" to false,
                "disconnectedAt" to ServerValue.TIMESTAMP,
            ),
        )
        hostRef.updateChildren(mapOf("online" to true, "disconnectedAt" to null))
        ref.updateChildren(
            mapOf(
                "status" to "PLAYING",
                "swapRequests" to null,
            ),
        )
    }

    /** Host-only: clears the public move stream and all private material for a new round. */
    fun clearMovesForNewRound(code: String) {
        if (!OnlineProtocol.isValidRoomCode(code) || !currentIsHost) return
        db?.child(OnlineProtocol.normalizeRoomCode(code))?.updateChildren(
            mapOf(
                "moves" to null,
                "private" to null,
                "escrow" to null,
            ),
        )
    }

    /** Host-only: appends one public (secret-free) move to the stream. */
    fun appendMove(code: String, seq: Long, moveJson: String) {
        if (!OnlineProtocol.isValidRoomCode(code) || !currentIsHost) return
        val key = seq.toString().padStart(10, '0')
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("moves")?.child(key)?.setValue(moveJson)
    }

    /**
     * Atomic Firebase transaction claiming the Host role if the current
     * `hostId` is still `expectedOldHostId`. Rules additionally require
     * the old host to be offline, so a seated guest cannot usurp a live
     * host and then read the escrow. On success the escrow snapshot and
     * public move stream are returned for state reconstruction.
     */
    fun tryMigrateHost(
        code: String,
        expectedOldHostId: String,
        newHostId: String,
        newHostSeat: SeatId,
        onResult: (success: Boolean, escrowJson: String?, moves: List<Pair<Long, String>>) -> Unit,
    ) {
        ensureAnonymousSignIn { uid ->
            if (uid == null || uid != newHostId) {
                onResult(false, null, emptyList())
            } else {
                tryMigrateHostInternal(code, expectedOldHostId, uid, newHostSeat, onResult)
            }
        }
    }

    private fun tryMigrateHostInternal(
        code: String,
        expectedOldHostId: String,
        newHostId: String,
        newHostSeat: SeatId,
        onResult: (success: Boolean, escrowJson: String?, moves: List<Pair<Long, String>>) -> Unit,
    ) {
        val cleanCode = OnlineProtocol.normalizeRoomCode(code)
        if (!OnlineProtocol.isValidRoomCode(cleanCode) || newHostId.isBlank()) {
            onResult(false, null, emptyList())
            return
        }
        val ref = db?.child(cleanCode) ?: run {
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
                    fetchChildren(ref, listOf("escrow", "moves")) { map ->
                        val escrowJson = map["escrow"]?.takeIf { it.exists() }
                            ?.getValue(String::class.java)
                            ?.takeIf { it.isNotBlank() && it != "null" }
                        val movesList = mutableListOf<Pair<Long, String>>()
                        map["moves"]?.takeIf { it.exists() }?.children?.forEach { m ->
                            val seq = m.key?.toLongOrNull() ?: 0L
                            val json = m.getValue(String::class.java)
                            if (!json.isNullOrBlank()) movesList.add(seq to json)
                        }
                        movesList.sortBy { it.first }
                        switchToHostRole(cleanCode, newHostId, newHostSeat)
                        onResult(true, escrowJson, movesList)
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
     * Host writes the public checkpoint plus each guest's own hand under
     * `private/{uid}` and the full snapshot under `escrow`. An empty
     * [escrowJson] clears the escrow (match over); null leaves it as-is.
     * Never rewrites the whole room or touches avatars.
     */
    fun broadcastSanitizedState(
        code: String,
        publicStateJson: String,
        changedPrivateHandsByUid: Map<String, String>,
        escrowJson: String? = null,
    ) {
        if (!OnlineProtocol.isValidRoomCode(code) || !currentIsHost) return
        val updates = HashMap<String, Any?>()
        updates["gameState"] = publicStateJson
        changedPrivateHandsByUid.forEach { (uid, handJson) ->
            if (uid.isNotBlank()) updates["private/$uid"] = handJson
        }
        if (escrowJson != null) {
            updates["escrow"] = escrowJson.ifBlank { null }
        }
        db?.child(OnlineProtocol.normalizeRoomCode(code))?.updateChildren(updates)
    }

    /**
     * Host-only private distribution at deal time: each guest receives
     * exactly their own hand under `private/{uid}`, plus a fresh escrow.
     */
    fun writePrivateDistribution(
        code: String,
        privateHandsByUid: Map<String, String>,
        escrowJson: String?,
    ) {
        if (!OnlineProtocol.isValidRoomCode(code) || !currentIsHost) return
        if (privateHandsByUid.isEmpty() && escrowJson == null) return
        val updates = HashMap<String, Any?>()
        privateHandsByUid.forEach { (uid, handJson) ->
            if (uid.isNotBlank()) updates["private/$uid"] = handJson
        }
        if (escrowJson != null) {
            updates["escrow"] = escrowJson.ifBlank { null }
        }
        db?.child(OnlineProtocol.normalizeRoomCode(code))?.updateChildren(updates)
    }

    /** Guest -> host packet, written only under the sender's own uid node. */
    fun sendPacket(code: String, jsonPayload: String) {
        if (!OnlineProtocol.isValidRoomCode(code)) return
        val uid = currentUid() ?: return
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("lastAction")?.child(uid)?.push()?.setValue(jsonPayload)
    }

    /**
     * Host -> one guest: a rejected move, with the reason. Written under
     * `actionRejections/{uid}` so only that guest can read/delete it.
     */
    fun sendActionRejected(
        code: String,
        targetUid: String,
        seat: SeatId,
        rejectedSeq: Long,
        reason: String,
    ) {
        if (!OnlineProtocol.isValidRoomCode(code) || !currentIsHost || targetUid.isBlank()) return
        val json = DakSyncCodec.encodeActionRejected(seat, rejectedSeq, reason)
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("actionRejections")?.child(targetUid)?.push()?.setValue(json)
    }

    /**
     * Quick chat under the sender's own uid node. No seat is sent: every
     * receiver derives the seat from the uid -> seat roster mapping, so a
     * modified client cannot chat as another seat.
     */
    fun sendQuickChat(code: String, chatId: String, text: String) {
        if (!OnlineProtocol.isValidRoomCode(code)) return
        val uid = currentUid() ?: return
        val cleanText = text.trim().take(200)
        if (cleanText.isEmpty()) return
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("quickChat")?.child(uid)?.setValue(
                mapOf(
                    "id" to chatId.take(128),
                    "ts" to currentServerTimeMs(),
                    "text" to cleanText,
                ),
            )
    }

    /**
     * Screenshot alert under the sender's own uid node. No username is
     * sent: receivers resolve the display name from the roster.
     */
    fun sendScreenshotAlert(code: String) {
        if (!OnlineProtocol.isValidRoomCode(code)) return
        val uid = currentUid() ?: return
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("alerts")?.child(uid)?.push()?.setValue(
                mapOf(
                    "type" to "SCREENSHOT_ALERT",
                    "timestamp" to currentServerTimeMs(),
                ),
            )
    }

    fun updateLocalSeatListener(newSeat: SeatId) {
        // Private hands are uid-scoped, so a seat move needs no re-attach.
        currentLocalSeat = newSeat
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

    /**
     * Host side of `lastAction/{uid}/{pushId}`: a child listener per
     * sender uid, so the sender identity comes from the path the rules
     * restrict to that uid — never from fields inside the packet (P0-4).
     */
    private fun attachHostActionListener(ref: DatabaseReference) {
        lastActionListener?.let { lastActionRef?.removeEventListener(it) }
        val actRef = ref.child("lastAction")
        lastActionRef = actRef
        val actListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val senderUid = snapshot.key ?: return
                attachNestedPacketListener("lastAction/$senderUid", snapshot.ref) { payload ->
                    onPacketReceived(senderUid, payload)
                }
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {
                snapshot.key?.let { detachNestedListener("lastAction/$it") }
            }
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        lastActionListener = actListener
        actRef.addChildEventListener(actListener)
    }

    /** Consumes string children under [uidRef] one-shot (dispatch + delete). */
    private fun attachNestedPacketListener(
        key: String,
        uidRef: DatabaseReference,
        onPayload: (String) -> Unit,
    ) {
        if (nestedListeners.containsKey(key)) return
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val payload = snapshot.getValue(String::class.java) ?: return
                snapshot.ref.removeValue()
                bgScope.launch { onPayload(payload) }
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        nestedListeners[key] = uidRef to listener
        uidRef.addChildEventListener(listener)
    }

    private fun detachNestedListener(key: String) {
        nestedListeners.remove(key)?.let { (ref, listener) ->
            ref.removeEventListener(listener)
        }
    }

    /** Own hand only: `private/{uid}` (rules: owner + host read). */
    private fun attachPrivateHandListener(ref: DatabaseReference) {
        privateHandListener?.let { privateHandRef?.removeEventListener(it) }
        val uid = currentPlayerId
        if (uid.isBlank()) return
        val hRef = ref.child("private").child(uid)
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
        attachPrivateHandListener(ref)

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

        // Host -> guest rejected-move channel (`ACTION_REJECTED` with a
        // reason), scoped to `actionRejections/{uid}`: one-shot delivery,
        // each child removed after dispatch so a reconnect never replays it.
        val arRef = ref.child("actionRejections").child(currentPlayerId)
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
                val rosterSeat = OnlineProtocol.seatForUid(cachedPlayerIdsBySeat, fromPid)
                if (reqId.isNotBlank() && fromSeat != null && toSeat != null && fromPid.isNotBlank() &&
                    (rosterSeat == null || rosterSeat == fromSeat)
                ) {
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

        // 3. QuickChat listener: `quickChat/{uid}` — seat derived from the
        // uid roster mapping, never from a claimed seat field (P0-4).
        listenStartedServerMs = currentServerTimeMs()
        seenQuickChatIds.clear()
        val qcRef = ref.child("quickChat")
        quickChatRef = qcRef
        val qcListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) return
                for (child in snapshot.children) {
                    val senderUid = child.key ?: continue
                    val chatId = child.child("id").getValue(String::class.java) ?: continue
                    val chatTs = child.child("ts").getValue(Long::class.java)
                        ?: child.child("ts").getValue(Double::class.java)?.toLong()
                        ?: 0L
                    val chatText = child.child("text").getValue(String::class.java)
                    if (chatText.isNullOrBlank()) continue
                    if (chatTs < listenStartedServerMs - 2_000L) continue
                    if (!seenQuickChatIds.add(chatId)) continue
                    val chatSeat = OnlineProtocol.seatForUid(cachedPlayerIdsBySeat, senderUid)
                        ?: continue
                    val cleanText = chatText.take(200)
                    bgScope.launch {
                        onQuickChatReceived(chatId, chatSeat, cleanText)
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        quickChatListener = qcListener
        qcRef.addValueEventListener(qcListener)

        // 4. Screenshot Alerts listener: `alerts/{uid}/{pushId}` — the
        // display name is resolved from the roster, not sent by the sender.
        seenAlertKeys.clear()
        val aRef = ref.child("alerts")
        alertsRef = aRef
        val aListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val senderUid = snapshot.key ?: return
                val key = "alerts/$senderUid"
                if (nestedListeners.containsKey(key)) return
                val uidRef = snapshot.ref
                val listener = object : ChildEventListener {
                    override fun onChildAdded(alertSnap: DataSnapshot, prev: String?) {
                        val pushKey = alertSnap.key ?: return
                        val dedupeKey = "$senderUid/$pushKey"
                        if (!seenAlertKeys.add(dedupeKey)) return
                        val type = alertSnap.child("type").getValue(String::class.java) ?: return
                        if (type != "SCREENSHOT_ALERT") return
                        val ts = alertSnap.child("timestamp").getValue(Long::class.java)
                            ?: alertSnap.child("timestamp").getValue(Double::class.java)?.toLong()
                            ?: currentServerTimeMs()
                        if (ts < listenStartedServerMs - 6_000L) return
                        val seat = OnlineProtocol.seatForUid(cachedPlayerIdsBySeat, senderUid)
                        val username = seat?.let { cachedPlayers[it] }
                            ?.takeIf { it.isNotBlank() } ?: "A player"
                        bgScope.launch {
                            onScreenshotAlertReceived(dedupeKey, username, ts)
                        }
                    }
                    override fun onChildChanged(s: DataSnapshot, prev: String?) {}
                    override fun onChildRemoved(s: DataSnapshot) {}
                    override fun onChildMoved(s: DataSnapshot, prev: String?) {}
                    override fun onCancelled(error: DatabaseError) {}
                }
                nestedListeners[key] = uidRef to listener
                uidRef.limitToLast(5).addChildEventListener(listener)
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {
                snapshot.key?.let { detachNestedListener("alerts/$it") }
            }
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        alertsListener = aListener
        aRef.addChildEventListener(aListener)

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
        nestedListeners.values.forEach { (ref, listener) -> ref.removeEventListener(listener) }
        nestedListeners.clear()
        seenAlertKeys.clear()
        seenMoveKeys.clear()
        seenQuickChatIds.clear()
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
