package com.barshon.dak.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.barshon.dak.engine.TeamId
import com.barshon.dak.network.RemoteAdConfig
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.theme.dakPressScale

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
                color = DakColors.MintSoft,
                fontSize = 11.5.sp,
            )
            Button(
                onClick = onResume,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = DakColors.OnGoldText,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(strings.resume, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
            Button(
                onClick = onSaveAndExit,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.PanelMid,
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
                    containerColor = DakColors.DangerDeep,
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
                color = DakColors.MintCream,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onResumeSaved,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = DakColors.OnGoldText,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text(strings.resumeSaved, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
            Button(
                onClick = onStartNew,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.PanelMid,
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
                .border(1.5.dp, DakColors.InfoBlue.copy(alpha = 0.8f), RoundedCornerShape(20.dp))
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
                color = DakColors.MintCream,
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onRejoin,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = DakColors.OnGoldText,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(40.dp),
            ) {
                Text("Rejoin Match", fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
            Button(
                onClick = onLeaveMatch,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.DangerDeep,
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
                .border(1.5.dp, DakColors.TimerRed.copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                .padding(18.dp),
        ) {
            Text(
                text = strings.leaveMatchTitle,
                color = DakColors.DangerSoft,
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                text = strings.leaveMatchConfirm,
                color = DakColors.MintCream,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DakColors.PanelMid,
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
                        containerColor = DakColors.DangerDeep,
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
                .border(1.5.dp, DakColors.TimerRed.copy(alpha = 0.75f), RoundedCornerShape(20.dp))
                .padding(18.dp),
        ) {
            Text(
                text = "Match Dismissed",
                color = DakColors.DangerSoft,
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                text = reason,
                color = DakColors.MintCream,
                fontSize = 12.5.sp,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onOk,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DakColors.GoldBright,
                    contentColor = DakColors.OnGoldText,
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
    remoteAd: RemoteAdConfig = RemoteAdConfig(),
    remoteAdBitmap: Bitmap? = null,
    onRematch: () -> Unit,
    onBackToHome: () -> Unit,
) {
    val borderAccent = if (localDidWin) DakColors.GoldBright else DakColors.TimerRed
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
                                color = DakColors.AccentYellow,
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
                                color = DakColors.AccentYellow,
                                startAngle = 90f,
                                sweepAngle = 180f,
                                useCenter = false,
                                topLeft = Offset(w * 0.08f, h * 0.20f),
                                size = Size(w * 0.22f, h * 0.28f),
                                style = Stroke(width = w * 0.08f, cap = StrokeCap.Round),
                            )
                            drawArc(
                                color = DakColors.AccentYellow,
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
                                color = DakColors.DangerSoft,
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
                        color = if (localDidWin) DakColors.GoldBright else DakColors.DangerSoft,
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
                    color = DakColors.MintMuted,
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
                        containerColor = DakColors.PanelMid,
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
                        contentColor = DakColors.OnGoldText,
                        disabledContainerColor = Color(0xFF1A4331),
                        disabledContentColor = DakColors.MintSoft,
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
    val accentColor = if (isForceUpdate) DakColors.TimerAmber else DakColors.GoldBright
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
                color = DakColors.MintCream,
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
                            containerColor = DakColors.PanelMid,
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
                        contentColor = DakColors.OnGoldText,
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

