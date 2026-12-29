package com.barshon.dak

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.barshon.dak.engine.BotDifficulty
import com.barshon.dak.data.DakPreferencesRepository
import com.barshon.dak.data.DakUserPrefs
import com.barshon.dak.engine.BackgroundSong
import com.barshon.dak.engine.BidActionType
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakGameViewModel
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.MatchMode
import com.barshon.dak.engine.PrivateChannel
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.engine.TeamId
import com.barshon.dak.network.AdManager
import com.barshon.dak.network.StatsReporter
import com.barshon.dak.network.AppCheckProvider
import com.barshon.dak.network.DakMessagingService
import com.barshon.dak.network.OnlineProtocol
import com.barshon.dak.network.RemoteAdsManager
import com.barshon.dak.network.UpdateManager
import com.barshon.dak.ui.components.AppUpdateModal
import com.barshon.dak.ui.components.DailyChallengeModal
import com.barshon.dak.ui.components.GuidedPracticeModal
import com.barshon.dak.ui.components.HowToPlayModal
import com.barshon.dak.ui.components.LeaderboardModal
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
import com.barshon.dak.ui.components.SettingsModalActions
import com.barshon.dak.ui.components.SettingsModalState
import com.barshon.dak.ui.components.TableThemeModal
import com.barshon.dak.ui.components.TargetPointsModal
import com.barshon.dak.ui.screens.GameTableScreen
import com.barshon.dak.ui.screens.HomeScreen
import com.barshon.dak.ui.screens.LaunchWelcomeScreen
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTheme
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.theme.dakStringsFor
import com.google.firebase.appcheck.FirebaseAppCheck

class MainActivity : ComponentActivity() {

    private lateinit var gameViewModel: DakGameViewModel
    private var screenCaptureCallback: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Install the crash diagnostic screen FIRST: any startup crash below
        // (ViewModel init, Firebase, ads, prefs) lands on the in-app error
        // screen with a copyable log instead of the Android system dialog.
        runCatching { CrashReportActivity.install(this) }

        // App Check must be installed before any other Firebase use so the
        // first database/auth requests already carry an attestation token.
        // Guarded like every other startup call: if Firebase is not
        // initialized (e.g. no google-services.json), this must not crash
        // the launch. Enforcement stays off in the console until this
        // build has rolled out via Play.
        runCatching {
            FirebaseAppCheck.getInstance()
                .installAppCheckProviderFactory(AppCheckProvider.factory())
        }.onFailure { Log.w("DakMain", "App Check install failed: ${it.message}") }

        // P0-5 fail-closed ads: apply the last-known-good remote config
        // (if any) before anything can initialize MobileAds. With no cache
        // the compiled defaults are all-off until the first fetch resolves.
        runCatching { RemoteAdsManager.initialize(this) }
            .onFailure { Log.w("DakMain", "remote ads cache load failed: ${it.message}") }

        // ViewModel creation is intentionally NOT swallowed: if it throws, the
        // crash handler above shows the diagnostic screen with the exact trace.
        gameViewModel = ViewModelProvider(this)[DakGameViewModel::class.java]
        runCatching { DakMessagingService.subscribeToAllPlayersTopic(this) }
            .onFailure { Log.w("DakMain", "FCM subscribe failed: ${it.message}") }
        runCatching { DakMessagingService.handleNotificationTapIntentIfPresent(this, intent) }
            .onFailure { Log.w("DakMain", "notification intent failed: ${it.message}") }
        runCatching { handleInviteDeepLinkIntentIfPresent(intent) }
            .onFailure { Log.w("DakMain", "deep-link intent failed: ${it.message}") }

        // 1. Respect Large Screens & Multi-Window Resizability (only prefer landscape on compact single-window phones)
        runCatching { syncPreferredOrientationForWindow() }
            .onFailure { Log.w("DakMain", "syncPreferredOrientation failed: ${it.message}") }
        runCatching { window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            .onFailure { Log.w("DakMain", "keep-screen-on flag failed: ${it.message}") }

        // 2. True Fullscreen Edge-to-Edge (No system bar clipping)
        runCatching { applyImmersiveFullscreen() }
            .onFailure { Log.w("DakMain", "applyImmersiveFullscreen failed: ${it.message}") }

        setContent {
            val baseDensity = LocalDensity.current
            // Font-scale clamp relaxed (was 0.85-1.10, which silently
            // defeated the system large-text setting): up to 1.30 now.
            // Layout reasoning: hand cards are Canvas/dp-sized (unaffected),
            // HUD pills ellipsize, modals scroll, Home scrolls — so 1.30
            // grows text without breaking the landscape table; beyond that
            // the fixed 48dp HUD row and bid panel would clip.
            val clampedDensity = remember(baseDensity.density, baseDensity.fontScale) {
                Density(
                    density = baseDensity.density,
                    fontScale = baseDensity.fontScale.coerceIn(0.85f, 1.30f),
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

        // Ads init is gated in DakGameRoot on a loaded remote config
        // that explicitly enables a placement (fail-closed, P0-5).
        // Since v48 there is no UMP/CMP consent step in the app:
        // Unity/Vungle run direct and no consent status is forwarded
        // (docs/DIRECT_ADS_V48.md) — do not re-add consent claims here
        // without wiring a real CMP.
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        syncPreferredOrientationForWindow(newConfig)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        syncPreferredOrientationForWindow(newConfig)
    }

    private fun syncPreferredOrientationForWindow(
        config: android.content.res.Configuration = resources.configuration,
    ) {
        val isLargeScreen = config.smallestScreenWidthDp >= 600
        requestedOrientation = if (isLargeScreen || isInMultiWindowMode) {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Same guards as onCreate: a malformed/spoofed intent must never
        // crash the running activity, and one handler failing must not
        // block the other.
        runCatching { DakMessagingService.handleNotificationTapIntentIfPresent(this, intent) }
            .onFailure { Log.w("DakMain", "notification intent failed: ${it.message}") }
        runCatching { handleInviteDeepLinkIntentIfPresent(intent) }
            .onFailure { Log.w("DakMain", "deep-link intent failed: ${it.message}") }
    }

    private fun handleInviteDeepLinkIntentIfPresent(incoming: Intent?) {
        val code = extractInviteRoomCode(incoming) ?: return
        if (::gameViewModel.isInitialized) {
            gameViewModel.handleInviteDeepLink(code)
        }
    }

    private fun extractInviteRoomCode(incoming: Intent?): String? {
        if (incoming?.action != Intent.ACTION_VIEW) return null
        val uri = incoming.data ?: return null
        if (!uri.scheme.equals("dak", ignoreCase = true)) return null
        val host = uri.host?.lowercase().orEmpty()
        val rawCode = when (host) {
            "join" -> uri.getQueryParameter("room")
                ?: uri.getQueryParameter("code")
                ?: uri.pathSegments.firstOrNull()
            "room" -> uri.pathSegments.firstOrNull()
                ?: uri.getQueryParameter("room")
                ?: uri.getQueryParameter("code")
            // Only the manifest-declared hosts; an explicit-component
            // intent from another app gets no extra dak:// shapes.
            else -> null
        } ?: return null
        val code = OnlineProtocol.normalizeRoomCode(rawCode)
        return code.takeIf { OnlineProtocol.isValidRoomCode(it) }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            registerScreenCaptureObserver()
        }
    }

    override fun onResume() {
        super.onResume()
        // Refetch remote config on foreground (process start fetches via
        // DakGameRoot). Once the last successful fetch is over a minute
        // old, bypass fetchConfig's 5-minute reuse window: returning
        // from the background is exactly when a kill-switch/force-update
        // change must land, not up to 5 minutes later. Fresher than
        // that (dialog/rotation resume cycles) stays on the reuse path;
        // never-fetched (age null) already fetches without a bypass.
        val configAgeMs = RemoteAdsManager.configAgeMs()
        val bypassReuseWindow = configAgeMs != null && configAgeMs > 60_000L
        lifecycleScope.launch {
            runCatching {
                UpdateManager.fetchUpdateConfig(this@MainActivity, bypassReuseWindow)
            }
                .onFailure { Log.w("DakMain", "foreground config refetch failed: ${it.message}") }
        }
        runCatching { UpdateManager.onActivityResumed(this) }
            .onFailure { Log.w("DakMain", "onActivityResumed failed: ${it.message}") }
        if (::gameViewModel.isInitialized) {
            gameViewModel.onAppResumed()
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

/** Modal visibility for [DakGameRoot]: one state object instead of 11 booleans. */
private class ModalVisibilityState {
    var profile by mutableStateOf(false)
    var rules by mutableStateOf(false)
    var settings by mutableStateOf(false)
    var tableThemes by mutableStateOf(false)
    var targetPoints by mutableStateOf(false)
    var leaderboard by mutableStateOf(false)
    var dailyChallenge by mutableStateOf(false)
    var howToPlay by mutableStateOf(false)
    var guidedPractice by mutableStateOf(false)
    var privateLobby by mutableStateOf(false)
    var scoreboard by mutableStateOf(false)
}

@Composable
fun DakGameRoot(
    viewModel: DakGameViewModel,
    onPrivacyProtectionChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Anonymous match-event start time (Admin detail); reset on TITLE.
    var matchStartedAtMs by remember { mutableLongStateOf(0L) }
    val remoteAd by RemoteAdsManager.config.collectAsStateWithLifecycle()
    val remoteAdBitmap by viewModel.remoteAdConfigBitmap.collectAsStateWithLifecycle()
    val updateConfig by UpdateManager.config.collectAsStateWithLifecycle()
    val softUpdateDismissed by UpdateManager.softUpdateDismissed.collectAsStateWithLifecycle()
    val remoteConfigLoaded by RemoteAdsManager.configLoaded.collectAsStateWithLifecycle()
    val fullscreenAdShowing by AdManager.isFullscreenAdShowing.collectAsStateWithLifecycle()
    // Rewarded unlocks are only offered when a loaded config explicitly
    // enables direct ads + rewarded; otherwise the UI shows them as
    // unavailable instead of promising a "Watch Ad" that can never load
    // (P0-5). No consent gate exists (no UMP/CMP since v48); ads-off
    // reads as honestly locked/unavailable, never a loadable "Watch Ad".
    val rewardedAdsEnabled = remoteConfigLoaded &&
        remoteAd.isRewardedEnabled
    val adsInitEnabled = remoteConfigLoaded && remoteAd.anyPlacementEnabled

    // Items 7/9 settings (bot difficulty + card animations) live in
    // DakPreferences; read them here so UI wiring does not depend on
    // new ViewModel state. Optimistic overrides keep the toggle/selector
    // and the table in sync before the DataStore write lands. When the
    // ViewModel exposes these in uiState, this block can be replaced by
    // state fields + ViewModel save calls (same pref keys).
    val prefsRepo = remember { DakPreferencesRepository(context.applicationContext) }
    val userPrefs by prefsRepo.prefsFlow.collectAsStateWithLifecycle(
        initialValue = DakUserPrefs(),
    )
    val prefsScope = rememberCoroutineScope()
    var animationsOverride by remember { mutableStateOf<Boolean?>(null) }
    var botDifficultyOverride by remember { mutableStateOf<BotDifficulty?>(null) }
    val animationsEnabled = animationsOverride ?: userPrefs.animationsEnabled
    val botDifficulty = botDifficultyOverride ?: userPrefs.botDifficulty

    // Remote config fetch must never crash or black-screen first launch: the
    // fetch itself is guarded internally, and this outer guard is belt & braces.
    LaunchedEffect(Unit) {
        runCatching { UpdateManager.fetchUpdateConfig(context) }
            .onFailure { Log.w("DakMain", "fetchUpdateConfig failed: ${it.message}") }
    }

    // Periodic foreground config refresh (bounded by fetchConfig's
    // reuse window + stage timeouts): a long-lived foreground session
    // picks up the ads kill-switch / force-update config without a
    // restart or a background/foreground cycle. The RTDB adminConfig
    // listener is instant; this covers the GitHub/RC fallback path.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(5 * 60_000L)
                runCatching { UpdateManager.fetchUpdateConfig(context) }
                    .onFailure { Log.w("DakMain", "periodic config refresh failed: ${it.message}") }
            }
        }
    }

    // Flexible updates must never auto-restart over a live match.
    LaunchedEffect(state.phase) {
        UpdateManager.isMatchActive =
            state.phase != GamePhase.TITLE && state.phase != GamePhase.MATCH_OVER
    }

    // Direct-network ads initialize only when a loaded config enables
    // a placement, gated to Home (TITLE) so a slow remote config can
    // never start SDK init over a live match/lobby; returning Home
    // re-triggers it. There is no consent step before this (no
    // UMP/CMP since v48 — see docs/DIRECT_ADS_V48.md).
    LaunchedEffect(adsInitEnabled, state.phase) {
        if (adsInitEnabled && state.phase == GamePhase.TITLE) {
            val hostActivity = context as? Activity
            if (hostActivity != null && !hostActivity.isFinishing && !hostActivity.isDestroyed) {
                runCatching { AdManager.initializeIfAllowed(hostActivity.applicationContext) }
                    .onFailure { Log.w("DakMain", "ad init failed: ${it.message}") }
            }
        }
    }

    LaunchedEffect(
        remoteConfigLoaded,
        remoteAd.enabled,
        remoteAd.admobEnabled,
        remoteAd.showInterstitialAfterMatch,
        remoteAd.rewardedThemeEnabled,
    ) {
        runCatching {
            if (remoteConfigLoaded && remoteAd.anyPlacementEnabled) {
                AdManager.initializeIfAllowed(context)
                if (remoteAd.isInterstitialEnabled) {
                    AdManager.preloadInterstitial(context)
                }
                if (remoteAd.isRewardedEnabled) {
                    AdManager.preloadRewardedAd(context)
                }
            }
        }.onFailure { Log.w("DakMain", "ad init/preload failed: ${it.message}") }
    }

    LaunchedEffect(state.isOnlinePrivacyProtected) {
        onPrivacyProtectionChanged(state.isOnlinePrivacyProtected)
    }

    var showLaunchWelcome by rememberSaveable { mutableStateOf(true) }
    val modals = remember { ModalVisibilityState() }
    // First-launch guided-practice prompt (v41): offered once, ever.
    // Starting or skipping both mark it seen; it stays available from
    // How to Play afterwards.
    val practicePromptPrefs = remember {
        context.getSharedPreferences("dak_guided_practice", android.content.Context.MODE_PRIVATE)
    }
    var guidedPracticePromptOpen by remember {
        mutableStateOf(!practicePromptPrefs.getBoolean("prompted_v41", false))
    }
    fun markGuidedPracticePrompted() {
        guidedPracticePromptOpen = false
        practicePromptPrefs.edit().putBoolean("prompted_v41", true).apply()
    }

    // Update-prompt gating: the prompt only becomes eligible once the home
    // screen is visible and idle, so it can never cover the first frame or
    // block first launch. A dismissed SOFT update is snoozed for the session.
    // A FORCE update (installed < minRequiredVersionCode = major update) is
    // never snoozed and never dismissible — the player must update to play.
    var updatePromptReady by remember { mutableStateOf(false) }
    var updatePromptSnoozed by remember { mutableStateOf(false) }
    // Force update is checked beyond the TITLE screen: at lobby/match
    // entry points (offline start, online create/join, nearby host/
    // connect, private start, rematch, resume/rejoin) and on the
    // match-over screen — but never over an active match mid-trick.
    // With minRequiredVersionCode=31 nobody is forced yet; this is the
    // correct logic for when it rises.
    var forceUpdateEntryBlock by remember { mutableStateOf(false) }
    val forceUpdateRequired = updateConfig.isForceUpdateRequired
    LaunchedEffect(forceUpdateRequired) {
        if (!forceUpdateRequired) forceUpdateEntryBlock = false
    }
    fun blockedByForceUpdate(): Boolean {
        if (!forceUpdateRequired) return false
        forceUpdateEntryBlock = true
        return true
    }
    val showForceUpdateModal = forceUpdateRequired && !fullscreenAdShowing &&
        ((state.phase == GamePhase.TITLE && updatePromptReady) ||
            forceUpdateEntryBlock ||
            state.phase == GamePhase.MATCH_OVER)
    // Admin announcement/maintenance dialogs: dismissed per exact text, so
    // a new announcement shows again but the same one does not nag.
    var dismissedAnnouncement by rememberSaveable { mutableStateOf("") }
    var dismissedMaintenance by rememberSaveable { mutableStateOf("") }

    // Every overlay that can cover Home. While any is open the Home banner
    // (the only banner placement) is not composed at all, so it cannot
    // refresh or impress obscured under a modal / fullscreen ad.
    val homeModalOverlayOpen = state.phase != GamePhase.TITLE ||
        modals.profile || modals.rules || modals.settings || modals.tableThemes ||
        modals.targetPoints || modals.leaderboard || modals.dailyChallenge ||
        modals.howToPlay || modals.guidedPractice || modals.privateLobby || modals.scoreboard ||
        state.offlinePauseMenuOpen || state.offlineResumePromptOpen ||
        state.rejoinPromptSession != null || state.leaveMatchConfirmOpen ||
        state.dismissedMatchReason != null ||
        state.privateRoom.pendingNearbyApprovalEndpointId != null ||
        (state.privateRoom.nearbyReconnectAvailable && !state.privateRoom.isConnected) ||
        fullscreenAdShowing ||
        (state.phase == GamePhase.TITLE && remoteConfigLoaded &&
            ((remoteAd.announcementEnabled && remoteAd.announcementText.isNotBlank() &&
                dismissedAnnouncement != remoteAd.announcementText) ||
                (remoteAd.maintenanceEnabled &&
                    dismissedMaintenance != remoteAd.maintenanceMessage))) ||
        showForceUpdateModal ||
        (updatePromptReady && state.phase == GamePhase.TITLE &&
            !updatePromptSnoozed &&
            (updateConfig.isSoftUpdateAvailable ||
                !state.versionMismatchPrompt.isNullOrBlank()))
    LaunchedEffect(state.phase, state.isPrefsLoaded, showLaunchWelcome) {
        if (state.phase == GamePhase.TITLE && state.isPrefsLoaded && !showLaunchWelcome) {
            delay(3000)
            updatePromptReady = true
        } else {
            // Phase-gate: leaving Home (match start) disarms the prompt so
            // it can never pop over an active match; it re-arms on return.
            updatePromptReady = false
        }
    }

    // Automatically close Private Lobby modal & Welcome screen once match transitions to live table
    LaunchedEffect(state.phase) {
        if (state.phase != GamePhase.TITLE) {
            showLaunchWelcome = false
            if (modals.privateLobby) {
                modals.privateLobby = false
            }
        }
        if (state.phase == GamePhase.MATCH_OVER && modals.scoreboard) {
            modals.scoreboard = false
        }
        if (state.phase != GamePhase.TITLE && state.phase != GamePhase.MATCH_OVER &&
            matchStartedAtMs == 0L
        ) {
            matchStartedAtMs = System.currentTimeMillis()
        }
        if (state.phase == GamePhase.TITLE) matchStartedAtMs = 0L
        // Item 4 placement gate: arm exactly one post-match
        // interstitial opportunity; any other phase disarms it, so it
        // can never fire on first open or mid-match/lobby.
        if (state.phase == GamePhase.MATCH_OVER) {
            AdManager.noteMatchOver()
        } else {
            AdManager.clearMatchOverArm()
        }
        if (state.phase == GamePhase.MATCH_OVER) {
            // Anonymous completed-match counter for Dak Admin stats.
            // This effect runs once per phase change, so a rematch
            // (phase leaves and returns) counts as a new match.
            StatsReporter.reportMatch(context)
            // Detailed anonymous event: one writer per match only
            // (offline device, or the private-match host) so a 4-phone
            // match is not counted 4 times. Writer UID only, no name/room.
            val isEventWriter = state.matchMode == MatchMode.OFFLINE ||
                state.privateRoom.isHost
            if (isEventWriter) {
                StatsReporter.reportMatchEvent(
                    context = context,
                    mode = when {
                        state.matchMode == MatchMode.OFFLINE -> "offline"
                        state.privateRoom.channel == PrivateChannel.BLUETOOTH_NEARBY -> "bluetooth"
                        else -> "online"
                    },
                    startedAtMs = matchStartedAtMs,
                    targetScore = state.matchTargetScore,
                    winnerTeam = if (state.matchWinnerTeam == TeamId.Y) "Y" else "X",
                    rounds = state.roundHistory.size,
                    scoreX = state.cumulativePoints[TeamId.X] ?: 0,
                    scoreY = state.cumulativePoints[TeamId.Y] ?: 0,
                    playerUid = userPrefs.playerId,
                )
            }
            matchStartedAtMs = 0L
        }
    }

    // Open Online Room Join flow directly when launched via a dak:// invite deep link
    LaunchedEffect(state.pendingInviteRoomCode, state.phase, state.isPrefsLoaded, showLaunchWelcome) {
        val inviteCode = state.pendingInviteRoomCode ?: return@LaunchedEffect
        if (OnlineProtocol.isValidRoomCode(inviteCode) && state.phase == GamePhase.TITLE) {
            if (state.isPrefsLoaded && state.localPlayerName.isNotBlank()) {
                showLaunchWelcome = false
                modals.privateLobby = true
                viewModel.consumePendingInviteRoomCode()
            } else if (state.isPrefsLoaded && !showLaunchWelcome) {
                modals.privateLobby = true
                viewModel.consumePendingInviteRoomCode()
            }
        } else if (state.phase != GamePhase.TITLE) {
            viewModel.consumePendingInviteRoomCode()
        }
    }

    // Surface exact connection / network errors as a clear Toast immediately
    LaunchedEffect(state.privateRoom.errorMessage) {
        val err = state.privateRoom.errorMessage
        if (!err.isNullOrBlank()) {
            val localized = dakStringsFor(state.appLanguage).localizeErrorMessage(err)
            runCatching { Toast.makeText(context, localized, Toast.LENGTH_LONG).show() }
        }
    }

    val activeStrings = remember(state.appLanguage) { dakStringsFor(state.appLanguage) }

    // Reward earned in a previous process that died before the ad was
    // dismissed: grant it exactly once now that prefs (unlock state)
    // are loaded. The cap/cooldown were already spent at show time and
    // are not spent again.
    LaunchedEffect(state.isPrefsLoaded) {
        if (state.isPrefsLoaded) {
            val pendingKey = runCatching { AdManager.consumePendingReward(context) }
                .getOrNull()
            if (pendingKey != null) {
                when {
                    pendingKey.startsWith("theme:") ->
                        TableTheme.entries
                            .firstOrNull { it.name == pendingKey.removePrefix("theme:") }
                            ?.let { theme ->
                                viewModel.unlockTableThemeForOneHour(theme)
                                runCatching {
                                    Toast.makeText(
                                        context,
                                        activeStrings.themeUnlockedToast(
                                            activeStrings.tableThemeName(theme),
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                    pendingKey.startsWith("song:") ->
                        BackgroundSong.entries
                            .firstOrNull { it.name == pendingKey.removePrefix("song:") }
                            ?.let { song ->
                                viewModel.unlockBackgroundSongForOneHour(song)
                                runCatching {
                                    Toast.makeText(
                                        context,
                                        activeStrings.songUnlockedToast(
                                            activeStrings.backgroundSongName(song),
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                }
            }
        }
    }

    CompositionLocalProvider(LocalDakStrings provides activeStrings) {
    // Topmost local modal first: TableThemes is opened from Settings
    // (modals.settings is already false by then), TargetPoints can sit
    // over Home or the lobby, Scoreboard over the round summary.
    val dismissTopLocalModal: () -> Boolean = {
        when {
            modals.tableThemes -> { modals.tableThemes = false; true }
            modals.targetPoints -> { modals.targetPoints = false; true }
            modals.settings -> { modals.settings = false; true }
            modals.privateLobby -> { modals.privateLobby = false; true }
            modals.scoreboard -> { modals.scoreboard = false; true }
            modals.profile -> { modals.profile = false; true }
            modals.rules -> { modals.rules = false; true }
            modals.leaderboard -> { modals.leaderboard = false; true }
            modals.howToPlay -> { modals.howToPlay = false; true }
            else -> false
        }
    }
    BackHandler(enabled = state.phase != GamePhase.TITLE) {
        if (viewModel.dismissTopViewModelOverlay()) return@BackHandler
        if (dismissTopLocalModal()) return@BackHandler
        viewModel.onTableBackPressed()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DakColors.BgDeepWood),
    ) {
        if (state.phase == GamePhase.TITLE && showLaunchWelcome) {
            LaunchWelcomeScreen(
                playerName = state.localPlayerName,
                avatarIndex = state.avatarIndex,
                localAvatarBase64 = state.localAvatarBase64,
                savedScore = state.cumulativePoints[TeamId.X] ?: 0,
                isPrefsLoaded = state.isPrefsLoaded,
                onPlayCardSlideSound = { viewModel.playWelcomeCardSlideSound() },
                onPlaySweepSound = { viewModel.playWelcomeSweepSound() },
                onSaveFirstTimeProfile = { name, avatar, customBmp ->
                    viewModel.updateProfile(name, avatar, customBmp, false)
                },
                onOpenProfileEdit = { modals.profile = true },
                onEnterHome = { showLaunchWelcome = false },
            )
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
                        matchTargetScore = state.matchTargetScore,
                        activeTableTheme = state.activeTableTheme,
                        unlockedThemeExpiresAtEpochMs = state.unlockedThemeExpiresAtEpochMs,
                        dailyChallenge = state.dailyChallenge,
                        remoteAd = remoteAd,
                        remoteAdBitmap = remoteAdBitmap,
                        modalOverlayOpen = homeModalOverlayOpen,
                        onOpenProfile = { modals.profile = true },
                        onOpenTargetPoints = { modals.targetPoints = true },
                        onOpenRules = { modals.rules = true },
                        onOpenSettings = { modals.settings = true },
                        onOpenTableThemes = { modals.tableThemes = true },
                        onOpenLeaderboard = { modals.leaderboard = true },
                        onOpenDailyChallenge = { modals.dailyChallenge = true },
                        onOpenHowToPlay = { modals.howToPlay = true },
                        onSelectPrivate = {
                            modals.privateLobby = true
                        },
                        onSelectOffline = { if (!blockedByForceUpdate()) viewModel.onHomeOfflineClicked() },
                    )
                } else {
                    val onBackCb: () -> Unit = remember(viewModel) { { viewModel.onTableBackPressed() } }
                    val onOpenRulesCb: () -> Unit = remember { { modals.rules = true } }
                    val onOpenPauseCb: () -> Unit = remember(viewModel) { { viewModel.pauseOfflineMatch() } }
                    val onOpenSettingsCb: () -> Unit = remember { { modals.settings = true } }
                    val onOpenScoreboardCb: () -> Unit = remember { { modals.scoreboard = true } }
                    val onBidCb: (Int) -> Unit = remember(viewModel, state.localSeat) {
                        { amount: Int ->
                            viewModel.submitBidAction(state.localSeat, BidActionType.BID, amount)
                            Unit
                        }
                    }
                    val onPassCb: () -> Unit = remember(viewModel, state.localSeat) {
                        {
                            viewModel.submitBidAction(state.localSeat, BidActionType.PASS)
                            Unit
                        }
                    }
                    val onCardTapCb: (Card) -> Unit = remember(viewModel) {
                        { card: Card -> viewModel.onHumanCardTap(card) }
                    }
                    val onCardSwipePlayCb: (Card) -> Unit = remember(viewModel) {
                        { card: Card -> viewModel.onHumanCardSwipePlay(card) }
                    }
                    val onShowTrumpCb: () -> Unit = remember(viewModel, state.localSeat) {
                        {
                            viewModel.triggerShowTrump(state.localSeat)
                            Unit
                        }
                    }
                    val onSendQuickChatCb: (String) -> Unit = remember(viewModel) {
                        { text: String -> viewModel.sendQuickChat(text) }
                    }
                    val onRewardedOfflineUndoCb: () -> Unit = remember(viewModel) {
                        {
                            viewModel.performOfflineRewardedUndo()
                            Unit
                        }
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
                        rewardedUndoEnabled = rewardedAdsEnabled,
                        onRewardedOfflineUndo = onRewardedOfflineUndoCb,
                        animationsEnabled = animationsEnabled,
                        rewardedHintEnabled = rewardedAdsEnabled,
                    )
                }
            }

            if (modals.rules) {
                RulesModal(onDismiss = { modals.rules = false })
            }

            if (modals.settings) {
                SettingsModal(
                    state = SettingsModalState(
                    soundEnabled = state.soundEnabled,
                    vibrationEnabled = state.vibrationEnabled,
                    musicEnabled = state.musicEnabled,
                    musicVolume = state.musicVolume,
                    appLanguage = state.appLanguage,
                    audioTheme = state.audioTheme,
                    matchTargetScore = state.matchTargetScore,
                    teamXName = state.teamNames[TeamId.X] ?: "Team X",
                    teamYName = state.teamNames[TeamId.Y] ?: "Team Y",
                    selectedTableTheme = state.activeTableTheme,
                    unlockedThemeExpiresAtEpochMs = state.unlockedThemeExpiresAtEpochMs,
                    themeAdViews = state.themeAdViews,
                    selectedBackgroundSong = state.selectedBackgroundSong,
                    timedSongUnlocks = state.timedSongUnlocks,
                    songAdViews = state.songAdViews,
                    rewardedThemeEnabled = rewardedAdsEnabled,
                    animationsEnabled = animationsEnabled,
                    playerUid = userPrefs.playerId,
                    botDifficulty = botDifficulty,
                    ),
                    actions = SettingsModalActions(
                    onAnimationsChange = { enabled ->
                        animationsOverride = enabled
                        prefsScope.launch { prefsRepo.saveAnimationsEnabled(enabled) }
                    },
                    onBotDifficultyChange = { difficulty ->
                        botDifficultyOverride = difficulty
                        prefsScope.launch { prefsRepo.saveBotDifficulty(difficulty) }
                    },
                    onSelectLanguage = { lang -> viewModel.updateAppLanguage(lang) },
                    onMusicSettingsChange = { enabled, vol -> viewModel.updateMusicSettings(enabled, vol) },
                    onSelectAudioTheme = { theme -> viewModel.updateAudioTheme(theme) },
                    onSelectBackgroundSong = { song -> viewModel.selectBackgroundSong(song) },
                    onUnlockBackgroundSong = { song -> viewModel.unlockBackgroundSongForOneHour(song) },
                    onOpenTableThemes = {
                        modals.settings = false
                        modals.tableThemes = true
                    },
                    onSelectTableTheme = { theme -> viewModel.selectTableTheme(theme) },
                    onUnlockTableTheme = { theme -> viewModel.unlockTableThemeForOneHour(theme) },
                    onAudioToggle = { sound, vib ->
                        viewModel.updateAudioSettings(sound, vib)
                    },
                    onSave = { sound, vib, target, tx, ty ->
                        viewModel.updateSettings(sound, vib, target, tx, ty)
                    },
                    onResetMatch = { viewModel.resetMatch() },
                    onDismiss = { modals.settings = false },
                    ),
                )
            }

            if (modals.tableThemes) {
                TableThemeModal(
                    selectedTableTheme = state.activeTableTheme,
                    unlockedThemeExpiresAtEpochMs = state.unlockedThemeExpiresAtEpochMs,
                    themeAdViews = state.themeAdViews,
                    rewardedThemeEnabled = rewardedAdsEnabled,
                    onSelectTableTheme = { theme -> viewModel.selectTableTheme(theme) },
                    onUnlockTableTheme = { theme -> viewModel.unlockTableThemeForOneHour(theme) },
                    onDismiss = { modals.tableThemes = false },
                )
            }

            if (modals.leaderboard) {
                LeaderboardModal(
                    entries = state.leaderboardEntries,
                    localPlayerName = state.localPlayerName,
                    currentWinStreak = state.currentWinStreak,
                    bestWinStreak = state.bestWinStreak,
                    matchesWon = state.matchesWon,
                    matchesPlayed = state.matchesPlayed,
                    onDismiss = { modals.leaderboard = false },
                    onResetStats = { viewModel.resetLocalStats() },
                )
            }

            if (modals.dailyChallenge) {
                DailyChallengeModal(
                    dailyChallenge = state.dailyChallenge,
                    onDismiss = { modals.dailyChallenge = false },
                )
            }

            if (modals.howToPlay) {
                HowToPlayModal(
                    onDismiss = { modals.howToPlay = false },
                    onStartGuidedPractice = {
                        modals.howToPlay = false
                        markGuidedPracticePrompted()
                        modals.guidedPractice = true
                    },
                )
            }

            if (modals.guidedPractice) {
                GuidedPracticeModal(
                    onDismiss = { modals.guidedPractice = false },
                    onPlayOffline = { if (!blockedByForceUpdate()) viewModel.onHomeOfflineClicked() },
                )
            }

            // First-launch prompt: only on an idle Home screen, never
            // over the welcome flow, a match, or another modal.
            if (guidedPracticePromptOpen && !modals.guidedPractice && !modals.howToPlay &&
                state.phase == GamePhase.TITLE && state.isPrefsLoaded && !showLaunchWelcome &&
                !homeModalOverlayOpen
            ) {
                val bn = activeStrings.language == com.barshon.dak.engine.AppLanguage.BENGALI
                AlertDialog(
                    onDismissRequest = { markGuidedPracticePrompted() },
                    title = {
                        Text(if (bn) "ডাক নতুন শিখছেন?" else "New to DAK?")
                    },
                    text = {
                        Text(
                            if (bn) {
                                "একটি ছোট্ট গাইডেড প্র্যাকটিস হাতে ডাক, তুরুপ আর Show Trump ধাপে ধাপে শিখুন। ১ মিনিট লাগবে, যেকোনো সময় Skip করা যাবে।"
                            } else {
                                "Learn bidding, trump and Show Trump step by step in one short guided practice hand. Takes a minute, skippable any time."
                            }
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            markGuidedPracticePrompted()
                            modals.guidedPractice = true
                        }) {
                            Text(if (bn) "প্র্যাকটিস শুরু" else "Start practice")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { markGuidedPracticePrompted() }) {
                            Text(if (bn) "Skip" else "Skip")
                        }
                    },
                )
            }

            if (modals.targetPoints) {
                TargetPointsModal(
                    selectedTarget = state.matchTargetScore,
                    onSelectTarget = { pts -> viewModel.updateMatchTargetScore(pts) },
                    onDismiss = { modals.targetPoints = false },
                )
            }

            if (modals.privateLobby) {
                PrivateLobbyModal(
                    room = state.privateRoom,
                    localPlayerName = state.localPlayerName,
                    localAvatarIndex = state.avatarIndex,
                    localAvatarBase64 = state.localAvatarBase64,
                    onUpdateRoom = { viewModel.updatePrivateRoom(it) },
                    onCreateOnlineRoom = { if (!blockedByForceUpdate()) viewModel.createOnlineRoom() },
                    onJoinOnlineRoom = { code -> if (!blockedByForceUpdate()) viewModel.joinOnlineRoom(code) },
                    onStartNearbyHost = { if (!blockedByForceUpdate()) viewModel.startNearbyHost() },
                    onStartNearbyDiscovery = { viewModel.startNearbyDiscovery() },
                    onConnectNearbyHost = { host -> if (!blockedByForceUpdate()) viewModel.connectToNearbyHost(host) },
                    onNearbyPermissionDenied = { viewModel.onNearbyPermissionsDenied() },
                    onDisconnectRoom = { viewModel.disconnectPrivateRoom() },
                    onRegenerateCode = { viewModel.regeneratePrivateRoomCode() },
                    onStartMatch = { if (!blockedByForceUpdate()) viewModel.startPrivateMatch() },
                    isMatchStarted = state.phase != GamePhase.TITLE,
                    matchTargetScore = state.matchTargetScore,
                    onChangeMatchTargetScore = { pts -> viewModel.updateMatchTargetScore(pts) },
                    onSeatClick = { seat -> viewModel.onLobbySeatClicked(seat) },
                    onRespondSwapRequest = { accepted -> viewModel.respondToSeatSwapRequest(accepted) },
                    onShuffleTeams = { viewModel.shuffleLobbyTeams() },
                    onDismiss = { modals.privateLobby = false },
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
                    onResumeSaved = { if (!blockedByForceUpdate()) viewModel.resumeSavedOfflineMatch() },
                    onStartNew = { if (!blockedByForceUpdate()) viewModel.startNewOfflineMatchClearingSave() },
                    onDismiss = { viewModel.dismissOfflineResumePrompt() },
                )
            }

            state.rejoinPromptSession?.let { pendingSession ->
                OnlineRejoinModal(
                    roomCode = pendingSession.roomCode,
                    onRejoin = { if (!blockedByForceUpdate()) viewModel.rejoinSavedOnlineSession() },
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

            // Bluetooth host approval (audit P1-7): shown in lobby AND
            // mid-match (rejoin), so a guest is never auto-accepted.
            if (state.privateRoom.pendingNearbyApprovalEndpointId != null) {
                val digits = state.privateRoom.pendingNearbyApprovalDigits
                AlertDialog(
                    onDismissRequest = { viewModel.respondNearbyApproval(false) },
                    title = { Text("Allow ${state.privateRoom.pendingNearbyApprovalName} to join?") },
                    text = {
                        Text(
                            if (digits.isNotBlank()) {
                                "Code $digits must match the code on their phone. Approve only if it matches."
                            } else {
                                "Approve only if this is the friend next to you trying to join."
                            }
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { viewModel.respondNearbyApproval(true) }) {
                            Text("Approve")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.respondNearbyApproval(false) }) {
                            Text("Reject")
                        }
                    },
                )
            }

            // Bluetooth guest lost the host mid-match (P1-8): seat is held
            // for 2 minutes; rejoin instead of ending the match.
            if (state.privateRoom.nearbyReconnectAvailable && !state.privateRoom.isConnected) {
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Disconnected from host") },
                    text = {
                        Text("Your seat is held for 2 minutes. Stay close to the host phone and tap Reconnect to return to the same seat.")
                    },
                    confirmButton = {
                        TextButton(onClick = { viewModel.reconnectNearbyHost() }) {
                            Text("Reconnect")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.returnToHome() }) {
                            Text("Leave match")
                        }
                    },
                )
            }
        }

        if (modals.profile) {
            ProfileModal(
                currentName = state.localPlayerName,
                currentAvatarIndex = state.avatarIndex,
                localAvatarBase64 = state.localAvatarBase64,
                savedScore = state.cumulativePoints[TeamId.X] ?: 0,
                matchesPlayed = state.matchesPlayed,
                matchesWon = state.matchesWon,
                winRate = state.winRate,
                totalPoints = state.totalPoints,
                careerRoundsCompleted = state.careerRoundsCompleted,
                averageTricksPerRound = state.averageTricksPerRound,
                favoritePartner = state.favoritePartner,
                favoritePartnerMatches = state.favoritePartnerMatchCount,
                playerUid = userPrefs.playerId,
                isMandatorySetup = false,
                onSave = { name, avatar, customBmp, removePhoto ->
                    viewModel.updateProfile(name, avatar, customBmp, removePhoto)
                },
                onDismiss = { modals.profile = false },
            )
        }

        val showRoundSummary = state.phase == GamePhase.ROUND_SUMMARY
        if (state.phase != GamePhase.MATCH_OVER && (showRoundSummary || modals.scoreboard)) {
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
                    modals.scoreboard = false
                    viewModel.startNextRound()
                },
                onDismiss = { modals.scoreboard = false },
                onLeaveMatch = {
                    modals.scoreboard = false
                    viewModel.onTableBackPressed()
                },
            )
        }

        if (state.phase == GamePhase.MATCH_OVER) {
            val isMultiplayer = state.matchMode == MatchMode.PRIVATE
            val isHost = !isMultiplayer || state.privateRoom.isHost
            val winnerTeam = state.matchWinnerTeam ?: TeamId.X
            val localDidWin = winnerTeam == state.localSeat.team
            val winningTeamName = state.teamNames[winnerTeam] ?: if (winnerTeam == TeamId.X) activeStrings.teamXName else activeStrings.teamYName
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
                    if (!blockedByForceUpdate()) {
                        AdManager.showInterstitialIfReady(hostActivity) {
                            viewModel.rematchCurrentMatch()
                        }
                    }
                },
                onBackToHome = {
                    AdManager.showInterstitialIfReady(hostActivity) {
                        viewModel.onTableBackPressed()
                    }
                },
            )
        }

        val versionMismatchMsg = state.versionMismatchPrompt
        val showForceUpdate = showForceUpdateModal
        val showSoftUpdate = updateConfig.isSoftUpdateAvailable && !softUpdateDismissed
        // Soft/version-mismatch prompts: Home (TITLE) only. Force update:
        // also lobby/match entry points and match-over (see
        // showForceUpdateModal), never over an active match mid-trick.
        if (showForceUpdate ||
            (updatePromptReady && state.phase == GamePhase.TITLE &&
                !updatePromptSnoozed &&
                (showSoftUpdate || !versionMismatchMsg.isNullOrBlank()))
        ) {
            val hostActivity = context as? Activity
            val isVersionMismatchOnly = !showForceUpdate && !showSoftUpdate && !versionMismatchMsg.isNullOrBlank()
            AppUpdateModal(
                title = if (isVersionMismatchOnly) activeStrings.updateAppLabel else updateConfig.updateTitle,
                message = if (isVersionMismatchOnly) versionMismatchMsg.orEmpty() else updateConfig.updateMessage,
                isForceUpdate = showForceUpdate,
                primaryButtonText = activeStrings.updateAppLabel,
                onUpdateNow = {
                    if (isVersionMismatchOnly) {
                        viewModel.clearVersionMismatchPrompt()
                    }
                    if (hostActivity != null) {
                        UpdateManager.startUpdateFlowOrOpenStore(
                            activity = hostActivity,
                            isForceUpdate = showForceUpdate,
                        )
                    } else {
                        UpdateManager.openPlayStore(context)
                    }
                },
                onDismiss = {
                    if (isVersionMismatchOnly) {
                        viewModel.clearVersionMismatchPrompt()
                    } else if (!showForceUpdate) {
                        UpdateManager.dismissSoftUpdate(context)
                        updatePromptSnoozed = true
                    }
                    // Force updates cannot be dismissed, so onDismiss never
                    // fires for them — no snooze for a major update.
                },
            )
        }

        // Admin announcement (dismissible) + maintenance notice. Home
        // only, never over a match or the update prompt. Maintenance
        // itself is enforced in the ViewModel online create/join gate;
        // offline/Bluetooth remain playable.
        val updateModalShowing = showForceUpdate ||
            (updatePromptReady && state.phase == GamePhase.TITLE &&
                !updatePromptSnoozed &&
                (showSoftUpdate || !versionMismatchMsg.isNullOrBlank()))
        if (!updateModalShowing && state.phase == GamePhase.TITLE && remoteConfigLoaded) {
            if (remoteAd.maintenanceEnabled &&
                dismissedMaintenance != remoteAd.maintenanceMessage
            ) {
                AlertDialog(
                    onDismissRequest = {
                        dismissedMaintenance = remoteAd.maintenanceMessage
                    },
                    title = { Text("Maintenance / রক্ষণাবেক্ষণ") },
                    text = {
                        Text(
                            remoteAd.maintenanceMessage.ifBlank {
                                "Online play is temporarily under maintenance. " +
                                    "Offline and Bluetooth play still work."
                            }
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            dismissedMaintenance = remoteAd.maintenanceMessage
                        }) { Text("OK") }
                    },
                )
            } else if (remoteAd.announcementEnabled &&
                remoteAd.announcementText.isNotBlank() &&
                dismissedAnnouncement != remoteAd.announcementText
            ) {
                AlertDialog(
                    onDismissRequest = {
                        dismissedAnnouncement = remoteAd.announcementText
                    },
                    title = { Text("Announcement / ঘোষণা") },
                    text = { Text(remoteAd.announcementText) },
                    confirmButton = {
                        TextButton(onClick = {
                            dismissedAnnouncement = remoteAd.announcementText
                        }) { Text("OK") }
                    },
                )
            }
        }
    }
    }
}

