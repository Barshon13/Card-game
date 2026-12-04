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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.barshon.dak.engine.BidActionType
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakGameViewModel
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.MatchMode
import com.barshon.dak.engine.Suit
import com.barshon.dak.engine.TeamId
import com.barshon.dak.network.AdMobManager
import com.barshon.dak.network.RemoteAdsManager
import com.barshon.dak.ui.components.LeaveMatchConfirmModal
import com.barshon.dak.ui.components.MatchDismissedModal
import com.barshon.dak.ui.components.MatchResultModal
import com.barshon.dak.ui.components.OfflinePauseModal
import com.barshon.dak.ui.components.OfflineResumeChoiceModal
import com.barshon.dak.ui.components.OnlineRejoinModal
import com.barshon.dak.ui.components.PlayingCardCanvas
import com.barshon.dak.ui.components.PrivateLobbyModal
import com.barshon.dak.ui.components.ProfileModal
import com.barshon.dak.ui.components.RulesModal
import com.barshon.dak.ui.components.ScoreboardModal
import com.barshon.dak.ui.components.SettingsModal
import com.barshon.dak.ui.screens.GameTableScreen
import com.barshon.dak.ui.screens.HomeScreen
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var gameViewModel: DakGameViewModel
    private var screenCaptureCallback: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        gameViewModel = ViewModelProvider(this)[DakGameViewModel::class.java]
        AdMobManager.initialize(this)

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
    val remoteAd by RemoteAdsManager.config.collectAsStateWithLifecycle()
    val remoteAdBitmap by viewModel.remoteSponsorAdBitmap.collectAsStateWithLifecycle()

    LaunchedEffect(remoteAd.admobEnabled, remoteAd.showInterstitialAfterMatch, remoteAd.interstitialAdUnitId) {
        if (remoteAd.admobEnabled && remoteAd.showInterstitialAfterMatch) {
            AdMobManager.preloadInterstitial(context, remoteAd.interstitialAdUnitId)
        }
    }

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
            // Animated emerald felt backdrop with 4 spring-fanned decorative playing cards behind onboarding setup
            OnboardingFeltBackdrop()
            if (requiresMandatoryProfileSetup) {
                ProfileModal(
                    currentName = "",
                    currentAvatarIndex = state.avatarIndex,
                    localAvatarBase64 = state.localAvatarBase64,
                    savedScore = state.cumulativePoints[TeamId.X] ?: 0,
                    isMandatorySetup = true,
                    onSave = { name, avatar, customBmp, removePhoto ->
                        viewModel.updateProfile(name, avatar, customBmp, removePhoto)
                    },
                    onDismiss = {},
                )
            }
        } else {
            // Smooth spring/scale + fade transition between HomeScreen and GameTableScreen
            AnimatedContent(
                targetState = state.phase == GamePhase.TITLE,
                transitionSpec = {
                    (fadeIn(tween(260)) + scaleIn(initialScale = 0.97f, animationSpec = tween(260)))
                        .togetherWith(fadeOut(tween(180)) + scaleOut(targetScale = 0.98f, animationSpec = tween(180)))
                },
                label = "screen_transition",
            ) { isTitle ->
                if (isTitle) {
                    HomeScreen(
                        playerName = state.localPlayerName,
                        avatarIndex = state.avatarIndex,
                        localAvatarBase64 = state.localAvatarBase64,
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
                    val onBackCb = remember(viewModel) { { viewModel.onTableBackPressed() } }
                    val onOpenRulesCb = remember { { rulesOpen = true } }
                    val onOpenPauseCb = remember(viewModel) { { viewModel.pauseOfflineMatch() } }
                    val onOpenSettingsCb = remember { { settingsOpen = true } }
                    val onOpenScoreboardCb = remember { { scoreboardOpen = true } }
                    val onBidCb = remember(viewModel, state.localSeat) {
                        { amount: Int -> viewModel.submitBidAction(state.localSeat, BidActionType.BID, amount); Unit }
                    }
                    val onPassCb = remember(viewModel, state.localSeat) {
                        { viewModel.submitBidAction(state.localSeat, BidActionType.PASS); Unit }
                    }
                    val onCardTapCb = remember(viewModel) {
                        { card: Card -> viewModel.onHumanCardTap(card) }
                    }
                    val onCardSwipePlayCb = remember(viewModel) {
                        { card: Card -> viewModel.onHumanCardSwipePlay(card) }
                    }
                    val onShowTrumpCb = remember(viewModel, state.localSeat) {
                        { viewModel.triggerShowTrump(state.localSeat); Unit }
                    }
                    val onSendQuickChatCb = remember(viewModel) {
                        { text: String -> viewModel.sendQuickChat(text) }
                    }
                    GameTableScreen(
                        state = state,
                        onBack = onBackCb,
                        onOpenRules = onOpenRulesCb,
                        onOpenPause = onOpenPauseCb,
                        onOpenSettings = onOpenSettingsCb,
                        onOpenScoreboard = onOpenScoreboardCb,
                        onBid = onBidCb,
                        onPass = onPassCb,
                        onCardTap = onCardTapCb,
                        onCardSwipePlay = onCardSwipePlayCb,
                        onShowTrump = onShowTrumpCb,
                        onSendQuickChat = onSendQuickChatCb,
                    )
                }
            }

            if (profileOpen) {
                ProfileModal(
                    currentName = state.localPlayerName,
                    currentAvatarIndex = state.avatarIndex,
                    localAvatarBase64 = state.localAvatarBase64,
                    savedScore = state.cumulativePoints[TeamId.X] ?: 0,
                    matchesPlayed = state.matchesPlayed,
                    matchesWon = state.matchesWon,
                    winRate = state.winRate,
                    totalPoints = state.totalPoints,
                    isMandatorySetup = false,
                    onSave = { name, avatar, customBmp, removePhoto ->
                        viewModel.updateProfile(name, avatar, customBmp, removePhoto)
                    },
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
                    localAvatarIndex = state.avatarIndex,
                    localAvatarBase64 = state.localAvatarBase64,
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
            val hostActivity = context as? Activity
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
                onRematch = {
                    AdMobManager.showInterstitialIfReady(hostActivity) {
                        viewModel.rematchCurrentMatch()
                    }
                },
                onBackToHome = {
                    AdMobManager.showInterstitialIfReady(hostActivity) {
                        viewModel.onTableBackPressed()
                    }
                },
            )
        }
    }
}

@Composable
private fun OnboardingFeltBackdrop() {
    val feltAnim = remember { Animatable(0f) }
    val fanAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch {
            feltAnim.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
            )
        }
        launch {
            delay(120L)
            fanAnim.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }

    val decorativeCards = remember {
        listOf(
            Card("demo-spades-14", Suit.SPADES, 14),
            Card("demo-hearts-13", Suit.HEARTS, 13),
            Card("demo-clubs-12", Suit.CLUBS, 12),
            Card("demo-diamonds-11", Suit.DIAMONDS, 11),
        )
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(DakColors.BgDeepWood),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = feltAnim.value
                    alpha = p.coerceIn(0f, 1f)
                    val s = 0.92f + 0.08f * p
                    scaleX = s
                    scaleY = s
                },
        ) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        DakColors.FeltCenter.copy(alpha = 0.65f),
                        DakColors.FeltEdge.copy(alpha = 0.90f),
                        DakColors.BgDeepWood,
                    ),
                    center = Offset(size.width / 2f, size.height * 0.48f),
                    radius = size.width * 0.68f,
                )
            )
        }

        // Gently fanned 4 decorative playing cards with spring physics
        val angles = listOf(-20f, -7f, 7f, 20f)
        val xOffsets = listOf(-175f, -110f, 110f, 175f)
        val yOffsets = listOf(18f, -14f, -14f, 18f)
        decorativeCards.forEachIndexed { idx, card ->
            Box(
                modifier = Modifier
                    .offset(y = (-6).dp)
                    .graphicsLayer {
                        val f = fanAnim.value
                        alpha = (f * 0.55f).coerceIn(0f, 0.55f)
                        translationX = xOffsets[idx].dp.toPx() * f
                        translationY = (80.dp.toPx() * (1f - f)) + (yOffsets[idx].dp.toPx() * f)
                        rotationZ = angles[idx] * f
                        val s = 0.72f + 0.28f * f
                        scaleX = s
                        scaleY = s
                    },
            ) {
                PlayingCardCanvas(
                    card = card,
                    faceDown = false,
                    width = 74.dp,
                    height = 104.dp,
                )
            }
        }
    }
}
