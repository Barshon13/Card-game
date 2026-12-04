package com.barshon.dak.engine

import android.annotation.SuppressLint
import android.app.Application
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.barshon.dak.audio.SoundHapticsManager
import com.barshon.dak.data.AvatarStorage
import com.barshon.dak.data.DakPreferencesRepository
import com.barshon.dak.network.DakSyncCodec
import com.barshon.dak.network.NearbyBluetoothManager
import com.barshon.dak.network.OnlineRoomManager
import com.barshon.dak.network.RemoteAdsManager
import com.barshon.dak.network.RemoteSponsorAd
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class DakGameViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = DakPreferencesRepository(application)
    private val sfx = SoundHapticsManager(application)
    private val bgCodecDispatcher = Dispatchers.Default.limitedParallelism(1)

    private val _uiState = MutableStateFlow(DakUiState())
    val uiState: StateFlow<DakUiState> = _uiState.asStateFlow()

    private val _remoteSponsorAd = MutableStateFlow(RemoteSponsorAd())
    val remoteSponsorAd: StateFlow<RemoteSponsorAd> = _remoteSponsorAd.asStateFlow()

    private val _remoteSponsorAdBitmap = MutableStateFlow<Bitmap?>(null)
    val remoteSponsorAdBitmap: StateFlow<Bitmap?> = _remoteSponsorAdBitmap.asStateFlow()

    private val roundCardMemory = RoundCardMemory()
    private val humanObserver = HumanBehaviorRoundObserver()
    private var aiLearningProfile: AiLearningProfile = AiLearningProfile()

    private var localPlayerId: String = "dak_${Random.nextInt(100000, 999999)}"
    private val peerSeatByPlayerId = mutableMapOf<String, SeatId>()
    private val nearbyEndpointBySeat = mutableMapOf<SeatId, String>()
    private val remoteHumanSeats = mutableSetOf<SeatId>()
    private val disconnectGraceJobs = mutableMapOf<SeatId, Job>()
    private val avatarCache = ConcurrentHashMap<String, String>()
    private val playerIdBySeat = ConcurrentHashMap<SeatId, String>()
    private val lastBroadcastHandSigBySeat = ConcurrentHashMap<SeatId, String>()

    private var deckQueue: MutableList<Card> = mutableListOf()
    private var previousRoundHands: Map<SeatId, Set<String>> = emptyMap()
    private var matchJob: Job? = null
    private var aiJob: Job? = null
    private var turnTimeoutJob: Job? = null
    private var countdownTickJob: Job? = null
    private var nextRoundCountdownJob: Job? = null
    private var screenshotAlertJob: Job? = null
    private var pendingAckTimeoutJob: Job? = null
    private var reactionCounter = 1L
    private var quickChatCounter = 1L
    private var packetCounter = 1L
    private val ignoredQuickChatIds = java.util.Collections.synchronizedSet(HashSet<String>())
    private val hostStateSeq = AtomicLong(0L)
    private var lastAppliedStateSeq = 0L
    private var optimisticRollbackState: DakUiState? = null
    private var hostClockOffsetMs: Long = 0L
    private var hasCheckedPendingOnlineSession = false
    private var pausedTurnRemainingMs: Long = 20_000L
    private var hasRecordedCurrentMatchStats: Boolean = false
    private var lastClientActionElapsedMs: Long = 0L

    private lateinit var onlineRoomManager: OnlineRoomManager
    private lateinit var nearbyBluetoothManager: NearbyBluetoothManager

    init {
        onlineRoomManager = OnlineRoomManager(
            context = application,
            onStateReceived = { publicJson -> handleRemotePublicState(publicJson) },
            onPrivateHandReceived = { handJson -> handleRemotePrivateHand(handJson) },
            onPacketReceived = { packetJson -> handleIncomingPacket(packetJson) },
            onLobbyPlayersChanged = { players, presence, avatars, playerIdsBySeat, teamX, teamY, format ->
                handleOnlineLobbySync(players, presence, avatars, playerIdsBySeat, teamX, teamY, format)
            },
            onQuickChatReceived = { chatId, seat, text ->
                if (!ignoredQuickChatIds.remove(chatId)) {
                    showSeatReaction(seat, text)
                }
            },
            onScreenshotAlertReceived = { alertId, username, ts ->
                showScreenshotAlertBanner(alertId, username, ts)
            },
            onRoomDismissed = { reason -> handleMatchDismissed(reason) },
            onError = { err ->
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
                            errorMessage = err,
                        )
                    )
                }
            },
        )

        nearbyBluetoothManager = NearbyBluetoothManager(
            context = application,
            onHostFound = { endpointId, hostName ->
                _uiState.update { curr ->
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
                _uiState.update { curr ->
                    curr.copy(
                        privateRoom = curr.privateRoom.copy(
                            discoveredNearbyHosts = curr.privateRoom.discoveredNearbyHosts.filterNot { it.endpointId == endpointId },
                        )
                    )
                }
            },
            onPeerConnected = { _, peerName ->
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
                                statusMessage = "Connected to $peerName! Syncing Lobby...",
                                errorMessage = null,
                            )
                        )
                    }
                    val helloJson = DakSyncCodec.encodeClientPacket(
                        DakSyncCodec.ClientPacket.JoinHello(localPlayerId, myName, myAvatarB64)
                    )
                    nearbyBluetoothManager.broadcastJson(helloJson)
                }
            },
            onPeerDisconnected = { endpointId ->
                val lostSeat = nearbyEndpointBySeat.entries.firstOrNull { it.value == endpointId }?.key
                if (lostSeat != null) {
                    nearbyEndpointBySeat.remove(lostSeat)
                }
                val room = _uiState.value.privateRoom
                if (room.isHost) {
                    val count = nearbyBluetoothManager.connectedCount
                    _uiState.update { curr ->
                        val updatedPresence = curr.privateRoom.peerPresence.toMutableMap()
                        if (lostSeat != null) {
                            updatedPresence[lostSeat] = false
                            schedulePeerDisconnectGrace(lostSeat, curr.playerNames[lostSeat] ?: "A player")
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
                } else {
                    _uiState.update { curr ->
                        curr.copy(
                            privateRoom = curr.privateRoom.copy(
                                isConnected = false,
                                isBusy = false,
                                errorMessage = "Disconnected from Nearby Host",
                            )
                        )
                    }
                }
            },
            onPacketReceived = { endpointId, json -> handlePeerJson(json, senderEndpointId = endpointId) },
            onLatencyMeasured = { endpointId, rttMs ->
                val state = _uiState.value
                val seat = if (state.privateRoom.isHost) {
                    nearbyEndpointBySeat.entries.firstOrNull { it.value == endpointId }?.key
                } else {
                    SeatId.SOUTH
                }
                if (seat != null) {
                    updatePeerPing(seat, rttMs)
                }
            },
            onError = { err ->
                _uiState.update { curr ->
                    curr.copy(
                        privateRoom = curr.privateRoom.copy(
                            isBusy = false,
                            isNearbyScanning = false,
                            errorMessage = err,
                        )
                    )
                }
            },
        )

        logAnalyticsEvent(FirebaseAnalytics.Event.APP_OPEN)

        // Remote Sponsor Ad loader (fails silently offline)
        viewModelScope.launch {
            val ad = RemoteAdsManager.fetchSponsorAd()
            _remoteSponsorAd.value = ad
            if (ad.isDisplayable && ad.imageUrl.isNotBlank()) {
                _remoteSponsorAdBitmap.value = RemoteAdsManager.fetchAdImageBitmap(ad.imageUrl)
            }
        }

        // Load local custom profile photo thumbnail on IO if present
        viewModelScope.launch(Dispatchers.IO) {
            val loadedB64 = AvatarStorage.loadLocalAvatarBase64(application)
            if (!loadedB64.isNullOrBlank()) {
                _uiState.update { curr ->
                    val mySeat = if (curr.matchMode == MatchMode.PRIVATE && curr.privateRoom.isConnected && !curr.privateRoom.isHost) {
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

        // Preferences flow observer
        viewModelScope.launch {
            localPlayerId = prefsRepo.getOrCreatePlayerId()
            prefsRepo.prefsFlow.collect { prefs ->
                sfx.soundEnabled = prefs.soundEnabled
                sfx.vibrationEnabled = prefs.vibrationEnabled
                aiLearningProfile = prefs.aiLearningProfile
                _uiState.update { curr ->
                    val realName = prefs.playerName.trim()
                    val updatedNames = curr.playerNames.toMutableMap().apply {
                        if (realName.isNotEmpty()) {
                            if (curr.matchMode == MatchMode.OFFLINE || curr.privateRoom.isHost) {
                                this[SeatId.SOUTH] = realName
                            } else {
                                this[curr.localSeat] = realName
                            }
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
                        if (realName.isNotEmpty()) {
                            if (curr.privateRoom.isHost) {
                                this[SeatId.SOUTH] = realName
                            } else if (curr.privateRoom.isConnected) {
                                this[curr.localSeat] = realName
                            }
                        }
                    }
                    curr.copy(
                        isPrefsLoaded = true,
                        localPlayerName = realName,
                        playerNames = updatedNames,
                        teamNames = updatedTeams,
                        avatarIndex = prefs.avatarIndex,
                        matchTargetScore = prefs.matchTargetScore,
                        soundEnabled = prefs.soundEnabled,
                        vibrationEnabled = prefs.vibrationEnabled,
                        hasSavedOfflineMatch = prefs.hasSavedOfflineMatch,
                        matchesPlayed = prefs.matchesPlayed,
                        matchesWon = prefs.matchesWon,
                        totalPoints = prefs.totalPoints,
                        cumulativePoints = updatedPoints,
                        privateRoom = curr.privateRoom.copy(
                            lastOnlineRoomCode = prefs.lastOnlineRoomCode,
                            joinedSeats = updatedJoinedSeats,
                        ),
                    )
                }

                if (!hasCheckedPendingOnlineSession && prefs.playerName.isNotBlank()) {
                    hasCheckedPendingOnlineSession = true
                    val pending = prefsRepo.getActiveOnlineSessionSync() ?: prefs.activeOnlineSession
                    if (pending != null && pending.roomCode.length == 4 && _uiState.value.phase == GamePhase.TITLE) {
                        onlineRoomManager.checkRoomActive(
                            code = pending.roomCode,
                            playerId = localPlayerId,
                        ) { isActive, status, isDismissed, reason, seat ->
                            if (isActive && _uiState.value.phase == GamePhase.TITLE) {
                                val resolvedSession = pending.copy(
                                    seat = seat ?: pending.seat,
                                    teamId = (seat ?: pending.seat).team,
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
            if (curr.peerPingMs[seat] == clamped) curr
            else curr.copy(peerPingMs = curr.peerPingMs + (seat to clamped))
        }
    }

    fun onLocalScreenshotAttemptDetected() {
        val curr = _uiState.value
        if (!curr.isOnlinePrivacyProtected) return
        val code = curr.privateRoom.roomCode
        if (code.length != 4) return
        val username = curr.localPlayerName.trim().ifBlank { "A player" }
        onlineRoomManager.sendScreenshotAlert(code = code, username = username)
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
        if (cleanName.isEmpty()) return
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

            if (newAvatarBase64 != null) {
                avatarCache[localPlayerId] = newAvatarBase64
            } else {
                avatarCache.remove(localPlayerId)
            }

            _uiState.update { curr ->
                val mySeat = if (curr.matchMode == MatchMode.PRIVATE && curr.privateRoom.isConnected && !curr.privateRoom.isHost) {
                    curr.localSeat
                } else {
                    SeatId.SOUTH
                }
                playerIdBySeat[mySeat] = localPlayerId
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

            // Propagate updated username & custom photo live if connected to a room
            val room = _uiState.value.privateRoom
            if (room.isConnected) {
                when (room.channel) {
                    PrivateChannel.ONLINE_ROOM -> {
                        if (room.roomCode.length == 4) {
                            onlineRoomManager.updatePlayerProfile(room.roomCode, localPlayerId, cleanName, newAvatarBase64)
                        }
                    }
                    PrivateChannel.BLUETOOTH_NEARBY -> {
                        if (room.isHost) {
                            broadcastPeerLobbySync()
                        } else {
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

    fun updateSettings(
        soundEnabled: Boolean,
        vibrationEnabled: Boolean,
        matchTargetScore: Int,
        teamXName: String,
        teamYName: String,
    ) {
        sfx.soundEnabled = soundEnabled
        sfx.vibrationEnabled = vibrationEnabled
        sfx.haptic(10)
        viewModelScope.launch {
            prefsRepo.saveSettings(
                soundEnabled = soundEnabled,
                vibrationEnabled = vibrationEnabled,
                matchTargetScore = matchTargetScore,
                teamXName = teamXName,
                teamYName = teamYName,
            )
        }
    }

    fun updatePrivateRoom(transform: (PrivateRoomState) -> PrivateRoomState) {
        _uiState.update { curr ->
            val updated = transform(curr.privateRoom)
            val normalizedSeats = if (!updated.isConnected && updated.isHost) {
                buildInitialHostSeats(
                    hostName = curr.localPlayerName,
                    format = updated.format,
                    existing = updated.joinedSeats,
                )
            } else {
                updated.joinedSeats
            }
            curr.copy(privateRoom = updated.copy(joinedSeats = normalizedSeats))
        }
        val curr = _uiState.value
        val room = curr.privateRoom
        if (room.isConnected && room.isHost) {
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (room.roomCode.length == 4) {
                        onlineRoomManager.updateRoomSettings(
                            code = room.roomCode,
                            hostId = localPlayerId,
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
        hostName: String,
        format: PrivateFormat,
        existing: Map<SeatId, String>,
    ): Map<SeatId, String> {
        val result = mutableMapOf<SeatId, String>()
        if (hostName.isNotBlank()) {
            result[SeatId.SOUTH] = hostName
        }
        if (format == PrivateFormat.TWO_FRIENDS_TWO_BOTS) {
            result[SeatId.NORTH] = "Bot"
            result[SeatId.EAST] = "Bot"
            existing[SeatId.WEST]?.takeIf { it.isNotBlank() && it != "Bot" && it != "Bot 1" }?.let { result[SeatId.WEST] = it }
        } else {
            existing[SeatId.WEST]?.takeIf { it.isNotBlank() && it != "Bot" && it != "Bot 1" }?.let { result[SeatId.WEST] = it }
            existing[SeatId.NORTH]?.takeIf { it.isNotBlank() && it != "Bot" && it != "Partner" }?.let { result[SeatId.NORTH] = it }
            existing[SeatId.EAST]?.takeIf { it.isNotBlank() && it != "Bot" && it != "Bot 2" }?.let { result[SeatId.EAST] = it }
        }
        return result
    }

    fun regeneratePrivateRoomCode() {
        sfx.haptic(10)
        val room = _uiState.value.privateRoom
        if (room.channel == PrivateChannel.ONLINE_ROOM) {
            createOnlineRoom()
        } else {
            val code = Random.nextInt(1000, 10000).toString()
            updatePrivateRoom { it.copy(roomCode = code) }
        }
    }

    /**
     * 1. ONLINE ROOM (Firebase Realtime Database): Host generates unique 4-digit room code.
     */
    fun createOnlineRoom() {
        sfx.haptic(14)
        disconnectPrivateRoom(keepInputs = true)
        val curr = _uiState.value
        val room = curr.privateRoom
        val hostName = curr.localPlayerName.trim()
        remoteHumanSeats.clear()

        _uiState.update {
            it.copy(
                privateRoom = it.privateRoom.copy(
                    channel = PrivateChannel.ONLINE_ROOM,
                    isHost = true,
                    isBusy = true,
                    isConnected = false,
                    localSeat = SeatId.SOUTH,
                    errorMessage = null,
                    statusMessage = "Creating Online Room...",
                )
            )
        }

        onlineRoomManager.createRoom(
            hostId = localPlayerId,
            hostName = hostName,
            avatarBase64 = curr.localAvatarBase64,
            format = room.format,
            teamXName = room.teamXName,
            teamYName = room.teamYName,
            onCreated = { code ->
                prefsRepo.saveActiveOnlineSessionSync(
                    roomCode = code,
                    playerId = localPlayerId,
                    seat = SeatId.SOUTH,
                    teamId = SeatId.SOUTH.team,
                    isHost = true,
                )
                viewModelScope.launch {
                    prefsRepo.saveLastOnlineRoomCode(code)
                    prefsRepo.saveActiveOnlineSession(
                        roomCode = code,
                        playerId = localPlayerId,
                        seat = SeatId.SOUTH,
                        isHost = true,
                    )
                }
                playerIdBySeat[SeatId.SOUTH] = localPlayerId
                curr.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { avatarCache[localPlayerId] = it }
                val seats = buildInitialHostSeats(hostName, room.format, emptyMap())
                val presence = seats.keys.associateWith { true }
                _uiState.update { state ->
                    val hostAvatars = state.localAvatarBase64?.takeIf { it.isNotBlank() }
                        ?.let { mapOf(SeatId.SOUTH to it) } ?: emptyMap()
                    state.copy(
                        localSeat = SeatId.SOUTH,
                        playerNames = state.playerNames.toMutableMap().apply {
                            putAll(seats)
                        },
                        seatAvatarBase64 = hostAvatars,
                        peerOnlineStatus = presence,
                        privateRoom = state.privateRoom.copy(
                            isHost = true,
                            isConnected = true,
                            isBusy = false,
                            roomCode = code,
                            localSeat = SeatId.SOUTH,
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
     * 2. ONLINE ROOM (Firebase Realtime Database): Client joins by 4-digit code or automatically reclaims seat.
     */
    fun joinOnlineRoom(codeInput: String) {
        sfx.haptic(14)
        disconnectPrivateRoom(keepInputs = true)
        val cleanCode = codeInput.trim()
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
            playerId = localPlayerId,
            playerName = playerName,
            avatarBase64 = localAvatarB64,
            onJoined = { assignedSeat ->
                playerIdBySeat[assignedSeat] = localPlayerId
                localAvatarB64?.takeIf { it.isNotBlank() }?.let { avatarCache[localPlayerId] = it }
                prefsRepo.saveActiveOnlineSessionSync(
                    roomCode = cleanCode,
                    playerId = localPlayerId,
                    seat = assignedSeat,
                    teamId = assignedSeat.team,
                    isHost = false,
                )
                viewModelScope.launch {
                    prefsRepo.saveLastOnlineRoomCode(cleanCode)
                    prefsRepo.saveActiveOnlineSession(
                        roomCode = cleanCode,
                        playerId = localPlayerId,
                        seat = assignedSeat,
                        isHost = false,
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
                            isHost = false,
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
            },
        )
    }

    /**
     * 3. OFFLINE BLUETOOTH / NEARBY (Google Nearby Connections P2P_STAR): Host starts advertising.
     */
    fun startNearbyHost() {
        sfx.haptic(14)
        disconnectPrivateRoom(keepInputs = true)
        val curr = _uiState.value
        val hostName = curr.localPlayerName.ifBlank { "DAK Host" }
        val format = curr.privateRoom.format
        peerSeatByPlayerId.clear()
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
            val seats = buildInitialHostSeats(hostName, format, emptyMap())
            val presence = seats.keys.associateWith { true }
            _uiState.update { state ->
                val hostAvatars = state.localAvatarBase64?.takeIf { it.isNotBlank() }
                    ?.let { mapOf(SeatId.SOUTH to it) } ?: emptyMap()
                state.copy(
                    localSeat = SeatId.SOUTH,
                    playerNames = state.playerNames.toMutableMap().apply {
                        putAll(seats)
                    },
                    seatAvatarBase64 = hostAvatars,
                    peerOnlineStatus = presence,
                    privateRoom = state.privateRoom.copy(
                        isHost = true,
                        isConnected = true,
                        isBusy = false,
                        isNearbyHosting = true,
                        isNearbyScanning = false,
                        localSeat = SeatId.SOUTH,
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
        sfx.haptic(12)
        disconnectPrivateRoom(keepInputs = true)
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
        sfx.haptic(14)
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

    fun onNearbyPermissionsDenied() {
        _uiState.update { state ->
            state.copy(
                privateRoom = state.privateRoom.copy(
                    isBusy = false,
                    isNearbyHosting = false,
                    isNearbyScanning = false,
                    errorMessage = "Bluetooth & Nearby permissions are required for Offline Nearby play.",
                )
            )
        }
    }

    fun disconnectPrivateRoom(keepInputs: Boolean = false) {
        disconnectGraceJobs.values.forEach { it.cancel() }
        disconnectGraceJobs.clear()
        pendingAckTimeoutJob?.cancel()
        ignoredQuickChatIds.clear()
        onlineRoomManager.disconnect()
        nearbyBluetoothManager.stopAll()
        peerSeatByPlayerId.clear()
        nearbyEndpointBySeat.clear()
        remoteHumanSeats.clear()
        playerIdBySeat.clear()
        avatarCache.clear()
        lastBroadcastHandSigBySeat.clear()
        optimisticRollbackState = null
        lastAppliedStateSeq = 0L
        hostClockOffsetMs = 0L
        if (!keepInputs) {
            viewModelScope.launch { prefsRepo.clearActiveOnlineSession() }
        }
        _uiState.update { curr ->
            val hostName = curr.localPlayerName.trim()
            val room = curr.privateRoom
            val localAvatarOnly = curr.localAvatarBase64?.takeIf { it.isNotBlank() }
                ?.let { mapOf(SeatId.SOUTH to it) } ?: emptyMap()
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
                    isBusy = false,
                    isNearbyHosting = false,
                    isNearbyScanning = false,
                    discoveredNearbyHosts = emptyList(),
                    connectedPeerCount = 0,
                    localSeat = SeatId.SOUTH,
                    roomCode = if (keepInputs) room.roomCode else "",
                    statusMessage = null,
                    errorMessage = null,
                    joinedSeats = buildInitialHostSeats(hostName, room.format, emptyMap()),
                    peerPresence = mapOf(SeatId.SOUTH to true, SeatId.NORTH to true, SeatId.EAST to true),
                    joinedAvatarBase64 = localAvatarOnly,
                )
            )
        }
    }

    private fun schedulePeerDisconnectGrace(seat: SeatId, peerName: String) {
        val stateNow = _uiState.value
        if (!isActiveMultiplayerHost() || stateNow.phase == GamePhase.TITLE || stateNow.phase == GamePhase.MATCH_OVER) return
        if (disconnectGraceJobs[seat]?.isActive == true) return
        val deadlineMs = System.currentTimeMillis() + 45_000L
        _uiState.update { curr ->
            curr.copy(
                peerOnlineStatus = curr.peerOnlineStatus + (seat to false),
                peerDisconnectDeadlinesMs = curr.peerDisconnectDeadlinesMs + (seat to deadlineMs),
            )
        }
        broadcastAuthoritativeStateIfNeeded()
        disconnectGraceJobs[seat] = viewModelScope.launch {
            delay(45_000L)
            val curr = _uiState.value
            val room = curr.privateRoom
            if (!isActiveMultiplayerHost() || curr.phase == GamePhase.TITLE || curr.phase == GamePhase.MATCH_OVER) return@launch
            if (curr.peerOnlineStatus[seat] == true) return@launch
            val reason = "$peerName left the match (connection timed out)"
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (room.roomCode.length == 4) {
                        onlineRoomManager.dismissRoom(room.roomCode, reason)
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY -> {
                    val msg = DakSyncCodec.encodeMatchDismissed(reason)
                    viewModelScope.launch(bgCodecDispatcher) { nearbyBluetoothManager.broadcastJson(msg) }
                }
            }
            handleMatchDismissed(reason)
        }
    }

    private fun cancelPeerDisconnectGrace(seat: SeatId): Boolean {
        val hadJob = disconnectGraceJobs.remove(seat) != null
        val hadDeadline = seat in _uiState.value.peerDisconnectDeadlinesMs
        if (hadDeadline) {
            _uiState.update { curr ->
                curr.copy(peerDisconnectDeadlinesMs = curr.peerDisconnectDeadlinesMs - seat)
            }
        }
        return hadJob || hadDeadline
    }

    private fun handleMatchDismissed(reason: String) {
        viewModelScope.launch {
            prefsRepo.clearActiveOnlineSession()
            cancelActiveJobs()
            disconnectGraceJobs.values.forEach { it.cancel() }
            disconnectGraceJobs.clear()
            pendingAckTimeoutJob?.cancel()
            onlineRoomManager.disconnect()
            nearbyBluetoothManager.stopAll()
            peerSeatByPlayerId.clear()
            nearbyEndpointBySeat.clear()
            remoteHumanSeats.clear()
            playerIdBySeat.clear()
            avatarCache.clear()
            lastBroadcastHandSigBySeat.clear()
            optimisticRollbackState = null
            lastAppliedStateSeq = 0L
            hostClockOffsetMs = 0L
            hasRecordedCurrentMatchStats = false
            _uiState.update { curr ->
                val hostName = curr.localPlayerName.trim()
                val room = curr.privateRoom
                val localAvatarOnly = curr.localAvatarBase64?.takeIf { it.isNotBlank() }
                    ?.let { mapOf(SeatId.SOUTH to it) } ?: emptyMap()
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
                        isBusy = false,
                        isNearbyHosting = false,
                        isNearbyScanning = false,
                        discoveredNearbyHosts = emptyList(),
                        connectedPeerCount = 0,
                        localSeat = SeatId.SOUTH,
                        roomCode = "",
                        statusMessage = null,
                        errorMessage = null,
                        joinedSeats = buildInitialHostSeats(hostName, room.format, emptyMap()),
                        peerPresence = mapOf(SeatId.SOUTH to true, SeatId.NORTH to true, SeatId.EAST to true),
                        joinedAvatarBase64 = localAvatarOnly,
                    ),
                )
            }
        }
    }

    fun clearDismissedMatchReason() {
        _uiState.update { it.copy(dismissedMatchReason = null) }
    }

    fun rejoinSavedOnlineSession() {
        val session = _uiState.value.rejoinPromptSession ?: return
        rejoinSavedOnlineSessionFor(session)
    }

    private fun rejoinSavedOnlineSessionFor(session: SavedOnlineSession) {
        val playerName = _uiState.value.localPlayerName.ifBlank { "Friend" }
        _uiState.update { it.copy(rejoinPromptSession = null) }

        if (!session.isHost) {
            joinOnlineRoom(session.roomCode)
            return
        }

        prefsRepo.saveActiveOnlineSessionSync(
            roomCode = session.roomCode,
            playerId = localPlayerId,
            seat = SeatId.SOUTH,
            teamId = TeamId.X,
            isHost = true,
        )

        _uiState.update { curr ->
            curr.copy(
                matchMode = MatchMode.PRIVATE,
                localSeat = SeatId.SOUTH,
                privateRoom = curr.privateRoom.copy(
                    channel = PrivateChannel.ONLINE_ROOM,
                    isHost = true,
                    isBusy = true,
                    roomCode = session.roomCode,
                    localSeat = SeatId.SOUTH,
                    statusMessage = "Rejoining Room #${session.roomCode}...",
                    errorMessage = null,
                ),
            )
        }

        onlineRoomManager.rejoinAsHost(
            code = session.roomCode,
            hostId = localPlayerId,
            hostName = playerName,
            avatarBase64 = _uiState.value.localAvatarBase64,
        ) { stateJson, handsMap, format, teamX, teamY, players, presence, avatars, playerIdsBySeat ->
            viewModelScope.launch(bgCodecDispatcher) {
                remoteHumanSeats.clear()
                lastBroadcastHandSigBySeat.clear()
                players.keys.forEach { seat ->
                    if (seat != SeatId.SOUTH) {
                        val isLockedBot = format == PrivateFormat.TWO_FRIENDS_TWO_BOTS &&
                            (seat == SeatId.NORTH || seat == SeatId.EAST)
                        if (!isLockedBot) remoteHumanSeats.add(seat)
                    }
                }
                val base = _uiState.value
                val merged = if (!stateJson.isNullOrBlank()) {
                    DakSyncCodec.applySanitizedPublicState(base, stateJson, SeatId.SOUTH)
                } else {
                    base
                }
                val restoredHands = merged.hands.toMutableMap()
                for (seat in SeatId.entries) {
                    handsMap[seat]?.let { hJson ->
                        DakSyncCodec.decodePrivateHand(hJson)?.let { (decodedSeat, cards) ->
                            restoredHands[decodedSeat] = if (decodedSeat == SeatId.SOUTH) {
                                DakRulesAndAi.sortHand(cards)
                            } else {
                                cards
                            }
                        }
                    }
                }
                // Restore Host's remaining deck backup so mid-round Wave 2/3 dealing continues cleanly
                val restoredDeck = prefsRepo.loadHostDeckBackupSync()?.let { DakSyncCodec.decodeDeckList(it) }
                if (restoredDeck != null) {
                    deckQueue = restoredDeck.toMutableList()
                }
                hostStateSeq.set(maxOf(hostStateSeq.get(), merged.stateSeq))
                val syncedNames = SeatId.entries.associateWith { seat ->
                    players[seat]?.takeIf { it.isNotBlank() } ?: defaultBotNameForSeat(seat)
                }
                val cleanedDeadlines = merged.peerDisconnectDeadlinesMs.filterKeys { seat ->
                    presence[seat] == false
                }
                val mergedAvatars = resolveCachedAvatars(
                    seatAvatars = avatars,
                    idsBySeat = playerIdsBySeat,
                    localSeat = SeatId.SOUTH,
                    localAvatarB64 = base.localAvatarBase64,
                )
                val restoredState = merged.copy(
                    matchMode = MatchMode.PRIVATE,
                    localSeat = SeatId.SOUTH,
                    hands = restoredHands,
                    playerNames = syncedNames,
                    teamNames = mapOf(TeamId.X to teamX, TeamId.Y to teamY),
                    seatAvatarBase64 = mergedAvatars,
                    peerOnlineStatus = presence,
                    peerDisconnectDeadlinesMs = cleanedDeadlines,
                    remoteHumanSeats = remoteHumanSeats.toSet(),
                    isWaitingForHostAck = false,
                    pendingActionSeq = 0L,
                    privateRoom = base.privateRoom.copy(
                        channel = PrivateChannel.ONLINE_ROOM,
                        isHost = true,
                        isConnected = true,
                        isBusy = false,
                        roomCode = session.roomCode,
                        localSeat = SeatId.SOUTH,
                        format = format,
                        teamXName = teamX,
                        teamYName = teamY,
                        joinedSeats = players,
                        peerPresence = presence,
                        joinedAvatarBase64 = mergedAvatars,
                        connectedPeerCount = remoteHumanSeats.size,
                        statusMessage = "Rejoined Room #${session.roomCode}",
                        errorMessage = null,
                    ),
                )
                withContext(Dispatchers.Main.immediate) {
                    _uiState.value = restoredState
                    when (restoredState.phase) {
                        GamePhase.DEALING_WAVE_1 -> {
                            startRound(
                                roundNumber = restoredState.roundNumber,
                                dealerSeat = restoredState.dealerSeat,
                                mode = MatchMode.PRIVATE,
                                names = restoredState.playerNames,
                                teams = restoredState.teamNames,
                                keepHistory = restoredState.roundHistory.isNotEmpty(),
                            )
                        }
                        GamePhase.DEALING_WAVE_2, GamePhase.DEALING_WAVE_3 -> {
                            matchJob?.cancel()
                            matchJob = viewModelScope.launch {
                                val targetCounts = listOf(9, 13)
                                val dealOrder = DakRulesAndAi.getOrderStartingRightOf(restoredState.dealerSeat)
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
                                                    hands = s.hands + (seat to if (seat == SeatId.SOUTH) DakRulesAndAi.sortHand(nextHand) else nextHand),
                                                    remainingDeckCount = deckQueue.size,
                                                )
                                            }
                                        }
                                    }
                                }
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
                                broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)
                            }
                        }
                        GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY -> {
                            activateTurnTimerAndAi()
                            broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)
                        }
                        GamePhase.ROUND_SUMMARY -> {
                            scheduleNextRoundAutoStart()
                            broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)
                        }
                        else -> Unit
                    }
                }
            }
        }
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
            autoSaveOfflineMatchAsync()
            returnToHome()
        }
    }

    fun exitFinishedPrivateMatch() {
        val curr = _uiState.value
        val room = curr.privateRoom
        if (curr.matchMode == MatchMode.PRIVATE && room.isConnected && room.channel == PrivateChannel.ONLINE_ROOM && room.roomCode.length == 4) {
            val leaverName = curr.localPlayerName.ifBlank { "A player" }
            onlineRoomManager.dismissRoom(room.roomCode, "$leaverName returned to Home")
        }
        viewModelScope.launch { prefsRepo.clearActiveOnlineSession() }
        returnToHome()
    }

    fun cancelLeaveMatch() {
        _uiState.update { it.copy(leaveMatchConfirmOpen = false) }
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
                    if (room.roomCode.length == 4) {
                        onlineRoomManager.dismissRoom(room.roomCode, reason)
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY -> {
                    val msg = DakSyncCodec.encodeMatchDismissed(reason)
                    viewModelScope.launch(bgCodecDispatcher) { nearbyBluetoothManager.broadcastJson(msg) }
                }
            }
        }
        viewModelScope.launch { prefsRepo.clearActiveOnlineSession() }
        returnToHome()
    }

    private fun defaultBotNameForSeat(seat: SeatId): String = when (seat) {
        SeatId.SOUTH -> _uiState.value.localPlayerName
        SeatId.WEST -> "Bot"
        SeatId.NORTH -> "Bot"
        SeatId.EAST -> "Bot"
    }

    private fun resolveCachedAvatars(
        seatAvatars: Map<SeatId, String>,
        idsBySeat: Map<SeatId, String>,
        localSeat: SeatId,
        localAvatarB64: String?,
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
            avatarCache[localPlayerId] = localAvatarB64
            playerIdBySeat[localSeat] = localPlayerId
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
        pendingAckTimeoutJob = viewModelScope.launch {
            delay(4_000L)
            if (isRemoteClient() && _uiState.value.isWaitingForHostAck) {
                val rollback = optimisticRollbackState
                optimisticRollbackState = null
                _uiState.update { curr ->
                    val target = if (rollback != null && rollback.stateSeq >= curr.stateSeq) rollback else curr
                    target.copy(isWaitingForHostAck = false, pendingActionSeq = 0L)
                }
            }
        }
    }

    private fun handleOnlineLobbySync(
        players: Map<SeatId, String>,
        presence: Map<SeatId, Boolean>,
        avatars: Map<SeatId, String>,
        playerIdsBySeat: Map<SeatId, String>,
        teamX: String,
        teamY: String,
        format: PrivateFormat,
    ) {
        val currState = _uiState.value
        val room = currState.privateRoom
        var anyPeerReconnected = false
        if (room.isHost) {
            remoteHumanSeats.clear()
            players.keys.forEach { seat ->
                if (seat != SeatId.SOUTH) {
                    val isLockedBot = format == PrivateFormat.TWO_FRIENDS_TWO_BOTS &&
                        (seat == SeatId.NORTH || seat == SeatId.EAST)
                    if (!isLockedBot) remoteHumanSeats.add(seat)
                }
            }
            if (currState.phase != GamePhase.TITLE && currState.phase != GamePhase.MATCH_OVER) {
                remoteHumanSeats.forEach { seat ->
                    val online = presence[seat] ?: true
                    if (online) {
                        if (cancelPeerDisconnectGrace(seat)) {
                            anyPeerReconnected = true
                        }
                    } else {
                        schedulePeerDisconnectGrace(seat, players[seat] ?: "A player")
                    }
                }
            }
        }
        _uiState.update { curr ->
            val syncedNames = SeatId.entries.associateWith { seat ->
                players[seat]?.takeIf { it.isNotBlank() } ?: defaultBotNameForSeat(seat)
            }
            val inferredRemoteHumans = players.keys.filter { seat ->
                seat != curr.localSeat &&
                    !(format == PrivateFormat.TWO_FRIENDS_TWO_BOTS && (seat == SeatId.NORTH || seat == SeatId.EAST))
            }.toSet()
            val updatedPings = curr.peerPingMs.toMutableMap().apply {
                inferredRemoteHumans.forEach { seat ->
                    if (seat !in this) put(seat, 65)
                }
            }
            val updatedDeadlines = curr.peerDisconnectDeadlinesMs.filterKeys { seat ->
                presence[seat] == false
            }
            val mergedAvatars = resolveCachedAvatars(
                seatAvatars = avatars,
                idsBySeat = playerIdsBySeat,
                localSeat = curr.localSeat,
                localAvatarB64 = curr.localAvatarBase64,
            )
            curr.copy(
                playerNames = syncedNames,
                teamNames = mapOf(
                    TeamId.X to teamX.ifBlank { "Team X" },
                    TeamId.Y to teamY.ifBlank { "Team Y" },
                ),
                seatAvatarBase64 = mergedAvatars,
                peerOnlineStatus = presence,
                peerDisconnectDeadlinesMs = updatedDeadlines,
                peerPingMs = updatedPings,
                remoteHumanSeats = inferredRemoteHumans,
                privateRoom = curr.privateRoom.copy(
                    format = format,
                    teamXName = teamX,
                    teamYName = teamY,
                    joinedSeats = players,
                    peerPresence = presence,
                    joinedAvatarBase64 = mergedAvatars,
                    connectedPeerCount = players.keys.count { seat ->
                        seat != SeatId.SOUTH &&
                            !(format == PrivateFormat.TWO_FRIENDS_TWO_BOTS && (seat == SeatId.NORTH || seat == SeatId.EAST))
                    },
                )
            )
        }
        if (anyPeerReconnected && room.isHost && _uiState.value.phase != GamePhase.TITLE) {
            broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)
        }
    }

    private fun handlePeerJson(json: String, senderEndpointId: String?) {
        val type = runCatching { JSONObject(json).optString("type") }.getOrNull() ?: return
        when (type) {
            "LOBBY_SYNC" -> {
                val payload = DakSyncCodec.decodeLobbySync(json) ?: return
                val assignedSeat = payload.assignedSeatsByPlayerId[localPlayerId] ?: _uiState.value.localSeat
                val idsBySeat = payload.assignedSeatsByPlayerId.entries.associate { (pid, s) -> s to pid }
                _uiState.update { curr ->
                    val syncedNames = SeatId.entries.associateWith { seat ->
                        payload.joinedSeats[seat]?.takeIf { it.isNotBlank() } ?: defaultBotNameForSeat(seat)
                    }
                    val mergedAvatars = resolveCachedAvatars(
                        seatAvatars = payload.seatAvatars,
                        idsBySeat = idsBySeat,
                        localSeat = assignedSeat,
                        localAvatarB64 = curr.localAvatarBase64,
                    )
                    curr.copy(
                        matchMode = MatchMode.PRIVATE,
                        localSeat = assignedSeat,
                        playerNames = syncedNames,
                        teamNames = mapOf(
                            TeamId.X to payload.teamXName.ifBlank { "Team X" },
                            TeamId.Y to payload.teamYName.ifBlank { "Team Y" },
                        ),
                        seatAvatarBase64 = mergedAvatars,
                        peerOnlineStatus = payload.presence,
                        privateRoom = curr.privateRoom.copy(
                            format = payload.format,
                            teamXName = payload.teamXName,
                            teamYName = payload.teamYName,
                            joinedSeats = payload.joinedSeats,
                            peerPresence = payload.presence,
                            joinedAvatarBase64 = mergedAvatars,
                            localSeat = assignedSeat,
                            statusMessage = "Connected as ${payload.joinedSeats[assignedSeat] ?: curr.localPlayerName} (Seat: ${assignedSeat.name}). Waiting for Host...",
                            errorMessage = null,
                        )
                    )
                }
            }
            "PUBLIC_STATE" -> handleRemotePublicState(json)
            "PRIVATE_HAND" -> handleRemotePrivateHand(json)
            "ACTION_REJECTED" -> {
                val rej = DakSyncCodec.decodeActionRejected(json) ?: return
                if (rej.seat == _uiState.value.localSeat) {
                    pendingAckTimeoutJob?.cancel()
                    val rollback = optimisticRollbackState
                    optimisticRollbackState = null
                    _uiState.update { curr ->
                        (rollback ?: curr).copy(
                            isWaitingForHostAck = false,
                            pendingActionSeq = 0L,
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
                    }
                    val verifiedSeat = expectedSeat ?: qc.seat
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
            "MATCH_DISMISSED" -> {
                val reason = DakSyncCodec.decodeMatchDismissed(json) ?: "A player left the match"
                handleMatchDismissed(reason)
            }
            else -> handleIncomingPacket(json, senderEndpointId = senderEndpointId)
        }
    }

    private fun handleRemotePublicState(publicJson: String) {
        viewModelScope.launch(bgCodecDispatcher) {
            val incomingSeq = DakSyncCodec.extractStateSeq(publicJson)
            if (incomingSeq > 0L && incomingSeq <= lastAppliedStateSeq) {
                return@launch
            }
            if (incomingSeq > 0L) {
                lastAppliedStateSeq = incomingSeq
            }
            val hostClockMs = DakSyncCodec.extractHostClockMs(publicJson)
            if (hostClockMs > 0L) {
                hostClockOffsetMs = hostClockMs - System.currentTimeMillis()
            }

            pendingAckTimeoutJob?.cancel()
            optimisticRollbackState = null

            val prevSnapshot = _uiState.value
            val localSeat = prevSnapshot.localSeat
            val channel = prevSnapshot.privateRoom.channel
            val measuredHostPing = when {
                lastClientActionElapsedMs > 0L -> {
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
            _uiState.update { curr ->
                val merged = DakSyncCodec.applySanitizedPublicState(
                    current = curr,
                    json = publicJson,
                    localSeat = localSeat,
                    clockOffsetMs = hostClockOffsetMs,
                )
                val nextPings = if (measuredHostPing != null && localSeat != SeatId.SOUTH) {
                    merged.peerPingMs + (SeatId.SOUTH to measuredHostPing)
                } else {
                    merged.peerPingMs
                }
                val finalized = merged.copy(
                    matchMode = MatchMode.PRIVATE,
                    localSeat = localSeat,
                    isWaitingForHostAck = false,
                    pendingActionSeq = 0L,
                    peerPingMs = nextPings,
                )
                mergedSnapshot = finalized
                finalized
            }

            val merged = mergedSnapshot ?: return@launch
            if (merged.phase == GamePhase.DEALING_WAVE_1 && prevSnapshot.phase != GamePhase.DEALING_WAVE_1) {
                roundCardMemory.reset()
                humanObserver.resetForNewRound()
                if (merged.roundNumber == 1) {
                    hasRecordedCurrentMatchStats = false
                    if (merged.privateRoom.channel == PrivateChannel.ONLINE_ROOM && merged.privateRoom.roomCode.length == 4) {
                        prefsRepo.saveActiveOnlineSessionSync(
                            roomCode = merged.privateRoom.roomCode,
                            playerId = localPlayerId,
                            seat = localSeat,
                            teamId = localSeat.team,
                            isHost = false,
                        )
                    }
                }
            }
            // Silently observe online human bids, trump reveals, leads, and round outcomes on Client too
            if (merged.phase == GamePhase.HIDE_TRUMP &&
                prevSnapshot.phase == GamePhase.BIDDING &&
                merged.highestBidder != null &&
                merged.highestBid != null
            ) {
                humanObserver.observeWinningBid(
                    bidderSeat = merged.highestBidder,
                    bidAmount = merged.highestBid,
                    isHumanSeat = isHumanSeat(merged.highestBidder, merged),
                )
            }
            if (merged.trump.isRevealed && !prevSnapshot.trump.isRevealed) {
                val revealer = merged.trump.revealedBy
                if (revealer != null) {
                    roundCardMemory.recordShowTrumpVoid(revealer, merged.leadSuit)
                    humanObserver.observeTrumpReveal(
                        revealerSeat = revealer,
                        trickNumber = merged.trickNumber.coerceAtLeast(1),
                        isHumanSeat = isHumanSeat(revealer, merged),
                    )
                }
            }
            val prevPlayedIds = prevSnapshot.currentTrickPlays.map { it.card.id }.toSet()
            merged.currentTrickPlays.forEachIndexed { idx, play ->
                if (play.card.id !in prevPlayedIds) {
                    if (idx == 0 && prevSnapshot.currentTrickPlays.isEmpty()) {
                        humanObserver.observeLeadCard(
                            leaderSeat = play.seat,
                            leadCard = play.card,
                            isHumanSeat = isHumanSeat(play.seat, merged),
                            wasMasterOrHigh = play.card.rank >= 13,
                        )
                    }
                    roundCardMemory.recordPlay(play.seat, play.card, merged.leadSuit)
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
                humanObserver.observeTrickWon(merged.trickResolution.winningTeam)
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
                    val updatedProfile = humanObserver.applyRoundLearning(
                        current = aiLearningProfile,
                        callingTeam = lastHist.callingTeam,
                        bidMade = callingDelta > 0,
                        callingDelta = callingDelta,
                        incrementMatchCount = merged.phase == GamePhase.MATCH_OVER,
                    )
                    aiLearningProfile = updatedProfile
                    prefsRepo.saveAiLearningProfile(updatedProfile)
                }
            }
            if (merged.phase == GamePhase.MATCH_OVER && prevSnapshot.phase != GamePhase.MATCH_OVER) {
                val won = merged.matchWinnerTeam == localSeat.team
                if (won) sfx.playVictoryFanfare() else sfx.playDefeatTone()
                sfx.hapticTurnOrReveal()
                recordMatchStatsOnce(
                    didWin = won,
                    pointsEarned = merged.cumulativePoints[localSeat.team] ?: 0,
                )
                if (merged.privateRoom.channel == PrivateChannel.ONLINE_ROOM) {
                    prefsRepo.clearActiveOnlineSession()
                }
            }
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

    private fun handleRemotePrivateHand(handJson: String) {
        viewModelScope.launch(bgCodecDispatcher) {
            val (seat, cards) = DakSyncCodec.decodePrivateHand(handJson) ?: return@launch
            val localSeat = _uiState.value.localSeat
            if (seat != localSeat) return@launch
            val sorted = DakRulesAndAi.sortHand(cards)
            _uiState.update { curr ->
                curr.copy(hands = curr.hands + (localSeat to sorted))
            }
        }
    }

    private fun handleIncomingPacket(packetJson: String, senderEndpointId: String? = null) {
        viewModelScope.launch(bgCodecDispatcher) {
            val packet = DakSyncCodec.decodeClientPacket(packetJson) ?: return@launch
            val packetTs = DakSyncCodec.extractClientPacketTs(packetJson)
            val clientSeq = runCatching { JSONObject(packetJson).optLong("seq", 0L) }.getOrDefault(0L)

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
                }
                if (seatForPing != null) {
                    val oneWay = (onlineRoomManager.currentServerTimeMs() - packetTs).coerceIn(15L, 2500L)
                    updatePeerPing(seatForPing, (oneWay * 2).toInt().coerceIn(25, 2500))
                }
            }
            withContext(Dispatchers.Main.immediate) {
                when (packet) {
                    is DakSyncCodec.ClientPacket.JoinHello -> {
                        val curr = _uiState.value
                        val room = curr.privateRoom
                        if (!room.isHost) return@withContext

                        val cleanPeerName = packet.playerName.trim().ifBlank { "Friend" }
                        if (!packet.avatarBase64.isNullOrBlank()) {
                            avatarCache[packet.playerId] = packet.avatarBase64
                        }

                        // Automatic rejoin if same playerId reconnects
                        val existingSeat = peerSeatByPlayerId[packet.playerId]
                        val seatToAssign = existingSeat ?: run {
                            val candidates = if (room.format == PrivateFormat.FOUR_FRIENDS) {
                                listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST)
                            } else {
                                listOf(SeatId.WEST)
                            }
                            candidates.firstOrNull { it !in remoteHumanSeats }
                        } ?: return@withContext

                        peerSeatByPlayerId[packet.playerId] = seatToAssign
                        playerIdBySeat[seatToAssign] = packet.playerId
                        if (senderEndpointId != null) {
                            nearbyEndpointBySeat[seatToAssign] = senderEndpointId
                        }
                        remoteHumanSeats.add(seatToAssign)
                        cancelPeerDisconnectGrace(seatToAssign)

                        _uiState.update { state ->
                            val updatedSeats = state.privateRoom.joinedSeats + (seatToAssign to cleanPeerName)
                            val updatedPresence = state.privateRoom.peerPresence + (seatToAssign to true)
                            val updatedNames = state.playerNames + (seatToAssign to cleanPeerName)
                            val resolvedAvatar = packet.avatarBase64?.takeIf { it.isNotBlank() } ?: avatarCache[packet.playerId]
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
                            broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)
                        }
                    }
                    is DakSyncCodec.ClientPacket.Bid -> {
                        if (!submitBidAction(packet.seat, BidActionType.BID, packet.amount)) {
                            notifyClientActionRejected(packet.seat, clientSeq, senderEndpointId, "Invalid bid")
                        }
                    }
                    is DakSyncCodec.ClientPacket.Pass -> {
                        if (!submitBidAction(packet.seat, BidActionType.PASS)) {
                            notifyClientActionRejected(packet.seat, clientSeq, senderEndpointId, "Pass not allowed")
                        }
                    }
                    is DakSyncCodec.ClientPacket.HideTrump -> {
                        if (!commitHiddenTrump(packet.seat, packet.cardId)) {
                            notifyClientActionRejected(packet.seat, clientSeq, senderEndpointId, "Hide trump rejected")
                        }
                    }
                    is DakSyncCodec.ClientPacket.PlayCard -> {
                        val curr = _uiState.value
                        val accepted = if (curr.phase != GamePhase.TRICK_PLAY ||
                            curr.activeTurnSeat != packet.seat ||
                            curr.isTrickResolving ||
                            curr.trickResolution != null ||
                            curr.trump.isAnimatingReveal ||
                            packet.seat.seatIndex in curr.centerTrickCards
                        ) {
                            false
                        } else {
                            playCard(packet.seat, packet.cardId)
                        }
                        if (!accepted) {
                            notifyClientActionRejected(packet.seat, clientSeq, senderEndpointId, "Card play rejected")
                        }
                    }
                    is DakSyncCodec.ClientPacket.ShowTrump -> {
                        if (!triggerShowTrump(packet.seat)) {
                            notifyClientActionRejected(packet.seat, clientSeq, senderEndpointId, "Show trump rejected")
                        }
                    }
                    is DakSyncCodec.ClientPacket.QuickChat -> {
                        if (packet.seat != _uiState.value.localSeat) {
                            showSeatReaction(packet.seat, packet.text)
                        }
                    }
                    is DakSyncCodec.ClientPacket.RematchVote -> {
                        val curr = _uiState.value
                        if (!curr.privateRoom.isHost || curr.phase != GamePhase.MATCH_OVER) return@withContext
                        _uiState.update { state ->
                            state.copy(rematchRequestedBySeats = state.rematchRequestedBySeats + packet.seat)
                        }
                        showSeatReaction(packet.seat, "Rematch! 🔥")
                        broadcastAuthoritativeStateIfNeeded()
                    }
                }
            }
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
        }
        broadcastAuthoritativeStateIfNeeded()
    }

    private fun broadcastPeerLobbySync() {
        val stateNow = _uiState.value
        val room = stateNow.privateRoom
        if (!room.isHost || !room.isConnected) return
        val avatars = room.joinedAvatarBase64.toMutableMap().apply {
            stateNow.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { put(SeatId.SOUTH, it) }
        }
        val payload = DakSyncCodec.LobbySyncPayload(
            format = room.format,
            teamXName = room.teamXName,
            teamYName = room.teamYName,
            joinedSeats = room.joinedSeats,
            presence = room.peerPresence,
            assignedSeatsByPlayerId = peerSeatByPlayerId.toMap(),
            seatAvatars = avatars,
        )
        viewModelScope.launch(bgCodecDispatcher) {
            val encoded = DakSyncCodec.encodeLobbySync(payload)
            when (room.channel) {
                PrivateChannel.BLUETOOTH_NEARBY -> nearbyBluetoothManager.broadcastJson(encoded)
                PrivateChannel.ONLINE_ROOM -> Unit
            }
        }
    }

    private fun broadcastAuthoritativeStateIfNeeded(includeStaticMeta: Boolean = false) {
        if (!isActiveMultiplayerHost()) return
        val nextSeq = hostStateSeq.incrementAndGet()
        val humanSeatsSnapshot = remoteHumanSeats.toSet()
        _uiState.update { it.copy(stateSeq = nextSeq, remoteHumanSeats = humanSeatsSnapshot) }
        val state = _uiState.value
        val room = state.privateRoom
        val endpointSnapshot = nearbyEndpointBySeat.toMap()
        val hostClockMs = currentAuthorityTimeMs(room.channel)

        viewModelScope.launch(bgCodecDispatcher) {
            val publicJson = DakSyncCodec.encodeSanitizedPublicState(
                state = state,
                includeStaticMeta = includeStaticMeta,
                hostClockMs = hostClockMs,
            )
            val changedHandsBySeat = mutableMapOf<SeatId, String>()
            for (seat in SeatId.entries) {
                val cards = state.hands[seat].orEmpty()
                val sig = "${state.roundNumber}:${cards.joinToString(",") { it.id }}"
                if (includeStaticMeta || lastBroadcastHandSigBySeat[seat] != sig) {
                    lastBroadcastHandSigBySeat[seat] = sig
                    changedHandsBySeat[seat] = DakSyncCodec.encodePrivateHand(seat, cards)
                }
            }

            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (room.roomCode.length == 4) {
                        onlineRoomManager.broadcastSanitizedState(
                            code = room.roomCode,
                            publicStateJson = publicJson,
                            changedPrivateHandsBySeat = changedHandsBySeat,
                        )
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
                            nearbyBluetoothManager.broadcastJson(handJson)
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
        viewModelScope.launch(bgCodecDispatcher) {
            val json = DakSyncCodec.encodeClientPacket(
                packet = packet,
                sentServerTs = sentTs,
                clientStateSeq = clientSeq,
            )
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (room.roomCode.length == 4) {
                        val key = "${System.currentTimeMillis()}_${packetCounter++}_${localPlayerId.takeLast(4)}"
                        onlineRoomManager.sendPacket(room.roomCode, key, json)
                    }
                }
                PrivateChannel.BLUETOOTH_NEARBY -> nearbyBluetoothManager.broadcastJson(json)
            }
        }
    }

    fun addDemoPrivatePeer() {
        sfx.haptic(12)
        val samplePeers = listOf("Rafi", "Sakib", "Tanha", "Nafis")
        updatePrivateRoom { room ->
            val neededSeats = if (room.format == PrivateFormat.FOUR_FRIENDS) {
                listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST)
            } else {
                listOf(SeatId.WEST)
            }
            val nextEmpty = neededSeats.firstOrNull { it !in room.joinedSeats } ?: return@updatePrivateRoom room
            val used = room.joinedSeats.values.toSet()
            val peerName = samplePeers.firstOrNull { it !in used } ?: "Friend"
            room.copy(
                joinedSeats = room.joinedSeats + (nextEmpty to peerName),
                peerPresence = room.peerPresence + (nextEmpty to true),
            )
        }
    }

    fun onHomeOfflineClicked() {
        sfx.haptic(12)
        if (_uiState.value.hasSavedOfflineMatch) {
            _uiState.update { it.copy(offlineResumePromptOpen = true) }
        } else {
            startOfflineMatch()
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
        viewModelScope.launch {
            prefsRepo.clearOfflineMatch()
            prefsRepo.resetMatchProgress()
        }
        startOfflineMatch(forceFresh = true)
    }

    fun resumeSavedOfflineMatch() {
        sfx.haptic(14)
        _uiState.update { it.copy(offlineResumePromptOpen = false) }
        viewModelScope.launch(bgCodecDispatcher) {
            val json = prefsRepo.loadOfflineMatchJson()
            if (json.isNullOrBlank()) {
                prefsRepo.clearOfflineMatch()
                withContext(Dispatchers.Main.immediate) { startOfflineMatch(forceFresh = true) }
                return@launch
            }
            val restored = DakSyncCodec.decodeFullOfflineMatch(json, _uiState.value)
            if (restored == null) {
                prefsRepo.clearOfflineMatch()
                withContext(Dispatchers.Main.immediate) { startOfflineMatch(forceFresh = true) }
                return@launch
            }
            withContext(Dispatchers.Main.immediate) {
                cancelActiveJobs()
                disconnectPrivateRoom(keepInputs = true)
                deckQueue = restored.second.toMutableList()
                val restoredState = restored.first.copy(
                    hasSavedOfflineMatch = true,
                    isPaused = false,
                    offlinePauseMenuOpen = false,
                    offlineResumePromptOpen = false,
                )
                _uiState.value = restoredState
                roundCardMemory.reset()
                humanObserver.resetForNewRound()
                restoredState.currentTrickPlays.forEach { play ->
                    roundCardMemory.recordPlay(play.seat, play.card, restoredState.leadSuit)
                }
                pausedTurnRemainingMs = 20_000L
                when (restoredState.phase) {
                    GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY -> activateTurnTimerAndAi()
                    GamePhase.DEALING_WAVE_1, GamePhase.DEALING_WAVE_2, GamePhase.DEALING_WAVE_3 -> {
                        startRound(
                            roundNumber = restoredState.roundNumber,
                            dealerSeat = restoredState.dealerSeat,
                            mode = MatchMode.OFFLINE,
                            names = restoredState.playerNames,
                            teams = restoredState.teamNames,
                            keepHistory = true,
                        )
                    }
                    else -> Unit
                }
            }
        }
    }

    fun pauseOfflineMatch() {
        val curr = _uiState.value
        if (curr.matchMode != MatchMode.OFFLINE || curr.phase == GamePhase.TITLE || curr.phase == GamePhase.ROUND_SUMMARY) return
        val elapsed = if (curr.turnStartTimestamp > 0L) (System.currentTimeMillis() - curr.turnStartTimestamp).coerceAtLeast(0L) else 0L
        pausedTurnRemainingMs = (20_000L - elapsed).coerceIn(1_500L, 20_000L)
        turnTimeoutJob?.cancel()
        countdownTickJob?.cancel()
        aiJob?.cancel()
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
        if (curr.matchMode == MatchMode.OFFLINE && curr.phase != GamePhase.TITLE) {
            viewModelScope.launch(bgCodecDispatcher) {
                prefsRepo.saveOfflineMatchJson(DakSyncCodec.encodeFullOfflineMatch(curr, deckSnap))
            }
        }
        returnToHome()
    }

    fun restartOfflineMatch() {
        sfx.haptic(16)
        cancelActiveJobs()
        viewModelScope.launch {
            prefsRepo.clearOfflineMatch()
            prefsRepo.resetMatchProgress()
        }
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
        val curr = _uiState.value
        if (curr.matchMode == MatchMode.OFFLINE && curr.phase != GamePhase.TITLE && curr.phase != GamePhase.MATCH_OVER) {
            autoSaveOfflineMatchAsync()
        }
    }

    private fun autoSaveOfflineMatchAsync() {
        val curr = _uiState.value
        if (curr.matchMode != MatchMode.OFFLINE || curr.phase == GamePhase.TITLE || curr.phase == GamePhase.MATCH_OVER) return
        val deckSnap = deckQueue.toList()
        viewModelScope.launch(bgCodecDispatcher) {
            val json = DakSyncCodec.encodeFullOfflineMatch(curr, deckSnap)
            prefsRepo.saveOfflineMatchJson(json)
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
        sfx.haptic(16)
        val curr = _uiState.value
        val room = curr.privateRoom
        val myName = curr.localPlayerName.trim()
        if (room.channel == PrivateChannel.ONLINE_ROOM && room.isHost && room.isConnected && room.roomCode.length == 4) {
            prefsRepo.saveActiveOnlineSessionSync(
                roomCode = room.roomCode,
                playerId = localPlayerId,
                seat = SeatId.SOUTH,
                teamId = SeatId.SOUTH.team,
                isHost = true,
            )
            onlineRoomManager.markMatchStarted(room.roomCode, localPlayerId)
        } else if (room.channel == PrivateChannel.BLUETOOTH_NEARBY && room.isHost) {
            nearbyBluetoothManager.stopLobbyDiscoveryAndAdvertising()
        }
        val names = mapOf(
            SeatId.SOUTH to (room.joinedSeats[SeatId.SOUTH]?.takeIf { it.isNotBlank() && it != "You" } ?: myName),
            SeatId.WEST to (room.joinedSeats[SeatId.WEST]?.takeIf { it.isNotBlank() } ?: "Bot"),
            SeatId.NORTH to (room.joinedSeats[SeatId.NORTH]?.takeIf { it.isNotBlank() } ?: "Bot"),
            SeatId.EAST to (room.joinedSeats[SeatId.EAST]?.takeIf { it.isNotBlank() } ?: "Bot"),
        )
        val teams = mapOf(
            TeamId.X to room.teamXName.ifBlank { "Team X" },
            TeamId.Y to room.teamYName.ifBlank { "Team Y" },
        )
        val mergedAvatars = room.joinedAvatarBase64.toMutableMap().apply {
            curr.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { put(SeatId.SOUTH, it) }
        }
        _uiState.update { it.copy(seatAvatarBase64 = mergedAvatars) }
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
        if (isRemoteClient()) return
        sfx.haptic(14)
        val curr = _uiState.value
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
        if (isRemoteClient()) {
            requestRematch()
            return
        }
        sfx.hapticTurnOrReveal()
        cancelActiveJobs()
        hasRecordedCurrentMatchStats = false
        val curr = _uiState.value
        if (curr.matchMode == MatchMode.OFFLINE) {
            viewModelScope.launch {
                prefsRepo.resetMatchProgress()
                prefsRepo.clearOfflineMatch()
            }
        } else if (curr.privateRoom.channel == PrivateChannel.ONLINE_ROOM && curr.privateRoom.roomCode.length == 4) {
            prefsRepo.saveActiveOnlineSessionSync(
                roomCode = curr.privateRoom.roomCode,
                playerId = localPlayerId,
                seat = curr.localSeat,
                teamId = curr.localSeat.team,
                isHost = curr.privateRoom.isHost,
            )
            viewModelScope.launch {
                prefsRepo.saveActiveOnlineSession(
                    roomCode = curr.privateRoom.roomCode,
                    playerId = localPlayerId,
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
        viewModelScope.launch {
            prefsRepo.resetMatchProgress()
            prefsRepo.clearOfflineMatch()
        }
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

    fun returnToHome() {
        sfx.haptic(10)
        cancelActiveJobs()
        pendingAckTimeoutJob?.cancel()
        optimisticRollbackState = null
        lastAppliedStateSeq = 0L
        hostClockOffsetMs = 0L
        hasRecordedCurrentMatchStats = false
        if (_uiState.value.matchMode == MatchMode.PRIVATE) {
            disconnectPrivateRoom(keepInputs = false)
        }
        _uiState.update {
            it.copy(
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
                roundSummaryDeadlineMs = 0L,
                matchWinnerTeam = null,
                rematchRequestedBySeats = emptySet(),
                centerTrickCards = emptyMap(),
                currentTrickPlays = emptyList(),
                dealFlights = emptyList(),
                selectedCardId = null,
                screenshotAlert = null,
                peerDisconnectDeadlinesMs = emptyMap(),
            )
        }
    }

    private fun cancelActiveJobs() {
        matchJob?.cancel()
        aiJob?.cancel()
        turnTimeoutJob?.cancel()
        countdownTickJob?.cancel()
        nextRoundCountdownJob?.cancel()
        screenshotAlertJob?.cancel()
        pendingAckTimeoutJob?.cancel()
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
        lastBroadcastHandSigBySeat.clear()
        roundCardMemory.reset()
        humanObserver.resetForNewRound()
        if (!keepHistory) {
            previousRoundHands = emptyMap()
            hasRecordedCurrentMatchStats = false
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
        val freshDeck = DakRulesAndAi.createShuffledDeck(
            previousHands = previousRoundHands,
            dealerSeat = dealerSeat,
        )
        deckQueue = freshDeck.toMutableList()
        previousRoundHands = DakRulesAndAi.previewPacketDealtHands(freshDeck, dealerSeat)
            .mapValues { (_, cards) -> cards.map { it.id }.toSet() }
        val biddingOrder = DakRulesAndAi.getOrderStartingRightOf(dealerSeat)

        _uiState.update { curr ->
            curr.copy(
                phase = GamePhase.DEALING_WAVE_1,
                matchMode = mode,
                localSeat = SeatId.SOUTH,
                roundNumber = roundNumber,
                dealerSeat = dealerSeat,
                playerNames = names,
                teamNames = teams,
                hands = mapOf(
                    SeatId.SOUTH to emptyList(),
                    SeatId.WEST to emptyList(),
                    SeatId.NORTH to emptyList(),
                    SeatId.EAST to emptyList(),
                ),
                remainingDeckCount = deckQueue.size,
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
                turnTimer = null,
                turnStartTimestamp = 0L,
                turnDeadlineEpochMs = 0L,
            )
        }
        if (mode == MatchMode.PRIVATE && _uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM && _uiState.value.privateRoom.isHost) {
            prefsRepo.saveHostDeckBackupSync(DakSyncCodec.encodeDeckList(deckQueue))
        }
        broadcastAuthoritativeStateIfNeeded(includeStaticMeta = true)

        // Phase 1: Deal 5 cards to each player (20 cards total) starting to the right of Dealer
        matchJob = viewModelScope.launch {
            dealCardsWave(dealerSeat = dealerSeat, cardsPerPlayer = 5, stepMs = 45L)
            if (mode == MatchMode.PRIVATE && _uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM && _uiState.value.privateRoom.isHost) {
                prefsRepo.saveHostDeckBackupSync(DakSyncCodec.encodeDeckList(deckQueue))
            }
            val firstBidder = dealerSeat.nextRightSeat()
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
            broadcastAuthoritativeStateIfNeeded()
        }
    }

    private suspend fun dealCardsWave(dealerSeat: SeatId, cardsPerPlayer: Int, stepMs: Long) {
        val dealOrder = DakRulesAndAi.getOrderStartingRightOf(dealerSeat)
        // Deal in contiguous whole packets clockwise: 5 together, then 4 together, then 4 together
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
                    if (seat == SeatId.SOUTH) DakRulesAndAi.sortHand(list) else list
                }
                curr.copy(
                    hands = curr.hands + (seat to updatedSeatHand),
                    remainingDeckCount = deckQueue.size,
                    dealFlights = (curr.dealFlights + flight).takeLast(6),
                )
            }
            delay((stepMs * 2.5f).toLong().coerceAtLeast(95L))
        }
        delay(220L)
        _uiState.update { it.copy(dealFlights = emptyList()) }
    }

    /**
     * Submits a Bid (7..13) or Pass for `seat`.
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
        val expectedSeat = curr.currentBidderSeat
            ?: curr.biddingOrder.getOrNull(curr.currentBidderIndex)
            ?: return false
        if (seat != expectedSeat) return false

        val mustAutoSeven = (expectedSeat == curr.dealerSeat || curr.currentBidderIndex == 3) && curr.highestBid == null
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
        if (seat == curr.localSeat) sfx.haptic(12)
        turnTimeoutJob?.cancel()
        countdownTickJob?.cancel()

        val entry = BidEntry(
            seat = seat,
            action = resolvedAction,
            amount = if (resolvedAction == BidActionType.BID) resolvedAmount else null,
            isAutoSeven = mustAutoSeven && resolvedAmount == 7,
        )

        val newHighestBid = if (resolvedAction == BidActionType.BID) resolvedAmount else curr.highestBid
        val newHighestBidder = if (resolvedAction == BidActionType.BID) seat else curr.highestBidder
        val nextIndex = curr.currentBidderIndex + 1

        if (nextIndex >= 4) {
            val winnerSeat = newHighestBidder ?: curr.dealerSeat
            val finalBid = newHighestBid ?: 7
            humanObserver.observeWinningBid(
                bidderSeat = winnerSeat,
                bidAmount = finalBid,
                isHumanSeat = isHumanSeat(winnerSeat, curr),
            )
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
            val nextSeat = expectedSeat.nextRightSeat()
            _uiState.update {
                it.copy(
                    bids = it.bids + (seat to entry),
                    highestBid = newHighestBid,
                    highestBidder = newHighestBidder,
                    currentBidderIndex = nextIndex,
                    currentBidderSeat = nextSeat,
                    activeTurnSeat = nextSeat,
                )
            }
            activateTurnTimerAndAi()
            broadcastAuthoritativeStateIfNeeded()
            autoSaveOfflineMatchAsync()
        }
        return true
    }

    /**
     * Commits 1 card from the highest bidder's 5-card hand as Hidden Trump, then deals Wave 2 (4) + Wave 3 (4).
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
        val card = curr.hands[seat]?.firstOrNull { it.id == cardId } ?: return false

        sfx.playTrumpHide()
        if (seat == curr.localSeat) sfx.haptic(16)
        turnTimeoutJob?.cancel()
        countdownTickJob?.cancel()

        _uiState.update { prev ->
            val remaining = prev.hands[seat].orEmpty().filterNot { it.id == cardId }
            prev.copy(
                hands = prev.hands + (seat to if (seat == SeatId.SOUTH) DakRulesAndAi.sortHand(remaining) else remaining),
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
            )
        }
        broadcastAuthoritativeStateIfNeeded()

        matchJob?.cancel()
        matchJob = viewModelScope.launch {
            delay(320L)
            _uiState.update { it.copy(phase = GamePhase.DEALING_WAVE_2) }
            dealCardsWave(dealerSeat = _uiState.value.dealerSeat, cardsPerPlayer = 4, stepMs = 45L)

            delay(140L)
            _uiState.update { it.copy(phase = GamePhase.DEALING_WAVE_3) }
            dealCardsWave(dealerSeat = _uiState.value.dealerSeat, cardsPerPlayer = 4, stepMs = 45L)
            if (_uiState.value.matchMode == MatchMode.PRIVATE &&
                _uiState.value.privateRoom.channel == PrivateChannel.ONLINE_ROOM &&
                _uiState.value.privateRoom.isHost
            ) {
                prefsRepo.saveHostDeckBackupSync(DakSyncCodec.encodeDeckList(deckQueue))
            }

            val bidder = _uiState.value.highestBidder ?: _uiState.value.dealerSeat
            val firstLeader = bidder.nextRightSeat()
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
     * Triggers Show Trump:
     * 1. Validates `triggeredBy` has 0 cards of `leadSuit` (unless auto-revealing at trick 13).
     * 2. Immediately sets `isRevealed = true` and `mustPlayRevealerSeat = triggeredBy` to enforce the unified rule
     *    for BOTH the bidder and non-bidder:
     *    - If the player who clicked Show Trump holds >= 1 card of the trump suit, they may play ANY card of the trump suit.
     *    - If they hold 0 cards of the trump suit, all cards in their hand are unlocked.
     * 3. Plays the center 3D `rotationY` flip -> glide-back animation and returns the physical hidden card to the bidder's hand.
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
            sendClientPacket(DakSyncCodec.ClientPacket.ShowTrump(triggeredBy))
            return true
        }

        val curr = _uiState.value
        if (curr.phase != GamePhase.TRICK_PLAY) return false
        val hiddenCard = curr.trump.hiddenCard ?: return false
        val bidderSeat = curr.trump.hiddenBy ?: return false
        if (curr.trump.isRevealed) return false

        val isTrick13AutoReveal = curr.trickNumber == 13 && curr.leadSuit == null
        if (!isTrick13AutoReveal) {
            if (curr.activeTurnSeat != triggeredBy) return false
            val hand = curr.hands[triggeredBy].orEmpty()
            if (!DakRulesAndAi.canTriggerShowTrump(hand, curr.leadSuit, curr.trump)) return false
            roundCardMemory.recordShowTrumpVoid(triggeredBy, curr.leadSuit)
            humanObserver.observeTrumpReveal(
                revealerSeat = triggeredBy,
                trickNumber = curr.trickNumber.coerceAtLeast(1),
                isHumanSeat = isHumanSeat(triggeredBy, curr),
            )
        }

        sfx.playTrumpReveal()
        sfx.hapticTurnOrReveal()
        turnTimeoutJob?.cancel()
        countdownTickJob?.cancel()
        aiJob?.cancel()

        _uiState.update { prev ->
            prev.copy(
                selectedCardId = null,
                trump = prev.trump.copy(
                    isRevealed = true,
                    revealedBy = triggeredBy,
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
        broadcastAuthoritativeStateIfNeeded()

        matchJob = viewModelScope.launch {
            delay(620L)
            sfx.playCardDeal()
            _uiState.update { prev ->
                prev.copy(trump = prev.trump.copy(revealStage = RevealStage.GLIDING_BACK))
            }

            delay(360L)
            _uiState.update { prev ->
                val bidderHand = prev.hands[bidderSeat].orEmpty()
                val alreadyReturned = bidderHand.any { it.id == hiddenCard.id }
                val updatedHand = if (alreadyReturned) {
                    bidderHand
                } else {
                    DakRulesAndAi.sortHand(bidderHand + hiddenCard)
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
            broadcastAuthoritativeStateIfNeeded()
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
            // 0ms Optimistic card play: animate card to center immediately & lock hand until Host ack arrives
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

        val seatHand = curr.hands[seat].orEmpty()
        val legal = DakRulesAndAi.getLegalCards(seatHand, curr.leadSuit, curr.trump, seat)
        val card = legal.firstOrNull { it.id == cardId } ?: return false

        sfx.playCardTap()
        if (seat == curr.localSeat) sfx.haptic(12)
        turnTimeoutJob?.cancel()
        countdownTickJob?.cancel()

        if (curr.currentTrickPlays.isEmpty()) {
            val wasMaster = roundCardMemory.snapshot().isMasterCard(card, seatHand)
            humanObserver.observeLeadCard(
                leaderSeat = seat,
                leadCard = card,
                isHumanSeat = isHumanSeat(seat, curr),
                wasMasterOrHigh = wasMaster,
            )
        }
        roundCardMemory.recordPlay(seat, card, curr.leadSuit)

        val nextCenterCards = curr.centerTrickCards + (seat.seatIndex to card)
        val nextPlays = curr.currentTrickPlays.filterNot { it.seat == seat } + TrickPlay(seat = seat, card = card)
        val nextLeadSuit = curr.leadSuit ?: card.suit
        val updatedHand = seatHand.filterNot { it.id == card.id }

        if (nextCenterCards.size < 4) {
            val nextSeat = seat.nextRightSeat()
            _uiState.update { prev ->
                prev.copy(
                    hands = prev.hands + (seat to updatedHand),
                    leadSuit = nextLeadSuit,
                    centerTrickCards = nextCenterCards,
                    currentTrickPlays = nextPlays,
                    activeTurnSeat = nextSeat,
                    selectedCardId = null,
                    trump = prev.trump.copy(mustPlayRevealerSeat = null),
                )
            }
            activateTurnTimerAndAi()
            broadcastAuthoritativeStateIfNeeded()
            autoSaveOfflineMatchAsync()
        } else {
            val activeTrumpSuit = if (curr.trump.isRevealed) (curr.trump.suit ?: curr.trump.hiddenCard?.suit) else null
            val winnerPlay = DakRulesAndAi.determineTrickWinner(nextPlays, activeTrumpSuit)
                ?: nextPlays.first()
            val winningTeam = winnerPlay.seat.team
            humanObserver.observeTrickWon(winningTeam)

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
            broadcastAuthoritativeStateIfNeeded()

            maybeTriggerBotReaction(winnerPlay.seat)

            matchJob = viewModelScope.launch {
                // Hold 900ms after 4th card lands, then glide all 4 cards together to winner (380ms)
                delay(900L)
                sfx.playTrickSweep()
                _uiState.update { prev ->
                    prev.copy(trickResolution = prev.trickResolution?.copy(sweeping = true))
                }
                delay(380L)

                val snapshot = _uiState.value
                val completed = LastCompletedTrick(
                    trickNumber = snapshot.trickNumber,
                    plays = nextPlays,
                    winnerSeat = winnerPlay.seat,
                    winningTeam = winningTeam,
                )

                if (snapshot.trickNumber >= 13) {
                    finishRound(completed)
                } else {
                    val nextTrick = snapshot.trickNumber + 1
                    // Clear centerTrickCards completely BEFORE setting isTrickResolving = false and advancing turn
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
                            activeTurnSeat = winnerPlay.seat,
                        )
                    }

                    val post = _uiState.value
                    if (nextTrick == 13 && !post.trump.isRevealed && post.trump.hiddenCard != null) {
                        triggerShowTrump(post.trump.hiddenBy ?: winnerPlay.seat)
                    } else {
                        activateTurnTimerAndAi()
                        broadcastAuthoritativeStateIfNeeded()
                        autoSaveOfflineMatchAsync()
                    }
                }
            }
        }
        return true
    }

    private fun finishRound(lastTrick: LastCompletedTrick) {
        val snap = _uiState.value
        val callingTeam = snap.highestBidder?.team ?: TeamId.X
        val bid = snap.highestBid ?: 7
        val tricksX = snap.roundTricksWon[TeamId.X] ?: 0
        val tricksY = snap.roundTricksWon[TeamId.Y] ?: 0

        val result = DakRulesAndAi.calculateRoundScore(
            callingTeam = callingTeam,
            bid = bid,
            tricksWonX = tricksX,
            tricksWonY = tricksY,
            trumpSuit = snap.trump.suit,
        )

        val newPointsX = (snap.cumulativePoints[TeamId.X] ?: 0) + result.deltaX
        val newPointsY = (snap.cumulativePoints[TeamId.Y] ?: 0) + result.deltaY

        val entry = RoundHistoryEntry(
            roundNumber = snap.roundNumber,
            bid = bid,
            callingTeam = callingTeam,
            trumpSuit = snap.trump.suit,
            deltaX = result.deltaX,
            deltaY = result.deltaY,
        )

        val isPrivate = snap.matchMode == MatchMode.PRIVATE
        val hasTarget = snap.matchTargetScore > 0
        val reachedTarget = hasTarget && (newPointsX >= snap.matchTargetScore || newPointsY >= snap.matchTargetScore)
        val isMatchOver = reachedTarget && newPointsX != newPointsY
        val winnerTeam = if (isMatchOver) (if (newPointsX > newPointsY) TeamId.X else TeamId.Y) else null
        val deadline = if (isPrivate && !isMatchOver) System.currentTimeMillis() + 8_000L else 0L

        val callingDelta = if (callingTeam == TeamId.X) result.deltaX else result.deltaY
        val updatedProfile = humanObserver.applyRoundLearning(
            current = aiLearningProfile,
            callingTeam = callingTeam,
            bidMade = result.callingTricks >= bid,
            callingDelta = callingDelta,
            incrementMatchCount = isMatchOver,
        )
        aiLearningProfile = updatedProfile
        viewModelScope.launch { prefsRepo.saveAiLearningProfile(updatedProfile) }

        _uiState.update { prev ->
            prev.copy(
                phase = if (isMatchOver) GamePhase.MATCH_OVER else GamePhase.ROUND_SUMMARY,
                centerTrickCards = emptyMap(),
                currentTrickPlays = emptyList(),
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
            recordMatchStatsOnce(didWin = localDidWin, pointsEarned = localPoints)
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
                viewModelScope.launch {
                    prefsRepo.resetMatchProgress()
                    prefsRepo.clearOfflineMatch()
                }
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

    private fun recordMatchStatsOnce(didWin: Boolean, pointsEarned: Int) {
        if (hasRecordedCurrentMatchStats) return
        hasRecordedCurrentMatchStats = true
        viewModelScope.launch {
            prefsRepo.recordMatchResult(won = didWin, pointsEarned = pointsEarned)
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
        return seat == state.localSeat || seat == SeatId.SOUTH || seat in state.remoteHumanSeats || seat in remoteHumanSeats
    }

    private fun isBotControlledSeat(seat: SeatId): Boolean {
        if (seat == SeatId.SOUTH) return false
        val state = _uiState.value
        if (state.matchMode == MatchMode.OFFLINE) return true
        // In Private multiplayer, connected remote human seats are never hijacked by bots
        return seat !in remoteHumanSeats
    }

    /**
     * Activates the 20s circular avatar countdown timer purely via a single `turnStartTimestamp`
     * snapshot per turn (never spamming Firebase with per-second timer ticks) and drives AI actions.
     */
    private fun activateTurnTimerAndAi(durationMs: Long = 20_000L) {
        turnTimeoutJob?.cancel()
        countdownTickJob?.cancel()
        aiJob?.cancel()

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

        // Subtle countdown tick during the last 5 seconds of a turn
        countdownTickJob = viewModelScope.launch {
            val preWait = (durationMs - 5_000L).coerceAtLeast(0L)
            if (preWait > 0L) delay(preWait)
            val tickCount = ((durationMs - preWait) / 1_000L).toInt().coerceIn(1, 5)
            for (i in 0 until tickCount) {
                val snap = _uiState.value
                if (snap.isPaused || snap.activeTurnSeat != activeSeat || snap.turnTimer?.turnKey != key) break
                sfx.playCountdownTick()
                delay(1_000L)
            }
        }

        // Auto-play/auto-pass fallback if a human player's 20-second timer expires
        turnTimeoutJob = viewModelScope.launch {
            delay(durationMs)
            val snap = _uiState.value
            if (snap.isPaused || snap.activeTurnSeat != activeSeat) return@launch
            when (snap.phase) {
                GamePhase.BIDDING -> {
                    val mustAutoSeven = (activeSeat == snap.dealerSeat || snap.currentBidderIndex == 3) && snap.highestBid == null
                    if (mustAutoSeven) submitBidAction(activeSeat, BidActionType.BID, 7)
                    else submitBidAction(activeSeat, BidActionType.PASS)
                }
                GamePhase.HIDE_TRUMP -> {
                    val hand = snap.hands[activeSeat].orEmpty()
                    val chosen = DakRulesAndAi.chooseAiHiddenTrumpCard(hand) ?: hand.firstOrNull()
                    if (chosen != null) commitHiddenTrump(activeSeat, chosen.id)
                }
                GamePhase.TRICK_PLAY -> {
                    val legal = DakRulesAndAi.getLegalCards(
                        hand = snap.hands[activeSeat].orEmpty(),
                        leadSuit = snap.leadSuit,
                        trump = snap.trump,
                        seat = activeSeat,
                    )
                    if (legal.isNotEmpty()) playCard(activeSeat, legal.first().id)
                }
                else -> Unit
            }
        }

        // Bot AI execution strictly for bot-controlled seats
        if (isBotControlledSeat(activeSeat)) {
            aiJob = viewModelScope.launch {
                val thinkMs = when (curr.phase) {
                    GamePhase.BIDDING -> Random.nextLong(650L, 1050L)
                    GamePhase.HIDE_TRUMP -> Random.nextLong(700L, 1050L)
                    GamePhase.TRICK_PLAY -> Random.nextLong(560L, 920L)
                    else -> 600L
                }
                delay(thinkMs)
                val snap = _uiState.value
                if (snap.isPaused || snap.activeTurnSeat != activeSeat) return@launch

                when (snap.phase) {
                    GamePhase.BIDDING -> {
                        val mustAutoSeven = (activeSeat == snap.dealerSeat || snap.currentBidderIndex == 3) && snap.highestBid == null
                        val hand = snap.hands[activeSeat].orEmpty()
                        val highestBid = snap.highestBid
                        val profile = aiLearningProfile
                        val decision = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            DakRulesAndAi.computeAiBidDecision(
                                hand = hand,
                                highestBid = highestBid,
                                mustAutoSeven = mustAutoSeven,
                                profile = profile,
                            )
                        }
                        submitBidAction(activeSeat, decision.action, decision.amount)
                    }
                    GamePhase.HIDE_TRUMP -> {
                        val hand = snap.hands[activeSeat].orEmpty()
                        val chosen = DakRulesAndAi.chooseAiHiddenTrumpCard(hand) ?: hand.firstOrNull()
                        if (chosen != null) commitHiddenTrump(activeSeat, chosen.id)
                    }
                    GamePhase.TRICK_PLAY -> {
                        val hand = snap.hands[activeSeat].orEmpty()
                        val trickPlays = snap.currentTrickPlays
                        val leadSuit = snap.leadSuit
                        val trump = snap.trump
                        val callingTeam = snap.highestBidder?.team
                        val trickNo = snap.trickNumber.coerceAtLeast(1)
                        val memSnap = roundCardMemory.snapshot()
                        val profile = aiLearningProfile
                        val bidAmt = snap.highestBid
                        val bidder = snap.highestBidder
                        val tricksWon = snap.roundTricksWon
                        val decision = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            DakRulesAndAi.computeAiTrickDecision(
                                seat = activeSeat,
                                hand = hand,
                                currentTrickPlays = trickPlays,
                                leadSuit = leadSuit,
                                trump = trump,
                                callingTeam = callingTeam,
                                trickNumber = trickNo,
                                memory = memSnap,
                                profile = profile,
                                bidAmount = bidAmt,
                                bidderSeat = bidder,
                                roundTricksWon = tricksWon,
                            )
                        }
                        when (decision) {
                            DakRulesAndAi.AiTrickDecision.ShowTrump -> triggerShowTrump(activeSeat)
                            is DakRulesAndAi.AiTrickDecision.PlayCard -> playCard(activeSeat, decision.card.id)
                        }
                    }
                    else -> Unit
                }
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
                if (room.roomCode.length == 4) {
                    val chatId = "${localPlayerId}_${System.currentTimeMillis()}_${quickChatCounter++}"
                    ignoredQuickChatIds.add(chatId)
                    onlineRoomManager.sendQuickChat(room.roomCode, chatId, localSeat, cleanText)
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

    private fun maybeTriggerBotReaction(winnerSeat: SeatId) {
        if (!isBotControlledSeat(winnerSeat) || Random.nextFloat() > 0.24f) return
        val lines = listOf("Nice! 👏", "🔥", "😎", "😂")
        showSeatReaction(winnerSeat, lines.random())
    }

    private fun showSeatReaction(seat: SeatId, text: String) {
        val id = reactionCounter++
        _uiState.update { it.copy(seatReactions = it.seatReactions + (seat to SeatReaction(id, text))) }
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
        super.onCleared()
        cancelActiveJobs()
        onlineRoomManager.disconnect()
        nearbyBluetoothManager.stopAll()
    }
}
