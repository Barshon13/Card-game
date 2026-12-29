package com.barshon.dak.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.Manifest
import android.app.Activity
import android.os.Build
import android.provider.Settings
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.barshon.dak.engine.BotDifficulty
import com.barshon.dak.engine.normalizeMatchTargetScore
import com.barshon.dak.engine.AppLanguage
import com.barshon.dak.engine.AudioTheme
import com.barshon.dak.engine.BackgroundSong
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.engine.adRetryInMinutes
import com.barshon.dak.engine.canWatchAd
import com.barshon.dak.engine.isTimedUnlockActive
import com.barshon.dak.engine.minutesLeft
import com.barshon.dak.network.AdManager
import com.barshon.dak.network.userMessage
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.LocalDakStrings

data class SettingsModalState(
    val soundEnabled: Boolean,
    val vibrationEnabled: Boolean,
    val musicEnabled: Boolean = true,
    val musicVolume: Float = 0.40f,
    val appLanguage: AppLanguage = AppLanguage.ENGLISH,
    val audioTheme: AudioTheme = AudioTheme.CLASSIC_CASINO,
    val matchTargetScore: Int,
    val teamXName: String,
    val teamYName: String,
    val selectedTableTheme: TableTheme = TableTheme.LIQUID_GLASS,
    val unlockedThemeExpiresAtEpochMs: Map<TableTheme, Long> = emptyMap(),
    val themeAdViews: Map<TableTheme, List<Long>> = emptyMap(),
    val selectedBackgroundSong: BackgroundSong = BackgroundSong.CLASSIC_LOUNGE,
    val timedSongUnlocks: Map<BackgroundSong, Long> = emptyMap(),
    val songAdViews: Map<BackgroundSong, List<Long>> = emptyMap(),
    val rewardedThemeEnabled: Boolean = false,
    val adConsentEnabled: Boolean = false,
    val animationsEnabled: Boolean = true,
    val playerUid: String = "",
    val botDifficulty: BotDifficulty = BotDifficulty.HARD,
)

data class SettingsModalActions(
    val onAnimationsChange: (Boolean) -> Unit = {},
    val onBotDifficultyChange: (BotDifficulty) -> Unit = {},
    val onSelectLanguage: (AppLanguage) -> Unit = {},
    val onMusicSettingsChange: (Boolean, Float) -> Unit = { _, _ -> },
    val onSelectAudioTheme: (AudioTheme) -> Unit = {},
    val onSelectBackgroundSong: (BackgroundSong) -> Unit = {},
    val onUnlockBackgroundSong: (BackgroundSong) -> Unit = {},
    val onOpenTableThemes: () -> Unit = {},
    val onSelectTableTheme: (TableTheme) -> Unit = {},
    val onUnlockTableTheme: (TableTheme) -> Unit = {},
    val onAudioToggle: (Boolean, Boolean) -> Unit = { _, _ -> },
    val onSave: (Boolean, Boolean, Int, String, String) -> Unit,
    val onResetMatch: () -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
fun SettingsModal(
    state: SettingsModalState,
    actions: SettingsModalActions,
) {
    val soundEnabled = state.soundEnabled
    val vibrationEnabled = state.vibrationEnabled
    val musicEnabled = state.musicEnabled
    val musicVolume = state.musicVolume
    val appLanguage = state.appLanguage
    val audioTheme = state.audioTheme
    val matchTargetScore = state.matchTargetScore
    val teamXName = state.teamXName
    val teamYName = state.teamYName
    val selectedTableTheme = state.selectedTableTheme
    val unlockedThemeExpiresAtEpochMs = state.unlockedThemeExpiresAtEpochMs
    val themeAdViews = state.themeAdViews
    val selectedBackgroundSong = state.selectedBackgroundSong
    val timedSongUnlocks = state.timedSongUnlocks
    val songAdViews = state.songAdViews
    val rewardedThemeEnabled = state.rewardedThemeEnabled
    val adConsentEnabled = state.adConsentEnabled
    val animationsEnabled = state.animationsEnabled
    val playerUid = state.playerUid
    val botDifficulty = state.botDifficulty
    val onAnimationsChange = actions.onAnimationsChange
    val onBotDifficultyChange = actions.onBotDifficultyChange
    val onSelectLanguage = actions.onSelectLanguage
    val onMusicSettingsChange = actions.onMusicSettingsChange
    val onSelectAudioTheme = actions.onSelectAudioTheme
    val onSelectBackgroundSong = actions.onSelectBackgroundSong
    val onUnlockBackgroundSong = actions.onUnlockBackgroundSong
    val onOpenTableThemes = actions.onOpenTableThemes
    val onSelectTableTheme = actions.onSelectTableTheme
    val onUnlockTableTheme = actions.onUnlockTableTheme
    val onAudioToggle = actions.onAudioToggle
    val onSave = actions.onSave
    val onResetMatch = actions.onResetMatch
    val onDismiss = actions.onDismiss
    val context = LocalContext.current
    val hostActivity = context as? Activity
    val strings = LocalDakStrings.current
    var sound by remember(soundEnabled) { mutableStateOf(soundEnabled) }
    var vib by remember(vibrationEnabled) { mutableStateOf(vibrationEnabled) }
    var animationsOn by remember(animationsEnabled) { mutableStateOf(animationsEnabled) }
    var selectedBotDifficulty by remember(botDifficulty) { mutableStateOf(botDifficulty) }
    var musicOn by remember(musicEnabled) { mutableStateOf(musicEnabled) }
    var musicVol by remember(musicVolume) { mutableStateOf(musicVolume.coerceIn(0f, 1f)) }
    var selectedLanguage by remember(appLanguage) { mutableStateOf(appLanguage) }
    var selectedAudioTheme by remember(audioTheme) { mutableStateOf(audioTheme) }
    var selectedSong by remember(selectedBackgroundSong) { mutableStateOf(selectedBackgroundSong) }
    var target by remember(matchTargetScore) { mutableIntStateOf(normalizeMatchTargetScore(matchTargetScore)) }
    var teamX by remember(teamXName) { mutableStateOf(teamXName) }
    var teamY by remember(teamYName) { mutableStateOf(teamYName) }
    var resetConfirmationOpen by remember { mutableStateOf(false) }
    var notificationsGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> notificationsGranted = granted }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.92f)
                .widthIn(max = 420.dp)
                .heightIn(max = 330.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(strings.settings, color = DakColors.GoldSoft, fontSize = 15.sp, fontWeight = FontWeight.Black)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clickable(onClick = onDismiss)
                        .semantics { contentDescription = strings.close; role = Role.Button },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Language Toggle (English default / বাংলা)
            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                Text(strings.languageLabel, color = DakColors.MintMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    AppLanguage.entries.forEach { langOption ->
                        val active = selectedLanguage == langOption
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) DakColors.GoldBright else DakColors.BgPanelDeep)
                                .border(
                                    width = if (active) 1.2.dp else 1.dp,
                                    color = if (active) DakColors.GoldSoft else Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .clickable {
                                    selectedLanguage = langOption
                                    onSelectLanguage(langOption)
                                },
                        ) {
                            Text(
                                text = langOption.displayLabel,
                                color = if (active) DakColors.OnGoldText else Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(strings.soundEffects, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Switch(
                    checked = sound,
                    onCheckedChange = { enabled ->
                        sound = enabled
                        onAudioToggle(sound, vib)
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF16A34A)),
                )
            }

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(strings.vibration, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Switch(
                    checked = vib,
                    onCheckedChange = { enabled ->
                        vib = enabled
                        onAudioToggle(sound, vib)
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF16A34A)),
                )
            }

            // Card animations on/off (item 9): persisted immediately,
            // like sound/vibration; off = instant deal/throw/sweep.
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.animationsLabel, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Switch(
                        checked = animationsOn,
                        onCheckedChange = { enabled ->
                            animationsOn = enabled
                            onAnimationsChange(enabled)
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF16A34A)),
                    )
                }
                Text(
                    text = strings.animationsDescription,
                    color = DakColors.MintMuted.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                )
            }

            // Offline bot difficulty Easy/Hard (item 7, default Hard):
            // persisted immediately; applies to the next offline match.
            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                Text(strings.botDifficultyLabel, color = DakColors.MintMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    BotDifficulty.entries.forEach { difficultyOption ->
                        val active = selectedBotDifficulty == difficultyOption
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) DakColors.GoldBright else DakColors.BgPanelDeep)
                                .border(
                                    width = if (active) 1.2.dp else 1.dp,
                                    color = if (active) DakColors.GoldSoft else Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .clickable {
                                    selectedBotDifficulty = difficultyOption
                                    onBotDifficultyChange(difficultyOption)
                                }
                                .semantics {
                                    role = Role.RadioButton
                                    selected = active
                                },
                        ) {
                            Text(
                                text = if (difficultyOption == BotDifficulty.EASY) {
                                    strings.botDifficultyEasy
                                } else {
                                    strings.botDifficultyHard
                                },
                                color = if (active) DakColors.OnGoldText else Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    text = strings.botDifficultyDescription,
                    color = DakColors.MintMuted.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                )
            }

            // Background Music Toggle + Volume Slider
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.backgroundMusic, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Switch(
                        checked = musicOn,
                        onCheckedChange = { enabled ->
                            musicOn = enabled
                            onMusicSettingsChange(musicOn, musicVol)
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF16A34A)),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = strings.musicVolume,
                        color = DakColors.MintMuted.copy(alpha = if (musicOn) 1f else 0.55f),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${strings.num((musicVol * 100f).roundToInt())}%",
                        color = if (musicOn) DakColors.GoldSoft else Color(0xFF94A3B8),
                        style = DakTabularStyle,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Slider(
                    value = musicVol,
                    onValueChange = { newVal ->
                        musicVol = newVal.coerceIn(0f, 1f)
                        onMusicSettingsChange(musicOn, musicVol)
                    },
                    enabled = musicOn,
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = DakColors.GoldBright,
                        activeTrackColor = DakColors.GoldWarm,
                        inactiveTrackColor = DakColors.PanelMid,
                        disabledThumbColor = Color(0xFF64748B),
                        disabledActiveTrackColor = Color(0xFF334155),
                    ),
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.audioThemeLabel, color = DakColors.MintMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (sound) {
                            strings.audioThemeName(selectedAudioTheme)
                        } else {
                            "${strings.audioThemeName(selectedAudioTheme)} • ${strings.mutedTag}"
                        },
                        color = if (sound) DakColors.GoldSoft else Color(0xFF94A3B8),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    AudioTheme.entries.forEach { themeOption ->
                        val active = selectedAudioTheme == themeOption
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) DakColors.GoldBright else DakColors.BgPanelDeep)
                                .border(
                                    width = if (active) 1.2.dp else 1.dp,
                                    color = if (active) DakColors.GoldSoft else Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .clickable {
                                    selectedAudioTheme = themeOption
                                    onSelectAudioTheme(themeOption)
                                }
                                .padding(horizontal = 4.dp),
                        ) {
                            Text(
                                text = strings.audioThemeName(themeOption),
                                color = if (active) DakColors.OnGoldText else Color.White,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    text = strings.audioThemeDescription(selectedAudioTheme),
                    color = DakColors.MintMuted.copy(alpha = if (sound) 0.85f else 0.55f),
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Background Music — pick a song (premium songs unlock for 1 hour per Rewarded Ad, max 2 ads per hour)
            // Expiry tick: re-read the clock every 30s while Settings is open
            // so "Xm left" / expired states stay honest without reopening.
            var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(30_000L)
                    nowMs = System.currentTimeMillis()
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.backgroundMusic, color = DakColors.MintMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = strings.backgroundSongName(selectedSong),
                        color = if (musicOn) DakColors.GoldSoft else Color(0xFF94A3B8),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BackgroundSong.entries.forEach { song ->
                    val songExpMs = timedSongUnlocks[song] ?: 0L
                    val songUnlocked = !song.isPremium || isTimedUnlockActive(songExpMs, nowMs)
                    val songMinutesLeft = if (song.isPremium) minutesLeft(songExpMs, nowMs) else 0
                    val songViews = songAdViews[song] ?: emptyList()
                    val songCanWatchAd = canWatchAd(songViews, nowMs)
                    val songRetryMinutes = adRetryInMinutes(songViews, nowMs)
                    val songLimitReached = song.isPremium && !songUnlocked && !songCanWatchAd
                    val songActive = selectedSong == song && songUnlocked
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (songActive) Color(0xFF1B4D33) else DakColors.BgPanelDeep)
                            .alpha(if (songLimitReached) 0.55f else 1f)
                            .border(
                                width = if (songActive) 1.2.dp else 1.dp,
                                color = if (songActive) DakColors.GoldBright else Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable {
                                if (songUnlocked) {
                                    selectedSong = song
                                    onSelectBackgroundSong(song)
                                } else if (songLimitReached) {
                                    Toast.makeText(
                                        context,
                                        strings.adLimitRetryMinutes(songRetryMinutes),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } else if (rewardedThemeEnabled) {
                                    AdManager.showRewardedAd(
                                        activity = hostActivity,
                                        rewardKey = "song:${song.name}",
                                        onRewardEarned = {
                                            selectedSong = song
                                            onUnlockBackgroundSong(song)
                                            Toast.makeText(
                                                context,
                                                strings.songUnlockedToast(strings.backgroundSongName(song)),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                        onUnavailable = { reason ->
                                            Toast.makeText(context, reason.userMessage(strings), Toast.LENGTH_SHORT).show()
                                        },
                                        onDismissedWithoutReward = {
                                            Toast.makeText(
                                                context,
                                                strings.adClosedNoUnlock,
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                    )
                                } else {
                                    Toast.makeText(
                                        context,
                                        strings.adUnavailable,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = if (songActive) "♪" else "♫",
                            color = if (songActive) DakColors.GoldBright else DakColors.MintMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.backgroundSongName(song),
                                color = if (songActive) DakColors.GoldBright else Color.White,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = strings.backgroundSongDescription(song),
                                color = DakColors.MintMuted,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = when {
                                songActive -> strings.playingLabel
                                selectedSong == song && song.isPremium && !songUnlocked ->
                                    strings.selectedExpiredLabel
                                songUnlocked -> strings.tapToPlayMinutes(songMinutesLeft)
                                songLimitReached -> strings.adLimitRetryMinutes(songRetryMinutes)
                                rewardedThemeEnabled -> strings.watchAdPlain
                                else -> strings.lockedAdsUnavailable
                            },
                            color = if (songUnlocked) DakColors.GoldSoft else DakColors.GoldBright,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                        )
                        // Extension: the 2nd ad inside the per-item hourly
                        // cap adds another hour instead of being wasted.
                        if (song.isPremium && songUnlocked && rewardedThemeEnabled && songCanWatchAd) {
                            Text(
                                text = strings.extendHourChip,
                                color = DakColors.GoldBright,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF422006))
                                    .border(0.8.dp, DakColors.GoldWarm, RoundedCornerShape(6.dp))
                                    .clickable {
                                        AdManager.showRewardedAd(
                                            activity = hostActivity,
                                            rewardKey = "song:${song.name}",
                                            onRewardEarned = {
                                                onUnlockBackgroundSong(song)
                                                Toast.makeText(
                                                    context,
                                                    strings.songExtendedToast(strings.backgroundSongName(song)),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                            onUnavailable = { reason ->
                                                Toast.makeText(
                                                    context,
                                                    reason.userMessage(strings),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                            onDismissedWithoutReward = {
                                                Toast.makeText(
                                                    context,
                                                    strings.adClosedNoExtension,
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                        )
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            Text(strings.matchTargetScore, color = DakColors.MintMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            TargetScoreSelector(
                selectedTarget = target,
                onTargetChanged = { target = it },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = teamX,
                    onValueChange = { teamX = it.take(14) },
                    singleLine = true,
                    label = { Text(strings.yourTeam, fontSize = 10.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DakColors.GoldBright,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = teamY,
                    onValueChange = { teamY = it.take(14) },
                    singleLine = true,
                    label = { Text(strings.opponentTeam, fontSize = 10.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DakColors.GoldBright,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }

            val activeThemeExpMs = unlockedThemeExpiresAtEpochMs[selectedTableTheme] ?: 0L
            val activeThemeMinutesLeft = if (selectedTableTheme.isPremium) {
                minutesLeft(activeThemeExpMs, nowMs)
            } else {
                0
            }
            val themeStatusText = when {
                selectedTableTheme.isPremium && activeThemeMinutesLeft > 0 ->
                    strings.vipActiveRemainingMinutes(activeThemeMinutesLeft)
                selectedTableTheme.isPremium -> strings.selectedExpiredLabel
                rewardedThemeEnabled ->
                    strings.vipUnlockTapPreview
                else ->
                    strings.tapToSwitchFelt
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF072317))
                    .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenTableThemes)
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            ) {
                MiniTableThemeSwatch(theme = selectedTableTheme)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${strings.tableThemeLabel} • ${strings.tableThemeName(selectedTableTheme)}",
                        color = DakColors.GoldSoft,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = themeStatusText,
                        color = DakColors.MintMuted,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = when {
                            selectedTableTheme.isPremium && activeThemeMinutesLeft > 0 -> "VIP • ${strings.num(activeThemeMinutesLeft)}m"
                            else -> "VIP 🎬"
                        },
                        color = DakColors.GoldBright,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = strings.tableThemeLabel,
                        tint = DakColors.GoldSoft,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            PrivacyPolicyLinkRow(onClick = { openPrivacyPolicyUrl(context) })

            AdsDiagnosticsRow()

            PlayerUidRow(playerUid = playerUid)

            FeedbackSection(language = appLanguage)

            // Contextual notification opt-in (audit P1-28): asked only when
            // the player taps here in Settings, never automatically on Home.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsGranted) {
                Button(
                    onClick = {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF1B4D33),
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Enable update notifications",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { resetConfirmationOpen = true },
                    colors = ButtonDefaults.buttonColors(containerColor = DakColors.DangerDeep, contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(strings.resetMatch, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        onSave(sound, vib, target, teamX, teamY)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DakColors.GoldBright, contentColor = DakColors.OnGoldText),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(strings.save, fontSize = 12.sp, fontWeight = FontWeight.Black)
                }
            }

            if (resetConfirmationOpen) {
                ResetConfirmationModal(
                    language = appLanguage,
                    title = if (appLanguage == AppLanguage.BENGALI) {
                        "বর্তমান ম্যাচ রিসেট করবেন?"
                    } else {
                        "Reset current match?"
                    },
                    message = if (appLanguage == AppLanguage.BENGALI) {
                        "এতে বর্তমান ম্যাচের স্কোর ও রাউন্ডের ইতিহাস মুছে যাবে। এটা আর ফেরানো যাবে না।"
                    } else {
                        "This wipes the current match scores and round history. This cannot be undone."
                    },
                    onConfirm = {
                        resetConfirmationOpen = false
                        onResetMatch()
                        onDismiss()
                    },
                    onDismiss = { resetConfirmationOpen = false },
                )
            }
        }
    }
}

