package com.barshon.dak.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import android.Manifest
import android.app.Activity
import android.os.Build
import android.provider.Settings
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.barshon.dak.data.AvatarStorage
import com.barshon.dak.data.BotDifficultyPref
import com.barshon.dak.network.StatsReporter
import com.barshon.dak.engine.AppLanguage
import com.barshon.dak.engine.AudioTheme
import com.barshon.dak.engine.BackgroundSong
import com.barshon.dak.engine.DailyChallengeState
import com.barshon.dak.engine.LeaderboardEntry
import com.barshon.dak.engine.NearbyDiscoveredHost
import com.barshon.dak.engine.PrivateChannel
import com.barshon.dak.engine.PrivateFormat
import com.barshon.dak.engine.PrivateRoomState
import com.barshon.dak.network.OnlineProtocol
import com.barshon.dak.engine.RoundHistoryEntry
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.engine.TeamId
import com.barshon.dak.engine.adRetryInMinutes
import com.barshon.dak.engine.canWatchAd
import com.barshon.dak.engine.isTimedUnlockActive
import com.barshon.dak.engine.minutesLeft
import com.barshon.dak.network.AdManager
import com.barshon.dak.network.userMessage
import com.barshon.dak.network.ConsentManager
import com.barshon.dak.network.NearbyBluetoothManager
import com.barshon.dak.network.RemoteSponsorAd
import com.barshon.dak.network.UpdateManager
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.theme.dakPressScale
import com.barshon.dak.ui.theme.tableThemeFeltColors
import com.barshon.dak.ui.theme.tableThemeRailColors
import com.barshon.dak.ui.theme.tableThemeTrimColor

/**
 * Clean Royal-Blue `SCORE` / Round Summary Modal:
 * - Centered `SCORE` header
 * - Left vertical `TARGET: N` strip
 * - Clean table: `Rnd | Bid | Team X | Team Y` + `TOTAL` row + `Next Round →` CTA
 */
@Composable
fun ScoreboardModal(
    teamNames: Map<TeamId, String>,
    matchTargetScore: Int,
    cumulativePoints: Map<TeamId, Int>,
    roundHistory: List<RoundHistoryEntry>,
    isRoundEndSummary: Boolean,
    isMultiplayer: Boolean = false,
    isHost: Boolean = true,
    roundSummaryDeadlineMs: Long = 0L,
    onNextRound: () -> Unit,
    onDismiss: () -> Unit,
    /** Non-host escape hatch from the round summary (host may never advance). */
    onLeaveMatch: () -> Unit = onDismiss,
) {
    val strings = LocalDakStrings.current
    var remainingSec by remember(roundSummaryDeadlineMs, isRoundEndSummary) { mutableIntStateOf(8) }
    LaunchedEffect(roundSummaryDeadlineMs, isMultiplayer, isRoundEndSummary) {
        if (isRoundEndSummary && isMultiplayer && roundSummaryDeadlineMs > 0L) {
            while (true) {
                val remMs = (roundSummaryDeadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
                remainingSec = ceil(remMs / 1000.0).toInt().coerceAtLeast(0)
                if (remMs <= 0L) break
                delay(250L)
            }
        }
    }

    Dialog(
        onDismissRequest = if (isRoundEndSummary) ({}) else onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .height(if (isRoundEndSummary && isMultiplayer) 372.dp else 304.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(listOf(DakColors.ScoreBlueSurface, DakColors.ScoreBlueDeep))
                )
                .border(2.dp, Color(0xFF60A5FA).copy(alpha = 0.7f), RoundedCornerShape(20.dp)),
        ) {
            Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                // Left Vertical Target Strip
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(36.dp)
                        .fillMaxHeight()
                        .background(Color(0xFF071336)),
                ) {
                    val targetLabel = strings.targetColon(matchTargetScore.coerceIn(15, 500))
                    Text(
                        text = targetLabel,
                        color = DakColors.GoldSoft,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.4.sp,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .requiredWidth(140.dp)
                            .rotate(-90f),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(14.dp),
                ) {
                    // Header
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = strings.scoreboard,
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 2.sp,
                            modifier = Modifier.align(Alignment.Center),
                        )
                        if (!isRoundEndSummary) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .size(44.dp)
                                    .clickable(onClick = onDismiss)
                                    .semantics { contentDescription = strings.close; role = Role.Button },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Table Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(DakColors.ScoreBlueHeader.copy(alpha = 0.65f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        TableCell(strings.roundCol, 0.7f, Color(0xFFDBEAFE), FontWeight.Black, TextAlign.Start)
                        TableCell(strings.bidCol, 0.9f, Color(0xFFDBEAFE), FontWeight.Black, TextAlign.Center)
                        TableCell(teamNames[TeamId.X] ?: strings.teamXName, 1.2f, DakColors.GoldSoft, FontWeight.Black, TextAlign.End)
                        TableCell(teamNames[TeamId.Y] ?: strings.teamYName, 1.2f, Color.White, FontWeight.Black, TextAlign.End)
                    }

                    // Scrollable Rounds
                    if (roundHistory.isEmpty()) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            Text(
                                text = strings.noRoundsYet,
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 12.sp,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            items(roundHistory) { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    TableCell("#${strings.num(entry.roundNumber)}", 0.7f, Color.White.copy(alpha = 0.8f), FontWeight.Bold, TextAlign.Start)
                                    val suitSym = entry.trumpSuit?.symbol ?: ""
                                    TableCell("${strings.num(entry.bid)} $suitSym".trim(), 0.9f, DakColors.GoldSoft, FontWeight.ExtraBold, TextAlign.Center)
                                    TableCell(
                                        text = if (entry.deltaX >= 0) "+${strings.num(entry.deltaX)}" else strings.num(entry.deltaX),
                                        weight = 1.2f,
                                        color = if (entry.deltaX >= 0) DakColors.PositiveGreen else DakColors.NegativeRed,
                                        weightStyle = FontWeight.Black,
                                        align = TextAlign.End,
                                    )
                                    TableCell(
                                        text = if (entry.deltaY >= 0) "+${strings.num(entry.deltaY)}" else strings.num(entry.deltaY),
                                        weight = 1.2f,
                                        color = if (entry.deltaY >= 0) DakColors.PositiveGreen else DakColors.NegativeRed,
                                        weightStyle = FontWeight.Black,
                                        align = TextAlign.End,
                                    )
                                }
                            }
                        }
                    }

                    // TOTAL Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF06153C))
                            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        TableCell(strings.totalLabel, 1.6f, DakColors.GoldSoft, FontWeight.Black, TextAlign.Start)
                        TableCell(strings.num(cumulativePoints[TeamId.X] ?: 0), 1.2f, DakColors.GoldBright, FontWeight.Black, TextAlign.End)
                        TableCell(strings.num(cumulativePoints[TeamId.Y] ?: 0), 1.2f, Color.White, FontWeight.Black, TextAlign.End)
                    }

                    if (isRoundEndSummary) {
                        Spacer(modifier = Modifier.height(8.dp))
                        if (isMultiplayer) {
                            if (roundSummaryDeadlineMs > 0L) {
                                Text(
                                    text = strings.nextRoundIn(remainingSec),
                                    color = DakColors.GoldSoft,
                                    style = DakTabularStyle,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                )
                            }
                            if (isHost) {
                                val nextInteraction = remember { MutableInteractionSource() }
                                Button(
                                    onClick = onNextRound,
                                    interactionSource = nextInteraction,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DakColors.GoldBright,
                                        contentColor = Color(0xFF261403),
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .dakPressScale(nextInteraction)
                                        .height(44.dp),
                                ) {
                                    Text(
                                        text = "${strings.nextRound} →",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Black,
                                    )
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xFF0A1E4D))
                                            .border(1.dp, Color(0xFF60A5FA).copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                                    ) {
                                        Text(
                                            text = strings.waitingForHost,
                                            color = Color(0xFFDBEAFE),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                        )
                                    }
                                    // Non-host leave path: if the host never
                                    // advances (disconnect), the guest is not
                                    // trapped on this summary.
                                    Button(
                                        onClick = onLeaveMatch,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF7F1D1D),
                                            contentColor = Color.White,
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp),
                                    ) {
                                        Text(
                                            text = strings.leave,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        } else {
                            Button(
                                onClick = onNextRound,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DakColors.GoldBright,
                                    contentColor = Color(0xFF261403),
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                            ) {
                                Text(
                                    text = "${strings.nextRound} →",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TableCell(
    text: String,
    weight: Float,
    color: Color,
    weightStyle: FontWeight,
    align: TextAlign,
) {
    Text(
        text = text,
        color = color,
        style = DakTabularStyle,
        fontSize = 11.5.sp,
        fontWeight = weightStyle,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(weight),
    )
}

// Letters of any script (incl. Bengali), combining marks (Bengali vowel
// signs), digits, space, _ and -; ZWJ/ZWNJ for Bengali conjuncts.
private val USERNAME_REGEX = Regex("^[\\p{L}\\p{M}\\p{N} _\\-\\u200C\\u200D]*$")
private const val MAX_USERNAME_LENGTH = 32

@Composable
fun ProfileModal(
    currentName: String,
    currentAvatarIndex: Int,
    localAvatarBase64: String? = null,
    savedScore: Int,
    matchesPlayed: Int = 0,
    matchesWon: Int = 0,
    winRate: Int = 0,
    totalPoints: Int = 0,
    careerRoundsCompleted: Int = 0,
    averageTricksPerRound: Float = 0f,
    favoritePartner: String = "",
    favoritePartnerMatches: Int = 0,
    playerUid: String = "",
    isMandatorySetup: Boolean = false,
    onSave: (String, Int, Bitmap?, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalDakStrings.current
    val scope = rememberCoroutineScope()
    var nameDraft by remember(currentName) {
        mutableStateOf(
            if (currentName.isNotEmpty() && USERNAME_REGEX.matches(currentName)) {
                currentName.take(MAX_USERNAME_LENGTH)
            } else {
                ""
            }
        )
    }
    var avatarDraft by remember(currentAvatarIndex) { mutableIntStateOf(currentAvatarIndex) }
    var rejectedInvalidChars by remember { mutableStateOf(false) }

    // Own avatar: cached instantly, otherwise decoded off-main (the
    // higher-res disk copy below then replaces the thumb if present).
    var customBitmapDraft by remember(localAvatarBase64) {
        mutableStateOf(AvatarStorage.peekCachedAvatarBase64(localAvatarBase64))
    }
    var newPickedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pendingRemoveCustom by remember { mutableStateOf(false) }
    var isProcessingPhoto by remember { mutableStateOf(false) }

    LaunchedEffect(localAvatarBase64) {
        if (customBitmapDraft == null && !localAvatarBase64.isNullOrBlank()) {
            val decoded = withContext(Dispatchers.Default) {
                AvatarStorage.decodeAvatarBase64(localAvatarBase64)
            }
            // Do not overwrite a picked/disk bitmap or resurrect a removed photo.
            if (decoded != null && customBitmapDraft == null &&
                newPickedBitmap == null && !pendingRemoveCustom
            ) {
                customBitmapDraft = decoded
            }
        }
    }

    LaunchedEffect(Unit) {
        val diskBmp = withContext(Dispatchers.IO) { AvatarStorage.loadLocalCustomAvatarBitmap(context) }
        if (diskBmp != null && newPickedBitmap == null && !pendingRemoveCustom) {
            customBitmapDraft = diskBmp
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            isProcessingPhoto = true
            scope.launch {
                val processed = withContext(Dispatchers.IO) {
                    AvatarStorage.processGalleryUriToPreview(context, uri)
                }
                isProcessingPhoto = false
                if (processed != null) {
                    newPickedBitmap = processed.first
                    customBitmapDraft = processed.first
                    pendingRemoveCustom = false
                }
            }
        }
    }

    // Smooth tactile entrance animation (especially noticeable during first-time onboarding)
    val enterAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enterAnim.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
    }

    val trimmedName = nameDraft.trim()
    val isSaveEnabled = trimmedName.isNotEmpty() &&
        !trimmedName.equals("You", ignoreCase = true) &&
        nameDraft.length <= MAX_USERNAME_LENGTH &&
        USERNAME_REGEX.matches(nameDraft)
    val hasCustomPhotoActive = customBitmapDraft != null && !pendingRemoveCustom
    val avatarPickerInteraction = remember { MutableInteractionSource() }
    val removePhotoInteraction = remember { MutableInteractionSource() }
    val saveInteraction = remember { MutableInteractionSource() }
    val cancelInteraction = remember { MutableInteractionSource() }

    Dialog(
        onDismissRequest = if (isMandatorySetup) ({}) else onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = !isMandatorySetup,
            dismissOnClickOutside = !isMandatorySetup,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.92f)
                .widthIn(max = 396.dp)
                .heightIn(max = 348.dp)
                .graphicsLayer {
                    val p = enterAnim.value
                    alpha = p.coerceIn(0f, 1f)
                    translationY = (1f - p) * 28.dp.toPx()
                    val s = 0.93f + 0.07f * p
                    scaleX = s
                    scaleY = s
                }
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.72f), RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (isMandatorySetup) strings.welcomeDak else strings.playerProfile,
                    color = DakColors.GoldSoft,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = if (isMandatorySetup) {
                        strings.chooseNamePhoto
                    } else if (totalPoints != 0) {
                        strings.lifetimePts(totalPoints)
                    } else {
                        strings.scorePts(savedScore)
                    },
                    color = Color(0xFF9ED0B6),
                    style = DakTabularStyle,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (!isMandatorySetup) {
                val formattedAvgTricks = remember(averageTricksPerRound, careerRoundsCompleted) {
                    if (careerRoundsCompleted <= 0) "0.0"
                    else java.lang.String.format(java.util.Locale.US, "%.1f", averageTricksPerRound)
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF051810))
                        .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                        .padding(10.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = strings.careerStats,
                            color = DakColors.GoldBright,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.4.sp,
                        )
                        Text(
                            text = strings.matchesRounds(matchesPlayed, careerRoundsCompleted),
                            color = Color(0xFF9ED0B6),
                            style = DakTabularStyle,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        ProfileStatBox(
                            label = strings.winRateLabel,
                            value = "${strings.num(winRate)}%",
                            subLabel = strings.wonOf(matchesWon, matchesPlayed),
                            valueColor = DakColors.GoldBright,
                            modifier = Modifier.weight(1f),
                        )
                        ProfileStatBox(
                            label = strings.avgTricksLabel,
                            value = formattedAvgTricks,
                            subLabel = strings.outOf13Tricks,
                            valueColor = DakColors.PositiveGreen,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Favorite Team Partner Row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF082418))
                            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.favoritePartnerLabel,
                                color = Color(0xFF9ED0B6),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                maxLines = 1,
                            )
                            Text(
                                text = favoritePartner.ifBlank { strings.noneYet },
                                color = Color(0xFFFFF6DC),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0E3524))
                                .border(0.8.dp, DakColors.GoldWarm.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (favoritePartnerMatches > 0) {
                                    strings.matchCount(favoritePartnerMatches)
                                } else {
                                    strings.noHistory
                                },
                                color = DakColors.GoldSoft,
                                style = DakTabularStyle,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (!isMandatorySetup) {
                PlayerUidRow(playerUid = playerUid)
            }

            // Custom Photo Hero Avatar (tap to pick from Gallery) + Remove Photo button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF061B12))
                    .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .dakPressScale(avatarPickerInteraction, pressedScale = 0.96f)
                        .clickable(
                            interactionSource = avatarPickerInteraction,
                            indication = null,
                        ) {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                ) {
                    AvatarPortrait(
                        seat = SeatId.SOUTH,
                        avatarIndex = avatarDraft,
                        customBitmap = if (hasCustomPhotoActive) customBitmapDraft else null,
                        isActiveTurn = true,
                        size = 54.dp,
                    )
                    // Golden Camera Badge at bottom-right
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(DakColors.GoldBright)
                            .border(1.5.dp, Color(0xFF061B12), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = strings.uploadPhoto,
                            tint = Color(0xFF261403),
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = if (isProcessingPhoto) strings.processingPhoto else if (hasCustomPhotoActive) strings.customPhotoActive else strings.profilePhoto,
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = strings.tapAvatarGallery,
                        color = Color(0xFF9ED0B6),
                        fontSize = 10.sp,
                    )
                    if (hasCustomPhotoActive) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .dakPressScale(removePhotoInteraction, pressedScale = 0.96f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF450A0A))
                                .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .clickable(
                                    interactionSource = removePhotoInteraction,
                                    indication = null,
                                ) {
                                    pendingRemoveCustom = true
                                    newPickedBitmap = null
                                    customBitmapDraft = null
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = strings.removePhoto,
                                tint = Color(0xFFFCA5A5),
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = strings.removePhoto,
                                color = Color(0xFFFCA5A5),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            // Preset avatar quick choices
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth(),
            ) {
                for (i in 0..5) {
                    val isPresetSelected = !hasCustomPhotoActive && avatarDraft == i
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .border(
                                width = if (isPresetSelected) 2.dp else 0.dp,
                                color = if (isPresetSelected) DakColors.GoldBright else Color.Transparent,
                                shape = CircleShape,
                            )
                            .clickable {
                                avatarDraft = i
                                if (hasCustomPhotoActive) {
                                    pendingRemoveCustom = true
                                    newPickedBitmap = null
                                    customBitmapDraft = null
                                }
                            }
                            .semantics(mergeDescendants = true) {
                                contentDescription = "${strings.profilePhoto} ${strings.num(i + 1)}"
                                role = Role.Button
                                selected = isPresetSelected
                            }
                            .padding(6.dp),
                    ) {
                        AvatarPortrait(seat = SeatId.SOUTH, avatarIndex = i, size = 32.dp)
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { incoming ->
                        if (incoming.length <= MAX_USERNAME_LENGTH && USERNAME_REGEX.matches(incoming)) {
                            nameDraft = incoming
                            rejectedInvalidChars = false
                        } else if (!USERNAME_REGEX.matches(incoming)) {
                            rejectedInvalidChars = true
                        }
                    },
                    singleLine = true,
                    label = { Text(strings.displayNameLabel, fontSize = 11.sp) },
                    placeholder = { Text(strings.enterNameHint, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp) },
                    isError = rejectedInvalidChars,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DakColors.GoldBright,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        errorBorderColor = Color(0xFFEF4444),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                ) {
                    Text(
                        text = if (rejectedInvalidChars) {
                            strings.nameCharsHint
                        } else if (trimmedName.equals("You", ignoreCase = true)) {
                            strings.reservedYouHint
                        } else if (isMandatorySetup && trimmedName.isEmpty()) {
                            strings.requiredNameHint
                        } else {
                            ""
                        },
                        color = if (rejectedInvalidChars) Color(0xFFFCA5A5) else Color(0xFF9ED0B6),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${strings.num(nameDraft.length)}/${strings.num(MAX_USERNAME_LENGTH)}",
                        color = if (nameDraft.length >= MAX_USERNAME_LENGTH) DakColors.GoldBright else Color(0xFF9ED0B6),
                        style = DakTabularStyle,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (!isMandatorySetup) {
                    Button(
                        onClick = onDismiss,
                        interactionSource = cancelInteraction,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF153426), contentColor = Color.White),
                        modifier = Modifier.weight(1f).dakPressScale(cancelInteraction, pressedScale = 0.96f),
                    ) {
                        Text(strings.cancel, fontWeight = FontWeight.Bold)
                    }
                }
                Button(
                    onClick = {
                        if (isSaveEnabled) {
                            onSave(trimmedName, avatarDraft, newPickedBitmap, pendingRemoveCustom)
                            if (!isMandatorySetup) onDismiss()
                        }
                    },
                    enabled = isSaveEnabled,
                    interactionSource = saveInteraction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DakColors.GoldBright,
                        contentColor = Color(0xFF261403),
                        disabledContainerColor = Color(0xFF1A3A2A),
                        disabledContentColor = Color(0xFF6B8E7B),
                    ),
                    modifier = Modifier.weight(1f).dakPressScale(saveInteraction, enabled = isSaveEnabled, pressedScale = 0.96f),
                ) {
                    Text(if (isMandatorySetup) strings.enterTable else strings.save, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
private fun ProfileStatBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    valueColor: Color = Color.White,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF082418))
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.32f), RoundedCornerShape(10.dp))
            .padding(vertical = 6.dp, horizontal = 6.dp),
    ) {
        Text(
            text = value,
            color = valueColor,
            style = DakTabularStyle,
            fontSize = 14.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
        )
        Text(
            text = label.uppercase(),
            color = Color(0xFF9ED0B6),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp,
            maxLines = 1,
        )
        if (!subLabel.isNullOrBlank()) {
            Text(
                text = subLabel,
                color = Color(0xFFC7E0D2).copy(alpha = 0.8f),
                style = DakTabularStyle,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val PRIVACY_POLICY_URL = "https://barshon.me/dak-privacy.html"

private fun openPrivacyPolicyUrl(context: Context) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

@Composable
private fun PrivacyPolicyLinkRow(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .dakPressScale(interaction)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF061B12))
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = LocalDakStrings.current.privacyPolicyLabel,
                tint = DakColors.GoldSoft,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = LocalDakStrings.current.privacyPolicyLabel,
                color = Color(0xFFE5F2EB),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Icon(
            imageVector = Icons.Rounded.OpenInNew,
            contentDescription = LocalDakStrings.current.privacyPolicyLabel,
            tint = Color(0xFF9FB8AA),
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
private fun PrivacyAdSettingsRow(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .dakPressScale(interaction)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF061B12))
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = LocalDakStrings.current.privacyAdSettingsLabel,
                tint = DakColors.GoldBright,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = LocalDakStrings.current.privacyAdSettingsLabel,
                color = Color(0xFFE5F2EB),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Icon(
            imageVector = Icons.Rounded.OpenInNew,
            contentDescription = LocalDakStrings.current.privacyAdSettingsLabel,
            tint = Color(0xFF9FB8AA),
            modifier = Modifier.size(15.dp),
        )
    }
}

/**
 * Player UID row (v46): stable local player ID (dak_…) with copy.
 * Shown in Profile and Settings so it can be shared for support /
 * friend lookup. Copy only — never editable.
 */
@Composable
private fun PlayerUidRow(playerUid: String) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF061B12))
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Player UID",
                color = Color(0xFF9FB8AA),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
            )
            Text(
                text = playerUid.ifBlank { "—" },
                color = Color(0xFFE5F2EB),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (playerUid.isNotBlank()) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = "Copy Player UID",
                tint = DakColors.GoldSoft,
                modifier = Modifier
                    .size(18.dp)
                    .clickable {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Player UID", playerUid))
                        Toast.makeText(context, "UID copied", Toast.LENGTH_SHORT).show()
                    },
            )
        }
    }
}

/**
 * Ads diagnostics (v46): last AdMob load error code/message per
 * placement, so a no-fill/limited-serving failure can be reported
 * exactly instead of "ads don't show". Read-only, no identifiers.
 */
@Composable
private fun AdsDiagnosticsRow() {
    val errors by AdManager.lastAdLoadErrors.collectAsStateWithLifecycle()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF061B12))
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(
            text = "Ads status",
            color = Color(0xFFE5F2EB),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = if (errors.isEmpty()) {
                "No ad load error yet"
            } else {
                errors.values.joinToString("\n") {
                    "${it.placement.label}: code ${it.code} — ${it.message}"
                }
            },
            color = Color(0xFF9FB8AA),
            fontSize = 10.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * User report / feedback entry (Settings). Category + message, with an
 * optional contact left blank by default — nothing identifying is
 * attached automatically. Sends go to RTDB /feedback via
 * [StatsReporter.submitFeedback] (locally rate-limited, size-capped);
 * Barshon reads them in Dak Admin.
 */
@Composable
private fun FeedbackSection(language: AppLanguage) {
    val context = LocalContext.current
    val bn = language == AppLanguage.BENGALI
    var category by remember { mutableStateOf("bug") }
    var message by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val categories = listOf(
        "bug" to if (bn) "সমস্যা" else "Bug",
        "suggestion" to if (bn) "পরামর্শ" else "Suggestion",
        "other" to if (bn) "অন্যান্য" else "Other",
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            text = if (bn) "মতামত / সমস্যা জানাও" else "Send feedback / report a problem",
            color = Color(0xFFA8CCB9),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            categories.forEach { (value, label) ->
                val active = category == value
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) DakColors.GoldBright else Color(0xFF051B11))
                        .border(
                            width = if (active) 1.2.dp else 1.dp,
                            color = if (active) DakColors.GoldSoft else Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickable { category = value },
                ) {
                    Text(
                        text = label,
                        color = if (active) Color(0xFF261403) else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                }
            }
        }
        OutlinedTextField(
            value = message,
            onValueChange = { message = it.take(StatsReporter.MAX_FEEDBACK_CHARS) },
            label = {
                Text(
                    if (bn) "তোমার কথা লেখো" else "Your message",
                    fontSize = 10.sp,
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = DakColors.GoldBright,
                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
            ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        )
        OutlinedTextField(
            value = contact,
            onValueChange = { contact = it.take(StatsReporter.MAX_CONTACT_CHARS) },
            singleLine = true,
            label = {
                Text(
                    if (bn) "যোগাযোগ (ঐচ্ছিক)" else "Contact (optional)",
                    fontSize = 10.sp,
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = DakColors.GoldBright,
                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = !sending && message.trim().length >= 3,
            onClick = {
                sending = true
                status = null
                StatsReporter.submitFeedback(context, category, message, contact) { result ->
                    sending = false
                    status = when (result) {
                        StatsReporter.FeedbackResult.Sent -> {
                            message = ""
                            contact = ""
                            if (bn) "পাঠানো হয়েছে, ধন্যবাদ! ✓" else "Sent — thank you! ✓"
                        }
                        StatsReporter.FeedbackResult.RateLimited ->
                            if (bn) "একটু পরে আবার চেষ্টা করো (দিনে সর্বোচ্চ ৩টা)।"
                            else "Please try again later (max 3 per day)."
                        StatsReporter.FeedbackResult.Failed ->
                            if (bn) "পাঠানো যায়নি — internet দেখে আবার চেষ্টা করো।"
                            else "Could not send — check your connection and retry."
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF1B4D33),
                contentColor = Color.White,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = when {
                    sending -> if (bn) "পাঠাচ্ছি…" else "Sending…"
                    bn -> "পাঠাও"
                    else -> "Send feedback"
                },
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        status?.let {
            Text(text = it, color = DakColors.GoldSoft, fontSize = 11.sp)
        }
    }
}

@Composable
fun SettingsModal(
    soundEnabled: Boolean,
    vibrationEnabled: Boolean,
    musicEnabled: Boolean = true,
    musicVolume: Float = 0.40f,
    appLanguage: AppLanguage = AppLanguage.ENGLISH,
    audioTheme: AudioTheme = AudioTheme.CLASSIC_CASINO,
    matchTargetScore: Int,
    teamXName: String,
    teamYName: String,
    selectedTableTheme: TableTheme = TableTheme.LIQUID_GLASS,
    unlockedThemeExpiresAtEpochMs: Map<TableTheme, Long> = emptyMap(),
    themeAdViews: Map<TableTheme, List<Long>> = emptyMap(),
    selectedBackgroundSong: BackgroundSong = BackgroundSong.CLASSIC_LOUNGE,
    timedSongUnlocks: Map<BackgroundSong, Long> = emptyMap(),
    songAdViews: Map<BackgroundSong, List<Long>> = emptyMap(),
    rewardedThemeEnabled: Boolean = false,
    adConsentEnabled: Boolean = false,
    animationsEnabled: Boolean = true,
    playerUid: String = "",
    botDifficulty: BotDifficultyPref = BotDifficultyPref.HARD,
    onAnimationsChange: (Boolean) -> Unit = {},
    onBotDifficultyChange: (BotDifficultyPref) -> Unit = {},
    onSelectLanguage: (AppLanguage) -> Unit = {},
    onMusicSettingsChange: (Boolean, Float) -> Unit = { _, _ -> },
    onSelectAudioTheme: (AudioTheme) -> Unit = {},
    onSelectBackgroundSong: (BackgroundSong) -> Unit = {},
    onUnlockBackgroundSong: (BackgroundSong) -> Unit = {},
    onOpenTableThemes: () -> Unit = {},
    onSelectTableTheme: (TableTheme) -> Unit = {},
    onUnlockTableTheme: (TableTheme) -> Unit = {},
    onAudioToggle: (Boolean, Boolean) -> Unit = { _, _ -> },
    onSave: (Boolean, Boolean, Int, String, String) -> Unit,
    onResetMatch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val hostActivity = context as? Activity
    val strings = LocalDakStrings.current
    val privacyOptionsRequired by ConsentManager.isPrivacyOptionsRequiredState.collectAsStateWithLifecycle()
    var sound by remember(soundEnabled) { mutableStateOf(soundEnabled) }
    var vib by remember(vibrationEnabled) { mutableStateOf(vibrationEnabled) }
    var animationsOn by remember(animationsEnabled) { mutableStateOf(animationsEnabled) }
    var selectedBotDifficulty by remember(botDifficulty) { mutableStateOf(botDifficulty) }
    // Refresh the UMP privacy-options requirement off-composition: the
    // getter writes a StateFlow, so calling it during composition (the
    // old row condition did) is a side effect in composition.
    LaunchedEffect(Unit) {
        ConsentManager.isPrivacyOptionsRequired(context)
    }
    var musicOn by remember(musicEnabled) { mutableStateOf(musicEnabled) }
    var musicVol by remember(musicVolume) { mutableStateOf(musicVolume.coerceIn(0f, 1f)) }
    var selectedLanguage by remember(appLanguage) { mutableStateOf(appLanguage) }
    var selectedAudioTheme by remember(audioTheme) { mutableStateOf(audioTheme) }
    var selectedSong by remember(selectedBackgroundSong) { mutableStateOf(selectedBackgroundSong) }
    var target by remember(matchTargetScore) { mutableIntStateOf(normalizeTargetScore(matchTargetScore)) }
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
                Text(strings.languageLabel, color = Color(0xFFA8CCB9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    AppLanguage.entries.forEach { langOption ->
                        val active = selectedLanguage == langOption
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) DakColors.GoldBright else Color(0xFF051B11))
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
                                color = if (active) Color(0xFF261403) else Color.White,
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
                    color = Color(0xFFA8CCB9).copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                )
            }

            // Offline bot difficulty Easy/Hard (item 7, default Hard):
            // persisted immediately; applies to the next offline match.
            Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                Text(strings.botDifficultyLabel, color = Color(0xFFA8CCB9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    BotDifficultyPref.entries.forEach { difficultyOption ->
                        val active = selectedBotDifficulty == difficultyOption
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) DakColors.GoldBright else Color(0xFF051B11))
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
                                text = if (difficultyOption == BotDifficultyPref.EASY) {
                                    strings.botDifficultyEasy
                                } else {
                                    strings.botDifficultyHard
                                },
                                color = if (active) Color(0xFF261403) else Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    text = strings.botDifficultyDescription,
                    color = Color(0xFFA8CCB9).copy(alpha = 0.85f),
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
                        color = Color(0xFFA8CCB9).copy(alpha = if (musicOn) 1f else 0.55f),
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
                        inactiveTrackColor = Color(0xFF153426),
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
                    Text(strings.audioThemeLabel, color = Color(0xFFA8CCB9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                                .background(if (active) DakColors.GoldBright else Color(0xFF051B11))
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
                                color = if (active) Color(0xFF261403) else Color.White,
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
                    color = Color(0xFFA8CCB9).copy(alpha = if (sound) 0.85f else 0.55f),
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
                    Text(strings.backgroundMusic, color = Color(0xFFA8CCB9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                            .background(if (songActive) Color(0xFF1B4D33) else Color(0xFF051B11))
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
                            color = if (songActive) DakColors.GoldBright else Color(0xFFA8CCB9),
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
                                color = Color(0xFFA8CCB9),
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

            Text(strings.matchTargetScore, color = Color(0xFFA8CCB9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                        color = Color(0xFFA8CCB9),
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

            // Visible whenever UMP says privacy options are required,
            // even while ads are remotely off, so consent gathered
            // earlier remains changeable. (adConsentEnabled no longer
            // gates this row.)
            if (privacyOptionsRequired) {
                PrivacyAdSettingsRow(
                    onClick = {
                        if (hostActivity != null) {
                            ConsentManager.showPrivacyOptionsForm(hostActivity)
                        }
                    }
                )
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
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F1D1D), contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(strings.resetMatch, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        onSave(sound, vib, target, teamX, teamY)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DakColors.GoldBright, contentColor = Color(0xFF261403)),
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

@Composable
fun TableThemeModal(
    selectedTableTheme: TableTheme,
    unlockedThemeExpiresAtEpochMs: Map<TableTheme, Long> = emptyMap(),
    themeAdViews: Map<TableTheme, List<Long>> = emptyMap(),
    rewardedThemeEnabled: Boolean = false,
    onSelectTableTheme: (TableTheme) -> Unit,
    onUnlockTableTheme: (TableTheme) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalDakStrings.current
    val hostActivity = context as? Activity
    var previewTableTheme by remember(selectedTableTheme) { mutableStateOf(selectedTableTheme) }
    // Expiry tick while the picker is open (30s): minutes-left counts down
    // and a theme expiring under the picker flips to its expired state.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val previewExpMs = unlockedThemeExpiresAtEpochMs[previewTableTheme] ?: 0L
    val isPreviewUnlocked = !previewTableTheme.isPremium || isTimedUnlockActive(previewExpMs, nowMs)
    val isPreviewActive = selectedTableTheme == previewTableTheme && isPreviewUnlocked
    val previewMinutesLeft = if (previewTableTheme.isPremium) minutesLeft(previewExpMs, nowMs) else 0
    val previewViews = themeAdViews[previewTableTheme] ?: emptyList()
    val previewCanWatchAd = canWatchAd(previewViews, nowMs)
    val previewRetryMinutes = adRetryInMinutes(previewViews, nowMs)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .heightIn(max = 336.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.78f), RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = strings.tableThemesPlain,
                        color = DakColors.GoldBright,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Text(
                        text = if (rewardedThemeEnabled) strings.themeHintAds else strings.themeHintNoAds,
                        color = Color(0xFFA8CCB9),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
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

            TableThemeLivePreviewCard(
                theme = previewTableTheme,
                isUnlocked = isPreviewUnlocked,
                isActive = isPreviewActive,
                minutesLeftValue = previewMinutesLeft,
                rewardedThemeEnabled = rewardedThemeEnabled,
                canWatchAd = previewCanWatchAd,
                retryMinutes = previewRetryMinutes,
                onApplyUnlocked = {
                    onSelectTableTheme(previewTableTheme)
                },
                onWatchAdToUnlock = {
                    AdManager.showRewardedAd(
                        activity = hostActivity,
                        rewardKey = "theme:${previewTableTheme.name}",
                        onRewardEarned = {
                            onUnlockTableTheme(previewTableTheme)
                            Toast.makeText(
                                context,
                                strings.themeUnlockedToast(strings.tableThemeName(previewTableTheme)),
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
                },
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                TableTheme.entries.chunked(2).forEach { rowThemes ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        rowThemes.forEach { theme ->
                            val expMs = unlockedThemeExpiresAtEpochMs[theme] ?: 0L
                            val isUnlocked = !theme.isPremium || isTimedUnlockActive(expMs, nowMs)
                            val isSelected = selectedTableTheme == theme && isUnlocked
                            val isPreviewing = previewTableTheme == theme
                            val minutesLeftValue = if (theme.isPremium) minutesLeft(expMs, nowMs) else 0
                            val themeViews = themeAdViews[theme] ?: emptyList()
                            val themeCanWatchAd = canWatchAd(themeViews, nowMs)
                            val themeRetryMinutes = adRetryInMinutes(themeViews, nowMs)
                            val themeLimitReached = theme.isPremium && !isUnlocked && !themeCanWatchAd
                            val freeTag = if (theme == TableTheme.LIQUID_GLASS) {
                                strings.defaultThemeLabel
                            } else {
                                strings.freeThemeLabel
                            }
                            val statusSub = when {
                                !theme.isPremium -> when {
                                    isSelected -> "${strings.activePlain} • $freeTag"
                                    isPreviewing -> "${strings.previewingPlain} • $freeTag"
                                    else -> freeTag
                                }
                                selectedTableTheme == theme && !isUnlocked ->
                                    strings.selectedExpiredLabel
                                isUnlocked -> if (isSelected) {
                                    "${strings.activePlain} • ${strings.minutesLeftLabel(minutesLeftValue)}"
                                } else {
                                    "${strings.unlockedPlain} • ${strings.minutesLeftLabel(minutesLeftValue)}"
                                }
                                themeLimitReached -> strings.adLimitRetryMinutes(themeRetryMinutes)
                                isPreviewing && rewardedThemeEnabled -> strings.previewingTapAd
                                rewardedThemeEnabled -> strings.tapPreviewAd
                                else -> strings.tapPreviewLocked
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            isPreviewing -> Color(0xFF123C29)
                                            isSelected -> Color(0xFF0E3524)
                                            else -> Color(0xFF051B11)
                                        }
                                    )
                                    .alpha(if (themeLimitReached) 0.55f else 1f)
                                    .border(
                                        width = if (isPreviewing || isSelected) 1.5.dp else 1.dp,
                                        color = when {
                                            isPreviewing -> DakColors.GoldBright
                                            isSelected -> DakColors.GoldWarm
                                            else -> Color.White.copy(alpha = 0.16f)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .semantics(mergeDescendants = true) {
                                        contentDescription =
                                            "${strings.tableThemeName(theme)}, $statusSub"
                                        role = Role.Button
                                        selected = isSelected || isPreviewing
                                    }
                                    .clickable {
                                        if (previewTableTheme != theme) {
                                            previewTableTheme = theme
                                            if (isUnlocked) {
                                                onSelectTableTheme(theme)
                                            }
                                        } else if (isUnlocked) {
                                            onSelectTableTheme(theme)
                                        } else if (themeLimitReached) {
                                            Toast.makeText(
                                                context,
                                                strings.adLimitRetryMinutes(themeRetryMinutes),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        } else if (rewardedThemeEnabled) {
                                            AdManager.showRewardedAd(
                                                activity = hostActivity,
                                                rewardKey = "theme:${theme.name}",
                                                onRewardEarned = {
                                                    onUnlockTableTheme(theme)
                                                    Toast.makeText(
                                                        context,
                                                        strings.themeUnlockedToast(strings.tableThemeName(theme)),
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
                                        }
                                    }
                                    .padding(horizontal = 9.dp, vertical = 10.dp),
                            ) {
                                MiniTableThemeSwatch(theme = theme)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = strings.tableThemeName(theme),
                                        color = if (isPreviewing || isSelected) DakColors.GoldBright else Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = statusSub,
                                        color = if (isUnlocked) Color(0xFFA8CCB9) else DakColors.GoldSoft,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MiniTableThemeSwatch(
    theme: TableTheme,
    modifier: Modifier = Modifier,
) {
    val feltColors = remember(theme) { tableThemeFeltColors(theme) }
    val railColors = remember(theme) { tableThemeRailColors(theme) }
    val trimColor = remember(theme) { tableThemeTrimColor(theme) }
    Canvas(
        modifier = modifier
            .size(width = 24.dp, height = 18.dp)
            .clip(RoundedCornerShape(9.dp)),
    ) {
        val r = size.height * 0.48f
        drawRoundRect(
            brush = Brush.verticalGradient(railColors),
            cornerRadius = CornerRadius(r, r),
        )
        val pad = 2.dp.toPx()
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = feltColors,
                center = Offset(size.width / 2f, size.height / 2f),
                radius = size.width * 0.65f,
            ),
            topLeft = Offset(pad, pad),
            size = Size(size.width - pad * 2, size.height - pad * 2),
            cornerRadius = CornerRadius(r - pad, r - pad),
        )
        drawRoundRect(
            color = trimColor.copy(alpha = 0.75f),
            topLeft = Offset(pad, pad),
            size = Size(size.width - pad * 2, size.height - pad * 2),
            cornerRadius = CornerRadius(r - pad, r - pad),
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}

@Composable
private fun TableThemeLivePreviewCard(
    theme: TableTheme,
    isUnlocked: Boolean,
    isActive: Boolean,
    minutesLeftValue: Int,
    rewardedThemeEnabled: Boolean,
    canWatchAd: Boolean = true,
    retryMinutes: Int = 0,
    onApplyUnlocked: () -> Unit,
    onWatchAdToUnlock: () -> Unit,
) {
    val feltColors = remember(theme) { tableThemeFeltColors(theme) }
    val railColors = remember(theme) { tableThemeRailColors(theme) }
    val trimColor = remember(theme) { tableThemeTrimColor(theme) }
    val ctaInteraction = remember { MutableInteractionSource() }
    val strings = LocalDakStrings.current

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF061B12))
            .border(
                width = 1.2.dp,
                color = if (isActive) DakColors.GoldBright else trimColor.copy(alpha = 0.55f),
                shape = RoundedCornerShape(14.dp),
            )
            .padding(10.dp),
    ) {
        // Miniature Live Table Canvas (Mahogany rail + themed radial felt + gold pinstripe + cards)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(136.dp)
                .height(82.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(82.dp)) {
                val outerRadius = size.height * 0.36f
                // Drop shadow
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.5f),
                    topLeft = Offset(0f, 3.dp.toPx()),
                    size = size,
                    cornerRadius = CornerRadius(outerRadius, outerRadius),
                )
                // Sculpted theme rail (gold / platinum / mahogany per theme)
                drawRoundRect(
                    brush = Brush.verticalGradient(railColors),
                    cornerRadius = CornerRadius(outerRadius, outerRadius),
                )
                // Outer gold trim
                drawRoundRect(
                    color = trimColor.copy(alpha = 0.6f),
                    cornerRadius = CornerRadius(outerRadius, outerRadius),
                    style = Stroke(width = 1.2.dp.toPx()),
                )

                // Layered radial felt matching GameTableScreen
                val rimPad = 5.dp.toPx()
                val innerSize = Size(size.width - rimPad * 2, size.height - rimPad * 2)
                val innerRadius = innerSize.height * 0.34f
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = feltColors,
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = size.width * 0.56f,
                    ),
                    topLeft = Offset(rimPad, rimPad),
                    size = innerSize,
                    cornerRadius = CornerRadius(innerRadius, innerRadius),
                )

                // Inner golden pinstripe stitch line
                val stitchPad = rimPad + 3.dp.toPx()
                drawRoundRect(
                    color = trimColor.copy(alpha = 0.45f),
                    topLeft = Offset(stitchPad, stitchPad),
                    size = Size(size.width - stitchPad * 2, size.height - stitchPad * 2),
                    cornerRadius = CornerRadius(innerRadius - 2.dp.toPx(), innerRadius - 2.dp.toPx()),
                    style = Stroke(width = 0.9.dp.toPx()),
                )

                // Miniature Top-Left Hidden Trump Card slot
                val trumpW = 11.dp.toPx()
                val trumpH = 15.dp.toPx()
                val trumpTopLeft = Offset(stitchPad + 10.dp.toPx(), stitchPad + 4.dp.toPx())
                drawRoundRect(
                    color = Color(0xFF7F1D1D),
                    topLeft = trumpTopLeft,
                    size = Size(trumpW, trumpH),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                )
                drawRoundRect(
                    color = DakColors.GoldBright,
                    topLeft = trumpTopLeft,
                    size = Size(trumpW, trumpH),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    style = Stroke(width = 0.8.dp.toPx()),
                )

                // 4 Miniature Center Trick Cards to showcase card contrast on the felt
                val cardW = 12.dp.toPx()
                val cardH = 17.dp.toPx()
                val cx = size.width / 2f
                val cy = size.height / 2f
                val cardOffsets = listOf(
                    Offset(cx - cardW / 2f, cy - cardH - 1.dp.toPx()) to Color(0xFF1E293B),
                    Offset(cx + 2.dp.toPx(), cy - cardH / 2f) to Color(0xFFB91C1C),
                    Offset(cx - cardW - 2.dp.toPx(), cy - cardH / 2f) to Color(0xFFB91C1C),
                    Offset(cx - cardW / 2f, cy + 1.dp.toPx()) to Color(0xFF1E293B),
                )
                cardOffsets.forEach { (pos, pipColor) ->
                    drawRoundRect(
                        color = Color(0xFFFFFDF7),
                        topLeft = pos,
                        size = Size(cardW, cardH),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    )
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.25f),
                        topLeft = pos,
                        size = Size(cardW, cardH),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        style = Stroke(width = 0.6.dp.toPx()),
                    )
                    drawCircle(
                        color = pipColor,
                        radius = 2.2.dp.toPx(),
                        center = Offset(pos.x + cardW / 2f, pos.y + cardH / 2f),
                    )
                }
            }

            // Corner status pill over the miniature table
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(
                        width = 0.8.dp,
                        color = if (isUnlocked) DakColors.PositiveGreen.copy(alpha = 0.8f) else DakColors.GoldBright.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = when {
                        isActive -> strings.activePlain.uppercase()
                        isUnlocked -> strings.unlockedPlain.uppercase()
                        else -> strings.previewingPlain.uppercase()
                    },
                    color = if (isUnlocked) Color(0xFF86EFAC) else DakColors.GoldBright,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }

        // Right-side Theme Details + Unlock / Apply Action Button
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = strings.tableThemeName(theme),
                    color = DakColors.GoldBright,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (theme.isPremium) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xFF422006))
                            .border(0.8.dp, DakColors.GoldWarm, RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "VIP",
                            color = DakColors.GoldBright,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
            }

            Text(
                text = strings.themeAestheticNote(theme),
                color = Color(0xFFC7E0D2),
                fontSize = 9.5.sp,
                lineHeight = 12.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(1.dp))

            when {
                isActive -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(27.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0E3524))
                            .border(1.dp, DakColors.PositiveGreen.copy(alpha = 0.7f), RoundedCornerShape(8.dp)),
                    ) {
                        Text(
                            text = when {
                                theme.isPremium && minutesLeftValue > 0 ->
                                    strings.activeThemeRemainingMinutes(minutesLeftValue)
                                else -> strings.activeThemeOnTable
                            },
                            color = Color(0xFF86EFAC),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
                isUnlocked -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .dakPressScale(ctaInteraction)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DakColors.GoldBright)
                            .clickable(
                                interactionSource = ctaInteraction,
                                indication = null,
                                onClick = onApplyUnlocked,
                            ),
                    ) {
                        Text(
                            text = if (theme.isPremium && minutesLeftValue > 0) {
                                strings.applyThemeMinutes(minutesLeftValue)
                            } else {
                                strings.applyTheme
                            },
                            color = Color(0xFF261403),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
                rewardedThemeEnabled && canWatchAd -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .dakPressScale(ctaInteraction)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF92400E), Color(0xFFD97706))
                                )
                            )
                            .border(1.dp, DakColors.GoldBright, RoundedCornerShape(8.dp))
                            .clickable(
                                interactionSource = ctaInteraction,
                                indication = null,
                                onClick = onWatchAdToUnlock,
                            ),
                    ) {
                        Text(
                            text = strings.watchAdUnlock,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
                rewardedThemeEnabled -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1A2E24))
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
                    ) {
                        Text(
                            text = strings.adLimitRetryMinutes(retryMinutes),
                            color = Color(0xFF9FB8AA),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
                else -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(27.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1A2E24))
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
                    ) {
                        Text(
                            text = strings.previewOnlyLocked,
                            color = Color(0xFF9FB8AA),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Extension: while a premium theme is unlocked, the 2nd ad
            // inside the per-item hourly cap adds another hour (so a theme
            // need not expire mid-match) instead of being unusable.
            if (theme.isPremium && isUnlocked && rewardedThemeEnabled && canWatchAd) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF422006))
                        .border(0.8.dp, DakColors.GoldWarm, RoundedCornerShape(8.dp))
                        .clickable(onClick = onWatchAdToUnlock),
                ) {
                    Text(
                        text = strings.extendAdLabel,
                        color = DakColors.GoldBright,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
        }
    }
}

@Composable
fun RulesModal(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val strings = LocalDakStrings.current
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(strings.rulesTitle, color = DakColors.GoldSoft, fontSize = 16.sp, fontWeight = FontWeight.Black)
            Text(
                text = strings.rulesBody,
                color = Color(0xFFE5F2EB),
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            PrivacyPolicyLinkRow(onClick = { openPrivacyPolicyUrl(context) })
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = DakColors.GoldBright, contentColor = Color(0xFF261403)),
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(strings.stepGotIt, fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
fun PrivateLobbyModal(
    room: PrivateRoomState,
    localPlayerName: String,
    localAvatarIndex: Int = 0,
    localAvatarBase64: String? = null,
    onUpdateRoom: ((PrivateRoomState) -> PrivateRoomState) -> Unit,
    onCreateOnlineRoom: () -> Unit,
    onJoinOnlineRoom: (String) -> Unit,
    onStartNearbyHost: () -> Unit,
    onStartNearbyDiscovery: () -> Unit,
    onConnectNearbyHost: (NearbyDiscoveredHost) -> Unit,
    onNearbyPermissionDenied: () -> Unit,
    onDisconnectRoom: () -> Unit,
    onRegenerateCode: () -> Unit,
    onStartMatch: () -> Unit,
    isMatchStarted: Boolean = false,
    matchTargetScore: Int = 50,
    onChangeMatchTargetScore: (Int) -> Unit = {},
    onSeatClick: (SeatId) -> Unit = {},
    onRespondSwapRequest: (Boolean) -> Unit = {},
    onShuffleTeams: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalDakStrings.current
    var copiedFeedback by remember(room.roomCode) { mutableStateOf(false) }
    var pendingNearbyAction by remember { mutableStateOf<String?>(null) }
    var nearbyRationaleAction by remember { mutableStateOf<String?>(null) }
    var nearbyPermissionDenied by remember { mutableStateOf(false) }

    val nearbyPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val allGranted = grants.values.all { it }
        if (allGranted) {
            when (pendingNearbyAction) {
                "HOST" -> onStartNearbyHost()
                "DISCOVER" -> onStartNearbyDiscovery()
            }
        } else {
            nearbyPermissionDenied = true
            onNearbyPermissionDenied()
        }
        pendingNearbyAction = null
    }

    fun requestNearbyAndRun(action: String) {
        val perms = NearbyBluetoothManager.requiredPermissions()
        val missing = perms.any {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (!missing) {
            nearbyPermissionDenied = false
            if (action == "HOST") onStartNearbyHost() else onStartNearbyDiscovery()
        } else {
            // Rationale first: explain why, incl. that GPS is never used.
            nearbyRationaleAction = action
        }
    }

    nearbyRationaleAction?.let { action ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { nearbyRationaleAction = null },
            title = { Text("Nearby Bluetooth permission") },
            text = {
                Text(
                    "Dak uses Bluetooth / Nearby devices only to find and connect to friends " +
                        "physically next to you for offline play. Dak does not use your GPS location. " +
                        "Without this permission, Offline Nearby cannot start (Solo and Online still work)."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    nearbyRationaleAction = null
                    pendingNearbyAction = action
                    nearbyPermissionsLauncher.launch(NearbyBluetoothManager.requiredPermissions())
                }) { Text("Continue") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { nearbyRationaleAction = null }) {
                    Text("Not now")
                }
            },
        )
    }

    if (nearbyPermissionDenied) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { nearbyPermissionDenied = false },
            title = { Text("Permission denied") },
            text = {
                Text(
                    "Offline Nearby needs the Bluetooth / Nearby devices permission. " +
                        "Open Settings > Apps > Dak > Permissions, allow Nearby devices / Bluetooth, then come back and try again."
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    nearbyPermissionDenied = false
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + context.packageName),
                            )
                        )
                    }
                }) { Text("Open Settings") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { nearbyPermissionDenied = false }) {
                    Text("Close")
                }
            },
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.94f)
                .widthIn(max = 528.dp)
                .heightIn(max = 342.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, Color(0xFF60A5FA).copy(alpha = 0.78f), RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            // Header
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(strings.privateRoomTitle.uppercase(), color = Color(0xFF93C5FD), fontSize = 14.sp, fontWeight = FontWeight.Black)
                    if (room.isConnected) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF14532D))
                                .border(1.dp, Color(0xFF22C55E), RoundedCornerShape(50))
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = if (room.isHost) "HOST LIVE" else "CONNECTED",
                                color = Color(0xFF86EFAC),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                            )
                        }
                    }
                }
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

            // 2 Equal-Width Segmented Connection Tabs (Online Room & Bluetooth)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                val tabs = listOf(
                    Triple(PrivateChannel.ONLINE_ROOM, strings.onlineRoomTab, Icons.Rounded.Public),
                    Triple(PrivateChannel.BLUETOOTH_NEARBY, strings.bluetoothNearbyTab, Icons.Rounded.Bluetooth),
                )
                tabs.forEach { (ch, label, icon) ->
                    val active = room.channel == ch
                    val tabInteraction = remember(ch) { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .dakPressScale(tabInteraction)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) Color(0xFF1D4ED8) else Color(0xFF061B12))
                            .border(1.dp, if (active) Color(0xFF93C5FD) else Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                            .clickable(interactionSource = tabInteraction, indication = null) {
                                if (room.channel != ch) {
                                    onDisconnectRoom()
                                    onUpdateRoom { it.copy(channel = ch, isHost = true, errorMessage = null, statusMessage = null) }
                                }
                            }
                            .padding(vertical = 7.dp),
                    ) {
                        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }

            // Host / Join Role Toggle (Online Room & Bluetooth)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                val roles = listOf(
                    true to when (room.channel) {
                        PrivateChannel.ONLINE_ROOM -> "Create Room (Host)"
                        PrivateChannel.BLUETOOTH_NEARBY -> "Host (Nearby Radar)"
                    },
                    false to when (room.channel) {
                        PrivateChannel.ONLINE_ROOM -> "Join by 6-Character Code"
                        PrivateChannel.BLUETOOTH_NEARBY -> "Join (Scan Nearby)"
                    },
                )
                roles.forEach { (hostFlag, title) ->
                    val selected = room.isHost == hostFlag
                    val roleInteraction = remember(hostFlag, room.channel) { MutableInteractionSource() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .dakPressScale(roleInteraction)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) Color(0xFF0F3B27) else Color(0xFF051810))
                            .border(
                                width = 1.dp,
                                color = if (selected) DakColors.GoldBright else Color.White.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(9.dp),
                            )
                            .clickable(interactionSource = roleInteraction, indication = null) {
                                if (room.isHost != hostFlag) {
                                    onDisconnectRoom()
                                    onUpdateRoom { it.copy(isHost = hostFlag, errorMessage = null, statusMessage = null) }
                                }
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        Text(
                            text = title,
                            color = if (selected) DakColors.GoldSoft else Color(0xFF9FB8AA),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Host Settings: Format (`4 Humans` / `2 Humans + 2 Bots`) & Custom Team Names
            if (room.isHost) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf(
                        PrivateFormat.TWO_FRIENDS_TWO_BOTS to "2 Humans + 2 Bots",
                        PrivateFormat.FOUR_FRIENDS to "4 Humans",
                    ).forEach { (fmt, label) ->
                        val active = room.format == fmt
                        val fmtInteraction = remember(fmt) { MutableInteractionSource() }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .dakPressScale(fmtInteraction)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) DakColors.GoldBright else Color(0xFF0E2B1E))
                                .clickable(interactionSource = fmtInteraction, indication = null) {
                                    onUpdateRoom { it.copy(format = fmt) }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = label,
                                color = if (active) Color(0xFF261403) else Color.White,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = room.teamXName,
                        onValueChange = { v -> onUpdateRoom { it.copy(teamXName = v.take(14)) } },
                        singleLine = true,
                        label = { Text("Team X Name", fontSize = 9.5.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DakColors.GoldBright,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = room.teamYName,
                        onValueChange = { v -> onUpdateRoom { it.copy(teamYName = v.take(14)) } },
                        singleLine = true,
                        label = { Text("Team Y Name", fontSize = 9.5.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF60A5FA),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Channel-Specific Connection Control Panel
            when (room.channel) {
                PrivateChannel.ONLINE_ROOM -> {
                    if (room.isHost) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF051810))
                                .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            if (room.isConnected && OnlineProtocol.isValidRoomCode(room.roomCode)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Code: ${room.roomCode}",
                                        color = DakColors.GoldSoft,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 1.6.sp,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "New Code",
                                        tint = Color(0xFF93C5FD),
                                        modifier = Modifier.size(16.dp).clickable(onClick = onRegenerateCode),
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    // 1-tap Copy Code
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFF153426))
                                            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                            .clickable {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                clipboard?.setPrimaryClip(ClipData.newPlainText("DAK Room Code", room.roomCode))
                                                copiedFeedback = true
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Code", tint = DakColors.GoldSoft, modifier = Modifier.size(13.dp))
                                        Text(
                                            text = if (copiedFeedback) strings.copied else strings.copyCode,
                                            color = DakColors.GoldSoft,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black,
                                        )
                                    }

                                    // Native Android Intent.ACTION_SEND Share button (includes dak:// deep link)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFF1D4ED8))
                                            .clickable {
                                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(
                                                        Intent.EXTRA_TEXT,
                                                        "Play DAK with me! Room Code: ${room.roomCode}\nJoin directly: dak://join?room=${room.roomCode}",
                                                    )
                                                }
                                                context.startActivity(Intent.createChooser(shareIntent, "Share DAK Room Code"))
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = strings.share, tint = Color.White, modifier = Modifier.size(13.dp))
                                        Text(strings.share, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            } else {
                                Text(
                                    text = strings.generateRoomCodeHint,
                                    color = Color(0xFFB7D3C5),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Button(
                                    onClick = onCreateOnlineRoom,
                                    enabled = !room.isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = DakColors.GoldBright, contentColor = Color(0xFF261403)),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(if (room.isBusy) strings.creating else strings.createRoom, fontSize = 11.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                    } else {
                        // Online Room Client Join Box
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                OutlinedTextField(
                                    value = room.joinCodeInput,
                                    onValueChange = { raw ->
                                        val code = OnlineProtocol.normalizeRoomCode(raw)
                                            .take(OnlineProtocol.ROOM_CODE_LENGTH)
                                        onUpdateRoom { it.copy(joinCodeInput = code, errorMessage = null) }
                                    },
                                    singleLine = true,
                                    label = { Text(strings.enterFourDigitCode, fontSize = 10.sp) },
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color(0xFF60A5FA),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    onClick = { onJoinOnlineRoom(room.joinCodeInput) },
                                    enabled = !room.isBusy && OnlineProtocol.isValidRoomCode(room.joinCodeInput),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB), contentColor = Color.White),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(if (room.isBusy) strings.joining else strings.joinRoom, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                                }
                            }
                            if (!room.isConnected && OnlineProtocol.isValidRoomCode(room.lastOnlineRoomCode)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF0E2B1E))
                                        .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                        .clickable { onJoinOnlineRoom(room.lastOnlineRoomCode) }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "Rejoin Last Room #${room.lastOnlineRoomCode}",
                                        color = DakColors.GoldSoft,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }

                PrivateChannel.BLUETOOTH_NEARBY -> {
                    if (room.isHost) {
                        // Host Nearby Radar Panel (`startAdvertising()` + animated emerald radar)
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF051810))
                                .border(
                                    width = 1.dp,
                                    color = if (room.isNearbyHosting) Color(0xFF22C55E).copy(alpha = 0.7f) else Color(0xFF60A5FA).copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                EmeraldNearbyRadar(
                                    active = room.isNearbyHosting,
                                    modifier = Modifier.size(44.dp),
                                )
                                Column {
                                    Text(
                                        text = if (room.isNearbyHosting) "Nearby Radar Active" else "1-Tap Offline Nearby",
                                        color = if (room.isNearbyHosting) Color(0xFF86EFAC) else DakColors.GoldSoft,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Black,
                                    )
                                    Text(
                                        text = if (room.isNearbyHosting) {
                                            "Auto-accepting peers • ${room.connectedPeerCount}/3 joined"
                                        } else {
                                            "No internet or Wi-Fi needed (P2P_STAR)"
                                        },
                                        color = Color(0xFF9ED0B6),
                                        fontSize = 9.5.sp,
                                    )
                                }
                            }
                            Button(
                                onClick = { requestNearbyAndRun("HOST") },
                                enabled = !room.isBusy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (room.isNearbyHosting) Color(0xFF15803D) else DakColors.GoldBright,
                                    contentColor = if (room.isNearbyHosting) Color.White else Color(0xFF261403),
                                ),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(
                                    text = if (room.isNearbyHosting) "Re-Host" else "Host",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                        }
                    } else {
                        // Client Discovery Panel (`startDiscovery()` + live list of discovered Hosts)
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF051810))
                                .border(1.dp, Color(0xFF60A5FA).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    EmeraldNearbyRadar(
                                        active = room.isNearbyScanning,
                                        modifier = Modifier.size(34.dp),
                                    )
                                    Column {
                                        Text(
                                            text = if (room.isNearbyScanning) "Scanning Nearby..." else "Find Nearby Host",
                                            color = DakColors.GoldSoft,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Black,
                                        )
                                        Text(
                                            text = "${room.discoveredNearbyHosts.size} host(s) found",
                                            color = Color(0xFF9ED0B6),
                                            fontSize = 9.5.sp,
                                        )
                                    }
                                }
                                Button(
                                    onClick = { requestNearbyAndRun("DISCOVER") },
                                    enabled = !room.isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB), contentColor = Color.White),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(
                                        text = if (room.isNearbyScanning) "Rescan" else "Join",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Black,
                                    )
                                }
                            }

                            if (room.discoveredNearbyHosts.isNotEmpty() && !room.isConnected) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    room.discoveredNearbyHosts.forEach { host ->
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(Color(0xFF0B2A1C))
                                                .border(1.dp, Color(0xFF22C55E).copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                                                .clickable { onConnectNearbyHost(host) }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(0xFF22C55E)),
                                                )
                                                Text(
                                                    text = host.hostName,
                                                    color = Color.White,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .background(DakColors.GoldBright)
                                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                                            ) {
                                                Text(
                                                    text = "Connect",
                                                    color = Color(0xFF261403),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Black,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Live Status or Error Banner
            val bannerError = room.errorMessage
            val bannerStatus = room.statusMessage
            if (!bannerError.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(0xFF450A0A))
                        .border(1.dp, Color(0xFFEF4444), RoundedCornerShape(9.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = bannerError,
                        color = Color(0xFFFCA5A5),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    if (room.isVersionMismatchError) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(DakColors.GoldBright)
                                .clickable { UpdateManager.openPlayStore(context) }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "Update App",
                                color = Color(0xFF261403),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                            )
                        }
                    }
                }
            } else if (!bannerStatus.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(0xFF06291A))
                        .border(1.dp, Color(0xFF22C55E).copy(alpha = 0.6f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(bannerStatus, color = Color(0xFF86EFAC), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Non-blocking Seat Swap Request Banner (Upgrade #3)
            val swapReq = if (!isMatchStarted) room.pendingSwapRequest else null
            if (swapReq != null) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1E293B))
                        .border(1.dp, DakColors.GoldBright, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = DakColors.GoldSoft,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "${swapReq.fromPlayerName} wants to swap seats (${swapReq.fromSeat.name} ↔ ${swapReq.toSeat.name})",
                            color = Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0xFF15803D))
                                .clickable { onRespondSwapRequest(true) }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text("Accept", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0xFF7F1D1D))
                                .clickable { onRespondSwapRequest(false) }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text("Decline", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }

            // Lobby Seat Header + Host Shuffle Teams Control
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (isMatchStarted) "Seats locked — match started" else "Tap any seat to move or swap",
                    color = Color(0xFF9FB8AA),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (room.isHost && !isMatchStarted) {
                    val shuffleInteraction = remember { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .dakPressScale(shuffleInteraction)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF153426))
                            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .clickable(interactionSource = shuffleInteraction, indication = null) {
                                onShuffleTeams()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle Teams",
                            tint = DakColors.GoldSoft,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = "Shuffle Teams",
                            color = DakColors.GoldSoft,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }

            // 4 Interactive Seat Summary Pills with Real Usernames, Host/Bot/You Badges & Presence Indicator
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(SeatId.SOUTH, SeatId.NORTH, SeatId.WEST, SeatId.EAST).forEach { seat ->
                    val isYou = seat == room.localSeat
                    val isBotSeat = seat in room.botSeats
                    val isSeatHost = seat == room.hostSeat

                    val rawSeatName = room.joinedSeats[seat]?.trim().orEmpty()
                    val joinedFriendName = rawSeatName.takeIf {
                        it.isNotBlank() && it != "You" && it != "Bot" && it != "Partner" && it != "Bot 1" && it != "Bot 2"
                    }

                    val displayLabel: String
                    val isOccupiedOrBot: Boolean
                    when {
                        isBotSeat -> {
                            displayLabel = "Bot"
                            isOccupiedOrBot = true
                        }
                        isYou -> {
                            displayLabel = joinedFriendName ?: localPlayerName.ifBlank { "You" }
                            isOccupiedOrBot = true
                        }
                        joinedFriendName != null -> {
                            displayLabel = joinedFriendName
                            isOccupiedOrBot = true
                        }
                        else -> {
                            displayLabel = "Open"
                            isOccupiedOrBot = false
                        }
                    }

                    val seatSubTag = when {
                        isYou && isSeatHost -> "You • Host"
                        isYou -> "You"
                        isSeatHost -> "Host"
                        isBotSeat -> if (!isMatchStarted) "Bot • Tap" else "Bot"
                        isOccupiedOrBot -> if (!isMatchStarted) "Tap to Swap" else "Ready"
                        else -> if (!isMatchStarted) "Tap to Sit" else "Open"
                    }

                    val online = room.peerPresence[seat]
                    val seatAvatarB64 = if (isYou) {
                        room.joinedAvatarBase64[seat] ?: localAvatarBase64
                    } else {
                        room.joinedAvatarBase64[seat]
                    }
                    val canTapSeat = !isMatchStarted && !isYou
                    val seatInteraction = remember(seat, canTapSeat) { MutableInteractionSource() }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .dakPressScale(seatInteraction)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isYou) Color(0xFF103826) else Color(0xFF0B2A1C))
                            .border(
                                width = if (isYou) 1.5.dp else 1.dp,
                                color = if (isYou) DakColors.GoldBright else if (canTapSeat) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.1f),
                                shape = RoundedCornerShape(10.dp),
                            )
                            .then(
                                if (canTapSeat) {
                                    Modifier.clickable(interactionSource = seatInteraction, indication = null) {
                                        onSeatClick(seat)
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 5.dp, horizontal = 4.dp),
                    ) {
                        Text(
                            text = if (seat.team == TeamId.X) room.teamXName.ifBlank { "Team X" } else room.teamYName.ifBlank { "Team Y" },
                            color = if (seat.team == TeamId.X) DakColors.GoldSoft else Color(0xFF93C5FD),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isOccupiedOrBot) {
                            AvatarPortrait(
                                seat = seat,
                                avatarIndex = if (isYou) localAvatarIndex else 0,
                                avatarBase64 = seatAvatarB64,
                                isActiveTurn = isYou && room.isConnected,
                                size = 22.dp,
                            )
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF061B12))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                            ) {
                                Text("+", color = Color(0xFF7FA392), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (isOccupiedOrBot) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (online != false) Color(0xFF22C55E) else Color(0xFFEF4444)),
                                )
                            }
                            Text(
                                text = displayLabel,
                                color = if (isOccupiedOrBot) Color.White else Color(0xFF7FA392),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = seatSubTag,
                            color = if (isYou) DakColors.GoldSoft else Color(0xFF8FB3A1),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Match Target Score setup for Host
            if (room.isHost && !isMatchStarted) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF051B11))
                        .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = strings.matchTargetScore,
                        color = DakColors.GoldSoft,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    TargetScoreSelector(
                        selectedTarget = matchTargetScore,
                        onTargetChanged = onChangeMatchTargetScore,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Footer CTA Row
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (room.isConnected || room.isNearbyScanning) {
                    Button(
                        onClick = onDisconnectRoom,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F1D1D), contentColor = Color.White),
                        modifier = Modifier.weight(0.9f),
                    ) {
                        Text(
                            text = when {
                                room.isNearbyScanning && !room.isConnected -> strings.stopScan
                                room.isHost -> strings.closeRoom
                                else -> strings.leaveRoom
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (room.isHost) {
                    val startInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = {
                            onStartMatch()
                            onDismiss()
                        },
                        interactionSource = startInteraction,
                        colors = ButtonDefaults.buttonColors(containerColor = DakColors.GoldBright, contentColor = Color(0xFF261403)),
                        modifier = Modifier.weight(1.3f).dakPressScale(startInteraction),
                    ) {
                        Text(strings.startGame, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else if (room.isConnected) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1.3f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF0E2B1E)),
                    ) {
                        Text(
                            text = "Waiting for Host...",
                            color = DakColors.GoldSoft,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // No banner in the lobby: banner placement is Home-only
            // (showBannerOnHome), and a lobby banner here would sit under
            // the Start CTA (misclick risk) while the Home banner impressed
            // obscured beneath this modal.
        }
    }
}

/**
 * Animated Emerald Radar widget for Nearby Bluetooth Host advertising & Client discovery.
 */
@Composable
private fun EmeraldNearbyRadar(
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "nearby_radar")
    val wave1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "radar_wave_1",
    )
    val wave2 by transition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "radar_wave_2",
    )
    val sweepAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "radar_sweep",
    )

    Box(contentAlignment = Alignment.Center, modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f

            // Subtle dark emerald radar dish
            drawCircle(color = Color(0xFF07291A), radius = maxR, center = center)
            drawCircle(
                color = Color(0xFF10B981).copy(alpha = if (active) 0.45f else 0.2f),
                radius = maxR - 1.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )

            if (active) {
                val p1 = wave1
                val p2 = wave2 % 1f
                drawCircle(
                    color = Color(0xFF22C55E).copy(alpha = (1f - p1) * 0.7f),
                    radius = maxR * (0.22f + 0.78f * p1),
                    center = center,
                    style = Stroke(width = 1.8.dp.toPx()),
                )
                drawCircle(
                    color = Color(0xFF34D399).copy(alpha = (1f - p2) * 0.65f),
                    radius = maxR * (0.22f + 0.78f * p2),
                    center = center,
                    style = Stroke(width = 1.6.dp.toPx()),
                )
                // Rotating emerald radar sweep sector
                drawArc(
                    color = Color(0xFF22C55E).copy(alpha = 0.30f),
                    startAngle = sweepAngle,
                    sweepAngle = 56f,
                    useCenter = true,
                )
            }
            // Center beacon dot
            drawCircle(
                color = if (active) Color(0xFF4ADE80) else Color(0xFF60A5FA),
                radius = 4.dp.toPx(),
                center = center,
            )
        }
    }
}

@Composable
fun OfflinePauseModal(
    onResume: () -> Unit,
    onSaveAndExit: () -> Unit,
    onRestartMatch: () -> Unit,
) {
    val strings = LocalDakStrings.current
    Dialog(
        onDismissRequest = onResume,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .width(310.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                .padding(18.dp),
        ) {
            Text(
                text = strings.gamePaused,
                color = DakColors.GoldSoft,
                fontSize = 17.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                text = "Timers and bots are frozen.",
                color = Color(0xFF9ED0B6),
                fontSize = 11.5.sp,
            )
            Button(
                onClick = onResume,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = Color(0xFF261403),
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(strings.resume, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
            Button(
                onClick = onSaveAndExit,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF153426),
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(strings.saveAndExit, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onRestartMatch,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF7F1D1D),
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(strings.restartMatch, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun OfflineResumeChoiceModal(
    onResumeSaved: () -> Unit,
    onStartNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalDakStrings.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .width(340.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                .padding(18.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = strings.savedOfflineTitle,
                    color = DakColors.GoldSoft,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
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
            Text(
                text = "You have an unfinished offline match saved on this device.",
                color = Color(0xFFE5F2EB),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onResumeSaved,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = Color(0xFF261403),
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(strings.resumeSaved, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
            Button(
                onClick = onStartNew,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF153426),
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(strings.startNewMatch, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun OnlineRejoinModal(
    roomCode: String,
    onRejoin: () -> Unit,
    onLeaveMatch: () -> Unit,
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .width(350.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, Color(0xFF60A5FA).copy(alpha = 0.8f), RoundedCornerShape(20.dp))
                .padding(18.dp),
        ) {
            Text(
                text = "Rejoin Active Match (Code: $roomCode)",
                color = DakColors.GoldSoft,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Your online seat in Room #$roomCode is reserved. Rejoin now or leave the match.",
                color = Color(0xFFE5F2EB),
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onRejoin,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = Color(0xFF261403),
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text("Rejoin Match", fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
            Button(
                onClick = onLeaveMatch,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF7F1D1D),
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(44.dp),
            ) {
                Text("Leave Match", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun LeaveMatchConfirmModal(
    onConfirmLeave: () -> Unit,
    onCancel: () -> Unit,
) {
    val strings = LocalDakStrings.current
    Dialog(onDismissRequest = onCancel) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .width(340.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, Color(0xFFEF4444).copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                .padding(18.dp),
        ) {
            Text(
                text = strings.leaveMatchTitle,
                color = Color(0xFFFCA5A5),
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                text = strings.leaveMatchConfirm,
                color = Color(0xFFE5F2EB),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF153426),
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(strings.cancel, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onConfirmLeave,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF7F1D1D),
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Leave Match", fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
fun MatchDismissedModal(
    reason: String,
    onOk: () -> Unit,
) {
    Dialog(
        onDismissRequest = onOk,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .width(330.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, Color(0xFFEF4444).copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                .padding(18.dp),
        ) {
            Text(
                text = "Match Dismissed",
                color = Color(0xFFFCA5A5),
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                text = reason,
                color = Color(0xFFE5F2EB),
                fontSize = 12.5.sp,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onOk,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = Color(0xFF261403),
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(44.dp),
            ) {
                Text("OK", fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
fun MatchResultModal(
    localDidWin: Boolean,
    winningTeamName: String,
    teamNames: Map<TeamId, String>,
    cumulativePoints: Map<TeamId, Int>,
    roundsPlayed: Int,
    isMultiplayer: Boolean,
    isHost: Boolean,
    hasRequestedRematch: Boolean,
    rematchVoteCount: Int,
    remoteAd: RemoteSponsorAd = RemoteSponsorAd(),
    remoteAdBitmap: Bitmap? = null,
    onRematch: () -> Unit,
    onBackToHome: () -> Unit,
) {
    val borderAccent = if (localDidWin) DakColors.GoldBright else Color(0xFFEF4444)
    val scoreX = cumulativePoints[TeamId.X] ?: 0
    val scoreY = cumulativePoints[TeamId.Y] ?: 0
    val strings = LocalDakStrings.current
    val teamX = teamNames[TeamId.X] ?: strings.teamXName
    val teamY = teamNames[TeamId.Y] ?: strings.teamYName
    // Tap latch: the first match-over tap may show an interstitial before
    // its continuation runs, so a second tap (either button) must not fire
    // another continuation under the ad. Keyed on hasRequestedRematch so a
    // guest who requested a rematch (continuation done, modal still up
    // waiting for the host) gets a working Back-to-Home button again.
    var actionLatched by remember(hasRequestedRematch) { mutableStateOf(false) }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.92f)
                .widthIn(max = 420.dp)
                .heightIn(max = 342.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.verticalGradient(
                        if (localDidWin) {
                            listOf(Color(0xFF0E3E29), Color(0xFF04180F))
                        } else {
                            listOf(Color(0xFF2D1418), Color(0xFF0A1412))
                        }
                    )
                )
                .border(2.dp, borderAccent.copy(alpha = 0.85f), RoundedCornerShape(22.dp))
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(borderAccent.copy(alpha = 0.16f))
                        .border(1.5.dp, borderAccent.copy(alpha = 0.7f), CircleShape),
                ) {
                    Canvas(modifier = Modifier.size(30.dp)) {
                        val w = size.width
                        val h = size.height
                        if (localDidWin) {
                            val cupPath = Path().apply {
                                moveTo(w * 0.24f, h * 0.16f)
                                lineTo(w * 0.76f, h * 0.16f)
                                lineTo(w * 0.68f, h * 0.56f)
                                lineTo(w * 0.32f, h * 0.56f)
                                close()
                            }
                            drawPath(
                                path = cupPath,
                                brush = Brush.verticalGradient(listOf(Color(0xFFFDE047), Color(0xFFD97706))),
                            )
                            drawLine(
                                color = Color(0xFFFACC15),
                                start = Offset(w * 0.5f, h * 0.56f),
                                end = Offset(w * 0.5f, h * 0.78f),
                                strokeWidth = w * 0.12f,
                                cap = StrokeCap.Round,
                            )
                            drawRoundRect(
                                color = Color(0xFFD97706),
                                topLeft = Offset(w * 0.26f, h * 0.78f),
                                size = Size(w * 0.48f, h * 0.12f),
                                cornerRadius = CornerRadius(4f, 4f),
                            )
                            drawArc(
                                color = Color(0xFFFACC15),
                                startAngle = 90f,
                                sweepAngle = 180f,
                                useCenter = false,
                                topLeft = Offset(w * 0.08f, h * 0.20f),
                                size = Size(w * 0.22f, h * 0.28f),
                                style = Stroke(width = w * 0.08f, cap = StrokeCap.Round),
                            )
                            drawArc(
                                color = Color(0xFFFACC15),
                                startAngle = -90f,
                                sweepAngle = 180f,
                                useCenter = false,
                                topLeft = Offset(w * 0.70f, h * 0.20f),
                                size = Size(w * 0.22f, h * 0.28f),
                                style = Stroke(width = w * 0.08f, cap = StrokeCap.Round),
                            )
                        } else {
                            val shieldPath = Path().apply {
                                moveTo(w * 0.5f, h * 0.12f)
                                lineTo(w * 0.84f, h * 0.26f)
                                lineTo(w * 0.76f, h * 0.68f)
                                lineTo(w * 0.5f, h * 0.88f)
                                lineTo(w * 0.24f, h * 0.68f)
                                lineTo(w * 0.16f, h * 0.26f)
                                close()
                            }
                            drawPath(
                                path = shieldPath,
                                color = Color(0xFF991B1B),
                            )
                            drawPath(
                                path = shieldPath,
                                color = Color(0xFFFCA5A5),
                                style = Stroke(width = w * 0.07f, join = StrokeJoin.Round),
                            )
                            drawLine(
                                color = Color(0xFFFEE2E2),
                                start = Offset(w * 0.36f, h * 0.38f),
                                end = Offset(w * 0.64f, h * 0.62f),
                                strokeWidth = w * 0.09f,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color(0xFFFEE2E2),
                                start = Offset(w * 0.64f, h * 0.38f),
                                end = Offset(w * 0.36f, h * 0.62f),
                                strokeWidth = w * 0.09f,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (localDidWin) strings.victoryLabel else strings.defeatLabel,
                        color = if (localDidWin) DakColors.GoldBright else Color(0xFFFCA5A5),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp,
                    )
                    Text(
                        text = strings.teamWinsLabel(winningTeamName),
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.35f))
                        .border(1.dp, borderAccent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = strings.roundsCount(roundsPlayed),
                        color = Color(0xFFD7EBE0),
                        style = DakTabularStyle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.32f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(
                        text = teamX,
                        color = DakColors.GoldSoft,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = strings.num(scoreX),
                        color = DakColors.GoldBright,
                        style = DakTabularStyle,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.align(Alignment.CenterVertically),
                ) {
                    Text(
                        text = strings.vsLabel,
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(
                        text = teamY,
                        color = Color(0xFFDBEAFE),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = strings.num(scoreY),
                        color = Color.White,
                        style = DakTabularStyle,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }

            if (isMultiplayer && !isHost) {
                Text(
                    text = if (hasRequestedRematch) {
                        strings.rematchRequestedWait
                    } else {
                        strings.tapRequestRematch
                    },
                    color = Color(0xFFA8CCB9),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            } else if (isMultiplayer && isHost && rematchVoteCount > 0) {
                Text(
                    text = strings.playersReadyRematch(rematchVoteCount),
                    color = DakColors.GoldSoft,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }

            if (remoteAd.isDisplayable && remoteAd.showAfterMatch) {
                SponsorAdBanner(
                    ad = remoteAd,
                    adBitmap = remoteAdBitmap,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        if (!actionLatched) {
                            actionLatched = true
                            onBackToHome()
                        }
                    },
                    enabled = !actionLatched,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF153426),
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(44.dp),
                ) {
                    Text(
                        text = strings.backToHomeFull,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val rematchInteraction = remember { MutableInteractionSource() }
                val rematchLabel = when {
                    !isMultiplayer || isHost -> strings.rematch
                    hasRequestedRematch -> strings.requestedLabel
                    else -> strings.requestRematch
                }
                val rematchEnabled = !actionLatched &&
                    (!isMultiplayer || isHost || !hasRequestedRematch)
                Button(
                    onClick = {
                        if (!actionLatched) {
                            actionLatched = true
                            onRematch()
                        }
                    },
                    enabled = rematchEnabled,
                    interactionSource = rematchInteraction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DakColors.GoldBright,
                        contentColor = Color(0xFF261403),
                        disabledContainerColor = Color(0xFF1A4331),
                        disabledContentColor = Color(0xFF9ED0B6),
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.15f)
                        .dakPressScale(rematchInteraction)
                        .height(40.dp),
                ) {
                    Text(
                        text = rematchLabel,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * In-App Update Modal (`AppUpdateModal`):
 * - Force Update (`isForceUpdate = true`): non-dismissible dialog (`dismissOnBackPress = false`,
 *   `dismissOnClickOutside = false`) with a single "Update Now" CTA that triggers
 *   `AppUpdateType.IMMEDIATE` or falls back to `market://details?id=com.barshon.dak`.
 * - Soft Update (`isForceUpdate = false`): dismissible dialog with "Later" and "Update Now" CTAs
 *   that triggers `AppUpdateType.FLEXIBLE` or falls back to `market://details?id=com.barshon.dak`.
 */
@Composable
fun AppUpdateModal(
    title: String,
    message: String,
    isForceUpdate: Boolean,
    primaryButtonText: String = "",
    onUpdateNow: () -> Unit,
    onDismiss: () -> Unit = {},
) {
    val strings = LocalDakStrings.current
    val accentColor = if (isForceUpdate) Color(0xFFF59E0B) else DakColors.GoldBright
    // Force update (installed < minRequiredVersionCode) is a major update and
    // must not be dismissed: the player has to update to keep playing.
    // Soft update (installed >= min but < latest) stays dismissible.
    Dialog(
        onDismissRequest = if (isForceUpdate) ({}) else onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = !isForceUpdate,
            dismissOnClickOutside = !isForceUpdate,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.88f)
                .widthIn(max = 380.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0E3524), DakColors.PanelDark)
                    )
                )
                .border(1.8.dp, accentColor.copy(alpha = 0.85f), RoundedCornerShape(22.dp))
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f))
                        .border(1.dp, accentColor.copy(alpha = 0.7f), CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column {
                    Text(
                        text = title.ifBlank {
                            if (isForceUpdate) strings.requiredUpdate else strings.updateAvailable
                        },
                        color = DakColors.GoldBright,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (isForceUpdate) strings.mandatoryUpdateMsg else strings.newVersionMsg,
                        color = DakColors.GoldSoft.copy(alpha = 0.85f),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Text(
                text = message.ifBlank {
                    "A new version of DAK is available on Google Play with smoother multiplayer and gameplay improvements."
                },
                color = Color(0xFFE5F2EB),
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center,
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (!isForceUpdate) {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF153426),
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                    ) {
                        Text(
                            text = strings.laterLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                val updateInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = onUpdateNow,
                    interactionSource = updateInteraction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DakColors.GoldBright,
                        contentColor = Color(0xFF261403),
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(if (isForceUpdate) 1f else 1.25f)
                        .dakPressScale(updateInteraction)
                        .height(44.dp),
                ) {
                    Text(
                        text = primaryButtonText.ifBlank { strings.updateAppLabel },
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
        }
    }
}

@Composable
fun LeaderboardModal(
    entries: List<LeaderboardEntry>,
    localPlayerName: String,
    currentWinStreak: Int,
    bestWinStreak: Int,
    matchesWon: Int,
    matchesPlayed: Int,
    onDismiss: () -> Unit,
    onResetStats: () -> Unit = {},
) {
    val strings = LocalDakStrings.current
    var resetConfirmationOpen by remember { mutableStateOf(false) }
    val losses = (matchesPlayed - matchesWon).coerceAtLeast(0)
    val localWinRate = if (matchesPlayed <= 0) 0 else ((matchesWon * 100f) / matchesPlayed).roundToInt().coerceIn(0, 100)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.92f)
                .widthIn(max = 520.dp)
                .heightIn(max = 340.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.78f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(DakColors.GoldBright.copy(alpha = 0.16f))
                            .border(1.dp, DakColors.GoldBright.copy(alpha = 0.7f), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EmojiEvents,
                            contentDescription = strings.leaderboardTitle,
                            tint = DakColors.GoldBright,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Text(
                        text = strings.leaderboardTitle,
                        color = DakColors.GoldBright,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (entries.isNotEmpty() || matchesPlayed > 0) {
                        Text(
                            text = if (strings.language == AppLanguage.BENGALI) "পরিসংখ্যান রিসেট" else "Reset stats",
                            color = Color(0xFFFCA5A5),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { resetConfirmationOpen = true },
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = strings.close,
                        tint = Color.White,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable(onClick = onDismiss),
                    )
                }
            }

            // Personal Summary Strip
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                LeaderboardStatPill(
                    label = strings.winsLabel,
                    value = "$matchesWon",
                    accent = DakColors.PositiveGreen,
                    modifier = Modifier.weight(1f),
                )
                LeaderboardStatPill(
                    label = strings.lossesLabel,
                    value = "$losses",
                    accent = Color(0xFFFCA5A5),
                    modifier = Modifier.weight(1f),
                )
                LeaderboardStatPill(
                    label = strings.winRateLabel,
                    value = "$localWinRate%",
                    accent = DakColors.GoldBright,
                    modifier = Modifier.weight(1f),
                )
                LeaderboardStatPill(
                    label = strings.streakLabel,
                    value = "$currentWinStreak",
                    accent = Color(0xFF93C5FD),
                    modifier = Modifier.weight(1f),
                )
                LeaderboardStatPill(
                    label = strings.bestStreakLabel,
                    value = "$bestWinStreak",
                    accent = Color(0xFFFDE68A),
                    modifier = Modifier.weight(1f),
                )
            }

            if (entries.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF051B11))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .padding(vertical = 26.dp, horizontal = 14.dp),
                ) {
                    Text(
                        text = strings.leaderboardEmpty,
                        color = Color(0xFFA8CCB9),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                // Column Headers
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp),
                ) {
                    Text(
                        text = "#",
                        color = DakColors.GoldSoft.copy(alpha = 0.8f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(24.dp),
                    )
                    Text(
                        text = strings.playerCol,
                        color = DakColors.GoldSoft.copy(alpha = 0.8f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1.4f),
                    )
                    Text(
                        text = "${strings.winsLabel}-${strings.lossesLabel}",
                        color = DakColors.GoldSoft.copy(alpha = 0.8f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(56.dp),
                    )
                    Text(
                        text = strings.winRateLabel,
                        color = DakColors.GoldSoft.copy(alpha = 0.8f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width(46.dp),
                    )
                    Text(
                        text = "${strings.streakLabel}/${strings.bestStreakLabel}",
                        color = DakColors.GoldSoft.copy(alpha = 0.8f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(64.dp),
                    )
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    entries.take(10).forEachIndexed { idx, entry ->
                        val rank = idx + 1
                        val isCurrentPlayer = localPlayerName.isNotBlank() &&
                            entry.playerName.equals(localPlayerName.trim(), ignoreCase = true)
                        val rankColor = when (rank) {
                            1 -> DakColors.GoldBright
                            2 -> Color(0xFFE2E8F0)
                            3 -> Color(0xFFF59E0B)
                            else -> Color(0xFF9FB8AC)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isCurrentPlayer) Color(0xFF0E3A26) else Color(0xFF051B11),
                                )
                                .border(
                                    width = if (isCurrentPlayer || rank == 1) 1.dp else 0.7.dp,
                                    color = when {
                                        isCurrentPlayer -> DakColors.GoldBright.copy(alpha = 0.72f)
                                        rank == 1 -> DakColors.GoldWarm.copy(alpha = 0.55f)
                                        else -> Color.White.copy(alpha = 0.12f)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = strings.num(rank),
                                color = rankColor,
                                style = DakTabularStyle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.width(24.dp),
                            )
                            Text(
                                text = entry.playerName,
                                color = if (isCurrentPlayer) DakColors.GoldSoft else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1.4f),
                            )
                            Text(
                                text = "${strings.num(entry.wins)}-${strings.num(entry.losses)}",
                                color = Color(0xFFDCECE3),
                                style = DakTabularStyle,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(56.dp),
                            )
                            Text(
                                text = "${strings.num(entry.winRate)}%",
                                color = if (entry.winRate >= 50) DakColors.PositiveGreen else Color(0xFFFCA5A5),
                                style = DakTabularStyle,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(46.dp),
                            )
                            Text(
                                text = "🔥${strings.num(entry.currentWinStreak)} / ${strings.num(entry.bestWinStreak)}",
                                color = DakColors.GoldSoft,
                                style = DakTabularStyle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(64.dp),
                            )
                        }
                    }

                }
            }
        }
    }

    if (resetConfirmationOpen) {
        ResetConfirmationModal(
            language = strings.language,
            title = if (strings.language == AppLanguage.BENGALI) {
                "সব স্থানীয় পরিসংখ্যান/রেকর্ড রিসেট করবেন?"
            } else {
                "Reset all local stats/records?"
            },
            onConfirm = {
                resetConfirmationOpen = false
                onResetStats()
            },
            onDismiss = { resetConfirmationOpen = false },
        )
    }
}

@Composable
private fun ResetConfirmationModal(
    language: AppLanguage,
    title: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    message: String = "",
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .width(340.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, Color(0xFFEF4444).copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                .padding(18.dp),
        ) {
            Text(
                text = title,
                color = Color(0xFFFCA5A5),
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
            )
            if (message.isNotBlank()) {
                Text(
                    text = message,
                    color = Color(0xFFE5F2EB),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF153426), contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (language == AppLanguage.BENGALI) "বাতিল" else "Cancel", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onConfirm,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F1D1D), contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (language == AppLanguage.BENGALI) "রিসেট" else "Reset", fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
private fun LeaderboardStatPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF061E13))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(vertical = 5.dp, horizontal = 4.dp),
    ) {
        Text(
            text = value,
            color = accent,
            style = DakTabularStyle,
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
        )
        Text(
            text = label,
            color = Color(0xFFA8CCB9),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun HowToPlayModal(
    onDismiss: () -> Unit,
    onStartGuidedPractice: (() -> Unit)? = null,
) {
    val strings = LocalDakStrings.current
    val steps = strings.guideSteps
    var stepIndex by remember { mutableIntStateOf(0) }
    val safeIndex = stepIndex.coerceIn(0, (steps.size - 1).coerceAtLeast(0))
    val (stepTitle, stepBody) = steps.getOrElse(safeIndex) { "" to "" }
    val stepBadges = remember(strings.language) {
        if (strings.language == AppLanguage.BENGALI) {
            listOf(
                listOf("৫ তাস", "৪ তাস", "৪ তাস", "মোট ১৩"),
                listOf("↺ ঘড়ির বিপরীতে", "ডাক ৭–১৩", "ডিলার অটো ৭"),
                listOf("🃏 ১ তাস গোপন", "Show Trump", "হাত ১৩ অটো"),
                listOf("♠ রঙ অনুসরণ", "তুরুপ কাট", "বড় তাস জিত"),
                listOf("+ডাক পয়েন্ট", "প্রতিপক্ষ ৫+ হাত", "টার্গেট ৩০/৫০/১০০"),
            )
        } else {
            listOf(
                listOf("5 Cards", "4 Cards", "4 Cards", "13 Total"),
                listOf("↺ Counter-Clockwise", "Bid 7–13", "Dealer Auto 7"),
                listOf("🃏 1 Hidden Card", "Show Trump", "Trick 13 Auto"),
                listOf("♠ Follow Suit", "Trump Cuts", "High Card Wins"),
                listOf("+Bid Points", "Defenders 5+ Tricks", "Target 30/50/100"),
            )
        }
    }
    val activeBadges = stepBadges.getOrElse(safeIndex) { emptyList() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.92f)
                .widthIn(max = 500.dp)
                .heightIn(max = 440.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.80f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(DakColors.GoldBright.copy(alpha = 0.16f))
                            .border(1.dp, DakColors.GoldBright.copy(alpha = 0.7f), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MenuBook,
                            contentDescription = strings.howToPlayTitle,
                            tint = DakColors.GoldBright,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Column {
                        Text(
                            text = strings.howToPlayTitle,
                            color = DakColors.GoldBright,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black,
                        )
                        Text(
                            text = "${safeIndex + 1} / ${steps.size.coerceAtLeast(1)}",
                            color = Color(0xFFA8CCB9),
                            style = DakTabularStyle,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = strings.close,
                    tint = Color.White,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable(onClick = onDismiss),
                )
            }

            // Interactive Step Dots
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                steps.indices.forEach { i ->
                    val isCurrent = i == safeIndex
                    val isDone = i < safeIndex
                    Box(
                        modifier = Modifier
                            .weight(if (isCurrent) 2f else 1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                when {
                                    isCurrent -> DakColors.GoldBright
                                    isDone -> DakColors.PositiveGreen.copy(alpha = 0.85f)
                                    else -> Color.White.copy(alpha = 0.18f)
                                }
                            )
                            .clickable { stepIndex = i },
                    )
                }
            }

            // Step Content Card
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF061E13))
                    .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
            ) {
                Text(
                    text = stepTitle,
                    color = DakColors.GoldSoft,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                )

                if (activeBadges.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        activeBadges.forEach { badge ->
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF0E3A26))
                                    .border(0.9.dp, DakColors.GoldWarm.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = badge,
                                    color = Color(0xFFFFF6DC),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Text(
                    text = stepBody,
                    color = Color(0xFFE5F2EB),
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            // Guided practice entry (v41): learn by playing one scripted hand.
            if (onStartGuidedPractice != null) {
                Button(
                    onClick = onStartGuidedPractice,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF0E3A26),
                        contentColor = DakColors.GoldSoft,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.7f), RoundedCornerShape(12.dp)),
                ) {
                    Text(
                        text = if (strings.language == AppLanguage.BENGALI) {
                            "▶ গাইডেড প্র্যাকটিস হাত খেলুন"
                        } else {
                            "▶ Play the Guided Practice Hand"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }

            // Navigation Footer
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = { if (safeIndex > 0) stepIndex = safeIndex - 1 },
                    enabled = safeIndex > 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF153426),
                        contentColor = Color.White,
                        disabledContainerColor = Color(0xFF0D2219),
                        disabledContentColor = Color.White.copy(alpha = 0.38f),
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = strings.stepBack,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                val isLastStep = safeIndex >= steps.lastIndex
                Button(
                    onClick = {
                        if (isLastStep) {
                            onDismiss()
                        } else {
                            stepIndex = (safeIndex + 1).coerceAtMost(steps.lastIndex)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DakColors.GoldBright,
                        contentColor = Color(0xFF261403),
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(44.dp),
                ) {
                    Text(
                        text = if (isLastStep) strings.stepGotIt else strings.stepNext,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                    )
                    if (!isLastStep) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TargetScoreSelector(
    selectedTarget: Int,
    onTargetChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalDakStrings.current
    val presets = listOf(30, 50, 100)
    val sanitizedSelected = normalizeTargetScore(selectedTarget)
    var customMode by remember { mutableStateOf(sanitizedSelected !in presets) }
    var customValue by remember {
        mutableIntStateOf(normalizeTargetScore(if (sanitizedSelected !in presets) sanitizedSelected else 50))
    }
    var customInputText by remember {
        mutableStateOf(customValue.toString())
    }
    var observedTarget by remember { mutableIntStateOf(sanitizedSelected) }

    LaunchedEffect(sanitizedSelected) {
        if (sanitizedSelected != observedTarget) {
            observedTarget = sanitizedSelected
            customMode = sanitizedSelected !in presets
            if (customMode) {
                customValue = sanitizedSelected
                customInputText = sanitizedSelected.toString()
            }
        }
    }

    fun updateCustomTarget(rawValue: Int) {
        val normalized = normalizeTargetScore(rawValue)
        customValue = normalized
        customMode = normalized !in presets
        observedTarget = normalized
        onTargetChanged(normalized)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            presets.forEach { preset ->
                val active = !customMode && sanitizedSelected == preset
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) DakColors.GoldBright else Color(0xFF061E13))
                        .border(
                            width = if (active) 1.4.dp else 1.dp,
                            color = if (active) DakColors.GoldBright else Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(9.dp),
                        )
                        .clickable {
                            customMode = false
                            observedTarget = preset
                            onTargetChanged(preset)
                        },
                ) {
                    Text(
                        text = "$preset",
                        color = if (active) Color(0xFF261403) else Color.White,
                        style = DakTabularStyle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1.25f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (customMode) DakColors.GoldBright else Color(0xFF061E13))
                    .border(
                        width = if (customMode) 1.4.dp else 1.dp,
                        color = if (customMode) DakColors.GoldBright else DakColors.GoldWarm.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(9.dp),
                    )
                    .clickable {
                        if (!customMode) {
                            customMode = true
                            val nextVal = normalizeTargetScore(customValue)
                            customValue = nextVal
                            customInputText = nextVal.toString()
                        }
                    },
            ) {
                Text(
                    text = if (customMode) "${strings.customTargetLabel} ($customValue)" else strings.customTargetLabel,
                    color = if (customMode) Color(0xFF261403) else DakColors.GoldSoft,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (customMode) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF061E13))
                    .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.50f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF123C29))
                        .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .clickable {
                            val nextVal = normalizeTargetScore(customValue - 5)
                            customInputText = nextVal.toString()
                            updateCustomTarget(nextVal)
                        },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "-5",
                        tint = DakColors.GoldBright,
                        modifier = Modifier.size(18.dp),
                    )
                }

                OutlinedTextField(
                    value = customInputText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        customInputText = digits
                        digits.toIntOrNull()?.let(::updateCustomTarget)
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { customInputText = customValue.toString() }),
                    placeholder = {
                        Text(
                            text = "50",
                            color = Color.White.copy(alpha = 0.4f),
                            fontSize = 12.sp,
                        )
                    },
                    supportingText = null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DakColors.GoldBright,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                        focusedTextColor = DakColors.GoldBright,
                        unfocusedTextColor = Color.White,
                    ),
                    modifier = Modifier.weight(1f),
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF123C29))
                        .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .clickable {
                            val nextVal = normalizeTargetScore(customValue + 5)
                            customInputText = nextVal.toString()
                            updateCustomTarget(nextVal)
                        },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "+5",
                        tint = DakColors.GoldBright,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Text(
                    text = strings.customTargetRangeHint,
                    color = Color(0xFFA8CCB9),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun normalizeTargetScore(value: Int): Int =
    (((value.coerceIn(15, 500) + 2) / 5) * 5).coerceIn(15, 500)

@Composable
fun TargetPointsModal(
    selectedTarget: Int,
    onSelectTarget: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalDakStrings.current
    var draftTarget by remember(selectedTarget) { mutableIntStateOf(normalizeTargetScore(selectedTarget)) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.90f)
                .widthIn(max = 430.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.80f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(DakColors.GoldBright.copy(alpha = 0.16f))
                            .border(1.dp, DakColors.GoldBright.copy(alpha = 0.7f), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Flag,
                            contentDescription = strings.matchTargetScore,
                            tint = DakColors.GoldBright,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = strings.matchTargetScore,
                        color = DakColors.GoldBright,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = strings.close,
                    tint = Color.White,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable(onClick = onDismiss),
                )
            }

            TargetScoreSelector(
                selectedTarget = draftTarget,
                onTargetChanged = { newVal ->
                    draftTarget = normalizeTargetScore(newVal)
                    onSelectTarget(draftTarget)
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    onSelectTarget(draftTarget)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = Color(0xFF261403),
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
            ) {
                Text(
                    text = "${strings.save} (${strings.targetShortLabel}: ${strings.num(draftTarget)})",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

@Composable
fun DailyChallengeModal(
    dailyChallenge: DailyChallengeState,
    onDismiss: () -> Unit,
) {
    val strings = LocalDakStrings.current
    val title = if (strings.language == AppLanguage.BENGALI) {
        dailyChallenge.challenge.titleBn
    } else {
        dailyChallenge.challenge.titleEn
    }
    val reward = if (strings.language == AppLanguage.BENGALI) {
        dailyChallenge.challenge.rewardBadgeBn
    } else {
        dailyChallenge.challenge.rewardBadgeEn
    }
    val progressFraction = if (dailyChallenge.target > 0) {
        (dailyChallenge.clampedProgress.toFloat() / dailyChallenge.target.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.92f)
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = strings.dailyChallengeLabel,
                    color = DakColors.GoldBright,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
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
            Text(text = title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "${dailyChallenge.clampedProgress}/${dailyChallenge.target}",
                color = DakColors.GoldBright,
                style = DakTabularStyle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.16f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction.coerceAtLeast(0.06f))
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(DakColors.GoldBright),
                )
            }
            Text(
                text = if (dailyChallenge.isRewardClaimed) {
                    "🎁 Reward claimed: +1 hour all premium themes"
                } else {
                    "🎁 Reward: +1 hour all premium themes"
                },
                color = DakColors.GoldSoft,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (dailyChallenge.isCompleted) {
                Text(
                    text = "✓ ${strings.dailyCompletedBadge}",
                    color = Color(0xFF86EFAC),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                )
                Text(text = "🏅 $reward", color = DakColors.GoldSoft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            if (dailyChallenge.completedStreak > 0) {
                Text(
                    text = strings.dailyStreakLabel(dailyChallenge.completedStreak),
                    color = Color(0xFFFDE68A),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = Color(0xFF261403),
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(text = strings.close, fontWeight = FontWeight.Black)
            }
        }
    }
}
