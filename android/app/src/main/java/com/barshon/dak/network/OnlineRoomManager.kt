package com.barshon.dak.network

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.barshon.dak.BuildConfig
import com.barshon.dak.engine.PendingSeatSwapRequest
import com.barshon.dak.engine.PrivateFormat
import com.barshon.dak.engine.SeatId
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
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
 *   by the current host (H1 — migration transacts `hostId` first, then
 *   the new host fetches it; a guest never reads it). The round seed and
 *   the hidden trump card are never sent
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
    // Gameplay dispatch (moves / checkpoint / private hand / guest actions)
    // must also be SERIAL: on multi-threaded bgScope a checkpoint could be
    // enqueued into the VM before the Hide/Wave moves it already includes,
    // poisoning the guest seq gate and freezing the guest in HIDE_TRUMP
    // (nobody could click/play cards).
    private val gameplayScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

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
    private var hostEpochRef: DatabaseReference? = null
    private var hostEpochListener: ValueEventListener? = null
    @Volatile private var cachedHostEpoch: Long = 0L
    @Volatile private var lastResolvedUid: String = ""
    @Volatile private var lastQuickChatSentMs: Long = 0L
    @Volatile private var lastAlertSentMs: Long = 0L
    @Volatile private var lastExpiryExtendMs: Long = 0L
    private var heartbeatRunnable: Runnable? = null
    // Packets queued while auth is (re)resolving mid-match; flushed on sign-in.
    private val pendingPackets = ArrayDeque<Pair<String, String>>()
    // Nested per-uid child listeners (lastAction/{uid}/..., alerts/{uid}/...)
    private val nestedListeners = mutableMapOf<String, Pair<DatabaseReference, ChildEventListener>>()
    private val seenQuickChatIds = LinkedHashSet<String>()

    private val seenAlertKeys = LinkedHashSet<String>()
    private val seenMoveKeys = LinkedHashSet<String>()
    // M9 host-side flood control: one token bucket per guest uid for
    // lastAction packets, plus receiver-side dispatch gates for
    // quickChat/alerts (rules cap the stored counts; these cap the
    // work each packet can make every other phone do).
    private val guestPacketBuckets = mutableMapOf<String, OnlineProtocol.TokenBucket>()
    private val lastQuickChatDispatchMsByUid = mutableMapOf<String, Long>()
    private val lastAlertDispatchMsByUid = mutableMapOf<String, Long>()
    @Volatile private var lastSwapRequestSentMs: Long = 0L

    /**
     * M11 gameplay-event gate. During rejoin / host migration /
     * demotion, Firebase replays the checkpoint, move stream, private
     * hand and queued guest packets the moment listeners attach —
     * before the ViewModel has installed the folded snapshot and set
     * its seq floors. Dispatching that replay immediately rewound
     * state, duplicated animations, or rejected queued moves against
     * the pre-migration guest state. While [gameplayBuffering] is on,
     * events queue in arrival order and flush only when the VM calls
     * [markGameplayStateInstalled] (15s failsafe so a missed call can
     * never freeze the room).
     */
    private sealed interface GameplayEvent {
        data class State(val json: String) : GameplayEvent
        data class PrivateHand(val json: String) : GameplayEvent
        data class Move(val seq: Long, val json: String) : GameplayEvent
        data class Rejection(val json: String) : GameplayEvent
        data class Packet(val senderUid: String, val json: String) : GameplayEvent
    }

    private val gameplayBuffer = ArrayDeque<GameplayEvent>()
    @Volatile private var gameplayBuffering: Boolean = false

    private fun dispatchGameplay(event: GameplayEvent) {
        synchronized(gameplayBuffer) {
            if (gameplayBuffering) {
                if (gameplayBuffer.size >= 512) gameplayBuffer.removeFirst()
                gameplayBuffer.addLast(event)
                return
            }
        }
        gameplayScope.launch { deliverGameplay(event) }
    }

    private fun deliverGameplay(event: GameplayEvent) {
        when (event) {
            is GameplayEvent.State -> onStateReceived(event.json)
            is GameplayEvent.PrivateHand -> onPrivateHandReceived(event.json)
            is GameplayEvent.Move -> onMoveAdded(event.seq, event.json)
            is GameplayEvent.Rejection -> onActionRejected(event.json)
            is GameplayEvent.Packet -> onPacketReceived(event.senderUid, event.json)
        }
    }

    private fun beginGameplayBuffering() {
        synchronized(gameplayBuffer) {
            gameplayBuffering = true
            gameplayBuffer.clear()
        }
        val codeAtStart = activeRoomCode
        mainHandler.postDelayed({
            // Failsafe: never let a missed VM signal freeze gameplay.
            if (gameplayBuffering && activeRoomCode == codeAtStart) {
                markGameplayStateInstalled()
            }
        }, 15_000L)
    }

    /**
     * VM signal (M11): the rejoin/migration/demotion snapshot is
     * installed and seq floors are set — flush buffered gameplay
     * events in arrival order.
     */
    fun markGameplayStateInstalled() {
        val queued = synchronized(gameplayBuffer) {
            gameplayBuffering = false
            val copy = gameplayBuffer.toList()
            gameplayBuffer.clear()
            copy
        }
        if (queued.isEmpty()) return
        gameplayScope.launch {
            queued.forEach { deliverGameplay(it) }
        }
    }

    /** Bounds a dedupe set's growth (M9) by dropping oldest entries. */
    private fun trimSeen(set: LinkedHashSet<String>, cap: Int = 512) {
        while (set.size > cap) {
            val it = set.iterator()
            if (!it.hasNext()) break
            it.next()
            it.remove()
        }
    }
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

    /**
     * Best-effort write of resilience fields (lastSeenAt/hostEpoch/
     * expiresAt extension). Kept separate from critical writes so rooms
     * still work before the updated database rules are deployed.
     */
    private fun writeOptional(ref: DatabaseReference, updates: Map<String, Any?>) {
        runCatching { ref.updateChildren(updates) }
    }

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
    @Volatile private var lastAuthErrorCode: String? = null
    @Volatile private var lastAuthElapsedMs: Long = 0L

    private fun ensureAnonymousSignIn(continuation: (uid: String?) -> Unit) {
        val proceeded = AtomicBoolean(false)
        val startedAt = System.currentTimeMillis()
        fun proceedOnce(uid: String?) {
            if (uid != null && uid != lastResolvedUid) {
                lastResolvedUid = uid
                onIdentityResolved(uid)
                flushPendingPackets(uid)
            }
            if (proceeded.compareAndSet(false, true)) {
                lastAuthElapsedMs = System.currentTimeMillis() - startedAt
                continuation(uid)
            }
        }
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                lastAuthErrorCode = "ERROR_FIREBASE_NOT_INITIALIZED"
                proceedOnce(null)
                return
            }
            val auth = FirebaseAuth.getInstance()
            val existing = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            if (existing != null) {
                proceedOnce(existing)
                return
            }
            // Field report 2026-12-12: sign-in hung ~60s before failing on
            // one phone while succeeding on another (Anonymous enabled,
            // App Check not enforcing). A hung attempt (slow data or a
            // stalled App Check/Play Integrity token fetch attached to the
            // Auth request) must be abandoned and retried, with a hard
            // overall cap, instead of one long silent wait. The real
            // FirebaseAuthException code is kept for the error message.
            fun attempt(n: Int) {
                if (proceeded.get()) return
                currentUid()?.let { proceedOnce(it); return }
                val attemptDone = AtomicBoolean(false)
                fun attemptFailed(code: String?) {
                    if (!attemptDone.compareAndSet(false, true)) return
                    lastAuthErrorCode = code ?: "ERROR_TIMEOUT"
                    val elapsed = System.currentTimeMillis() - startedAt
                    if (AuthRetryPolicy.shouldRetry(code, n) &&
                        elapsed < AuthRetryPolicy.OVERALL_TIMEOUT_MS
                    ) {
                        mainHandler.postDelayed(
                            { attempt(n + 1) },
                            AuthRetryPolicy.backoffMs(n),
                        )
                    } else {
                        proceedOnce(currentUid())
                    }
                }
                mainHandler.postDelayed(
                    { attemptFailed(null) },
                    AuthRetryPolicy.ATTEMPT_TIMEOUT_MS,
                )
                auth.signInAnonymously().addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        val uid = task.result?.user?.uid?.takeIf { it.isNotBlank() }
                            ?: currentUid()
                        if (uid != null) {
                            attemptDone.set(true)
                            proceedOnce(uid)
                        } else {
                            attemptFailed("ERROR_NO_USER")
                        }
                    } else {
                        attemptFailed(
                            (task.exception as? FirebaseAuthException)?.errorCode
                                ?: task.exception?.javaClass?.simpleName,
                        )
                    }
                }
            }
            attempt(1)
        }.onFailure {
            lastAuthErrorCode = it.javaClass.simpleName
            proceedOnce(null)
        }
    }

    /** Runs [block] with the uid, or reports a clear sign-in error. */
    private fun requireUid(block: (uid: String) -> Unit) {
        ensureAnonymousSignIn { uid ->
            if (uid == null) {
                onError(
                    AuthRetryPolicy.failureMessage(lastAuthErrorCode, lastAuthElapsedMs),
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
        val hostEpoch: Long = 0L,
        val fetchFailed: Boolean = false,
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
            "expiresAt", "dismissReason", "hostEpoch",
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
                    hostEpoch = long("hostEpoch") ?: 0L,
                    // A null snapshot means the read itself failed (network /
                    // rules), unlike a snapshot that simply does not exist.
                    fetchFailed = map["status"] == null && map["hostId"] == null,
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
        val cleanHostName = OnlineProtocol.sanitizeDisplayName(hostName, "Host")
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
                OnlineProtocol.sanitizeAvatar(avatarBase64)?.let { put("avatarBase64", it) }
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
                "teamXName" to teamXName.ifBlank { "Team X" }.take(32),
                "teamYName" to teamYName.ifBlank { "Team Y" }.take(32),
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
        val cleanPlayerName = OnlineProtocol.sanitizeDisplayName(playerName, "Friend")
        val cleanAvatar = OnlineProtocol.sanitizeAvatar(avatarBase64)
        val roomsDb = db ?: run {
            onError("Online play is unavailable right now (Firebase could not start).")
            return
        }
        val ref = roomsDb.child(cleanCode)

        val completed = AtomicBoolean(false)
        // Seat claimed by the transaction but not yet confirmed by a player
        // row: rolled back on timeout/failure so no ghost seat is left and
        // the same uid can retry immediately.
        var claimedSeat: SeatId? = null
        fun rollbackClaim() {
            val seat = claimedSeat ?: return
            claimedSeat = null
            ref.child("players").child(playerId).removeValue()
            ref.child("seats").child(seat.name).runTransaction(object : Transaction.Handler {
                override fun doTransaction(currentData: MutableData): Transaction.Result {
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
        }
        val timeoutRunnable = Runnable {
            if (completed.compareAndSet(false, true)) {
                rollbackClaim()
                onError("Timed out (10s) joining Room #$cleanCode. Check internet & Firebase Realtime Database.")
            }
        }
        mainHandler.postDelayed(timeoutRunnable, CONNECTION_TIMEOUT_MS)

        fun fail(message: String) {
            if (completed.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                rollbackClaim()
                onError(message)
            }
        }
        fun succeed(assignedSeat: SeatId, hostSeat: SeatId, hostId: String) {
            if (!completed.compareAndSet(false, true)) return
            claimedSeat = null
            mainHandler.removeCallbacks(timeoutRunnable)
            cachedHostId = hostId
            cachedHostSeat = hostSeat
            onJoined(assignedSeat, hostSeat, hostId)
            listenToRoom(cleanCode, isHost = (hostId == playerId), localSeat = assignedSeat, playerId = playerId)
        }

        fetchRoomMeta(ref) { meta ->
            if (completed.get()) return@fetchRoomMeta
            if (meta.fetchFailed) {
                fail("Could not reach Room #$cleanCode. Check your connection and try again.")
                return@fetchRoomMeta
            }
            if (!meta.exists) {
                fail("Room #$cleanCode not found")
                return@fetchRoomMeta
            }
            val playersSnap = meta.playersSnap
            val existingSelf = playersSnap?.child(playerId)
            val selfSeated = existingSelf != null && existingSelf.exists()
            if (meta.isExpired(currentServerTimeMs()) &&
                !(meta.status == "PLAYING" && selfSeated)
            ) {
                // Opportunistic cleanup of the expired room.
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
                ref.removeValue()
                fail(meta.dismissReason ?: "Match was dismissed")
                return@fetchRoomMeta
            }

            // 1. Seat reclaim: the uid already owns a seat in this room.
            // No token check — rules only let this uid write players/{uid}.
            // Also repairs seats/players drift and extends room expiry.
            if (selfSeated) {
                val assignedSeat = parseSeatSnapshot(existingSelf) ?: SeatId.WEST
                val updates = mutableMapOf<String, Any?>(
                    "players/$playerId/name" to cleanPlayerName,
                    "players/$playerId/online" to true,
                    "players/$playerId/disconnectedAt" to null,
                    "players/$playerId/appVersionCode" to BuildConfig.VERSION_CODE,
                    "players/$playerId/avatarBase64" to cleanAvatar,
                    "seats/${assignedSeat.name}" to playerId,
                )
                writeOptional(
                    ref,
                    mapOf(
                        "players/$playerId/lastSeenAt" to ServerValue.TIMESTAMP,
                        "expiresAt" to OnlineProtocol.extendedExpiryMs(
                            currentServerTimeMs(), meta.expiresAt,
                        ),
                    ),
                )
                meta.seatsSnap?.children?.forEach { child ->
                    val seatName = child.key ?: return@forEach
                    if (seatName != assignedSeat.name &&
                        child.getValue(String::class.java) == playerId
                    ) {
                        updates["seats/$seatName"] = null
                    }
                }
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

            // Occupancy from roster + seat map, minus ghost seats (claim
            // with no player row, or lobby player offline / stale heartbeat
            // / no heartbeat past the join grace, e.g. after a reinstall
            // changed the uid). Ghosts are cleaned
            // up opportunistically; rules allow deleting such claims.
            val seatsBySeat = mutableMapOf<SeatId, String>()
            meta.seatsSnap?.children?.forEach { child ->
                val seat = child.key?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                val uid = child.getValue(String::class.java)
                if (seat != null && !uid.isNullOrBlank()) seatsBySeat[seat] = uid
            }
            val playerUids = mutableSetOf<String>()
            val joinedAtByUid = mutableMapOf<String, Long>()
            val onlineByUid = mutableMapOf<String, Boolean>()
            val lastSeenByUid = mutableMapOf<String, Long?>()
            val occupiedSeats = mutableSetOf<SeatId>()
            playersSnap?.children?.forEach { child ->
                val pid = child.key ?: return@forEach
                playerUids.add(pid)
                parseSeatSnapshot(child)?.let { occupiedSeats.add(it) }
                val isBot = child.child("isBot").getValue(Boolean::class.java) ?: pid.startsWith("bot_")
                onlineByUid[pid] = child.child("online").getValue(Boolean::class.java) ?: true
                lastSeenByUid[pid] = child.child("lastSeenAt").getValue(Long::class.java)
                if (!isBot) {
                    joinedAtByUid[pid] =
                        child.child("joinedAt").getValue(Long::class.java) ?: 0L
                }
            }
            val ghosts = OnlineProtocol.ghostSeats(
                seats = seatsBySeat,
                playerUids = playerUids,
                onlineByUid = onlineByUid,
                lastSeenByUid = lastSeenByUid,
                nowMs = currentServerTimeMs(),
                lobby = true,
                joinedAtByUid = joinedAtByUid,
            )
            if (ghosts.isNotEmpty()) {
                val cleanup = mutableMapOf<String, Any?>()
                ghosts.forEach { seat ->
                    cleanup["seats/${seat.name}"] = null
                    seatsBySeat[seat]?.let { ghostUid ->
                        if (ghostUid in playerUids) cleanup["players/$ghostUid"] = null
                        joinedAtByUid.remove(ghostUid)
                    }
                    occupiedSeats.remove(seat)
                }
                // Best-effort: if rules refuse (old rules), the seat race
                // retry below simply moves on to the next free seat.
                ref.updateChildren(cleanup)
            }
            // A seat claim pointing at us with no player row is our own
            // earlier timed-out join: reclaim it instead of "room full".
            val ownGhostSeat = seatsBySeat.entries.firstOrNull { it.value == playerId }?.key
            if (ownGhostSeat != null) occupiedSeats.remove(ownGhostSeat)
            occupiedSeats.addAll(seatsBySeat.keys - ghosts - setOfNotNull(ownGhostSeat))

            val candidates = listOfNotNull(ownGhostSeat) +
                OnlineProtocol.seatRetryOrder(occupiedSeats + setOfNotNull(ownGhostSeat))
            if (candidates.isEmpty()) {
                fail("Room #$cleanCode is full")
                return@fetchRoomMeta
            }
            val humanCap = if (meta.mode == "2_HUMANS_2_BOTS") 2 else 4
            if (joinedAtByUid.size >= humanCap && ownGhostSeat == null) {
                fail(
                    if (humanCap == 2) {
                        "Room #$cleanCode is full (2 Humans + 2 Bots)"
                    } else {
                        "Room #$cleanCode is full"
                    },
                )
                return@fetchRoomMeta
            }

            // 2. Transactional seat claim; losing a race tries the next
            // free seat instead of failing the whole join.
            fun trySeat(index: Int) {
                if (completed.get()) return
                if (index >= candidates.size) {
                    fail("Room #$cleanCode is full — please try joining again")
                    return
                }
                val openSeat = candidates[index]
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
                        if (completed.get()) {
                            // Timed out while claiming: undo our claim.
                            if (currentData?.getValue(String::class.java) == playerId) {
                                claimedSeat = openSeat
                                rollbackClaim()
                            }
                            return
                        }
                        val holder = currentData?.getValue(String::class.java)
                        if (error != null || (!committed && holder != playerId)) {
                            trySeat(index + 1)
                            return
                        }
                        claimedSeat = openSeat
                        val playerData = mutableMapOf<String, Any>(
                            "name" to cleanPlayerName,
                            "seat" to openSeat.seatIndex,
                            "seatName" to openSeat.name,
                            "online" to true,
                            "isBot" to false,
                            "appVersionCode" to BuildConfig.VERSION_CODE,
                            "joinedAt" to currentServerTimeMs(),
                        )
                        if (cleanAvatar != null) playerData["avatarBase64"] = cleanAvatar
                        ref.child("players").child(playerId).setValue(playerData)
                            .addOnSuccessListener {
                                if (completed.get()) {
                                    rollbackClaim()
                                    return@addOnSuccessListener
                                }
                                // 3. Post-claim re-check (match started /
                                // human-cap race): roll back deterministically.
                                fetchRoomMeta(ref) { after ->
                                    if (completed.get()) {
                                        rollbackClaim()
                                        return@fetchRoomMeta
                                    }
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
                                    val mustRollback = after.fetchFailed ||
                                        after.status != "LOBBY" ||
                                        OnlineProtocol.shouldRollbackJoin(afterJoined, afterCap, playerId)
                                    if (mustRollback) {
                                        fail(
                                            when {
                                                after.fetchFailed ->
                                                    "Could not confirm Room #$cleanCode — please try joining again"
                                                after.status != "LOBBY" ->
                                                    "Match in Room #$cleanCode has already started"
                                                else -> "Room #$cleanCode is full"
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
            trySeat(0)
        }
    }

    /**
     * [OnlineProtocol.RoomCheckOutcome.UNKNOWN] (auth/network failure) must
     * never be treated as inactive: the saved session is kept and retried.
     * Only a definitive server answer may clear it.
     */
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
            outcome: OnlineProtocol.RoomCheckOutcome,
        ) -> Unit,
    ) {
        ensureAnonymousSignIn { uid ->
            if (uid == null) {
                onResult(false, "", false, null, null, null, null,
                    OnlineProtocol.RoomCheckOutcome.UNKNOWN)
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
            outcome: OnlineProtocol.RoomCheckOutcome,
        ) -> Unit,
    ) {
        val unknown = OnlineProtocol.RoomCheckOutcome.UNKNOWN
        val inactive = OnlineProtocol.RoomCheckOutcome.INACTIVE
        val cleanCode = OnlineProtocol.normalizeRoomCode(code)
        if (!OnlineProtocol.isValidRoomCode(cleanCode)) {
            onResult(false, "", false, null, null, null, null, inactive)
            return
        }
        val roomsDb = db ?: run {
            onResult(false, "", false, null, null, null, null, unknown)
            return
        }
        val completed = AtomicBoolean(false)
        val timeoutRunnable = Runnable {
            if (completed.compareAndSet(false, true)) {
                onResult(false, "", false, null, null, null, null, unknown)
            }
        }
        mainHandler.postDelayed(timeoutRunnable, 6_000L)

        val ref = roomsDb.child(cleanCode)
        fetchRoomMeta(ref) { meta ->
            if (!completed.compareAndSet(false, true)) return@fetchRoomMeta
            mainHandler.removeCallbacks(timeoutRunnable)
            if (meta.fetchFailed) {
                onResult(false, "", false, null, null, null, null, unknown)
                return@fetchRoomMeta
            }
            if (!meta.exists) {
                onResult(false, "", false, null, null, null, null, inactive)
                return@fetchRoomMeta
            }
            if (meta.status == "DISMISSED") {
                ref.removeValue() // opportunistic cleanup
                onResult(
                    false,
                    meta.status,
                    true,
                    meta.dismissReason?.takeIf { it.isNotBlank() } ?: "Match was dismissed",
                    null, null, null, inactive,
                )
                return@fetchRoomMeta
            }
            val playerSnap = meta.playersSnap?.child(playerId)
            if (playerSnap == null || !playerSnap.exists()) {
                onResult(false, meta.status, false, null, null, null, null, inactive)
                return@fetchRoomMeta
            }
            if (meta.isExpired(currentServerTimeMs())) {
                if (meta.status == "PLAYING") {
                    // A >2h match must not be deleted under its players:
                    // activity extends the expiry instead.
                    ref.child("expiresAt").setValue(
                        OnlineProtocol.extendedExpiryMs(currentServerTimeMs(), meta.expiresAt),
                    )
                } else {
                    ref.removeValue()
                    onResult(false, meta.status, false, null, null, null, null, inactive)
                    return@fetchRoomMeta
                }
            }
            onResult(
                true,
                meta.status,
                false,
                null,
                parseSeatSnapshot(playerSnap),
                meta.hostId.takeIf { it.isNotBlank() },
                meta.hostSeat,
                OnlineProtocol.RoomCheckOutcome.ACTIVE,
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
            if (meta.fetchFailed) {
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onError("Could not reach Room #$cleanCode. Check your connection and try again.")
                }
                return@fetchRoomMeta
            }
            if (!meta.exists) {
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    onError("Room #$cleanCode is no longer available")
                }
                return@fetchRoomMeta
            }
            val seatedForExpiry = meta.playersSnap?.child(playerId)?.exists() == true
            if (meta.isExpired(currentServerTimeMs()) &&
                !(meta.status == "PLAYING" && seatedForExpiry)
            ) {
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
                ref.removeValue()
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

            val cleanName = OnlineProtocol.sanitizeDisplayName(playerName, "Player")
            // Repair seats/players drift, refresh presence heartbeat and
            // extend expiry on activity (server-time based).
            val repair = mutableMapOf<String, Any?>(
                "players/$playerId/name" to cleanName,
                "players/$playerId/online" to true,
                "players/$playerId/disconnectedAt" to null,
                "players/$playerId/avatarBase64" to OnlineProtocol.sanitizeAvatar(avatarBase64),
                "players/$playerId/seat" to mySeat.seatIndex,
                "players/$playerId/seatName" to mySeat.name,
                "seats/${mySeat.name}" to playerId,
            )
            writeOptional(
                ref,
                mapOf(
                    "players/$playerId/lastSeenAt" to ServerValue.TIMESTAMP,
                    "expiresAt" to OnlineProtocol.extendedExpiryMs(
                        currentServerTimeMs(), meta.expiresAt,
                    ),
                ),
            )
            meta.seatsSnap?.children?.forEach { child ->
                val seatName = child.key ?: return@forEach
                if (seatName != mySeat.name &&
                    child.getValue(String::class.java) == playerId
                ) {
                    repair["seats/$seatName"] = null
                }
            }
            ref.updateChildren(repair)
            runCatching { ref.onDisconnect().cancel() }

            val format = if (meta.mode == "4_HUMANS") {
                PrivateFormat.FOUR_FRIENDS
            } else {
                PrivateFormat.TWO_FRIENDS_TWO_BOTS
            }
            // Escrow is fetched only when we are the host; rules deny it
            // to everyone else (H1), so don't even ask as a guest.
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
                    if (seq in 1..OnlineProtocol.MAX_MOVE_SEQ &&
                        !json.isNullOrBlank() && json.length <= OnlineProtocol.MAX_PACKET_BYTES
                    ) {
                        movesList.add(seq to json)
                    }
                }
                movesList.sortBy { it.first }

                cachedHostId = meta.hostId
                cachedHostSeat = serverHostSeat
                cachedBotSeats = extracted.botSeats

                // M11: listeners attach (and Firebase replays) before
                // the VM folds/installs this payload; buffer gameplay
                // events until it signals markGameplayStateInstalled().
                listenToRoom(
                    cleanCode,
                    isHost = actualIsHost,
                    localSeat = mySeat,
                    playerId = playerId,
                    bufferGameplayUntilReady = true,
                )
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
            writeOptional(ref, mapOf("expiresAt" to currentServerTimeMs()))
        }
    }

    fun updatePlayerProfile(code: String, playerId: String, playerName: String, avatarBase64: String?) {
        if (!OnlineProtocol.isValidRoomCode(code)) return
        // Own node only: a claimed id that is not our uid is ignored.
        if (currentUid() != playerId) return
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("players")?.child(playerId)?.updateChildren(
                mapOf(
                    "name" to OnlineProtocol.sanitizeDisplayName(playerName, "Player"),
                    "avatarBase64" to OnlineProtocol.sanitizeAvatar(avatarBase64),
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
        val nowMs = SystemClock.elapsedRealtime()
        if (!OnlineProtocol.rateGateOk(lastSwapRequestSentMs, nowMs, 1_000L)) return
        lastSwapRequestSentMs = nowMs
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
        // The addressed player declines, or the sender cancels their own
        // outgoing request (rules verify fromPlayerId for the sender).
        if (currentUid().isNullOrBlank()) return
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
                onError("Seat swap failed — the match has already started.")
                onDone(false)
                return@fetchChildren
            }
            // The stored request must match the one being accepted, and the
            // requester must actually sit at the claimed fromSeat.
            val stored = map["swapRequests/$targetPlayerId"]
            val storedFromId = stored?.child("fromPlayerId")?.getValue(String::class.java)
            if (stored == null || !stored.exists() || storedFromId != request.fromPlayerId) {
                onError("Seat swap failed — the request is no longer valid.")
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
                .addOnFailureListener { err ->
                    onError(
                        "Seat swap failed: " +
                            (err.localizedMessage ?: err.message ?: "permission denied"),
                    )
                    onDone(false)
                }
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
            // M4: validate the composition and write the FULL seat
            // permutation in one multi-path update. Seats nobody is
            // assigned get an explicit null — writing only the assigned
            // seats left stale duplicate claims behind whenever the lobby
            // held fewer than 4 players (host + 2 bots, 2 humans, ...),
            // making the room look full and breaking presence validation.
            val assignment = OnlineProtocol.lobbyShuffleAssignment(
                playerIds = playerKeys,
                hostId = meta.hostId,
                mode = meta.mode,
                shuffledSeats = SeatId.entries.shuffled(),
            ) ?: run {
                onDone(false)
                return@fetchRoomMeta
            }
            val updates = mutableMapOf<String, Any?>("swapRequests" to null)
            val assignedSeats = assignment.values.toSet()
            for (seat in SeatId.entries) {
                if (seat !in assignedSeats) {
                    updates["seats/${seat.name}"] = null
                }
            }
            for ((pid, seat) in assignment) {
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
        hostRef.updateChildren(
            mapOf(
                "online" to true,
                "disconnectedAt" to null,
            ),
        )
        ref.updateChildren(
            mapOf(
                "status" to "PLAYING",
                "swapRequests" to null,
            ),
        )
        writeOptional(
            ref,
            mapOf(
                "expiresAt" to currentServerTimeMs() + OnlineProtocol.ROOM_EXPIRY_MS,
                "players/$hostId/lastSeenAt" to ServerValue.TIMESTAMP,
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
        if (seq !in 1..OnlineProtocol.MAX_MOVE_SEQ) return
        if (!OnlineProtocol.isPacketSizeOk(moveJson)) return
        val key = seq.toString().padStart(10, '0')
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("moves")?.child(key)?.setValue(moveJson)
    }

    /**
     * Atomic Firebase transaction claiming the Host role if the current
     * `hostId` is still `expectedOldHostId`. Rules additionally require
     * the old host to be offline/stale, so a seated guest cannot usurp a
     * live host. The escrow is fetched only AFTER the `hostId`
     * transaction commits (H1): escrow read is host-only in the rules,
     * and by fetch time the caller is the current host. On success the
     * escrow snapshot and public move stream are returned for state
     * reconstruction.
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
        // Pre-check: only take over a host that is offline or whose
        // presence heartbeat is stale. A live host is never usurped, and
        // the watchdog backs off instead of hammering doomed transactions.
        fetchChildren(ref, listOf("hostId", "hostEpoch", "players/$expectedOldHostId")) { pre ->
            val curHost = pre["hostId"]?.getValue(String::class.java).orEmpty()
            if (curHost.isNotBlank() && curHost != expectedOldHostId && curHost != newHostId) {
                onResult(false, null, emptyList())
                return@fetchChildren
            }
            if (expectedOldHostId.isNotBlank() && expectedOldHostId != newHostId) {
                val oldSnap = pre["players/$expectedOldHostId"]
                val oldOnline = oldSnap?.child("online")?.getValue(Boolean::class.java)
                val oldSeen = oldSnap?.child("lastSeenAt")?.getValue(Long::class.java)
                if (!OnlineProtocol.isHostStale(oldOnline, oldSeen, currentServerTimeMs())) {
                    onResult(false, null, emptyList())
                    return@fetchChildren
                }
            }
            val prevEpoch = pre["hostEpoch"]?.getValue(Long::class.java) ?: 0L
            migrateHostTransaction(ref, cleanCode, expectedOldHostId, newHostId, newHostSeat, prevEpoch, onResult)
        }
    }

    private fun migrateHostTransaction(
        ref: DatabaseReference,
        cleanCode: String,
        expectedOldHostId: String,
        newHostId: String,
        newHostSeat: SeatId,
        prevEpoch: Long,
        onResult: (success: Boolean, escrowJson: String?, moves: List<Pair<Long, String>>) -> Unit,
    ) {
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
                writeOptional(
                    ref,
                    mapOf(
                        "hostEpoch" to prevEpoch + 1L,
                        "expiresAt" to currentServerTimeMs() + OnlineProtocol.ROOM_EXPIRY_MS,
                        "players/$newHostId/lastSeenAt" to ServerValue.TIMESTAMP,
                    ),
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
                            if (seq in 1..OnlineProtocol.MAX_MOVE_SEQ &&
                                !json.isNullOrBlank() &&
                                json.length <= OnlineProtocol.MAX_PACKET_BYTES
                            ) {
                                movesList.add(seq to json)
                            }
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
        // M11: queued guest packets replay on attach; hold them until
        // the VM installs the migrated host state.
        beginGameplayBuffering()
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
     * Old host returns after a migration: step down to guest listener and
     * resync from the new host instead of writing as a diverged host
     * (whose writes rules would silently deny).
     */
    private fun demoteToGuestRole(code: String, newHostId: String, newHostSeat: SeatId) {
        val ref = activeRoomRef ?: db?.child(code) ?: return
        // M11: checkpoint/moves/private replay on attach; hold them
        // until the VM finishes demotion (isHost=false, seq floors).
        beginGameplayBuffering()
        currentIsHost = false
        cachedHostId = newHostId
        cachedHostSeat = newHostSeat
        lastDispatchedStateJson = null
        lastActionListener?.let { lastActionRef?.removeEventListener(it) }
        lastActionListener = null
        lastActionRef = null
        nestedListeners.keys.filter { it.startsWith("lastAction/") }
            .forEach { detachNestedListener(it) }
        attachClientGameplayListeners(ref, currentLocalSeat)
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
        onPrivateHandsWritten: (Set<String>) -> Unit = {},
    ) {
        if (!OnlineProtocol.isValidRoomCode(code) || !currentIsHost) return
        val updates = HashMap<String, Any?>()
        // M12: checkpoint, private hands and escrow are separate
        // writes. Previously one atomic update meant an oversized
        // escrow (rules cap 65,536) or checkpoint denied the WHOLE
        // delivery — guests stuck with empty/wrong hands while the
        // host believed they were sent.
        if (publicStateJson.length <= 32_768) {
            updates["gameState"] = publicStateJson
        }
        val privateUids = mutableSetOf<String>()
        changedPrivateHandsByUid.forEach { (uid, handJson) ->
            if (uid.isNotBlank() && handJson.isNotBlank() &&
                handJson.length <= OnlineProtocol.MAX_PACKET_BYTES
            ) {
                updates["private/$uid"] = handJson
                privateUids.add(uid)
            }
        }
        val nowMs = currentServerTimeMs()
        if (nowMs - lastExpiryExtendMs > 10 * 60 * 1000L) {
            lastExpiryExtendMs = nowMs
            db?.child(OnlineProtocol.normalizeRoomCode(code))?.let { roomRef ->
                writeOptional(
                    roomRef,
                    mapOf("expiresAt" to nowMs + OnlineProtocol.ROOM_EXPIRY_MS),
                )
            }
        }
        val roomRef = db?.child(OnlineProtocol.normalizeRoomCode(code)) ?: return
        if (updates.isNotEmpty()) {
            roomRef.updateChildren(updates)
                .addOnSuccessListener {
                    // M12: only now may the VM mark these hands sent.
                    if (privateUids.isNotEmpty()) onPrivateHandsWritten(privateUids)
                }
        }
        writeEscrowSeparate(roomRef, escrowJson)
    }

    /**
     * Escrow in its own write (M12): a cap/permission failure here can
     * never block private-hand or checkpoint delivery. An oversized
     * escrow is skipped (previous escrow stays) rather than denying
     * the whole broadcast; blank clears it (match over).
     */
    private fun writeEscrowSeparate(roomRef: DatabaseReference, escrowJson: String?) {
        if (escrowJson == null) return
        if (escrowJson.isNotBlank() && escrowJson.length > 65_536) return
        roomRef.child("escrow").setValue(escrowJson.ifBlank { null })
    }

    /**
     * Host-only private distribution at deal time: each guest receives
     * exactly their own hand under `private/{uid}`, plus a fresh escrow.
     */
    fun writePrivateDistribution(
        code: String,
        privateHandsByUid: Map<String, String>,
        escrowJson: String?,
        onPrivateHandsWritten: (Set<String>) -> Unit = {},
    ) {
        if (!OnlineProtocol.isValidRoomCode(code) || !currentIsHost) return
        if (privateHandsByUid.isEmpty() && escrowJson == null) return
        val updates = HashMap<String, Any?>()
        val privateUids = mutableSetOf<String>()
        privateHandsByUid.forEach { (uid, handJson) ->
            if (uid.isNotBlank() && handJson.isNotBlank() &&
                handJson.length <= OnlineProtocol.MAX_PACKET_BYTES
            ) {
                updates["private/$uid"] = handJson
                privateUids.add(uid)
            }
        }
        val roomRef = db?.child(OnlineProtocol.normalizeRoomCode(code)) ?: return
        if (updates.isNotEmpty()) {
            roomRef.updateChildren(updates)
                .addOnSuccessListener {
                    if (privateUids.isNotEmpty()) onPrivateHandsWritten(privateUids)
                }
        }
        writeEscrowSeparate(roomRef, escrowJson)
    }

    /**
     * Guest -> host packet, written only under the sender's own uid node.
     * If auth is transiently unavailable mid-match the packet is queued
     * and retried on sign-in instead of being silently dropped; a full
     * queue surfaces a clear error.
     */
    fun sendPacket(code: String, jsonPayload: String) {
        if (!OnlineProtocol.isValidRoomCode(code)) return
        if (!OnlineProtocol.isPacketSizeOk(jsonPayload)) {
            onError("Move was too large to send — please try again.")
            return
        }
        val uid = currentUid()
        if (uid == null) {
            synchronized(pendingPackets) {
                if (pendingPackets.size >= 8) {
                    onError("Connection lost — your move was not sent. Check internet and try again.")
                    return
                }
                pendingPackets.addLast(code to jsonPayload)
            }
            ensureAnonymousSignIn { resolved ->
                if (resolved == null) {
                    synchronized(pendingPackets) { pendingPackets.clear() }
                    onError("Connection lost — your move was not sent. Check internet and try again.")
                }
            }
            return
        }
        db?.child(OnlineProtocol.normalizeRoomCode(code))
            ?.child("lastAction")?.child(uid)?.push()?.setValue(jsonPayload)
    }

    private fun flushPendingPackets(uid: String) {
        val queued = synchronized(pendingPackets) {
            val copy = pendingPackets.toList()
            pendingPackets.clear()
            copy
        }
        queued.forEach { (code, payload) ->
            db?.child(OnlineProtocol.normalizeRoomCode(code))
                ?.child("lastAction")?.child(uid)?.push()?.setValue(payload)
        }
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
        val nowMs = System.currentTimeMillis()
        if (!OnlineProtocol.rateGateOk(lastQuickChatSentMs, nowMs, 1_000L)) return
        lastQuickChatSentMs = nowMs
        val cleanText = text.trim().take(OnlineProtocol.MAX_QUICK_CHAT_CHARS)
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
        val nowMs = System.currentTimeMillis()
        if (!OnlineProtocol.rateGateOk(lastAlertSentMs, nowMs, 5_000L)) return
        lastAlertSentMs = nowMs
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
            val name = OnlineProtocol.sanitizeDisplayName(
                child.child("name").getValue(String::class.java),
                if (isBot) "Bot" else seat.name,
            )
            val onlineFlag = child.child("online").getValue(Boolean::class.java) ?: true
            val lastSeen = child.child("lastSeenAt").getValue(Long::class.java)
            // Stale heartbeat means gone even if the online flag is stuck true.
            val online = onlineFlag &&
                !OnlineProtocol.isHostStale(true, lastSeen, currentServerTimeMs())
            val avatarB64 = OnlineProtocol.sanitizeAvatar(
                child.child("avatarBase64").getValue(String::class.java),
            )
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
                    // M9: per-seat token bucket. Excess packets are
                    // dropped here — already deleted from RTDB, never
                    // dispatched, so they cannot amplify into a
                    // rejection + checkpoint broadcast on the host.
                    val bucket = synchronized(guestPacketBuckets) {
                        guestPacketBuckets.getOrPut(senderUid) {
                            OnlineProtocol.newGuestPacketBucket()
                        }
                    }
                    if (!bucket.tryAcquire(SystemClock.elapsedRealtime())) return@attachNestedPacketListener
                    dispatchGameplay(GameplayEvent.Packet(senderUid, payload))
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
                if (!OnlineProtocol.isPacketSizeOk(payload)) return
                onPayload(payload)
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
                if (json.length > OnlineProtocol.MAX_PACKET_BYTES) return
                dispatchGameplay(GameplayEvent.PrivateHand(json))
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
                if (stateJson.length > 32_768) return
                lastDispatchedStateJson = stateJson
                dispatchGameplay(GameplayEvent.State(stateJson))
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
                trimSeen(seenMoveKeys, cap = 4_096)
                val moveJson = snapshot.getValue(String::class.java) ?: return
                if (moveJson.length > OnlineProtocol.MAX_PACKET_BYTES) return
                val seq = key.toLongOrNull() ?: 0L
                dispatchGameplay(GameplayEvent.Move(seq, moveJson))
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
                if (json.length > 2_048) return
                dispatchGameplay(GameplayEvent.Rejection(json))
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
        bufferGameplayUntilReady: Boolean = false,
    ) {
        disconnect()
        dismissedNotified.set(false)
        activeRoomCode = code
        currentIsHost = isHost
        currentPlayerId = playerId
        currentLocalSeat = localSeat
        if (bufferGameplayUntilReady) beginGameplayBuffering()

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
                    writeOptional(
                        playerPresenceRef,
                        mapOf("lastSeenAt" to ServerValue.TIMESTAMP),
                    )
                }
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        connectedListener = connListener
        connectedRef?.addValueEventListener(connListener)

        // Presence heartbeat: lastSeenAt lets peers (and rules) tell a
        // stalled/frozen host from a live one even when online=true is stuck.
        heartbeatRunnable?.let { mainHandler.removeCallbacks(it) }
        val heartbeat = object : Runnable {
            override fun run() {
                if (activeRoomCode != code) return
                runCatching {
                    playerPresenceRef.updateChildren(mapOf("online" to true))
                    writeOptional(
                        playerPresenceRef,
                        mapOf("lastSeenAt" to ServerValue.TIMESTAMP),
                    )
                }
                mainHandler.postDelayed(this, OnlineProtocol.HEARTBEAT_INTERVAL_MS)
            }
        }
        heartbeatRunnable = heartbeat
        mainHandler.postDelayed(heartbeat, OnlineProtocol.HEARTBEAT_INTERVAL_MS)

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
                    if (currentIsHost && newHostId != currentPlayerId) {
                        demoteToGuestRole(code, newHostId, resolvedSeat)
                    }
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

        val epochRef = ref.child("hostEpoch")
        hostEpochRef = epochRef
        val epochListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val epoch = snapshot.getValue(Long::class.java) ?: return
                if (epoch > cachedHostEpoch) {
                    cachedHostEpoch = epoch
                    // A newer epoch while we still think we are host means
                    // someone migrated: demote if hostId is not us.
                    if (currentIsHost && cachedHostId.isNotBlank() &&
                        cachedHostId != currentPlayerId
                    ) {
                        demoteToGuestRole(code, cachedHostId, cachedHostSeat)
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        hostEpochListener = epochListener
        epochRef.addValueEventListener(epochListener)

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
                    val chatId = child.child("id").getValue(String::class.java)
                        ?.takeIf { it.isNotBlank() && it.length <= 128 } ?: continue
                    val chatTs = child.child("ts").getValue(Long::class.java)
                        ?: child.child("ts").getValue(Double::class.java)?.toLong()
                        ?: 0L
                    val chatText = child.child("text").getValue(String::class.java)
                    if (chatText.isNullOrBlank()) continue
                    if (chatTs < listenStartedServerMs - 2_000L) continue
                    val chatSeat = OnlineProtocol.seatForUid(cachedPlayerIdsBySeat, senderUid)
                        ?: continue
                    // M9 receiver gate: a modified client ignoring the
                    // sender-side 1s gate cannot spam reactions here.
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val lastDispatch = lastQuickChatDispatchMsByUid[senderUid] ?: 0L
                    if (!OnlineProtocol.rateGateOk(lastDispatch, nowElapsed, 800L)) continue
                    if (!seenQuickChatIds.add(chatId)) continue
                    trimSeen(seenQuickChatIds)
                    lastQuickChatDispatchMsByUid[senderUid] = nowElapsed
                    val cleanText = chatText.trim().take(OnlineProtocol.MAX_QUICK_CHAT_CHARS)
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
                        trimSeen(seenAlertKeys)
                        val type = alertSnap.child("type").getValue(String::class.java) ?: return
                        if (type != "SCREENSHOT_ALERT") return
                        val ts = alertSnap.child("timestamp").getValue(Long::class.java)
                            ?: alertSnap.child("timestamp").getValue(Double::class.java)?.toLong()
                            ?: currentServerTimeMs()
                        if (ts < listenStartedServerMs - 6_000L) return
                        // M9 receiver gate (sender gate is 5s).
                        val nowElapsed = SystemClock.elapsedRealtime()
                        val lastDispatch = lastAlertDispatchMsByUid[senderUid] ?: 0L
                        if (!OnlineProtocol.rateGateOk(lastDispatch, nowElapsed, 4_000L)) return
                        lastAlertDispatchMsByUid[senderUid] = nowElapsed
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
        heartbeatRunnable?.let { mainHandler.removeCallbacks(it) }
        heartbeatRunnable = null
        // Presence: leaving writes online=false explicitly instead of
        // relying only on the socket-drop onDisconnect hook.
        if (activeRoomCode.isNotBlank() && currentPlayerId.isNotBlank()) {
            runCatching {
                activePlayerPresenceRef?.updateChildren(
                    mapOf(
                        "online" to false,
                        "disconnectedAt" to ServerValue.TIMESTAMP,
                    ),
                )
            }
        }
        statusListener?.let { statusRef?.removeEventListener(it) }
        hostIdListener?.let { hostIdRef?.removeEventListener(it) }
        hostSeatListener?.let { hostSeatRef?.removeEventListener(it) }
        hostEpochListener?.let { hostEpochRef?.removeEventListener(it) }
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
        hostEpochListener = null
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
        hostEpochRef = null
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
        synchronized(gameplayBuffer) {
            gameplayBuffering = false
            gameplayBuffer.clear()
        }
        synchronized(guestPacketBuckets) { guestPacketBuckets.clear() }
        lastQuickChatDispatchMsByUid.clear()
        lastAlertDispatchMsByUid.clear()
        lastDispatchedStateJson = null
        activeRoomCode = ""
        currentPlayerId = ""
        currentIsHost = false
        currentLocalSeat = SeatId.SOUTH
        cachedHostSeat = SeatId.SOUTH
        cachedHostId = ""
        cachedHostEpoch = 0L
        synchronized(pendingPackets) { pendingPackets.clear() }
        cachedBotSeats = setOf(SeatId.NORTH, SeatId.EAST)
        cachedPlayers = emptyMap()
        cachedPresence = emptyMap()
        cachedAvatars = emptyMap()
        cachedPlayerIdsBySeat = emptyMap()
        dismissedNotified.set(false)
    }
}
