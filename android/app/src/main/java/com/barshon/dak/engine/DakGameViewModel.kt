package com.barshon.dak.engine

import android.annotation.SuppressLint
import android.app.Application
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.barshon.dak.BuildConfig
import com.barshon.dak.audio.SoundHapticsManager
import com.barshon.dak.data.AvatarStorage
import com.barshon.dak.data.BotDifficultyPref
import com.barshon.dak.data.DakPreferencesRepository
import com.barshon.dak.network.BluetoothProtocol
import com.barshon.dak.network.DakSyncCodec
import com.barshon.dak.network.NearbyBluetoothManager
import com.barshon.dak.network.OnlineProtocol
import com.barshon.dak.network.AdManager
import com.barshon.dak.network.OnlineRoomManager
import com.barshon.dak.network.PingMath
import com.barshon.dak.network.RemoteAdsManager
import com.barshon.dak.network.RemoteSponsorAd
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

private fun normalizeMatchTargetScore(score: Int): Int =
    (((score.coerceIn(15, 500) + 2) / 5) * 5).coerceIn(15, 500)

@OptIn(ExperimentalCoroutinesApi::class)
class DakGameViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = DakPreferencesRepository(application)
    private val sfx = SoundHapticsManager(application)
    private val bgCodecDispatcher = Dispatchers.Default.limitedParallelism(1)

    /** Last background song handed to the sound engine (avoids restarting music on every prefs emission). */
    private var lastAppliedBackgroundSong: BackgroundSong = BackgroundSong.CLASSIC_LOUNGE

    private val _uiState = MutableStateFlow(DakUiState())
    val uiState: StateFlow<DakUiState> = _uiState.asStateFlow()

    private val _pureState = MutableStateFlow(PureGameState())
    val pureState: StateFlow<PureGameState> = _pureState.asStateFlow()

    private val _remoteSponsorAd = MutableStateFlow(RemoteSponsorAd())
    val remoteSponsorAd: StateFlow<RemoteSponsorAd> = _remoteSponsorAd.asStateFlow()

    private val _remoteSponsorAdBitmap = MutableStateFlow<Bitmap?>(null)
    val remoteSponsorAdBitmap: StateFlow<Bitmap?> = _remoteSponsorAdBitmap.asStateFlow()

    private val roundCardMemory = RoundCardMemory()

    // Item 9: when animations are off, pacing delays collapse too
    // (visual snap alone would still feel slow). Updated from prefs.
    @Volatile
    private var animationsEnabledPref: Boolean = true

    private fun paceDelayMs(normalMs: Long): Long =
        if (animationsEnabledPref) normalMs else minOf(normalMs, 60L)

    private var localPlayerId: String = "dak_${Random.nextInt(100000, 999999)}"

    /**
     * Online identity: the anonymous Firebase Auth uid (P0-2). Empty until
     * sign-in resolves; online operations fail in OnlineRoomManager when
     * there is no uid instead of falling back to [localPlayerId], which is
     * now only the Bluetooth/offline identity.
     */
    @Volatile private var onlinePlayerId: String = ""

    private fun onlineId(): String = onlinePlayerId
    private val peerSeatByPlayerId = ConcurrentHashMap<String, SeatId>()
    private val nearbyEndpointBySeat = ConcurrentHashMap<SeatId, String>()
    // Bluetooth seat-reclaim (audit P1-7/P1-8, H3): host keeps only token
    // HASHES per seat; a guest keeps its own token (persisted on-device,
    // excluded from backup) bound to the issuing host's playerId. The
    // first JoinHello is always token-free; the guest presents the token
    // only after the host's SEAT_RECLAIM_CHALLENGE carries that same
    // hostId, so a spoofed host with the same advertised name never
    // receives it. playerId alone never reclaims.
    private val bluetoothReclaimHashBySeat = ConcurrentHashMap<SeatId, String>()
    // Previous token hash per seat: if the rotated SEAT_TOKEN packet was
    // lost in the disconnect, the guest presents the previous token and
    // must still reclaim (see BluetoothProtocol.reclaimTokenMatchesAny).
    private val bluetoothReclaimPrevHashBySeat = ConcurrentHashMap<SeatId, String>()
    @Volatile private var myBluetoothReclaimToken: String? = null
    // playerId of the host that issued myBluetoothReclaimToken (H3).
    @Volatile private var myBluetoothReclaimHostId: String = ""
    @Volatile private var nearbyHostEndpointId: String? = null
    @Volatile private var nearbyHostName: String = ""
    // Host-side pending Bluetooth seat swaps (M6): a SwapResponse is only
    // honoured when it matches a swap this host actually forwarded or
    // sent, from the target seat, within the expiry — never unsolicited.
    private data class PendingBluetoothSwap(
        val requestId: String,
        val fromSeat: SeatId,
        val toSeat: SeatId,
        val expiresAtElapsedMs: Long,
    )
    private val pendingBluetoothSwaps = ConcurrentHashMap<String, PendingBluetoothSwap>()
    @Volatile private var awaitingNearbyReconnect: Boolean = false
    private val remoteHumanSeats = ConcurrentHashMap.newKeySet<SeatId>()
    private val disconnectGraceJobs = mutableMapOf<SeatId, Job>()
    // Offline debounce for the "Reconnecting..." pill (see handleOnlineLobbySync
    // and isPeerOfflineDebounced): Firebase presence is edge-triggered — every
    // socket blip (radio handover, Wi-Fi power-save, brief reconnect) flips
    // `players/<pid>/online` false→true within milliseconds, and the old code
    // showed the pill on the FIRST `false` sample, so the host saw it flash
    // again and again on a healthy connection. A peer only counts as offline
    // after `false` has persisted for peerOfflineDebounceMs; a genuinely-gone
    // peer still shows the pill (3s later) and the 45s grace/dismiss still
    // runs from that moment.
    private val peerOfflineDebounceMs = 3_000L
    private val peerOfflineSinceElapsedMs = mutableMapOf<SeatId, Long>()
    private val peerOfflineDebounceJobs = mutableMapOf<SeatId, Job>()
    private val avatarCache = ConcurrentHashMap<String, String>()
    private val playerIdBySeat = ConcurrentHashMap<SeatId, String>()
    private val lastBroadcastHandSigBySeat = ConcurrentHashMap<SeatId, String>()
    // M12: hand signatures whose online write is in flight. A seat's
    // signature moves to lastBroadcastHandSigBySeat only when the
    // write actually succeeds — marking it before the ack left guests
    // stuck with empty/wrong hands after a denied atomic update.
    private val pendingHandSigBySeat = ConcurrentHashMap<SeatId, String>()
    // M9: online rejection/checkpoint coalescing (per seat + global).
    private val lastRejectionSentMsBySeat = ConcurrentHashMap<SeatId, Long>()
    @Volatile private var lastRejectionBroadcastMs: Long = 0L
    // Checkpoint-before-seat guard (online/BT low): a restarted guest
    // must not apply checkpoint/moves/private hand as the default
    // SOUTH seat before the host/roster assigns its real seat.
    @Volatile private var remoteSeatAssigned: Boolean = false

    private var deckQueue: MutableList<Card> = mutableListOf()
    /** Background match coroutines (TASK 1a): every one is tracked here so
     * leaving for Home can cancel it immediately — a bot move, deal wave,
     * trick sweep or auto-play must never keep running (or playing sounds)
     * after the match is gone. Home is `phase == GamePhase.TITLE`; there is
     * no Screen enum / isMatchActive flag in this codebase.
     * - [dealJob]: deal waves 1-3 + trump-reveal card animation (never
     *   overlaps a deal, so they share this field).
     * - [trickResolutionJob]: 900ms + 380ms trick sweep / collect.
     * - [botTurnJob]: bot thinking + move (was `aiJob`).
     * - [autoPlayJob]: turn-timeout auto-play (was `turnTimeoutJob`). */
    private var dealJob: Job? = null
    private var trickResolutionJob: Job? = null
    private var botTurnJob: Job? = null
    private var autoPlayJob: Job? = null
    private var clientAnimJob: Job? = null
    // Guest animation queue: PlayCard/ShowTrump moves that arrive while a
    // trick sweep or trump reveal is still animating locally. Applying them
    // instantly overwrote center cards mid-animation (cards left before
    // their throw/sweep finished); they drain in order once it completes.
    private val pendingGuestAnimMoves = ArrayDeque<DakSyncCodec.AuthorityMove>()

    /**
     * Single serial guest inbound queue (item 1): every host move,
     * checkpoint, private hand and rejection applies strictly in
     * arrival order through this one drain, paced by the throw/sweep/
     * reveal animation, instead of each handler racing on its own
     * launch. A move-seq gap is buffered in [gapBufferedMoves] and
     * healed by a snapshot resync, never applied out of order.
     */
    private sealed interface GuestInbound {
        data class Move(
            val seq: Long,
            val json: String,
            val alreadyGated: Boolean = false,
        ) : GuestInbound
        data class Checkpoint(val json: String) : GuestInbound
        data class PrivateHand(val json: String) : GuestInbound
        data class Rejection(val json: String) : GuestInbound
    }

    private val guestInboundQueue = ArrayDeque<GuestInbound>()
    private val guestInboundLock = Any()
    private var guestInboundDrainJob: Job? = null
    private val gapBufferedMoves =
        OnlineProtocol.MoveGapBuffer(capacity = 64)
    @Volatile private var gapDrainInProgress: Boolean = false
    @Volatile private var lastResyncRequestElapsedMs: Long = 0L
    @Volatile private var pendingSnapshotStateSeq: Long = 0L
    @Volatile private var pendingSnapshotSinceElapsedMs: Long = 0L
    @Volatile private var lastSnapshotHandVersionApplied: Long = 0L
    private var guestStaleWatchdogJob: Job? = null
    // Host proxy seats (item 3): disconnected remote humans the host
    // auto-plays for until they return. AFK-connected seats are only
    // proxy-played on their turn timeout, never added here.
    private val proxySeats = ConcurrentHashMap.newKeySet<SeatId>()
    private val lastSnapshotSentMsBySeat = ConcurrentHashMap<SeatId, Long>()
    // Bluetooth approval queue: simultaneous guests must not overwrite
    // each other's approval slot (orphaned guests timed out at 30s).
    private data class PendingNearbyApproval(val endpointId: String, val name: String, val digits: String)
    private val pendingNearbyApprovals = ArrayDeque<PendingNearbyApproval>()
    @Volatile private var lastGuestPlayAppliedAtMs: Long = 0L
    private var guestAnimDrainJob: Job? = null
    @Volatile private var nearbyConnectingEndpointId: String? = null
    private var countdownTickJob: Job? = null
    private var nextRoundCountdownJob: Job? = null
    private var screenshotAlertJob: Job? = null
    private var pendingAckTimeoutJob: Job? = null
    private var hostWatchdogJob: Job? = null
    private var reactionCounter = 1L
    private val lastBotReactionAtMs = mutableMapOf<SeatId, Long>()
    private var quickChatCounter = 1L
    private var swapRequestCounter = 1L
    private val ignoredQuickChatIds = java.util.Collections.synchronizedSet(HashSet<String>())
    private val hostStateSeq = AtomicLong(0L)
    private val hostMoveSeq = AtomicLong(0L)
    @Volatile private var lastAppliedStateSeq = 0L
    @Volatile private var lastAppliedMoveSeq = 0L
    // M12: newest private-hand version applied (host stateSeq at send).
    @Volatile private var lastAppliedPrivateHandVersion = 0L
    @Volatile private var lastHostActivityElapsedMs = 0L
    @Volatile private var hostOfflineSinceElapsedMs = 0L
    @Volatile private var migrationInFlight = false
    @Volatile private var migrationAttempts = 0
    @Volatile private var nextMigrationAttemptElapsedMs = 0L
    // False only transiently while an escrow-null/corrupt migration or
    // host-rejoin is being recovered (H4): guest hands are unknown
    // locally, so private hands/escrow must be preserved, never
    // overwritten with the empty guest view. Recovery restarts the round
    // fresh (see restartRoundAfterEscrowLoss), which sets this true again
    // with a deal this host actually knows.
    @Volatile private var authoritativeHandsKnown = true
    private var optimisticRollbackState: DakUiState? = null
    private var hostClockOffsetMs: Long = 0L
    private var hasCheckedPendingOnlineSession = false
    private var pausedTurnRemainingMs: Long = 20_000L

    /**
     * Monotonic anchor for timed-unlock "now": winding the wall clock back
     * mid-process cannot stretch a 1-hour unlock (see MonotonicClockAnchor).
     */
    private val unlockClockAnchor = MonotonicClockAnchor(
        anchorWallMs = System.currentTimeMillis(),
        anchorElapsedMs = SystemClock.elapsedRealtime(),
    )

    private fun unlockNowMs(): Long = unlockClockAnchor.nowMs(
        wallMs = System.currentTimeMillis(),
        elapsedMs = SystemClock.elapsedRealtime(),
    )

    /** Turn-timer state parked while a fullscreen ad covers an offline match. */
    private var adPausedTurnRemainingMs: Long? = null
    private var adPausedTurnSeat: SeatId? = null
    private var adPausedTurnPhase: GamePhase? = null
    private var hasRecordedCurrentMatchStats: Boolean = false
    private var lostTrumpTrickInCurrentMatch: Boolean = false
    /** Round whose career/daily stats are already recorded (persisted in the save). */
    private var statsRecordedForRound: Int = 0
    /**
     * Serializes every offline save/clear in enqueue order. Without this,
     * a clear launched on Main and a snapshot launched on the codec
     * dispatcher could land in either order — resurrecting a dead match
     * or deleting a fresh snapshot.
     */
    private val offlineSaveMutex = Mutex()
    @Volatile private var offlineSaveFailureToastShown: Boolean = false
    @Volatile private var validatedSavedMatchJsonHash: Int = 0
    private var lastClientActionElapsedMs: Long = 0L
    private var resumeCheckInFlight: Boolean = false

    /**
     * Session generation guard (v51): every private-room session
     * (online create/join/rejoin, Bluetooth host/discovery) begins a
     * new generation; teardown ([disconnectPrivateRoom]/[returnToHome])
     * invalidates it. Async closures capture their generation and
     * no-op if it is no longer current, and the manager-registered
     * callbacks (constructed once in init) only run while a session of
     * their channel is live — a late callback from a torn-down room
     * can never clobber Home, an offline match or the next room.
     */
    private val sessionGeneration = AtomicLong(0L)
    @Volatile private var activeSessionChannel: PrivateChannel? = null

    /** Single-flight create/join/host/discovery/rejoin start. */
    private val sessionStartInFlight = AtomicBoolean(false)

    /** Single-flight private-match start (double-tap deal guard). */
    private val startMatchInFlight = AtomicBoolean(false)

    /** Round already settled by [finishRound]; cleared on [startRound]. */
    @Volatile private var finishedRoundKey: String? = null

    private fun beginSession(channel: PrivateChannel): Long {
        activeSessionChannel = channel
        return sessionGeneration.incrementAndGet()
    }

    private fun isCurrentSession(generation: Long, channel: PrivateChannel): Boolean =
        generation == sessionGeneration.get() && activeSessionChannel == channel

    private fun isSessionLive(channel: PrivateChannel): Boolean =
        activeSessionChannel == channel

    private fun invalidateSession() {
        activeSessionChannel = null
        sessionStartInFlight.set(false)
        startMatchInFlight.set(false)
        sessionGeneration.incrementAndGet()
    }

    /**
     * Claims the single-flight session start; false = a start is
     * already in flight and this tap must not tear it down. A watchdog
     * releases the claim if the manager never calls back, so the user
     * can retry instead of being locked out for the process.
     */
    private fun claimSessionStart(): Boolean =
        sessionStartInFlight.compareAndSet(false, true)

    /**
     * Begins the claimed session after the starter's teardown of the
     * previous room (which clears the claim): re-arms the single-flight
     * flag under the new generation and releases it if the manager
     * never calls back, so the user can retry instead of being locked
     * out for the process. Returns the session generation to capture
     * in the starter's async callbacks.
     */
    private fun beginSessionStart(channel: PrivateChannel): Long {
        val generation = beginSession(channel)
        sessionStartInFlight.set(true)
        viewModelScope.launch {
            delay(45_000L)
            if (isCurrentSession(generation, channel) &&
                !_uiState.value.privateRoom.isConnected
            ) {
                sessionStartInFlight.set(false)
            }
        }
        return generation
    }

    private data class OfflineUndoSnapshot(
        val uiState: DakUiState,
        val pureState: PureGameState,
        val deckQueue: List<Card>,
        val memoryPlays: List<Pair<SeatId, Card>>,
        val memoryVoids: List<Pair<SeatId, Suit>>,
        val lostTrumpTrick: Boolean,
    )

    private var offlineUndoSnapshot: OfflineUndoSnapshot? = null

    private lateinit var onlineRoomManager: OnlineRoomManager
    private lateinit var nearbyBluetoothManager: NearbyBluetoothManager

    init {
        onlineRoomManager = OnlineRoomManager(
            context = application,
            onStateReceived = { publicJson ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) {
                    handleRemotePublicState(publicJson)
                }
            },
            onPrivateHandReceived = { handJson ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) {
                    handleRemotePrivateHand(handJson)
                }
            },
            onPacketReceived = { senderUid, packetJson ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) {
                    handleIncomingPacket(packetJson, senderUid = senderUid)
                }
            },
            onLobbyPlayersChanged = { players, presence, avatars, playerIdsBySeat, botSeats, hostSeat, hostId, teamX, teamY, format ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) handleOnlineLobbySync(
                    players = players,
                    presence = presence,
                    avatars = avatars,
                    playerIdsBySeat = playerIdsBySeat,
                    botSeats = botSeats,
                    hostSeat = hostSeat,
                    hostId = hostId,
                    teamX = teamX,
                    teamY = teamY,
                    format = format,
                )
            },
            onMoveAdded = { seq, moveJson ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) {
                    handleAuthorityMoveJson(seq, moveJson)
                }
            },
            onRoomStatusChanged = { status ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM) &&
                    status == "PLAYING" && _uiState.value.phase == GamePhase.TITLE && !isActiveMultiplayerHost()) {
                    val code = _uiState.value.privateRoom.roomCode
                    if (OnlineProtocol.isValidRoomCode(code)) {
                        prefsRepo.saveActiveOnlineSessionSync(
                            roomCode = code,
                            playerId = onlineId(),
                            seat = _uiState.value.localSeat,
                            teamId = _uiState.value.localSeat.team,
                            isHost = false,
                        )
                    }
                }
            },
            onSwapRequestReceived = { req ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) _uiState.update { curr ->
                    if (curr.phase != GamePhase.TITLE) {
                        curr.copy(privateRoom = curr.privateRoom.copy(pendingSwapRequest = null))
                    } else {
                        curr.copy(privateRoom = curr.privateRoom.copy(pendingSwapRequest = req))
                    }
                }
            },
            onHostMigrated = { newHostId, newHostSeat ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) {
                    handleObservedHostMigration(newHostId, newHostSeat)
                }
            },
            onQuickChatReceived = { chatId, seat, text ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM) &&
                    !ignoredQuickChatIds.remove(chatId)
                ) {
                    showSeatReaction(seat, text)
                }
            },
            onScreenshotAlertReceived = { alertId, username, ts ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) {
                    showScreenshotAlertBanner(alertId, username, ts)
                }
            },
            onRoomDismissed = { reason ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) {
                    handleMatchDismissed(reason)
                }
            },
            onVersionMismatch = { msg ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) {
                    handleVersionMismatch(msg)
                }
            },
            onActionRejected = { json ->
                if (isSessionLive(PrivateChannel.ONLINE_ROOM)) {
                    handleActionRejectedJson(json)
                }
            },
            onIdentityResolved = { uid -> onlinePlayerId = uid },
            onError = { err ->
                if (!isSessionLive(PrivateChannel.ONLINE_ROOM)) return@OnlineRoomManager
                sessionStartInFlight.set(false)
                pendingAckTimeoutJob?.cancel()
                val rollback = optimisticRollbackState
                optimisticRollbackState = null
                _uiState.update { curr ->
                    val base = rollback ?: curr
                    base.copy(
                        isWaitingForHostAck = false,
                        pendingActionSeq = 0L,
                        privateRoom = base.privateRoom.copy(
                            isBusy = false,
                            isVersionMismatchError = false,
                            errorMessage = err,
                        )
                    )
                }
            },
        )

        nearbyBluetoothManager = NearbyBluetoothManager(
            context = application,
            onHostFound = { endpointId, hostName ->
                if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return@NearbyBluetoothManager
                if (awaitingNearbyReconnect && hostName == nearbyHostName) {
                    awaitingNearbyReconnect = false
                    connectToNearbyHost(NearbyDiscoveredHost(endpointId, hostName))
                } else _uiState.update { curr ->
                    val list = curr.privateRoom.discoveredNearbyHosts
                    val updated = if (list.any { it.endpointId == endpointId }) {
                        list.map { if (it.endpointId == endpointId) NearbyDiscoveredHost(endpointId, hostName) else it }
                    } else {
                        list + NearbyDiscoveredHost(endpointId, hostName)
                    }
                    curr.copy(
                        privateRoom = curr.privateRoom.copy(
                            discoveredNearbyHosts = updated,
                            errorMessage = null,
                        )
                    )
                }
            },
            onHostLost = { endpointId ->
                if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return@NearbyBluetoothManager
                _uiState.update { curr ->
                    curr.copy(
                        privateRoom = curr.privateRoom.copy(
                            discoveredNearbyHosts = curr.privateRoom.discoveredNearbyHosts.filterNot { it.endpointId == endpointId },
                        )
                    )
                }
            },
            onPeerConnected = { endpointId, peerName ->
                if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return@NearbyBluetoothManager
                val generation = sessionGeneration.get()
                val room = _uiState.value.privateRoom
                if (room.isHost) {
                    val count = nearbyBluetoothManager.connectedCount
                    _uiState.update { curr ->
                        curr.copy(
                            privateRoom = curr.privateRoom.copy(
                                isConnected = true,
                                isBusy = false,
                                connectedPeerCount = count,
                                statusMessage = "Nearby Radar active • $count/3 friends connected",
                                errorMessage = null,
                            )
                        )
                    }
                    broadcastPeerLobbySync()
                } else {
                    nearbyConnectingEndpointId = null
                    nearbyHostEndpointId = endpointId
                    nearbyHostName = peerName
                    awaitingNearbyReconnect = false
                    // Load the persisted reclaim binding (H3) but do NOT
                    // send the token yet: the first JoinHello is always
                    // token-free. It is presented only if this host
                    // challenges with the bound hostId.
                    if (myBluetoothReclaimToken.isNullOrBlank()) {
                        prefsRepo.loadBluetoothReclaimSync()?.let { (token, _, hostId) ->
                            myBluetoothReclaimToken = token
                            myBluetoothReclaimHostId = hostId
                        }
                    }
                    val myName = _uiState.value.localPlayerName.ifBlank { "Friend" }
                    val myAvatarB64 = _uiState.value.localAvatarBase64
                    if (!myAvatarB64.isNullOrBlank()) {
                        avatarCache[localPlayerId] = myAvatarB64
                    }
                    _uiState.update { curr ->
                        curr.copy(
                            matchMode = MatchMode.PRIVATE,
                            privateRoom = curr.privateRoom.copy(
                                isHost = false,
                                isConnected = true,
                                isBusy = false,
                                isNearbyScanning = false,
                                nearbyReconnectAvailable = false,
                                statusMessage = "Connected to $peerName! Syncing Lobby...",
                                errorMessage = null,
                            )
                        )
                    }
                    // Token-free first JoinHello (H3): a same-name spoofed
                    // host must never receive the reclaim token.
                    val helloJson = DakSyncCodec.encodeClientPacket(
                        DakSyncCodec.ClientPacket.JoinHello(localPlayerId, myName, myAvatarB64)
                    )
                    nearbyBluetoothManager.broadcastJson(helloJson)
                    // JoinHello retry: one lost/raced packet used to leave
                    // the guest stuck on "Syncing Lobby..." forever.
                    viewModelScope.launch {
                        repeat(8) {
                            delay(2_000L)
                            if (!isCurrentSession(generation, PrivateChannel.BLUETOOTH_NEARBY) ||
                                remoteSeatAssigned || nearbyHostEndpointId != endpointId
                            ) return@launch
                            nearbyBluetoothManager.broadcastJson(helloJson)
                        }
                    }
                }
            },
            onPeerDisconnected = { endpointId ->
                if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return@NearbyBluetoothManager
                val lostSeat = nearbyEndpointBySeat.entries.firstOrNull { it.value == endpointId }?.key
                if (lostSeat != null) {
                    nearbyEndpointBySeat.remove(lostSeat)
                    // A disconnected seat can no longer consent to a swap (M6).
                    pendingBluetoothSwaps.entries.removeAll { (_, pending) ->
                        pending.fromSeat == lostSeat || pending.toSeat == lostSeat
                    }
                }
                val room = _uiState.value.privateRoom
                if (room.isHost) {
                    val count = nearbyBluetoothManager.connectedCount
                    if (_uiState.value.phase == GamePhase.TITLE && lostSeat != null) {
                        val lostPid = playerIdBySeat[lostSeat]
                        if (lostPid != null) peerSeatByPlayerId.remove(lostPid)
                        playerIdBySeat.remove(lostSeat)
                        remoteHumanSeats.remove(lostSeat)
                        _uiState.update { curr ->
                            val updatedSeats = curr.privateRoom.joinedSeats - lostSeat
                            val updatedPresence = curr.privateRoom.peerPresence - lostSeat
                            val updatedAvatars = curr.privateRoom.joinedAvatarBase64 - lostSeat
                            curr.copy(
                                playerNames = curr.playerNames + (lostSeat to "Bot"),
                                seatAvatarBase64 = curr.seatAvatarBase64 - lostSeat,
                                peerOnlineStatus = updatedPresence,
                                remoteHumanSeats = remoteHumanSeats.toSet(),
                                privateRoom = curr.privateRoom.copy(
                                    connectedPeerCount = count,
                                    joinedSeats = updatedSeats,
                                    peerPresence = updatedPresence,
                                    joinedAvatarBase64 = updatedAvatars,
                                    statusMessage = "Nearby Radar active • $count/3 friends connected",
                                )
                            )
                        }
                        broadcastPeerLobbySync()
                    } else {
                        _uiState.update { curr ->
                            val updatedPresence = curr.privateRoom.peerPresence.toMutableMap()
                            if (lostSeat != null) {
                                updatedPresence[lostSeat] = false
                                // Re-advertise so the guest can rediscover
                                // this table and reclaim its seat (P1-8);
                                // the match is NOT ended on disconnect.
                                nearbyBluetoothManager.resumeAdvertisingForRejoin()
                                // Proxy auto-play after the short
                                // grace; seat reclaim stays open.
                                schedulePeerDisconnectGrace(
                                    lostSeat,
                                    curr.playerNames[lostSeat] ?: "A player",
                                )
                            }
                            curr.copy(
                                peerOnlineStatus = updatedPresence,
                                privateRoom = curr.privateRoom.copy(
                                    connectedPeerCount = count,
                                    peerPresence = updatedPresence,
                                    statusMessage = "Nearby Radar active • $count/3 friends connected",
                                )
                            )
                        }
                        broadcastPeerLobbySync()
                    }
                } else {
                    nearbyHostEndpointId = null
                    // Stale queued events must not apply after the
                    // reconnect snapshot rebuilds the table.
                    clearGuestInboundQueue()
                    val inMatch = _uiState.value.phase != GamePhase.TITLE &&
                        _uiState.value.phase != GamePhase.MATCH_OVER
                    _uiState.update { curr ->
                        curr.copy(
                            privateRoom = curr.privateRoom.copy(
                                isConnected = false,
                                isBusy = false,
                                // Mid-match the table is kept and rejoin is
                                // offered; disconnect never ends it (P1-8).
                                nearbyReconnectAvailable = inMatch,
                                statusMessage = if (inMatch) {
                                    "Disconnected from host — your seat is auto-playing until you return. Tap Reconnect."
                                } else {
                                    curr.privateRoom.statusMessage
                                },
                                errorMessage = if (inMatch) null else "Disconnected from Nearby Host",
                            )
                        )
                    }
                }
            },
            onPacketReceived = { endpointId, json ->
                if (isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) {
                    handlePeerJson(json, senderEndpointId = endpointId)
                }
            },
            onConnectionApprovalRequested = { endpointId, peerName, digits ->
                if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return@NearbyBluetoothManager
                if (pendingNearbyApprovals.none { it.endpointId == endpointId }) {
                    pendingNearbyApprovals.addLast(PendingNearbyApproval(endpointId, peerName, digits))
                }
                val head = pendingNearbyApprovals.firstOrNull()
                if (head != null) {
                    _uiState.update { curr ->
                        curr.copy(
                            privateRoom = curr.privateRoom.copy(
                                pendingNearbyApprovalEndpointId = head.endpointId,
                                pendingNearbyApprovalName = head.name,
                                pendingNearbyApprovalDigits = head.digits,
                                statusMessage = "${head.name} wants to join — check the code matches their phone, then Approve.",
                            )
                        )
                    }
                }
            },
            onAuthenticationDigits = { peerName, digits ->
                if (isSessionLive(PrivateChannel.BLUETOOTH_NEARBY) && digits.isNotBlank()) {
                    _uiState.update { curr ->
                        curr.copy(
                            privateRoom = curr.privateRoom.copy(
                                statusMessage = "Connecting to $peerName — code $digits must match the host's screen.",
                            )
                        )
                    }
                }
            },
            onDiscoveryTimeout = {
                if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return@NearbyBluetoothManager
                sessionStartInFlight.set(false)
                awaitingNearbyReconnect = false
                _uiState.update { curr ->
                    curr.copy(
                        privateRoom = curr.privateRoom.copy(
                            isBusy = false,
                            isNearbyScanning = false,
                            discoveredNearbyHosts = emptyList(),
                            errorMessage = "No nearby Dak host found in 60 seconds. Make sure the host is on the Nearby lobby screen, Bluetooth is ON, and you are close — then scan again.",
                        )
                    )
                }
            },
            shouldAutoApproveRejoin = { peerName ->
                // Mid-match rejoin of a known, currently-disconnected
                // seat holder: accept the Nearby connection without a
                // manual tap (host is playing; the 30s approval timeout
                // disconnected rejoining guests repeatedly). The seat
                // itself is still gated by the reclaim token.
                val st = _uiState.value
                isSessionLive(PrivateChannel.BLUETOOTH_NEARBY) &&
                    st.privateRoom.isHost &&
                    st.phase != GamePhase.TITLE &&
                    st.phase != GamePhase.MATCH_OVER &&
                    remoteHumanSeats.any { seat ->
                        !nearbyEndpointBySeat.containsKey(seat) &&
                            st.playerNames[seat]?.equals(peerName, ignoreCase = true) == true
                    }
            },
            onLatencyMeasured = { endpointId, rttMs ->
                if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return@NearbyBluetoothManager
                val state = _uiState.value
                val seat = if (state.privateRoom.isHost) {
                    nearbyEndpointBySeat.entries.firstOrNull { it.value == endpointId }?.key
                } else {
                    state.privateRoom.hostSeat
                }
                if (seat != null) {
                    updatePeerPing(seat, rttMs)
                }
            },
            onError = { err ->
                if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return@NearbyBluetoothManager
                sessionStartInFlight.set(false)
                nearbyConnectingEndpointId = null
                _uiState.update { curr ->
                    curr.copy(
                        privateRoom = curr.privateRoom.copy(
                            isBusy = false,
                            isNearbyScanning = false,
                            // Approval timeout/reject must not leave a
                            // stale approval dialog on screen.
                            pendingNearbyApprovalEndpointId =
                                if (err.contains("timed out")) null
                                else curr.privateRoom.pendingNearbyApprovalEndpointId,
                            pendingNearbyApprovalName =
                                if (err.contains("timed out")) ""
                                else curr.privateRoom.pendingNearbyApprovalName,
                            pendingNearbyApprovalDigits =
                                if (err.contains("timed out")) ""
                                else curr.privateRoom.pendingNearbyApprovalDigits,
                            errorMessage = err,
                        )
                    )
                }
            },
        )

        logAnalyticsEvent(FirebaseAnalytics.Event.APP_OPEN)

        // Timed-unlock expiry enforcement: a premium song/theme whose hour
        // runs out (incl. while playing / mid-match) falls back gracefully
        // instead of playing/applying forever.
        viewModelScope.launch {
            while (isActive) {
                delay(30_000L)
                enforceTimedUnlockExpiry()
            }
        }

        // A fullscreen ad over an offline match parks the turn timer (and
        // bot jobs); dismissing it resumes with the remaining time, so a
        // 30s rewarded ad cannot burn the player's 20s turn.
        viewModelScope.launch {
            AdManager.isFullscreenAdShowing.collect { showing ->
                if (showing) parkOfflineTurnTimerForAd() else resumeOfflineTurnTimerAfterAd()
            }
        }

        // Remote Sponsor Ad loader (fails silently offline)
        viewModelScope.launch {
            runCatching {
                val ad = RemoteAdsManager.fetchSponsorAd(getApplication<Application>())
                _remoteSponsorAd.value = ad
                if (ad.isDisplayable && ad.imageUrl.isNotBlank()) {
                    _remoteSponsorAdBitmap.value = RemoteAdsManager.fetchAdImageBitmap(ad.imageUrl)
                }
            }.onFailure { Log.w("DakVM", "sponsor ad load failed: ${it.message}") }
        }

        // Load local custom profile photo thumbnail on IO if present
        viewModelScope.launch(Dispatchers.IO) {
            val loadedB64 = AvatarStorage.loadLocalAvatarBase64(application)
            if (!loadedB64.isNullOrBlank()) {
                _uiState.update { curr ->
                    val mySeat = if (curr.matchMode == MatchMode.PRIVATE && curr.privateRoom.isConnected) {
                        curr.localSeat
                    } else {
                        SeatId.SOUTH
                    }
                    curr.copy(
                        localAvatarBase64 = loadedB64,
                        seatAvatarBase64 = curr.seatAvatarBase64 + (mySeat to loadedB64),
                        privateRoom = curr.privateRoom.copy(
                            joinedAvatarBase64 = curr.privateRoom.joinedAvatarBase64 + (mySeat to loadedB64),
                        ),
                    )
                }
            }
        }

        // Preferences flow observer (defense in depth: the prefs flow itself
        // never throws after the DakPreferences guards, but a failure here
        // must never take down the app — the game runs on safe defaults).
        viewModelScope.launch {
            // v21 one-time default-theme migration (EMERALD -> LIQUID_GLASS).
            runCatching { prefsRepo.migrateDefaultThemeOnce() }
            // Bound clock-manipulated unlock expiries/ad views in storage,
            // so the read-side clamps cannot re-extend them forever.
            runCatching { prefsRepo.clampPersistTimedUnlocks() }
            localPlayerId = prefsRepo.getOrCreatePlayerId()
            prefsRepo.prefsFlow
                .catch { e -> Log.w("DakVM", "prefs flow failed, keeping defaults: ${e.message}") }
                .collect { prefs ->
                animationsEnabledPref = prefs.animationsEnabled
                sfx.soundEnabled = prefs.soundEnabled
                sfx.vibrationEnabled = prefs.vibrationEnabled
                sfx.audioTheme = prefs.audioTheme
                sfx.updateMusicSettings(prefs.musicEnabled, prefs.musicVolume)
                // Premium song expiry is enforced on restart too: an expired
                // selected song never reaches the sound engine.
                val unlockNow = unlockNowMs()
                val effectiveSong = if (
                    prefs.selectedBackgroundSong.isPremium &&
                    !isTimedUnlockActive(
                        prefs.timedSongUnlocks[prefs.selectedBackgroundSong] ?: 0L,
                        unlockNow,
                    )
                ) {
                    BackgroundSong.CLASSIC_LOUNGE
                } else {
                    prefs.selectedBackgroundSong
                }
                val effectiveTheme = if (
                    prefs.selectedTableTheme.isPremium &&
                    !isTimedUnlockActive(
                        prefs.unlockedThemeExpiresAtEpochMs[prefs.selectedTableTheme] ?: 0L,
                        unlockNow,
                    )
                ) {
                    TableTheme.LIQUID_GLASS
                } else {
                    prefs.selectedTableTheme
                }
                if (effectiveSong != lastAppliedBackgroundSong) {
                    lastAppliedBackgroundSong = effectiveSong
                    sfx.setBackgroundSong(effectiveSong)
                }
                _uiState.update { curr ->
                    val realName = prefs.playerName.trim()
                    val mySeat = if (curr.matchMode == MatchMode.PRIVATE && curr.privateRoom.isConnected) {
                        curr.localSeat
                    } else {
                        curr.privateRoom.localSeat
                    }
                    val updatedNames = curr.playerNames.toMutableMap().apply {
                        if (realName.isNotEmpty()) {
                            this[mySeat] = realName
                        }
                    }
                    val updatedTeams = if (curr.matchMode == MatchMode.OFFLINE) {
                        mapOf(TeamId.X to prefs.teamXName, TeamId.Y to prefs.teamYName)
                    } else {
                        curr.teamNames
                    }
                    val updatedPoints = if (curr.phase == GamePhase.TITLE && curr.roundHistory.isEmpty()) {
                        mapOf(TeamId.X to prefs.savedScoreX, TeamId.Y to prefs.savedScoreY)
                    } else {
                        curr.cumulativePoints
                    }
                    val updatedJoinedSeats = curr.privateRoom.joinedSeats.toMutableMap().apply {
                        if (realName.isNotEmpty() && (curr.privateRoom.isHost || curr.privateRoom.isConnected)) {
                            this[curr.privateRoom.localSeat] = realName
                        }
                    }
                    val resolvedTarget = if (
                        curr.phase != GamePhase.TITLE &&
                        curr.matchMode == MatchMode.PRIVATE &&
                        !curr.privateRoom.isHost
                    ) {
                        curr.matchTargetScore.coerceIn(15, 500)
                    } else {
                        prefs.matchTargetScore.coerceIn(15, 500)
                    }
                    curr.copy(
                        isPrefsLoaded = true,
                        localPlayerName = realName,
                        playerNames = updatedNames,
                        teamNames = updatedTeams,
                        avatarIndex = prefs.avatarIndex,
                        matchTargetScore = resolvedTarget,
                        soundEnabled = prefs.soundEnabled,
                        vibrationEnabled = prefs.vibrationEnabled,
                        musicEnabled = prefs.musicEnabled,
                        musicVolume = prefs.musicVolume,
                        appLanguage = prefs.appLanguage,
                        botDifficulty = when (prefs.botDifficulty) {
                            BotDifficultyPref.EASY -> BotDifficulty.EASY
                            BotDifficultyPref.HARD -> BotDifficulty.HARD
                        },
                        audioTheme = prefs.audioTheme,
                        hasSavedOfflineMatch = prefs.hasSavedOfflineMatch,
                        matchesPlayed = prefs.matchesPlayed,
                        matchesWon = prefs.matchesWon,
                        currentWinStreak = prefs.currentWinStreak,
                        bestWinStreak = prefs.bestWinStreak,
                        dailyChallenge = prefs.dailyChallenge,
                        leaderboardEntries = prefs.leaderboardEntries,
                        totalPoints = prefs.totalPoints,
                        careerRoundsCompleted = prefs.careerRoundsCompleted,
                        careerTricksWon = prefs.careerTricksWon,
                        partnerMatchCounts = prefs.partnerMatchCounts,
                        selectedTableTheme = effectiveTheme,
                        unlockedThemeExpiresAtEpochMs = prefs.unlockedThemeExpiresAtEpochMs,
                        timedSongUnlocks = prefs.timedSongUnlocks,
                        themeAdViews = prefs.themeAdViews,
                        songAdViews = prefs.songAdViews,
                        selectedBackgroundSong = effectiveSong,
                        cumulativePoints = updatedPoints,
                        privateRoom = curr.privateRoom.copy(
                            lastOnlineRoomCode = prefs.lastOnlineRoomCode,
                            joinedSeats = updatedJoinedSeats,
                        ),
                    )
                }

                // Persist the expiry fallback selection once; the
                // resulting prefs emission then matches and is stable.
                if (effectiveSong != prefs.selectedBackgroundSong) {
                    viewModelScope.launch {
                        prefsRepo.saveSelectedBackgroundSong(effectiveSong)
                    }
                }
                if (effectiveTheme != prefs.selectedTableTheme) {
                    viewModelScope.launch {
                        prefsRepo.saveSelectedTableTheme(effectiveTheme)
                    }
                }

                maybeValidateSavedOfflineMatch(prefs.hasSavedOfflineMatch)
                if (!hasCheckedPendingOnlineSession && prefs.playerName.isNotBlank()) {
                    hasCheckedPendingOnlineSession = true
                    val pending = prefsRepo.getActiveOnlineSessionSync() ?: prefs.activeOnlineSession
                    if (pending != null && OnlineProtocol.isValidRoomCode(pending.roomCode) && _uiState.value.phase == GamePhase.TITLE) {
                        val generationAtCheck = sessionGeneration.get()
                        onlineRoomManager.checkRoomActive(
                            code = pending.roomCode,
                            playerId = onlineId(),
                        ) { isActive, status, isDismissed, reason, seat, hostId, _, outcome ->
                            if (generationAtCheck != sessionGeneration.get()) {
                                return@checkRoomActive
                            }
                            if (outcome == OnlineProtocol.RoomCheckOutcome.UNKNOWN) {
                                // Transient auth/network failure: keep the
                                // saved session and retry shortly.
                                viewModelScope.launch {
                                    delay(20_000L)
                                    if (generationAtCheck != sessionGeneration.get() ||
                                        _uiState.value.phase != GamePhase.TITLE
                                    ) return@launch
                                    onlineRoomManager.checkRoomActive(
                                        code = pending.roomCode,
                                        playerId = onlineId(),
                                    ) { active2, status2, dismissed2, reason2, seat2, hostId2, _, outcome2 ->
                                        if (generationAtCheck != sessionGeneration.get()) {
                                            return@checkRoomActive
                                        }
                                        when {
                                            outcome2 ==
                                                OnlineProtocol.RoomCheckOutcome.UNKNOWN ->
                                                Unit // keep session for next launch
                                            active2 &&
                                                _uiState.value.phase == GamePhase.TITLE -> {
                                                val seatR = seat2 ?: pending.seat
                                                val sessionR = pending.copy(
                                                    seat = seatR,
                                                    teamId = seatR.team,
                                                    isHost = if (!hostId2.isNullOrBlank()) {
                                                        hostId2 == onlineId()
                                                    } else {
                                                        pending.isHost
                                                    },
                                                )
                                                if (status2 == "PLAYING") {
                                                    rejoinSavedOnlineSessionFor(sessionR)
                                                } else {
                                                    _uiState.update {
                                                        it.copy(rejoinPromptSession = sessionR)
                                                    }
                                                }
                                            }
                                            else -> {
                                                viewModelScope.launch {
                                                    prefsRepo.clearActiveOnlineSession()
                                                }
                                                if (dismissed2 && !reason2.isNullOrBlank()) {
                                                    _uiState.update {
                                                        it.copy(dismissedMatchReason = reason2)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (isActive && _uiState.value.phase == GamePhase.TITLE) {
                                val resolvedSeat = seat ?: pending.seat
                                val resolvedSession = pending.copy(
                                    seat = resolvedSeat,
                                    teamId = resolvedSeat.team,
                                    isHost = if (!hostId.isNullOrBlank()) hostId == onlineId() else pending.isHost,
                                )
                                if (status == "PLAYING") {
                                    rejoinSavedOnlineSessionFor(resolvedSession)
                                } else {
                                    _uiState.update {
                                        it.copy(rejoinPromptSession = resolvedSession)
                                    }
                                }
                            } else {
                                viewModelScope.launch { prefsRepo.clearActiveOnlineSession() }
                                if (isDismissed && !reason.isNullOrBlank()) {
                                    _uiState.update { it.copy(dismissedMatchReason = reason) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun playWelcomeCardSlideSound() {
        sfx.playCardDeal()
    }

    fun playWelcomeSweepSound() {
        sfx.playTrickSweep()
    }

    /**
     * Triggered in `MainActivity.onResume()`.
     * If the user minimized while in the Private Lobby and Host started the match in the meantime
     * (`status == "PLAYING"`), automatically bypasses Lobby/Home and jumps straight onto the live Game Table!
     */
    fun onAppResumed() {
        enforceTimedUnlockExpiry()
        sfx.resumeMusic()
        val curr = _uiState.value
        if (curr.localPlayerName.isBlank() || curr.phase != GamePhase.TITLE || resumeCheckInFlight) return

        val room = curr.privateRoom
        val connectedOnlineCode = if (room.isConnected && room.channel == PrivateChannel.ONLINE_ROOM && OnlineProtocol.isValidRoomCode(room.roomCode)) {
            room.roomCode
        } else {
            null
        }
        val savedSession = prefsRepo.getActiveOnlineSessionSync()
        val codeToCheck = connectedOnlineCode ?: savedSession?.roomCode?.takeIf { OnlineProtocol.isValidRoomCode(it) } ?: return

        resumeCheckInFlight = true
        val generationAtCheck = sessionGeneration.get()
        onlineRoomManager.checkRoomActive(
            code = codeToCheck,
            playerId = onlineId(),
        ) { isActive, status, isDismissed, reason, seat, hostId, _, outcome ->
            resumeCheckInFlight = false
            // User left/started something else while the check ran:
            // never rejoin or dismiss over the newer session.
            if (generationAtCheck != sessionGeneration.get()) {
                return@checkRoomActive
            }
            val latest = _uiState.value
            if (outcome == OnlineProtocol.RoomCheckOutcome.UNKNOWN) {
                // Keep the saved session; a later resume retries.
                return@checkRoomActive
            }
            if (!isActive) {
                if (isDismissed && !reason.isNullOrBlank()) {
                    handleMatchDismissed(reason)
                }
                return@checkRoomActive
            }
            if (status == "PLAYING" && latest.phase == GamePhase.TITLE) {
                val resolvedSeat = seat ?: savedSession?.seat ?: latest.localSeat
                val resolvedIsHost = if (!hostId.isNullOrBlank()) hostId == onlineId() else (savedSession?.isHost ?: latest.privateRoom.isHost)
                val targetSession = SavedOnlineSession(
                    roomCode = codeToCheck,
                    playerId = onlineId(),
                    seat = resolvedSeat,
                    teamId = resolvedSeat.team,
                    isHost = resolvedIsHost,
                )
                rejoinSavedOnlineSessionFor(targetSession)
            }
        }
    }

    private fun isRemoteClient(): Boolean {
        val state = _uiState.value
        return state.matchMode == MatchMode.PRIVATE &&
            state.privateRoom.isConnected &&
            !state.privateRoom.isHost
    }

    private fun isActiveMultiplayerHost(): Boolean {
        val state = _uiState.value
        return state.matchMode == MatchMode.PRIVATE &&
            state.privateRoom.isConnected &&
            state.privateRoom.isHost
    }

    private fun updatePeerPing(seat: SeatId, rttMs: Int) {
        val clamped = rttMs.coerceIn(1, 2500)
        _uiState.update { curr ->
            // Exponential moving average: host and guest estimate server time
            // independently, so a single sample can be off by hundreds of ms
            // and flip the signal dot red for one packet. Genuine sustained
            // lag still pushes the average over the 800ms red line within a
            // few samples.
            val smoothed = smoothPingMs(curr.peerPingMs[seat], clamped)
            if (curr.peerPingMs[seat] == smoothed) curr
            else curr.copy(peerPingMs = curr.peerPingMs + (seat to smoothed))
        }
    }

    /** EMA smoothing via [PingMath] (α = 1/2; see its doc for why). */
    private fun smoothPingMs(previousMs: Int?, sampleMs: Int): Int =
        PingMath.smooth(previousMs, sampleMs)

    fun onLocalScreenshotAttemptDetected() {
        val curr = _uiState.value
        if (!curr.isOnlinePrivacyProtected) return
        val code = curr.privateRoom.roomCode
        if (!OnlineProtocol.isValidRoomCode(code)) return
        onlineRoomManager.sendScreenshotAlert(code = code)
    }

    private fun showScreenshotAlertBanner(alertId: String, username: String, timestamp: Long) {
        if (!_uiState.value.isOnlinePrivacyProtected) return
        screenshotAlertJob?.cancel()
        val alert = ScreenshotAlert(id = alertId, username = username, timestamp = timestamp)
        _uiState.update { it.copy(screenshotAlert = alert) }
        sfx.playPrivacyAlertTone()
        sfx.hapticTurnOrReveal()
        screenshotAlertJob = viewModelScope.launch {
            delay(4_000L)
            _uiState.update { curr ->
                if (curr.screenshotAlert?.id == alertId) {
                    curr.copy(screenshotAlert = null)
                } else {
                    curr
                }
            }
        }
    }

    fun updateProfile(
        name: String,
        avatarIndex: Int,
        customAvatarBitmap: Bitmap? = null,
        removeCustomPhoto: Boolean = false,
    ) {
        val cleanName = name.trim().take(32)
        if (cleanName.isEmpty() || cleanName.equals("You", ignoreCase = true)) return
        sfx.haptic(12)
        viewModelScope.launch {
            val app = getApplication<Application>()
            val newAvatarBase64: String? = withContext(Dispatchers.IO) {
                when {
                    customAvatarBitmap != null -> AvatarStorage.saveCustomAvatarBitmap(app, customAvatarBitmap)
                    removeCustomPhoto -> {
                        AvatarStorage.deleteCustomAvatar(app)
                        null
                    }
                    else -> _uiState.value.localAvatarBase64
                }
            }

            val profileId = if (_uiState.value.privateRoom.isConnected &&
                _uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM
            ) {
                onlineId()
            } else {
                localPlayerId
            }
            if (newAvatarBase64 != null) {
                avatarCache[profileId] = newAvatarBase64
            } else {
                avatarCache.remove(profileId)
            }

            _uiState.update { curr ->
                val mySeat = if (curr.matchMode == MatchMode.PRIVATE && curr.privateRoom.isConnected) {
                    curr.localSeat
                } else {
                    curr.privateRoom.localSeat
                }
                playerIdBySeat[mySeat] = profileId
                val updatedNames = curr.playerNames.toMutableMap().apply {
                    this[mySeat] = cleanName
                }
                val updatedJoined = curr.privateRoom.joinedSeats.toMutableMap().apply {
                    this[mySeat] = cleanName
                }
                val updatedSeatAvatars = curr.seatAvatarBase64.toMutableMap().apply {
                    if (newAvatarBase64 != null) put(mySeat, newAvatarBase64) else remove(mySeat)
                }
                val updatedJoinedAvatars = curr.privateRoom.joinedAvatarBase64.toMutableMap().apply {
                    if (newAvatarBase64 != null) put(mySeat, newAvatarBase64) else remove(mySeat)
                }
                curr.copy(
                    localPlayerName = cleanName,
                    avatarIndex = avatarIndex.coerceIn(0, 5),
                    localAvatarBase64 = newAvatarBase64,
                    seatAvatarBase64 = updatedSeatAvatars,
                    playerNames = updatedNames,
                    privateRoom = curr.privateRoom.copy(
                        joinedSeats = updatedJoined,
                        joinedAvatarBase64 = updatedJoinedAvatars,
                    ),
                )
            }

            prefsRepo.saveProfile(cleanName, avatarIndex)

            val room = _uiState.value.privateRoom
            if (room.isConnected) {
                when (room.channel) {
                    PrivateChannel.ONLINE_ROOM -> {
                        if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                            onlineRoomManager.updatePlayerProfile(room.roomCode, onlineId(), cleanName, newAvatarBase64)
                        }
                    }
                    PrivateChannel.BLUETOOTH_NEARBY -> {
                        if (room.isHost) {
                            broadcastPeerLobbySync()
                        } else {
                            // Same-endpoint profile update: token-free (H3);
                            // the host recognises the seated endpoint.
                            sendClientPacket(DakSyncCodec.ClientPacket.JoinHello(localPlayerId, cleanName, newAvatarBase64))
                        }
                    }
                }
            }
        }
    }

    fun updateAudioSettings(soundEnabled: Boolean, vibrationEnabled: Boolean) {
        sfx.soundEnabled = soundEnabled
        sfx.vibrationEnabled = vibrationEnabled
        if (vibrationEnabled) sfx.hapticClick()
        val curr = _uiState.value
        viewModelScope.launch {
            prefsRepo.saveSettings(
                soundEnabled = soundEnabled,
                vibrationEnabled = vibrationEnabled,
                matchTargetScore = curr.matchTargetScore,
                teamXName = curr.teamNames[TeamId.X] ?: "Team X",
                teamYName = curr.teamNames[TeamId.Y] ?: "Team Y",
            )
        }
    }

    fun updateAudioTheme(theme: AudioTheme) {
        sfx.audioTheme = theme
        _uiState.update { it.copy(audioTheme = theme) }
        sfx.hapticClick()
        sfx.playAudioThemePreview()
        viewModelScope.launch {
            prefsRepo.saveAudioTheme(theme)
        }
    }

    fun updateAppLanguage(language: AppLanguage) {
        sfx.hapticClick()
        _uiState.update { it.copy(appLanguage = language) }
        viewModelScope.launch {
            prefsRepo.saveAppLanguage(language)
        }
    }

    fun updateMusicSettings(enabled: Boolean, volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        sfx.updateMusicSettings(enabled, clamped)
        _uiState.update { it.copy(musicEnabled = enabled, musicVolume = clamped) }
        viewModelScope.launch {
            prefsRepo.saveMusicSettings(enabled, clamped)
        }
    }

    fun handleInviteDeepLink(rawCode: String) {
        val digits = OnlineProtocol.normalizeRoomCode(rawCode)
        if (!OnlineProtocol.isValidRoomCode(digits)) return
        _uiState.update { curr ->
            curr.copy(
                pendingInviteRoomCode = digits,
                privateRoom = curr.privateRoom.copy(
                    channel = PrivateChannel.ONLINE_ROOM,
                    isHost = false,
                    joinCodeInput = digits,
                    errorMessage = null,
                    statusMessage = "Invite link loaded — tap Join Room to enter #$digits",
                ),
            )
        }
    }

    fun consumePendingInviteRoomCode() {
        _uiState.update { it.copy(pendingInviteRoomCode = null) }
    }

    fun updateMatchTargetScore(targetScore: Int) {
        val cleanTarget = normalizeMatchTargetScore(targetScore)
        sfx.haptic(10)
        _uiState.update { it.copy(matchTargetScore = cleanTarget) }
        _pureState.value = _pureState.value.copy(targetScore = cleanTarget)
        viewModelScope.launch {
            prefsRepo.saveMatchTargetScore(cleanTarget)
        }
    }

    fun updateSettings(
        soundEnabled: Boolean,
        vibrationEnabled: Boolean,
        matchTargetScore: Int,
        teamXName: String,
        teamYName: String,
    ) {
        val cleanTarget = normalizeMatchTargetScore(matchTargetScore)
        val cleanTeamX = teamXName.trim().take(14).ifEmpty { "Team X" }
        val cleanTeamY = teamYName.trim().take(14).ifEmpty { "Team Y" }
        sfx.soundEnabled = soundEnabled
        sfx.vibrationEnabled = vibrationEnabled
        sfx.haptic(10)
        _uiState.update { curr ->
            curr.copy(
                soundEnabled = soundEnabled,
                vibrationEnabled = vibrationEnabled,
                matchTargetScore = cleanTarget,
                teamNames = if (curr.matchMode == MatchMode.OFFLINE) {
                    mapOf(TeamId.X to cleanTeamX, TeamId.Y to cleanTeamY)
                } else {
                    curr.teamNames
                },
            )
        }
        _pureState.value = _pureState.value.copy(targetScore = cleanTarget)
        viewModelScope.launch {
            prefsRepo.saveSettings(
                soundEnabled = soundEnabled,
                vibrationEnabled = vibrationEnabled,
                matchTargetScore = cleanTarget,
                teamXName = cleanTeamX,
                teamYName = cleanTeamY,
            )
        }
    }

    /**
     * Falls back from an expired premium song/theme selection (state,
     * sound engine, and persistence) so expiry is enforced on restart,
     * on the 30s tick during playback/match, and on resume — not only at
     * selection time. No-op until prefs have loaded.
     */
    private fun enforceTimedUnlockExpiry() {
        val curr = _uiState.value
        if (!curr.isPrefsLoaded) return
        val now = unlockNowMs()
        if (curr.selectedBackgroundSong.isPremium &&
            !curr.isBackgroundSongUnlocked(curr.selectedBackgroundSong, now)
        ) {
            lastAppliedBackgroundSong = BackgroundSong.CLASSIC_LOUNGE
            sfx.setBackgroundSong(BackgroundSong.CLASSIC_LOUNGE)
            _uiState.update { it.copy(selectedBackgroundSong = BackgroundSong.CLASSIC_LOUNGE) }
            viewModelScope.launch {
                prefsRepo.saveSelectedBackgroundSong(BackgroundSong.CLASSIC_LOUNGE)
            }
        }
        val afterSong = _uiState.value
        if (afterSong.selectedTableTheme.isPremium &&
            !afterSong.isThemeUnlocked(afterSong.selectedTableTheme, now)
        ) {
            _uiState.update { it.copy(selectedTableTheme = TableTheme.LIQUID_GLASS) }
            viewModelScope.launch { prefsRepo.saveSelectedTableTheme(TableTheme.LIQUID_GLASS) }
        }
    }

    /** Parks the offline turn timer while a fullscreen ad is showing. */
    private fun parkOfflineTurnTimerForAd() {
        val curr = _uiState.value
        if (curr.matchMode != MatchMode.OFFLINE || curr.isPaused) return
        if (curr.phase !in setOf(GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY)) return
        if (adPausedTurnRemainingMs != null) return
        val elapsed = if (curr.turnStartTimestamp > 0L) {
            (System.currentTimeMillis() - curr.turnStartTimestamp).coerceAtLeast(0L)
        } else {
            0L
        }
        adPausedTurnRemainingMs = (20_000L - elapsed).coerceIn(1_500L, 20_000L)
        adPausedTurnSeat = curr.activeTurnSeat
        adPausedTurnPhase = curr.phase
        autoPlayJob?.cancel()
        countdownTickJob?.cancel()
        botTurnJob?.cancel()
        _uiState.update { it.copy(turnTimer = null) }
    }

    /** Resumes a turn timer parked for a fullscreen ad, if still the same turn. */
    private fun resumeOfflineTurnTimerAfterAd() {
        val remaining = adPausedTurnRemainingMs ?: return
        val seat = adPausedTurnSeat
        val phase = adPausedTurnPhase
        adPausedTurnRemainingMs = null
        adPausedTurnSeat = null
        adPausedTurnPhase = null
        val curr = _uiState.value
        if (curr.matchMode != MatchMode.OFFLINE || curr.isPaused) return
        if (curr.phase != phase || curr.activeTurnSeat != seat) return
        // The reward path (undo) already restarted the timer; don't stomp it.
        if (curr.turnTimer != null) return
        activateTurnTimerAndAi(durationMs = remaining)
    }

    fun selectTableTheme(theme: TableTheme) {
        val curr = _uiState.value
        if (!curr.isThemeUnlocked(theme, unlockNowMs())) return
        sfx.haptic(10)
        _uiState.update { it.copy(selectedTableTheme = theme) }
        viewModelScope.launch {
            prefsRepo.saveSelectedTableTheme(theme)
        }
    }

    /** Unlocks a premium Table Theme for 1 hour after a Rewarded Ad (max 2 ads per hour per theme). */
    fun unlockTableThemeForOneHour(theme: TableTheme) {
        val curr = _uiState.value
        val now = unlockNowMs()
        if (!curr.canWatchAdForTheme(theme, now)) return
        sfx.hapticTurnOrReveal()
        // Extension-aware: re-unlocking a live theme adds an hour (cap 2h).
        val expiresAt = extendedUnlockExpiry(curr.unlockedThemeExpiresAtEpochMs[theme] ?: 0L, now)
        _uiState.update {
            it.copy(
                selectedTableTheme = theme,
                unlockedThemeExpiresAtEpochMs = it.unlockedThemeExpiresAtEpochMs + (theme to expiresAt),
                themeAdViews = it.themeAdViews + (theme to recordTimedUnlockAdView(it.themeAdViews[theme], now)),
            )
        }
        viewModelScope.launch {
            prefsRepo.unlockTableThemeForOneHour(theme, now)
        }
    }

    /** Applies a background song to the sound engine, state, and persistence. */
    private fun applyBackgroundSong(song: BackgroundSong) {
        lastAppliedBackgroundSong = song
        sfx.setBackgroundSong(song)
        _uiState.update { it.copy(selectedBackgroundSong = song) }
        viewModelScope.launch {
            prefsRepo.saveSelectedBackgroundSong(song)
        }
    }

    fun selectBackgroundSong(song: BackgroundSong) {
        val curr = _uiState.value
        if (!curr.isBackgroundSongUnlocked(song, unlockNowMs())) return
        sfx.haptic(10)
        applyBackgroundSong(song)
    }

    /** Unlocks a premium background song for 1 hour after a Rewarded Ad (max 2 ads per hour per song) and plays it at once. */
    fun unlockBackgroundSongForOneHour(song: BackgroundSong) {
        val curr = _uiState.value
        val now = unlockNowMs()
        if (!curr.canWatchAdForSong(song, now)) return
        sfx.hapticTurnOrReveal()
        val expiresAt = extendedUnlockExpiry(curr.timedSongUnlocks[song] ?: 0L, now)
        _uiState.update {
            it.copy(
                timedSongUnlocks = it.timedSongUnlocks + (song to expiresAt),
                songAdViews = it.songAdViews + (song to recordTimedUnlockAdView(it.songAdViews[song], now)),
            )
        }
        applyBackgroundSong(song)
        viewModelScope.launch {
            prefsRepo.unlockBackgroundSongForOneHour(song, now)
        }
    }

    fun performOfflineRewardedUndo(): Boolean {
        val snap = offlineUndoSnapshot ?: return false
        val curr = _uiState.value
        if (curr.matchMode != MatchMode.OFFLINE || curr.hasUsedOfflineRewardedUndo) return false
        sfx.hapticTurnOrReveal()
        cancelActiveJobs()
        finishedRoundKey = null
        offlineUndoSnapshot = null
        _pureState.value = snap.pureState
        deckQueue = snap.deckQueue.toMutableList()
        roundCardMemory.restore(snap.memoryPlays, snap.memoryVoids)
        lostTrumpTrickInCurrentMatch = snap.lostTrumpTrick
        _uiState.value = snap.uiState.copy(
            selectedCardId = null,
            isPaused = false,
            offlinePauseMenuOpen = false,
            hasUsedOfflineRewardedUndo = true,
            canOfferOfflineRewardedUndo = false,
        )
        activateTurnTimerAndAi()
        return true
    }

    fun updatePrivateRoom(transform: (PrivateRoomState) -> PrivateRoomState) {
        _uiState.update { curr ->
            val updated = transform(curr.privateRoom)
            if (!updated.isConnected && updated.isHost) {
                val (normalizedSeats, bots) = buildInitialHostSeats(
                    hostSeat = updated.localSeat,
                    hostName = curr.localPlayerName,
                    format = updated.format,
                    existing = updated.joinedSeats,
                    existingBots = updated.botSeats,
                )
                curr.copy(
                    privateRoom = updated.copy(
                        joinedSeats = normalizedSeats,
                        botSeats = bots,
                    )
                )
            } else if (updated.isConnected && updated.isHost && updated.format != curr.privateRoom.format) {
                val (normalizedSeats, bots) = rebuildConnectedNearbySeatsForFormat(
                    hostSeat = updated.localSeat,
                    hostName = curr.localPlayerName,
                    format = updated.format,
                    existing = updated.joinedSeats,
                    existingBots = updated.botSeats,
                )
                curr.copy(
                    privateRoom = updated.copy(
                        joinedSeats = normalizedSeats,
                        botSeats = bots,
                        peerPresence = normalizedSeats.keys.associateWith { s ->
                            updated.peerPresence[s] ?: true
                        },
                    )
                )
            } else {
                curr.copy(privateRoom = updated)
            }
        }
        val curr = _uiState.value
        val room = curr.privateRoom
        if (room.isConnected && room.isHost) {
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                        onlineRoomManager.updateRoomSettings(
                            code = room.roomCode,
                            hostId = onlineId(),
                            hostName = curr.localPlayerName,
                            format = room.format,
                            teamXName = room.teamXName,
                            teamYName = room.teamYName,
                        )
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY -> broadcastPeerLobbySync()
            }
        }
    }

    private fun buildInitialHostSeats(
        hostSeat: SeatId = SeatId.SOUTH,
        hostName: String,
        format: PrivateFormat,
        existing: Map<SeatId, String>,
        existingBots: Set<SeatId> = setOf(SeatId.NORTH, SeatId.EAST),
    ): Pair<Map<SeatId, String>, Set<SeatId>> {
        val result = mutableMapOf<SeatId, String>()
        if (hostName.isNotBlank()) {
            result[hostSeat] = hostName
        }
        val humans = mutableMapOf<SeatId, String>()
        for ((seat, name) in existing) {
            if (seat == hostSeat) continue
            val isRealName = seat !in existingBots &&
                name.isNotBlank() &&
                name != "You" &&
                name != "Bot" &&
                name != "Partner" &&
                name != "Bot 1" &&
                name != "Bot 2"
            if (isRealName) humans[seat] = name
        }
        result.putAll(humans)

        val bots = mutableSetOf<SeatId>()
        if (format == PrivateFormat.TWO_FRIENDS_TWO_BOTS) {
            val preferred = listOf(SeatId.NORTH, SeatId.EAST, SeatId.WEST, SeatId.SOUTH)
                .filter { it != hostSeat && it !in humans }
            for (s in preferred) {
                if (bots.size < 2) {
                    bots.add(s)
                    result[s] = "Bot"
                }
            }
        }
        return result to bots
    }

    private fun rebuildConnectedNearbySeatsForFormat(
        hostSeat: SeatId,
        hostName: String,
        format: PrivateFormat,
        existing: Map<SeatId, String>,
        existingBots: Set<SeatId>,
    ): Pair<Map<SeatId, String>, Set<SeatId>> {
        val result = mutableMapOf<SeatId, String>()
        if (hostName.isNotBlank()) result[hostSeat] = hostName
        val keptHumans = existing.filterKeys { it != hostSeat && it !in existingBots && it in remoteHumanSeats }
        result.putAll(keptHumans)
        val bots = mutableSetOf<SeatId>()
        if (format == PrivateFormat.TWO_FRIENDS_TWO_BOTS) {
            val available = listOf(SeatId.NORTH, SeatId.EAST, SeatId.WEST, SeatId.SOUTH)
                .filter { it != hostSeat && it !in keptHumans }
                .take(2)
            for (s in available) {
                bots.add(s)
                result[s] = "Bot"
            }
        }
        return result to bots
    }

    /**
     * Upgrade #3: Free Lobby Slot Selection + Swap Requests + Hard-Lock once match begins.
     */
    fun onLobbySeatClicked(targetSeat: SeatId) {
        val curr = _uiState.value
        if (curr.phase != GamePhase.TITLE) return
        val room = curr.privateRoom
        val mySeat = room.localSeat
        if (targetSeat == mySeat) return
        sfx.haptic(10)

        // Pre-connection local preview seat move for Host
        if (!room.isConnected && room.isHost) {
            _uiState.update { state ->
                val r = state.privateRoom
                val prevTargetName = r.joinedSeats[targetSeat]
                val targetWasBot = targetSeat in r.botSeats
                val nextBots = r.botSeats.toMutableSet().apply {
                    if (targetWasBot) {
                        remove(targetSeat)
                        add(mySeat)
                    }
                }
                val nextJoined = r.joinedSeats.toMutableMap().apply {
                    remove(mySeat)
                    if (targetWasBot) {
                        put(mySeat, prevTargetName ?: "Bot")
                    }
                    if (state.localPlayerName.isNotBlank()) {
                        put(targetSeat, state.localPlayerName)
                    }
                }
                val nextAvatars = state.localAvatarBase64?.takeIf { it.isNotBlank() }
                    ?.let { mapOf(targetSeat to it) } ?: emptyMap()
                state.copy(
                    localSeat = targetSeat,
                    seatAvatarBase64 = nextAvatars,
                    privateRoom = r.copy(
                        localSeat = targetSeat,
                        hostSeat = targetSeat,
                        botSeats = nextBots,
                        joinedSeats = nextJoined,
                        peerPresence = nextJoined.keys.associateWith { true },
                        joinedAvatarBase64 = nextAvatars,
                    ),
                )
            }
            return
        }

        if (!room.isConnected) return
        val isOccupiedByHuman = targetSeat in room.joinedSeats && targetSeat !in room.botSeats

        if (room.channel == PrivateChannel.ONLINE_ROOM) {
            if (isOccupiedByHuman) {
                val targetPid = playerIdBySeat[targetSeat] ?: return
                val req = PendingSeatSwapRequest(
                    requestId = "${onlineId()}_${System.currentTimeMillis()}_${swapRequestCounter++}",
                    fromSeat = mySeat,
                    toSeat = targetSeat,
                    fromPlayerId = onlineId(),
                    fromPlayerName = curr.localPlayerName.ifBlank { "Player" },
                )
                onlineRoomManager.sendSwapRequest(room.roomCode, targetPid, req)
                val targetName = room.joinedSeats[targetSeat] ?: "Player"
                _uiState.update {
                    it.copy(privateRoom = it.privateRoom.copy(statusMessage = "Swap request sent to $targetName"))
                }
            } else {
                onlineRoomManager.moveSeatInLobby(room.roomCode, onlineId(), targetSeat) { moved, humanPid, _ ->
                    if (!moved && !humanPid.isNullOrBlank()) {
                        val req = PendingSeatSwapRequest(
                            requestId = "${onlineId()}_${System.currentTimeMillis()}_${swapRequestCounter++}",
                            fromSeat = mySeat,
                            toSeat = targetSeat,
                            fromPlayerId = onlineId(),
                            fromPlayerName = curr.localPlayerName.ifBlank { "Player" },
                        )
                        onlineRoomManager.sendSwapRequest(room.roomCode, humanPid, req)
                    }
                }
            }
            return
        }

        // Nearby Bluetooth channel
        if (isOccupiedByHuman) {
            val req = PendingSeatSwapRequest(
                requestId = "${localPlayerId}_${System.currentTimeMillis()}_${swapRequestCounter++}",
                fromSeat = mySeat,
                toSeat = targetSeat,
                fromPlayerId = localPlayerId,
                fromPlayerName = curr.localPlayerName.ifBlank { "Player" },
            )
            if (room.isHost) {
                val targetEp = nearbyEndpointBySeat[targetSeat] ?: return
                // Record before sending (M6): the guest's SwapResponse is
                // only honoured against this pending entry.
                recordPendingBluetoothSwap(req.requestId, req.fromSeat, req.toSeat)
                val packetJson = DakSyncCodec.encodeClientPacket(
                    DakSyncCodec.ClientPacket.SwapRequest(
                        requestId = req.requestId,
                        fromPlayerId = req.fromPlayerId,
                        fromPlayerName = req.fromPlayerName,
                        fromSeat = req.fromSeat,
                        toSeat = req.toSeat,
                    )
                )
                nearbyBluetoothManager.sendJsonTo(targetEp, packetJson)
                _uiState.update {
                    it.copy(privateRoom = it.privateRoom.copy(statusMessage = "Swap request sent to ${room.joinedSeats[targetSeat] ?: "Player"}"))
                }
            } else {
                sendClientPacket(
                    DakSyncCodec.ClientPacket.SwapRequest(
                        requestId = req.requestId,
                        fromPlayerId = req.fromPlayerId,
                        fromPlayerName = req.fromPlayerName,
                        fromSeat = req.fromSeat,
                        toSeat = req.toSeat,
                    )
                )
                _uiState.update {
                    it.copy(privateRoom = it.privateRoom.copy(statusMessage = "Swap request sent to ${room.joinedSeats[targetSeat] ?: "Player"}"))
                }
            }
        } else {
            if (room.isHost) {
                moveOrSwapNearbySeatAsHost(fromSeat = mySeat, toSeat = targetSeat)
                broadcastPeerLobbySync()
            } else {
                sendClientPacket(
                    DakSyncCodec.ClientPacket.MoveSeat(
                        playerId = localPlayerId,
                        fromSeat = mySeat,
                        toSeat = targetSeat,
                    )
                )
            }
        }
    }

    fun respondToSeatSwapRequest(accepted: Boolean) {
        val curr = _uiState.value
        if (curr.phase != GamePhase.TITLE) return
        val room = curr.privateRoom
        val req = room.pendingSwapRequest ?: return
        sfx.hapticClick()
        _uiState.update {
            it.copy(privateRoom = it.privateRoom.copy(pendingSwapRequest = null))
        }

        if (room.channel == PrivateChannel.ONLINE_ROOM && OnlineProtocol.isValidRoomCode(room.roomCode)) {
            if (accepted) {
                onlineRoomManager.acceptSwapRequest(room.roomCode, onlineId(), req) { acceptedOk ->
                    if (!acceptedOk) {
                        _uiState.update {
                            it.copy(
                                privateRoom = it.privateRoom.copy(
                                    errorMessage = it.privateRoom.errorMessage
                                        ?: "Seat swap failed — please try again.",
                                ),
                            )
                        }
                    }
                }
            } else {
                onlineRoomManager.clearSwapRequest(room.roomCode, onlineId())
            }
            return
        }

        if (room.channel == PrivateChannel.BLUETOOTH_NEARBY) {
            if (room.isHost) {
                // Host is the responder here (no SwapResponse follows);
                // drop the pending record either way (M6).
                pendingBluetoothSwaps.remove(req.requestId)
                if (accepted) {
                    swapNearbySeatsAsHost(req.fromSeat, room.localSeat)
                    broadcastPeerLobbySync()
                }
            } else {
                sendClientPacket(
                    DakSyncCodec.ClientPacket.SwapResponse(
                        requestId = req.requestId,
                        fromSeat = req.fromSeat,
                        toSeat = room.localSeat,
                        accepted = accepted,
                    )
                )
            }
        }
    }

    fun shuffleLobbyTeams() {
        val curr = _uiState.value
        val room = curr.privateRoom
        if (curr.phase != GamePhase.TITLE || !room.isHost) return
        sfx.haptic(14)

        if (!room.isConnected) {
            val occupied = room.joinedSeats.keys.toList()
            if (occupied.size < 2) return
            val targetSeats = SeatId.entries.shuffled().take(occupied.size)
            val mapping = occupied.zip(targetSeats).toMap()
            val newLocalSeat = mapping[room.localSeat] ?: room.localSeat
            val newBots = room.botSeats.mapNotNull { mapping[it] }.toSet()
            val newJoined = room.joinedSeats.entries.associate { (old, name) -> (mapping[old] ?: old) to name }
            val newPresence = newJoined.keys.associateWith { true }
            val newAvatars = curr.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { mapOf(newLocalSeat to it) } ?: emptyMap()
            _uiState.update { state ->
                state.copy(
                    localSeat = newLocalSeat,
                    seatAvatarBase64 = newAvatars,
                    privateRoom = state.privateRoom.copy(
                        localSeat = newLocalSeat,
                        hostSeat = newLocalSeat,
                        botSeats = newBots,
                        joinedSeats = newJoined,
                        peerPresence = newPresence,
                        joinedAvatarBase64 = newAvatars,
                    ),
                )
            }
            return
        }

        when (room.channel) {
            PrivateChannel.ONLINE_ROOM -> {
                if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                    onlineRoomManager.shuffleSeatsInLobby(room.roomCode)
                }
            }
            PrivateChannel.BLUETOOTH_NEARBY -> {
                val occupied = room.joinedSeats.keys.toList()
                if (occupied.size < 2) return
                val targetSeats = SeatId.entries.shuffled().take(occupied.size)
                val mapping = occupied.zip(targetSeats).toMap()
                remapNearbySeatsAsHost(mapping)
                broadcastPeerLobbySync()
            }
        }
    }

    private fun moveOrSwapNearbySeatAsHost(fromSeat: SeatId, toSeat: SeatId) {
        if (fromSeat == toSeat) return
        val curr = _uiState.value
        val room = curr.privateRoom
        val mapping = mutableMapOf<SeatId, SeatId>()
        SeatId.entries.forEach { s ->
            mapping[s] = when (s) {
                fromSeat -> toSeat
                toSeat -> fromSeat
                else -> s
            }
        }
        // If toSeat wasn't occupied, don't remap empty to fromSeat
        val remapped = mapping.filterKeys { it in room.joinedSeats }
        remapNearbySeatsAsHost(remapped)
    }

    private fun swapNearbySeatsAsHost(seatA: SeatId, seatB: SeatId) {
        if (seatA == seatB) return
        val curr = _uiState.value
        val mapping = curr.privateRoom.joinedSeats.keys.associateWith { s ->
            when (s) {
                seatA -> seatB
                seatB -> seatA
                else -> s
            }
        }
        remapNearbySeatsAsHost(mapping)
    }

    private fun remapNearbySeatsAsHost(oldToNew: Map<SeatId, SeatId>) {
        val curr = _uiState.value
        val room = curr.privateRoom

        val newPeerMap = peerSeatByPlayerId.mapValues { (_, oldSeat) -> oldToNew[oldSeat] ?: oldSeat }
        peerSeatByPlayerId.clear()
        peerSeatByPlayerId.putAll(newPeerMap)

        val newEpMap = nearbyEndpointBySeat.entries.associate { (oldSeat, ep) -> (oldToNew[oldSeat] ?: oldSeat) to ep }
        nearbyEndpointBySeat.clear()
        nearbyEndpointBySeat.putAll(newEpMap)

        val newPidBySeat = playerIdBySeat.entries.associate { (oldSeat, pid) -> (oldToNew[oldSeat] ?: oldSeat) to pid }
        playerIdBySeat.clear()
        playerIdBySeat.putAll(newPidBySeat)

        // Reclaim-token hashes follow their seat (M5): without this a
        // swapped/shuffled guest could never reclaim its new seat.
        val newReclaimHashes = bluetoothReclaimHashBySeat.entries
            .associate { (oldSeat, hash) -> (oldToNew[oldSeat] ?: oldSeat) to hash }
        bluetoothReclaimHashBySeat.clear()
        bluetoothReclaimHashBySeat.putAll(newReclaimHashes)
        val newReclaimPrevHashes = bluetoothReclaimPrevHashBySeat.entries
            .associate { (oldSeat, hash) -> (oldToNew[oldSeat] ?: oldSeat) to hash }
        bluetoothReclaimPrevHashBySeat.clear()
        bluetoothReclaimPrevHashBySeat.putAll(newReclaimPrevHashes)

        // Seat meanings just changed: no pending swap survives a remap (M6).
        pendingBluetoothSwaps.clear()

        val newBots = room.botSeats.mapNotNull { oldToNew[it] }.toSet()
        val newLocalSeat = oldToNew[room.localSeat] ?: room.localSeat

        remoteHumanSeats.clear()
        room.joinedSeats.keys.forEach { oldSeat ->
            val ns = oldToNew[oldSeat] ?: oldSeat
            if (ns != newLocalSeat && ns !in newBots) {
                remoteHumanSeats.add(ns)
            }
        }

        val newJoined = room.joinedSeats.entries.associate { (oldSeat, name) -> (oldToNew[oldSeat] ?: oldSeat) to name }
        val newPresence = room.peerPresence.entries.associate { (oldSeat, online) -> (oldToNew[oldSeat] ?: oldSeat) to online }
        val newAvatars = room.joinedAvatarBase64.entries.associate { (oldSeat, av) -> (oldToNew[oldSeat] ?: oldSeat) to av }.toMutableMap()
        curr.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { newAvatars[newLocalSeat] = it }
        val syncedNames = SeatId.entries.associateWith { s -> newJoined[s]?.takeIf { it.isNotBlank() } ?: "Bot" }

        _uiState.update { state ->
            state.copy(
                localSeat = newLocalSeat,
                playerNames = syncedNames,
                seatAvatarBase64 = newAvatars,
                peerOnlineStatus = newPresence,
                remoteHumanSeats = remoteHumanSeats.toSet(),
                privateRoom = state.privateRoom.copy(
                    localSeat = newLocalSeat,
                    hostSeat = newLocalSeat,
                    botSeats = newBots,
                    joinedSeats = newJoined,
                    peerPresence = newPresence,
                    joinedAvatarBase64 = newAvatars,
                ),
            )
        }
    }

    /** Records a Bluetooth swap this host sent/forwarded (M6, 60s expiry). */
    private fun recordPendingBluetoothSwap(requestId: String, fromSeat: SeatId, toSeat: SeatId) {
        if (requestId.isBlank()) return
        pendingBluetoothSwaps[requestId] = PendingBluetoothSwap(
            requestId = requestId,
            fromSeat = fromSeat,
            toSeat = toSeat,
            expiresAtElapsedMs = SystemClock.elapsedRealtime() + 60_000L,
        )
    }

    /**
     * Consumes the pending swap matching a SwapResponse (M6). Returns true
     * only for an exact requestId/from/to match sent by the target seat
     * before expiry; a matching response is consumed once whether it
     * accepts or declines. Mismatched/unsolicited responses change nothing.
     */
    private fun consumePendingBluetoothSwap(
        requestId: String,
        fromSeat: SeatId,
        toSeat: SeatId,
        senderSeat: SeatId,
    ): Boolean {
        val pending = pendingBluetoothSwaps[requestId] ?: return false
        if (pending.fromSeat != fromSeat || pending.toSeat != toSeat) return false
        if (senderSeat != toSeat) return false
        pendingBluetoothSwaps.remove(requestId)
        return SystemClock.elapsedRealtime() <= pending.expiresAtElapsedMs
    }

    fun regeneratePrivateRoomCode() {
        sfx.haptic(10)
        val room = _uiState.value.privateRoom
        if (room.channel == PrivateChannel.ONLINE_ROOM) {
            createOnlineRoom()
        } else {
            val code = OnlineProtocol.generateRoomCode()
            updatePrivateRoom { it.copy(roomCode = code) }
        }
    }

    /**
     * 1. ONLINE ROOM (Firebase Realtime Database): Host generates a unique 6-character room code.
     */
    /** Admin maintenance mode: online blocked, offline/Bluetooth unaffected. */
    private fun maintenanceBlockMessage(): String? {
        val cfg = RemoteAdsManager.config.value
        if (!cfg.maintenanceEnabled) return null
        return cfg.maintenanceMessage.ifBlank {
            "Online play is temporarily under maintenance. Please try again later."
        }
    }

    fun createOnlineRoom() {
        sfx.haptic(14)
        maintenanceBlockMessage()?.let { msg ->
            _uiState.update {
                it.copy(
                    privateRoom = it.privateRoom.copy(
                        isBusy = false,
                        isConnected = false,
                        errorMessage = msg,
                        statusMessage = msg,
                    )
                )
            }
            return
        }
        if (!claimSessionStart()) return
        disconnectPrivateRoom(keepInputs = true)
        val generation = beginSessionStart(PrivateChannel.ONLINE_ROOM)
        val curr = _uiState.value
        val room = curr.privateRoom
        val hostName = curr.localPlayerName.trim()
        remoteHumanSeats.clear()

        _uiState.update {
            it.copy(
                localSeat = SeatId.SOUTH,
                privateRoom = it.privateRoom.copy(
                    channel = PrivateChannel.ONLINE_ROOM,
                    isHost = true,
                    hostSeat = SeatId.SOUTH,
                    hostId = onlineId(),
                    isBusy = true,
                    isConnected = false,
                    localSeat = SeatId.SOUTH,
                    errorMessage = null,
                    statusMessage = "Creating Online Room...",
                )
            )
        }

        onlineRoomManager.createRoom(
            hostId = onlineId(),
            hostName = hostName,
            avatarBase64 = curr.localAvatarBase64,
            format = room.format,
            teamXName = room.teamXName,
            teamYName = room.teamYName,
            onCreated = { code ->
                if (!isCurrentSession(generation, PrivateChannel.ONLINE_ROOM)) {
                    return@createRoom
                }
                sessionStartInFlight.set(false)
                prefsRepo.saveActiveOnlineSessionSync(
                    roomCode = code,
                    playerId = onlineId(),
                    seat = SeatId.SOUTH,
                    teamId = SeatId.SOUTH.team,
                    isHost = true,
                )
                viewModelScope.launch {
                    prefsRepo.saveLastOnlineRoomCode(code)
                    prefsRepo.saveActiveOnlineSession(
                        roomCode = code,
                        playerId = onlineId(),
                        seat = SeatId.SOUTH,
                        isHost = true,
                    )
                }
                playerIdBySeat[SeatId.SOUTH] = onlineId()
                curr.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { avatarCache[onlineId()] = it }
                val (seats, bots) = buildInitialHostSeats(SeatId.SOUTH, hostName, room.format, emptyMap())
                val presence = seats.keys.associateWith { true }
                _uiState.update { state ->
                    val hostAvatars = state.localAvatarBase64?.takeIf { it.isNotBlank() }
                        ?.let { mapOf(SeatId.SOUTH to it) } ?: emptyMap()
                    state.copy(
                        localSeat = SeatId.SOUTH,
                        playerNames = state.playerNames.toMutableMap().apply { putAll(seats) },
                        seatAvatarBase64 = hostAvatars,
                        peerOnlineStatus = presence,
                        privateRoom = state.privateRoom.copy(
                            isHost = true,
                            hostSeat = SeatId.SOUTH,
                            hostId = onlineId(),
                            isConnected = true,
                            isBusy = false,
                            roomCode = code,
                            localSeat = SeatId.SOUTH,
                            botSeats = bots,
                            joinedSeats = seats,
                            peerPresence = presence,
                            joinedAvatarBase64 = hostAvatars,
                            statusMessage = "Room #$code live — share with friends!",
                            errorMessage = null,
                        )
                    )
                }
            },
        )
    }

    /**
     * 2. ONLINE ROOM (Firebase Realtime Database): Client joins by 6-character code or automatically reclaims seat.
     */
    fun joinOnlineRoom(codeInput: String) {
        sfx.haptic(14)
        maintenanceBlockMessage()?.let { msg ->
            _uiState.update {
                it.copy(
                    privateRoom = it.privateRoom.copy(
                        isBusy = false,
                        isConnected = false,
                        errorMessage = msg,
                        statusMessage = msg,
                    )
                )
            }
            return
        }
        if (!claimSessionStart()) return
        disconnectPrivateRoom(keepInputs = true)
        val generation = beginSessionStart(PrivateChannel.ONLINE_ROOM)
        val cleanCode = OnlineProtocol.normalizeRoomCode(codeInput)
        val currSnapshot = _uiState.value
        val playerName = currSnapshot.localPlayerName.ifBlank { "Friend" }
        val localAvatarB64 = currSnapshot.localAvatarBase64

        _uiState.update {
            it.copy(
                privateRoom = it.privateRoom.copy(
                    channel = PrivateChannel.ONLINE_ROOM,
                    isHost = false,
                    isBusy = true,
                    isConnected = false,
                    joinCodeInput = cleanCode,
                    errorMessage = null,
                    statusMessage = "Joining Room #$cleanCode...",
                )
            )
        }

        onlineRoomManager.joinRoom(
            code = cleanCode,
            playerId = onlineId(),
            playerName = playerName,
            avatarBase64 = localAvatarB64,
            onJoined = { assignedSeat, hostSeat, hostId ->
                if (!isCurrentSession(generation, PrivateChannel.ONLINE_ROOM)) {
                    return@joinRoom
                }
                sessionStartInFlight.set(false)
                remoteSeatAssigned = true
                val isActualHost = hostId == onlineId()
                playerIdBySeat[assignedSeat] = onlineId()
                localAvatarB64?.takeIf { it.isNotBlank() }?.let { avatarCache[onlineId()] = it }
                prefsRepo.saveActiveOnlineSessionSync(
                    roomCode = cleanCode,
                    playerId = onlineId(),
                    seat = assignedSeat,
                    teamId = assignedSeat.team,
                    isHost = isActualHost,
                )
                viewModelScope.launch {
                    prefsRepo.saveLastOnlineRoomCode(cleanCode)
                    prefsRepo.saveActiveOnlineSession(
                        roomCode = cleanCode,
                        playerId = onlineId(),
                        seat = assignedSeat,
                        isHost = isActualHost,
                    )
                }
                _uiState.update { state ->
                    val updatedJoined = state.privateRoom.joinedSeats + (assignedSeat to playerName)
                    val updatedNames = state.playerNames + (assignedSeat to playerName)
                    val myAvatarMap = state.localAvatarBase64?.takeIf { it.isNotBlank() }
                        ?.let { state.privateRoom.joinedAvatarBase64 + (assignedSeat to it) }
                        ?: state.privateRoom.joinedAvatarBase64
                    state.copy(
                        matchMode = MatchMode.PRIVATE,
                        localSeat = assignedSeat,
                        playerNames = updatedNames,
                        seatAvatarBase64 = state.localAvatarBase64?.takeIf { it.isNotBlank() }
                            ?.let { state.seatAvatarBase64 + (assignedSeat to it) } ?: state.seatAvatarBase64,
                        privateRoom = state.privateRoom.copy(
                            isHost = isActualHost,
                            hostSeat = hostSeat,
                            hostId = hostId,
                            isConnected = true,
                            isBusy = false,
                            roomCode = cleanCode,
                            localSeat = assignedSeat,
                            joinedSeats = updatedJoined,
                            joinedAvatarBase64 = myAvatarMap,
                            statusMessage = "Joined Room #$cleanCode as $playerName (Seat: ${assignedSeat.name})...",
                            errorMessage = null,
                        )
                    )
                }
                lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
            },
        )
    }

    /**
     * 3. OFFLINE BLUETOOTH / NEARBY (Google Nearby Connections P2P_STAR): Host starts advertising.
     */
    fun startNearbyHost() {
        if (!claimSessionStart()) return
        sfx.haptic(14)
        disconnectPrivateRoom(keepInputs = true)
        val generation = beginSessionStart(PrivateChannel.BLUETOOTH_NEARBY)
        val curr = _uiState.value
        val hostName = curr.localPlayerName.ifBlank { "DAK Host" }
        val format = curr.privateRoom.format
        peerSeatByPlayerId.clear()
        bluetoothReclaimHashBySeat.clear()
        bluetoothReclaimPrevHashBySeat.clear()
        peerSeatByPlayerId[localPlayerId] = SeatId.SOUTH
        playerIdBySeat[SeatId.SOUTH] = localPlayerId
        curr.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { avatarCache[localPlayerId] = it }
        nearbyEndpointBySeat.clear()
        remoteHumanSeats.clear()

        _uiState.update {
            it.copy(
                privateRoom = it.privateRoom.copy(
                    channel = PrivateChannel.BLUETOOTH_NEARBY,
                    isHost = true,
                    hostSeat = SeatId.SOUTH,
                    hostId = localPlayerId,
                    isBusy = true,
                    isConnected = false,
                    isNearbyHosting = false,
                    isNearbyScanning = false,
                    discoveredNearbyHosts = emptyList(),
                    connectedPeerCount = 0,
                    localSeat = SeatId.SOUTH,
                    errorMessage = null,
                    statusMessage = "Starting Nearby Radar...",
                )
            )
        }

        nearbyBluetoothManager.startHosting(hostName = hostName) {
            if (!isCurrentSession(generation, PrivateChannel.BLUETOOTH_NEARBY)) {
                return@startHosting
            }
            sessionStartInFlight.set(false)
            val (seats, bots) = buildInitialHostSeats(SeatId.SOUTH, hostName, format, emptyMap())
            val presence = seats.keys.associateWith { true }
            _uiState.update { state ->
                val hostAvatars = state.localAvatarBase64?.takeIf { it.isNotBlank() }
                    ?.let { mapOf(SeatId.SOUTH to it) } ?: emptyMap()
                state.copy(
                    localSeat = SeatId.SOUTH,
                    playerNames = state.playerNames.toMutableMap().apply { putAll(seats) },
                    seatAvatarBase64 = hostAvatars,
                    peerOnlineStatus = presence,
                    privateRoom = state.privateRoom.copy(
                        isHost = true,
                        hostSeat = SeatId.SOUTH,
                        hostId = localPlayerId,
                        isConnected = true,
                        isBusy = false,
                        isNearbyHosting = true,
                        isNearbyScanning = false,
                        localSeat = SeatId.SOUTH,
                        botSeats = bots,
                        joinedSeats = seats,
                        peerPresence = presence,
                        joinedAvatarBase64 = hostAvatars,
                        statusMessage = "Nearby Radar active • Waiting for friends (0/3)",
                        errorMessage = null,
                    )
                )
            }
        }
    }

    /**
     * 6. OFFLINE BLUETOOTH / NEARBY (Google Nearby Connections P2P_STAR): Client discovers nearby Hosts.
     */
    fun startNearbyDiscovery() {
        val roomNow = _uiState.value.privateRoom
        if (isSessionLive(PrivateChannel.BLUETOOTH_NEARBY) &&
            roomNow.isNearbyScanning && !roomNow.isHost
        ) return
        if (!claimSessionStart()) return
        sfx.haptic(12)
        disconnectPrivateRoom(keepInputs = true)
        val generation = beginSessionStart(PrivateChannel.BLUETOOTH_NEARBY)
        _uiState.update {
            it.copy(
                privateRoom = it.privateRoom.copy(
                    channel = PrivateChannel.BLUETOOTH_NEARBY,
                    isHost = false,
                    isBusy = true,
                    isConnected = false,
                    isNearbyHosting = false,
                    isNearbyScanning = true,
                    discoveredNearbyHosts = emptyList(),
                    errorMessage = null,
                    statusMessage = "Scanning for nearby DAK Hosts...",
                )
            )
        }

        nearbyBluetoothManager.startDiscovery {
            if (!isCurrentSession(generation, PrivateChannel.BLUETOOTH_NEARBY)) {
                return@startDiscovery
            }
            sessionStartInFlight.set(false)
            _uiState.update { state ->
                state.copy(
                    privateRoom = state.privateRoom.copy(
                        isBusy = false,
                        isNearbyScanning = true,
                        statusMessage = "Scanning nearby devices — tap a Host to join",
                        errorMessage = null,
                    )
                )
            }
        }
    }

    /**
     * 7. OFFLINE BLUETOOTH / NEARBY: Client taps a discovered Host to connect (1-tap).
     */
    fun connectToNearbyHost(host: NearbyDiscoveredHost) {
        if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return
        if (nearbyConnectingEndpointId != null) return
        val generation = sessionGeneration.get()
        nearbyConnectingEndpointId = host.endpointId
        viewModelScope.launch {
            delay(25_000L)
            if (isCurrentSession(generation, PrivateChannel.BLUETOOTH_NEARBY) &&
                nearbyConnectingEndpointId == host.endpointId &&
                !_uiState.value.privateRoom.isConnected
            ) {
                nearbyConnectingEndpointId = null
                nearbyBluetoothManager.disconnectEndpoint(host.endpointId)
                _uiState.update { state ->
                    state.copy(privateRoom = state.privateRoom.copy(
                        isBusy = false,
                        errorMessage = "Host did not respond. Ask the host to keep the Nearby lobby open and Approve, then try again.",
                    ))
                }
            }
        }
        sfx.haptic(14)
        nearbyHostName = host.hostName
        val playerName = _uiState.value.localPlayerName.ifBlank { "Friend" }
        _uiState.update { state ->
            state.copy(
                privateRoom = state.privateRoom.copy(
                    isBusy = true,
                    errorMessage = null,
                    statusMessage = "Connecting to ${host.hostName} as $playerName...",
                )
            )
        }
        nearbyBluetoothManager.connectToHost(playerName = playerName, endpointId = host.endpointId)
    }

    /** Host approves/rejects a pending Bluetooth guest (P1-7). */
    fun respondNearbyApproval(approved: Boolean) {
        val endpointId = _uiState.value.privateRoom.pendingNearbyApprovalEndpointId ?: return
        nearbyBluetoothManager.respondToConnectionApproval(endpointId, approved)
        pendingNearbyApprovals.removeAll { it.endpointId == endpointId }
        val next = pendingNearbyApprovals.firstOrNull()
        _uiState.update { curr ->
            curr.copy(
                privateRoom = curr.privateRoom.copy(
                    pendingNearbyApprovalEndpointId = next?.endpointId,
                    pendingNearbyApprovalName = next?.name ?: "",
                    pendingNearbyApprovalDigits = next?.digits ?: "",
                    statusMessage = if (next != null) {
                        "${next.name} wants to join — check the code matches their phone, then Approve."
                    } else if (approved) {
                        "Approved — connecting guest..."
                    } else {
                        "Connection request rejected."
                    },
                )
            )
        }
    }

    /**
     * Guest mid-match rejoin (P1-8): rediscover the same host (it
     * re-advertises on disconnect) and auto-connect; the token-free
     * JoinHello draws a SEAT_RECLAIM_CHALLENGE and only a hostId match
     * releases the reclaim token that restores the exact seat (H3).
     */
    fun reconnectNearbyHost() {
        val room = _uiState.value.privateRoom
        if (room.channel != PrivateChannel.BLUETOOTH_NEARBY || room.isHost) return
        if (room.isNearbyScanning) return
        if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) {
            beginSession(PrivateChannel.BLUETOOTH_NEARBY)
        }
        val generation = sessionGeneration.get()
        sfx.haptic(12)
        awaitingNearbyReconnect = true
        _uiState.update { curr ->
            curr.copy(
                privateRoom = curr.privateRoom.copy(
                    isBusy = true,
                    isNearbyScanning = true,
                    errorMessage = null,
                    statusMessage = "Searching for host $nearbyHostName to rejoin your seat...",
                )
            )
        }
        nearbyBluetoothManager.startDiscoveryForRejoin {
            if (!isCurrentSession(generation, PrivateChannel.BLUETOOTH_NEARBY)) {
                return@startDiscoveryForRejoin
            }
            _uiState.update { state ->
                state.copy(
                    privateRoom = state.privateRoom.copy(
                        isBusy = false,
                        isNearbyScanning = true,
                    )
                )
            }
        }
    }

    fun onNearbyPermissionsDenied() {
        _uiState.update { state ->
            state.copy(
                privateRoom = state.privateRoom.copy(
                    isBusy = false,
                    isNearbyHosting = false,
                    isNearbyScanning = false,
                    errorMessage = "Bluetooth & Nearby permissions are required for Offline Nearby play. Dak never uses your GPS location for this. If you tapped Don't allow, open Settings > Apps > Dak > Permissions and allow Nearby devices / Bluetooth, then try again.",
                )
            )
        }
    }

    /**
     * Full session teardown (v51): invalidates the session generation
     * first (every captured callback from this room no-ops from here),
     * cancels every session job/queue, clears every per-session map
     * and flag, stops both transports, and resets the room UI. Used by
     * every starter (keepInputs = true, previous room only) and by
     * [returnToHome]. Nothing from the old room may leak into Home,
     * an offline match or the next room.
     */
    fun disconnectPrivateRoom(keepInputs: Boolean = false) {
        invalidateSession()
        cancelActiveJobs()
        hostWatchdogJob?.cancel()
        hostWatchdogJob = null
        guestStaleWatchdogJob?.cancel()
        guestStaleWatchdogJob = null
        guestAnimDrainJob?.cancel()
        guestAnimDrainJob = null
        clearGuestInboundQueue()
        proxySeats.clear()
        disconnectGraceJobs.values.forEach { it.cancel() }
        disconnectGraceJobs.clear()
        peerOfflineDebounceJobs.values.forEach { it.cancel() }
        peerOfflineDebounceJobs.clear()
        peerOfflineSinceElapsedMs.clear()
        pendingAckTimeoutJob?.cancel()
        pendingAckTimeoutJob = null
        ignoredQuickChatIds.clear()
        pendingNearbyApprovals.clear()
        nearbyConnectingEndpointId = null
        awaitingNearbyReconnect = false
        onlineRoomManager.disconnect()
        nearbyBluetoothManager.stopAll()
        peerSeatByPlayerId.clear()
        bluetoothReclaimHashBySeat.clear()
        bluetoothReclaimPrevHashBySeat.clear()
        pendingBluetoothSwaps.clear()
        // Voluntary disconnect ends the reclaim binding (H3): the token,
        // its hostId and the host name are forgotten in memory and on
        // disk, so joining another table can never present the previous
        // host's token. Involuntary disconnects/Reconnect do not come
        // through here and keep the token.
        myBluetoothReclaimToken = null
        myBluetoothReclaimHostId = ""
        nearbyHostName = ""
        nearbyHostEndpointId = null
        prefsRepo.clearBluetoothReclaimSync()
        nearbyEndpointBySeat.clear()
        remoteHumanSeats.clear()
        playerIdBySeat.clear()
        avatarCache.clear()
        lastBroadcastHandSigBySeat.clear()
        pendingHandSigBySeat.clear()
        lastRejectionSentMsBySeat.clear()
        lastRejectionBroadcastMs = 0L
        lastSnapshotSentMsBySeat.clear()
        deckQueue.clear()
        remoteSeatAssigned = false
        optimisticRollbackState = null
        lastAppliedStateSeq = 0L
        lastAppliedMoveSeq = 0L
        lastAppliedPrivateHandVersion = 0L
        hostMoveSeq.set(0L)
        hostClockOffsetMs = 0L
        lastHostActivityElapsedMs = 0L
        hostOfflineSinceElapsedMs = 0L
        migrationInFlight = false
        migrationAttempts = 0
        nextMigrationAttemptElapsedMs = 0L
        authoritativeHandsKnown = true
        gapDrainInProgress = false
        lastResyncRequestElapsedMs = 0L
        pendingSnapshotStateSeq = 0L
        pendingSnapshotSinceElapsedMs = 0L
        lastSnapshotHandVersionApplied = 0L
        lastGuestPlayAppliedAtMs = 0L
        adPausedTurnRemainingMs = null
        adPausedTurnSeat = null
        adPausedTurnPhase = null
        resumeCheckInFlight = false
        finishedRoundKey = null
        if (!keepInputs) {
            viewModelScope.launch { prefsRepo.clearActiveOnlineSession() }
        }
        _uiState.update { curr ->
            val hostName = curr.localPlayerName.trim()
            val room = curr.privateRoom
            val localAvatarOnly = curr.localAvatarBase64?.takeIf { it.isNotBlank() }
                ?.let { mapOf(SeatId.SOUTH to it) } ?: emptyMap()
            val (seats, bots) = buildInitialHostSeats(SeatId.SOUTH, hostName, room.format, emptyMap())
            curr.copy(
                localSeat = SeatId.SOUTH,
                stateSeq = 0L,
                pendingActionSeq = 0L,
                turnDeadlineEpochMs = 0L,
                isWaitingForHostAck = false,
                playerNames = mapOf(
                    SeatId.SOUTH to hostName,
                    SeatId.WEST to "Bot",
                    SeatId.NORTH to "Bot",
                    SeatId.EAST to "Bot",
                ),
                seatAvatarBase64 = localAvatarOnly,
                peerOnlineStatus = emptyMap(),
                peerDisconnectDeadlinesMs = emptyMap(),
                peerPingMs = emptyMap(),
                remoteHumanSeats = emptySet(),
                screenshotAlert = null,
                privateRoom = room.copy(
                    isConnected = false,
                    hostSeat = SeatId.SOUTH,
                    hostId = "",
                    isBusy = false,
                    isNearbyHosting = false,
                    isNearbyScanning = false,
                    discoveredNearbyHosts = emptyList(),
                    connectedPeerCount = 0,
                    localSeat = SeatId.SOUTH,
                    botSeats = bots,
                    pendingSwapRequest = null,
                    pendingNearbyApprovalEndpointId = null,
                    pendingNearbyApprovalName = "",
                    pendingNearbyApprovalDigits = "",
                    nearbyReconnectAvailable = false,
                    isVersionMismatchError = false,
                    roomCode = if (keepInputs) room.roomCode else "",
                    joinCodeInput = if (keepInputs) room.joinCodeInput else "",
                    statusMessage = null,
                    errorMessage = null,
                    joinedSeats = seats,
                    peerPresence = seats.keys.associateWith { true },
                    joinedAvatarBase64 = localAvatarOnly,
                )
            )
        }
    }

    /**
     * Debounced offline edge for one remote peer. Returns true only when the peer
     * should be treated as OFFLINE right now. A first `false` presence sample
     * only starts the clock; the peer stays "online" until `false` has persisted
     * for [peerOfflineDebounceMs]. A one-shot re-check job guarantees a
     * genuinely-gone peer is still declared offline even when no further
     * Firebase event arrives (a real disconnect sends exactly one `false`
     * event and then goes quiet).
     */
    private fun isPeerOfflineDebounced(seat: SeatId, rawOnline: Boolean): Boolean {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (rawOnline) {
            peerOfflineSinceElapsedMs.remove(seat)
            peerOfflineDebounceJobs.remove(seat)?.cancel()
            return false
        }
        val since = peerOfflineSinceElapsedMs.getOrPut(seat) { nowElapsed }
        if ((nowElapsed - since) >= peerOfflineDebounceMs) {
            peerOfflineDebounceJobs.remove(seat)?.cancel()
            return true
        }
        if (peerOfflineDebounceJobs[seat]?.isActive != true) {
            peerOfflineDebounceJobs[seat] = viewModelScope.launch {
                delay(peerOfflineDebounceMs)
                recheckPeerOfflineAfterDebounce(seat)
            }
        }
        return false
    }

    private fun recheckPeerOfflineAfterDebounce(seat: SeatId) {
        val curr = _uiState.value
        if (curr.phase == GamePhase.TITLE || curr.phase == GamePhase.MATCH_OVER) return
        if (curr.matchMode != MatchMode.PRIVATE || !curr.privateRoom.isConnected) return
        if (seat == curr.localSeat || seat in curr.privateRoom.botSeats) return
        if (seat !in curr.remoteHumanSeats) return
        // Still offline in the latest raw presence? (peerPresence refreshes on every lobby sync.)
        if (curr.privateRoom.peerPresence[seat] != false) return
        if (curr.privateRoom.isHost) {
            schedulePeerDisconnectGrace(seat, curr.playerNames[seat] ?: "A player")
        } else {
            _uiState.update { c -> c.copy(peerOnlineStatus = c.peerOnlineStatus + (seat to false)) }
        }
    }

    /**
     * Disconnected-seat proxy (item 3): after a short grace the host
     * auto-plays the seat with bot logic (bid/pass, hide trump, play,
     * show trump) so the match never stalls and is never dismissed
     * for a disconnect. The seat stays theirs: returning at any
     * point cancels the proxy and control returns on their next turn
     * (a proxy move already applied stands).
     */
    private fun schedulePeerDisconnectGrace(
        seat: SeatId,
        peerName: String,
        graceMs: Long = OnlineProtocol.PROXY_DISCONNECT_GRACE_MS,
    ) {
        val stateNow = _uiState.value
        if (!isActiveMultiplayerHost() || stateNow.phase == GamePhase.TITLE || stateNow.phase == GamePhase.MATCH_OVER) return
        if (seat in stateNow.privateRoom.botSeats) return
        if (seat == stateNow.localSeat) return
        if (disconnectGraceJobs[seat]?.isActive == true) return
        if (seat in proxySeats) return
        val deadlineMs = System.currentTimeMillis() + graceMs
        _uiState.update { curr ->
            curr.copy(
                peerOnlineStatus = curr.peerOnlineStatus + (seat to false),
                peerDisconnectDeadlinesMs = curr.peerDisconnectDeadlinesMs + (seat to deadlineMs),
            )
        }
        broadcastAuthoritativeStateIfNeeded()
        val generation = sessionGeneration.get()
        disconnectGraceJobs[seat] = viewModelScope.launch {
            delay(graceMs)
            if (generation != sessionGeneration.get() ||
                activeSessionChannel == null
            ) return@launch
            val curr = _uiState.value
            if (!isActiveMultiplayerHost() || curr.phase == GamePhase.TITLE || curr.phase == GamePhase.MATCH_OVER) return@launch
            if (curr.peerOnlineStatus[seat] == true) return@launch
            if (!OnlineProtocol.shouldProxySeat(
                    isRemoteHuman = seat in remoteHumanSeats,
                    isDisconnected = curr.peerOnlineStatus[seat] == false,
                    disconnectedForMs = graceMs,
                )
            ) {
                return@launch
            }
            markProxySeat(seat, peerName)
            if (curr.activeTurnSeat == seat &&
                curr.phase in setOf(
                    GamePhase.BIDDING,
                    GamePhase.HIDE_TRUMP,
                    GamePhase.TRICK_PLAY,
                )
            ) {
                // Proxy acts now instead of burning the rest of the
                // 20s turn; keep the remaining deadline for the UI.
                val remainingMs = if (curr.turnDeadlineEpochMs > 0L) {
                    (curr.turnDeadlineEpochMs - System.currentTimeMillis())
                        .coerceIn(3_000L, 20_000L)
                } else {
                    20_000L
                }
                activateTurnTimerAndAi(durationMs = remainingMs)
            }
        }
    }

    /** Marks [seat] proxy-played in UI state and checkpoints it. */
    private fun markProxySeat(seat: SeatId, peerName: String) {
        if (!proxySeats.add(seat)) return
        _uiState.update { curr ->
            curr.copy(
                peerDisconnectDeadlinesMs =
                    curr.peerDisconnectDeadlinesMs - seat,
                seatReactions = curr.seatReactions + (seat to SeatReaction(
                    id = -1_000L - seat.seatIndex,
                    text = DakSyncCodec.PROXY_REACTION_TEXT,
                )),
                privateRoom = curr.privateRoom.copy(
                    statusMessage = "$peerName disconnected — " +
                        "auto-playing their seat until they return.",
                ),
            )
        }
        broadcastAuthoritativeStateIfNeeded()
    }

    /** Player returned: proxy stops, control is theirs again. */
    private fun clearProxySeat(seat: SeatId) {
        if (!proxySeats.remove(seat)) return
        _uiState.update { curr ->
            val reaction = curr.seatReactions[seat]
            curr.copy(
                seatReactions = if (
                    reaction?.text == DakSyncCodec.PROXY_REACTION_TEXT
                ) {
                    curr.seatReactions - seat
                } else {
                    curr.seatReactions
                },
                privateRoom = curr.privateRoom.copy(
                    statusMessage = "${curr.playerNames[seat] ?: "Player"} " +
                        "reconnected — back in control.",
                ),
            )
        }
    }

    private fun cancelPeerDisconnectGrace(seat: SeatId): Boolean {
        // Actually cancel: removing without cancelling left the old
        // deadline running, so a guest who rejoined and disconnected
        // again was proxied on the FIRST disconnect's clock, and the
        // second schedulePeerDisconnectGrace call was skipped because
        // the stale job still looked active.
        val job = disconnectGraceJobs.remove(seat)
        job?.cancel()
        val hadJob = job != null
        val hadDeadline = seat in _uiState.value.peerDisconnectDeadlinesMs
        val wasProxy = seat in proxySeats
        if (hadDeadline) {
            _uiState.update { curr ->
                curr.copy(peerDisconnectDeadlinesMs = curr.peerDisconnectDeadlinesMs - seat)
            }
        }
        clearProxySeat(seat)
        return hadJob || hadDeadline || wasProxy
    }

    private fun handleMatchDismissed(reason: String) {
        val generation = sessionGeneration.get()
        viewModelScope.launch {
            // A dismissal queued before the user already left/restarted
            // must not tear down the newer session.
            if (generation != sessionGeneration.get()) return@launch
            invalidateSession()
            prefsRepo.clearActiveOnlineSession()
            cancelActiveJobs()
            hostWatchdogJob?.cancel()
            hostWatchdogJob = null
            guestStaleWatchdogJob?.cancel()
            guestStaleWatchdogJob = null
            proxySeats.clear()
            disconnectGraceJobs.values.forEach { it.cancel() }
            disconnectGraceJobs.clear()
            peerOfflineDebounceJobs.values.forEach { it.cancel() }
            peerOfflineDebounceJobs.clear()
            peerOfflineSinceElapsedMs.clear()
            pendingAckTimeoutJob?.cancel()
            guestAnimDrainJob?.cancel()
            guestAnimDrainJob = null
            clearGuestInboundQueue()
            pendingNearbyApprovals.clear()
            nearbyConnectingEndpointId = null
            awaitingNearbyReconnect = false
            nearbyHostEndpointId = null
            onlineRoomManager.disconnect()
            nearbyBluetoothManager.stopAll()
            peerSeatByPlayerId.clear()
            pendingBluetoothSwaps.clear()
            lastRejectionSentMsBySeat.clear()
            lastSnapshotSentMsBySeat.clear()
            nearbyEndpointBySeat.clear()
            remoteHumanSeats.clear()
            playerIdBySeat.clear()
            avatarCache.clear()
            lastBroadcastHandSigBySeat.clear()
            pendingHandSigBySeat.clear()
            remoteSeatAssigned = false
            optimisticRollbackState = null
            lastAppliedStateSeq = 0L
            lastAppliedMoveSeq = 0L
            lastAppliedPrivateHandVersion = 0L
            hostMoveSeq.set(0L)
            hostClockOffsetMs = 0L
            hasRecordedCurrentMatchStats = false
            lostTrumpTrickInCurrentMatch = false
            statsRecordedForRound = 0
            _uiState.update { curr ->
                val hostName = curr.localPlayerName.trim()
                val room = curr.privateRoom
                val localAvatarOnly = curr.localAvatarBase64?.takeIf { it.isNotBlank() }
                    ?.let { mapOf(SeatId.SOUTH to it) } ?: emptyMap()
                val (seats, bots) = buildInitialHostSeats(SeatId.SOUTH, hostName, room.format, emptyMap())
                curr.copy(
                    phase = GamePhase.TITLE,
                    matchMode = MatchMode.OFFLINE,
                    localSeat = SeatId.SOUTH,
                    activeTurnSeat = null,
                    currentBidderSeat = null,
                    turnTimer = null,
                    turnStartTimestamp = 0L,
                    turnDeadlineEpochMs = 0L,
                    stateSeq = 0L,
                    pendingActionSeq = 0L,
                    isWaitingForHostAck = false,
                    isTrickResolving = false,
                    isPaused = false,
                    offlinePauseMenuOpen = false,
                    leaveMatchConfirmOpen = false,
                    rejoinPromptSession = null,
                    dismissedMatchReason = reason.ifBlank { "A player left the match" },
                    roundSummaryDeadlineMs = 0L,
                    matchWinnerTeam = null,
                    rematchRequestedBySeats = emptySet(),
                    centerTrickCards = emptyMap(),
                    currentTrickPlays = emptyList(),
                    dealFlights = emptyList(),
                    selectedCardId = null,
                    seatAvatarBase64 = localAvatarOnly,
                    peerOnlineStatus = emptyMap(),
                    peerDisconnectDeadlinesMs = emptyMap(),
                    peerPingMs = emptyMap(),
                    remoteHumanSeats = emptySet(),
                    screenshotAlert = null,
                    privateRoom = room.copy(
                        isConnected = false,
                        hostSeat = SeatId.SOUTH,
                        hostId = "",
                        isBusy = false,
                        isNearbyHosting = false,
                        isNearbyScanning = false,
                        discoveredNearbyHosts = emptyList(),
                        connectedPeerCount = 0,
                        localSeat = SeatId.SOUTH,
                        botSeats = bots,
                        pendingSwapRequest = null,
                        pendingNearbyApprovalEndpointId = null,
                        pendingNearbyApprovalName = "",
                        pendingNearbyApprovalDigits = "",
                        nearbyReconnectAvailable = false,
                        isVersionMismatchError = false,
                        roomCode = "",
                        joinCodeInput = "",
                        statusMessage = null,
                        errorMessage = null,
                        joinedSeats = seats,
                        peerPresence = seats.keys.associateWith { true },
                        joinedAvatarBase64 = localAvatarOnly,
                    ),
                )
            }
        }
    }

    fun clearDismissedMatchReason() {
        _uiState.update { it.copy(dismissedMatchReason = null) }
    }

    private fun handleVersionMismatch(message: String) {
        invalidateSession()
        pendingAckTimeoutJob?.cancel()
        pendingNearbyApprovals.clear()
        nearbyConnectingEndpointId = null
        awaitingNearbyReconnect = false
        optimisticRollbackState = null
        prefsRepo.clearActiveOnlineSessionSync()
        _uiState.update { curr ->
            curr.copy(
                isWaitingForHostAck = false,
                pendingActionSeq = 0L,
                versionMismatchPrompt = message,
                privateRoom = curr.privateRoom.copy(
                    isConnected = false,
                    isBusy = false,
                    isNearbyScanning = false,
                    isVersionMismatchError = true,
                    statusMessage = null,
                    errorMessage = message,
                ),
            )
        }
    }

    fun clearVersionMismatchPrompt() {
        _uiState.update { curr ->
            curr.copy(
                versionMismatchPrompt = null,
                privateRoom = curr.privateRoom.copy(
                    isVersionMismatchError = false,
                ),
            )
        }
    }

    fun rejoinSavedOnlineSession() {
        val session = _uiState.value.rejoinPromptSession ?: return
        rejoinSavedOnlineSessionFor(session)
    }

    private fun rejoinSavedOnlineSessionFor(session: SavedOnlineSession) {
        if (!claimSessionStart()) return
        clearGuestInboundQueue()
        val generation = beginSessionStart(PrivateChannel.ONLINE_ROOM)
        val playerName = _uiState.value.localPlayerName.ifBlank { "Friend" }
        _uiState.update { it.copy(rejoinPromptSession = null) }

        _uiState.update { curr ->
            curr.copy(
                matchMode = MatchMode.PRIVATE,
                localSeat = session.seat,
                privateRoom = curr.privateRoom.copy(
                    channel = PrivateChannel.ONLINE_ROOM,
                    isHost = session.isHost,
                    isBusy = true,
                    roomCode = session.roomCode,
                    localSeat = session.seat,
                    statusMessage = "Rejoining Room #${session.roomCode}...",
                    errorMessage = null,
                ),
            )
        }

        onlineRoomManager.rejoinRoom(
            code = session.roomCode,
            playerId = onlineId(),
            playerName = playerName,
            avatarBase64 = _uiState.value.localAvatarBase64,
        ) { payload ->
            if (!isCurrentSession(generation, PrivateChannel.ONLINE_ROOM)) {
                return@rejoinRoom
            }
            sessionStartInFlight.set(false)
            viewModelScope.launch(bgCodecDispatcher) {
                if (!isCurrentSession(generation, PrivateChannel.ONLINE_ROOM)) {
                    return@launch
                }
                remoteHumanSeats.clear()
                lastBroadcastHandSigBySeat.clear()
                val mySeat = payload.localSeat
                payload.players.keys.forEach { seat ->
                    if (seat != mySeat && seat !in payload.botSeats) {
                        remoteHumanSeats.add(seat)
                    }
                }
                prefsRepo.saveActiveOnlineSessionSync(
                    roomCode = session.roomCode,
                    playerId = onlineId(),
                    seat = mySeat,
                    teamId = mySeat.team,
                    isHost = payload.isHost,
                )

                val base = _uiState.value
                val mergedBase = if (!payload.stateJson.isNullOrBlank()) {
                    DakSyncCodec.applySanitizedPublicState(base, payload.stateJson, mySeat)
                } else {
                    base
                }
                val stateMoveSeq = payload.stateJson?.let { DakSyncCodec.extractMoveSeq(it) } ?: 0L
                // Only our own hand is ever delivered (private/{uid});
                // other seats stay empty on a guest (P0-1). The host
                // recovers every hand from the escrow below.
                val restoredHands = SeatId.entries.associateWith { emptyList<Card>() }
                    .toMutableMap()
                payload.ownHandJson?.let { hJson ->
                    DakSyncCodec.decodePrivateHand(hJson)?.let { (_, cards) ->
                        restoredHands[mySeat] = DakRulesAndAi.sortHand(cards)
                        // M11/M12 floor: the listener replay of this
                        // same hand (buffered) must not re-apply it.
                        lastAppliedPrivateHandVersion = maxOf(
                            lastAppliedPrivateHandVersion,
                            DakSyncCodec.extractPrivateHandVersion(hJson),
                        )
                    }
                }
                val workingTrump = mergedBase.trump

                val mergedAvatars = resolveCachedAvatars(
                    seatAvatars = payload.avatars,
                    idsBySeat = payload.playerIdsBySeat,
                    localSeat = mySeat,
                    localAvatarB64 = base.localAvatarBase64,
                    localId = onlineId(),
                )
                val syncedNames = SeatId.entries.associateWith { seat ->
                    payload.players[seat]?.takeIf { it.isNotBlank() } ?: "Bot"
                }
                val cleanedDeadlines = mergedBase.peerDisconnectDeadlinesMs.filterKeys { seat ->
                    payload.presence[seat] == false
                }
                var workingState = mergedBase.copy(
                    matchMode = MatchMode.PRIVATE,
                    localSeat = mySeat,
                    hands = restoredHands,
                    trump = workingTrump,
                    playerNames = syncedNames,
                    teamNames = mapOf(TeamId.X to payload.teamX, TeamId.Y to payload.teamY),
                    seatAvatarBase64 = mergedAvatars,
                    peerOnlineStatus = payload.presence,
                    peerDisconnectDeadlinesMs = cleanedDeadlines,
                    remoteHumanSeats = remoteHumanSeats.toSet(),
                    isWaitingForHostAck = false,
                    pendingActionSeq = 0L,
                    privateRoom = base.privateRoom.copy(
                        channel = PrivateChannel.ONLINE_ROOM,
                        isHost = payload.isHost,
                        hostSeat = payload.hostSeat,
                        hostId = payload.hostId,
                        isConnected = true,
                        isBusy = false,
                        roomCode = session.roomCode,
                        localSeat = mySeat,
                        format = payload.format,
                        botSeats = payload.botSeats,
                        teamXName = payload.teamX,
                        teamYName = payload.teamY,
                        joinedSeats = payload.players,
                        peerPresence = payload.presence,
                        joinedAvatarBase64 = mergedAvatars,
                        connectedPeerCount = remoteHumanSeats.size,
                        statusMessage = "Rejoined Room #${session.roomCode}",
                        errorMessage = null,
                    ),
                )

                // Host rejoin: the escrow snapshot is the authoritative
                // state (all hands, deck, hidden trump). Guest rejoin:
                // public checkpoint + own hand + folded public moves.
                val escrow = if (payload.isHost &&
                    workingState.phase != GamePhase.MATCH_OVER &&
                    !payload.escrowJson.isNullOrBlank()
                ) {
                    DakSyncCodec.decodeHostEscrow(payload.escrowJson, workingState)
                } else {
                    null
                }
                if (payload.isHost) {
                    authoritativeHandsKnown = escrow != null ||
                        !isMidRoundPhase(workingState.phase)
                }
                var foldAfterSeq = stateMoveSeq
                if (escrow != null) {
                    if (escrow.extras.hasPlayedHistory) {
                        roundCardMemory.restore(
                            plays = escrow.extras.playedHistory.map { it.seat to it.card },
                            voids = escrow.extras.showTrumpVoids,
                        )
                    }
                    deckQueue = escrow.deckQueue.toMutableList()
                    workingState = escrow.state.copy(
                        matchMode = MatchMode.PRIVATE,
                        localSeat = mySeat,
                        playerNames = syncedNames,
                        teamNames = mapOf(TeamId.X to payload.teamX, TeamId.Y to payload.teamY),
                        seatAvatarBase64 = mergedAvatars,
                        peerOnlineStatus = payload.presence,
                        peerDisconnectDeadlinesMs = cleanedDeadlines,
                        remoteHumanSeats = remoteHumanSeats.toSet(),
                        isWaitingForHostAck = false,
                        pendingActionSeq = 0L,
                        privateRoom = workingState.privateRoom,
                    )
                    foldAfterSeq = maxOf(stateMoveSeq, escrow.moveSeq)
                }
                val (foldedState, maxSeq) = foldOnlineMoves(
                    initial = workingState,
                    moves = payload.moves,
                    afterSeq = foldAfterSeq,
                    mySeat = mySeat,
                )
                workingState = foldedState
                var workingPure = syncPureStateFromUiState(workingState, deckQueue)
                // M11 seq floors BEFORE the buffered listener replay
                // flushes: checkpoint/move replays at/below these are
                // already folded into workingState.
                lastAppliedMoveSeq = maxSeq
                lastAppliedStateSeq = maxOf(
                    lastAppliedStateSeq,
                    workingState.stateSeq,
                    escrow?.stateSeq ?: 0L,
                )
                remoteSeatAssigned = true
                hostMoveSeq.set(maxSeq)
                hostStateSeq.set(
                    maxOf(
                        hostStateSeq.get(),
                        workingState.stateSeq,
                        escrow?.stateSeq ?: 0L,
                    ),
                )
                lastHostActivityElapsedMs = SystemClock.elapsedRealtime()

                if (payload.isHost && escrow == null) {
                    // H4: no escrow = other seats' hands are unknowable.
                    // Never reconstruct a deck around the hands we happen
                    // to see (that duplicated cards guests already held);
                    // the round is restarted fresh below instead.
                    deckQueue = mutableListOf()
                    workingPure = workingPure.copy(deckQueue = emptyList())
                } else if (payload.isHost) {
                    workingPure = workingPure.copy(deckQueue = deckQueue.toList())
                }

                withContext(Dispatchers.Main.immediate) {
                    _pureState.value = workingPure
                    _uiState.value = workingState
                    if (!payload.isHost && workingState.phase in setOf(
                            GamePhase.DEALING_WAVE_1,
                            GamePhase.BIDDING,
                            GamePhase.HIDE_TRUMP,
                            GamePhase.DEALING_WAVE_2,
                            GamePhase.DEALING_WAVE_3,
                            GamePhase.TRICK_PLAY,
                            GamePhase.ROUND_SUMMARY,
                        )
                    ) {
                        ensureHostMigrationWatchdog()
                    }
                    if (payload.isHost) {
                        if (escrow == null && isMidRoundPhase(workingState.phase)) {
                            restartRoundAfterEscrowLoss(workingState)
                        } else when (workingState.phase) {
                            GamePhase.DEALING_WAVE_1 -> {
                                startRound(
                                    roundNumber = workingState.roundNumber,
                                    dealerSeat = workingState.dealerSeat,
                                    mode = MatchMode.PRIVATE,
                                    names = workingState.playerNames,
                                    teams = workingState.teamNames,
                                    keepHistory = workingState.roundHistory.isNotEmpty(),
                                )
                            }
                            GamePhase.DEALING_WAVE_2, GamePhase.DEALING_WAVE_3 -> {
                                dealJob?.cancel()
                                dealJob = viewModelScope.launch {
                                    val targetCounts = listOf(9, 13)
                                    val dealOrder = DakRulesAndAi.getOrderStartingRightOf(workingState.dealerSeat)
                                    for (targetCount in targetCounts) {
                                        for (seat in dealOrder) {
                                            val curHand = _uiState.value.hands[seat].orEmpty()
                                            val need = (targetCount - curHand.size).coerceAtMost(deckQueue.size)
                                            if (need > 0) {
                                                val packet = ArrayList<Card>(need)
                                                repeat(need) { packet.add(deckQueue.removeAt(0)) }
                                                _uiState.update { s ->
                                                    val nextHand = s.hands[seat].orEmpty() + packet
                                                    s.copy(
                                                        hands = s.hands + (seat to if (seat == mySeat) DakRulesAndAi.sortHand(nextHand) else nextHand),
                                                        remainingDeckCount = deckQueue.size,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    // Left for Home mid-deal: never flip a
                                    // dead match back into TRICK_PLAY.
                                    if (!isActive || !isOnGameTable()) return@launch
                                    val bidder = _uiState.value.highestBidder ?: _uiState.value.dealerSeat
                                    _uiState.update {
                                        it.copy(
                                            phase = GamePhase.TRICK_PLAY,
                                            trickNumber = 1,
                                            leadSuit = null,
                                            centerTrickCards = emptyMap(),
                                            currentTrickPlays = emptyList(),
                                            isTrickResolving = false,
                                            activeTurnSeat = bidder.nextRightSeat(),
                                            dealFlights = emptyList(),
                                        )
                                    }
                                    activateTurnTimerAndAi()
                                    broadcastAuthoritativeStateIfNeeded(
                                        includeStaticMeta = true,
                                        snapshotAll = true,
                                    )
                                }
                            }
                            GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY -> {
                                activateTurnTimerAndAi()
                                broadcastAuthoritativeStateIfNeeded(
                                    includeStaticMeta = true,
                                    snapshotAll = true,
                                )
                            }
                            GamePhase.ROUND_SUMMARY -> {
                                scheduleNextRoundAutoStart()
                                broadcastAuthoritativeStateIfNeeded(
                                    includeStaticMeta = true,
                                    snapshotAll = true,
                                )
                            }
                            else -> Unit
                        }
                    }
                    // M11: snapshot installed + floors set — release
                    // the buffered listener replay in arrival order.
                    onlineRoomManager.markGameplayStateInstalled()
                    if (!payload.isHost) {
                        // Reconnect snapshot rebuild: validate the
                        // folded table, then ask the host for a fresh
                        // targeted snapshot covering anything that
                        // moved during the rejoin fetch.
                        validateSnapshotRebuild(
                            workingState,
                            workingState.hands[mySeat].orEmpty().size,
                        )
                        ensureGuestStaleWatchdog()
                        requestSnapshotResync("online rejoin", force = true)
                    }
                }
            }
        }
    }

    /** Phases where a live round needs every seat's real hand to proceed. */
    private fun isMidRoundPhase(phase: GamePhase): Boolean = phase in setOf(
        GamePhase.DEALING_WAVE_1,
        GamePhase.BIDDING,
        GamePhase.HIDE_TRUMP,
        GamePhase.DEALING_WAVE_2,
        GamePhase.DEALING_WAVE_3,
        GamePhase.TRICK_PLAY,
    )

    /**
     * H4 recovery: escrow missing/corrupt mid-round (migration or host
     * rejoin) means the other seats' hands and the hidden trump are
     * unknowable — continuing would reject every guest HideTrump/PlayCard
     * ("not in your hand") and freeze the match, and reconstructing a deck
     * around the visible hands duplicated cards guests already held.
     * Treat the round as unrecoverable and restart it fresh as host:
     * same round number and dealer, scores/history kept, brand-new deal
     * distributed privately + a fresh escrow. Guests get the redacted
     * RoundDeal (same round) and their new private hand replaces the old
     * one; no guest move is validated against a hand we do not know.
     * [state] must already be installed as the UI state with isHost=true.
     */
    private fun restartRoundAfterEscrowLoss(state: DakUiState) {
        authoritativeHandsKnown = true
        startRound(
            roundNumber = state.roundNumber.coerceAtLeast(1),
            dealerSeat = state.dealerSeat,
            mode = MatchMode.PRIVATE,
            names = state.playerNames,
            teams = state.teamNames,
            keepHistory = true,
        )
        _uiState.update {
            it.copy(
                privateRoom = it.privateRoom.copy(
                    statusMessage = "Previous host data was incomplete — " +
                        "this round was restarted with a fresh deal. " +
                        "Scores are unchanged.",
                    errorMessage = null,
                ),
            )
        }
        broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)
    }

    fun dismissSavedOnlineSessionPrompt() {
        val session = _uiState.value.rejoinPromptSession ?: return
        _uiState.update { it.copy(rejoinPromptSession = null) }
        val leaverName = _uiState.value.localPlayerName.ifBlank { "A player" }
        onlineRoomManager.dismissRoom(session.roomCode, "$leaverName left the match")
        viewModelScope.launch { prefsRepo.clearActiveOnlineSession() }
    }

    fun onTableBackPressed() {
        val curr = _uiState.value
        if (curr.matchMode == MatchMode.PRIVATE) {
            if (curr.phase == GamePhase.MATCH_OVER) {
                exitFinishedPrivateMatch()
            } else {
                _uiState.update { it.copy(leaveMatchConfirmOpen = true) }
            }
        } else {
            if (curr.phase == GamePhase.MATCH_OVER) {
                autoSaveOfflineMatchAsync()
                returnToHome()
            } else {
                _uiState.update { it.copy(leaveMatchConfirmOpen = true) }
            }
        }
    }

    fun exitFinishedPrivateMatch() {
        val curr = _uiState.value
        val room = curr.privateRoom
        if (curr.matchMode == MatchMode.PRIVATE && room.isConnected && room.channel == PrivateChannel.ONLINE_ROOM && OnlineProtocol.isValidRoomCode(room.roomCode)) {
            val leaverName = curr.localPlayerName.ifBlank { "A player" }
            onlineRoomManager.dismissRoom(room.roomCode, "$leaverName returned to Home")
        }
        viewModelScope.launch { prefsRepo.clearActiveOnlineSession() }
        returnToHome()
    }

    fun cancelLeaveMatch() {
        _uiState.update { it.copy(leaveMatchConfirmOpen = false) }
    }

    /**
     * Dismisses the topmost ViewModel-owned overlay, if any.
     * Returns true if Back was consumed by a dismissal.
     */
    fun dismissTopViewModelOverlay(): Boolean {
        val curr = _uiState.value
        return when {
            curr.leaveMatchConfirmOpen -> {
                cancelLeaveMatch()
                true
            }
            curr.offlinePauseMenuOpen -> {
                resumeOfflineMatch()
                true
            }
            curr.offlineResumePromptOpen -> {
                dismissOfflineResumePrompt()
                true
            }
            curr.rejoinPromptSession != null -> {
                dismissSavedOnlineSessionPrompt()
                true
            }
            curr.dismissedMatchReason != null -> {
                clearDismissedMatchReason()
                true
            }
            else -> false
        }
    }

    fun confirmLeaveMatch() {
        val curr = _uiState.value
        val room = curr.privateRoom
        val leaverName = curr.localPlayerName.ifBlank { "A player" }
        val reason = "$leaverName left the match"
        _uiState.update { it.copy(leaveMatchConfirmOpen = false) }
        if (curr.matchMode == MatchMode.PRIVATE && room.isConnected) {
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                        onlineRoomManager.dismissRoom(room.roomCode, reason)
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY -> {
                    val msg = DakSyncCodec.encodeMatchDismissed(reason)
                    viewModelScope.launch(bgCodecDispatcher) { nearbyBluetoothManager.broadcastJson(msg) }
                }
            }
        }
        if (curr.matchMode == MatchMode.OFFLINE) {
            autoSaveOfflineMatchAsync()
        }
        viewModelScope.launch { prefsRepo.clearActiveOnlineSession() }
        returnToHome()
    }

    private fun defaultBotNameForSeat(seat: SeatId): String = "Bot"

    private fun resolveCachedAvatars(
        seatAvatars: Map<SeatId, String>,
        idsBySeat: Map<SeatId, String>,
        localSeat: SeatId,
        localAvatarB64: String?,
        localId: String = localPlayerId,
    ): Map<SeatId, String> {
        idsBySeat.forEach { (seat, pid) ->
            if (pid.isNotBlank()) playerIdBySeat[seat] = pid
        }
        seatAvatars.forEach { (seat, b64) ->
            if (b64.isNotBlank()) {
                val pid = idsBySeat[seat] ?: playerIdBySeat[seat] ?: "seat_${seat.name}"
                avatarCache[pid] = b64
            }
        }
        if (!localAvatarB64.isNullOrBlank()) {
            avatarCache[localId] = localAvatarB64
            playerIdBySeat[localSeat] = localId
        }
        val resolved = mutableMapOf<SeatId, String>()
        for (seat in SeatId.entries) {
            val pid = idsBySeat[seat] ?: playerIdBySeat[seat]
            val cached = pid?.let { avatarCache[it] } ?: seatAvatars[seat]
            if (!cached.isNullOrBlank()) {
                resolved[seat] = cached
            }
        }
        localAvatarB64?.takeIf { it.isNotBlank() }?.let { resolved[localSeat] = it }
        return resolved
    }

    private fun currentAuthorityTimeMs(channel: PrivateChannel): Long =
        if (channel == PrivateChannel.ONLINE_ROOM) {
            onlineRoomManager.currentServerTimeMs()
        } else {
            System.currentTimeMillis()
        }

    private fun schedulePendingAckWatchdog() {
        pendingAckTimeoutJob?.cancel()
        val generation = sessionGeneration.get()
        pendingAckTimeoutJob = viewModelScope.launch {
            delay(4_000L)
            if (generation != sessionGeneration.get() ||
                activeSessionChannel == null
            ) return@launch
            if (isRemoteClient() && _uiState.value.isWaitingForHostAck) {
                val rollback = optimisticRollbackState
                optimisticRollbackState = null
                _uiState.update { curr ->
                    val target = if (rollback != null && rollback.stateSeq >= curr.stateSeq) rollback else curr
                    target.copy(
                        isWaitingForHostAck = false,
                        pendingActionSeq = 0L,
                        privateRoom = target.privateRoom.copy(
                            errorMessage = "Host didn't respond — resyncing with the host table.",
                        ),
                    )
                }
                // The host may have applied the move and only the echo
                // was lost: a snapshot rebuild settles which table is
                // real instead of leaving the rollback diverged.
                requestSnapshotResync("host ack timeout", force = true)
            }
        }
    }

    private fun handleOnlineLobbySync(
        players: Map<SeatId, String>,
        presence: Map<SeatId, Boolean>,
        avatars: Map<SeatId, String>,
        playerIdsBySeat: Map<SeatId, String>,
        botSeats: Set<SeatId>,
        hostSeat: SeatId,
        hostId: String,
        teamX: String,
        teamY: String,
        format: PrivateFormat,
    ) {
        if (!isSessionLive(PrivateChannel.ONLINE_ROOM)) return
        val currState = _uiState.value
        val mySeatNow = playerIdsBySeat.entries.firstOrNull { it.value == onlineId() }?.key
            ?: currState.localSeat
        if (playerIdsBySeat.values.contains(onlineId())) remoteSeatAssigned = true
        val amIHost = if (hostId.isNotBlank()) hostId == onlineId() else currState.privateRoom.isHost

        // Debounce the offline edge for every seat: the pill, the 45s grace and
        // the host-migration watchdog must react to *sustained* offline
        // presence, not to a single Firebase blip (see isPeerOfflineDebounced).
        // privateRoom.peerPresence below keeps the RAW presence (room record);
        // peerOnlineStatus — the UI source — gets the debounced values.
        val effectivePresence = presence.mapValues { (seat, online) -> !isPeerOfflineDebounced(seat, online) }
        // Drop debounce records for seats that left the room.
        peerOfflineSinceElapsedMs.keys.retainAll(presence.keys)

        // Roster uid map is authoritative (repairs local drift).
        if (playerIdsBySeat.isNotEmpty()) {
            playerIdBySeat.clear()
            playerIdBySeat.putAll(playerIdsBySeat)
        }
        // Track host liveness for auto-migration watchdog
        if (!amIHost) {
            val hostOnline = effectivePresence[hostSeat] ?: true
            if (hostOnline) {
                hostOfflineSinceElapsedMs = 0L
                lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
                migrationAttempts = 0
                nextMigrationAttemptElapsedMs = 0L
            } else if (hostOfflineSinceElapsedMs == 0L) {
                hostOfflineSinceElapsedMs = SystemClock.elapsedRealtime()
            }
            // Lobby watchdog too: a dead/reinstalled host must not
            // dead-lock the lobby before the match even starts.
            if (currState.privateRoom.isConnected &&
                currState.privateRoom.channel == PrivateChannel.ONLINE_ROOM
            ) {
                ensureHostMigrationWatchdog()
            }
        }

        val reconnectedSeats = mutableListOf<SeatId>()
        if (amIHost) {
            remoteHumanSeats.clear()
            players.keys.forEach { seat ->
                if (seat != mySeatNow && seat !in botSeats) {
                    remoteHumanSeats.add(seat)
                }
            }
            if (currState.phase != GamePhase.TITLE && currState.phase != GamePhase.MATCH_OVER) {
                remoteHumanSeats.forEach { seat ->
                    val online = effectivePresence[seat] ?: true
                    if (online) {
                        if (cancelPeerDisconnectGrace(seat)) {
                            reconnectedSeats.add(seat)
                        }
                    } else {
                        schedulePeerDisconnectGrace(seat, players[seat] ?: "A player")
                    }
                }
            }
        }
        _uiState.update { curr ->
            val resolvedMySeat = if (curr.phase == GamePhase.TITLE) mySeatNow else curr.localSeat
            val syncedNames = SeatId.entries.associateWith { seat ->
                players[seat]?.takeIf { it.isNotBlank() } ?: defaultBotNameForSeat(seat)
            }
            val inferredRemoteHumans = players.keys.filter { seat ->
                seat != resolvedMySeat && seat !in botSeats
            }.toSet()
            val updatedPings = curr.peerPingMs.toMutableMap().apply {
                inferredRemoteHumans.forEach { seat ->
                    if (seat !in this) put(seat, 65)
                }
            }
            val updatedDeadlines = curr.peerDisconnectDeadlinesMs.filterKeys { seat ->
                effectivePresence[seat] == false
            }
            val mergedAvatars = resolveCachedAvatars(
                seatAvatars = avatars,
                idsBySeat = playerIdsBySeat,
                localSeat = resolvedMySeat,
                localAvatarB64 = curr.localAvatarBase64,
                localId = onlineId(),
            )
            curr.copy(
                localSeat = resolvedMySeat,
                playerNames = syncedNames,
                teamNames = mapOf(
                    TeamId.X to teamX.ifBlank { "Team X" },
                    TeamId.Y to teamY.ifBlank { "Team Y" },
                ),
                seatAvatarBase64 = mergedAvatars,
                peerOnlineStatus = effectivePresence,
                peerDisconnectDeadlinesMs = updatedDeadlines,
                peerPingMs = updatedPings,
                remoteHumanSeats = inferredRemoteHumans,
                privateRoom = curr.privateRoom.copy(
                    isHost = amIHost,
                    hostSeat = hostSeat,
                    hostId = hostId.ifBlank { curr.privateRoom.hostId },
                    localSeat = resolvedMySeat,
                    format = format,
                    botSeats = botSeats,
                    teamXName = teamX,
                    teamYName = teamY,
                    joinedSeats = players,
                    peerPresence = presence,
                    joinedAvatarBase64 = mergedAvatars,
                    connectedPeerCount = players.keys.count { seat ->
                        seat != resolvedMySeat && seat !in botSeats
                    },
                )
            )
        }
        if (reconnectedSeats.isNotEmpty() && amIHost &&
            _uiState.value.phase != GamePhase.TITLE
        ) {
            // Returning player: proxy already cleared above; send the
            // full snapshot rebuild targeted at their seat.
            reconnectedSeats.forEach { seat ->
                sendSnapshotToGuest(seat, force = true)
            }
        }
    }

    private fun handlePeerJson(json: String, senderEndpointId: String?) {
        if (!isSessionLive(PrivateChannel.BLUETOOTH_NEARBY)) return
        // BT decode cap: a Nearby BYTES payload can never legitimately
        // exceed the transport cap; drop anything larger before parsing
        // (name/avatar/card-list caps are applied at their use sites).
        if (json.length > BluetoothProtocol.NEARBY_BYTES_LIMIT) return
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return
        // Packet role-gate (audit P1-7): a guest can never inject host-only
        // state/private-hand/dismiss packets, and a host never treats
        // guest packets as authority. Unknown types fail closed.
        val roomNow = _uiState.value.privateRoom
        val moveType = obj.optString("t")
        val type = obj.optString("type")
        if (!BluetoothProtocol.isPacketAllowedForRole(roomNow.isHost, type, moveType)) return
        // Mismatched-sender rejection (v51), whenever the endpoint is
        // known: host side the sender must be the endpoint seated at
        // the seat/playerId the packet claims (a seated guest cannot
        // bid/play/chat/swap as another seat, and a JoinHello cannot
        // claim a playerId already seated on a different endpoint);
        // guest side the sender must be the host endpoint we connected
        // to. JoinHello from an unseated endpoint stays allowed: it is
        // how a guest gets seated, after host approval + token gate.
        if (senderEndpointId != null) {
            if (roomNow.isHost) {
                val senderSeat = nearbyEndpointBySeat.entries
                    .firstOrNull { it.value == senderEndpointId }?.key
                if (type == "JOIN_HELLO" || type == "JOIN") {
                    val claimedPlayerId = obj.optString("playerId").trim()
                    val claimedSeat = peerSeatByPlayerId[claimedPlayerId]
                    val claimedEndpoint = claimedSeat?.let { nearbyEndpointBySeat[it] }
                    if (claimedEndpoint != null && claimedEndpoint != senderEndpointId) {
                        return
                    }
                    if (senderSeat != null && claimedPlayerId.isNotBlank() &&
                        playerIdBySeat[senderSeat]?.let { it != claimedPlayerId } == true
                    ) return
                } else {
                    if (senderSeat == null) return
                    val claimedSeat = when (type) {
                        "SWAP_RESPONSE" -> obj.optString("toSeat")
                        "SWAP_REQUEST", "MOVE_SEAT" -> obj.optString("fromSeat")
                        else -> obj.optString("seat")
                    }
                    if (claimedSeat.isNotBlank() && claimedSeat != senderSeat.name) {
                        return
                    }
                    val claimedPlayerId = obj.optString("playerId").trim()
                        .ifBlank { obj.optString("fromPlayerId").trim() }
                    if (claimedPlayerId.isNotBlank() &&
                        playerIdBySeat[senderSeat]?.let { it != claimedPlayerId } == true
                    ) return
                }
            } else {
                val knownHostEndpoint = nearbyHostEndpointId
                if (knownHostEndpoint != null && senderEndpointId != knownHostEndpoint) {
                    return
                }
            }
        }
        // Fast path: AuthorityMove compact packet uses `"t"` field
        if (moveType.isNotBlank()) {
            val seq = obj.optLong("seq", 0L)
            handleAuthorityMoveJson(seq, json)
            return
        }

        when (type) {
            "VERSION_MISMATCH" -> {
                val msg = DakSyncCodec.decodeVersionMismatch(json)
                    ?: "App version mismatch with Host. Please tap Update App to update DAK on Google Play."
                nearbyBluetoothManager.stopAll()
                handleVersionMismatch(msg)
            }
            "LOBBY_SYNC" -> {
                lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
                hostOfflineSinceElapsedMs = 0L
                ensureGuestStaleWatchdog()
                val payload = DakSyncCodec.decodeLobbySync(json) ?: return
                if (payload.appVersionCode in 1 until 39) { // compat range, not equality: mixed v39+ pairs must join
                    val msg = if (BuildConfig.VERSION_CODE < payload.appVersionCode) {
                        "Host is running a newer version of DAK (v${payload.appVersionCode} vs your v${BuildConfig.VERSION_CODE}). Please tap Update App to update on Google Play."
                    } else {
                        "Host is running an older version of DAK (v${payload.appVersionCode} vs your v${BuildConfig.VERSION_CODE}). All players must update the app on Google Play."
                    }
                    nearbyBluetoothManager.stopAll()
                    handleVersionMismatch(msg)
                    return
                }
                if (payload.assignedSeatsByPlayerId.containsKey(localPlayerId)) {
                    remoteSeatAssigned = true
                }
                val assignedSeat = payload.assignedSeatsByPlayerId[localPlayerId] ?: _uiState.value.localSeat
                val idsBySeat = payload.assignedSeatsByPlayerId.entries
                    .take(8).associate { (pid, s) -> s to pid.take(128) }
                val remoteHumans = payload.joinedSeats.keys.filter { it != assignedSeat && it !in payload.botSeats }.toSet()
                // BT decode caps (codec is shared with the online slice):
                // peer-supplied names/avatars are bounded before they can
                // reach UI state or the avatar cache.
                val cappedJoinedSeats = payload.joinedSeats.mapValues { (_, name) ->
                    name.trim().take(BluetoothProtocol.MAX_PEER_NAME_CHARS).ifBlank { "Friend" }
                }
                val cappedSeatAvatars = payload.seatAvatars.filterValues {
                    it.length <= BluetoothProtocol.MAX_PEER_AVATAR_CHARS
                }
                _uiState.update { curr ->
                    val syncedNames = SeatId.entries.associateWith { seat ->
                        cappedJoinedSeats[seat]?.takeIf { it.isNotBlank() } ?: defaultBotNameForSeat(seat)
                    }
                    val mergedAvatars = resolveCachedAvatars(
                        seatAvatars = cappedSeatAvatars,
                        idsBySeat = idsBySeat,
                        localSeat = assignedSeat,
                        localAvatarB64 = curr.localAvatarBase64,
                    )
                    curr.copy(
                        matchMode = MatchMode.PRIVATE,
                        localSeat = assignedSeat,
                        playerNames = syncedNames,
                        teamNames = mapOf(
                            TeamId.X to payload.teamXName.trim()
                                .take(BluetoothProtocol.MAX_PEER_NAME_CHARS).ifBlank { "Team X" },
                            TeamId.Y to payload.teamYName.trim()
                                .take(BluetoothProtocol.MAX_PEER_NAME_CHARS).ifBlank { "Team Y" },
                        ),
                        seatAvatarBase64 = mergedAvatars,
                        peerOnlineStatus = payload.presence,
                        remoteHumanSeats = remoteHumans,
                        privateRoom = curr.privateRoom.copy(
                            format = payload.format,
                            botSeats = payload.botSeats,
                            hostSeat = payload.hostSeat,
                            hostId = payload.hostId.ifBlank { curr.privateRoom.hostId },
                            teamXName = payload.teamXName.trim()
                                .take(BluetoothProtocol.MAX_PEER_NAME_CHARS).ifBlank { "Team X" },
                            teamYName = payload.teamYName.trim()
                                .take(BluetoothProtocol.MAX_PEER_NAME_CHARS).ifBlank { "Team Y" },
                            joinedSeats = cappedJoinedSeats,
                            peerPresence = payload.presence,
                            joinedAvatarBase64 = mergedAvatars,
                            localSeat = assignedSeat,
                            connectedPeerCount = remoteHumans.size,
                            statusMessage = "Connected as ${cappedJoinedSeats[assignedSeat] ?: curr.localPlayerName} (Seat: ${assignedSeat.name}). Waiting for Host...",
                            errorMessage = null,
                        )
                    )
                }
            }
            "PUBLIC_STATE" -> handleRemotePublicState(json)
            "PRIVATE_HAND" -> handleRemotePrivateHand(json)
            "ACTION_REJECTED" -> handleActionRejectedJson(json)
            "SWAP_REQUEST" -> {
                val reqPacket = DakSyncCodec.decodeClientPacket(json) as? DakSyncCodec.ClientPacket.SwapRequest ?: return
                val curr = _uiState.value
                if (curr.phase != GamePhase.TITLE) return
                if (curr.privateRoom.isHost) {
                    val senderSeat = senderEndpointId?.let { ep ->
                        nearbyEndpointBySeat.entries.firstOrNull { it.value == ep }?.key
                    }
                    if (senderSeat == null || senderSeat != reqPacket.fromSeat) return
                    // Record before showing/forwarding (M6): only a
                    // SwapResponse matching this entry can swap seats.
                    recordPendingBluetoothSwap(
                        reqPacket.requestId,
                        reqPacket.fromSeat,
                        reqPacket.toSeat,
                    )
                    if (reqPacket.toSeat == curr.localSeat) {
                        _uiState.update {
                            it.copy(
                                privateRoom = it.privateRoom.copy(
                                    pendingSwapRequest = PendingSeatSwapRequest(
                                        requestId = reqPacket.requestId,
                                        fromSeat = reqPacket.fromSeat,
                                        toSeat = reqPacket.toSeat,
                                        fromPlayerId = reqPacket.fromPlayerId,
                                        fromPlayerName = reqPacket.fromPlayerName,
                                    )
                                )
                            )
                        }
                    } else {
                        nearbyEndpointBySeat[reqPacket.toSeat]?.let { ep ->
                            nearbyBluetoothManager.sendJsonTo(ep, json)
                        }
                    }
                } else if (reqPacket.toSeat == curr.localSeat) {
                    _uiState.update {
                        it.copy(
                            privateRoom = it.privateRoom.copy(
                                pendingSwapRequest = PendingSeatSwapRequest(
                                    requestId = reqPacket.requestId,
                                    fromSeat = reqPacket.fromSeat,
                                    toSeat = reqPacket.toSeat,
                                    fromPlayerId = reqPacket.fromPlayerId,
                                    fromPlayerName = reqPacket.fromPlayerName,
                                )
                            )
                        )
                    }
                }
            }
            "QUICK_CHAT" -> {
                val qc = DakSyncCodec.decodeClientPacket(json) as? DakSyncCodec.ClientPacket.QuickChat ?: return
                val curr = _uiState.value
                if (curr.privateRoom.isHost) {
                    val expectedSeat = senderEndpointId?.let { ep ->
                        nearbyEndpointBySeat.entries.firstOrNull { it.value == ep }?.key
                    } ?: return
                    val verifiedSeat = expectedSeat
                    if (verifiedSeat != curr.localSeat) {
                        showSeatReaction(verifiedSeat, qc.text)
                    }
                    val forwardJson = DakSyncCodec.encodeClientPacket(
                        DakSyncCodec.ClientPacket.QuickChat(verifiedSeat, qc.text)
                    )
                    nearbyEndpointBySeat.values
                        .filter { it != senderEndpointId }
                        .forEach { ep -> nearbyBluetoothManager.sendJsonTo(ep, forwardJson) }
                } else if (qc.seat != curr.localSeat) {
                    showSeatReaction(qc.seat, qc.text)
                }
            }
            "SEAT_TOKEN" -> {
                val payload = DakSyncCodec.decodeSeatToken(json) ?: return
                if (payload.seat == _uiState.value.localSeat || _uiState.value.phase == GamePhase.TITLE) {
                    myBluetoothReclaimToken = payload.token
                    myBluetoothReclaimHostId = payload.hostId
                    prefsRepo.saveBluetoothReclaimSync(
                        payload.token,
                        nearbyHostName,
                        payload.hostId,
                    )
                }
            }
            "SEAT_RECLAIM_CHALLENGE" -> {
                // Two-phase reclaim (H3): present the token only when the
                // challenging hostId is the host that issued it. A
                // mismatch means a same-name spoof (or a different table):
                // keep the token, show an error and disconnect.
                val challenge = DakSyncCodec.decodeSeatReclaimChallenge(json) ?: return
                if (myBluetoothReclaimToken.isNullOrBlank()) {
                    prefsRepo.loadBluetoothReclaimSync()?.let { (token, _, hostId) ->
                        myBluetoothReclaimToken = token
                        myBluetoothReclaimHostId = hostId
                    }
                }
                val token = myBluetoothReclaimToken
                if (!token.isNullOrBlank() &&
                    myBluetoothReclaimHostId.isNotBlank() &&
                    challenge.hostId == myBluetoothReclaimHostId
                ) {
                    val curr = _uiState.value
                    val helloJson = DakSyncCodec.encodeClientPacket(
                        DakSyncCodec.ClientPacket.JoinHello(
                            localPlayerId,
                            curr.localPlayerName.ifBlank { "Friend" },
                            curr.localAvatarBase64,
                            reclaimToken = token,
                        ),
                    )
                    val targetEndpoint = senderEndpointId ?: nearbyHostEndpointId
                    if (targetEndpoint != null) {
                        nearbyBluetoothManager.sendJsonTo(targetEndpoint, helloJson)
                    } else {
                        nearbyBluetoothManager.broadcastJson(helloJson)
                    }
                } else {
                    nearbyHostEndpointId = null
                    awaitingNearbyReconnect = false
                    nearbyBluetoothManager.stopAll()
                    _uiState.update { curr ->
                        curr.copy(
                            privateRoom = curr.privateRoom.copy(
                                isConnected = false,
                                isBusy = false,
                                isNearbyScanning = false,
                                nearbyReconnectAvailable =
                                    curr.phase != GamePhase.TITLE &&
                                        curr.phase != GamePhase.MATCH_OVER,
                                statusMessage = null,
                                errorMessage = "This host could not be verified as your original table, so your seat was not reclaimed. Reconnect to the original host to rejoin.",
                            ),
                        )
                    }
                }
            }
            "JOIN_REJECTED" -> {
                val reason = DakSyncCodec.decodeJoinRejected(json) ?: "Join rejected by host"
                nearbyHostEndpointId = null
                _uiState.update { curr ->
                    curr.copy(
                        privateRoom = curr.privateRoom.copy(
                            isConnected = false,
                            isBusy = false,
                            // Mid-match a rejection (e.g. raced token
                            // rotation) must not remove the Reconnect
                            // option — retrying is the recovery path.
                            nearbyReconnectAvailable =
                                curr.phase != GamePhase.TITLE &&
                                    curr.phase != GamePhase.MATCH_OVER,
                            errorMessage = reason,
                        )
                    )
                }
            }
            "MATCH_DISMISSED" -> {
                val reason = DakSyncCodec.decodeMatchDismissed(json) ?: "A player left the match"
                handleMatchDismissed(reason)
            }
            else -> handleIncomingPacket(json, senderEndpointId = senderEndpointId)
        }
    }

    private fun scheduleClientCountdownTicks(state: DakUiState) {
        countdownTickJob?.cancel()
        val timer = state.turnTimer ?: return
        if (timer.seat != state.localSeat || state.isPaused) return
        if (state.phase !in setOf(GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY)) return
        val totalMs = if (timer.turnDeadlineEpochMs > 0L) {
            (timer.turnDeadlineEpochMs - System.currentTimeMillis()).coerceIn(1_000L, 20_000L)
        } else {
            (timer.totalSeconds.coerceIn(1, 20)) * 1000L
        }
        countdownTickJob = viewModelScope.launch {
            val preWait = (totalMs - 5_000L).coerceAtLeast(0L)
            if (preWait > 0L) delay(preWait)
            val ticks = ((totalMs - preWait) / 1_000L).toInt().coerceIn(1, 5)
            for (i in 0 until ticks) {
                val snap = _uiState.value
                if (snap.isPaused || snap.turnTimer?.turnKey != timer.turnKey) break
                sfx.playCountdownTick()
                delay(1_000L)
            }
        }
    }

    /**
     * Checkpoint-before-seat guard: in the lobby (TITLE) a guest whose
     * seat is not yet assigned must not apply host state as the default
     * SOUTH seat. The host rebroadcasts after seating (lobby sync /
     * roster), so dropping the early packet loses nothing. Mid-match
     * the seat is retained across reconnects and always applies.
     */
    private fun remoteStateSeatReady(): Boolean {
        val curr = _uiState.value
        if (curr.privateRoom.isHost) return true
        if (curr.phase != GamePhase.TITLE) return true
        return remoteSeatAssigned
    }

    // ---- Serial guest inbound queue / snapshot resync / stale watchdog ----

    private fun enqueueGuestInbound(event: GuestInbound, front: Boolean = false) {
        if (activeSessionChannel == null) return
        var overflowed = false
        synchronized(guestInboundLock) {
            if (guestInboundQueue.size >= 512) {
                // Bounded: drop the oldest queued event; the snapshot
                // resync below heals any state it carried.
                guestInboundQueue.removeFirstOrNull()
                overflowed = true
            }
            if (front) guestInboundQueue.addFirst(event)
            else guestInboundQueue.addLast(event)
            if (guestInboundDrainJob?.isActive != true) {
                // Launch under the lock so two enqueues can never
                // start two drains; the drain's first dequeue blocks
                // on this lock only until enqueue returns.
                guestInboundDrainJob =
                    viewModelScope.launch(bgCodecDispatcher) {
                        drainGuestInboundQueue()
                    }
            }
        }
        if (overflowed) requestSnapshotResync("inbound queue overflow")
    }

    private suspend fun drainGuestInboundQueue() {
        while (true) {
            val event = synchronized(guestInboundLock) {
                val next = guestInboundQueue.removeFirstOrNull()
                if (next == null) guestInboundDrainJob = null
                next
            } ?: return
            // Queued under a torn-down session: drop, never apply onto
            // Home/offline/the next room.
            if (activeSessionChannel == null) {
                clearGuestInboundQueue()
                return
            }
            paceGuestInbound(event)
            when (event) {
                is GuestInbound.Move ->
                    handleAuthorityMoveJsonNow(
                        event.seq, event.json, event.alreadyGated,
                    ).join()
                is GuestInbound.Checkpoint ->
                    handleRemotePublicStateNow(event.json).join()
                is GuestInbound.PrivateHand ->
                    handleRemotePrivateHandNow(event.json).join()
                is GuestInbound.Rejection ->
                    handleActionRejectedJsonNow(event.json)
            }
        }
    }

    private fun clearGuestInboundQueue() {
        synchronized(guestInboundLock) {
            guestInboundQueue.clear()
            guestInboundDrainJob?.cancel()
            guestInboundDrainJob = null
        }
        gapBufferedMoves.clear()
        pendingGuestAnimMoves.clear()
        pendingSnapshotStateSeq = 0L
    }

    /**
     * Animation pacing inside the serial queue: the next event applies
     * only after the current throw (450ms), trick sweep (900+380ms)
     * or trump reveal (620+360ms) finishes, so a checkpoint/private
     * hand can never overtake a queued play and clear the center
     * early. A round deal breaks through (it resets the table). The
     * wait is bounded: an animation whose job died (e.g. a checkpoint
     * carrying trickResolution with no local sweep job) is completed
     * locally and healed by a snapshot instead of freezing the queue.
     */
    private suspend fun paceGuestInbound(event: GuestInbound) {
        if (event is GuestInbound.Move) {
            val moveType = runCatching {
                JSONObject(event.json).optString("t")
            }.getOrDefault("")
            if (moveType == "RDEAL" || moveType == "SR") return
        }
        val paceStartElapsedMs = SystemClock.elapsedRealtime()
        while (true) {
            val curr = _uiState.value
            val nowElapsedMs = SystemClock.elapsedRealtime()
            val animating = curr.trickResolution != null ||
                curr.trump.isAnimatingReveal
            val throwPaceMs = paceDelayMs(450L)
            val throwPacing = curr.currentTrickPlays.isNotEmpty() &&
                lastGuestPlayAppliedAtMs > 0L &&
                nowElapsedMs - lastGuestPlayAppliedAtMs < throwPaceMs
            if (!animating && !throwPacing) return
            val waitedMs = nowElapsedMs - paceStartElapsedMs
            val animJobAlive = clientAnimJob?.isActive == true
            val boundMs = if (animJobAlive) 6_000L else 1_600L
            if (animating && waitedMs > boundMs) {
                healStuckGuestAnimation()
                requestSnapshotResync("stuck guest animation")
                return
            }
            if (!animating && throwPacing) {
                delay(throwPaceMs - (nowElapsedMs - lastGuestPlayAppliedAtMs))
                return
            }
            delay(50L)
        }
    }

    /** Completes a dead sweep/reveal locally; snapshot heals the rest. */
    private fun healStuckGuestAnimation() {
        clientAnimJob?.cancel()
        clientAnimJob = null
        _uiState.update { curr ->
            val swept = if (curr.trickResolution != null) {
                curr.copy(
                    centerTrickCards = emptyMap(),
                    currentTrickPlays = emptyList(),
                    leadSuit = null,
                    trickResolution = null,
                    isTrickResolving = false,
                    trickNumber = if (curr.trickNumber in 1..12) {
                        curr.trickNumber + 1
                    } else {
                        curr.trickNumber
                    },
                )
            } else {
                curr
            }
            if (swept.trump.isAnimatingReveal) {
                swept.copy(
                    trump = swept.trump.copy(
                        isAnimatingReveal = false,
                        revealStage = RevealStage.RETURNED,
                        cardInCenterSlot = false,
                    ),
                )
            } else {
                swept
            }
        }
    }

    /**
     * Guest -> host snapshot resync request (gap / stale / rejoin).
     * Rate-limited so a burst of gap moves asks once. Sent urgently
     * (not on the serial codec dispatcher) so a paced inbound queue
     * cannot delay the request that heals it.
     */
    private fun requestSnapshotResync(reason: String, force: Boolean = false) {
        val curr = _uiState.value
        if (!isRemoteClient()) return
        if (curr.phase == GamePhase.TITLE || curr.phase == GamePhase.MATCH_OVER) {
            return
        }
        val nowElapsedMs = SystemClock.elapsedRealtime()
        if (!force &&
            nowElapsedMs - lastResyncRequestElapsedMs <
            OnlineProtocol.RESYNC_MIN_INTERVAL_MS
        ) {
            return
        }
        lastResyncRequestElapsedMs = nowElapsedMs
        Log.w("DakVM", "snapshot resync requested: $reason")
        val packet = DakSyncCodec.ClientPacket.ResyncRequest(
            seat = curr.localSeat,
            lastAppliedMoveSeq = lastAppliedMoveSeq,
            lastAppliedStateSeq = lastAppliedStateSeq,
        )
        val room = curr.privateRoom
        viewModelScope.launch(Dispatchers.Default) {
            val json = DakSyncCodec.encodeClientPacket(
                packet = packet,
                sentServerTs = if (room.channel == PrivateChannel.ONLINE_ROOM) {
                    onlineRoomManager.currentServerTimeMs()
                } else {
                    0L
                },
                senderPlayerId = if (room.channel == PrivateChannel.ONLINE_ROOM) {
                    onlineId()
                } else {
                    localPlayerId
                },
            )
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                        onlineRoomManager.sendPacket(room.roomCode, json)
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY ->
                    nearbyBluetoothManager.broadcastJson(json)
            }
        }
        ensureGuestStaleWatchdog()
    }

    /**
     * Stale/no-update watchdog (guest, both channels): waiting on
     * another seat past the turn deadline, or with no host update for
     * [OnlineProtocol.GUEST_STALE_NO_UPDATE_MS], requests a snapshot
     * resync instead of freezing. Online host migration keeps its own
     * watchdog; Bluetooth endpoint stall still drops to the Reconnect
     * path in NearbyBluetoothManager.
     */
    private fun ensureGuestStaleWatchdog() {
        if (guestStaleWatchdogJob?.isActive == true) return
        guestStaleWatchdogJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                val curr = _uiState.value
                if (!isRemoteClient() ||
                    curr.phase == GamePhase.TITLE ||
                    curr.phase == GamePhase.MATCH_OVER
                ) {
                    continue
                }
                val nowElapsedMs = SystemClock.elapsedRealtime()
                val nowWallMs = System.currentTimeMillis()
                val waitingForHost = when (curr.phase) {
                    GamePhase.BIDDING, GamePhase.HIDE_TRUMP,
                    GamePhase.TRICK_PLAY ->
                        curr.activeTurnSeat != null &&
                            curr.activeTurnSeat != curr.localSeat
                    GamePhase.DEALING_WAVE_1, GamePhase.DEALING_WAVE_2,
                    GamePhase.DEALING_WAVE_3, GamePhase.ROUND_SUMMARY -> true
                    else -> false
                }
                val deadlinePassed =
                    (curr.turnDeadlineEpochMs > 0L &&
                        nowWallMs > curr.turnDeadlineEpochMs + 3_000L &&
                        curr.activeTurnSeat != curr.localSeat) ||
                        (curr.phase == GamePhase.ROUND_SUMMARY &&
                            curr.roundSummaryDeadlineMs > 0L &&
                            nowWallMs > curr.roundSummaryDeadlineMs + 3_000L)
                val snapshotHandStale = pendingSnapshotStateSeq > 0L &&
                    pendingSnapshotSinceElapsedMs > 0L &&
                    nowElapsedMs - pendingSnapshotSinceElapsedMs > 5_000L
                if (snapshotHandStale) {
                    pendingSnapshotStateSeq = 0L
                    requestSnapshotResync("snapshot private hand missing")
                } else if (
                    OnlineProtocol.isGuestSnapshotStale(
                        waitingForHost = waitingForHost,
                        lastHostActivityElapsedMs = lastHostActivityElapsedMs,
                        nowElapsedMs = nowElapsedMs,
                        deadlinePassed = deadlinePassed,
                    )
                ) {
                    requestSnapshotResync("stale guest table")
                }
            }
        }
    }

    /** Snapshot-rebuild invariant check; problems trigger one resync. */
    private fun validateSnapshotRebuild(state: DakUiState, ownHandSize: Int?) {
        val localSeat = state.localSeat
        val problems = OnlineProtocol.snapshotProblems(
            phaseName = state.phase.name,
            trickNumber = state.trickNumber,
            centerPlayCount = state.currentTrickPlays.size,
            centerSeatCount = state.currentTrickPlays.map { it.seat }.distinct().size,
            ownHandSize = ownHandSize,
            playedThisTrick = state.currentTrickPlays.any { it.seat == localSeat },
            isBidder = state.highestBidder == localSeat,
            trumpRevealed = state.trump.isRevealed,
            trumpSuitKnown = state.trump.suit != null,
            trumpCardKnown = state.trump.hiddenCard
                ?.takeIf { it.id != "hidden-masked" } != null &&
                state.trump.hiddenBy != localSeat,
            trumpHiddenUnreturned = state.trump.hiddenCard != null &&
                !state.trump.isRevealed,
            activeTurnSeatKnown = state.activeTurnSeat != null ||
                state.currentBidderSeat != null,
        )
        if (problems.isNotEmpty()) {
            Log.w("DakVM", "snapshot rebuild problems: $problems")
            requestSnapshotResync("snapshot invariants: ${problems.first()}")
        }
    }

    /**
     * Releases gap-buffered moves that are now contiguous, in strict
     * seq order, each animation-paced. Called after a move applies
     * and after a snapshot rebases the floor.
     */
    private suspend fun drainGapBufferedMoves() {
        if (gapDrainInProgress) return
        gapDrainInProgress = true
        try {
            while (true) {
                val contiguous =
                    gapBufferedMoves.drainContiguous(lastAppliedMoveSeq)
                if (contiguous.isEmpty()) return
                for ((seq, json) in contiguous) {
                    val event = GuestInbound.Move(seq, json)
                    paceGuestInbound(event)
                    handleAuthorityMoveJsonNow(seq, json).join()
                }
            }
        } finally {
            gapDrainInProgress = false
        }
    }

    private fun handleRemotePrivateHand(handJson: String) {
        enqueueGuestInbound(GuestInbound.PrivateHand(handJson))
    }

    private fun handleRemotePrivateHandNow(handJson: String): Job =
        viewModelScope.launch(Dispatchers.Default) {
            val (seat, rawCards) = DakSyncCodec.decodePrivateHand(handJson) ?: return@launch
            // Card-list cap: a hand is at most 13 distinct cards; a longer
            // or duplicated list is forged/corrupt and must not replace
            // the real hand (BT + online share this handler).
            if (rawCards.size > 13 || rawCards.distinctBy { it.id }.size != rawCards.size) {
                return@launch
            }
            val cards = rawCards
            val localSeat = _uiState.value.localSeat
            if (seat != localSeat) return@launch
            if (!remoteStateSeatReady()) return@launch
            // M12: drop a stale versioned hand (replayed on reconnect
            // after its card was already played). Legacy unversioned
            // hands (version 0) fall through to the round check.
            val handVersion = DakSyncCodec.extractPrivateHandVersion(handJson)
            val handRoundEarly = DakSyncCodec.extractPrivateHandRound(handJson)
            // Host restart rebase: a much lower hand version for the
            // current/next round is a restarted host seq, not a stale
            // replay — dropping it left rejoining guests handless.
            val handSeqRestart = OnlineProtocol.isPrivateHandSeqRestart(
                handVersion, lastAppliedPrivateHandVersion,
                handRoundEarly, _uiState.value.roundNumber,
            )
            if (handSeqRestart) lastAppliedPrivateHandVersion = 0L
            if (!OnlineProtocol.isPrivateHandVersionFresh(
                    handVersion,
                    lastAppliedPrivateHandVersion,
                )
            ) {
                return@launch
            }
            if (handVersion > 0L) lastAppliedPrivateHandVersion = handVersion
            // Drop a stale previous-round hand replayed on reconnect; a
            // hand for the current (or just-starting) round always applies.
            val handRound = DakSyncCodec.extractPrivateHandRound(handJson)
            val currentRound = _uiState.value.roundNumber
            if (handRound > 0 && currentRound > 0 && handRound < currentRound &&
                _uiState.value.phase != GamePhase.TITLE
            ) {
                return@launch
            }
            val sorted = DakRulesAndAi.sortHand(cards)
            lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
            hostOfflineSinceElapsedMs = 0L
            // Apply on Main in arrival order (see checkpoint note):
            // bg-thread application could overtake a queued move.
            withContext(Dispatchers.Main.immediate) {
                _uiState.update { curr ->
                    curr.copy(hands = curr.hands + (localSeat to sorted))
                }
                _pureState.update { currPure ->
                    currPure.copy(hands = currPure.hands + (localSeat.seatIndex to sorted))
                }
            }
            if (handVersion > 0L) {
                lastSnapshotHandVersionApplied =
                    maxOf(lastSnapshotHandVersionApplied, handVersion)
            }
            // Snapshot rebuild completes when its private hand lands:
            // validate own hand / center / trump masking as one table.
            if (pendingSnapshotStateSeq > 0L &&
                handVersion >= pendingSnapshotStateSeq
            ) {
                pendingSnapshotStateSeq = 0L
                validateSnapshotRebuild(_uiState.value, sorted.size)
            }
            ensureGuestStaleWatchdog()
        }

    private fun handleRemotePublicState(publicJson: String) {
        enqueueGuestInbound(GuestInbound.Checkpoint(publicJson))
    }

    private fun handleRemotePublicStateNow(publicJson: String): Job =
        viewModelScope.launch(Dispatchers.Default) {
            if (!remoteStateSeatReady()) return@launch
            lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
            hostOfflineSinceElapsedMs = 0L

            if (publicJson.length > 32_768) return@launch
            val incomingSeq = DakSyncCodec.extractStateSeq(publicJson)
            if (incomingSeq > OnlineProtocol.MAX_MOVE_SEQ) return@launch
            val incomingMoveSeq = DakSyncCodec.extractMoveSeq(publicJson)
            val hostClockMs = DakSyncCodec.extractHostClockMs(publicJson)
            if (hostClockMs > 0L) {
                hostClockOffsetMs = hostClockMs - System.currentTimeMillis()
            }

            val prevSnapshot = _uiState.value
            val parsedPhase = runCatching {
                GamePhase.valueOf(JSONObject(publicJson).getString("phase"))
            }.getOrNull()
            // Snapshot checkpoint (gap heal / reconnect rebuild) targeted
            // at this seat: it may rebase the move floor (below), unlike
            // an ordinary checkpoint which must never advance the gate
            // past an in-flight PLAY.
            val isSnapshotForMe = DakSyncCodec.isSnapshotCheckpointFor(
                publicJson, prevSnapshot.localSeat,
            )

            // If live move streaming is already equal to or ahead of this checkpoint AND it isn't a summary/match-over
            // transition, ignore redundant public-state re-application so local animations never stutter!
            // Host seq restart (new round/host restart): a round-start
            // checkpoint with a lower moveSeq is authoritative, not stale.
            // Accept it and rebase the guest seq gate instead of dropping
            // every following move (cards unclickable for everyone).
            val isSeqRestartCheckpoint = OnlineProtocol.isMoveSeqRestart(
                incomingMoveSeq,
                lastAppliedMoveSeq,
            ) && parsedPhase in setOf(
                GamePhase.DEALING_WAVE_1,
                GamePhase.BIDDING,
                GamePhase.HIDE_TRUMP,
                GamePhase.TRICK_PLAY,
            )
            // Seq-restart rebase for ALL gates: host restart lowers
            // stateSeq/hand version too; gating on them first dropped
            // every checkpoint/hand and froze rejoining guests forever.
            if (isSeqRestartCheckpoint) {
                lastAppliedStateSeq = 0L
                lastAppliedPrivateHandVersion = 0L
                gapBufferedMoves.clear()
            }
            if (incomingSeq > 0L && incomingSeq <= lastAppliedStateSeq) {
                // Duplicate checkpoint: dropped, but a snapshot duplicate
                // still rebases the move floor past gap-buffered moves
                // its state already includes.
                if (isSnapshotForMe && incomingMoveSeq > lastAppliedMoveSeq) {
                    lastAppliedMoveSeq = incomingMoveSeq
                    gapBufferedMoves.dropThrough(incomingMoveSeq)
                    drainGapBufferedMoves()
                }
                return@launch
            }
            if (incomingSeq > 0L) {
                lastAppliedStateSeq = incomingSeq
            }
            val isTrickPlayHealCheckpoint = parsedPhase == GamePhase.TRICK_PLAY &&
                prevSnapshot.phase in setOf(
                    GamePhase.HIDE_TRUMP,
                    GamePhase.DEALING_WAVE_2,
                    GamePhase.DEALING_WAVE_3,
                )
            if (incomingMoveSeq > 0L &&
                incomingMoveSeq <= lastAppliedMoveSeq &&
                !isSeqRestartCheckpoint &&
                !isSnapshotForMe &&
                !isTrickPlayHealCheckpoint &&
                parsedPhase !in setOf(GamePhase.ROUND_SUMMARY, GamePhase.MATCH_OVER) &&
                prevSnapshot.phase != GamePhase.TITLE
            ) {
                return@launch
            }
            if (!isSnapshotForMe && lastAppliedMoveSeq > 0L &&
                incomingMoveSeq > lastAppliedMoveSeq + 1L &&
                prevSnapshot.phase != GamePhase.TITLE
            ) {
                // Checkpoint is ahead of the move stream we applied:
                // moves were missed. The checkpoint heals public state
                // now; a targeted snapshot rebases the floor so the
                // next move is not gap-buffered.
                requestSnapshotResync("checkpoint ahead of move stream")
            }
            // A transitional checkpoint (HIDE_TRUMP / dealing waves) can
            // already carry the NEXT move's seq; advancing the move gate
            // from it would drop that Hide/Wave move when it arrives and
            // freeze the guest. Only settled phases advance the gate.
            val isTransitionalCheckpoint = parsedPhase in setOf(
                GamePhase.HIDE_TRUMP,
                GamePhase.DEALING_WAVE_2,
                GamePhase.DEALING_WAVE_3,
            )
            // Never advance the move gate from a checkpoint: if it
            // overtakes its PLAY (separate Firebase nodes), that PLAY
            // was dropped as stale and its throw never animated.
            if (isSeqRestartCheckpoint) {
                lastAppliedMoveSeq = incomingMoveSeq
            }

            pendingAckTimeoutJob?.cancel()
            optimisticRollbackState = null

            val localSeat = prevSnapshot.localSeat
            val hostSeat = prevSnapshot.privateRoom.hostSeat
            val channel = prevSnapshot.privateRoom.channel
            val measuredHostPing = when {
                // Bluetooth: NEVER derive ping from action->state-return.
                // That span includes the host's bot/animation delays, so
                // guests always looked slow while the host looked fine.
                // Bluetooth ping comes only from PING/PONG RTT
                // (onLatencyMeasured). Online keeps the ack-based sample.
                channel == PrivateChannel.ONLINE_ROOM && lastClientActionElapsedMs > 0L -> {
                    val rtt = (SystemClock.elapsedRealtime() - lastClientActionElapsedMs).toInt().coerceIn(20, 2500)
                    lastClientActionElapsedMs = 0L
                    rtt
                }
                channel == PrivateChannel.ONLINE_ROOM && hostClockMs > 0L -> {
                    val oneWay = (onlineRoomManager.currentServerTimeMs() - hostClockMs).coerceIn(15L, 2500L)
                    (oneWay * 2).toInt().coerceIn(25, 2500)
                }
                else -> null
            }

            var mergedSnapshot: DakUiState? = null
            // Apply on Main in arrival order: moves suspend on
            // Main.immediate, so a bg-thread checkpoint could overtake
            // a queued PLAY and clear the center before its animation
            // (cards vanished early online). Main queue is FIFO.
            withContext(Dispatchers.Main.immediate) {
            _uiState.update { curr ->
                val merged = DakSyncCodec.applySanitizedPublicState(
                    current = curr,
                    json = publicJson,
                    localSeat = localSeat,
                    clockOffsetMs = hostClockOffsetMs,
                )
                val nextPings = if (measuredHostPing != null && localSeat != hostSeat) {
                    merged.peerPingMs + (hostSeat to smoothPingMs(merged.peerPingMs[hostSeat], measuredHostPing))
                } else {
                    merged.peerPingMs
                }
                // A checkpoint must not stomp a running local animation:
                // host checkpoints can carry the already-swept/cleared
                // center (or post-reveal trump) while this guest is still
                // throwing/sweeping/flipping, making cards vanish early
                // and trump jump. Keep animation-owned fields until the
                // local animation job finishes and clears them itself.
                val throwInFlight = SystemClock.elapsedRealtime() - lastGuestPlayAppliedAtMs < 650L &&
                    curr.currentTrickPlays.isNotEmpty()
                val animPreserved = when {
                    curr.trickResolution != null || throwInFlight -> merged.copy(
                        centerTrickCards = curr.centerTrickCards,
                        currentTrickPlays = curr.currentTrickPlays,
                        trickResolution = curr.trickResolution,
                        isTrickResolving = curr.isTrickResolving,
                        trickNumber = curr.trickNumber,
                        leadSuit = curr.leadSuit,
                    )
                    curr.trump.isAnimatingReveal -> merged.copy(trump = curr.trump)
                    else -> merged
                }
                val finalized = animPreserved.copy(
                    matchMode = MatchMode.PRIVATE,
                    localSeat = localSeat,
                    isWaitingForHostAck = false,
                    pendingActionSeq = 0L,
                    peerPingMs = nextPings,
                )
                mergedSnapshot = finalized
                finalized
            }
            }

            val merged = mergedSnapshot ?: return@launch
            _pureState.value = syncPureStateFromUiState(merged, _pureState.value.deckQueue)
            if (merged.phase in setOf(
                    GamePhase.DEALING_WAVE_1,
                    GamePhase.BIDDING,
                    GamePhase.HIDE_TRUMP,
                    GamePhase.DEALING_WAVE_2,
                    GamePhase.DEALING_WAVE_3,
                    GamePhase.TRICK_PLAY,
                    GamePhase.ROUND_SUMMARY,
                )
            ) {
                ensureHostMigrationWatchdog()
            } else if (merged.phase == GamePhase.MATCH_OVER || merged.phase == GamePhase.TITLE) {
                hostWatchdogJob?.cancel()
            }

            if (merged.phase == GamePhase.DEALING_WAVE_1 && prevSnapshot.phase != GamePhase.DEALING_WAVE_1) {
                roundCardMemory.reset()
                if (merged.roundNumber == 1) {
                    hasRecordedCurrentMatchStats = false
                    lostTrumpTrickInCurrentMatch = false
                    // Guest rematch via checkpoint first: round numbers
                    // restart at 1, so the per-round stats gate must too,
                    // or round 1..N stats are silently skipped.
                    statsRecordedForRound = 0
                    if (merged.privateRoom.channel == PrivateChannel.ONLINE_ROOM && OnlineProtocol.isValidRoomCode(merged.privateRoom.roomCode)) {
                        prefsRepo.saveActiveOnlineSessionSync(
                            roomCode = merged.privateRoom.roomCode,
                            playerId = onlineId(),
                            seat = localSeat,
                            teamId = localSeat.team,
                            isHost = false,
                        )
                    }
                }
            }
            if (merged.phase == GamePhase.HIDE_TRUMP &&
                prevSnapshot.phase == GamePhase.BIDDING &&
                merged.highestBidder != null &&
                merged.highestBid != null
            ) {
            }
            if (merged.trump.isRevealed && !prevSnapshot.trump.isRevealed) {
                val revealer = merged.trump.revealedBy
                if (revealer != null) {
                    roundCardMemory.recordShowTrumpVoid(revealer, merged.leadSuit)
                }
            }
            val prevPlayedIds = prevSnapshot.currentTrickPlays.map { it.card.id }.toSet()
            merged.currentTrickPlays.forEachIndexed { idx, play ->
                if (play.card.id !in prevPlayedIds) {
                    if (idx == 0 && prevSnapshot.currentTrickPlays.isEmpty()) {
                    }
                    roundCardMemory.recordPlay(play.seat, play.card, merged.leadSuit)
                }
            }
            // A merge can jump over a completed trick: those plays only
            // exist in lastCompletedTrick. Record them too (recordPlay
            // dedupes by card id) so card counting stays complete.
            merged.lastCompletedTrick?.plays?.let { completedPlays ->
                val completedLeadSuit = completedPlays.firstOrNull()?.card?.suit
                completedPlays.forEach { play ->
                    roundCardMemory.recordPlay(play.seat, play.card, completedLeadSuit)
                }
            }
            if (merged.activeTurnSeat == localSeat &&
                prevSnapshot.activeTurnSeat != localSeat &&
                merged.phase in setOf(GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY)
            ) {
                sfx.hapticTurnOrReveal()
            }
            if (merged.trump.isRevealed && !prevSnapshot.trump.isRevealed) {
                sfx.playTrumpReveal()
                sfx.hapticTurnOrReveal()
            }
            if (merged.trickResolution != null && prevSnapshot.trickResolution == null) {
                sfx.playTrickWin()
                countdownTickJob?.cancel()
                viewModelScope.launch {
                    delay(900L)
                    if (_uiState.value.trickResolution != null) {
                        sfx.playTrickSweep()
                    }
                }
            }
            if (merged.turnTimer?.turnKey != prevSnapshot.turnTimer?.turnKey) {
                scheduleClientCountdownTicks(merged)
            }
            val enteredSummaryOrMatchOver =
                (merged.phase == GamePhase.ROUND_SUMMARY || merged.phase == GamePhase.MATCH_OVER) &&
                    prevSnapshot.phase !in setOf(GamePhase.ROUND_SUMMARY, GamePhase.MATCH_OVER)
            if (enteredSummaryOrMatchOver) {
                val lastHist = merged.roundHistory.lastOrNull()
                if (lastHist != null) {
                    val callingDelta = if (lastHist.callingTeam == TeamId.X) lastHist.deltaX else lastHist.deltaY
                }
                val myTeamTricks = prevSnapshot.roundTricksWon[localSeat.team]
                    ?.takeIf { it > 0 }
                    ?: merged.lastRoundScore?.let {
                        if (localSeat.team == it.callingTeam) it.callingTricks else it.oppositeTricks
                    }
                    ?: merged.roundTricksWon[localSeat.team]
                    ?: 0
                val scoreForStats = merged.lastRoundScore
                val callingTeamForStats = scoreForStats?.callingTeam
                    ?: lastHist?.callingTeam ?: localSeat.team
                recordRoundStatsOnce(
                    roundNumber = merged.roundNumber,
                    callingTeam = callingTeamForStats,
                    bid = scoreForStats?.bid ?: lastHist?.bid ?: 7,
                    callingTricks = scoreForStats?.callingTricks
                        ?: if (localSeat.team == callingTeamForStats) myTeamTricks else 13 - myTeamTricks,
                    oppositeTricks = scoreForStats?.oppositeTricks
                        ?: if (localSeat.team == callingTeamForStats) 13 - myTeamTricks else myTeamTricks,
                    localSeat = localSeat,
                    partnerName = resolvePartnerDisplayName(merged),
                )
            }
            if (merged.phase == GamePhase.MATCH_OVER && prevSnapshot.phase != GamePhase.MATCH_OVER) {
                val won = merged.matchWinnerTeam == localSeat.team
                if (won) sfx.playVictoryFanfare() else sfx.playDefeatTone()
                sfx.hapticTurnOrReveal()
                recordMatchStatsOnce(
                    didWin = won,
                    pointsEarned = merged.cumulativePoints[localSeat.team] ?: 0,
                    partnerName = resolvePartnerDisplayName(merged),
                )
                if (merged.privateRoom.channel == PrivateChannel.ONLINE_ROOM) {
                    prefsRepo.clearActiveOnlineSession()
                }
            }
            if (isSnapshotForMe) {
                // Snapshot rebuild: public state above (center trick,
                // turn, phase, scores, masked trump, absolute turn
                // deadline) plus the private hand that follows (or
                // already landed). Rebase the move floor to the
                // snapshot and release contiguous buffered moves.
                if (incomingMoveSeq > lastAppliedMoveSeq) {
                    lastAppliedMoveSeq = incomingMoveSeq
                }
                gapBufferedMoves.dropThrough(lastAppliedMoveSeq)
                if (lastSnapshotHandVersionApplied >= incomingSeq &&
                    incomingSeq > 0L
                ) {
                    pendingSnapshotStateSeq = 0L
                    validateSnapshotRebuild(
                        merged,
                        merged.hands[localSeat].orEmpty().size,
                    )
                } else {
                    pendingSnapshotStateSeq = incomingSeq
                    pendingSnapshotSinceElapsedMs =
                        SystemClock.elapsedRealtime()
                    validateSnapshotRebuild(merged, ownHandSize = null)
                }
                drainGapBufferedMoves()
            }
            ensureGuestStaleWatchdog()
        }

    /**
     * Upgrade #5 + Pure Deterministic Engine Sync:
     * Decodes compact `< 60B` `EngineAction` wire packets (`SR`, `BID`, `PASS`, `TRUMP`, `SHOW`, `PLAY`, `COL`),
     * feeds them directly into `DakPureEngine.reduce(...)`, and triggers animations/SFX from `DomainEvent`s.
     */
    private fun handleAuthorityMoveJson(keySeq: Long, moveJson: String) {
        enqueueGuestInbound(GuestInbound.Move(keySeq, moveJson))
    }

    private fun handleAuthorityMoveJsonNow(
        keySeq: Long,
        moveJson: String,
        alreadyGated: Boolean = false,
    ): Job = viewModelScope.launch(Dispatchers.Default) {
            if (isActiveMultiplayerHost()) return@launch
            if (!remoteStateSeatReady()) return@launch
            if (moveJson.length > OnlineProtocol.MAX_PACKET_BYTES) return@launch
            val moveObj = runCatching { JSONObject(moveJson) }.getOrNull()
            val moveType = moveObj?.optString("t").orEmpty()
            val packetSeq = moveObj?.optLong("seq", 0L) ?: 0L
            val effectiveSeq = if (packetSeq > 0L) packetSeq else keySeq
            val isRoundDeal = moveType == "RDEAL" || moveType == "SR"

            // Serial seq gate (item 1): duplicates drop, gaps buffer +
            // snapshot resync (never applied out of order, never a
            // silent freeze), only a round deal rebases a restarted
            // host sequence.
            if (!alreadyGated) {
                when (
                    OnlineProtocol.classifyMoveSeq(
                        seq = effectiveSeq,
                        lastAppliedSeq = lastAppliedMoveSeq,
                        isRoundDeal = isRoundDeal,
                    )
                ) {
                    OnlineProtocol.MoveSeqDecision.DUPLICATE -> return@launch
                    OnlineProtocol.MoveSeqDecision.INVALID -> {
                        requestSnapshotResync("invalid move seq $effectiveSeq")
                        return@launch
                    }
                    OnlineProtocol.MoveSeqDecision.GAP -> {
                        gapBufferedMoves.offer(effectiveSeq, moveJson)
                        lastHostActivityElapsedMs =
                            SystemClock.elapsedRealtime()
                        requestSnapshotResync(
                            "move seq gap: expected " +
                                "${lastAppliedMoveSeq + 1L}, got $effectiveSeq",
                        )
                        return@launch
                    }
                    OnlineProtocol.MoveSeqDecision.RESTART -> {
                        // Host restarted its move seq: rebase instead of
                        // dropping the deal and the whole round.
                        lastAppliedMoveSeq = 0L
                        lastAppliedStateSeq = 0L
                        lastAppliedPrivateHandVersion = 0L
                        gapBufferedMoves.clear()
                    }
                    OnlineProtocol.MoveSeqDecision.APPLY -> {
                        if (lastAppliedMoveSeq <= 0L && effectiveSeq > 1L &&
                            _uiState.value.phase != GamePhase.TITLE
                        ) {
                            // First-seen baseline mid-stream: apply, and
                            // let the snapshot heal anything before it.
                            requestSnapshotResync("move baseline $effectiveSeq")
                        }
                    }
                }
            }

            // Authority packets first where the two codecs overlap: a
            // redacted SHOW carries the revealed card in "c", and decoding
            // it as an EngineAction RevealTrump silently dropped the card
            // (the guest has no seed/hidden card to derive it from).
            // RDEAL/HIDE/W23/HOST_MIG exist only as authority moves.
            // BID/PASS/PLAY/COL keep the engine path (pure-state sync).
            val isAuthorityPacket = moveType in setOf("RDEAL", "HIDE", "W23", "HOST_MIG") ||
                (moveType == "SHOW" && !moveObj?.optString("c").isNullOrBlank())
            val decodedEngine = if (isAuthorityPacket) {
                null
            } else {
                DakSyncCodec.decodeEngineAction(moveJson)
            }
            if (decodedEngine != null) {
                val (_, engineAction) = decodedEngine
                lastAppliedMoveSeq = maxOf(lastAppliedMoveSeq, effectiveSeq)
                lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
                hostOfflineSinceElapsedMs = 0L

                withContext(Dispatchers.Main.immediate) {
                    applyRemoteEngineActionLive(engineAction)
                }
                drainGapBufferedMoves()
                ensureGuestStaleWatchdog()
                return@launch
            }

            val move = DakSyncCodec.decodeAuthorityMove(moveJson)
            if (move == null) {
                requestSnapshotResync("undecodable move $moveType")
                return@launch
            }
            lastAppliedMoveSeq = maxOf(lastAppliedMoveSeq, effectiveSeq)
            lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
            hostOfflineSinceElapsedMs = 0L

            withContext(Dispatchers.Main.immediate) {
                applyAuthorityMoveLive(move)
            }
            drainGapBufferedMoves()
            ensureGuestStaleWatchdog()
        }

    private fun buildClientTurnTimer(seat: SeatId?, phase: GamePhase, tag: String): ActiveTurnTimer? {
        if (seat == null || phase !in setOf(GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY)) return null
        val now = System.currentTimeMillis()
        return ActiveTurnTimer(
            seat = seat,
            totalSeconds = 20,
            turnKey = "mv-${phase.name}-$seat-$tag-$now",
            turnStartTimestamp = now,
            turnDeadlineEpochMs = now + 20_000L,
        )
    }

    private fun drainPendingGuestAnimMoves() {
        // Legacy animation queue now feeds the single serial inbound
        // queue (front, already seq-gated) so no later checkpoint or
        // private hand can overtake a deferred play/reveal. Pacing is
        // enforced by paceGuestInbound in the drain.
        if (pendingGuestAnimMoves.isEmpty()) return
        val deferred = pendingGuestAnimMoves.toList()
        pendingGuestAnimMoves.clear()
        deferred.asReversed().forEach { move ->
            enqueueGuestInbound(
                GuestInbound.Move(
                    seq = move.seq,
                    json = DakSyncCodec.encodeAuthorityMove(move),
                    alreadyGated = true,
                ),
                front = true,
            )
        }
    }

    private fun applyAuthorityMoveLive(move: DakSyncCodec.AuthorityMove) {
        // Never let a remote play/reveal stomp a running local animation:
        // the host finished its 900+380ms sweep earlier than this guest
        // (network lag), so the next lead can arrive mid-sweep here.
        val animCurr = _uiState.value
        if ((move is DakSyncCodec.AuthorityMove.PlayCard ||
                move is DakSyncCodec.AuthorityMove.ShowTrump) &&
            (animCurr.trickResolution != null || animCurr.trump.isAnimatingReveal ||
                (animCurr.currentTrickPlays.isNotEmpty() &&
                    SystemClock.elapsedRealtime() - lastGuestPlayAppliedAtMs < 450L))
        ) {
            // Requeue at the front of the serial inbound queue: it
            // applies after the animation, before anything that
            // arrived after it.
            enqueueGuestInbound(
                GuestInbound.Move(
                    seq = move.seq,
                    json = DakSyncCodec.encodeAuthorityMove(move),
                    alreadyGated = true,
                ),
                front = true,
            )
            return
        }
        if (move is DakSyncCodec.AuthorityMove.PlayCard ||
            move is DakSyncCodec.AuthorityMove.ShowTrump
        ) {
            lastGuestPlayAppliedAtMs = SystemClock.elapsedRealtime()
        }
        pendingAckTimeoutJob?.cancel()
        optimisticRollbackState = null

        when (move) {
            is DakSyncCodec.AuthorityMove.RoundDeal -> {
                clientAnimJob?.cancel()
                pendingGuestAnimMoves.clear()
                val dealer = SeatId.fromIndex(move.dealerIndex)
                val hostSeat = SeatId.fromIndex(move.hostSeatIndex)
                val order = DakRulesAndAi.getOrderStartingRightOf(dealer)
                val mySeat = _uiState.value.localSeat
                val remoteHumans = move.remoteHumanIndices.map { SeatId.fromIndex(it) }.toSet()
                val names = SeatId.entries.associateWith { s ->
                    move.playerNamesBySeatIndex[s.seatIndex]?.takeIf { it.isNotBlank() }
                        ?: _uiState.value.playerNames[s]
                        ?: "Bot"
                }
                val wave1BySeat = move.wave1BySeatIndex.mapKeys { SeatId.fromIndex(it.key) }

                roundCardMemory.reset()
                if (!move.keepHistory) {
                    hasRecordedCurrentMatchStats = false
                    lostTrumpTrickInCurrentMatch = false
                    statsRecordedForRound = 0
                }
                val roomCode = _uiState.value.privateRoom.roomCode
                if (move.round == 1 && _uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM && OnlineProtocol.isValidRoomCode(roomCode)) {
                    prefsRepo.saveActiveOnlineSessionSync(
                        roomCode = roomCode,
                        playerId = onlineId(),
                        seat = mySeat,
                        teamId = mySeat.team,
                        isHost = false,
                    )
                }

                val redactedDeal = wave1BySeat.values.all { it.isEmpty() }
                _uiState.update { curr ->
                    curr.copy(
                        phase = GamePhase.DEALING_WAVE_1,
                        matchMode = MatchMode.PRIVATE,
                        roundNumber = move.round,
                        dealerSeat = dealer,
                        matchTargetScore = if (move.targetScore > 0) {
                            normalizeMatchTargetScore(move.targetScore)
                        } else {
                            curr.matchTargetScore
                        },
                        playerNames = names,
                        teamNames = mapOf(TeamId.X to move.teamXName, TeamId.Y to move.teamYName),
                        // Redacted deal (online + Bluetooth, H2): our own
                        // hand arrives via the private unicast and may
                        // already be here — never wipe it. Other seats'
                        // cards are never sent (P0-1).
                        hands = SeatId.entries.associateWith { seat ->
                            if (redactedDeal && seat == mySeat) {
                                curr.hands[seat].orEmpty()
                            } else {
                                emptyList()
                            }
                        },
                        remainingDeckCount = 52,
                        dealFlights = emptyList(),
                        biddingOrder = order,
                        currentBidderIndex = 0,
                        currentBidderSeat = null,
                        bids = emptyMap(),
                        highestBid = null,
                        highestBidder = null,
                        activeTurnSeat = null,
                        selectedCardId = null,
                        trump = TrumpState(),
                        trickNumber = 0,
                        leadSuit = null,
                        centerTrickCards = emptyMap(),
                        currentTrickPlays = emptyList(),
                        lastCompletedTrick = null,
                        trickResolution = null,
                        isTrickResolving = false,
                        isWaitingForHostAck = false,
                        pendingActionSeq = 0L,
                        // An offline pause must never freeze an online match:
                        // isHuman*Turn requires !isPaused.
                        isPaused = false,
                        roundSummaryDeadlineMs = 0L,
                        roundTricksWon = mapOf(TeamId.X to 0, TeamId.Y to 0),
                        cumulativePoints = if (move.keepHistory) curr.cumulativePoints else mapOf(TeamId.X to 0, TeamId.Y to 0),
                        roundHistory = if (move.keepHistory) curr.roundHistory else emptyList(),
                        lastRoundScore = null,
                        matchWinnerTeam = null,
                        rematchRequestedBySeats = emptySet(),
                        remoteHumanSeats = remoteHumans,
                        turnTimer = null,
                        turnStartTimestamp = 0L,
                        turnDeadlineEpochMs = 0L,
                        privateRoom = curr.privateRoom.copy(hostSeat = hostSeat),
                    )
                }
                ensureHostMigrationWatchdog()

                val seqAtDealAnimStart = lastAppliedMoveSeq
                clientAnimJob = viewModelScope.launch {
                    order.forEachIndexed { seatIdx, seat ->
                        val packet = wave1BySeat[seat].orEmpty()
                        if (packet.isNotEmpty() || redactedDeal) {
                            val flight = DealFlight(
                                id = "cdeal-${System.nanoTime()}-${seat.name}-5",
                                toSeat = seat,
                                spinDeg = if (seatIdx % 2 == 0) 18f else -18f,
                            )
                            sfx.playCardDeal()
                            _uiState.update { s ->
                                val nextHand = s.hands[seat].orEmpty() + packet
                                s.copy(
                                    hands = s.hands + (seat to if (seat == mySeat) DakRulesAndAi.sortHand(nextHand) else nextHand),
                                    remainingDeckCount = (s.remainingDeckCount - 5).coerceAtLeast(32),
                                    dealFlights = (s.dealFlights + flight).takeLast(6),
                                )
                            }
                            delay(112L)
                        }
                    }
                    if (redactedDeal) {
                        // Wait for our private wave-1 hand before bidding
                        // starts (bounded: the public checkpoint/private
                        // listener will still heal a late delivery).
                        var waitedMs = 0L
                        while (_uiState.value.hands[mySeat].orEmpty().size < 5 && waitedMs < 4_000L) {
                            delay(100L)
                            waitedMs += 100L
                        }
                    }
                    delay(220L)
                    if (lastAppliedMoveSeq != seqAtDealAnimStart) {
                        // Newer moves already advanced bidding while the
                        // deal animation waited; never rewind the turn.
                        _uiState.update { it.copy(dealFlights = emptyList()) }
                        return@launch
                    }
                    val firstBidder = dealer.nextRightSeat()
                    val timer = buildClientTurnTimer(firstBidder, GamePhase.BIDDING, "r${move.round}i0")
                    _uiState.update {
                        it.copy(
                            phase = GamePhase.BIDDING,
                            currentBidderIndex = 0,
                            currentBidderSeat = firstBidder,
                            activeTurnSeat = firstBidder,
                            dealFlights = emptyList(),
                            turnTimer = timer,
                            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                            turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                        )
                    }
                    if (firstBidder == mySeat) sfx.hapticTurnOrReveal()
                    scheduleClientCountdownTicks(_uiState.value)
                }
            }

            is DakSyncCodec.AuthorityMove.Bid -> {
                val seat = SeatId.fromIndex(move.seatIndex)
                val curr = _uiState.value
                val orderIdx = curr.biddingOrder.indexOf(seat)
                val nextIdx = if (orderIdx >= 0) (orderIdx + 1).coerceAtMost(4)
                    else (curr.currentBidderIndex + 1).coerceAtMost(4)
                val isAuto = curr.bids[seat]?.isAutoSeven == true ||
                    ((seat == curr.dealerSeat || orderIdx == 3) &&
                        curr.highestBid == null && move.bid == 7)
                val entry = BidEntry(seat = seat, action = BidActionType.BID, amount = move.bid, isAutoSeven = isAuto)
                sfx.playBidPop()
                if (nextIdx >= 4) {
                    val timer = buildClientTurnTimer(seat, GamePhase.HIDE_TRUMP, "r${curr.roundNumber}")
                    _uiState.update { prev ->
                        prev.copy(
                            bids = prev.bids + (seat to entry),
                            highestBid = move.bid,
                            highestBidder = seat,
                            currentBidderIndex = 4,
                            currentBidderSeat = null,
                            phase = GamePhase.HIDE_TRUMP,
                            activeTurnSeat = seat,
                            isWaitingForHostAck = false,
                            pendingActionSeq = 0L,
                            turnTimer = timer,
                            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                            turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                        )
                    }
                    if (seat == curr.localSeat) sfx.hapticTurnOrReveal()
                    scheduleClientCountdownTicks(_uiState.value)
                } else {
                    val nextSeat = seat.nextRightSeat()
                    val timer = buildClientTurnTimer(nextSeat, GamePhase.BIDDING, "r${curr.roundNumber}i$nextIdx")
                    _uiState.update { prev ->
                        prev.copy(
                            bids = prev.bids + (seat to entry),
                            highestBid = move.bid,
                            highestBidder = seat,
                            currentBidderIndex = nextIdx,
                            currentBidderSeat = nextSeat,
                            activeTurnSeat = nextSeat,
                            isWaitingForHostAck = false,
                            pendingActionSeq = 0L,
                            turnTimer = timer,
                            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                            turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                        )
                    }
                    if (nextSeat == curr.localSeat) sfx.hapticTurnOrReveal()
                    scheduleClientCountdownTicks(_uiState.value)
                }
            }

            is DakSyncCodec.AuthorityMove.Pass -> {
                val seat = SeatId.fromIndex(move.seatIndex)
                val curr = _uiState.value
                val orderIdx = curr.biddingOrder.indexOf(seat)
                val nextIdx = if (orderIdx >= 0) (orderIdx + 1).coerceAtMost(4)
                    else (curr.currentBidderIndex + 1).coerceAtMost(4)
                val entry = BidEntry(seat = seat, action = BidActionType.PASS, amount = null)
                sfx.playBidPop()
                if (nextIdx >= 4) {
                    val winnerSeat = curr.highestBidder ?: curr.dealerSeat
                    val finalBid = curr.highestBid ?: 7
                    val timer = buildClientTurnTimer(winnerSeat, GamePhase.HIDE_TRUMP, "r${curr.roundNumber}")
                    _uiState.update { prev ->
                        prev.copy(
                            bids = prev.bids + (seat to entry),
                            highestBid = finalBid,
                            highestBidder = winnerSeat,
                            currentBidderIndex = 4,
                            currentBidderSeat = null,
                            phase = GamePhase.HIDE_TRUMP,
                            activeTurnSeat = winnerSeat,
                            isWaitingForHostAck = false,
                            pendingActionSeq = 0L,
                            turnTimer = timer,
                            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                            turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                        )
                    }
                    if (winnerSeat == curr.localSeat) sfx.hapticTurnOrReveal()
                    scheduleClientCountdownTicks(_uiState.value)
                } else {
                    val nextSeat = seat.nextRightSeat()
                    val timer = buildClientTurnTimer(nextSeat, GamePhase.BIDDING, "r${curr.roundNumber}i$nextIdx")
                    _uiState.update { prev ->
                        prev.copy(
                            bids = prev.bids + (seat to entry),
                            currentBidderIndex = nextIdx,
                            currentBidderSeat = nextSeat,
                            activeTurnSeat = nextSeat,
                            isWaitingForHostAck = false,
                            pendingActionSeq = 0L,
                            turnTimer = timer,
                            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                            turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                        )
                    }
                    if (nextSeat == curr.localSeat) sfx.hapticTurnOrReveal()
                    scheduleClientCountdownTicks(_uiState.value)
                }
            }

            is DakSyncCodec.AuthorityMove.HideTrump -> {
                val seat = SeatId.fromIndex(move.seatIndex)
                val curr = _uiState.value
                sfx.playTrumpHide()
                val alreadySet = seat == curr.localSeat && curr.trump.hiddenCard != null && curr.trump.hiddenCard.id != "hidden-masked"
                _uiState.update { prev ->
                    val nextHands = if (alreadySet || prev.hands[seat].orEmpty().size <= 4) {
                        prev.hands
                    } else {
                        prev.hands + (seat to prev.hands[seat].orEmpty().dropLast(1))
                    }
                    val nextTrump = if (alreadySet) {
                        prev.trump
                    } else {
                        TrumpState(
                            hiddenCard = Card("hidden-masked", Suit.SPADES, 2),
                            hiddenBy = seat,
                            isRevealed = false,
                            revealedBy = null,
                            revealStage = RevealStage.HIDDEN,
                            isAnimatingReveal = false,
                            cardInCenterSlot = true,
                            suit = null,
                        )
                    }
                    prev.copy(
                        hands = nextHands,
                        trump = nextTrump,
                        selectedCardId = null,
                        activeTurnSeat = null,
                        turnTimer = null,
                        turnDeadlineEpochMs = 0L,
                        isWaitingForHostAck = false,
                        pendingActionSeq = 0L,
                    )
                }
            }

            is DakSyncCodec.AuthorityMove.Wave23Deal -> {
                clientAnimJob?.cancel()
                val mySeat = _uiState.value.localSeat
                val dealerSeat = _uiState.value.dealerSeat
                val dealOrder = DakRulesAndAi.getOrderStartingRightOf(dealerSeat)
                val queue = move.cards32.toMutableList()
                val redactedDeal = queue.isEmpty()
                val seqAtWaveAnimStart = lastAppliedMoveSeq
                clientAnimJob = viewModelScope.launch {
                    delay(320L)
                    _uiState.update { it.copy(phase = GamePhase.DEALING_WAVE_2) }
                    animateWavePacketsOnClient(dealOrder, queue, mySeat, cardsPerSeat = 4)
                    delay(140L)
                    _uiState.update { it.copy(phase = GamePhase.DEALING_WAVE_3) }
                    animateWavePacketsOnClient(dealOrder, queue, mySeat, cardsPerSeat = 4)
                    if (redactedDeal) {
                        // Our full hand (12 as bidder, 13 otherwise) arrives
                        // via the private unicast; don't start trick play short.
                        val expected = if (mySeat == _uiState.value.highestBidder) 12 else 13
                        var waitedMs = 0L
                        while (_uiState.value.hands[mySeat].orEmpty().size < expected &&
                            waitedMs < 4_000L
                        ) {
                            delay(100L)
                            waitedMs += 100L
                        }
                    }
                    if (lastAppliedMoveSeq != seqAtWaveAnimStart) {
                        // Play moves already advanced the turn while the
                        // wave animation waited; never rewind to firstLeader.
                        _uiState.update { it.copy(dealFlights = emptyList()) }
                        return@launch
                    }
                    val bidder = _uiState.value.highestBidder ?: dealerSeat
                    val firstLeader = bidder.nextRightSeat()
                    val timer = buildClientTurnTimer(firstLeader, GamePhase.TRICK_PLAY, "t1")
                    _uiState.update {
                        it.copy(
                            phase = GamePhase.TRICK_PLAY,
                            trickNumber = 1,
                            leadSuit = null,
                            centerTrickCards = emptyMap(),
                            currentTrickPlays = emptyList(),
                            isTrickResolving = false,
                            isWaitingForHostAck = false,
                            pendingActionSeq = 0L,
                            activeTurnSeat = firstLeader,
                            dealFlights = emptyList(),
                            turnTimer = timer,
                            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                            turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                        )
                    }
                    if (firstLeader == mySeat) sfx.hapticTurnOrReveal()
                    scheduleClientCountdownTicks(_uiState.value)
                }
            }

            is DakSyncCodec.AuthorityMove.ShowTrump -> {
                clientAnimJob?.cancel()
                val revealer = SeatId.fromIndex(move.seatIndex)
                val revealedCard = DakSyncCodec.decodeShortCardCode(move.hiddenCardCode) ?: return
                val curr = _uiState.value
                val bidderSeat = curr.trump.hiddenBy ?: curr.highestBidder ?: curr.dealerSeat
                val isTrick13AutoReveal = curr.trickNumber == 13 && curr.leadSuit == null
                if (!isTrick13AutoReveal) {
                    roundCardMemory.recordShowTrumpVoid(revealer, curr.leadSuit)
                }
                sfx.playTrumpReveal()
                sfx.hapticTurnOrReveal()
                countdownTickJob?.cancel()

                _uiState.update { prev ->
                    prev.copy(
                        selectedCardId = null,
                        isWaitingForHostAck = false,
                        pendingActionSeq = 0L,
                        trump = prev.trump.copy(
                            hiddenCard = revealedCard,
                            suit = revealedCard.suit,
                            isRevealed = true,
                            revealedBy = revealer,
                            mustPlayRevealerSeat = if (isTrick13AutoReveal) null else revealer,
                            revealStage = RevealStage.FLIPPING,
                            isAnimatingReveal = true,
                            cardInCenterSlot = true,
                        ),
                        turnTimer = null,
                        turnStartTimestamp = 0L,
                        turnDeadlineEpochMs = 0L,
                    )
                }

                clientAnimJob = viewModelScope.launch {
                    delay(620L)
                    sfx.playCardDeal()
                    _uiState.update { prev ->
                        prev.copy(trump = prev.trump.copy(revealStage = RevealStage.GLIDING_BACK))
                    }
                    delay(360L)
                    _uiState.update { prev ->
                        val bidderHand = prev.hands[bidderSeat].orEmpty()
                        val alreadyIn = bidderHand.any { it.id == revealedCard.id }
                        val nextBidderHand = if (alreadyIn) bidderHand else {
                            if (bidderSeat == prev.localSeat) DakRulesAndAi.sortHand(bidderHand + revealedCard)
                            else bidderHand + revealedCard
                        }
                        val nextTurnSeat = prev.activeTurnSeat ?: revealer
                        val timer = buildClientTurnTimer(nextTurnSeat, GamePhase.TRICK_PLAY, "afterShow${prev.trickNumber}")
                        prev.copy(
                            hands = prev.hands + (bidderSeat to nextBidderHand),
                            selectedCardId = null,
                            trump = prev.trump.copy(
                                revealStage = RevealStage.RETURNED,
                                isAnimatingReveal = false,
                                cardInCenterSlot = false,
                            ),
                            turnTimer = timer,
                            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                            turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                        )
                    }
                    scheduleClientCountdownTicks(_uiState.value)
                    drainPendingGuestAnimMoves()
                }
            }

            is DakSyncCodec.AuthorityMove.PlayCard -> {
                val seat = SeatId.fromIndex(move.seatIndex)
                val card = DakSyncCodec.decodeShortCardCode(move.cardCode) ?: return
                val curr = _uiState.value
                val alreadyOptimistic = seat == curr.localSeat && curr.centerTrickCards[seat.seatIndex]?.id == card.id
                if (!alreadyOptimistic) {
                    sfx.playCardTap()
                }
                countdownTickJob?.cancel()

                if (curr.currentTrickPlays.isEmpty() || (alreadyOptimistic && curr.currentTrickPlays.size == 1)) {
                    val wasMaster = roundCardMemory.snapshot().isMasterCard(card, curr.hands[seat].orEmpty())
                }
                roundCardMemory.recordPlay(seat, card, curr.leadSuit)

                val nextCenterCards = if (alreadyOptimistic) curr.centerTrickCards else curr.centerTrickCards + (seat.seatIndex to card)
                val nextPlays = if (alreadyOptimistic) curr.currentTrickPlays else curr.currentTrickPlays.filterNot { it.seat == seat } + TrickPlay(seat, card)
                val nextLeadSuit = curr.leadSuit ?: card.suit
                val updatedHand = if (alreadyOptimistic) {
                    curr.hands[seat].orEmpty()
                } else {
                    val existing = curr.hands[seat].orEmpty()
                    if (existing.any { it.id == card.id }) existing.filterNot { it.id == card.id }
                    else existing.dropLast(1)
                }

                if (nextCenterCards.size < 4) {
                    val nextSeat = seat.nextRightSeat()
                    val timer = buildClientTurnTimer(nextSeat, GamePhase.TRICK_PLAY, "t${curr.trickNumber}p${nextCenterCards.size}")
                    _uiState.update { prev ->
                        prev.copy(
                            hands = prev.hands + (seat to updatedHand),
                            leadSuit = nextLeadSuit,
                            centerTrickCards = nextCenterCards,
                            currentTrickPlays = nextPlays,
                            activeTurnSeat = nextSeat,
                            selectedCardId = null,
                            isWaitingForHostAck = false,
                            pendingActionSeq = 0L,
                            trump = prev.trump.copy(mustPlayRevealerSeat = null),
                            turnTimer = timer,
                            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                            turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                        )
                    }
                    if (nextSeat == curr.localSeat) sfx.hapticTurnOrReveal()
                    scheduleClientCountdownTicks(_uiState.value)
                } else {
                    val activeTrumpSuit = if (curr.trump.isRevealed) (curr.trump.suit ?: curr.trump.hiddenCard?.suit) else null
                    val winnerPlay = DakRulesAndAi.determineTrickWinner(nextPlays, activeTrumpSuit) ?: nextPlays.first()
                    val winningTeam = winnerPlay.seat.team
                    sfx.playTrickWin()

                    _uiState.update { prev ->
                        val newTricksWon = prev.roundTricksWon +
                            (winningTeam to ((prev.roundTricksWon[winningTeam] ?: 0) + 1))
                        prev.copy(
                            hands = prev.hands + (seat to updatedHand),
                            leadSuit = nextLeadSuit,
                            centerTrickCards = nextCenterCards,
                            currentTrickPlays = nextPlays,
                            activeTurnSeat = null,
                            selectedCardId = null,
                            isWaitingForHostAck = false,
                            pendingActionSeq = 0L,
                            turnTimer = null,
                            turnStartTimestamp = 0L,
                            turnDeadlineEpochMs = 0L,
                            isTrickResolving = true,
                            roundTricksWon = newTricksWon,
                            trump = prev.trump.copy(mustPlayRevealerSeat = null),
                            trickResolution = TrickResolution(
                                winnerSeat = winnerPlay.seat,
                                winningTeam = winningTeam,
                                winningCardId = winnerPlay.card.id,
                                sweeping = false,
                            ),
                        )
                    }

                    clientAnimJob?.cancel()
                    clientAnimJob = viewModelScope.launch {
                        delay(900L)
                        sfx.playTrickSweep()
                        _uiState.update { prev ->
                            prev.copy(trickResolution = prev.trickResolution?.copy(sweeping = true))
                        }
                        delay(380L)
                        val snap = _uiState.value
                        val completed = LastCompletedTrick(
                            trickNumber = snap.trickNumber,
                            plays = nextPlays,
                            winnerSeat = winnerPlay.seat,
                            winningTeam = winningTeam,
                        )
                        val revealedTrumpSuit = snap.trump.suit
                        if (snap.trump.isRevealed &&
                            revealedTrumpSuit != null &&
                            winningTeam != snap.localSeat.team &&
                            nextPlays.any { it.card.suit == revealedTrumpSuit }
                        ) {
                            lostTrumpTrickInCurrentMatch = true
                        }
                        if (snap.trickNumber < 13) {
                            val nextTrick = snap.trickNumber + 1
                            val nextTurn = if (nextTrick == 13 && !snap.trump.isRevealed) null else winnerPlay.seat
                            val timer = buildClientTurnTimer(nextTurn, GamePhase.TRICK_PLAY, "t$nextTrick")
                            _uiState.update { prev ->
                                prev.copy(
                                    centerTrickCards = emptyMap(),
                                    currentTrickPlays = emptyList(),
                                    leadSuit = null,
                                    lastCompletedTrick = completed,
                                    trickResolution = null,
                                    trickNumber = nextTrick,
                                    isTrickResolving = false,
                                    activeTurnSeat = nextTurn,
                                    turnTimer = timer,
                                    turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                                    turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                                )
                            }
                            if (nextTurn == snap.localSeat) sfx.hapticTurnOrReveal()
                            scheduleClientCountdownTicks(_uiState.value)
                        } else {
                            // Wait briefly for Host's ROUND_SUMMARY checkpoint (or fallback clean center)
                            _uiState.update { prev ->
                                prev.copy(
                                    centerTrickCards = emptyMap(),
                                    currentTrickPlays = emptyList(),
                                    leadSuit = null,
                                    lastCompletedTrick = completed,
                                    trickResolution = null,
                                    isTrickResolving = false,
                                )
                            }
                        }
                        drainPendingGuestAnimMoves()
                    }
                }
            }

            is DakSyncCodec.AuthorityMove.HostMigrate -> {
                val newHostSeat = SeatId.fromIndex(move.newHostSeatIndex)
                handleObservedHostMigration(move.newHostId, newHostSeat)
            }
        }
    }

    private suspend fun animateWavePacketsOnClient(
        dealOrder: List<SeatId>,
        queue: MutableList<Card>,
        mySeat: SeatId,
        cardsPerSeat: Int,
    ) {
        dealOrder.forEachIndexed { seatIdx, seat ->
            // Redacted deal: queue is empty, but the deal flights still
            // animate; cards themselves arrive via the private unicast.
            val take = cardsPerSeat.coerceAtMost(queue.size)
            val packet = ArrayList<Card>(take)
            repeat(take) { packet.add(queue.removeAt(0)) }
            val flight = DealFlight(
                id = "cdeal-${System.nanoTime()}-${seat.name}-$cardsPerSeat",
                toSeat = seat,
                spinDeg = if (seatIdx % 2 == 0) 18f else -18f,
            )
            sfx.playCardDeal()
            _uiState.update { s ->
                val nextHand = s.hands[seat].orEmpty() + packet
                s.copy(
                    hands = s.hands + (seat to if (seat == mySeat) DakRulesAndAi.sortHand(nextHand) else nextHand),
                    remainingDeckCount = if (packet.isEmpty()) {
                        (s.remainingDeckCount - cardsPerSeat).coerceAtLeast(0)
                    } else {
                        queue.size
                    },
                    dealFlights = (s.dealFlights + flight).takeLast(6),
                )
            }
            delay(112L)
        }
        delay(220L)
        _uiState.update { it.copy(dealFlights = emptyList()) }
    }

    /**
     * Folds public online moves newer than [afterSeq] into [initial]
     * (rejoin / host migration). Guests have no seed and no pure-engine
     * replay of other players' cards: Bid/Pass/PlayCard engine packets
     * translate to their authority-move folds, CollectTrick is already
     * reflected by the PlayCard fold, and legacy StartRound/SelectTrump
     * seed packets (protocol v1) are ignored — such rooms are rejected
     * at join by the protocol check.
     */
    private fun foldOnlineMoves(
        initial: DakUiState,
        moves: List<Pair<Long, String>>,
        afterSeq: Long,
        mySeat: SeatId,
    ): Pair<DakUiState, Long> {
        var state = initial
        var maxSeq = afterSeq
        moves.sortedBy { it.first }.forEach { (mSeq, mJson) ->
            val authority = DakSyncCodec.decodeAuthorityMove(mJson)
            val engine = if (authority == null) DakSyncCodec.decodeEngineAction(mJson) else null
            val seq = authority?.seq?.takeIf { it > 0L } ?: engine?.first?.takeIf { it > 0L } ?: mSeq
            // Seq-restart parity with the live path: a RoundDeal at/below
            // the folded gate is a host seq restart (rematch / host app
            // restart), not a stale duplicate — rebase and fold it plus
            // every following move instead of dropping the whole round.
            if (authority is DakSyncCodec.AuthorityMove.RoundDeal &&
                OnlineProtocol.isMoveSeqRestart(seq, maxSeq)
            ) {
                maxSeq = seq - 1
            }
            if (seq <= maxSeq) return@forEach
            maxSeq = seq
            if (authority is DakSyncCodec.AuthorityMove.RoundDeal && !authority.keepHistory) {
                hasRecordedCurrentMatchStats = false
                lostTrumpTrickInCurrentMatch = false
                statsRecordedForRound = 0
            }
            val foldMove: DakSyncCodec.AuthorityMove? = authority ?: when (val action = engine?.second) {
                is EngineAction.PlaceBid -> DakSyncCodec.AuthorityMove.Bid(
                    seatIndex = action.seat,
                    bid = action.bidAmount,
                    seq = seq,
                )
                is EngineAction.PassBid -> DakSyncCodec.AuthorityMove.Pass(
                    seatIndex = action.seat,
                    seq = seq,
                )
                is EngineAction.PlayCard -> DakSyncCodec.AuthorityMove.PlayCard(
                    seatIndex = action.seat,
                    cardCode = DakSyncCodec.encodeShortCardCode(action.card),
                    isShowTrump = false,
                    seq = seq,
                )
                else -> null
            }
            if (foldMove != null) {
                state = foldMoveIntoStateInstant(state, foldMove, mySeat)
            }
        }
        return state to maxSeq
    }

    private fun foldMoveIntoStateInstant(state: DakUiState, move: DakSyncCodec.AuthorityMove, mySeat: SeatId): DakUiState {
        return when (move) {
            is DakSyncCodec.AuthorityMove.RoundDeal -> {
                // Complete reset, mirroring the live RoundDeal handler:
                // a folded deal (rejoin/migration) must not carry the
                // previous round's trick count, scores, timers or winner
                // into the new round, and keepHistory decides whether
                // cumulative points/history survive (rematch = fresh).
                val dealer = SeatId.fromIndex(move.dealerIndex)
                val hostSeat = SeatId.fromIndex(move.hostSeatIndex)
                val redactedDeal = move.wave1BySeatIndex.values.all { it.isEmpty() }
                val handsMap = SeatId.entries.associateWith { s ->
                    // Card-list cap: wave 1 is exactly 5 distinct cards.
                    val raw = move.wave1BySeatIndex[s.seatIndex].orEmpty()
                        .distinctBy { it.id }.take(5)
                    when {
                        // M13: keep the already-delivered private hand
                        // only at wave-1 size; anything else is the
                        // previous round's leftovers.
                        redactedDeal && s == mySeat ->
                            state.hands[s].orEmpty().takeIf { it.size == 5 }.orEmpty()
                        s == mySeat -> DakRulesAndAi.sortHand(raw)
                        else -> raw
                    }
                }
                val names = SeatId.entries.associateWith { seat ->
                    move.playerNamesBySeatIndex[seat.seatIndex]
                        ?.trim()?.take(BluetoothProtocol.MAX_PEER_NAME_CHARS)
                        ?.takeIf { it.isNotBlank() }
                        ?: state.playerNames[seat]
                        ?: "Bot"
                }
                state.copy(
                    phase = GamePhase.BIDDING,
                    matchMode = MatchMode.PRIVATE,
                    roundNumber = move.round,
                    dealerSeat = dealer,
                    matchTargetScore = if (move.targetScore > 0) {
                        normalizeMatchTargetScore(move.targetScore)
                    } else {
                        state.matchTargetScore
                    },
                    playerNames = names,
                    teamNames = mapOf(
                        TeamId.X to move.teamXName.trim()
                            .take(BluetoothProtocol.MAX_PEER_NAME_CHARS).ifBlank { "Team X" },
                        TeamId.Y to move.teamYName.trim()
                            .take(BluetoothProtocol.MAX_PEER_NAME_CHARS).ifBlank { "Team Y" },
                    ),
                    biddingOrder = DakRulesAndAi.getOrderStartingRightOf(dealer),
                    hands = handsMap,
                    remainingDeckCount = 32,
                    dealFlights = emptyList(),
                    bids = emptyMap(),
                    highestBid = null,
                    highestBidder = null,
                    currentBidderIndex = 0,
                    currentBidderSeat = dealer.nextRightSeat(),
                    activeTurnSeat = dealer.nextRightSeat(),
                    selectedCardId = null,
                    trump = TrumpState(),
                    trickNumber = 0,
                    leadSuit = null,
                    centerTrickCards = emptyMap(),
                    currentTrickPlays = emptyList(),
                    lastCompletedTrick = null,
                    trickResolution = null,
                    isTrickResolving = false,
                    isWaitingForHostAck = false,
                    pendingActionSeq = 0L,
                    isPaused = false,
                    roundSummaryDeadlineMs = 0L,
                    roundTricksWon = mapOf(TeamId.X to 0, TeamId.Y to 0),
                    cumulativePoints = if (move.keepHistory) {
                        state.cumulativePoints
                    } else {
                        mapOf(TeamId.X to 0, TeamId.Y to 0)
                    },
                    roundHistory = if (move.keepHistory) state.roundHistory else emptyList(),
                    lastRoundScore = null,
                    matchWinnerTeam = null,
                    rematchRequestedBySeats = emptySet(),
                    remoteHumanSeats = move.remoteHumanIndices
                        .filter { it in 0..3 }.map { SeatId.fromIndex(it) }.toSet(),
                    turnTimer = null,
                    turnStartTimestamp = 0L,
                    turnDeadlineEpochMs = 0L,
                    privateRoom = state.privateRoom.copy(hostSeat = hostSeat),
                )
            }
            is DakSyncCodec.AuthorityMove.Bid -> {
                val seat = SeatId.fromIndex(move.seatIndex)
                val nextIdx = (state.currentBidderIndex + 1).coerceAtMost(4)
                val entry = BidEntry(seat, BidActionType.BID, move.bid)
                if (nextIdx >= 4) {
                    state.copy(
                        bids = state.bids + (seat to entry),
                        highestBid = move.bid,
                        highestBidder = seat,
                        currentBidderIndex = 4,
                        currentBidderSeat = null,
                        phase = GamePhase.HIDE_TRUMP,
                        activeTurnSeat = seat,
                    )
                } else {
                    val ns = seat.nextRightSeat()
                    state.copy(
                        bids = state.bids + (seat to entry),
                        highestBid = move.bid,
                        highestBidder = seat,
                        currentBidderIndex = nextIdx,
                        currentBidderSeat = ns,
                        activeTurnSeat = ns,
                    )
                }
            }
            is DakSyncCodec.AuthorityMove.Pass -> {
                val seat = SeatId.fromIndex(move.seatIndex)
                val nextIdx = (state.currentBidderIndex + 1).coerceAtMost(4)
                val entry = BidEntry(seat, BidActionType.PASS, null)
                if (nextIdx >= 4) {
                    val ws = state.highestBidder ?: state.dealerSeat
                    state.copy(
                        bids = state.bids + (seat to entry),
                        highestBid = state.highestBid ?: 7,
                        highestBidder = ws,
                        currentBidderIndex = 4,
                        currentBidderSeat = null,
                        phase = GamePhase.HIDE_TRUMP,
                        activeTurnSeat = ws,
                    )
                } else {
                    val ns = seat.nextRightSeat()
                    state.copy(
                        bids = state.bids + (seat to entry),
                        currentBidderIndex = nextIdx,
                        currentBidderSeat = ns,
                        activeTurnSeat = ns,
                    )
                }
            }
            is DakSyncCodec.AuthorityMove.HideTrump -> {
                val seat = SeatId.fromIndex(move.seatIndex)
                val nextHands = if (state.hands[seat].orEmpty().size > 4) {
                    state.hands + (seat to state.hands[seat].orEmpty().dropLast(1))
                } else {
                    state.hands
                }
                state.copy(
                    hands = nextHands,
                    trump = state.trump.copy(
                        hiddenCard = state.trump.hiddenCard ?: Card("hidden-masked", Suit.SPADES, 2),
                        hiddenBy = seat,
                        revealStage = RevealStage.HIDDEN,
                        cardInCenterSlot = true,
                    ),
                )
            }
            is DakSyncCodec.AuthorityMove.Wave23Deal -> {
                val dealOrder = DakRulesAndAi.getOrderStartingRightOf(state.dealerSeat)
                // Card-list cap: waves 2+3 are exactly 32 distinct cards
                // (or empty when redacted); anything else is truncated to
                // the first 32 distinct cards rather than over-dealing.
                val q = move.cards32.distinctBy { it.id }.take(32).toMutableList()
                val hands = state.hands.toMutableMap()
                repeat(2) {
                    for (s in dealOrder) {
                        val packet = ArrayList<Card>(4)
                        repeat(4.coerceAtMost(q.size)) { packet.add(q.removeAt(0)) }
                        val merged = hands[s].orEmpty() + packet
                        hands[s] = if (s == mySeat) DakRulesAndAi.sortHand(merged) else merged
                    }
                }
                val bidder = state.highestBidder ?: state.dealerSeat
                state.copy(
                    phase = GamePhase.TRICK_PLAY,
                    hands = hands,
                    remainingDeckCount = 0,
                    trickNumber = 1,
                    leadSuit = null,
                    centerTrickCards = emptyMap(),
                    currentTrickPlays = emptyList(),
                    lastCompletedTrick = null,
                    trickResolution = null,
                    isTrickResolving = false,
                    roundTricksWon = mapOf(TeamId.X to 0, TeamId.Y to 0),
                    activeTurnSeat = bidder.nextRightSeat(),
                )
            }
            is DakSyncCodec.AuthorityMove.ShowTrump -> {
                val revealer = SeatId.fromIndex(move.seatIndex)
                val card = DakSyncCodec.decodeShortCardCode(move.hiddenCardCode) ?: return state
                val bidderSeat = state.trump.hiddenBy ?: state.highestBidder ?: state.dealerSeat
                val bidderHand = state.hands[bidderSeat].orEmpty()
                val returnedHand = if (bidderHand.any { it.id == card.id }) bidderHand else {
                    if (bidderSeat == mySeat) DakRulesAndAi.sortHand(bidderHand + card) else bidderHand + card
                }
                val isAuto13 = state.trickNumber == 13 && state.leadSuit == null
                state.copy(
                    hands = state.hands + (bidderSeat to returnedHand),
                    trump = state.trump.copy(
                        hiddenCard = card,
                        suit = card.suit,
                        isRevealed = true,
                        revealedBy = revealer,
                        revealedOnTrick = state.trickNumber.coerceAtLeast(1),
                        currentTrickNumber = state.trickNumber.coerceAtLeast(1),
                        mustPlayRevealerSeat = if (isAuto13) null else revealer,
                        revealStage = RevealStage.RETURNED,
                        isAnimatingReveal = false,
                        cardInCenterSlot = false,
                    ),
                )
            }
            is DakSyncCodec.AuthorityMove.PlayCard -> {
                val seat = SeatId.fromIndex(move.seatIndex)
                val card = DakSyncCodec.decodeShortCardCode(move.cardCode) ?: return state
                val nextHand = state.hands[seat].orEmpty().filterNot { it.id == card.id }
                val nextCenter = state.centerTrickCards + (seat.seatIndex to card)
                val nextPlays = state.currentTrickPlays.filterNot { it.seat == seat } + TrickPlay(seat, card)
                val lead = state.leadSuit ?: card.suit
                if (nextCenter.size < 4) {
                    state.copy(
                        hands = state.hands + (seat to nextHand),
                        leadSuit = lead,
                        centerTrickCards = nextCenter,
                        currentTrickPlays = nextPlays,
                        activeTurnSeat = seat.nextRightSeat(),
                        trump = state.trump.copy(mustPlayRevealerSeat = null),
                    )
                } else {
                    val activeTrump = if (state.trump.isRevealed) (state.trump.suit ?: state.trump.hiddenCard?.suit) else null
                    val winner = DakRulesAndAi.determineTrickWinner(nextPlays, activeTrump) ?: nextPlays.first()
                    val team = winner.seat.team
                    val newWon = state.roundTricksWon + (team to ((state.roundTricksWon[team] ?: 0) + 1))
                    val completedTrickNumber = state.trickNumber.coerceIn(1, 13)
                    val roundFinished = completedTrickNumber >= 13
                    state.copy(
                        hands = state.hands + (seat to nextHand),
                        roundTricksWon = newWon,
                        centerTrickCards = emptyMap(),
                        currentTrickPlays = emptyList(),
                        leadSuit = null,
                        lastCompletedTrick = LastCompletedTrick(
                            trickNumber = completedTrickNumber,
                            plays = nextPlays,
                            winnerSeat = winner.seat,
                            winningTeam = team,
                        ),
                        trickNumber = (state.trickNumber + 1).coerceAtMost(13),
                        // Trick 13 done: no next leader — the host's
                        // ROUND_SUMMARY checkpoint owns scoring/summary
                        // (same wait as the live guest path); a folded
                        // winner-as-leader would invite a 14th-trick play.
                        activeTurnSeat = if (roundFinished) null else winner.seat,
                        turnTimer = if (roundFinished) null else state.turnTimer,
                        turnDeadlineEpochMs = if (roundFinished) 0L else state.turnDeadlineEpochMs,
                        trump = state.trump.copy(mustPlayRevealerSeat = null),
                    )
                }
            }
            is DakSyncCodec.AuthorityMove.HostMigrate -> state
        }
    }

    /**
     * Synchronizes a `PureGameState` snapshot from `DakUiState` + `deck` whenever
     * an offline save is restored or an online sanitized public checkpoint is merged.
     */
    private fun syncPureStateFromUiState(
        ui: DakUiState,
        deck: List<Card> = deckQueue,
    ): PureGameState {
        val prevPure = _pureState.value
        val purePhase = when (ui.phase) {
            GamePhase.TITLE, GamePhase.DEALING_WAVE_1 -> PureGamePhase.BIDDING
            GamePhase.BIDDING -> PureGamePhase.BIDDING
            GamePhase.HIDE_TRUMP -> PureGamePhase.SELECT_TRUMP
            GamePhase.DEALING_WAVE_2, GamePhase.DEALING_WAVE_3, GamePhase.TRICK_PLAY -> {
                if (ui.isTrickResolving || ui.trickResolution != null || ui.centerTrickCards.size >= 4) {
                    PureGamePhase.TRICK_COMPLETE
                } else {
                    PureGamePhase.PLAYING
                }
            }
            GamePhase.ROUND_SUMMARY -> PureGamePhase.ROUND_OVER
            GamePhase.MATCH_OVER -> PureGamePhase.MATCH_OVER
        }
        // M13: pure fallback is same-round only. Cross-round, an empty
        // UI hand means unknown/cleared — resurrecting the previous
        // round's pure hand poisoned legal-card filtering and any
        // later migration state. Same-round fallback is also limited
        // to pre-play phases (deal/bid/hide), where an empty UI hand
        // is animation lag; in trick play an empty hand can be real
        // (last card played) and must stay empty.
        val sameRoundAsPrevPure = prevPure.roundNumber == ui.roundNumber
        val handsByIdx = SeatId.entries.associate { s ->
            val uiCards = ui.hands[s].orEmpty()
            val fallbackCards = if (
                sameRoundAsPrevPure &&
                ui.phase in setOf(
                    GamePhase.DEALING_WAVE_1,
                    GamePhase.BIDDING,
                    GamePhase.HIDE_TRUMP,
                )
            ) {
                prevPure.hands[s.seatIndex].orEmpty()
            } else {
                emptyList()
            }
            s.seatIndex to (if (uiCards.isNotEmpty() || ui.phase == GamePhase.TITLE) uiCards else fallbackCards)
        }
        val biddingTurn = if (ui.phase == GamePhase.BIDDING) {
            (ui.currentBidderSeat ?: ui.biddingOrder.getOrNull(ui.currentBidderIndex))?.seatIndex
        } else {
            null
        }
        val passed = ui.bids.values
            .filter { it.action == BidActionType.PASS }
            .map { it.seat.seatIndex }
            .toSet()
        val pureBids = ui.bids.entries.associate { (s, b) ->
            s.seatIndex to PureBidRecord(
                seat = s.seatIndex,
                isPass = b.action == BidActionType.PASS,
                amount = b.amount,
                isForcedSeven = b.isAutoSeven,
            )
        }
        // Never let the masked placeholder (2 of spades) become a real
        // hidden trump in pure state: a later reveal would display it as
        // the trump card until a checkpoint corrected it.
        // M13: trump fallback only for provably the same trump — same
        // round, same hiddenBy/highest-bidder seat, same reveal state.
        val prevTrumpMatches = sameRoundAsPrevPure &&
            ui.trump.hiddenBy != null &&
            ui.trump.hiddenBy.seatIndex == prevPure.highestBidderSeat &&
            ui.trump.isRevealed == prevPure.isTrumpRevealed
        val realHiddenCard = ui.trump.hiddenCard?.takeIf { it.id != "hidden-masked" }
            ?: prevPure.hiddenTrumpCard?.takeIf { it.id != "hidden-masked" && prevTrumpMatches }
        val resolvedTrumpSuit = ui.trump.suit
            ?: realHiddenCard?.takeIf { it.id != "hidden-masked" }?.suit
            ?: prevPure.trumpSuit?.takeIf { prevTrumpMatches }

        return PureGameState(
            roundNumber = ui.roundNumber.coerceAtLeast(1),
            dealerSeat = ui.dealerSeat.seatIndex,
            phase = purePhase,
            hands = handsByIdx,
            biddingTurnSeat = biddingTurn,
            bidTurnIndex = ui.currentBidderIndex,
            highestBid = ui.highestBid,
            highestBidderSeat = ui.highestBidder?.seatIndex,
            passedSeats = passed,
            bidsBySeat = pureBids,
            trumpSuit = resolvedTrumpSuit,
            hiddenTrumpCard = realHiddenCard,
            isTrumpRevealed = ui.trump.isRevealed,
            trumpRevealedBySeat = ui.trump.revealedBy?.seatIndex,
            trumpRevealedOnTrick = ui.trump.revealedOnTrick
                ?: prevPure.trumpRevealedOnTrick?.takeIf { prevTrumpMatches },
            mustPlayTrumpSeat = ui.trump.mustPlayRevealerSeat?.seatIndex,
            currentTurnSeat = ui.activeTurnSeat?.seatIndex,
            trickNumber = ui.trickNumber,
            leadSuit = ui.leadSuit,
            currentTrick = ui.currentTrickPlays.map { PlayedCard(seat = it.seat.seatIndex, card = it.card) },
            trickWinnerSeat = ui.trickResolution?.winnerSeat?.seatIndex,
            lastCompletedTrick = ui.lastCompletedTrick?.let { lt ->
                PureCompletedTrick(
                    trickNumber = lt.trickNumber,
                    cards = lt.plays.map { PlayedCard(it.seat.seatIndex, it.card) },
                    winnerSeat = lt.winnerSeat.seatIndex,
                    winningTeam = if (lt.winningTeam == TeamId.X) 0 else 1,
                )
            },
            tricksWon = (ui.roundTricksWon[TeamId.X] ?: 0) to (ui.roundTricksWon[TeamId.Y] ?: 0),
            teamScores = (ui.cumulativePoints[TeamId.X] ?: 0) to (ui.cumulativePoints[TeamId.Y] ?: 0),
            targetScore = normalizeMatchTargetScore(ui.matchTargetScore),
            winnerTeam = ui.matchWinnerTeam?.let { if (it == TeamId.X) 0 else 1 },
            roundSeed = prevPure.roundSeed,
            deckQueue = deck.toList(),
            lastRoundSummary = prevPure.lastRoundSummary,
            roundHistory = prevPure.roundHistory,
            moveHistory = prevPure.moveHistory,
        )
    }

    /**
     * Maps a deterministically replayed `PureGameState` (from `DakPureEngine.replay(...)` in `< 1ms`)
     * directly into `DakUiState` for instant 45-second reconnects and desync recovery.
     */
    private fun applyPureStateToUiStateInstant(
        ui: DakUiState,
        pure: PureGameState,
        mySeat: SeatId,
    ): DakUiState {
        val uiPhase = when (pure.phase) {
            PureGamePhase.DEAL_5, PureGamePhase.BIDDING -> GamePhase.BIDDING
            PureGamePhase.SELECT_TRUMP -> GamePhase.HIDE_TRUMP
            PureGamePhase.DEAL_8, PureGamePhase.PLAYING, PureGamePhase.TRICK_COMPLETE -> GamePhase.TRICK_PLAY
            PureGamePhase.ROUND_OVER -> GamePhase.ROUND_SUMMARY
            PureGamePhase.MATCH_OVER -> GamePhase.MATCH_OVER
        }
        val handsMap = SeatId.entries.associateWith { s ->
            val raw = pure.hands[s.seatIndex].orEmpty()
            if (s == mySeat) DakRulesAndAi.sortHand(raw) else raw
        }
        val bidsMap = pure.bidsBySeat.entries.associate { (seatIdx, rec) ->
            val seat = SeatId.fromIndex(seatIdx)
            seat to BidEntry(
                seat = seat,
                action = if (rec.isPass) BidActionType.PASS else BidActionType.BID,
                amount = rec.amount,
                isAutoSeven = rec.isForcedSeven,
            )
        }
        val bidderSeat = pure.highestBidderSeat?.let { SeatId.fromIndex(it) }
        val hiddenCardForUi = when {
            pure.hiddenTrumpCard == null -> null
            pure.isTrumpRevealed || bidderSeat == mySeat || ui.privateRoom.isHost -> pure.hiddenTrumpCard
            else -> Card("hidden-masked", Suit.SPADES, 2)
        }
        val suitForUi = when {
            pure.isTrumpRevealed || bidderSeat == mySeat || ui.privateRoom.isHost -> pure.trumpSuit
            else -> null
        }
        val trumpState = TrumpState(
            hiddenCard = hiddenCardForUi,
            hiddenBy = bidderSeat,
            isRevealed = pure.isTrumpRevealed,
            revealedBy = pure.trumpRevealedBySeat?.let { SeatId.fromIndex(it) },
            revealedOnTrick = pure.trumpRevealedOnTrick,
            currentTrickNumber = pure.trickNumber.coerceAtLeast(1),
            mustPlayRevealerSeat = pure.mustPlayTrumpSeat?.let { SeatId.fromIndex(it) },
            revealStage = when {
                pure.hiddenTrumpCard == null -> RevealStage.NONE
                pure.isTrumpRevealed -> RevealStage.RETURNED
                else -> RevealStage.HIDDEN
            },
            isAnimatingReveal = false,
            cardInCenterSlot = pure.hiddenTrumpCard != null && !pure.isTrumpRevealed,
            suit = suitForUi,
        )
        val centerCards = pure.currentTrick.associate { it.seat to it.card }
        val plays = pure.currentTrick.map { TrickPlay(SeatId.fromIndex(it.seat), it.card) }
        val dealer = SeatId.fromIndex(pure.dealerSeat)

        return ui.copy(
            phase = uiPhase,
            roundNumber = pure.roundNumber,
            dealerSeat = dealer,
            biddingOrder = DakRulesAndAi.getOrderStartingRightOf(dealer),
            hands = handsMap,
            remainingDeckCount = pure.deckQueue.size,
            bids = bidsMap,
            highestBid = pure.highestBid,
            highestBidder = bidderSeat,
            currentBidderIndex = pure.bidTurnIndex,
            currentBidderSeat = pure.biddingTurnSeat?.let { SeatId.fromIndex(it) },
            activeTurnSeat = pure.currentTurnSeat?.let { SeatId.fromIndex(it) },
            trump = trumpState,
            trickNumber = pure.trickNumber,
            leadSuit = pure.leadSuit,
            centerTrickCards = centerCards,
            currentTrickPlays = plays,
            isTrickResolving = pure.phase == PureGamePhase.TRICK_COMPLETE,
            roundTricksWon = mapOf(
                TeamId.X to pure.tricksWon.first,
                TeamId.Y to pure.tricksWon.second,
            ),
            cumulativePoints = mapOf(
                TeamId.X to pure.teamScores.first,
                TeamId.Y to pure.teamScores.second,
            ),
            matchTargetScore = normalizeMatchTargetScore(pure.targetScore),
            matchWinnerTeam = pure.winnerTeam?.let { if (it == 0) TeamId.X else TeamId.Y },
        )
    }

    /**
     * Feeds an incoming compact `< 60B` `EngineAction` packet directly into `DakPureEngine.reduce(...)`
     * on remote client devices and triggers animations, sound effects, and timers from `DomainEvent`s.
     */
    /**
     * Guest pure/UI alignment: on a redacted guest (BT + online) the pure
     * engine legitimately rejects host moves it cannot verify (another
     * seat's card is not in any hand it knows), yet the authority UI move
     * must still apply or the table freezes. Previously pure state was
     * left pre-move while UI advanced, so the next CollectTrick/turn
     * check ran against a stale pure snapshot. After applying the UI
     * move, rebuild pure from the (host-authoritative) UI state so the
     * two never diverge beyond the animation queue.
     */
    private fun resyncPureFromUiAfterRejectedRemoteMove() {
        _pureState.value = syncPureStateFromUiState(
            _uiState.value,
            _pureState.value.deckQueue,
        )
    }

    private fun applyRemoteEngineActionLive(action: EngineAction) {
        pendingAckTimeoutJob?.cancel()
        optimisticRollbackState = null
        val currUi = _uiState.value

        when (action) {
            is EngineAction.StartRound -> {
                clientAnimJob?.cancel()
                pendingGuestAnimMoves.clear()
                val resolvedTarget = if (action.targetScore > 0) {
                    normalizeMatchTargetScore(action.targetScore)
                } else {
                    normalizeMatchTargetScore(currUi.matchTargetScore)
                }
                val startWithScores = action.copy(
                    targetScore = resolvedTarget,
                    initialTeamScores = if (action.keepHistory) {
                        (currUi.cumulativePoints[TeamId.X] ?: 0) to (currUi.cumulativePoints[TeamId.Y] ?: 0)
                    } else {
                        0 to 0
                    },
                )
                val res = DakPureEngine.reduce(_pureState.value, startWithScores) as? EngineResult.Success ?: return
                _pureState.value = res.newState
                deckQueue = res.newState.deckQueue.toMutableList()
                val started = res.domainEvents.filterIsInstance<DomainEvent.RoundStarted>().firstOrNull() ?: return

                val dealer = SeatId.fromIndex(started.dealerSeat)
                val order = DakRulesAndAi.getOrderStartingRightOf(dealer)
                val mySeat = currUi.localSeat
                val wave1BySeat = started.wave1Hands.mapKeys { SeatId.fromIndex(it.key) }

                roundCardMemory.reset()
                if (!action.keepHistory) {
                    hasRecordedCurrentMatchStats = false
                    lostTrumpTrickInCurrentMatch = false
                    statsRecordedForRound = 0
                }
                val roomCode = currUi.privateRoom.roomCode
                if (started.roundNumber == 1 && currUi.privateRoom.channel == PrivateChannel.ONLINE_ROOM && OnlineProtocol.isValidRoomCode(roomCode)) {
                    prefsRepo.saveActiveOnlineSessionSync(
                        roomCode = roomCode,
                        playerId = onlineId(),
                        seat = mySeat,
                        teamId = mySeat.team,
                        isHost = false,
                    )
                }

                _uiState.update { curr ->
                    curr.copy(
                        phase = GamePhase.DEALING_WAVE_1,
                        matchMode = MatchMode.PRIVATE,
                        matchTargetScore = resolvedTarget,
                        roundNumber = started.roundNumber,
                        dealerSeat = dealer,
                        hands = SeatId.entries.associateWith { emptyList() },
                        remainingDeckCount = 52,
                        dealFlights = emptyList(),
                        biddingOrder = order,
                        currentBidderIndex = 0,
                        currentBidderSeat = null,
                        bids = emptyMap(),
                        highestBid = null,
                        highestBidder = null,
                        activeTurnSeat = null,
                        selectedCardId = null,
                        trump = TrumpState(),
                        trickNumber = 0,
                        leadSuit = null,
                        centerTrickCards = emptyMap(),
                        currentTrickPlays = emptyList(),
                        lastCompletedTrick = null,
                        trickResolution = null,
                        isTrickResolving = false,
                        isWaitingForHostAck = false,
                        pendingActionSeq = 0L,
                        roundSummaryDeadlineMs = 0L,
                        roundTricksWon = mapOf(TeamId.X to 0, TeamId.Y to 0),
                        cumulativePoints = if (action.keepHistory) curr.cumulativePoints else mapOf(TeamId.X to 0, TeamId.Y to 0),
                        roundHistory = if (action.keepHistory) curr.roundHistory else emptyList(),
                        lastRoundScore = null,
                        matchWinnerTeam = null,
                        rematchRequestedBySeats = emptySet(),
                        turnTimer = null,
                        turnStartTimestamp = 0L,
                        turnDeadlineEpochMs = 0L,
                    )
                }
                ensureHostMigrationWatchdog()

                clientAnimJob = viewModelScope.launch {
                    order.forEachIndexed { seatIdx, seat ->
                        val packet = wave1BySeat[seat].orEmpty()
                        if (packet.isNotEmpty()) {
                            val flight = DealFlight(
                                id = "cdeal-${System.nanoTime()}-${seat.name}-5",
                                toSeat = seat,
                                spinDeg = if (seatIdx % 2 == 0) 18f else -18f,
                            )
                            sfx.playCardDeal()
                            _uiState.update { s ->
                                val nextHand = s.hands[seat].orEmpty() + packet
                                s.copy(
                                    hands = s.hands + (seat to if (seat == mySeat) DakRulesAndAi.sortHand(nextHand) else nextHand),
                                    remainingDeckCount = (s.remainingDeckCount - packet.size).coerceAtLeast(32),
                                    dealFlights = (s.dealFlights + flight).takeLast(6),
                                )
                            }
                            delay(112L)
                        }
                    }
                    delay(220L)
                    val firstBidder = SeatId.fromIndex(started.firstBidderSeat)
                    val timer = buildClientTurnTimer(firstBidder, GamePhase.BIDDING, "r${started.roundNumber}i0")
                    _uiState.update {
                        it.copy(
                            phase = GamePhase.BIDDING,
                            currentBidderIndex = 0,
                            currentBidderSeat = firstBidder,
                            activeTurnSeat = firstBidder,
                            dealFlights = emptyList(),
                            turnTimer = timer,
                            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
                            turnDeadlineEpochMs = timer?.turnDeadlineEpochMs ?: 0L,
                        )
                    }
                    if (firstBidder == mySeat) sfx.hapticTurnOrReveal()
                    scheduleClientCountdownTicks(_uiState.value)
                }
            }

            is EngineAction.PlaceBid -> {
                if (_pureState.value.phase != PureGamePhase.BIDDING || _pureState.value.biddingTurnSeat != action.seat) {
                    _pureState.value = syncPureStateFromUiState(currUi, _pureState.value.deckQueue)
                        .copy(phase = PureGamePhase.BIDDING, biddingTurnSeat = action.seat)
                }
                val res = DakPureEngine.reduce(_pureState.value, action) as? EngineResult.Success
                if (res != null) {
                    _pureState.value = res.newState
                }
                applyAuthorityMoveLive(
                    DakSyncCodec.AuthorityMove.Bid(
                        seatIndex = action.seat,
                        bid = action.bidAmount,
                        seq = lastAppliedMoveSeq,
                    ),
                )
                if (res == null) resyncPureFromUiAfterRejectedRemoteMove()
            }

            is EngineAction.PassBid -> {
                if (_pureState.value.phase != PureGamePhase.BIDDING || _pureState.value.biddingTurnSeat != action.seat) {
                    _pureState.value = syncPureStateFromUiState(currUi, _pureState.value.deckQueue)
                        .copy(phase = PureGamePhase.BIDDING, biddingTurnSeat = action.seat)
                }
                val res = DakPureEngine.reduce(_pureState.value, action) as? EngineResult.Success
                if (res != null) {
                    _pureState.value = res.newState
                }
                applyAuthorityMoveLive(
                    DakSyncCodec.AuthorityMove.Pass(
                        seatIndex = action.seat,
                        seq = lastAppliedMoveSeq,
                    ),
                )
                if (res == null) resyncPureFromUiAfterRejectedRemoteMove()
            }

            is EngineAction.SelectTrump -> {
                if (_pureState.value.phase != PureGamePhase.SELECT_TRUMP || _pureState.value.highestBidderSeat != action.seat) {
                    _pureState.value = syncPureStateFromUiState(currUi, _pureState.value.deckQueue)
                        .copy(phase = PureGamePhase.SELECT_TRUMP, highestBidderSeat = action.seat)
                }
                val res = DakPureEngine.reduce(_pureState.value, action) as? EngineResult.Success
                if (res != null) {
                    _pureState.value = res.newState
                    val selected = res.domainEvents.filterIsInstance<DomainEvent.TrumpSelected>().firstOrNull()
                    if (selected != null) {
                        applyAuthorityMoveLive(
                            DakSyncCodec.AuthorityMove.HideTrump(
                                seatIndex = action.seat,
                                seq = lastAppliedMoveSeq,
                            ),
                        )
                        applyAuthorityMoveLive(
                            DakSyncCodec.AuthorityMove.Wave23Deal(
                                round = currUi.roundNumber,
                                cards32 = selected.wave2And3Cards,
                                seq = lastAppliedMoveSeq,
                            ),
                        )
                        return
                    }
                }
                applyAuthorityMoveLive(
                    DakSyncCodec.AuthorityMove.HideTrump(
                        seatIndex = action.seat,
                        seq = lastAppliedMoveSeq,
                    ),
                )
                if (res == null) resyncPureFromUiAfterRejectedRemoteMove()
            }

            is EngineAction.RevealTrump -> {
                if (_pureState.value.phase != PureGamePhase.PLAYING || _pureState.value.currentTurnSeat != action.seat) {
                    _pureState.value = syncPureStateFromUiState(currUi, _pureState.value.deckQueue)
                        .copy(phase = PureGamePhase.PLAYING, currentTurnSeat = action.seat)
                }
                val res = DakPureEngine.reduce(_pureState.value, action) as? EngineResult.Success
                val hiddenCard = if (res != null) {
                    _pureState.value = res.newState
                    res.domainEvents.filterIsInstance<DomainEvent.TrumpRevealed>().firstOrNull()?.hiddenCard
                        ?.takeIf { it.id != "hidden-masked" }
                } else {
                    _pureState.value.hiddenTrumpCard ?: currUi.trump.hiddenCard?.takeIf { it.id != "hidden-masked" }
                }
                if (hiddenCard != null) {
                    applyAuthorityMoveLive(
                        DakSyncCodec.AuthorityMove.ShowTrump(
                            seatIndex = action.seat,
                            hiddenCardCode = DakSyncCodec.encodeShortCardCode(hiddenCard),
                            seq = lastAppliedMoveSeq,
                        ),
                    )
                    if (res == null) resyncPureFromUiAfterRejectedRemoteMove()
                }
            }

            is EngineAction.PlayCard -> {
                if (_pureState.value.phase != PureGamePhase.PLAYING || _pureState.value.currentTurnSeat != action.seat) {
                    _pureState.value = syncPureStateFromUiState(currUi, _pureState.value.deckQueue)
                        .copy(phase = PureGamePhase.PLAYING, currentTurnSeat = action.seat)
                }
                val res = DakPureEngine.reduce(_pureState.value, action) as? EngineResult.Success
                if (res != null) {
                    _pureState.value = res.newState
                }
                applyAuthorityMoveLive(
                    DakSyncCodec.AuthorityMove.PlayCard(
                        seatIndex = action.seat,
                        cardCode = DakSyncCodec.encodeShortCardCode(action.card),
                        isShowTrump = currUi.trump.mustPlayRevealerSeat?.seatIndex == action.seat,
                        seq = lastAppliedMoveSeq,
                    ),
                )
                if (res == null) resyncPureFromUiAfterRejectedRemoteMove()
            }

            is EngineAction.CollectTrick -> {
                if (_pureState.value.phase == PureGamePhase.TRICK_COMPLETE) {
                    val res = DakPureEngine.reduce(_pureState.value, EngineAction.CollectTrick) as? EngineResult.Success
                    if (res != null) {
                        _pureState.value = res.newState
                        val autoReveal = res.domainEvents
                            .filterIsInstance<DomainEvent.TrumpRevealed>()
                            .firstOrNull { it.isAutoTrick13 }
                        if (autoReveal != null) {
                            applyAuthorityMoveLive(
                                DakSyncCodec.AuthorityMove.ShowTrump(
                                    seatIndex = autoReveal.revealedBySeat,
                                    hiddenCardCode = DakSyncCodec.encodeShortCardCode(autoReveal.hiddenCard),
                                    seq = lastAppliedMoveSeq,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Automatic Host Migration Watchdog (fires if Host disconnects or stalls > 5 seconds).
     */
    private fun ensureHostMigrationWatchdog() {
        if (hostWatchdogJob?.isActive == true) return
        lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
        hostWatchdogJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                val curr = _uiState.value
                val room = curr.privateRoom
                if (room.channel != PrivateChannel.ONLINE_ROOM ||
                    !room.isConnected ||
                    room.isHost ||
                    curr.phase !in setOf(
                        GamePhase.TITLE,
                        GamePhase.DEALING_WAVE_1,
                        GamePhase.BIDDING,
                        GamePhase.HIDE_TRUMP,
                        GamePhase.DEALING_WAVE_2,
                        GamePhase.DEALING_WAVE_3,
                        GamePhase.TRICK_PLAY,
                        GamePhase.ROUND_SUMMARY,
                    )
                ) {
                    continue
                }
                if (migrationInFlight) continue
                // Backoff: never hammer doomed migration transactions.
                if (SystemClock.elapsedRealtime() < nextMigrationAttemptElapsedMs) continue

                val nowElapsed = SystemClock.elapsedRealtime()
                val nowWallMs = System.currentTimeMillis()
                val hostOfflineLong = hostOfflineSinceElapsedMs > 0L && (nowElapsed - hostOfflineSinceElapsedMs) > 5_500L
                val activeTurnStalled = curr.activeTurnSeat != null &&
                    curr.activeTurnSeat != curr.localSeat &&
                    (
                        (curr.turnDeadlineEpochMs > 0L && nowWallMs > curr.turnDeadlineEpochMs + 5_500L && (nowElapsed - lastHostActivityElapsedMs) > 5_500L) ||
                            (isBotControlledSeat(curr.activeTurnSeat) && (nowElapsed - lastHostActivityElapsedMs) > 6_500L)
                        )
                val summaryStalled = curr.phase == GamePhase.ROUND_SUMMARY &&
                    curr.roundSummaryDeadlineMs > 0L &&
                    nowWallMs > curr.roundSummaryDeadlineMs + 5_500L

                if (hostOfflineLong || activeTurnStalled || summaryStalled) {
                    val candidate = SeatId.entries.firstOrNull { seat ->
                        seat != room.hostSeat &&
                            seat !in room.botSeats &&
                            (seat == curr.localSeat || (seat in curr.remoteHumanSeats && curr.peerOnlineStatus[seat] != false))
                    }
                    if (candidate == curr.localSeat) {
                        attemptOnlineHostMigration(curr)
                    }
                }
            }
        }
    }

    private fun attemptOnlineHostMigration(curr: DakUiState) {
        val room = curr.privateRoom
        if (!OnlineProtocol.isValidRoomCode(room.roomCode) || migrationInFlight) return
        migrationInFlight = true
        onlineRoomManager.tryMigrateHost(
            code = room.roomCode,
            expectedOldHostId = room.hostId,
            newHostId = onlineId(),
            newHostSeat = curr.localSeat,
        ) { success, escrowJson, moves ->
            if (!success) {
                migrationInFlight = false
                migrationAttempts += 1
                nextMigrationAttemptElapsedMs = SystemClock.elapsedRealtime() +
                    OnlineProtocol.migrationBackoffMs(migrationAttempts)
                if (migrationAttempts >= 8) {
                    // Give up gracefully for a while instead of looping.
                    nextMigrationAttemptElapsedMs =
                        SystemClock.elapsedRealtime() + 5 * 60 * 1000L
                    migrationAttempts = 0
                    _uiState.update {
                        it.copy(
                            privateRoom = it.privateRoom.copy(
                                statusMessage = "Host is not responding. " +
                                    "Waiting for the host to return…",
                            ),
                        )
                    }
                }
                return@tryMigrateHost
            }
            migrationAttempts = 0
            nextMigrationAttemptElapsedMs = 0L
            viewModelScope.launch(bgCodecDispatcher) {
                var workingState = _uiState.value
                // Escrow is the full authoritative snapshot (all hands,
                // deck, hidden trump), fetched by the new host only after
                // the hostId transaction commits (H1: host-only read).
                // Without it — missing, blank, or corrupt (decode rejects
                // any deck/hands that are not exactly consistent) — the
                // round is unrecoverable mid-round and is restarted fresh
                // below (H4), never continued on a reconstructed deck.
                val escrow = escrowJson?.takeIf { it.isNotBlank() }?.let {
                    DakSyncCodec.decodeHostEscrow(it, workingState)
                }
                authoritativeHandsKnown = escrow != null ||
                    !isMidRoundPhase(workingState.phase)
                var foldAfterSeq = lastAppliedMoveSeq
                if (escrow != null) {
                    if (escrow.extras.hasPlayedHistory) {
                        roundCardMemory.restore(
                            plays = escrow.extras.playedHistory.map { it.seat to it.card },
                            voids = escrow.extras.showTrumpVoids,
                        )
                    }
                    deckQueue = escrow.deckQueue.toMutableList()
                    workingState = escrow.state.copy(
                        matchMode = MatchMode.PRIVATE,
                        localSeat = workingState.localSeat,
                        playerNames = workingState.playerNames,
                        teamNames = workingState.teamNames,
                        seatAvatarBase64 = workingState.seatAvatarBase64,
                        peerOnlineStatus = workingState.peerOnlineStatus,
                        remoteHumanSeats = workingState.remoteHumanSeats,
                        privateRoom = workingState.privateRoom,
                    )
                    foldAfterSeq = maxOf(lastAppliedMoveSeq, escrow.moveSeq)
                }
                val (foldedState, maxSeq) = foldOnlineMoves(
                    initial = workingState,
                    moves = moves,
                    afterSeq = foldAfterSeq,
                    mySeat = workingState.localSeat,
                )
                workingState = foldedState
                var workingPure = syncPureStateFromUiState(workingState, deckQueue)

                lastAppliedMoveSeq = maxSeq
                hostMoveSeq.set(maxSeq)
                hostStateSeq.set(
                    maxOf(hostStateSeq.get(), workingState.stateSeq, escrow?.stateSeq ?: 0L),
                )

                if (escrow == null) {
                    // H4: drop any stale deck; restartRoundAfterEscrowLoss
                    // deals a fresh one. No reconstructed deck, ever.
                    deckQueue = mutableListOf()
                    workingPure = workingPure.copy(deckQueue = emptyList())
                } else {
                    workingPure = workingPure.copy(deckQueue = deckQueue.toList())
                }

                remoteHumanSeats.clear()
                workingState.privateRoom.joinedSeats.keys.forEach { s ->
                    if (s != workingState.localSeat && s !in workingState.privateRoom.botSeats) {
                        remoteHumanSeats.add(s)
                    }
                }

                val promoted = workingState.copy(
                    remoteHumanSeats = remoteHumanSeats.toSet(),
                    privateRoom = workingState.privateRoom.copy(
                        isHost = true,
                        hostSeat = workingState.localSeat,
                        hostId = onlineId(),
                        statusMessage = "Host migrated to you seamlessly",
                    ),
                )

                prefsRepo.saveActiveOnlineSessionSync(
                    roomCode = room.roomCode,
                    playerId = onlineId(),
                    seat = promoted.localSeat,
                    teamId = promoted.localSeat.team,
                    isHost = true,
                )

                withContext(Dispatchers.Main.immediate) {
                    hostWatchdogJob?.cancel()
                    hostWatchdogJob = null
                    _pureState.value = workingPure
                    _uiState.value = promoted
                    migrationInFlight = false
                    emitAuthorityMove(
                        DakSyncCodec.AuthorityMove.HostMigrate(
                            newHostSeatIndex = promoted.localSeat.seatIndex,
                            newHostId = onlineId(),
                            seq = hostMoveSeq.incrementAndGet(),
                        )
                    )
                    if (escrow == null && isMidRoundPhase(promoted.phase)) {
                        // H4: unrecoverable round — fresh deal as the new
                        // host, scores kept (also broadcasts + writes a
                        // fresh escrow/private hands).
                        restartRoundAfterEscrowLoss(promoted)
                    } else {
                        when (promoted.phase) {
                            GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY -> activateTurnTimerAndAi()
                            GamePhase.ROUND_SUMMARY -> startNextRound()
                            else -> Unit
                        }
                        if (promoted.phase != GamePhase.TITLE) {
                            // Every guest rebases on the new host's
                            // snapshot; offline seats then proxy.
                            broadcastAuthoritativeStateIfNeeded(
                                includeStaticMeta = true,
                                snapshotAll = true,
                            )
                            remoteHumanSeats.forEach { seat ->
                                if (_uiState.value.peerOnlineStatus[seat] == false) {
                                    schedulePeerDisconnectGrace(
                                        seat,
                                        _uiState.value.playerNames[seat]
                                            ?: "A player",
                                    )
                                }
                            }
                        }
                    }
                    // M11: promoted host state installed — release
                    // queued guest packets buffered during migration.
                    onlineRoomManager.markGameplayStateInstalled()
                }
            }
        }
    }

    private fun handleObservedHostMigration(newHostId: String, newHostSeat: SeatId) {
        lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
        hostOfflineSinceElapsedMs = 0L
        migrationAttempts = 0
        nextMigrationAttemptElapsedMs = 0L
        val wasHost = _uiState.value.privateRoom.isHost
        val iAmNewHost = newHostId == onlineId()
        if (wasHost && !iAmNewHost) {
            // Demotion: we are the old host returning after a migration.
            // Stop host-only work and resync as a guest from the new host.
            dealJob?.cancel(); dealJob = null
            botTurnJob?.cancel(); botTurnJob = null
            autoPlayJob?.cancel(); autoPlayJob = null
            nextRoundCountdownJob?.cancel(); nextRoundCountdownJob = null
            pendingAckTimeoutJob?.cancel()
            optimisticRollbackState = null
            // M11 demotion floors: accept the new host's resync
            // checkpoint (stateSeq gate reopened, replay is buffered
            // until below), keep the move gate where it was (old moves
            // must not replay), and floor the private-hand version at
            // everything this device broadcast as host so a stale
            // private/{uid} from before migration cannot resurrect.
            lastAppliedStateSeq = 0L
            lastAppliedPrivateHandVersion = maxOf(
                lastAppliedPrivateHandVersion,
                hostStateSeq.get(),
            )
            lastBroadcastHandSigBySeat.clear()
            pendingHandSigBySeat.clear()
            val room = _uiState.value.privateRoom
            if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                prefsRepo.saveActiveOnlineSessionSync(
                    roomCode = room.roomCode,
                    playerId = onlineId(),
                    seat = _uiState.value.localSeat,
                    teamId = _uiState.value.localSeat.team,
                    isHost = false,
                )
            }
            ensureHostMigrationWatchdog()
        }
        _uiState.update { curr ->
            curr.copy(
                isWaitingForHostAck = if (wasHost && !iAmNewHost) false else curr.isWaitingForHostAck,
                pendingActionSeq = if (wasHost && !iAmNewHost) 0L else curr.pendingActionSeq,
                privateRoom = curr.privateRoom.copy(
                    hostId = newHostId,
                    hostSeat = newHostSeat,
                    isHost = iAmNewHost,
                    statusMessage = "Host switched to ${curr.playerNames[newHostSeat] ?: newHostSeat.name}",
                )
            )
        }
        if (wasHost && !iAmNewHost) {
            // Demoted host is a guest now: no proxy seats of its own.
            proxySeats.clear()
            disconnectGraceJobs.values.forEach { it.cancel() }
            disconnectGraceJobs.clear()
            // M11: demotion installed (isHost=false, floors set) —
            // release the buffered checkpoint/moves/private replay.
            onlineRoomManager.markGameplayStateInstalled()
            ensureGuestStaleWatchdog()
            requestSnapshotResync("host demotion", force = true)
        }
    }

    private fun handleIncomingPacket(
        packetJson: String,
        senderEndpointId: String? = null,
        senderUid: String? = null,
    ) {
        val generation = sessionGeneration.get()
        viewModelScope.launch(bgCodecDispatcher) {
            if (generation != sessionGeneration.get() ||
                activeSessionChannel == null
            ) return@launch
            val decodedPacket = DakSyncCodec.decodeClientPacket(packetJson) ?: return@launch
            val packetTs = DakSyncCodec.extractClientPacketTs(packetJson)
            val clientSeq = runCatching { JSONObject(packetJson).optLong("seq", 0L) }.getOrDefault(0L)
            val isOnline = _uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM
            // Online identity comes from the lastAction/{uid} path (rules
            // restrict it to that uid); packet playerId/seat claims are
            // never trusted (P0-4). Bluetooth keeps endpoint identity.
            val senderPlayerId = if (isOnline) {
                senderUid
            } else {
                DakSyncCodec.extractClientPacketPlayerId(packetJson)
            }
            val derivedSeat = if (isOnline) {
                OnlineProtocol.seatForUid(playerIdBySeat.toMap(), senderUid.orEmpty())
            } else {
                null
            }
            if (isOnline && derivedSeat == null) return@launch
            val packet: DakSyncCodec.ClientPacket = if (isOnline && derivedSeat != null) {
                when (decodedPacket) {
                    is DakSyncCodec.ClientPacket.Bid -> decodedPacket.copy(seat = derivedSeat)
                    is DakSyncCodec.ClientPacket.Pass -> decodedPacket.copy(seat = derivedSeat)
                    is DakSyncCodec.ClientPacket.HideTrump -> decodedPacket.copy(seat = derivedSeat)
                    is DakSyncCodec.ClientPacket.PlayCard -> decodedPacket.copy(seat = derivedSeat)
                    is DakSyncCodec.ClientPacket.ShowTrump -> decodedPacket.copy(seat = derivedSeat)
                    is DakSyncCodec.ClientPacket.QuickChat -> decodedPacket.copy(seat = derivedSeat)
                    is DakSyncCodec.ClientPacket.RematchVote -> decodedPacket.copy(seat = derivedSeat)
                    is DakSyncCodec.ClientPacket.ResyncRequest -> decodedPacket.copy(seat = derivedSeat)
                    // Lobby/seat management online goes through RTDB nodes,
                    // never packets; ignore forged packet versions.
                    is DakSyncCodec.ClientPacket.JoinHello,
                    is DakSyncCodec.ClientPacket.MoveSeat,
                    is DakSyncCodec.ClientPacket.SwapRequest,
                    is DakSyncCodec.ClientPacket.SwapResponse,
                    -> return@launch
                }
            } else {
                decodedPacket
            }

            if (_uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM && packetTs > 0L) {
                val seatForPing = when (packet) {
                    is DakSyncCodec.ClientPacket.JoinHello -> null
                    is DakSyncCodec.ClientPacket.Bid -> packet.seat
                    is DakSyncCodec.ClientPacket.Pass -> packet.seat
                    is DakSyncCodec.ClientPacket.HideTrump -> packet.seat
                    is DakSyncCodec.ClientPacket.PlayCard -> packet.seat
                    is DakSyncCodec.ClientPacket.ShowTrump -> packet.seat
                    is DakSyncCodec.ClientPacket.QuickChat -> packet.seat
                    is DakSyncCodec.ClientPacket.RematchVote -> packet.seat
                    is DakSyncCodec.ClientPacket.ResyncRequest -> packet.seat
                    is DakSyncCodec.ClientPacket.MoveSeat -> packet.fromSeat
                    is DakSyncCodec.ClientPacket.SwapRequest -> packet.fromSeat
                    is DakSyncCodec.ClientPacket.SwapResponse -> packet.toSeat
                }
                if (seatForPing != null) {
                    val oneWay = (onlineRoomManager.currentServerTimeMs() - packetTs).coerceIn(15L, 2500L)
                    updatePeerPing(seatForPing, (oneWay * 2).toInt().coerceIn(25, 2500))
                }
            }
            withContext(Dispatchers.Main.immediate) {
                if (generation != sessionGeneration.get() ||
                    activeSessionChannel == null
                ) return@withContext
                when (packet) {
                    is DakSyncCodec.ClientPacket.JoinHello -> {
                        val curr = _uiState.value
                        val room = curr.privateRoom
                        if (!room.isHost) return@withContext

                        val cleanPeerName = packet.playerName.trim()
                            .take(BluetoothProtocol.MAX_PEER_NAME_CHARS).ifBlank { "Friend" }
                        // Avatar cap at the BT use site: legit sync thumbs
                        // are <8KB (~10k b64 chars); anything larger is
                        // dropped, never cached or rebroadcast.
                        val cappedAvatar = packet.avatarBase64?.takeIf {
                            it.isNotBlank() && it.length <= BluetoothProtocol.MAX_PEER_AVATAR_CHARS
                        }
                        if (packet.appVersionCode in 1 until 39) { // compat range, not equality
                            val peerVerLabel = if (packet.appVersionCode > 0) "v${packet.appVersionCode}" else "older version"
                            val clientMsg = if (packet.appVersionCode < BuildConfig.VERSION_CODE) {
                                "Host is running a newer version of DAK (v${BuildConfig.VERSION_CODE} vs your $peerVerLabel). Please tap Update App to update on Google Play."
                            } else {
                                "Host is running an older version of DAK (v${BuildConfig.VERSION_CODE} vs your $peerVerLabel). Both players must update DAK on Google Play."
                            }
                            if (senderEndpointId != null) {
                                val mismatchJson = DakSyncCodec.encodeVersionMismatch(
                                    hostVersionCode = BuildConfig.VERSION_CODE,
                                    clientVersionCode = packet.appVersionCode,
                                    message = clientMsg,
                                )
                                nearbyBluetoothManager.sendJsonTo(senderEndpointId, mismatchJson)
                                viewModelScope.launch {
                                    delay(250L)
                                    nearbyBluetoothManager.disconnectEndpoint(senderEndpointId)
                                }
                            }
                            val hostNeedsUpdate = BuildConfig.VERSION_CODE < packet.appVersionCode
                            val hostMsg = if (hostNeedsUpdate) {
                                "$cleanPeerName is on a newer version of DAK ($peerVerLabel vs your v${BuildConfig.VERSION_CODE}). Please tap Update App to update on Google Play."
                            } else {
                                "$cleanPeerName could not join: outdated app version ($peerVerLabel vs your v${BuildConfig.VERSION_CODE}). Ask them to update DAK on Google Play."
                            }
                            _uiState.update { state ->
                                state.copy(
                                    versionMismatchPrompt = if (hostNeedsUpdate) hostMsg else state.versionMismatchPrompt,
                                    privateRoom = state.privateRoom.copy(
                                        isVersionMismatchError = hostNeedsUpdate,
                                        errorMessage = hostMsg,
                                    ),
                                )
                            }
                            return@withContext
                        }

                        // A guest can never claim the host's own identity/seat.
                        if (packet.playerId.isBlank() || packet.playerId == localPlayerId) {
                            if (senderEndpointId != null) {
                                nearbyBluetoothManager.sendJsonTo(
                                    senderEndpointId,
                                    DakSyncCodec.encodeJoinRejected("Invalid player identity."),
                                )
                                viewModelScope.launch {
                                    delay(250L)
                                    nearbyBluetoothManager.disconnectEndpoint(senderEndpointId)
                                }
                            }
                            return@withContext
                        }
                        if (cappedAvatar != null) {
                            avatarCache[packet.playerId] = cappedAvatar
                        }

                        val existingSeat = peerSeatByPlayerId[packet.playerId]
                        // Seat reclaim (P1-7/P1-8, H3 two-phase): playerId
                        // is visible to the room, so it alone never
                        // reclaims a seat. Same-endpoint re-hello (profile
                        // update) is token-free. A new endpoint first
                        // sends a token-free JoinHello; the host answers
                        // with a SEAT_RECLAIM_CHALLENGE naming its hostId
                        // and the guest presents the token only if that
                        // hostId matches the one bound to its token — a
                        // same-name spoofed host never receives it.
                        if (existingSeat != null) {
                            val sameEndpoint = senderEndpointId != null &&
                                nearbyEndpointBySeat[existingSeat] == senderEndpointId
                            if (!sameEndpoint && packet.reclaimToken.isNullOrBlank()) {
                                if (senderEndpointId != null) {
                                    nearbyBluetoothManager.sendJsonTo(
                                        senderEndpointId,
                                        DakSyncCodec.encodeSeatReclaimChallenge(
                                            hostId = localPlayerId,
                                            seat = existingSeat,
                                        ),
                                    )
                                }
                                return@withContext
                            }
                            val tokenOk = BluetoothProtocol.reclaimTokenMatchesAny(
                                packet.reclaimToken,
                                bluetoothReclaimHashBySeat[existingSeat],
                                bluetoothReclaimPrevHashBySeat[existingSeat],
                            )
                            if (!sameEndpoint && !tokenOk) {
                                if (senderEndpointId != null) {
                                    nearbyBluetoothManager.sendJsonTo(
                                        senderEndpointId,
                                        DakSyncCodec.encodeJoinRejected(
                                            "That seat is held for its original player. Rejoin from the same phone that held the seat.",
                                        ),
                                    )
                                    viewModelScope.launch {
                                        delay(250L)
                                        nearbyBluetoothManager.disconnectEndpoint(senderEndpointId)
                                    }
                                }
                                return@withContext
                            }
                        }
                        var promotedBotSeat: SeatId? = null
                        val seatToAssign = existingSeat ?: run {
                            val candidates = listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST, SeatId.SOUTH)
                                .filter { it != room.localSeat && it !in room.botSeats && it !in remoteHumanSeats }
                            candidates.firstOrNull() ?: run {
                                // Auto-promote: default 2+2 format seated only
                                // ONE guest while UI promised 3 friends.
                                // In the lobby, a further approved guest
                                // takes a bot seat and format becomes 4H.
                                if (curr.phase == GamePhase.TITLE) {
                                    listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST, SeatId.SOUTH)
                                        .firstOrNull { it != room.localSeat && it in room.botSeats && it !in remoteHumanSeats }
                                        ?.also { promotedBotSeat = it }
                                } else {
                                    null
                                }
                            }
                        }
                        if (seatToAssign == null) {
                            // Full table: answer clearly instead of the old
                            // silent drop, which left the guest spinning on
                            // "connecting" until the stall watchdog fired.
                            if (senderEndpointId != null) {
                                nearbyBluetoothManager.sendJsonTo(
                                    senderEndpointId,
                                    DakSyncCodec.encodeJoinRejected(
                                        "This table is full — all human seats are taken. Ask the host to change the format or free a seat, then try again.",
                                    ),
                                )
                                viewModelScope.launch {
                                    delay(250L)
                                    nearbyBluetoothManager.disconnectEndpoint(senderEndpointId)
                                }
                            }
                            return@withContext
                        }

                        peerSeatByPlayerId[packet.playerId] = seatToAssign
                        playerIdBySeat[seatToAssign] = packet.playerId
                        if (senderEndpointId != null) {
                            nearbyEndpointBySeat[seatToAssign] = senderEndpointId
                            // Issue (or rotate) the reclaim token, unicast
                            // to this endpoint only — never broadcast.
                            val freshToken = BluetoothProtocol.generateReclaimToken()
                            bluetoothReclaimHashBySeat[seatToAssign]?.let { oldHash ->
                                bluetoothReclaimPrevHashBySeat[seatToAssign] = oldHash
                            }
                            bluetoothReclaimHashBySeat[seatToAssign] =
                                BluetoothProtocol.reclaimTokenHash(freshToken)
                            nearbyBluetoothManager.sendJsonTo(
                                senderEndpointId,
                                DakSyncCodec.encodeSeatToken(
                                    seatToAssign,
                                    freshToken,
                                    hostId = localPlayerId,
                                ),
                            )
                        }
                        remoteHumanSeats.add(seatToAssign)
                        cancelPeerDisconnectGrace(seatToAssign)
                        // Keep advertising during the match: stopping and
                        // restarting Nearby advertising while endpoints are
                        // connected can be refused (OUT_OF_ORDER), which
                        // broke rejoin. Full-table joins are rejected at
                        // seat assignment instead.

                        _uiState.update { state ->
                            val updatedSeats = state.privateRoom.joinedSeats + (seatToAssign to cleanPeerName)
                            val updatedPresence = state.privateRoom.peerPresence + (seatToAssign to true)
                            val updatedNames = state.playerNames + (seatToAssign to cleanPeerName)
                            val resolvedAvatar = cappedAvatar ?: avatarCache[packet.playerId]
                            val updatedAvatars = state.seatAvatarBase64.toMutableMap().apply {
                                if (!resolvedAvatar.isNullOrBlank()) put(seatToAssign, resolvedAvatar)
                                else remove(seatToAssign)
                            }
                            val updatedJoinedAvatars = state.privateRoom.joinedAvatarBase64.toMutableMap().apply {
                                if (!resolvedAvatar.isNullOrBlank()) put(seatToAssign, resolvedAvatar)
                                else remove(seatToAssign)
                            }
                            val initialPing = if (seatToAssign in state.peerPingMs) state.peerPingMs else (state.peerPingMs + (seatToAssign to 65))
                            state.copy(
                                playerNames = updatedNames,
                                seatAvatarBase64 = updatedAvatars,
                                peerOnlineStatus = updatedPresence,
                                peerPingMs = initialPing,
                                remoteHumanSeats = remoteHumanSeats.toSet(),
                                privateRoom = state.privateRoom.copy(
                                    format = if (promotedBotSeat != null) PrivateFormat.FOUR_FRIENDS else state.privateRoom.format,
                                    botSeats = if (promotedBotSeat != null) state.privateRoom.botSeats - promotedBotSeat!! else state.privateRoom.botSeats,
                                    joinedSeats = updatedSeats,
                                    peerPresence = updatedPresence,
                                    joinedAvatarBase64 = updatedJoinedAvatars,
                                    connectedPeerCount = remoteHumanSeats.size,
                                    statusMessage = "$cleanPeerName joined (${remoteHumanSeats.size} connected)",
                                )
                            )
                        }
                        broadcastPeerLobbySync()
                        if (_uiState.value.phase != GamePhase.TITLE) {
                            // Rejoin/reconnect snapshot rebuild for
                            // exactly this seat (proxy already cleared
                            // by cancelPeerDisconnectGrace above).
                            sendSnapshotToGuest(
                                seatToAssign,
                                senderEndpointId,
                                force = true,
                            )
                        }
                    }
                    is DakSyncCodec.ClientPacket.MoveSeat -> {
                        val curr = _uiState.value
                        if (!curr.privateRoom.isHost || curr.phase != GamePhase.TITLE) return@withContext
                        val verifiedFrom = senderEndpointId?.let { ep ->
                            nearbyEndpointBySeat.entries.firstOrNull { it.value == ep }?.key
                        } ?: return@withContext
                        if (packet.fromSeat != verifiedFrom) return@withContext
                        val targetOccupiedByHuman = packet.toSeat in curr.privateRoom.joinedSeats &&
                            packet.toSeat !in curr.privateRoom.botSeats
                        if (!targetOccupiedByHuman && verifiedFrom != packet.toSeat) {
                            moveOrSwapNearbySeatAsHost(verifiedFrom, packet.toSeat)
                            broadcastPeerLobbySync()
                        }
                    }
                    is DakSyncCodec.ClientPacket.SwapRequest -> {
                        val curr = _uiState.value
                        if (!curr.privateRoom.isHost || curr.phase != GamePhase.TITLE) return@withContext
                        val senderSeat = senderEndpointId?.let { ep ->
                            nearbyEndpointBySeat.entries.firstOrNull { it.value == ep }?.key
                        }
                        if (senderSeat == null || senderSeat != packet.fromSeat) return@withContext
                        // Record before showing/forwarding (M6).
                        recordPendingBluetoothSwap(
                            packet.requestId,
                            packet.fromSeat,
                            packet.toSeat,
                        )
                        if (packet.toSeat == curr.localSeat) {
                            _uiState.update {
                                it.copy(
                                    privateRoom = it.privateRoom.copy(
                                        pendingSwapRequest = PendingSeatSwapRequest(
                                            requestId = packet.requestId,
                                            fromSeat = packet.fromSeat,
                                            toSeat = packet.toSeat,
                                            fromPlayerId = packet.fromPlayerId,
                                            fromPlayerName = packet.fromPlayerName,
                                        )
                                    )
                                )
                            }
                        } else {
                            nearbyEndpointBySeat[packet.toSeat]?.let { targetEp ->
                                val fwd = DakSyncCodec.encodeClientPacket(packet)
                                nearbyBluetoothManager.sendJsonTo(targetEp, fwd)
                            }
                        }
                    }
                    is DakSyncCodec.ClientPacket.SwapResponse -> {
                        val curr = _uiState.value
                        if (!curr.privateRoom.isHost || curr.phase != GamePhase.TITLE) return@withContext
                        val senderSeat = senderEndpointId?.let { ep ->
                            nearbyEndpointBySeat.entries.firstOrNull { it.value == ep }?.key
                        }
                        if (senderSeat == null || senderSeat != packet.toSeat) return@withContext
                        // Only a response to a swap this host actually
                        // sent/forwarded, unexpired, consumed once (M6) —
                        // an unsolicited SwapResponse swaps nothing.
                        val pendingOk = consumePendingBluetoothSwap(
                            requestId = packet.requestId,
                            fromSeat = packet.fromSeat,
                            toSeat = packet.toSeat,
                            senderSeat = senderSeat,
                        )
                        if (!pendingOk) return@withContext
                        if (packet.accepted) {
                            swapNearbySeatsAsHost(packet.fromSeat, packet.toSeat)
                            broadcastPeerLobbySync()
                        }
                    }
                    is DakSyncCodec.ClientPacket.Bid -> {
                        applyGuestMove(packet, clientSeq, senderEndpointId, senderPlayerId, "Invalid bid") {
                            submitBidAction(packet.seat, BidActionType.BID, packet.amount)
                        }
                    }
                    is DakSyncCodec.ClientPacket.Pass -> {
                        applyGuestMove(packet, clientSeq, senderEndpointId, senderPlayerId, "Pass not allowed") {
                            submitBidAction(packet.seat, BidActionType.PASS)
                        }
                    }
                    is DakSyncCodec.ClientPacket.HideTrump -> {
                        applyGuestMove(packet, clientSeq, senderEndpointId, senderPlayerId, "Hide trump rejected") {
                            commitHiddenTrump(packet.seat, packet.cardId)
                        }
                    }
                    is DakSyncCodec.ClientPacket.PlayCard -> {
                        applyGuestMove(packet, clientSeq, senderEndpointId, senderPlayerId, "Card play rejected") {
                            playCard(packet.seat, packet.cardId)
                        }
                    }
                    is DakSyncCodec.ClientPacket.ShowTrump -> {
                        applyGuestMove(packet, clientSeq, senderEndpointId, senderPlayerId, "Show trump rejected") {
                            triggerShowTrump(packet.seat)
                        }
                    }
                    is DakSyncCodec.ClientPacket.QuickChat -> {
                        val senderSeat = if (senderEndpointId != null) {
                            nearbyEndpointBySeat.entries.firstOrNull { it.value == senderEndpointId }?.key
                        } else {
                            packet.seat
                        }
                        if (senderSeat != null && senderSeat != _uiState.value.localSeat) {
                            showSeatReaction(senderSeat, packet.text)
                        }
                    }
                    is DakSyncCodec.ClientPacket.RematchVote -> {
                        val curr = _uiState.value
                        if (!curr.privateRoom.isHost || curr.phase != GamePhase.MATCH_OVER) return@withContext
                        val senderSeat = if (senderEndpointId != null) {
                            nearbyEndpointBySeat.entries.firstOrNull { it.value == senderEndpointId }?.key
                                ?: return@withContext
                        } else {
                            packet.seat
                        }
                        val isNewVote = senderSeat !in curr.rematchRequestedBySeats
                        _uiState.update { state ->
                            state.copy(rematchRequestedBySeats = state.rematchRequestedBySeats + senderSeat)
                        }
                        if (isNewVote) {
                            showSeatReaction(senderSeat, "Rematch! 🔥")
                            broadcastAuthoritativeStateIfNeeded()
                        }
                    }
                    is DakSyncCodec.ClientPacket.ResyncRequest -> {
                        val curr = _uiState.value
                        if (!curr.privateRoom.isHost) return@withContext
                        if (curr.phase == GamePhase.TITLE) return@withContext
                        // Sender seat from transport identity only:
                        // Bluetooth endpoint map, online uid-derived
                        // seat (packet.seat already rewritten above).
                        val senderSeat = if (senderEndpointId != null) {
                            nearbyEndpointBySeat.entries
                                .firstOrNull { it.value == senderEndpointId }?.key
                                ?: return@withContext
                        } else {
                            packet.seat
                        }
                        if (senderSeat == curr.localSeat ||
                            senderSeat in curr.privateRoom.botSeats ||
                            senderSeat !in remoteHumanSeats
                        ) {
                            return@withContext
                        }
                        if (curr.privateRoom.channel ==
                            PrivateChannel.ONLINE_ROOM &&
                            !OnlineProtocol.isPacketFromSeat(
                                playerIdBySeat.toMap(),
                                senderPlayerId,
                                senderSeat,
                            )
                        ) {
                            return@withContext
                        }
                        // A returning player regains control: proxy
                        // stops before the snapshot is built.
                        cancelPeerDisconnectGrace(senderSeat)
                        sendSnapshotToGuest(senderSeat, senderEndpointId)
                    }
                }
            }
        }
    }

    /**
     * Host-side gate for one guest move packet. Returns null when the move may
     * be applied, otherwise the exact reason the guest should be shown.
     * No state changes here: the pure engine stays the final authority, and
     * a `false` from the apply call still rejects the move (fallback reason).
     */
    private fun guestMoveRejectionReason(
        packet: DakSyncCodec.ClientPacket,
        senderEndpointId: String?,
        senderPlayerId: String?,
    ): String? {
        val curr = _uiState.value
        val room = curr.privateRoom
        if (!room.isHost) return "Only the host applies moves"
        val seat = when (packet) {
            is DakSyncCodec.ClientPacket.Bid -> packet.seat
            is DakSyncCodec.ClientPacket.Pass -> packet.seat
            is DakSyncCodec.ClientPacket.HideTrump -> packet.seat
            is DakSyncCodec.ClientPacket.PlayCard -> packet.seat
            is DakSyncCodec.ClientPacket.ShowTrump -> packet.seat
            else -> return "Unknown move"
        }
        // A guest may only move for its own seat: never the host's seat or a bot seat.
        if (seat == room.localSeat) return "That seat belongs to the host"
        if (seat in room.botSeats) return "Bots move on the host"
        if (seat !in remoteHumanSeats && seat !in room.joinedSeats) return "Seat not in this room"
        // Bluetooth: the sender endpoint must be the one the host seated there.
        if (senderEndpointId != null) {
            val expectedEndpoint = nearbyEndpointBySeat[seat]
            if (expectedEndpoint == null || expectedEndpoint != senderEndpointId) {
                return "Move not from your seat"
            }
        } else if (room.channel == PrivateChannel.BLUETOOTH_NEARBY) {
            return "Move not from your seat"
        }
        // Online: sender identity is the uid from the lastAction/{uid}
        // path and must be exactly the uid seated here. An empty or
        // mismatched identity never bypasses the check (P0-4).
        if (room.channel == PrivateChannel.ONLINE_ROOM) {
            if (!OnlineProtocol.isPacketFromSeat(playerIdBySeat.toMap(), senderPlayerId, seat)) {
                return "Move not from your seat"
            }
        } else {
            val expectedPlayerId = playerIdBySeat[seat]
            if (expectedPlayerId == null || senderPlayerId.isNullOrBlank() ||
                expectedPlayerId != senderPlayerId
            ) {
                return "Move not from your seat"
            }
        }
        when (packet) {
            is DakSyncCodec.ClientPacket.Bid -> {
                if (curr.phase != GamePhase.BIDDING) return "Bidding is over"
                val expectedSeat = SeatId.fromIndex((curr.dealerSeat.seatIndex + 1 + curr.currentBidderIndex) and 3)
                if (seat != expectedSeat) return "Not your turn to bid"
                if (packet.amount !in 7..13) return "Bid must be between 7 and 13"
                val highest = curr.highestBid
                if (highest != null && packet.amount <= highest) return "Bid must be higher than $highest"
            }
            is DakSyncCodec.ClientPacket.Pass -> {
                if (curr.phase != GamePhase.BIDDING) return "Bidding is over"
                val expectedSeat = SeatId.fromIndex((curr.dealerSeat.seatIndex + 1 + curr.currentBidderIndex) and 3)
                if (seat != expectedSeat) return "Not your turn to bid"
            }
            is DakSyncCodec.ClientPacket.HideTrump -> {
                if (curr.phase != GamePhase.HIDE_TRUMP) return "Not time to hide trump"
                if (curr.highestBidder != seat) return "Only the highest bidder hides trump"
                if (curr.hands[seat].orEmpty().none { it.id == packet.cardId }) return "That card is not in your hand"
            }
            is DakSyncCodec.ClientPacket.PlayCard -> {
                if (curr.phase != GamePhase.TRICK_PLAY) return "Not time to play a card"
                if (curr.activeTurnSeat != seat) return "Not your turn to play"
                if (curr.isTrickResolving || curr.trickResolution != null || curr.trump.isAnimatingReveal) {
                    return "Wait for the trick to finish"
                }
                if (seat.seatIndex in curr.centerTrickCards) return "You already played this trick"
                val legal = DakRulesAndAi.getLegalCards(curr.hands[seat].orEmpty(), curr.leadSuit, curr.trump, seat)
                if (legal.none { it.id == packet.cardId }) {
                    return if (curr.hands[seat].orEmpty().none { it.id == packet.cardId }) {
                        "That card is not in your hand"
                    } else {
                        "You must follow suit"
                    }
                }
            }
            is DakSyncCodec.ClientPacket.ShowTrump -> {
                if (curr.phase != GamePhase.TRICK_PLAY) return "Not time to show trump"
                // Turn check parity with PlayCard: only the seat to move
                // may reveal (the pure engine also rejects, but the guest
                // deserves the exact reason, and a void non-turn guest
                // must not force a reveal out of turn).
                if (curr.activeTurnSeat != seat) return "Not your turn to show trump"
                if (curr.isTrickResolving || curr.trickResolution != null || curr.trump.isAnimatingReveal) {
                    return "Wait for the trick to finish"
                }
                if (seat.seatIndex in curr.centerTrickCards) return "You already played this trick"
                if (curr.trump.isRevealed) return "Trump is already revealed"
                if (!DakRulesAndAi.canTriggerShowTrump(curr.hands[seat].orEmpty(), curr.leadSuit, curr.trump)) {
                    return "You cannot show trump now"
                }
            }
            else -> return "Unknown move"
        }
        return null
    }

    /**
     * Host-side entry point for one guest move packet: validate (seat, turn,
     * legality) without any state change, apply through the same engine path
     * the host's own moves use, reject with the exact reason on failure, and
     * broadcast the updated authoritative state to every client on success.
     */
    private fun applyGuestMove(
        packet: DakSyncCodec.ClientPacket,
        clientSeq: Long,
        senderEndpointId: String?,
        senderPlayerId: String?,
        fallbackReason: String,
        apply: () -> Boolean,
    ) {
        val seat = when (packet) {
            is DakSyncCodec.ClientPacket.Bid -> packet.seat
            is DakSyncCodec.ClientPacket.Pass -> packet.seat
            is DakSyncCodec.ClientPacket.HideTrump -> packet.seat
            is DakSyncCodec.ClientPacket.PlayCard -> packet.seat
            is DakSyncCodec.ClientPacket.ShowTrump -> packet.seat
            else -> return
        }
        val reason = guestMoveRejectionReason(packet, senderEndpointId, senderPlayerId)
        if (reason != null) {
            notifyClientActionRejected(seat, clientSeq, senderEndpointId, reason)
            return
        }
        if (!apply()) {
            notifyClientActionRejected(seat, clientSeq, senderEndpointId, fallbackReason)
            return
        }
        broadcastAuthoritativeStateIfNeeded()
    }

    /**
     * Guest-side receipt of an ACTION_REJECTED packet (Bluetooth direct message
     * or Online `actionRejections` node): drop the optimistic move, restore
     * the turn UI, and show the host's exact reason. Stale rejections (a seq
     * that is not the move currently in flight) are ignored so a late packet
     * can never roll back a newer move. The reason is written to
     * `privateRoom.errorMessage`, which MainActivity surfaces as a Toast;
     * it is cleared first so a repeated identical reason still shows.
     */
    private fun handleActionRejectedJson(json: String) {
        enqueueGuestInbound(GuestInbound.Rejection(json))
    }

    private fun handleActionRejectedJsonNow(json: String) {
        lastHostActivityElapsedMs = SystemClock.elapsedRealtime()
        val rej = DakSyncCodec.decodeActionRejected(json) ?: return
        if (rej.seat != _uiState.value.localSeat) return
        if (rej.rejectedSeq != 0L && _uiState.value.pendingActionSeq != 0L &&
            rej.rejectedSeq != _uiState.value.pendingActionSeq
        ) return
        pendingAckTimeoutJob?.cancel()
        val rollback = optimisticRollbackState
        optimisticRollbackState = null
        _uiState.update { curr ->
            val base = rollback ?: curr
            base.copy(
                isWaitingForHostAck = false,
                pendingActionSeq = 0L,
                privateRoom = base.privateRoom.copy(errorMessage = null),
            )
        }
        _uiState.update { curr ->
            curr.copy(privateRoom = curr.privateRoom.copy(errorMessage = rej.reason))
        }
    }

    private fun notifyClientActionRejected(
        seat: SeatId,
        clientSeq: Long,
        senderEndpointId: String?,
        reason: String,
    ) {
        if (!isActiveMultiplayerHost()) return
        val room = _uiState.value.privateRoom
        if (room.channel == PrivateChannel.BLUETOOTH_NEARBY) {
            val targetEndpoint = senderEndpointId ?: nearbyEndpointBySeat[seat]
            if (targetEndpoint != null) {
                val msg = DakSyncCodec.encodeActionRejected(seat, clientSeq, reason)
                nearbyBluetoothManager.sendJsonTo(targetEndpoint, msg)
            }
        } else if (room.channel == PrivateChannel.ONLINE_ROOM) {
            val targetUid = playerIdBySeat[seat]?.takeIf { it.isNotBlank() }
            if (OnlineProtocol.isValidRoomCode(room.roomCode) && targetUid != null) {
                // M9 coalesce: at most one rejection write per seat per
                // second. A flooding guest's invalid packets (already
                // token-bucketed in OnlineRoomManager) must not amplify
                // into unbounded rejection writes.
                val nowMs = SystemClock.elapsedRealtime()
                val lastSent = lastRejectionSentMsBySeat[seat] ?: 0L
                if (OnlineProtocol.rateGateOk(lastSent, nowMs, 1_000L)) {
                    lastRejectionSentMsBySeat[seat] = nowMs
                    onlineRoomManager.sendActionRejected(
                        room.roomCode,
                        targetUid,
                        seat,
                        clientSeq,
                        reason,
                    )
                }
            }
            // M9: checkpoint resync after a rejection at most once per
            // 3s globally, not once per invalid packet. The rejection
            // itself rolls the guest back; the checkpoint is a heal.
            val nowMs = SystemClock.elapsedRealtime()
            if (OnlineProtocol.rateGateOk(lastRejectionBroadcastMs, nowMs, 3_000L)) {
                lastRejectionBroadcastMs = nowMs
                broadcastAuthoritativeStateIfNeeded()
            }
            return
        }
        broadcastAuthoritativeStateIfNeeded()
    }

    private fun broadcastPeerLobbySync() {
        val stateNow = _uiState.value
        val room = stateNow.privateRoom
        if (!room.isHost || !room.isConnected) return
        val mySeat = room.localSeat
        val avatars = room.joinedAvatarBase64.toMutableMap().apply {
            stateNow.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { put(mySeat, it) }
        }
        // Unicast per guest (P1-7): each guest learns only its OWN
        // playerId->seat assignment (plus the host's), never every
        // guest's playerId. No endpoint = no send (fail closed).
        val endpointSnapshot = nearbyEndpointBySeat.toMap()
        val playerIdSnapshot = playerIdBySeat.toMap()
        viewModelScope.launch(bgCodecDispatcher) {
            when (room.channel) {
                PrivateChannel.BLUETOOTH_NEARBY -> {
                    endpointSnapshot.forEach { (seat, endpointId) ->
                        val assigned = mutableMapOf(localPlayerId to mySeat)
                        playerIdSnapshot[seat]?.let { assigned[it] = seat }
                        val payload = DakSyncCodec.LobbySyncPayload(
                            format = room.format,
                            teamXName = room.teamXName,
                            teamYName = room.teamYName,
                            joinedSeats = room.joinedSeats,
                            presence = room.peerPresence,
                            assignedSeatsByPlayerId = assigned,
                            seatAvatars = avatars,
                            botSeats = room.botSeats,
                            hostSeat = mySeat,
                            hostId = localPlayerId,
                        )
                        val fullJson = DakSyncCodec.encodeLobbySync(payload)
                        // Nearby BYTES cap is 32,768B; four avatar
                        // thumbnails alone can exceed it, and the send
                        // then failed silently — the rejoining guest
                        // never got its lobby sync. Avatars are cached
                        // on guests, so drop them when oversized.
                        val jsonToSend = if (
                            BluetoothProtocol.payloadFitsNearby(
                                fullJson.toByteArray(Charsets.UTF_8).size,
                            )
                        ) {
                            fullJson
                        } else {
                            DakSyncCodec.encodeLobbySync(
                                payload.copy(seatAvatars = emptyMap()),
                            )
                        }
                        nearbyBluetoothManager.sendJsonTo(endpointId, jsonToSend)
                    }
                }
                PrivateChannel.ONLINE_ROOM -> Unit
            }
        }
    }

    /**
     * Host -> guests move emission, BEFORE local animation delays.
     *
     * Both channels (P0-1 online, H2 Bluetooth): the deal seed and the
     * hidden trump card must never reach guests — a Bluetooth guest with
     * the seed could reconstruct every hand and the hidden trump before
     * reveal. StartRound/SelectTrump/RevealTrump are translated to
     * redacted authority moves and each guest's own cards are delivered
     * separately by private unicast (online `private/{uid}`, Bluetooth
     * per-endpoint):
     * - StartRound  -> RoundDeal with NO cards (names/teams/target only)
     * - SelectTrump -> HideTrump (seat only) + Wave23Deal with NO cards
     * - RevealTrump -> ShowTrump with the card (legitimate reveal)
     * Bid/Pass/PlayCard/CollectTrick carry no secret and stay as compact
     * EngineAction packets.
     */
    private fun emitEngineActionMove(action: EngineAction) {
        if (!isActiveMultiplayerHost()) return
        val room = _uiState.value.privateRoom
        run {
            when (action) {
                is EngineAction.StartRound -> {
                    val state = _uiState.value
                    emitAuthorityMove(
                        DakSyncCodec.AuthorityMove.RoundDeal(
                            round = action.roundNumber,
                            dealerIndex = action.dealerSeat,
                            hostSeatIndex = state.localSeat.seatIndex,
                            keepHistory = action.keepHistory,
                            wave1BySeatIndex = emptyMap(),
                            playerNamesBySeatIndex = state.playerNames
                                .mapKeys { it.key.seatIndex },
                            teamXName = state.teamNames[TeamId.X] ?: "Team X",
                            teamYName = state.teamNames[TeamId.Y] ?: "Team Y",
                            remoteHumanIndices = remoteHumanSeats.map { it.seatIndex }.toSet(),
                            seq = hostMoveSeq.incrementAndGet(),
                            targetScore = if (action.targetScore > 0) {
                                action.targetScore
                            } else {
                                state.matchTargetScore
                            },
                        ),
                    )
                    distributePrivateHands()
                    return
                }
                is EngineAction.SelectTrump -> {
                    emitAuthorityMove(
                        DakSyncCodec.AuthorityMove.HideTrump(
                            seatIndex = action.seat,
                            seq = hostMoveSeq.incrementAndGet(),
                        ),
                    )
                    emitAuthorityMove(
                        DakSyncCodec.AuthorityMove.Wave23Deal(
                            round = _uiState.value.roundNumber,
                            cards32 = emptyList(),
                            seq = hostMoveSeq.incrementAndGet(),
                        ),
                    )
                    distributePrivateHands()
                    return
                }
                is EngineAction.RevealTrump -> {
                    val hiddenCard = _pureState.value.hiddenTrumpCard
                        ?: _uiState.value.trump.hiddenCard?.takeIf { it.id != "hidden-masked" }
                    if (hiddenCard != null) {
                        emitAuthorityMove(
                            DakSyncCodec.AuthorityMove.ShowTrump(
                                seatIndex = action.seat,
                                hiddenCardCode = DakSyncCodec.encodeShortCardCode(hiddenCard),
                                seq = hostMoveSeq.incrementAndGet(),
                            ),
                        )
                        return
                    }
                }
                else -> Unit
            }
        }
        val seq = hostMoveSeq.incrementAndGet()
        viewModelScope.launch(bgCodecDispatcher) {
            val json = DakSyncCodec.encodeEngineAction(action, seq = seq)
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                        onlineRoomManager.appendMove(room.roomCode, seq, json)
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY -> {
                    nearbyBluetoothManager.broadcastJson(json)
                }
            }
        }
    }

    private fun emitAuthorityMove(move: DakSyncCodec.AuthorityMove) {
        if (!isActiveMultiplayerHost()) return
        val room = _uiState.value.privateRoom
        viewModelScope.launch(bgCodecDispatcher) {
            val json = DakSyncCodec.encodeAuthorityMove(move)
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                        onlineRoomManager.appendMove(room.roomCode, move.seq, json)
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY -> {
                    nearbyBluetoothManager.broadcastJson(json)
                }
            }
        }
    }

    /** Escrow JSON for the current authoritative (pure) state, or "" to clear. */
    private fun currentEscrowJson(state: DakUiState, moveSeq: Long, stateSeq: Long): String {
        if (state.phase == GamePhase.TITLE || state.phase == GamePhase.MATCH_OVER) return ""
        val pure = _pureState.value
        // History/score from the authoritative pure state so the escrow
        // snapshot passes the same consistency validation as an offline
        // save on decode. A migrated/restarted host's pure history can lag
        // the UI history it inherited from the public checkpoint (H4);
        // writing that lagging history would make the fresh escrow fail
        // decode validation (history size / cumulative mismatch) and
        // re-trigger escrow loss at the next migration, so fall back to
        // the UI history whenever the pure one is not the complete
        // sequence for this round.
        val pureHistoryComplete =
            pure.roundHistory.map { it.roundNumber } ==
                (1 until state.roundNumber).toList() ||
                pure.roundHistory.map { it.roundNumber } ==
                (1..state.roundNumber).toList()
        val escrowState = applyPureStateToUiStateInstant(state, pure, state.localSeat).copy(
            roundHistory = if (!pureHistoryComplete) {
                state.roundHistory
            } else pure.roundHistory.map { h ->
                RoundHistoryEntry(
                    roundNumber = h.roundNumber,
                    bid = h.bid,
                    callingTeam = if (h.callingTeam == 0) TeamId.X else TeamId.Y,
                    trumpSuit = h.trumpSuit,
                    deltaX = h.deltaTeam0,
                    deltaY = h.deltaTeam1,
                )
            },
            lastRoundScore = pure.lastRoundSummary?.let { sum ->
                RoundScoreResult(
                    callingTeam = if (sum.callingTeam == 0) TeamId.X else TeamId.Y,
                    oppositeTeam = if (sum.oppositeTeam == 0) TeamId.X else TeamId.Y,
                    bid = sum.bid,
                    callingTricks = sum.callingTricks,
                    oppositeTricks = sum.oppositeTricks,
                    deltaX = sum.deltaTeam0,
                    deltaY = sum.deltaTeam1,
                    trumpSuit = sum.trumpSuit,
                )
            } ?: state.lastRoundScore,
        )
        return DakSyncCodec.encodeHostEscrow(
            state = escrowState,
            deckQueue = pure.deckQueue,
            moveSeq = moveSeq,
            stateSeq = stateSeq,
            extras = currentSaveExtras(escrowState),
        )
    }

    /**
     * Deal-time private distribution (host, both channels — H2): every
     * guest human seat gets exactly its own hand by private unicast
     * (online under `private/{uid}`, Bluetooth to that seat's endpoint
     * only), taken from the pure authoritative state (full wave-1 /
     * post-trump hands even while the host UI is still animating the
     * deal). Online also writes a fresh escrow snapshot. Bluetooth is
     * fail-closed: a seat with no endpoint gets nothing broadcast, and
     * its sent-signature is forgotten so the hand is re-sent unicast
     * when the guest reconnects and reclaims its seat.
     */
    /**
     * M12: confirm online hand signatures only after the write
     * succeeds. [sigByUid] is what this write carried; a seat whose
     * pending signature has since moved on (newer write in flight)
     * keeps the newer pending value instead of being marked sent
     * with the older hand.
     */
    private fun confirmPrivateHandSigs(sigByUid: Map<String, Pair<SeatId, String>>, writtenUids: Set<String>) {
        for (uid in writtenUids) {
            val (seat, sig) = sigByUid[uid] ?: continue
            if (pendingHandSigBySeat[seat] == sig) {
                pendingHandSigBySeat.remove(seat)
                lastBroadcastHandSigBySeat[seat] = sig
            }
        }
    }

    private fun distributePrivateHands() {
        // Escrow-null host: never overwrite private hands with empty ones.
        if (!authoritativeHandsKnown) return
        val state = _uiState.value
        val room = state.privateRoom
        val pure = _pureState.value
        val humanSeats = remoteHumanSeats.toSet()
        when (room.channel) {
            PrivateChannel.ONLINE_ROOM -> {
                if (!OnlineProtocol.isValidRoomCode(room.roomCode)) return
                // M12: fresh monotonic hand version for this deal, so
                // guests can drop any stale replay of the previous hand.
                val handVersion = hostStateSeq.incrementAndGet()
                val handsByUid = mutableMapOf<String, String>()
                val sigByUid = mutableMapOf<String, Pair<SeatId, String>>()
                for (seat in humanSeats) {
                    val uid = playerIdBySeat[seat]?.takeIf { it.isNotBlank() } ?: continue
                    val cards = pure.hands[seat.seatIndex].orEmpty()
                    handsByUid[uid] = DakSyncCodec.encodePrivateHand(
                        seat, cards, state.roundNumber, handVersion,
                    )
                    val sig = "${state.roundNumber}:${cards.joinToString(",") { it.id }}"
                    pendingHandSigBySeat[seat] = sig
                    sigByUid[uid] = seat to sig
                }
                val escrowJson =
                    currentEscrowJson(state, hostMoveSeq.get(), handVersion)
                viewModelScope.launch(bgCodecDispatcher) {
                    onlineRoomManager.writePrivateDistribution(
                        room.roomCode,
                        handsByUid,
                        escrowJson,
                    ) { writtenUids ->
                        confirmPrivateHandSigs(sigByUid, writtenUids)
                    }
                }
            }
            PrivateChannel.BLUETOOTH_NEARBY -> {
                val handVersion = hostStateSeq.incrementAndGet()
                val endpointSnapshot = nearbyEndpointBySeat.toMap()
                val handsByEndpoint = mutableMapOf<String, String>()
                for (seat in humanSeats) {
                    val endpointId = endpointSnapshot[seat]
                    if (endpointId == null) {
                        // Fail closed: never broadcast a private hand.
                        lastBroadcastHandSigBySeat.remove(seat)
                        continue
                    }
                    val cards = pure.hands[seat.seatIndex].orEmpty()
                    handsByEndpoint[endpointId] = DakSyncCodec.encodePrivateHand(
                        seat, cards, state.roundNumber, handVersion,
                    )
                    lastBroadcastHandSigBySeat[seat] =
                        "${state.roundNumber}:${cards.joinToString(",") { it.id }}"
                }
                // Queued on the same serial codec dispatcher as the
                // redacted authority moves, so RoundDeal/HideTrump/Wave23
                // reach the guest before its private hand.
                viewModelScope.launch(bgCodecDispatcher) {
                    handsByEndpoint.forEach { (endpointId, handJson) ->
                        nearbyBluetoothManager.sendJsonTo(endpointId, handJson)
                    }
                }
            }
        }
    }

    /**
     * Full snapshot rebuild for one guest (item 2): sanitized public
     * checkpoint (center trick, turn, phase, scores, trump masked
     * unless revealed, absolute turn deadline, static meta) followed
     * by that seat's own private hand only — never another seat's
     * hand, the hidden trump card/suit, or any seed. Bluetooth is
     * unicast to the seat's endpoint on the serial codec dispatcher
     * (wire order vs queued moves/checkpoints preserved); online the
     * shared checkpoint is snapshot-targeted at the seat so only it
     * rebases its move floor. Rate-limited per seat.
     */
    private fun sendSnapshotToGuest(
        seat: SeatId,
        senderEndpointId: String? = null,
        force: Boolean = false,
    ) {
        if (!isActiveMultiplayerHost()) return
        val curr = _uiState.value
        if (curr.phase == GamePhase.TITLE) return
        val btEndpointId = if (
            curr.privateRoom.channel == PrivateChannel.BLUETOOTH_NEARBY
        ) {
            senderEndpointId ?: nearbyEndpointBySeat[seat] ?: return
        } else {
            null
        }
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val lastSentMs = lastSnapshotSentMsBySeat[seat] ?: 0L
        if (!force &&
            nowElapsedMs - lastSentMs <
            OnlineProtocol.SNAPSHOT_RESPONSE_MIN_INTERVAL_MS
        ) {
            return
        }
        lastSnapshotSentMsBySeat[seat] = nowElapsedMs
        when (curr.privateRoom.channel) {
            PrivateChannel.ONLINE_ROOM -> {
                broadcastAuthoritativeStateIfNeeded(
                    includeStaticMeta = true,
                    snapshotSeat = seat,
                )
            }
            PrivateChannel.BLUETOOTH_NEARBY -> {
                val endpointId = btEndpointId ?: return
                viewModelScope.launch(bgCodecDispatcher) {
                    if (!isActiveMultiplayerHost()) return@launch
                    val nextSeq = hostStateSeq.incrementAndGet()
                    val humanSeatsSnapshot = remoteHumanSeats.toSet()
                    _uiState.update {
                        it.copy(
                            stateSeq = nextSeq,
                            remoteHumanSeats = humanSeatsSnapshot,
                        )
                    }
                    val state = _uiState.value
                    val publicJson = DakSyncCodec.encodeSanitizedPublicState(
                        state = state,
                        includeStaticMeta = true,
                        hostClockMs = currentAuthorityTimeMs(
                            PrivateChannel.BLUETOOTH_NEARBY,
                        ),
                        moveSeq = hostMoveSeq.get(),
                        proxySeats = proxySeats.toSet(),
                        snapshotSeat = seat,
                    )
                    nearbyBluetoothManager.sendJsonTo(endpointId, publicJson)
                    if (authoritativeHandsKnown) {
                        val cards = _pureState.value.hands[seat.seatIndex]
                            .orEmpty()
                        lastBroadcastHandSigBySeat[seat] =
                            "${state.roundNumber}:" +
                            cards.joinToString(",") { it.id }
                        nearbyBluetoothManager.sendJsonTo(
                            endpointId,
                            DakSyncCodec.encodePrivateHand(
                                seat = seat,
                                cards = cards,
                                round = state.roundNumber,
                                handVersion = nextSeq,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun broadcastAuthoritativeStateIfNeeded(
        includeStaticMeta: Boolean = false,
        snapshotSeat: SeatId? = null,
        snapshotAll: Boolean = false,
        proxySeatsOverride: Set<SeatId>? = null,
    ) {
        if (!isActiveMultiplayerHost()) return
        if (!authoritativeHandsKnown) {
            lastBroadcastHandSigBySeat.clear()
            pendingHandSigBySeat.clear()
        }
        val nextSeq = hostStateSeq.incrementAndGet()
        val currentMoveSeq = hostMoveSeq.get()
        val humanSeatsSnapshot = remoteHumanSeats.toSet()
        _uiState.update { it.copy(stateSeq = nextSeq, remoteHumanSeats = humanSeatsSnapshot) }
        val state = _uiState.value
        val room = state.privateRoom
        val endpointSnapshot = nearbyEndpointBySeat.toMap()
        val hostClockMs = currentAuthorityTimeMs(room.channel)
        val pureSnapshot = _pureState.value
        val escrowJson = if (room.channel == PrivateChannel.ONLINE_ROOM &&
            authoritativeHandsKnown
        ) {
            currentEscrowJson(state, currentMoveSeq, nextSeq)
        } else {
            // null = leave escrow/private material untouched (preserve).
            null
        }

        viewModelScope.launch(bgCodecDispatcher) {
            val publicJson = DakSyncCodec.encodeSanitizedPublicState(
                state = state,
                includeStaticMeta = includeStaticMeta,
                hostClockMs = hostClockMs,
                moveSeq = currentMoveSeq,
                proxySeats = proxySeatsOverride ?: proxySeats.toSet(),
                snapshotSeat = snapshotSeat,
                snapshotAll = snapshotAll,
            )
            val changedHandsBySeat = mutableMapOf<SeatId, String>()
            val changedSigBySeat = mutableMapOf<SeatId, String>()
            for (seat in SeatId.entries) {
                // Private hands come from the pure authoritative state on
                // both channels (H2), never a mid-animation UI hand: a
                // partial wave hand would shrink a guest's already
                // delivered full hand until the next checkpoint.
                val cards = pureSnapshot.hands[seat.seatIndex].orEmpty()
                val sig = "${state.roundNumber}:${cards.joinToString(",") { it.id }}"
                if (includeStaticMeta || lastBroadcastHandSigBySeat[seat] != sig) {
                    // M12: online signature is confirmed only on write
                    // success (below); Bluetooth has no ack, so it is
                    // marked on unicast enqueue as before.
                    if (room.channel == PrivateChannel.ONLINE_ROOM) {
                        pendingHandSigBySeat[seat] = sig
                    } else {
                        lastBroadcastHandSigBySeat[seat] = sig
                    }
                    changedSigBySeat[seat] = sig
                    changedHandsBySeat[seat] = DakSyncCodec.encodePrivateHand(
                        seat, cards, state.roundNumber, handVersion = nextSeq,
                    )
                }
            }

            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                        // Each guest's hand goes only to their own uid node;
                        // bot/host seats have no private node (escrow covers
                        // host migration).
                        val handsByUid = mutableMapOf<String, String>()
                        val sigByUid = mutableMapOf<String, Pair<SeatId, String>>()
                        for ((seat, handJson) in if (authoritativeHandsKnown) {
                            changedHandsBySeat
                        } else {
                            emptyMap()
                        }) {
                            if (seat !in humanSeatsSnapshot) continue
                            val uid = playerIdBySeat[seat]?.takeIf { it.isNotBlank() }
                                ?: continue
                            handsByUid[uid] = handJson
                            changedSigBySeat[seat]?.let { sig -> sigByUid[uid] = seat to sig }
                        }
                        onlineRoomManager.broadcastSanitizedState(
                            code = room.roomCode,
                            publicStateJson = publicJson,
                            changedPrivateHandsByUid = handsByUid,
                            escrowJson = escrowJson,
                        ) { writtenUids ->
                            confirmPrivateHandSigs(sigByUid, writtenUids)
                        }
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY -> {
                    nearbyBluetoothManager.broadcastJson(publicJson)
                    humanSeatsSnapshot.forEach { seat ->
                        val handJson = changedHandsBySeat[seat] ?: return@forEach
                        val endpointId = endpointSnapshot[seat]
                        if (endpointId != null) {
                            nearbyBluetoothManager.sendJsonTo(endpointId, handJson)
                        } else {
                            // Fail closed (P1-7): a private hand is NEVER
                            // broadcast as a fallback. Forget the sent
                            // signature so it is re-sent unicast when the
                            // guest reconnects and reclaims its seat.
                            lastBroadcastHandSigBySeat.remove(seat)
                        }
                    }
                }
            }
        }
    }

    private fun sendClientPacket(packet: DakSyncCodec.ClientPacket) {
        val snapshot = _uiState.value
        val room = snapshot.privateRoom
        val clientSeq = snapshot.stateSeq
        lastClientActionElapsedMs = SystemClock.elapsedRealtime()
        val sentTs = if (room.channel == PrivateChannel.ONLINE_ROOM) onlineRoomManager.currentServerTimeMs() else 0L
        // Informational only online: the host derives identity from the
        // lastAction/{uid} path and ignores this field (P0-4).
        val senderId = if (room.channel == PrivateChannel.ONLINE_ROOM) {
            onlineId()
        } else {
            localPlayerId
        }
        viewModelScope.launch(bgCodecDispatcher) {
            val json = DakSyncCodec.encodeClientPacket(
                packet = packet,
                sentServerTs = sentTs,
                clientStateSeq = clientSeq,
                senderPlayerId = senderId,
            )
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                        onlineRoomManager.sendPacket(room.roomCode, json)
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY -> nearbyBluetoothManager.broadcastJson(json)
            }
        }
    }

    /**
     * The resume prompt must be honest: a saved match that no longer
     * decodes (corrupt-but-plausible save) is cleared and reported here,
     * on the home screen, instead of offering a resume that silently
     * starts a new match when tapped.
     */
    private fun maybeValidateSavedOfflineMatch(hasSaved: Boolean) {
        if (!hasSaved || _uiState.value.phase != GamePhase.TITLE) return
        viewModelScope.launch(bgCodecDispatcher) {
            val json = prefsRepo.loadOfflineMatchJson() ?: return@launch
            val hash = json.hashCode()
            if (hash == validatedSavedMatchJsonHash) return@launch
            validatedSavedMatchJsonHash = hash
            val decoded = DakSyncCodec.decodeFullOfflineMatch(json, _uiState.value)
            if (decoded == null) {
                // Clear only if the save on disk is still the corrupt one
                // (a fresh match may have written a new snapshot since).
                enqueueOfflineSaveOp {
                    val current = prefsRepo.loadOfflineMatchJson()
                    if (current?.hashCode() == hash) {
                        prefsRepo.clearOfflineMatch()
                    } else {
                        true
                    }
                }
                withContext(Dispatchers.Main.immediate) {
                    if (_uiState.value.phase == GamePhase.TITLE) {
                        _uiState.update { curr ->
                            curr.copy(
                                hasSavedOfflineMatch = false,
                                offlineResumePromptOpen = false,
                                privateRoom = curr.privateRoom.copy(
                                    errorMessage = "The saved match was damaged and could not be resumed.",
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun onHomeOfflineClicked() {
        sfx.haptic(12)
        if (_uiState.value.hasSavedOfflineMatch) {
            _uiState.update { it.copy(offlineResumePromptOpen = true) }
        } else {
            // No saved offline match to resume, so this is always a brand
            // new match. Force-fresh so scores/history/dealer from a
            // finished offline or private match can never carry over and
            // start the "new" match already at/over target.
            startOfflineMatch(forceFresh = true)
        }
    }

    fun dismissOfflineResumePrompt() {
        _uiState.update { it.copy(offlineResumePromptOpen = false) }
    }

    fun startNewOfflineMatchClearingSave() {
        sfx.haptic(14)
        _uiState.update {
            it.copy(
                offlineResumePromptOpen = false,
                cumulativePoints = mapOf(TeamId.X to 0, TeamId.Y to 0),
                roundHistory = emptyList(),
            )
        }
        enqueueClearOfflineMatch(alsoResetProgress = true)
        startOfflineMatch(forceFresh = true)
    }

    fun resumeSavedOfflineMatch() {
        sfx.haptic(14)
        _uiState.update { it.copy(offlineResumePromptOpen = false) }
        viewModelScope.launch(bgCodecDispatcher) {
            val json = prefsRepo.loadOfflineMatchJson()
            val restored = json?.takeIf { it.isNotBlank() }
                ?.let { DakSyncCodec.decodeFullOfflineMatch(it, _uiState.value) }
            if (restored == null) {
                // Honest failure: tell the player the save was damaged
                // instead of silently starting a new match.
                enqueueClearOfflineMatch()
                withContext(Dispatchers.Main.immediate) {
                    _uiState.update { curr ->
                        curr.copy(
                            hasSavedOfflineMatch = false,
                            privateRoom = curr.privateRoom.copy(
                                errorMessage = "The saved match was damaged and could not be resumed. Starting a new match.",
                            ),
                        )
                    }
                    startOfflineMatch(forceFresh = true)
                }
                return@launch
            }
            val decodedState = restored.state
            val extras = restored.extras
            val target = decodedState.matchTargetScore
            val scoreX = decodedState.cumulativePoints[TeamId.X] ?: 0
            val scoreY = decodedState.cumulativePoints[TeamId.Y] ?: 0
            val targetReached = (scoreX >= target || scoreY >= target) && scoreX != scoreY
            // A repaired trick-13 summary that reached the target is a
            // finished match whose result was never shown: show it (as
            // MATCH_OVER) and record stats exactly once — never silently
            // discard it into a fresh match. Any other already-won
            // snapshot is stale and is cleared.
            val finishedSummary = decodedState.phase == GamePhase.ROUND_SUMMARY && targetReached
            if (targetReached && !finishedSummary) {
                enqueueClearOfflineMatch(alsoResetProgress = true)
                withContext(Dispatchers.Main.immediate) {
                    startOfflineMatch(forceFresh = true)
                }
                return@launch
            }
            withContext(Dispatchers.Main.immediate) {
                cancelActiveJobs()
                disconnectPrivateRoom(keepInputs = true)
                deckQueue = restored.deckQueue.toMutableList()
                val winnerTeam = if (finishedSummary) {
                    if (scoreX > scoreY) TeamId.X else TeamId.Y
                } else {
                    null
                }
                val restoredState = decodedState.copy(
                    phase = if (finishedSummary) GamePhase.MATCH_OVER else decodedState.phase,
                    matchWinnerTeam = winnerTeam,
                    hasSavedOfflineMatch = true,
                    isPaused = false,
                    offlinePauseMenuOpen = false,
                    offlineResumePromptOpen = false,
                )
                _uiState.value = restoredState
                _pureState.value = syncPureStateFromUiState(restoredState, deckQueue)
                // Restore card memory exactly (solver + void inference
                // keep working after resume); legacy saves without a
                // persisted history rebuild from the last/current trick.
                if (extras.hasPlayedHistory) {
                    roundCardMemory.restore(
                        plays = extras.playedHistory.map { it.seat to it.card },
                        voids = extras.showTrumpVoids,
                    )
                } else {
                    roundCardMemory.reset()
                    val lastTrickPlays = restoredState.lastCompletedTrick?.plays.orEmpty()
                    lastTrickPlays.forEachIndexed { index, play ->
                        roundCardMemory.recordPlay(
                            play.seat,
                            play.card,
                            if (index == 0) null else lastTrickPlays.first().card.suit,
                        )
                    }
                    restoredState.currentTrickPlays.forEachIndexed { index, play ->
                        roundCardMemory.recordPlay(
                            play.seat,
                            play.card,
                            if (index == 0) null else restoredState.leadSuit,
                        )
                    }
                }
                // Daily Clean-Trump flag survives kill/resume, including a
                // trump trick lost in the very trick that was repaired.
                lostTrumpTrickInCurrentMatch = extras.lostTrumpTrick ||
                    run {
                        val lt = restoredState.lastCompletedTrick
                        val trumpSuit = restoredState.trump.suit
                        lt != null && restoredState.trump.isRevealed && trumpSuit != null &&
                            lt.winningTeam != restoredState.localSeat.team &&
                            lt.plays.any { it.card.suit == trumpSuit }
                    }
                statsRecordedForRound = extras.statsRecordedRound
                hasRecordedCurrentMatchStats = extras.matchStatsRecorded
                pausedTurnRemainingMs = 20_000L
                if (finishedSummary && winnerTeam != null) {
                    val score = restoredState.lastRoundScore
                    if (score != null) {
                        recordRoundStatsOnce(
                            roundNumber = restoredState.roundNumber,
                            callingTeam = score.callingTeam,
                            bid = score.bid,
                            callingTricks = score.callingTricks,
                            oppositeTricks = score.oppositeTricks,
                            localSeat = restoredState.localSeat,
                            partnerName = resolvePartnerDisplayName(restoredState),
                        )
                    }
                    recordMatchStatsOnce(
                        didWin = winnerTeam == restoredState.localSeat.team,
                        pointsEarned = if (restoredState.localSeat.team == TeamId.X) scoreX else scoreY,
                        partnerName = resolvePartnerDisplayName(restoredState),
                    )
                    // Persist the recorded-flags summary so a second kill /
                    // resume shows the result again without double-counting.
                    val summaryState = decodedState.copy(hasSavedOfflineMatch = true)
                    val deckSnap = deckQueue.toList()
                    enqueueOfflineSaveOp {
                        prefsRepo.saveOfflineMatchJson(encodeOfflineSave(summaryState, deckSnap))
                    }
                }
                when (restoredState.phase) {
                    GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY ->
                        activateTurnTimerAndAi()
                    else -> Unit // ROUND_SUMMARY / MATCH_OVER: buttons drive on
                }
            }
        }
    }

    fun pauseOfflineMatch() {
        val curr = _uiState.value
        if (curr.matchMode != MatchMode.OFFLINE || curr.phase == GamePhase.TITLE || curr.phase == GamePhase.ROUND_SUMMARY) return
        val elapsed = if (curr.turnStartTimestamp > 0L) (System.currentTimeMillis() - curr.turnStartTimestamp).coerceAtLeast(0L) else 0L
        pausedTurnRemainingMs = (20_000L - elapsed).coerceIn(1_500L, 20_000L)
        autoPlayJob?.cancel()
        countdownTickJob?.cancel()
        botTurnJob?.cancel()
        _uiState.update {
            it.copy(
                isPaused = true,
                offlinePauseMenuOpen = true,
                turnTimer = null,
            )
        }
        autoSaveOfflineMatchAsync()
    }

    fun resumeOfflineMatch() {
        val curr = _uiState.value
        if (!curr.isPaused) {
            _uiState.update { it.copy(offlinePauseMenuOpen = false) }
            return
        }
        _uiState.update { it.copy(isPaused = false, offlinePauseMenuOpen = false) }
        if (curr.phase in setOf(GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY)) {
            activateTurnTimerAndAi(durationMs = pausedTurnRemainingMs)
            pausedTurnRemainingMs = 20_000L
        }
    }

    fun saveAndExitOfflineMatch() {
        sfx.haptic(12)
        val curr = _uiState.value.copy(isPaused = false, offlinePauseMenuOpen = false)
        val deckSnap = deckQueue.toList()
        cancelActiveJobs()
        if (curr.matchMode == MatchMode.OFFLINE && curr.phase != GamePhase.TITLE &&
            !DakSyncCodec.isTransientOfflineSaveState(curr)
        ) {
            // Transient states (trick resolution, deal waves 2-3, trump
            // flip) are persisted too — decode repair completes them, so
            // the last move / trump choice cannot be replayed. Only a
            // finished match is cleared instead of saved.
            val target = curr.matchTargetScore.coerceIn(15, 500)
            val scoreX = curr.cumulativePoints[TeamId.X] ?: 0
            val scoreY = curr.cumulativePoints[TeamId.Y] ?: 0
            val alreadyWon = curr.phase == GamePhase.MATCH_OVER ||
                curr.matchWinnerTeam != null ||
                ((scoreX >= target || scoreY >= target) && scoreX != scoreY &&
                    curr.phase != GamePhase.ROUND_SUMMARY)
            if (alreadyWon) {
                enqueueClearOfflineMatch(alsoResetProgress = true)
            } else {
                val json = encodeOfflineSave(curr, deckSnap)
                enqueueOfflineSaveOp { prefsRepo.saveOfflineMatchJson(json) }
            }
        }
        returnToHome()
    }

    fun restartOfflineMatch() {
        sfx.haptic(16)
        cancelActiveJobs()
        enqueueClearOfflineMatch(alsoResetProgress = true)
        _uiState.update {
            it.copy(
                isPaused = false,
                offlinePauseMenuOpen = false,
                cumulativePoints = mapOf(TeamId.X to 0, TeamId.Y to 0),
                roundHistory = emptyList(),
            )
        }
        startOfflineMatch(forceFresh = true)
    }

    fun onAppBackgrounded() {
        sfx.pauseMusic()
        val curr = _uiState.value
        if (curr.matchMode == MatchMode.OFFLINE && curr.phase != GamePhase.TITLE && curr.phase != GamePhase.MATCH_OVER) {
            autoSaveOfflineMatchAsync()
        }
    }

    private fun autoSaveOfflineMatchAsync() {
        val curr = _uiState.value
        if (curr.matchMode != MatchMode.OFFLINE || curr.phase == GamePhase.TITLE || curr.phase == GamePhase.MATCH_OVER) return
        // Only mid wave-1 (partial hands, complete snapshot already on
        // disk) is skipped. Trick resolution / deal waves 2-3 / trump
        // flip snapshots are persisted and repaired deterministically on
        // decode, closing the last-move and trump-repick replay exploits.
        if (DakSyncCodec.isTransientOfflineSaveState(curr)) return
        val deckSnap = deckQueue.toList()
        val json = encodeOfflineSave(curr, deckSnap)
        enqueueOfflineSaveOp { prefsRepo.saveOfflineMatchJson(json) }
    }

    /**
     * Extras persisted alongside every offline snapshot / host escrow.
     * The play history is only attached when its count exactly matches
     * the state being saved; a mismatch (some path missed a recordPlay)
     * degrades to a legacy-style save instead of an invalid one.
     */
    private fun currentSaveExtras(state: DakUiState): DakSyncCodec.OfflineSaveExtras {
        val plays = roundCardMemory.exportPlays()
        val expectedPlays = when (state.phase) {
            GamePhase.TRICK_PLAY ->
                if (state.trickNumber in 1..13) {
                    4 * (state.trickNumber - 1) + state.currentTrickPlays.size
                } else {
                    -1
                }
            GamePhase.ROUND_SUMMARY -> 52
            else -> 0
        }
        val historyMatches = plays.size == expectedPlays
        return DakSyncCodec.OfflineSaveExtras(
            playedHistory = if (historyMatches) {
                plays.map { (seat, card) -> TrickPlay(seat, card) }
            } else {
                emptyList()
            },
            showTrumpVoids = roundCardMemory.exportShowTrumpVoids(),
            lostTrumpTrick = lostTrumpTrickInCurrentMatch,
            statsRecordedRound = statsRecordedForRound,
            matchStatsRecorded = hasRecordedCurrentMatchStats,
            hasPlayedHistory = historyMatches,
        )
    }

    private fun encodeOfflineSave(state: DakUiState, deck: List<Card>): String =
        DakSyncCodec.encodeFullOfflineMatch(state, deck, currentSaveExtras(state))

    /**
     * Runs an offline save/clear operation in strict enqueue order and
     * surfaces write failures once instead of silently dropping them.
     */
    private fun enqueueOfflineSaveOp(op: suspend () -> Boolean) {
        viewModelScope.launch(bgCodecDispatcher) {
            val ok = offlineSaveMutex.withLock { op() }
            if (!ok && !offlineSaveFailureToastShown) {
                offlineSaveFailureToastShown = true
                withContext(Dispatchers.Main.immediate) {
                    _uiState.update { curr ->
                        curr.copy(
                            privateRoom = curr.privateRoom.copy(
                                errorMessage = "Could not save the match on this device. " +
                                    "Progress may not resume after closing the app.",
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun enqueueClearOfflineMatch(alsoResetProgress: Boolean = false) {
        enqueueOfflineSaveOp {
            val cleared = prefsRepo.clearOfflineMatch()
            if (alsoResetProgress) prefsRepo.resetMatchProgress()
            cleared
        }
    }

    fun startOfflineMatch(forceFresh: Boolean = false) {
        sfx.haptic(16)
        disconnectPrivateRoom(keepInputs = true)
        val curr = _uiState.value
        val myName = curr.localPlayerName.trim()
        val names = mapOf(
            SeatId.SOUTH to myName,
            SeatId.WEST to "Bot",
            SeatId.NORTH to "Bot",
            SeatId.EAST to "Bot",
        )
        startRound(
            roundNumber = if (forceFresh) 1 else curr.roundHistory.size + 1,
            dealerSeat = if (forceFresh) SeatId.SOUTH else curr.dealerSeat,
            mode = MatchMode.OFFLINE,
            names = names,
            teams = curr.teamNames,
            keepHistory = !forceFresh,
        )
    }

    fun startPrivateMatch() {
        // Single-flight start: only from the lobby, only once. A
        // double-tap previously re-dealt (new seed) over the first
        // deal and re-marked the match started.
        if (_uiState.value.phase != GamePhase.TITLE) return
        if (!startMatchInFlight.compareAndSet(false, true)) return
        try {
            startPrivateMatchLocked()
        } finally {
            startMatchInFlight.set(false)
        }
    }

    private fun startPrivateMatchLocked() {
        sfx.haptic(16)
        val curr = _uiState.value
        val room = curr.privateRoom
        val mySeat = room.localSeat
        val myName = curr.localPlayerName.trim()
        if (room.channel == PrivateChannel.ONLINE_ROOM && room.isHost && room.isConnected && OnlineProtocol.isValidRoomCode(room.roomCode)) {
            prefsRepo.saveActiveOnlineSessionSync(
                roomCode = room.roomCode,
                playerId = onlineId(),
                seat = mySeat,
                teamId = mySeat.team,
                isHost = true,
            )
            onlineRoomManager.markMatchStarted(room.roomCode, onlineId())
        } else if (room.channel == PrivateChannel.BLUETOOTH_NEARBY && room.isHost) {
            // Keep advertising so a disconnected guest can rejoin.
        }
        val names = SeatId.entries.associateWith { seat ->
            when {
                seat == mySeat -> room.joinedSeats[seat]?.takeIf { it.isNotBlank() && it != "You" } ?: myName
                seat in room.botSeats -> "Bot"
                else -> room.joinedSeats[seat]?.takeIf { it.isNotBlank() } ?: "Bot"
            }
        }
        val teams = mapOf(
            TeamId.X to room.teamXName.ifBlank { "Team X" },
            TeamId.Y to room.teamYName.ifBlank { "Team Y" },
        )
        val mergedAvatars = room.joinedAvatarBase64.toMutableMap().apply {
            curr.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { put(mySeat, it) }
        }
        remoteHumanSeats.clear()
        room.joinedSeats.keys.forEach { s ->
            if (s != mySeat && s !in room.botSeats) {
                remoteHumanSeats.add(s)
            }
        }
        _uiState.update {
            it.copy(
                localSeat = mySeat,
                seatAvatarBase64 = mergedAvatars,
                remoteHumanSeats = remoteHumanSeats.toSet(),
                privateRoom = it.privateRoom.copy(
                    hostSeat = mySeat,
                    hostId = if (room.channel == PrivateChannel.ONLINE_ROOM) {
                        onlineId()
                    } else {
                        localPlayerId
                    },
                    pendingSwapRequest = null,
                ),
            )
        }
        startRound(
            roundNumber = 1,
            dealerSeat = SeatId.SOUTH,
            mode = MatchMode.PRIVATE,
            names = names,
            teams = teams,
            keepHistory = false,
        )
    }

    fun startNextRound() {
        if (isRemoteClient() || _uiState.value.phase != GamePhase.ROUND_SUMMARY) return
        if (!startMatchInFlight.compareAndSet(false, true)) return
        try {
            startNextRoundLocked()
        } finally {
            startMatchInFlight.set(false)
        }
    }

    private fun startNextRoundLocked() {
        if (isRemoteClient() || _uiState.value.phase != GamePhase.ROUND_SUMMARY) return
        sfx.haptic(14)
        val curr = _uiState.value
        // A summary that reached the target is a finished match, never a
        // next round (repaired trick-13 summaries land here).
        val scoreX = curr.cumulativePoints[TeamId.X] ?: 0
        val scoreY = curr.cumulativePoints[TeamId.Y] ?: 0
        if ((scoreX >= curr.matchTargetScore || scoreY >= curr.matchTargetScore) &&
            scoreX != scoreY
        ) {
            _uiState.update {
                it.copy(
                    phase = GamePhase.MATCH_OVER,
                    matchWinnerTeam = if (scoreX > scoreY) TeamId.X else TeamId.Y,
                )
            }
            return
        }
        startRound(
            roundNumber = curr.roundNumber + 1,
            dealerSeat = curr.dealerSeat.nextRightSeat(),
            mode = curr.matchMode,
            names = curr.playerNames,
            teams = curr.teamNames,
            keepHistory = true,
        )
    }

    fun rematchCurrentMatch() {
        if (_uiState.value.phase != GamePhase.MATCH_OVER) return
        if (isRemoteClient()) {
            requestRematch()
            return
        }
        sfx.hapticTurnOrReveal()
        cancelActiveJobs()
        hasRecordedCurrentMatchStats = false
        lostTrumpTrickInCurrentMatch = false
        statsRecordedForRound = 0
        val curr = _uiState.value
        if (curr.matchMode == MatchMode.OFFLINE) {
            enqueueClearOfflineMatch(alsoResetProgress = true)
        } else if (curr.privateRoom.channel == PrivateChannel.ONLINE_ROOM && OnlineProtocol.isValidRoomCode(curr.privateRoom.roomCode)) {
            prefsRepo.saveActiveOnlineSessionSync(
                roomCode = curr.privateRoom.roomCode,
                playerId = onlineId(),
                seat = curr.localSeat,
                teamId = curr.localSeat.team,
                isHost = curr.privateRoom.isHost,
            )
            viewModelScope.launch {
                prefsRepo.saveActiveOnlineSession(
                    roomCode = curr.privateRoom.roomCode,
                    playerId = onlineId(),
                    seat = curr.localSeat,
                    isHost = curr.privateRoom.isHost,
                )
            }
        }
        startRound(
            roundNumber = 1,
            dealerSeat = SeatId.SOUTH,
            mode = curr.matchMode,
            names = curr.playerNames,
            teams = curr.teamNames,
            keepHistory = false,
        )
    }

    fun requestRematch() {
        val curr = _uiState.value
        if (!isRemoteClient() || curr.phase != GamePhase.MATCH_OVER) return
        sfx.hapticClick()
        _uiState.update { state ->
            state.copy(rematchRequestedBySeats = state.rematchRequestedBySeats + state.localSeat)
        }
        sendClientPacket(DakSyncCodec.ClientPacket.RematchVote(curr.localSeat))
    }

    fun resetMatch() {
        if (isRemoteClient()) return
        sfx.haptic(16)
        cancelActiveJobs()
        hasRecordedCurrentMatchStats = false
        lostTrumpTrickInCurrentMatch = false
        statsRecordedForRound = 0
        enqueueClearOfflineMatch(alsoResetProgress = true)

        val curr = _uiState.value
        if (curr.phase == GamePhase.TITLE) {
            _uiState.update {
                it.copy(
                    cumulativePoints = mapOf(TeamId.X to 0, TeamId.Y to 0),
                    roundHistory = emptyList(),
                    matchWinnerTeam = null,
                    rematchRequestedBySeats = emptySet(),
                )
            }
        } else {
            startRound(
                roundNumber = 1,
                dealerSeat = SeatId.SOUTH,
                mode = curr.matchMode,
                names = curr.playerNames,
                teams = curr.teamNames,
                keepHistory = false,
            )
        }
    }

    fun resetLocalStats() {
        viewModelScope.launch {
            prefsRepo.resetLocalStats()
            _uiState.update { state ->
                state.copy(
                    matchesPlayed = 0,
                    matchesWon = 0,
                    currentWinStreak = 0,
                    bestWinStreak = 0,
                    totalPoints = 0,
                    careerRoundsCompleted = 0,
                    careerTricksWon = 0,
                    partnerMatchCounts = emptyMap(),
                    leaderboardEntries = emptyList(),
                    dailyChallenge = state.dailyChallenge.copy(
                        progress = 0,
                        completedStreak = 0,
                        totalCompletedDays = 0,
                    ),
                )
            }
        }
    }

    fun returnToHome() {
        sfx.haptic(10)
        // Single funnel for EVERY Home exit (Pause-modal Home, Back
        // confirmation dialog, Match Over Home button): stop the offline
        // loop first so no bot move, deal, trick sweep or turn sound can
        // fire after the match is gone, then clear transient round state.
        cancelActiveJobs()
        sfx.stopAllSounds()
        // Full teardown on EVERY Home exit (v51), not only from a
        // private match: a lobby/scan/connect attempt that never became
        // PRIVATE, or session remnants after an involuntary disconnect,
        // must not keep transports, jobs, approvals or a live session
        // generation running behind Home. disconnectPrivateRoom
        // invalidates the generation and clears all of it.
        disconnectPrivateRoom(keepInputs = false)
        optimisticRollbackState = null
        offlineUndoSnapshot = null
        deckQueue.clear()
        hasRecordedCurrentMatchStats = false
        lostTrumpTrickInCurrentMatch = false
        statsRecordedForRound = 0
        finishedRoundKey = null
        _uiState.update {
            it.copy(
                phase = GamePhase.TITLE,
                matchMode = MatchMode.OFFLINE,
                localSeat = SeatId.SOUTH,
                activeTurnSeat = null,
                currentBidderSeat = null,
                currentBidderIndex = 0,
                bids = emptyMap(),
                highestBid = null,
                highestBidder = null,
                hands = SeatId.entries.associateWith { emptyList() },
                remainingDeckCount = 52,
                trump = TrumpState(),
                trickNumber = 0,
                leadSuit = null,
                trickResolution = null,
                lastCompletedTrick = null,
                roundTricksWon = mapOf(TeamId.X to 0, TeamId.Y to 0),
                hasUsedOfflineRewardedUndo = false,
                canOfferOfflineRewardedUndo = false,
                turnTimer = null,
                turnStartTimestamp = 0L,
                turnDeadlineEpochMs = 0L,
                stateSeq = 0L,
                pendingActionSeq = 0L,
                isWaitingForHostAck = false,
                isTrickResolving = false,
                isPaused = false,
                offlinePauseMenuOpen = false,
                leaveMatchConfirmOpen = false,
                roundSummaryDeadlineMs = 0L,
                matchWinnerTeam = null,
                rematchRequestedBySeats = emptySet(),
                // Clear finished-match state so Home -> Offline can never
                // resume it as a "next round". A saved offline match is
                // unaffected: resume restores it from disk, and the Home
                // saved-score display is re-read from prefs.
                cumulativePoints = mapOf(TeamId.X to 0, TeamId.Y to 0),
                roundHistory = emptyList(),
                lastRoundScore = null,
                roundNumber = 1,
                dealerSeat = SeatId.SOUTH,
                centerTrickCards = emptyMap(),
                currentTrickPlays = emptyList(),
                dealFlights = emptyList(),
                selectedCardId = null,
                screenshotAlert = null,
                peerOnlineStatus = emptyMap(),
                peerDisconnectDeadlinesMs = emptyMap(),
                peerPingMs = emptyMap(),
                remoteHumanSeats = emptySet(),
            )
        }
    }

    private fun cancelActiveJobs() {
        dealJob?.cancel()
        dealJob = null
        trickResolutionJob?.cancel()
        trickResolutionJob = null
        botTurnJob?.cancel()
        botTurnJob = null
        autoPlayJob?.cancel()
        autoPlayJob = null
        clientAnimJob?.cancel()
        clientAnimJob = null
        countdownTickJob?.cancel()
        countdownTickJob = null
        nextRoundCountdownJob?.cancel()
        nextRoundCountdownJob = null
        screenshotAlertJob?.cancel()
        screenshotAlertJob = null
        pendingAckTimeoutJob?.cancel()
        pendingAckTimeoutJob = null
        clearGuestInboundQueue()
    }

    /** True while the user is still on the game table (Home is phase TITLE). */
    private fun isOnGameTable(): Boolean = _uiState.value.phase != GamePhase.TITLE

    /**
     * True while a bot/auto-play coroutine may keep running: on the table
     * and not paused. Deal / trick-resolution / trump-reveal animations use
     * [isOnGameTable] only — pausing mid-deal or mid-trick must not strand
     * the match, because resume only re-arms the turn timer + AI.
     */
    private fun isMatchLoopAlive(): Boolean {
        val snap = _uiState.value
        return snap.phase != GamePhase.TITLE && !snap.isPaused
    }

    private fun startRound(
        roundNumber: Int,
        dealerSeat: SeatId,
        mode: MatchMode,
        names: Map<SeatId, String>,
        teams: Map<TeamId, String>,
        keepHistory: Boolean,
    ) {
        cancelActiveJobs()
        finishedRoundKey = null
        lastBroadcastHandSigBySeat.clear()
        roundCardMemory.reset()
        offlineUndoSnapshot = null
        if (!keepHistory) {
            hasRecordedCurrentMatchStats = false
            lostTrumpTrickInCurrentMatch = false
            statsRecordedForRound = 0
            val analyticsMode = when (mode) {
                MatchMode.OFFLINE -> "offline"
                MatchMode.PRIVATE -> if (_uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM) {
                    "online_room"
                } else {
                    "bluetooth"
                }
            }
            logAnalyticsEvent(
                "match_started",
                Bundle().apply {
                    putString("mode", analyticsMode)
                },
            )
        }

        // Fresh cryptographically unbiased seed per round. (The old
        // anti-repeat check previewed 5+4+4 packet hands from the raw
        // deck, but the real deal is Stage-1 fair first-five from
        // seed+attempt plus a Stage-2 reshuffle of the remaining 32 —
        // the previewed hands were never dealt, so the check rejected
        // seeds against a fiction. Removed rather than kept misleading;
        // deal fairness rules are unchanged.)
        val chosenSeed = DeckEngine.generateSecureSeed()

        val currSnap = _uiState.value
        val initialScores = if (keepHistory) {
            (currSnap.cumulativePoints[TeamId.X] ?: 0) to (currSnap.cumulativePoints[TeamId.Y] ?: 0)
        } else {
            0 to 0
        }
        val resolvedTarget = normalizeMatchTargetScore(currSnap.matchTargetScore)
        val startAction = EngineAction.StartRound(
            seed = chosenSeed,
            dealerSeat = dealerSeat.seatIndex,
            roundNumber = roundNumber,
            targetScore = resolvedTarget,
            initialTeamScores = initialScores,
            keepHistory = keepHistory,
        )
        val startRes = DakPureEngine.reduce(_pureState.value, startAction) as? EngineResult.Success ?: return
        _pureState.value = startRes.newState
        val roundStartedEvent = startRes.domainEvents.filterIsInstance<DomainEvent.RoundStarted>().first()
        deckQueue = startRes.newState.deckQueue.toMutableList()

        val biddingOrder = DakRulesAndAi.getOrderStartingRightOf(dealerSeat)
        val resolvedLocalSeat = if (mode == MatchMode.OFFLINE) SeatId.SOUTH else _uiState.value.localSeat
        val wave1Map = LinkedHashMap<SeatId, List<Card>>(4).apply {
            for (s in biddingOrder) {
                put(s, roundStartedEvent.wave1Hands[s.seatIndex].orEmpty())
            }
        }

        _uiState.update { curr ->
            curr.copy(
                phase = GamePhase.DEALING_WAVE_1,
                matchMode = mode,
                matchTargetScore = resolvedTarget,
                localSeat = resolvedLocalSeat,
                roundNumber = roundNumber,
                dealerSeat = dealerSeat,
                playerNames = names,
                teamNames = teams,
                hands = SeatId.entries.associateWith { emptyList() },
                remainingDeckCount = 52,
                dealFlights = emptyList(),
                biddingOrder = biddingOrder,
                currentBidderIndex = 0,
                currentBidderSeat = null,
                bids = emptyMap(),
                highestBid = null,
                highestBidder = null,
                activeTurnSeat = null,
                selectedCardId = null,
                trump = TrumpState(),
                trickNumber = 0,
                leadSuit = null,
                centerTrickCards = emptyMap(),
                currentTrickPlays = emptyList(),
                lastCompletedTrick = null,
                trickResolution = null,
                isTrickResolving = false,
                isWaitingForHostAck = false,
                pendingActionSeq = 0L,
                isPaused = false,
                offlinePauseMenuOpen = false,
                roundSummaryDeadlineMs = 0L,
                roundTricksWon = mapOf(TeamId.X to 0, TeamId.Y to 0),
                cumulativePoints = if (keepHistory) curr.cumulativePoints else mapOf(TeamId.X to 0, TeamId.Y to 0),
                roundHistory = if (keepHistory) curr.roundHistory else emptyList(),
                lastRoundScore = null,
                matchWinnerTeam = null,
                rematchRequestedBySeats = if (keepHistory) curr.rematchRequestedBySeats else emptySet(),
                remoteHumanSeats = remoteHumanSeats.toSet(),
                hasUsedOfflineRewardedUndo = if (keepHistory) curr.hasUsedOfflineRewardedUndo else false,
                canOfferOfflineRewardedUndo = false,
                turnTimer = null,
                turnStartTimestamp = 0L,
                turnDeadlineEpochMs = 0L,
            )
        }

        if (mode == MatchMode.PRIVATE && _uiState.value.privateRoom.isHost && _uiState.value.privateRoom.isConnected) {
            val room = _uiState.value.privateRoom
            // Fresh host deal on either channel: hands are authoritative
            // here, so private distribution may run (H2).
            authoritativeHandsKnown = true
            if (room.channel == PrivateChannel.ONLINE_ROOM && OnlineProtocol.isValidRoomCode(room.roomCode)) {
                onlineRoomManager.clearMovesForNewRound(room.roomCode)
                prefsRepo.saveHostDeckBackupSync(DakSyncCodec.encodeDeckList(deckQueue))
            }
            // Move seq stays MONOTONIC across rounds: resetting it here
            // made guests drop the RoundDeal + every later move/checkpoint
            // at their seq gate (seq <= lastApplied), so nobody could play.
            // Broadcast the round-start move BEFORE local deal animation:
            // a redacted RoundDeal on both channels (no seed/cards, H2).
            emitEngineActionMove(startAction)
        }

        if (mode == MatchMode.OFFLINE) {
            // Stable snapshot of the full deal before wave 1 is shown.
            // Autosave skips DEALING_WAVE_1, so this snapshot survives a
            // kill/background during the deal animation and resume returns
            // the exact same hands — no re-roll for a better deal (P1-13).
            val firstBidderSeat = SeatId.fromIndex(roundStartedEvent.firstBidderSeat)
            val snapshotHands = SeatId.entries.associateWith { seat ->
                val hand = wave1Map[seat].orEmpty()
                if (seat == resolvedLocalSeat) DakRulesAndAi.sortHand(hand) else hand
            }
            val snapshot = _uiState.value.copy(
                phase = GamePhase.BIDDING,
                hands = snapshotHands,
                remainingDeckCount = deckQueue.size,
                currentBidderIndex = 0,
                currentBidderSeat = firstBidderSeat,
                activeTurnSeat = firstBidderSeat,
                dealFlights = emptyList(),
            )
            val deckSnap = deckQueue.toList()
            val snapshotJson = encodeOfflineSave(snapshot, deckSnap)
            enqueueOfflineSaveOp { prefsRepo.saveOfflineMatchJson(snapshotJson) }
        }

        // Phase 1: Animate dealing 5 cards per player starting to the right of Dealer
        dealJob = viewModelScope.launch {
            if (!isActive || !isOnGameTable()) return@launch
            animatePreExtractedWave(wave1Map = wave1Map, dealOrder = biddingOrder, cardsPerPlayer = 5, stepMs = 45L)
            if (!isActive || !isOnGameTable()) return@launch
            if (mode == MatchMode.PRIVATE && _uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM && _uiState.value.privateRoom.isHost) {
                prefsRepo.saveHostDeckBackupSync(DakSyncCodec.encodeDeckList(deckQueue))
            }
            val firstBidder = SeatId.fromIndex(roundStartedEvent.firstBidderSeat)
            _uiState.update {
                it.copy(
                    phase = GamePhase.BIDDING,
                    currentBidderIndex = 0,
                    currentBidderSeat = firstBidder,
                    activeTurnSeat = firstBidder,
                    dealFlights = emptyList(),
                )
            }
            activateTurnTimerAndAi()
            broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)
        }
    }

    private suspend fun animatePreExtractedWave(
        wave1Map: Map<SeatId, List<Card>>,
        dealOrder: List<SeatId>,
        cardsPerPlayer: Int,
        stepMs: Long,
    ) {
        val localSeat = _uiState.value.localSeat
        dealOrder.forEachIndexed { seatIdx, seat ->
            val packet = wave1Map[seat].orEmpty()
            if (packet.isEmpty()) return@forEachIndexed
            val flight = DealFlight(
                id = "deal-${System.nanoTime()}-${seat.name}-$cardsPerPlayer",
                toSeat = seat,
                spinDeg = if (seatIdx % 2 == 0) 18f else -18f,
            )
            sfx.playCardDeal()
            _uiState.update { curr ->
                val updatedSeatHand = (curr.hands[seat].orEmpty() + packet).let { list ->
                    if (seat == localSeat) DakRulesAndAi.sortHand(list) else list
                }
                curr.copy(
                    hands = curr.hands + (seat to updatedSeatHand),
                    remainingDeckCount = (curr.remainingDeckCount - packet.size).coerceAtLeast(deckQueue.size),
                    dealFlights = (curr.dealFlights + flight).takeLast(6),
                )
            }
            delay((stepMs * 2.5f).toLong().coerceAtLeast(95L))
            // Left for Home mid-deal: stop dealing into a dead match.
            if (!isOnGameTable()) return
        }
        delay(220L)
        if (!isOnGameTable()) return
        _uiState.update { it.copy(dealFlights = emptyList()) }
    }

    private suspend fun dealCardsWave(dealerSeat: SeatId, cardsPerPlayer: Int, stepMs: Long) {
        val dealOrder = DakRulesAndAi.getOrderStartingRightOf(dealerSeat)
        val localSeat = _uiState.value.localSeat
        dealOrder.forEachIndexed { seatIdx, seat ->
            val takeCount = cardsPerPlayer.coerceAtMost(deckQueue.size)
            if (takeCount <= 0) return@forEachIndexed
            val packet = ArrayList<Card>(takeCount)
            repeat(takeCount) { packet.add(deckQueue.removeAt(0)) }
            val flight = DealFlight(
                id = "deal-${System.nanoTime()}-${seat.name}-$cardsPerPlayer",
                toSeat = seat,
                spinDeg = if (seatIdx % 2 == 0) 18f else -18f,
            )
            sfx.playCardDeal()
            _uiState.update { curr ->
                val updatedSeatHand = (curr.hands[seat].orEmpty() + packet).let { list ->
                    if (seat == localSeat) DakRulesAndAi.sortHand(list) else list
                }
                curr.copy(
                    hands = curr.hands + (seat to updatedSeatHand),
                    remainingDeckCount = deckQueue.size,
                    dealFlights = (curr.dealFlights + flight).takeLast(6),
                )
            }
            delay((stepMs * 2.5f).toLong().coerceAtLeast(95L))
            // Left for Home mid-deal: stop dealing into a dead match.
            if (!isOnGameTable()) return
        }
        delay(220L)
        if (!isOnGameTable()) return
        _uiState.update { it.copy(dealFlights = emptyList()) }
    }

    /**
     * Submits a Bid (7..13) or Pass for `seat` through `DakPureEngine.reduce(...)`.
     * Enforces dealer-last order `(dealer + 1) % 4` -> ... -> `dealerSeat` and Forced-7 if first 3 pass.
     */
    fun submitBidAction(seat: SeatId, action: BidActionType, amount: Int? = null): Boolean {
        if (isRemoteClient()) {
            val curr = _uiState.value
            if (!curr.isHumanBiddingTurn || seat != curr.localSeat) return false
            val mustAutoSeven = (seat == curr.dealerSeat || curr.currentBidderIndex == 3) && curr.highestBid == null
            val resolvedAction = if (mustAutoSeven) BidActionType.BID else action
            val resolvedAmount = if (mustAutoSeven) {
                if (action == BidActionType.BID && amount != null && amount in 7..13) amount else 7
            } else {
                amount
            }
            if (resolvedAction == BidActionType.BID) {
                val bidVal = resolvedAmount ?: return false
                if (bidVal !in 7..13) return false
                if (curr.highestBid != null && bidVal <= curr.highestBid) return false
            }

            sfx.playBidPop()
            sfx.haptic(12)
            countdownTickJob?.cancel()
            optimisticRollbackState = curr
            val entry = BidEntry(
                seat = seat,
                action = resolvedAction,
                amount = if (resolvedAction == BidActionType.BID) resolvedAmount else null,
                isAutoSeven = mustAutoSeven && resolvedAmount == 7,
            )
            val newHighestBid = if (resolvedAction == BidActionType.BID) resolvedAmount else curr.highestBid
            val newHighestBidder = if (resolvedAction == BidActionType.BID) seat else curr.highestBidder
            val nextIdx = curr.currentBidderIndex + 1
            val nextSeat = if (nextIdx >= 4) null else seat.nextRightSeat()
            _uiState.update { prev ->
                prev.copy(
                    bids = prev.bids + (seat to entry),
                    highestBid = if (nextIdx >= 4) (newHighestBid ?: 7) else newHighestBid,
                    highestBidder = if (nextIdx >= 4) (newHighestBidder ?: prev.dealerSeat) else newHighestBidder,
                    currentBidderIndex = nextIdx,
                    currentBidderSeat = nextSeat,
                    activeTurnSeat = nextSeat ?: (newHighestBidder ?: prev.dealerSeat),
                    turnTimer = null,
                    turnDeadlineEpochMs = 0L,
                    pendingActionSeq = curr.stateSeq.coerceAtLeast(1L),
                    isWaitingForHostAck = true,
                )
            }
            schedulePendingAckWatchdog()

            val packet = if (resolvedAction == BidActionType.BID && resolvedAmount != null) {
                DakSyncCodec.ClientPacket.Bid(seat, resolvedAmount)
            } else {
                DakSyncCodec.ClientPacket.Pass(seat)
            }
            sendClientPacket(packet)
            return true
        }

        val curr = _uiState.value
        if (curr.phase != GamePhase.BIDDING) return false
        if (curr.currentBidderIndex !in 0..3) return false
        val expectedSeat = SeatId.fromIndex((curr.dealerSeat.seatIndex + 1 + curr.currentBidderIndex) and 3)
        if (seat != expectedSeat || (curr.currentBidderSeat != null && curr.currentBidderSeat != seat)) {
            return false
        }
        if (_pureState.value.phase != PureGamePhase.BIDDING) {
            _pureState.value = syncPureStateFromUiState(curr, deckQueue)
        }

        val mustAutoSeven = DakPureEngine.isDealerForcedSeven(_pureState.value, seat.seatIndex) ||
            (seat == curr.dealerSeat && curr.currentBidderIndex == 3 && curr.highestBid == null)
        val currentMinBid = if (curr.highestBid == null) 7 else (curr.highestBid + 1)
        val resolvedAction = if (mustAutoSeven) BidActionType.BID else action
        val resolvedAmount = if (mustAutoSeven) {
            if (action == BidActionType.BID && amount != null && amount in 7..13) amount else 7
        } else {
            amount
        }

        val engineAction: EngineAction = if (resolvedAction == BidActionType.BID) {
            val bidVal = resolvedAmount ?: return false
            if (bidVal !in currentMinBid..13) return false
            EngineAction.PlaceBid(seat = seat.seatIndex, bidAmount = bidVal)
        } else {
            EngineAction.PassBid(seat = seat.seatIndex)
        }

        val res = DakPureEngine.reduce(_pureState.value, engineAction)
        if (res is EngineResult.Rejected) return false
        val success = res as EngineResult.Success
        _pureState.value = success.newState

        sfx.playBidPop()
        if (seat == curr.localSeat) sfx.haptic(12)
        autoPlayJob?.cancel()
        countdownTickJob?.cancel()

        // Emit compact < 60B EngineAction ("BID" / "PASS") BEFORE local UI timers/delays
        if (isActiveMultiplayerHost()) {
            emitEngineActionMove(engineAction)
        }

        val entry = BidEntry(
            seat = seat,
            action = resolvedAction,
            amount = if (resolvedAction == BidActionType.BID) resolvedAmount else null,
            isAutoSeven = mustAutoSeven && resolvedAmount == 7,
        )

        val biddingCompleted = success.domainEvents.filterIsInstance<DomainEvent.BiddingCompleted>().firstOrNull()
        if (biddingCompleted != null) {
            val winnerSeat = SeatId.fromIndex(biddingCompleted.highestBidderSeat)
            val finalBid = biddingCompleted.highestBid
            _uiState.update {
                it.copy(
                    bids = it.bids + (seat to entry),
                    highestBid = finalBid,
                    highestBidder = winnerSeat,
                    currentBidderIndex = 4,
                    currentBidderSeat = null,
                    phase = GamePhase.HIDE_TRUMP,
                    activeTurnSeat = winnerSeat,
                    turnTimer = null,
                    turnDeadlineEpochMs = 0L,
                )
            }
            activateTurnTimerAndAi()
            broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)
            autoSaveOfflineMatchAsync()
        } else {
            val nextSeatIdx = success.newState.biddingTurnSeat ?: seat.nextRightSeat().seatIndex
            val nextSeat = SeatId.fromIndex(nextSeatIdx)
            val nextIndex = success.newState.bidTurnIndex
            _uiState.update {
                it.copy(
                    bids = it.bids + (seat to entry),
                    highestBid = success.newState.highestBid,
                    highestBidder = success.newState.highestBidderSeat?.let { idx -> SeatId.fromIndex(idx) },
                    currentBidderIndex = nextIndex,
                    currentBidderSeat = nextSeat,
                    activeTurnSeat = nextSeat,
                )
            }
            activateTurnTimerAndAi()
            autoSaveOfflineMatchAsync()
        }
        return true
    }

    /**
     * Commits 1 card from the highest bidder's 5-card hand as Hidden Trump via `DakPureEngine.reduce(SelectTrump)`,
     * applies deterministic Post-Bid Fair Trump Distribution Guard on the 32 undealt cards,
     * broadcasts `< 60B` `TRUMP` packet immediately BEFORE delays, and animates Wave 2 (4) + Wave 3 (4).
     */
    fun commitHiddenTrump(seat: SeatId, cardId: String): Boolean {
        if (isRemoteClient()) {
            val curr = _uiState.value
            if (!curr.isHumanHideTrumpTurn || seat != curr.localSeat) return false
            val card = curr.hands[seat]?.firstOrNull { it.id == cardId } ?: return false

            sfx.playTrumpHide()
            sfx.haptic(16)
            countdownTickJob?.cancel()
            optimisticRollbackState = curr
            _uiState.update { prev ->
                val remaining = prev.hands[seat].orEmpty().filterNot { it.id == cardId }
                prev.copy(
                    hands = prev.hands + (seat to DakRulesAndAi.sortHand(remaining)),
                    trump = TrumpState(
                        hiddenCard = card,
                        hiddenBy = seat,
                        isRevealed = false,
                        revealedBy = null,
                        revealStage = RevealStage.HIDDEN,
                        isAnimatingReveal = false,
                        cardInCenterSlot = true,
                        suit = card.suit,
                    ),
                    selectedCardId = null,
                    activeTurnSeat = null,
                    turnTimer = null,
                    turnDeadlineEpochMs = 0L,
                    pendingActionSeq = curr.stateSeq.coerceAtLeast(1L),
                    isWaitingForHostAck = true,
                )
            }
            schedulePendingAckWatchdog()
            sendClientPacket(DakSyncCodec.ClientPacket.HideTrump(seat, cardId))
            return true
        }

        val curr = _uiState.value
        if (curr.phase != GamePhase.HIDE_TRUMP || curr.highestBidder != seat) return false
        if (_pureState.value.phase != PureGamePhase.SELECT_TRUMP) {
            _pureState.value = syncPureStateFromUiState(curr, deckQueue)
        }
        val card = _pureState.value.hands[seat.seatIndex]?.firstOrNull { it.id == cardId }
            ?: curr.hands[seat]?.firstOrNull { it.id == cardId }
            ?: return false

        val selectAction = EngineAction.SelectTrump(
            seat = seat.seatIndex,
            suit = card.suit,
            cardId = card.id,
        )
        val res = DakPureEngine.reduce(_pureState.value, selectAction)
        if (res is EngineResult.Rejected) return false
        val success = res as EngineResult.Success
        _pureState.value = success.newState
        val selectedEvent = success.domainEvents.filterIsInstance<DomainEvent.TrumpSelected>().first()
        val guarded32 = selectedEvent.wave2And3Cards
        deckQueue = guarded32.toMutableList()

        sfx.playTrumpHide()
        if (seat == curr.localSeat) sfx.haptic(16)
        autoPlayJob?.cancel()
        countdownTickJob?.cancel()

        // Broadcast BEFORE local animation delays
        if (isActiveMultiplayerHost()) {
            // Both channels (H2): emitEngineActionMove translates this to
            // a redacted HideTrump + Wave23Deal and distributes private
            // hands; the hidden card itself never reaches guests.
            emitEngineActionMove(
                EngineAction.SelectTrump(
                    seat = seat.seatIndex,
                    suit = selectedEvent.trumpSuit,
                    cardId = selectedEvent.hiddenCard.id,
                )
            )
        }

        _uiState.update { prev ->
            val remaining = prev.hands[seat].orEmpty().filterNot { it.id == selectedEvent.hiddenCard.id }
            prev.copy(
                hands = prev.hands + (seat to if (seat == prev.localSeat) DakRulesAndAi.sortHand(remaining) else remaining),
                trump = TrumpState(
                    hiddenCard = selectedEvent.hiddenCard,
                    hiddenBy = seat,
                    isRevealed = false,
                    revealedBy = null,
                    revealedOnTrick = null,
                    currentTrickNumber = 1,
                    revealStage = RevealStage.HIDDEN,
                    isAnimatingReveal = false,
                    cardInCenterSlot = true,
                    suit = selectedEvent.trumpSuit,
                ),
                selectedCardId = null,
                activeTurnSeat = null,
                turnTimer = null,
                turnDeadlineEpochMs = 0L,
            )
        }

        // Persist the trump choice + guarded deck order immediately:
        // killing the app during deal waves 2-3 must resume with this
        // trump and this exact deal, never a re-pick after seeing cards.
        autoSaveOfflineMatchAsync()
        dealJob?.cancel()
        dealJob = viewModelScope.launch {
            if (!isActive || !isOnGameTable()) return@launch
            delay(320L)
            if (!isActive || !isOnGameTable()) return@launch
            _uiState.update { it.copy(phase = GamePhase.DEALING_WAVE_2) }
            dealCardsWave(dealerSeat = _uiState.value.dealerSeat, cardsPerPlayer = 4, stepMs = 45L)

            delay(140L)
            if (!isActive || !isOnGameTable()) return@launch
            _uiState.update { it.copy(phase = GamePhase.DEALING_WAVE_3) }
            dealCardsWave(dealerSeat = _uiState.value.dealerSeat, cardsPerPlayer = 4, stepMs = 45L)
            if (!isActive || !isOnGameTable()) return@launch
            if (_uiState.value.matchMode == MatchMode.PRIVATE &&
                _uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM &&
                _uiState.value.privateRoom.isHost
            ) {
                prefsRepo.saveHostDeckBackupSync(DakSyncCodec.encodeDeckList(deckQueue))
            }

            val firstLeader = SeatId.fromIndex(selectedEvent.firstLeaderSeat)
            _uiState.update {
                it.copy(
                    phase = GamePhase.TRICK_PLAY,
                    trickNumber = 1,
                    leadSuit = null,
                    centerTrickCards = emptyMap(),
                    currentTrickPlays = emptyList(),
                    isTrickResolving = false,
                    isWaitingForHostAck = false,
                    pendingActionSeq = 0L,
                    activeTurnSeat = firstLeader,
                    dealFlights = emptyList(),
                )
            }
            activateTurnTimerAndAi()
            broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)
            autoSaveOfflineMatchAsync()
        }
        return true
    }

    /**
     * Triggers Show Trump via `DakPureEngine.reduce(RevealTrump)`:
     * 1. Validates `triggeredBy` has 0 cards of `leadSuit` (unless auto-revealing at trick 13).
     * 2. Immediately broadcasts `< 60B` `SHOW` packet BEFORE reveal animation delays.
     * 3. Plays center 3D `rotationY` flip -> glide-back animation and returns hidden card to bidder's hand.
     */
    fun triggerShowTrump(triggeredBy: SeatId): Boolean {
        if (isRemoteClient()) {
            val curr = _uiState.value
            if (!curr.isHumanTrickTurn || curr.isWaitingForHostAck || triggeredBy != curr.localSeat) return false
            if (!DakRulesAndAi.canTriggerShowTrump(curr.hands[triggeredBy].orEmpty(), curr.leadSuit, curr.trump)) return false
            sfx.playTrumpReveal()
            sfx.haptic(22)
            countdownTickJob?.cancel()
            optimisticRollbackState = curr
            _uiState.update {
                it.copy(
                    isWaitingForHostAck = true,
                    pendingActionSeq = curr.stateSeq.coerceAtLeast(1L),
                    selectedCardId = null,
                    turnTimer = null,
                    turnDeadlineEpochMs = 0L,
                )
            }
            schedulePendingAckWatchdog()
            lastGuestPlayAppliedAtMs = SystemClock.elapsedRealtime()
            sendClientPacket(DakSyncCodec.ClientPacket.ShowTrump(triggeredBy))
            return true
        }

        val curr = _uiState.value
        if (curr.phase != GamePhase.TRICK_PLAY) return false
        val hiddenCard = curr.trump.hiddenCard ?: _pureState.value.hiddenTrumpCard ?: return false
        val bidderSeat = curr.trump.hiddenBy ?: curr.highestBidder ?: return false
        if (curr.trump.isRevealed) return false

        val isTrick13AutoReveal = curr.trickNumber == 13 && curr.leadSuit == null
        if (!isTrick13AutoReveal) {
            if (_pureState.value.phase != PureGamePhase.PLAYING) {
                _pureState.value = syncPureStateFromUiState(curr, deckQueue)
            }
            val revealAction = EngineAction.RevealTrump(seat = triggeredBy.seatIndex)
            val res = DakPureEngine.reduce(_pureState.value, revealAction)
            if (res is EngineResult.Rejected) return false
            _pureState.value = (res as EngineResult.Success).newState

            roundCardMemory.recordShowTrumpVoid(triggeredBy, curr.leadSuit)
            // Emit compact < 60B SHOW packet BEFORE 620ms flip + 360ms glide-back animations
            if (isActiveMultiplayerHost()) {
                emitEngineActionMove(revealAction)
            }
        } else if (isActiveMultiplayerHost()) {
            // Trick-13 auto-reveal: redacted guests on BOTH channels have
            // no seed/hidden card to derive the reveal from (H2), so the
            // host must send ShowTrump with the card here too.
            emitEngineActionMove(EngineAction.RevealTrump(seat = triggeredBy.seatIndex))
        }

        sfx.playTrumpReveal()
        sfx.hapticTurnOrReveal()
        autoPlayJob?.cancel()
        countdownTickJob?.cancel()
        botTurnJob?.cancel()

        val trickNo = curr.trickNumber.coerceAtLeast(1)
        _uiState.update { prev ->
            prev.copy(
                selectedCardId = null,
                trump = prev.trump.copy(
                    suit = hiddenCard.suit,
                    isRevealed = true,
                    revealedBy = triggeredBy,
                    revealedOnTrick = _pureState.value.trumpRevealedOnTrick ?: trickNo,
                    currentTrickNumber = trickNo,
                    mustPlayRevealerSeat = if (isTrick13AutoReveal) null else triggeredBy,
                    revealStage = RevealStage.FLIPPING,
                    isAnimatingReveal = true,
                    cardInCenterSlot = true,
                ),
                turnTimer = null,
                turnStartTimestamp = 0L,
                turnDeadlineEpochMs = 0L,
            )
        }

        // Persist the reveal before the flip animation; decode repair
        // returns the hidden card to the bidder if killed mid-flip.
        autoSaveOfflineMatchAsync()
        // Trump-reveal flip/glide animation — tracked on dealJob (it never
        // overlaps a deal wave) so leaving for Home cancels it too.
        dealJob = viewModelScope.launch {
            if (!isActive || !isOnGameTable()) return@launch
            delay(620L)
            if (!isActive || !isOnGameTable()) return@launch
            sfx.playCardDeal()
            _uiState.update { prev ->
                prev.copy(trump = prev.trump.copy(revealStage = RevealStage.GLIDING_BACK))
            }

            delay(360L)
            if (!isActive || !isOnGameTable()) return@launch
            _uiState.update { prev ->
                val bidderHand = prev.hands[bidderSeat].orEmpty()
                val alreadyReturned = bidderHand.any { it.id == hiddenCard.id }
                val updatedHand = if (alreadyReturned) {
                    bidderHand
                } else {
                    if (bidderSeat == prev.localSeat) DakRulesAndAi.sortHand(bidderHand + hiddenCard)
                    else bidderHand + hiddenCard
                }
                prev.copy(
                    hands = prev.hands + (bidderSeat to updatedHand),
                    selectedCardId = null,
                    trump = prev.trump.copy(
                        revealStage = RevealStage.RETURNED,
                        isAnimatingReveal = false,
                        cardInCenterSlot = false,
                    ),
                )
            }
            activateTurnTimerAndAi()
            autoSaveOfflineMatchAsync()
        }
        return true
    }

    fun onHumanCardTap(card: Card) {
        val curr = _uiState.value
        val seat = curr.localSeat
        if (curr.isHumanHideTrumpTurn) {
            commitHiddenTrump(seat, card.id)
            return
        }
        if (curr.isHumanTrickTurn) {
            val legalIds = DakRulesAndAi.getLegalCards(curr.hands[seat].orEmpty(), curr.leadSuit, curr.trump, seat)
                .map { it.id }.toSet()
            if (card.id !in legalIds) return

            if (curr.selectedCardId == card.id) {
                playCard(seat, card.id)
            } else {
                sfx.playCardTap()
                sfx.haptic(8)
                _uiState.update { it.copy(selectedCardId = card.id) }
            }
        }
    }

    fun onHumanCardSwipePlay(card: Card) {
        val curr = _uiState.value
        val seat = curr.localSeat
        if (curr.isHumanHideTrumpTurn) {
            commitHiddenTrump(seat, card.id)
            return
        }
        if (curr.isHumanTrickTurn) {
            val legalIds = DakRulesAndAi.getLegalCards(curr.hands[seat].orEmpty(), curr.leadSuit, curr.trump, seat)
                .map { it.id }.toSet()
            if (card.id in legalIds) {
                playCard(seat, card.id)
            }
        }
    }

    fun playCard(seat: SeatId, cardId: String): Boolean {
        if (isRemoteClient()) {
            val curr = _uiState.value
            if (!curr.isHumanTrickTurn || curr.isWaitingForHostAck || seat != curr.localSeat) return false
            val seatHand = curr.hands[seat].orEmpty()
            val legal = DakRulesAndAi.getLegalCards(seatHand, curr.leadSuit, curr.trump, seat)
            val card = legal.firstOrNull { it.id == cardId } ?: return false

            sfx.playCardTap()
            sfx.haptic(12)
            countdownTickJob?.cancel()
            optimisticRollbackState = curr
            val updatedHand = seatHand.filterNot { it.id == card.id }
            val nextCenterCards = curr.centerTrickCards + (seat.seatIndex to card)
            val nextPlays = curr.currentTrickPlays.filterNot { it.seat == seat } + TrickPlay(seat = seat, card = card)
            val nextLeadSuit = curr.leadSuit ?: card.suit

            _uiState.update { prev ->
                prev.copy(
                    hands = prev.hands + (seat to updatedHand),
                    centerTrickCards = nextCenterCards,
                    currentTrickPlays = nextPlays,
                    leadSuit = nextLeadSuit,
                    selectedCardId = null,
                    turnTimer = null,
                    turnDeadlineEpochMs = 0L,
                    pendingActionSeq = curr.stateSeq.coerceAtLeast(1L),
                    isWaitingForHostAck = true,
                )
            }
            schedulePendingAckWatchdog()
            lastGuestPlayAppliedAtMs = SystemClock.elapsedRealtime()
            sendClientPacket(DakSyncCodec.ClientPacket.PlayCard(seat, cardId))
            return true
        }

        val curr = _uiState.value
        if (curr.phase != GamePhase.TRICK_PLAY) return false
        if (curr.activeTurnSeat != seat ||
            curr.trump.isAnimatingReveal ||
            curr.isTrickResolving ||
            curr.trickResolution != null ||
            seat.seatIndex in curr.centerTrickCards
        ) return false

        if (_pureState.value.phase != PureGamePhase.PLAYING || _pureState.value.currentTurnSeat != seat.seatIndex) {
            _pureState.value = syncPureStateFromUiState(curr, deckQueue)
        }
        val seatHand = curr.hands[seat].orEmpty()
        val candidateCard = _pureState.value.hands[seat.seatIndex]?.firstOrNull { it.id == cardId }
            ?: seatHand.firstOrNull { it.id == cardId }
            ?: return false

        val prePlayPureSnapshot = _pureState.value
        val playAction = EngineAction.PlayCard(seat = seat.seatIndex, card = candidateCard)
        val res = DakPureEngine.reduce(prePlayPureSnapshot, playAction)
        if (res is EngineResult.Rejected) return false
        val success = res as EngineResult.Success
        if (curr.matchMode == MatchMode.OFFLINE && seat == curr.localSeat && !curr.hasUsedOfflineRewardedUndo) {
            offlineUndoSnapshot = OfflineUndoSnapshot(
                uiState = curr.copy(
                    selectedCardId = null,
                    canOfferOfflineRewardedUndo = false,
                ),
                pureState = prePlayPureSnapshot,
                deckQueue = deckQueue.toList(),
                // Memory as it was before this play (recordPlay happens
                // below), so undo does not leave the undone card counted.
                memoryPlays = roundCardMemory.exportPlays(),
                memoryVoids = roundCardMemory.exportShowTrumpVoids(),
                lostTrumpTrick = lostTrumpTrickInCurrentMatch,
            )
            _uiState.update { it.copy(canOfferOfflineRewardedUndo = true) }
        }
        _pureState.value = success.newState
        val cardPlayedEvent = success.domainEvents.filterIsInstance<DomainEvent.CardPlayed>().first()
        val card = cardPlayedEvent.card

        sfx.playCardTap()
        if (seat == curr.localSeat) sfx.haptic(12)
        autoPlayJob?.cancel()
        countdownTickJob?.cancel()

        // Emit compact < 60B PLAY EngineAction BEFORE any 900ms / 380ms trick sweep delays
        if (isActiveMultiplayerHost()) {
            emitEngineActionMove(EngineAction.PlayCard(seat = seat.seatIndex, card = card))
        }

        if (curr.currentTrickPlays.isEmpty()) {
            val wasMaster = roundCardMemory.snapshot().isMasterCard(card, seatHand)
        }
        roundCardMemory.recordPlay(seat, card, curr.leadSuit)

        val nextCenterCards = curr.centerTrickCards + (seat.seatIndex to card)
        val nextPlays = curr.currentTrickPlays.filterNot { it.seat == seat } + TrickPlay(seat = seat, card = card)
        val nextLeadSuit = cardPlayedEvent.leadSuit
        val updatedHand = seatHand.filterNot { it.id == card.id }

        val trickCompletedEvent = success.domainEvents.filterIsInstance<DomainEvent.TrickCompleted>().firstOrNull()
        if (trickCompletedEvent == null) {
            val nextSeat = SeatId.fromIndex(cardPlayedEvent.nextTurnSeat ?: seat.nextRightSeat().seatIndex)
            _uiState.update { prev ->
                prev.copy(
                    hands = prev.hands + (seat to updatedHand),
                    leadSuit = nextLeadSuit,
                    centerTrickCards = nextCenterCards,
                    currentTrickPlays = nextPlays,
                    activeTurnSeat = nextSeat,
                    selectedCardId = null,
                    trump = prev.trump.copy(
                        mustPlayRevealerSeat = null,
                        currentTrickNumber = prev.trickNumber.coerceAtLeast(1),
                    ),
                )
            }
            activateTurnTimerAndAi()
            autoSaveOfflineMatchAsync()
        } else {
            val winnerSeat = SeatId.fromIndex(trickCompletedEvent.winnerSeat)
            val winningTeam = if (trickCompletedEvent.winningTeam == 0) TeamId.X else TeamId.Y
            val winningCardId = trickCompletedEvent.trickCards
                .firstOrNull { it.seat == trickCompletedEvent.winnerSeat }?.card?.id ?: card.id

            sfx.playTrickWin()
            _uiState.update { prev ->
                val newTricksWon = mapOf(
                    TeamId.X to trickCompletedEvent.tricksWon.first,
                    TeamId.Y to trickCompletedEvent.tricksWon.second,
                )
                prev.copy(
                    hands = prev.hands + (seat to updatedHand),
                    leadSuit = nextLeadSuit,
                    centerTrickCards = nextCenterCards,
                    currentTrickPlays = nextPlays,
                    activeTurnSeat = null,
                    selectedCardId = null,
                    turnTimer = null,
                    turnStartTimestamp = 0L,
                    turnDeadlineEpochMs = 0L,
                    isTrickResolving = true,
                    roundTricksWon = newTricksWon,
                    trump = prev.trump.copy(mustPlayRevealerSeat = null),
                    trickResolution = TrickResolution(
                        winnerSeat = winnerSeat,
                        winningTeam = winningTeam,
                        winningCardId = winningCardId,
                        sweeping = false,
                    ),
                )
            }

            // Clean-Trump flag + snapshot land NOW, before the sweep:
            // killing the app during resolution resumes with this trick
            // collected (decode repair), the 4th card cannot be replayed,
            // and a lost trump trick is not forgotten.
            if (curr.trump.isRevealed && curr.trump.suit != null &&
                winningTeam != curr.localSeat.team &&
                nextPlays.any { it.card.suit == curr.trump.suit }
            ) {
                lostTrumpTrickInCurrentMatch = true
            }
            autoSaveOfflineMatchAsync()
            maybeTriggerBotReaction(winnerSeat)

            trickResolutionJob = viewModelScope.launch {
                if (!isActive || !isOnGameTable()) return@launch
                delay(900L)
                // Left for Home mid-sweep: never play the sweep sound or
                // collect a trick for a dead match. (Paused is NOT a stop
                // here — pausing mid-trick must not strand the match.)
                if (!isActive || !isOnGameTable()) return@launch
                sfx.playTrickSweep()
                _uiState.update { prev ->
                    prev.copy(trickResolution = prev.trickResolution?.copy(sweeping = true))
                }
                delay(380L)
                if (!isActive || !isOnGameTable()) return@launch

                val snapshot = _uiState.value
                val completed = LastCompletedTrick(
                    trickNumber = snapshot.trickNumber,
                    plays = nextPlays,
                    winnerSeat = winnerSeat,
                    winningTeam = winningTeam,
                )
                val revealedTrumpSuit = snapshot.trump.suit
                if (snapshot.trump.isRevealed &&
                    revealedTrumpSuit != null &&
                    winningTeam != snapshot.localSeat.team &&
                    nextPlays.any { it.card.suit == revealedTrumpSuit }
                ) {
                    lostTrumpTrickInCurrentMatch = true
                }

                val collectRes = DakPureEngine.reduce(_pureState.value, EngineAction.CollectTrick)
                if (collectRes is EngineResult.Success) {
                    _pureState.value = collectRes.newState
                    if (isActiveMultiplayerHost()) {
                        emitEngineActionMove(EngineAction.CollectTrick)
                    }
                    val roundEnded = collectRes.domainEvents.filterIsInstance<DomainEvent.RoundEnded>().firstOrNull()
                    if (roundEnded != null || snapshot.trickNumber >= 13) {
                        finishRound(completed, pureRoundEnded = roundEnded)
                    } else {
                        val collected = collectRes.domainEvents.filterIsInstance<DomainEvent.TrickCollected>().firstOrNull()
                        val nextTrick = collected?.nextTrickNumber ?: (snapshot.trickNumber + 1)
                        val autoReveal = collectRes.domainEvents
                            .filterIsInstance<DomainEvent.TrumpRevealed>()
                            .firstOrNull { it.isAutoTrick13 }
                        _uiState.update { prev ->
                            prev.copy(
                                centerTrickCards = emptyMap(),
                                currentTrickPlays = emptyList(),
                                leadSuit = null,
                                lastCompletedTrick = completed,
                                trickResolution = null,
                            )
                        }
                        delay(20L)
                        _uiState.update { prev ->
                            prev.copy(
                                trickNumber = nextTrick,
                                isTrickResolving = false,
                                activeTurnSeat = winnerSeat,
                                trump = prev.trump.copy(currentTrickNumber = nextTrick),
                            )
                        }

                        val post = _uiState.value
                        if (autoReveal != null || (nextTrick == 13 && !post.trump.isRevealed && post.trump.hiddenCard != null)) {
                            triggerShowTrump(post.trump.hiddenBy ?: winnerSeat)
                        } else {
                            activateTurnTimerAndAi()
                            broadcastAuthoritativeStateIfNeeded()
                            autoSaveOfflineMatchAsync()
                        }
                    }
                } else {
                    if (snapshot.trickNumber >= 13) {
                        finishRound(completed)
                    } else {
                        val nextTrick = snapshot.trickNumber + 1
                        _uiState.update { prev ->
                            prev.copy(
                                centerTrickCards = emptyMap(),
                                currentTrickPlays = emptyList(),
                                leadSuit = null,
                                lastCompletedTrick = completed,
                                trickResolution = null,
                            )
                        }
                        delay(20L)
                        _uiState.update { prev ->
                            prev.copy(
                                trickNumber = nextTrick,
                                isTrickResolving = false,
                                activeTurnSeat = winnerSeat,
                                trump = prev.trump.copy(currentTrickNumber = nextTrick),
                            )
                        }
                        val post = _uiState.value
                        if (nextTrick == 13 && !post.trump.isRevealed && post.trump.hiddenCard != null) {
                            triggerShowTrump(post.trump.hiddenBy ?: winnerSeat)
                        } else {
                            activateTurnTimerAndAi()
                            broadcastAuthoritativeStateIfNeeded()
                            autoSaveOfflineMatchAsync()
                        }
                    }
                }
            }
        }
        return true
    }

    /**
     * Records career/daily round stats exactly once per round. The flag is
     * persisted in the offline save, so a repaired trick-13 summary (kill
     * during the final sweep) records stats on resume, and a second resume
     * does not double-count.
     */
    private fun recordRoundStatsOnce(
        roundNumber: Int,
        callingTeam: TeamId,
        bid: Int,
        callingTricks: Int,
        oppositeTricks: Int,
        localSeat: SeatId,
        partnerName: String,
    ) {
        if (statsRecordedForRound >= roundNumber) return
        statsRecordedForRound = roundNumber
        val myTeamTricks = if (localSeat.team == callingTeam) callingTricks else oppositeTricks
        viewModelScope.launch {
            prefsRepo.recordCareerRoundTricks(
                tricksWonByMyTeam = myTeamTricks,
                partnerName = partnerName,
            )
            if (localSeat.team == callingTeam && bid >= 9 && callingTricks >= bid) {
                prefsRepo.recordDailyChallengeProgress(DailyChallengeType.WIN_BID_9_PLUS, 1)
            }
            if (myTeamTricks >= 8) {
                prefsRepo.recordDailyChallengeProgress(DailyChallengeType.WIN_EIGHT_TRICKS_ROUND, 1)
            }
        }
    }

    private fun finishRound(
        lastTrick: LastCompletedTrick,
        pureRoundEnded: DomainEvent.RoundEnded? = null,
    ) {
        val snap = _uiState.value
        // Single-flight/idempotent finish: a duplicate call (trick
        // resolution + checkpoint replay) must not double-count the
        // round score, history or stats. Phase guard covers the
        // settled state; the key covers a same-round re-entry before
        // the summary phase is observed. Cleared by startRound and
        // by the offline rewarded undo restore.
        if (snap.phase == GamePhase.ROUND_SUMMARY ||
            snap.phase == GamePhase.MATCH_OVER ||
            snap.phase == GamePhase.TITLE
        ) return
        val roundKey = "${snap.matchMode}:${snap.roundNumber}:" +
            "${snap.roundHistory.size}:${snap.cumulativePoints[TeamId.X] ?: 0}:" +
            "${snap.cumulativePoints[TeamId.Y] ?: 0}"
        if (finishedRoundKey == roundKey) return
        finishedRoundKey = roundKey
        val callingTeam = snap.highestBidder?.team ?: TeamId.X
        val bid = snap.highestBid ?: 7
        val tricksX = snap.roundTricksWon[TeamId.X] ?: 0
        val tricksY = snap.roundTricksWon[TeamId.Y] ?: 0

        val result = if (pureRoundEnded != null) {
            val s = pureRoundEnded.summary
            RoundScoreResult(
                callingTeam = if (s.callingTeam == 0) TeamId.X else TeamId.Y,
                oppositeTeam = if (s.oppositeTeam == 0) TeamId.X else TeamId.Y,
                bid = s.bid,
                callingTricks = s.callingTricks,
                oppositeTricks = s.oppositeTricks,
                deltaX = s.deltaTeam0,
                deltaY = s.deltaTeam1,
                trumpSuit = s.trumpSuit,
            )
        } else {
            DakRulesAndAi.calculateRoundScore(
                callingTeam = callingTeam,
                bid = bid,
                tricksWonX = tricksX,
                tricksWonY = tricksY,
                trumpSuit = snap.trump.suit,
            )
        }

        val newPointsX = pureRoundEnded?.teamScores?.first
            ?: ((snap.cumulativePoints[TeamId.X] ?: 0) + result.deltaX)
        val newPointsY = pureRoundEnded?.teamScores?.second
            ?: ((snap.cumulativePoints[TeamId.Y] ?: 0) + result.deltaY)

        val entry = RoundHistoryEntry(
            roundNumber = snap.roundNumber,
            bid = bid,
            callingTeam = callingTeam,
            trumpSuit = snap.trump.suit,
            deltaX = result.deltaX,
            deltaY = result.deltaY,
        )

        val isPrivate = snap.matchMode == MatchMode.PRIVATE
        val effectiveTarget = snap.matchTargetScore.coerceIn(15, 500)
        val reachedTarget = newPointsX >= effectiveTarget || newPointsY >= effectiveTarget
        val isMatchOver = reachedTarget && newPointsX != newPointsY
        val winnerTeam = if (isMatchOver) (if (newPointsX > newPointsY) TeamId.X else TeamId.Y) else null
        val deadline = if (isPrivate && !isMatchOver) System.currentTimeMillis() + 8_000L else 0L

        val partnerDisplayName = resolvePartnerDisplayName(snap)
        recordRoundStatsOnce(
            roundNumber = snap.roundNumber,
            callingTeam = callingTeam,
            bid = bid,
            callingTricks = result.callingTricks,
            oppositeTricks = result.oppositeTricks,
            localSeat = snap.localSeat,
            partnerName = partnerDisplayName,
        )

        _uiState.update { prev ->
            prev.copy(
                phase = if (isMatchOver) GamePhase.MATCH_OVER else GamePhase.ROUND_SUMMARY,
                centerTrickCards = emptyMap(),
                currentTrickPlays = emptyList(),
                leadSuit = null,
                lastCompletedTrick = lastTrick,
                trickResolution = null,
                isTrickResolving = false,
                isWaitingForHostAck = false,
                pendingActionSeq = 0L,
                activeTurnSeat = null,
                turnTimer = null,
                turnStartTimestamp = 0L,
                turnDeadlineEpochMs = 0L,
                roundSummaryDeadlineMs = deadline,
                lastRoundScore = result,
                matchWinnerTeam = winnerTeam,
                rematchRequestedBySeats = emptySet(),
                cumulativePoints = mapOf(TeamId.X to newPointsX, TeamId.Y to newPointsY),
                roundHistory = prev.roundHistory + entry,
            )
        }
        broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)

        if (isMatchOver && winnerTeam != null) {
            val localDidWin = winnerTeam == snap.localSeat.team
            if (localDidWin) sfx.playVictoryFanfare() else sfx.playDefeatTone()
            sfx.hapticTurnOrReveal()
            val localPoints = if (snap.localSeat.team == TeamId.X) newPointsX else newPointsY
            recordMatchStatsOnce(
                didWin = localDidWin,
                pointsEarned = localPoints,
                partnerName = partnerDisplayName,
            )
            val analyticsMode = when (snap.matchMode) {
                MatchMode.OFFLINE -> "offline"
                MatchMode.PRIVATE -> if (snap.privateRoom.channel == PrivateChannel.ONLINE_ROOM) {
                    "online_room"
                } else {
                    "bluetooth"
                }
            }
            logAnalyticsEvent(
                "match_completed",
                Bundle().apply {
                    putString("mode", analyticsMode)
                    putBoolean("did_win", localDidWin)
                    putInt("rounds_played", snap.roundHistory.size + 1)
                    putInt("score_x", newPointsX)
                    putInt("score_y", newPointsY)
                },
            )
            if (snap.matchMode == MatchMode.OFFLINE) {
                enqueueClearOfflineMatch(alsoResetProgress = true)
            } else if (snap.privateRoom.channel == PrivateChannel.ONLINE_ROOM) {
                viewModelScope.launch { prefsRepo.clearActiveOnlineSession() }
            }
            return
        }

        if (isPrivate && !isRemoteClient()) {
            scheduleNextRoundAutoStart()
        }

        if (snap.matchMode == MatchMode.OFFLINE) {
            viewModelScope.launch {
                prefsRepo.saveMatchProgress(
                    scoreX = newPointsX,
                    scoreY = newPointsY,
                    roundsPlayed = snap.roundHistory.size + 1,
                )
            }
            autoSaveOfflineMatchAsync()
        }
    }

    private fun resolvePartnerDisplayName(state: DakUiState = _uiState.value): String {
        val partnerSeat = state.localSeat.partnerSeat()
        val tablePartnerName = state.playerNames[partnerSeat]?.trim().orEmpty()
        if (tablePartnerName.isNotEmpty() && !tablePartnerName.equals("Bot", ignoreCase = true)) {
            return tablePartnerName
        }
        if (state.matchMode == MatchMode.PRIVATE) {
            val lobbyName = state.privateRoom.joinedSeats[partnerSeat]?.trim().orEmpty()
            if (lobbyName.isNotEmpty() && !lobbyName.equals("Bot", ignoreCase = true)) {
                return lobbyName
            }
        }
        return "AI Partner (Bot)"
    }

    private fun recordMatchStatsOnce(didWin: Boolean, pointsEarned: Int, partnerName: String? = null) {
        if (hasRecordedCurrentMatchStats) return
        hasRecordedCurrentMatchStats = true
        val resolvedPartner = partnerName?.takeIf { it.isNotBlank() } ?: resolvePartnerDisplayName()
        val resolvedPlayer = _uiState.value.localPlayerName.trim().ifBlank { "Player" }
        val cleanTrumpVictory = didWin && !lostTrumpTrickInCurrentMatch
        viewModelScope.launch {
            prefsRepo.recordMatchResult(
                won = didWin,
                pointsEarned = pointsEarned,
                partnerName = resolvedPartner,
                playerName = resolvedPlayer,
                matchTargetScore = _uiState.value.matchTargetScore,
                playerKey = localPlayerId,
            )
            if (didWin) {
                prefsRepo.recordDailyChallengeProgress(DailyChallengeType.WIN_TWO_MATCHES, 1)
                if (cleanTrumpVictory) {
                    prefsRepo.recordDailyChallengeProgress(DailyChallengeType.CLEAN_TRUMP_MATCH, 1)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun logAnalyticsEvent(eventName: String, params: Bundle? = null) {
        runCatching {
            val app = getApplication<Application>()
            if (FirebaseApp.getApps(app).isEmpty()) {
                FirebaseApp.initializeApp(app)
            }
            if (FirebaseApp.getApps(app).isNotEmpty()) {
                FirebaseAnalytics.getInstance(app).logEvent(eventName, params)
            }
        }
    }

    private fun scheduleNextRoundAutoStart() {
        nextRoundCountdownJob?.cancel()
        nextRoundCountdownJob = viewModelScope.launch {
            delay(8_000L)
            if (_uiState.value.phase == GamePhase.ROUND_SUMMARY && !isRemoteClient()) {
                startNextRound()
            }
        }
    }

    private fun isHumanSeat(seat: SeatId, state: DakUiState = _uiState.value): Boolean {
        if (state.matchMode == MatchMode.OFFLINE) return seat == SeatId.SOUTH
        if (seat == state.localSeat) return true
        if (seat in state.privateRoom.botSeats) return false
        return seat in state.remoteHumanSeats || seat in remoteHumanSeats || seat == state.privateRoom.hostSeat
    }

    private fun isBotControlledSeat(seat: SeatId): Boolean {
        val state = _uiState.value
        if (state.matchMode == MatchMode.OFFLINE) return seat != SeatId.SOUTH
        if (seat == state.localSeat) return false
        if (seat in state.privateRoom.botSeats) return true
        return seat !in remoteHumanSeats && seat !in state.remoteHumanSeats
    }

    private fun dispatchChosenBotAction(activeSeat: SeatId, action: EngineAction?) {
        when (action) {
            is EngineAction.PlaceBid -> {
                // Proxy/bot bid safety (item 3): never above cap 10,
                // never a non-raising bid; forced dealer 7 stands.
                val curr = _uiState.value
                val mustAutoSeven = curr.phase == GamePhase.BIDDING &&
                    curr.highestBid == null &&
                    activeSeat == curr.dealerSeat &&
                    curr.currentBidderIndex == 3
                val safeBid = OnlineProtocol.safeProxyBid(
                    botBidAmount = action.bidAmount,
                    highestBid = curr.highestBid,
                    mustAutoSeven = mustAutoSeven,
                )
                if (safeBid != null) {
                    if (safeBid >= 9) botReaction(activeSeat, BotPersonality.Moment.HIGH_BID)
                    submitBidAction(activeSeat, BidActionType.BID, safeBid)
                } else {
                    submitBidAction(activeSeat, BidActionType.PASS)
                }
            }
            is EngineAction.PassBid -> submitBidAction(activeSeat, BidActionType.PASS)
            is EngineAction.SelectTrump -> {
                val cid = action.cardId
                    ?: _pureState.value.hands[activeSeat.seatIndex]
                        ?.filter { it.suit == action.suit }
                        ?.minByOrNull { it.rank }
                        ?.id
                    ?: _uiState.value.hands[activeSeat]?.firstOrNull()?.id
                if (cid != null) commitHiddenTrump(activeSeat, cid)
            }
            is EngineAction.RevealTrump -> {
                botReaction(activeSeat, BotPersonality.Moment.TRUMP_REVEALED_BY_ME)
                triggerShowTrump(activeSeat)
            }
            is EngineAction.PlayCard -> playCard(activeSeat, action.card.id)
            else -> Unit
        }
    }

    private fun activateTurnTimerAndAi(durationMs: Long = 20_000L) {
        autoPlayJob?.cancel()
        countdownTickJob?.cancel()
        botTurnJob?.cancel()

        val curr = _uiState.value
        if (curr.isPaused) return
        val activeSeat = curr.activeTurnSeat ?: return
        if (curr.phase !in setOf(GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY)) return
        if (curr.trump.isAnimatingReveal || curr.isTrickResolving || curr.trickResolution != null) return

        val startLocalTs = System.currentTimeMillis()
        val authorityDeadlineMs = currentAuthorityTimeMs(curr.privateRoom.channel) + durationMs
        val localDeadlineMs = startLocalTs + durationMs
        val key = "${curr.matchMode}-${curr.phase}-${curr.roundNumber}-${curr.trickNumber}-${curr.currentBidderIndex}-${curr.centerTrickCards.size}-${activeSeat.name}-${curr.trump.isRevealed}-$startLocalTs"
        if (activeSeat == curr.localSeat && curr.turnTimer?.seat != activeSeat) {
            sfx.hapticTurnOrReveal()
        }
        _uiState.update {
            it.copy(
                turnStartTimestamp = startLocalTs,
                turnDeadlineEpochMs = authorityDeadlineMs,
                turnTimer = ActiveTurnTimer(
                    seat = activeSeat,
                    totalSeconds = ((durationMs + 999L) / 1000L).toInt().coerceIn(1, 20),
                    turnKey = key,
                    turnStartTimestamp = startLocalTs,
                    turnDeadlineEpochMs = localDeadlineMs,
                ),
            )
        }

        countdownTickJob = viewModelScope.launch {
            if (!isActive || !isMatchLoopAlive()) return@launch
            val preWait = (durationMs - 5_000L).coerceAtLeast(0L)
            if (preWait > 0L) delay(preWait)
            val tickCount = ((durationMs - preWait) / 1_000L).toInt().coerceIn(1, 5)
            for (i in 0 until tickCount) {
                val snap = _uiState.value
                if (!isMatchLoopAlive() || snap.activeTurnSeat != activeSeat || snap.turnTimer?.turnKey != key) break
                sfx.playCountdownTick()
                delay(1_000L)
            }
        }

        autoPlayJob = viewModelScope.launch {
            if (!isActive || !isMatchLoopAlive()) return@launch
            delay(durationMs)
            val snap = _uiState.value
            if (!isActive || !isMatchLoopAlive() || snap.activeTurnSeat != activeSeat) return@launch
            if (snap.turnTimer?.turnKey != key) return@launch
            // AFK proxy (item 3): a connected remote human who burned
            // the whole turn is auto-played for this turn only and
            // marked as such; control returns next turn. Offline and
            // bot seats are unaffected.
            if (snap.matchMode == MatchMode.PRIVATE &&
                snap.privateRoom.isHost &&
                activeSeat !in snap.privateRoom.botSeats &&
                activeSeat !in proxySeats
            ) {
                showSeatReaction(activeSeat, DakSyncCodec.PROXY_REACTION_TEXT)
                _uiState.update { curr ->
                    curr.copy(
                        privateRoom = curr.privateRoom.copy(
                            statusMessage = "${curr.playerNames[activeSeat] ?: "Player"} " +
                                "timed out — auto-playing this turn.",
                        ),
                    )
                }
                // Mark the AFK proxy seat for guests too; the next
                // ordinary checkpoint clears it (override is one-shot).
                broadcastAuthoritativeStateIfNeeded(
                    proxySeatsOverride = proxySeats.toSet() + activeSeat,
                )
            }
            val pureSnap = syncPureStateFromUiState(snap, deckQueue)
            _pureState.value = pureSnap
            val memSnap = roundCardMemory.snapshot()
            val action = withContext(Dispatchers.Default) {
                DakBotAi.chooseEngineAction(
                    state = pureSnap,
                    botSeat = activeSeat.seatIndex,
                    memory = memSnap,
                    difficulty = snap.botDifficulty,
                )
            }
            // Bot thought while the user left for Home / paused: drop the move.
            if (!isActive || !isMatchLoopAlive()) return@launch
            if (_uiState.value.activeTurnSeat != activeSeat ||
                _uiState.value.turnTimer?.turnKey != key
            ) {
                return@launch
            }
            if (action != null) {
                dispatchChosenBotAction(activeSeat, action)
            } else {
                when (snap.phase) {
                    GamePhase.BIDDING -> {
                        val mustAutoSeven = DakPureEngine.isDealerForcedSeven(pureSnap, activeSeat.seatIndex)
                        if (mustAutoSeven) submitBidAction(activeSeat, BidActionType.BID, 7)
                        else submitBidAction(activeSeat, BidActionType.PASS)
                    }
                    GamePhase.HIDE_TRUMP -> {
                        val hand = snap.hands[activeSeat].orEmpty()
                        val chosen = DakRulesAndAi.chooseAiHiddenTrumpCard(hand, snap.botDifficulty) ?: hand.firstOrNull()
                        if (chosen != null) commitHiddenTrump(activeSeat, chosen.id)
                    }
                    GamePhase.TRICK_PLAY -> {
                        val legal = DakPureEngine.getLegalPlayableCards(pureSnap, activeSeat.seatIndex)
                        if (legal.isNotEmpty()) playCard(activeSeat, legal.first().id)
                    }
                    else -> Unit
                }
            }
        }

        // Bot seats and disconnected proxy seats act on the bot clock;
        // a connected human seat only ever auto-plays on turn timeout.
        // Proxy is private-host only; offline is unaffected.
        if (isBotControlledSeat(activeSeat) ||
            (curr.matchMode == MatchMode.PRIVATE &&
                curr.privateRoom.isHost &&
                activeSeat in proxySeats)
        ) {
            botTurnJob = viewModelScope.launch {
                if (!isActive || !isMatchLoopAlive()) return@launch
                // Human-like tempo: per-seat personality, log-normal
                // spread, longer on hard choices, near-instant when
                // forced. See BotPersonality.
                val legalApprox = curr.hands[activeSeat]?.size ?: 5
                val thinkMs = BotPersonality.thinkTimeMs(
                    phase = curr.phase,
                    legalCount = legalApprox,
                    seatIndex = activeSeat.seatIndex,
                    difficulty = curr.botDifficulty,
                )
                // Compute concurrently with the human-like think delay
                // (was serial: delay THEN up to 180ms solver = felt lag).
                val preSnap = _uiState.value
                val prePure = if (
                    (_pureState.value.phase == PureGamePhase.BIDDING && preSnap.phase == GamePhase.BIDDING && _pureState.value.biddingTurnSeat == activeSeat.seatIndex) ||
                    (_pureState.value.phase == PureGamePhase.SELECT_TRUMP && preSnap.phase == GamePhase.HIDE_TRUMP && _pureState.value.highestBidderSeat == activeSeat.seatIndex) ||
                    (_pureState.value.phase == PureGamePhase.PLAYING && preSnap.phase == GamePhase.TRICK_PLAY && _pureState.value.currentTurnSeat == activeSeat.seatIndex)
                ) {
                    _pureState.value
                } else {
                    syncPureStateFromUiState(preSnap, deckQueue).also { _pureState.value = it }
                }
                val preMem = roundCardMemory.snapshot()
                val computeDeferred = async(Dispatchers.Default) {
                    DakBotAi.chooseEngineAction(
                        state = prePure,
                        botSeat = activeSeat.seatIndex,
                        memory = preMem,
                        difficulty = preSnap.botDifficulty,
                    )
                }
                delay(paceDelayMs(thinkMs))
                val snap = _uiState.value
                if (!isActive || !isMatchLoopAlive() || snap.activeTurnSeat != activeSeat) return@launch
                if (snap.turnTimer?.turnKey != key) return@launch
                // Player returned during the think delay: control is
                // theirs again, the proxy move must not fire.
                if (!isBotControlledSeat(activeSeat) &&
                    activeSeat !in proxySeats
                ) {
                    return@launch
                }

                val pureSnap = if (
                    (_pureState.value.phase == PureGamePhase.BIDDING && snap.phase == GamePhase.BIDDING && _pureState.value.biddingTurnSeat == activeSeat.seatIndex) ||
                    (_pureState.value.phase == PureGamePhase.SELECT_TRUMP && snap.phase == GamePhase.HIDE_TRUMP && _pureState.value.highestBidderSeat == activeSeat.seatIndex) ||
                    (_pureState.value.phase == PureGamePhase.PLAYING && snap.phase == GamePhase.TRICK_PLAY && _pureState.value.currentTurnSeat == activeSeat.seatIndex)
                ) {
                    _pureState.value
                } else {
                    syncPureStateFromUiState(snap, deckQueue).also { _pureState.value = it }
                }

                // Await the concurrently-computed move; if state moved
                // on during the think delay, recompute from fresh state.
                val chosenAction = if (pureSnap === prePure) {
                    computeDeferred.await()
                } else {
                    computeDeferred.cancel()
                    val memSnap = roundCardMemory.snapshot()
                    withContext(Dispatchers.Default) {
                        DakBotAi.chooseEngineAction(
                            state = pureSnap,
                            botSeat = activeSeat.seatIndex,
                            memory = memSnap,
                            difficulty = snap.botDifficulty,
                        )
                    }
                }
                // Bot thought while the user left for Home / paused: drop the move.
                if (!isActive || !isMatchLoopAlive()) return@launch
                if (_uiState.value.activeTurnSeat != activeSeat ||
                    _uiState.value.turnTimer?.turnKey != key ||
                    (!isBotControlledSeat(activeSeat) &&
                        activeSeat !in proxySeats)
                ) {
                    return@launch
                }
                dispatchChosenBotAction(activeSeat, chosenAction)
            }
        }
    }

    fun sendQuickChat(text: String) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        val curr = _uiState.value
        val room = curr.privateRoom
        if (curr.matchMode != MatchMode.PRIVATE || !room.isConnected) return
        sfx.haptic(8)
        val localSeat = curr.localSeat
        showSeatReaction(localSeat, cleanText)
        when (room.channel) {
            PrivateChannel.ONLINE_ROOM -> {
                if (OnlineProtocol.isValidRoomCode(room.roomCode)) {
                    val chatId = "${onlineId()}_${System.currentTimeMillis()}_${quickChatCounter++}"
                    ignoredQuickChatIds.add(chatId)
                    onlineRoomManager.sendQuickChat(room.roomCode, chatId, cleanText)
                }
            }
            PrivateChannel.BLUETOOTH_NEARBY -> {
                val json = DakSyncCodec.encodeClientPacket(
                    DakSyncCodec.ClientPacket.QuickChat(localSeat, cleanText)
                )
                viewModelScope.launch(bgCodecDispatcher) {
                    nearbyBluetoothManager.broadcastJson(json)
                }
            }
        }
    }

    private fun botReaction(seat: SeatId, moment: BotPersonality.Moment) {
        if (!isBotControlledSeat(seat)) return
        val now = System.currentTimeMillis()
        val cooldownOk = now - (lastBotReactionAtMs[seat] ?: 0L) > 14_000L
        val line = BotPersonality.reactionLine(moment, seat.seatIndex, cooldownOk) ?: return
        lastBotReactionAtMs[seat] = now
        showSeatReaction(seat, line)
    }

    private fun maybeTriggerBotReaction(winnerSeat: SeatId) {
        botReaction(winnerSeat, BotPersonality.Moment.WON_TRICK)
        // Partner congratulates sometimes; a bot on the losing side
        // reacts to a big trick now and then — sparing, cooldown-gated.
        val partner = SeatId.entries.firstOrNull {
            it != winnerSeat && it.team == winnerSeat.team
        }
        if (partner != null) botReaction(partner, BotPersonality.Moment.PARTNER_WON_TRICK)
        val loser = SeatId.entries.firstOrNull { it.team != winnerSeat.team }
        if (loser != null) botReaction(loser, BotPersonality.Moment.LOST_BIG_TRICK)
    }

    private fun showSeatReaction(seat: SeatId, text: String) {
        val id = reactionCounter++
        // Peer-supplied text cap: quick-chat presets are short; a forged
        // packet must not park a screenful of text over a seat.
        val cappedText = text.trim().take(64)
        if (cappedText.isEmpty()) return
        _uiState.update { it.copy(seatReactions = it.seatReactions + (seat to SeatReaction(id, cappedText))) }
        viewModelScope.launch {
            delay(3_000L)
            _uiState.update { curr ->
                if (curr.seatReactions[seat]?.id == id) {
                    curr.copy(seatReactions = curr.seatReactions - seat)
                } else {
                    curr
                }
            }
        }
    }

    override fun onCleared() {
        invalidateSession()
        super.onCleared()
        sfx.release()
        cancelActiveJobs()
        hostWatchdogJob?.cancel()
        onlineRoomManager.disconnect()
        nearbyBluetoothManager.stopAll()
    }
}
