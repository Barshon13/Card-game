package com.barshon.dak

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.barshon.dak.engine.BidActionType
import com.barshon.dak.engine.DakGameViewModel
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.MatchMode
import com.barshon.dak.engine.TeamId
import com.barshon.dak.ui.components.LeaveMatchConfirmModal
import com.barshon.dak.ui.components.MatchDismissedModal
import com.barshon.dak.ui.components.MatchResultModal
import com.barshon.dak.ui.components.OfflinePauseModal
import com.barshon.dak.ui.components.OfflineResumeChoiceModal
import com.barshon.dak.ui.components.OnlineRejoinModal
import com.barshon.dak.ui.components.PrivateLobbyModal
import com.barshon.dak.ui.components.ProfileModal
import com.barshon.dak.ui.components.RulesModal
import com.barshon.dak.ui.components.ScoreboardModal
import com.barshon.dak.ui.components.SettingsModal
import com.barshon.dak.ui.screens.GameTableScreen
import com.barshon.dak.ui.screens.HomeScreen
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTheme

class MainActivity : ComponentActivity() {

    private lateinit var gameViewModel: DakGameViewModel
    private var screenCaptureCallback: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        gameViewModel = ViewModelProvider(this)[DakGameViewModel::class.java]

        // 1. Force Landscape & Keep Screen Awake
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // 2. True Fullscreen Edge-to-Edge (No system bar clipping)
        applyImmersiveFullscreen()

        setContent {
            val baseDensity = LocalDensity.current
            val clampedDensity = remember(baseDensity.density, baseDensity.fontScale) {
                Density(
                    density = baseDensity.density,
                    fontScale = baseDensity.fontScale.coerceIn(0.85f, 1.10f),
                )
            }
            CompositionLocalProvider(LocalDensity provides clampedDensity) {
                DakTheme {
                    DakGameRoot(
                        viewModel = gameViewModel,
                        onPrivacyProtectionChanged = ::updateScreenPrivacyFlag,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            registerScreenCaptureObserver()
        }
    }

    override fun onPause() {
        super.onPause()
        if (::gameViewModel.isInitialized) {
            gameViewModel.onAppBackgrounded()
        }
    }

    override fun onStop() {
        super.onStop()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            unregisterScreenCaptureObserver()
        }
        if (::gameViewModel.isInitialized) {
            gameViewModel.onAppBackgrounded()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveFullscreen()
        }
    }

    private fun updateScreenPrivacyFlag(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun registerScreenCaptureObserver() {
        if (screenCaptureCallback != null) return
        val callback = Activity.ScreenCaptureCallback {
            if (::gameViewModel.isInitialized && gameViewModel.uiState.value.isOnlinePrivacyProtected) {
                gameViewModel.onLocalScreenshotAttemptDetected()
            }
        }
        screenCaptureCallback = callback
        registerScreenCaptureCallback(mainExecutor, callback)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun unregisterScreenCaptureObserver() {
        val callback = screenCaptureCallback as? Activity.ScreenCaptureCallback ?: return
        runCatching { unregisterScreenCaptureCallback(callback) }
        screenCaptureCallback = null
    }

    private fun applyImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

@Composable
fun DakGameRoot(
    viewModel: DakGameViewModel,
    onPrivacyProtectionChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val remoteAd by viewModel.remoteSponsorAd.collectAsStateWithLifecycle()
    val remoteAdBitmap by viewModel.remoteSponsorAdBitmap.collectAsStateWithLifecycle()

    LaunchedEffect(state.isOnlinePrivacyProtected) {
        onPrivacyProtectionChanged(state.isOnlinePrivacyProtected)
    }

    var profileOpen by remember { mutableStateOf(false) }
    var rulesOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var privateLobbyOpen by remember { mutableStateOf(false) }
    var scoreboardOpen by remember { mutableStateOf(false) }

    // Automatically close Private Lobby modal on Client devices once Host starts the match
    LaunchedEffect(state.phase) {
        if (state.phase != GamePhase.TITLE && privateLobbyOpen) {
            privateLobbyOpen = false
        }
        if (state.phase == GamePhase.MATCH_OVER && scoreboardOpen) {
            scoreboardOpen = false
        }
    }

    // Surface exact connection / network errors as a clear Toast immediately
    LaunchedEffect(state.privateRoom.errorMessage) {
        val err = state.privateRoom.errorMessage
        if (!err.isNullOrBlank()) {
            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
        }
    }

    val requiresMandatoryProfileSetup = state.isPrefsLoaded && state.localPlayerName.isBlank()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DakColors.BgDeepWood),
    ) {
        if (!state.isPrefsLoaded || requiresMandatoryProfileSetup) {
            // Block access to Home Screen until first-time username setup is completed
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DakColors.BgDeepWood),
            )
            if (requiresMandatoryProfileSetup) {
                ProfileModal(
                    currentName = "",
                    currentAvatarIndex = state.avatarIndex,
                    savedScore = state.cumulativePoints[TeamId.X] ?: 0,
                    isMandatorySetup = true,
                    onSave = { name, avatar -> viewModel.updateProfile(name, avatar) },
                    onDismiss = {},
                )
            }
        } else {
            // Smooth zero-flash crossfade between HomeScreen and GameTableScreen
            Crossfade(
                targetState = state.phase == GamePhase.TITLE,
                animationSpec = tween(durationMillis = 220),
                label = "screen_crossfade",
            ) { isTitle ->
                if (isTitle) {
                    HomeScreen(
                        playerName = state.localPlayerName,
                        avatarIndex = state.avatarIndex,
                        savedScore = state.cumulativePoints[TeamId.X] ?: 0,
                        remoteAd = remoteAd,
                        remoteAdBitmap = remoteAdBitmap,
                        onOpenProfile = { profileOpen = true },
                        onOpenRules = { rulesOpen = true },
                        onOpenSettings = { settingsOpen = true },
                        onSelectPrivate = {
                            privateLobbyOpen = true
                        },
                        onSelectOffline = { viewModel.onHomeOfflineClicked() },
                    )
                } else {
                    GameTableScreen(
                        state = state,
                        onBack = { viewModel.onTableBackPressed() },
                        onOpenRules = { rulesOpen = true },
                        onOpenPause = { viewModel.pauseOfflineMatch() },
                        onOpenSettings = { settingsOpen = true },
                        onOpenScoreboard = { scoreboardOpen = true },
                        onBid = { amount -> viewModel.submitBidAction(state.localSeat, BidActionType.BID, amount) },
                        onPass = { viewModel.submitBidAction(state.localSeat, BidActionType.PASS) },
                        onCardTap = { card -> viewModel.onHumanCardTap(card) },
                        onCardSwipePlay = { card -> viewModel.onHumanCardSwipePlay(card) },
                        onShowTrump = { viewModel.triggerShowTrump(state.localSeat) },
                        onSendQuickChat = { text -> viewModel.sendQuickChat(text) },
                    )
                }
            }

            if (profileOpen) {
                ProfileModal(
                    currentName = state.localPlayerName,
                    currentAvatarIndex = state.avatarIndex,
                    savedScore = state.cumulativePoints[TeamId.X] ?: 0,
                    matchesPlayed = state.matchesPlayed,
                    matchesWon = state.matchesWon,
                    winRate = state.winRate,
                    totalPoints = state.totalPoints,
                    isMandatorySetup = false,
                    onSave = { name, avatar -> viewModel.updateProfile(name, avatar) },
                    onDismiss = { profileOpen = false },
                )
            }

            if (rulesOpen) {
                RulesModal(onDismiss = { rulesOpen = false })
            }

            if (settingsOpen) {
                SettingsModal(
                    soundEnabled = state.soundEnabled,
                    vibrationEnabled = state.vibrationEnabled,
                    matchTargetScore = state.matchTargetScore,
                    teamXName = state.teamNames[TeamId.X] ?: "Team X",
                    teamYName = state.teamNames[TeamId.Y] ?: "Team Y",
                    onAudioToggle = { sound, vib ->
                        viewModel.updateAudioSettings(sound, vib)
                    },
                    onSave = { sound, vib, target, tx, ty ->
                        viewModel.updateSettings(sound, vib, target, tx, ty)
                    },
                    onResetMatch = { viewModel.resetMatch() },
                    onDismiss = { settingsOpen = false },
                )
            }

            if (privateLobbyOpen) {
                PrivateLobbyModal(
                    room = state.privateRoom,
                    localPlayerName = state.localPlayerName,
                    onUpdateRoom = { viewModel.updatePrivateRoom(it) },
                    onCreateOnlineRoom = { viewModel.createOnlineRoom() },
                    onJoinOnlineRoom = { code -> viewModel.joinOnlineRoom(code) },
                    onStartNearbyHost = { viewModel.startNearbyHost() },
                    onStartNearbyDiscovery = { viewModel.startNearbyDiscovery() },
                    onConnectNearbyHost = { host -> viewModel.connectToNearbyHost(host) },
                    onNearbyPermissionDenied = { viewModel.onNearbyPermissionsDenied() },
                    onDisconnectRoom = { viewModel.disconnectPrivateRoom() },
                    onRegenerateCode = { viewModel.regeneratePrivateRoomCode() },
                    onAddDemoPeer = { viewModel.addDemoPrivatePeer() },
                    onStartMatch = { viewModel.startPrivateMatch() },
                    onDismiss = { privateLobbyOpen = false },
                )
            }

            if (state.offlinePauseMenuOpen) {
                OfflinePauseModal(
                    onResume = { viewModel.resumeOfflineMatch() },
                    onSaveAndExit = { viewModel.saveAndExitOfflineMatch() },
                    onRestartMatch = { viewModel.restartOfflineMatch() },
                )
            }

            if (state.offlineResumePromptOpen) {
                OfflineResumeChoiceModal(
                    onResumeSaved = { viewModel.resumeSavedOfflineMatch() },
                    onStartNew = { viewModel.startNewOfflineMatchClearingSave() },
                    onDismiss = { viewModel.dismissOfflineResumePrompt() },
                )
            }

            state.rejoinPromptSession?.let { pendingSession ->
                OnlineRejoinModal(
                    roomCode = pendingSession.roomCode,
                    onRejoin = { viewModel.rejoinSavedOnlineSession() },
                    onLeaveMatch = { viewModel.dismissSavedOnlineSessionPrompt() },
                )
            }

            if (state.leaveMatchConfirmOpen) {
                LeaveMatchConfirmModal(
                    onConfirmLeave = { viewModel.confirmLeaveMatch() },
                    onCancel = { viewModel.cancelLeaveMatch() },
                )
            }

            state.dismissedMatchReason?.let { reason ->
                MatchDismissedModal(
                    reason = reason,
                    onOk = { viewModel.clearDismissedMatchReason() },
                )
            }
        }

        val showRoundSummary = state.phase == GamePhase.ROUND_SUMMARY
        if (state.phase != GamePhase.MATCH_OVER && (showRoundSummary || scoreboardOpen)) {
            val isMultiplayer = state.matchMode == MatchMode.PRIVATE
            val isHost = !isMultiplayer || state.privateRoom.isHost
            ScoreboardModal(
                teamNames = state.teamNames,
                matchTargetScore = state.matchTargetScore,
                cumulativePoints = state.cumulativePoints,
                roundHistory = state.roundHistory,
                isRoundEndSummary = showRoundSummary,
                isMultiplayer = isMultiplayer,
                isHost = isHost,
                roundSummaryDeadlineMs = state.roundSummaryDeadlineMs,
                onNextRound = {
                    scoreboardOpen = false
                    viewModel.startNextRound()
                },
                onDismiss = { scoreboardOpen = false },
            )
        }

        if (state.phase == GamePhase.MATCH_OVER) {
            val isMultiplayer = state.matchMode == MatchMode.PRIVATE
            val isHost = !isMultiplayer || state.privateRoom.isHost
            val winnerTeam = state.matchWinnerTeam ?: TeamId.X
            val localDidWin = winnerTeam == state.localSeat.team
            val winningTeamName = state.teamNames[winnerTeam] ?: if (winnerTeam == TeamId.X) "Team X" else "Team Y"
            MatchResultModal(
                localDidWin = localDidWin,
                winningTeamName = winningTeamName,
                teamNames = state.teamNames,
                cumulativePoints = state.cumulativePoints,
                roundsPlayed = state.roundHistory.size,
                isMultiplayer = isMultiplayer,
                isHost = isHost,
                hasRequestedRematch = state.localSeat in state.rematchRequestedBySeats,
                rematchVoteCount = state.rematchRequestedBySeats.size,
                remoteAd = remoteAd,
                remoteAdBitmap = remoteAdBitmap,
                onRematch = { viewModel.rematchCurrentMatch() },
                onBackToHome = { viewModel.onTableBackPressed() },
            )
        }
    }
}
