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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlin.math.ceil
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.barshon.dak.engine.RoundHistoryEntry
import com.barshon.dak.engine.TeamId
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.theme.dakPressScale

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
                .border(2.dp, DakColors.InfoBlue.copy(alpha = 0.7f), RoundedCornerShape(20.dp)),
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
                                        contentColor = DakColors.OnGoldText,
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
                                            .border(1.dp, DakColors.InfoBlue.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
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
                                            containerColor = DakColors.DangerDeep,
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
                                    contentColor = DakColors.OnGoldText,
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
internal val USERNAME_REGEX = Regex("^[\\p{L}\\p{M}\\p{N} _\\-\\u200C\\u200D]*$")
internal const val MAX_USERNAME_LENGTH = 32

