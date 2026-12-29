package com.barshon.dak.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.barshon.dak.engine.normalizeMatchTargetScore
import com.barshon.dak.engine.AppLanguage
import com.barshon.dak.engine.DailyChallengeState
import com.barshon.dak.engine.LeaderboardEntry
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.LocalDakStrings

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
                            color = DakColors.DangerSoft,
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
                    accent = DakColors.DangerSoft,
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
                    accent = DakColors.InfoBlueSoft,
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
                        .background(DakColors.BgPanelDeep)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .padding(vertical = 26.dp, horizontal = 14.dp),
                ) {
                    Text(
                        text = strings.leaderboardEmpty,
                        color = DakColors.MintMuted,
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
                            3 -> DakColors.TimerAmber
                            else -> Color(0xFF9FB8AC)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isCurrentPlayer) Color(0xFF0E3A26) else DakColors.BgPanelDeep,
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
                                color = if (entry.winRate >= 50) DakColors.PositiveGreen else DakColors.DangerSoft,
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
internal fun ResetConfirmationModal(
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
                .border(1.5.dp, DakColors.TimerRed.copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                .padding(18.dp),
        ) {
            Text(
                text = title,
                color = DakColors.DangerSoft,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
            )
            if (message.isNotBlank()) {
                Text(
                    text = message,
                    color = DakColors.MintCream,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = DakColors.PanelMid, contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (language == AppLanguage.BENGALI) "বাতিল" else "Cancel", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onConfirm,
                    colors = ButtonDefaults.buttonColors(containerColor = DakColors.DangerDeep, contentColor = Color.White),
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
            .background(DakColors.BgFeltDeep)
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
            color = DakColors.MintMuted,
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
                            color = DakColors.MintMuted,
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
                    .background(DakColors.BgFeltDeep)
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
                    color = DakColors.MintCream,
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
                        containerColor = DakColors.PanelMid,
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
                        contentColor = DakColors.OnGoldText,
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
    val sanitizedSelected = normalizeMatchTargetScore(selectedTarget)
    var customMode by remember { mutableStateOf(sanitizedSelected !in presets) }
    var customValue by remember {
        mutableIntStateOf(normalizeMatchTargetScore(if (sanitizedSelected !in presets) sanitizedSelected else 50))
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
        val normalized = normalizeMatchTargetScore(rawValue)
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
                        .background(if (active) DakColors.GoldBright else DakColors.BgFeltDeep)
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
                        color = if (active) DakColors.OnGoldText else Color.White,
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
                    .background(if (customMode) DakColors.GoldBright else DakColors.BgFeltDeep)
                    .border(
                        width = if (customMode) 1.4.dp else 1.dp,
                        color = if (customMode) DakColors.GoldBright else DakColors.GoldWarm.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(9.dp),
                    )
                    .clickable {
                        if (!customMode) {
                            customMode = true
                            val nextVal = normalizeMatchTargetScore(customValue)
                            customValue = nextVal
                            customInputText = nextVal.toString()
                        }
                    },
            ) {
                Text(
                    text = if (customMode) "${strings.customTargetLabel} ($customValue)" else strings.customTargetLabel,
                    color = if (customMode) DakColors.OnGoldText else DakColors.GoldSoft,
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
                    .background(DakColors.BgFeltDeep)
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
                            val nextVal = normalizeMatchTargetScore(customValue - 5)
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
                            val nextVal = normalizeMatchTargetScore(customValue + 5)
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
                    color = DakColors.MintMuted,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}


@Composable
fun TargetPointsModal(
    selectedTarget: Int,
    onSelectTarget: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalDakStrings.current
    var draftTarget by remember(selectedTarget) { mutableIntStateOf(normalizeMatchTargetScore(selectedTarget)) }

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
                    draftTarget = normalizeMatchTargetScore(newVal)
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
                    contentColor = DakColors.OnGoldText,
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
                    color = DakColors.SuccessSoft,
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
                    contentColor = DakColors.OnGoldText,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(text = strings.close, fontWeight = FontWeight.Black)
            }
        }
    }
}
