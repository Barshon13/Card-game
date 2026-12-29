package com.barshon.dak.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.barshon.dak.engine.AppLanguage
import com.barshon.dak.engine.BidEntry
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakBotAi
import com.barshon.dak.engine.DakRules
import com.barshon.dak.engine.DakUiState
import com.barshon.dak.engine.DealFlight
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.LastCompletedTrick
import com.barshon.dak.engine.MatchMode
import com.barshon.dak.engine.RevealStage
import com.barshon.dak.engine.ScreenshotAlert
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.engine.TeamId
import com.barshon.dak.engine.TrickPlay
import com.barshon.dak.engine.TrickResolution
import com.barshon.dak.engine.TrumpState
import com.barshon.dak.network.AdManager
import com.barshon.dak.network.userMessage
import com.barshon.dak.ui.components.AnimatedBidStatusPill
import com.barshon.dak.ui.components.AvatarPortrait
import com.barshon.dak.ui.components.ChatReactionPill
import com.barshon.dak.ui.components.FlippingTrumpCard
import com.barshon.dak.ui.components.OpponentSeatBadge
import com.barshon.dak.ui.components.PlayingCardCanvas
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.components.PlusOneTrickBadge
import com.barshon.dak.ui.components.ReconnectingPill
import com.barshon.dak.ui.components.drawKingCrownEmblem
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.ThemePanelColors
import com.barshon.dak.ui.theme.tableThemeFeltColors
import com.barshon.dak.ui.theme.tableThemePanelColors
import com.barshon.dak.ui.theme.tableThemeRailColors
import com.barshon.dak.ui.theme.tableThemeTrimColor
import com.barshon.dak.ui.theme.dakPressScale
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun GameTableScreen(
    state: DakUiState,
    onBack: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenPause: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenScoreboard: () -> Unit,
    onBid: (Int) -> Unit,
    onPass: () -> Unit,
    onCardTap: (Card) -> Unit,
    onCardSwipePlay: (Card) -> Unit,
    onShowTrump: () -> Unit,
    onSendQuickChat: (String) -> Unit,
    rewardedUndoEnabled: Boolean = false,
    onRewardedOfflineUndo: () -> Unit = {},
    /** Item 9: false = deal/throw/sweep/hand animations are instant. */
    animationsEnabled: Boolean = true,
    /** Item 8: rewarded ads may be offered for a hint (same gate as undo). */
    rewardedHintEnabled: Boolean = false,
) {
    val context = LocalContext.current
    val strings = LocalDakStrings.current
    var lastTrickOpen by remember { mutableStateOf(false) }
    var quickChatOpen by remember { mutableStateOf(false) }

    val bottomSeat = state.localSeat
    val rightSeat = bottomSeat.nextRightSeat()
    val topSeat = rightSeat.nextRightSeat()
    val leftSeat = topSeat.nextRightSeat()

    // v21: floating-panel colours follow the active table theme (glass on
    // Liquid Glass, paper on Heritage/Minimal, neon-edged on Neon Night).
    val panelColors = remember(state.activeTableTheme) {
        tableThemePanelColors(state.activeTableTheme)
    }

    val localHand = state.hands[bottomSeat].orEmpty()
    val legalCardIds = remember(state.isHumanTrickTurn, localHand, state.leadSuit, state.trump, bottomSeat) {
        if (!state.isHumanTrickTurn) {
            localHand.map { it.id }.toSet()
        } else {
            DakRules.getLegalCards(localHand, state.leadSuit, state.trump, bottomSeat).map { it.id }.toSet()
        }
    }
    val canHumanShowTrump = remember(state.isHumanTrickTurn, localHand, state.leadSuit, state.trump) {
        state.isHumanTrickTurn &&
            DakRules.canTriggerShowTrump(localHand, state.leadSuit, state.trump)
    }

    // Item 8 (free): suggested bid during the human's bidding turn via
    // DakBotAi.suggestedBid (HARD quality, human's own 5 cards
    // only, no hidden information). Null amount = suggested pass.
    // Recomputed only when the auction inputs change.
    val showSuggestedBid = state.isHumanBiddingTurn && localHand.isNotEmpty()
    val suggestedBidAmount = remember(
        state.isHumanBiddingTurn,
        localHand,
        state.highestBid,
        state.highestBidder,
        state.isHumanAutoSevenMandatory,
        state.currentBidderIndex,
        state.cumulativePoints,
        state.matchTargetScore,
        bottomSeat,
    ) {
        if (!state.isHumanBiddingTurn || localHand.isEmpty()) {
            null
        } else {
            runCatching {
                DakBotAi.suggestedBid(
                    hand = localHand,
                    highestBid = state.highestBid,
                    mustAutoSeven = state.isHumanAutoSevenMandatory,
                    mySeat = bottomSeat,
                    highestBidderSeat = state.highestBidder,
                    bidTurnIndex = state.currentBidderIndex,
                    myTeamScore = state.cumulativePoints[bottomSeat.team] ?: 0,
                    opponentTeamScore = state.cumulativePoints[bottomSeat.team.opposite()] ?: 0,
                    targetScore = state.matchTargetScore,
                )
            }.getOrNull()
        }
    }

    // Item 8 (rewarded): one hint per human trick turn, offline only
    // (never an aid against human opponents). The hint is keyed to the
    // exact turn so it disappears as soon as the turn moves on, and a
    // second tap in the same turn cannot spend another ad.
    val hintTurnKey = "${state.roundNumber}-${state.trickNumber}-" +
        "${state.currentTrickPlays.size}-${localHand.size}"
    var grantedHint by remember { mutableStateOf<Pair<String, String>?>(null) }
    var grantedHintCardId by remember { mutableStateOf<String?>(null) }
    val activeHintText = grantedHint?.takeIf { it.first == hintTurnKey }?.second
    val activeHintCardId = if (activeHintText != null) grantedHintCardId else null
    // Latest state for the rewarded callback (fires after the ad).
    val latestState by rememberUpdatedState(state)
    val latestHintTurnKey by rememberUpdatedState(hintTurnKey)

    val isPrivateMode = state.matchMode == MatchMode.PRIVATE
    fun presenceFor(seat: SeatId): Boolean? {
        if (!isPrivateMode || seat == bottomSeat || seat !in state.remoteHumanSeats) return null
        return state.peerOnlineStatus[seat] ?: true
    }

    fun pingFor(seat: SeatId): Int? {
        if (!isPrivateMode || seat == bottomSeat || seat !in state.remoteHumanSeats) return null
        return state.peerPingMs[seat] ?: 65
    }

    fun teamTargetFor(team: TeamId): Int? =
        if (team == TeamId.X) state.teamXTarget else state.teamYTarget

    // Live 2-second floating bid/pass bubbles next to each player's avatar (works across Offline, Online & Bluetooth)
    val visibleBidBubbles = remember(state.roundNumber) { mutableStateMapOf<SeatId, BidEntry>() }
    val shownBidKeys = remember(state.roundNumber) { mutableSetOf<String>() }
    val bidExpiryScope = rememberCoroutineScope()
    // Overlay clear (v46): bid bubbles never linger into trick play
    // overlapping reactions/badges.
    LaunchedEffect(state.phase) {
        if (state.phase != GamePhase.BIDDING) visibleBidBubbles.clear()
    }
    LaunchedEffect(state.roundNumber, state.bids) {
        state.bids.forEach { (seat, entry) ->
            val bidKey = "${state.roundNumber}-${seat.name}-${entry.action.name}-${entry.amount}-${entry.isAutoSeven}"
            if (shownBidKeys.add(bidKey)) {
                visibleBidBubbles[seat] = entry
                bidExpiryScope.launch {
                    delay(2_000L)
                    if (visibleBidBubbles[seat] == entry) {
                        visibleBidBubbles.remove(seat)
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DakColors.BgDeepWood),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val isLargeScreen = maxWidth >= 840.dp && maxHeight >= 520.dp
            val isCompactWidth = maxWidth < 540.dp
            val isTallWindow = maxHeight > maxWidth
            // Oval table sits BELOW the 48.dp HUD row (TASK 1b): 52.dp top
            // padding on every form factor (was 48.dp compact / 8.dp
            // landscape, where the rail cut across the HUD buttons).
            val tableTopPad = 52.dp
            val tableBottomPad = when {
                isLargeScreen -> (maxHeight * 0.22f).coerceIn(96.dp, 128.dp)
                isCompactWidth -> 122.dp
                else -> (maxHeight * 0.23f).coerceIn(82.dp, 102.dp)
            }
            // TASK 1c: hand container spans from just right of the
            // bottom-left avatar pill (116.dp) to 12.dp from the right edge;
            // the fan is centred in that span and the overlap step shrinks
            // dynamically (see BottomPlayerHand) so all 13 cards fit without
            // touching the right edge. navigationBarsPadding + 14.dp bottom
            // keeps the whole card — bottom white border + inverted
            // bottom-right index — visible with zero clipping.
            val handBottomPad = 14.dp
            val selectTrumpBottomPad = tableBottomPad + 10.dp

        // Dedicated top HUD row (TASK 1b): ONE 48.dp row holding Back (<) on
        // the left and History / Score Pill / Info / Pause / Settings on the
        // right, so no HUD button ever overlaps or gets cut by the table
        // rail. The oval table below starts at tableTopPad = 52.dp. The
        // status-bar inset already comes from this container's
        // safeDrawing padding — an extra statusBarsPadding() here would
        // double it.
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .zIndex(40f),
        ) {
            HudCircleButton(
                icon = Icons.Rounded.ChevronLeft,
                contentDescription = strings.homeLabel,
                onClick = onBack,
                panelColors = panelColors,
            )

            // Single Unified Top-Right HUD Row (Zero overlap on every phone aspect ratio):
            // [History Icon] [Scoreboard Pill] [Chat Icon (if multiplayer)] [Privacy Shield (if online)] [Info Icon] [Pause Icon (if offline)] [Settings Icon]
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            // 1. Last-Trick History Icon
            val hasLastTrick = state.lastCompletedTrick != null
            val historyInteraction = remember { MutableInteractionSource() }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .dakPressScale(historyInteraction, enabled = hasLastTrick)
                    .size(44.dp)
                    .shadow(if (hasLastTrick) 5.dp else 0.dp, CircleShape)
                    .clip(CircleShape)
                    .background(
                        panelColors.fill.copy(
                            alpha = panelColors.fill.alpha * if (hasLastTrick) 1f else 0.55f,
                        ),
                    )
                    .border(
                        1.dp,
                        if (hasLastTrick) panelColors.border
                        else panelColors.border.copy(alpha = panelColors.border.alpha * 0.4f),
                        CircleShape,
                    )
                    .clickable(
                        interactionSource = historyInteraction,
                        indication = null,
                        enabled = hasLastTrick,
                    ) {
                        quickChatOpen = false
                        lastTrickOpen = !lastTrickOpen
                    },
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = strings.lastTrickLabel,
                    tint = if (hasLastTrick) panelColors.ink else panelColors.muted,
                    modifier = Modifier.size(17.dp),
                )
            }

            // 2. Scoreboard Pill (You+Partner | Opponents • Target N) —
            // v46: never bare X/Y, own team first in emerald, opponents
            // in rose, whichever seat/team the local player holds.
            val scoreboardInteraction = remember { MutableInteractionSource() }
            val scoreOwn = state.cumulativePoints[bottomSeat.team] ?: 0
            val scoreOpp = state.cumulativePoints[bottomSeat.team.opposite()] ?: 0
            val targetPts = state.matchTargetScore.coerceIn(15, 500)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .dakPressScale(scoreboardInteraction)
                    .height(44.dp)
                    .shadow(5.dp, RoundedCornerShape(50))
                    .clip(RoundedCornerShape(50))
                    .background(panelColors.fill)
                    .border(1.dp, panelColors.border, RoundedCornerShape(50))
                    .clickable(
                        interactionSource = scoreboardInteraction,
                        indication = null,
                        onClick = onOpenScoreboard,
                    )
                    .padding(horizontal = 10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = strings.scoreboardLabel,
                    tint = panelColors.accent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "You+Partner ${strings.num(scoreOwn)}",
                    color = Color(0xFF34D399),
                    style = DakTabularStyle,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
                Text(
                    text = "| Opp ${strings.num(scoreOpp)}",
                    color = Color(0xFFFB7185),
                    style = DakTabularStyle,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
                Text(
                    text = "(${strings.targetShortLabel} ${strings.num(targetPts)})",
                    color = panelColors.muted,
                    style = DakTabularStyle,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }

            // 3. Quick Chat Icon (if multiplayer)
            if (isPrivateMode && state.privateRoom.isConnected) {
                HudCircleButton(
                    icon = Icons.Rounded.ChatBubbleOutline,
                    contentDescription = strings.quickChatLabel,
                    onClick = {
                        lastTrickOpen = false
                        quickChatOpen = !quickChatOpen
                    },
                    panelColors = panelColors,
                )
            }

            // 4. Privacy Shield (if online)
            if (state.isOnlinePrivacyProtected) {
                val shieldInteraction = remember { MutableInteractionSource() }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .dakPressScale(shieldInteraction)
                        .size(44.dp)
                        .shadow(4.dp, CircleShape)
                        .clip(CircleShape)
                        .background(Color(0xFF06291A).copy(alpha = 0.90f))
                        .border(1.dp, DakColors.TimerGreen.copy(alpha = 0.72f), CircleShape)
                        .clickable(
                            interactionSource = shieldInteraction,
                            indication = null,
                        ) {
                            Toast.makeText(
                                context,
                                strings.privacyActiveToast,
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = strings.privacyActiveLabel,
                        tint = DakColors.SuccessSoft,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            // 5. Info Icon (Rules)
            HudCircleButton(
                icon = Icons.Rounded.Info,
                contentDescription = strings.rules,
                onClick = onOpenRules,
                panelColors = panelColors,
            )

            // 5b. 1-Time Offline Single-Player Undo (Rewarded Video Ad).
            // While ads are off / consent denied / no unit ID, the chip
            // still shows — honestly locked — instead of vanishing or
            // promising an ad that can never load.
            if (
                state.matchMode == MatchMode.OFFLINE &&
                state.phase == GamePhase.TRICK_PLAY &&
                state.canOfferOfflineRewardedUndo &&
                !rewardedUndoEnabled
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(DakColors.PanelSage)
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(15.dp))
                        .clickable {
                            Toast.makeText(
                                context,
                                strings.adUnavailable,
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        .padding(horizontal = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = strings.undoLockedLabel,
                        tint = DakColors.SageMuted,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = strings.undoLockedLabel,
                        color = DakColors.SageMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
            if (
                state.matchMode == MatchMode.OFFLINE &&
                state.phase == GamePhase.TRICK_PLAY &&
                state.canOfferOfflineRewardedUndo &&
                rewardedUndoEnabled
            ) {
                val undoInteraction = remember { MutableInteractionSource() }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .height(44.dp)
                        .dakPressScale(undoInteraction)
                        .shadow(4.dp, RoundedCornerShape(15.dp))
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF92400E), Color(0xFFB45309))
                            )
                        )
                        .border(1.dp, DakColors.GoldBright, RoundedCornerShape(15.dp))
                        .clickable(
                            interactionSource = undoInteraction,
                            indication = null,
                        ) {
                            val hostActivity = context as? Activity
                            AdManager.showRewardedAd(
                                activity = hostActivity,
                                onRewardEarned = {
                                    onRewardedOfflineUndo()
                                    Toast.makeText(
                                        context,
                                        strings.moveUndoneToast,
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
                        .padding(horizontal = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = strings.undoLabel,
                        tint = DakColors.GoldBright,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = strings.undoLabel,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }

            // 5c. Hint (Rewarded Video Ad), offline human trick turn
            // only. Locked chip when ads are off/consent denied (honest,
            // like undo); hidden once this turn's hint is granted so a
            // second ad cannot be spent on the same turn. Cooldown
            // (900s) + daily cap (8) are enforced inside AdManager; an
            // unavailable ad shows the specific reason and grants nothing.
            if (
                state.matchMode == MatchMode.OFFLINE &&
                state.phase == GamePhase.TRICK_PLAY &&
                state.isHumanTrickTurn &&
                activeHintText == null
            ) {
                val hintInteraction = remember { MutableInteractionSource() }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .height(44.dp)
                        .dakPressScale(hintInteraction, enabled = rewardedHintEnabled)
                        .shadow(4.dp, RoundedCornerShape(15.dp))
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            if (rewardedHintEnabled) {
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF92400E), Color(0xFFB45309))
                                )
                            } else {
                                Brush.horizontalGradient(
                                    listOf(DakColors.PanelSage, DakColors.PanelSage)
                                )
                            }
                        )
                        .border(
                            1.dp,
                            if (rewardedHintEnabled) {
                                DakColors.GoldBright
                            } else {
                                Color.White.copy(alpha = 0.25f)
                            },
                            RoundedCornerShape(15.dp),
                        )
                        .clickable(
                            interactionSource = hintInteraction,
                            indication = null,
                        ) {
                            if (!rewardedHintEnabled) {
                                Toast.makeText(
                                    context,
                                    strings.adUnavailable,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                val hostActivity = context as? Activity
                                AdManager.showRewardedAd(
                                    activity = hostActivity,
                                    onRewardEarned = {
                                        // Compute from the latest state:
                                        // the turn may have moved while
                                        // the ad played; only grant for
                                        // the turn the ad was tapped on.
                                        val s = latestState
                                        val hand = s.hands[s.localSeat].orEmpty()
                                        if (s.isHumanTrickTurn && hand.isNotEmpty()) {
                                          // Solver off the main thread (was jank).
                                          bidExpiryScope.launch {
                                            val hintedCard = withContext(Dispatchers.Default) {
                                              runCatching {
                                                DakBotAi.hintCard(
                                                    seat = s.localSeat,
                                                    hand = hand,
                                                    currentTrickPlays = s.currentTrickPlays,
                                                    leadSuit = s.leadSuit,
                                                    trump = s.trump,
                                                    callingTeam = s.highestBidder?.team,
                                                    trickNumber = s.trickNumber,
                                                    bidAmount = s.highestBid,
                                                    bidderSeat = s.highestBidder,
                                                    roundTricksWon = s.roundTricksWon,
                                                )
                                              }.getOrNull()
                                            }
                                            if (hintedCard != null) {
                                                grantedHintCardId = hintedCard.id
                                                grantedHint = latestHintTurnKey to
                                                    strings.hintCardLabel(hintedCard.shortName)
                                            } else if (
                                                DakRules.canTriggerShowTrump(
                                                    hand,
                                                    s.leadSuit,
                                                    s.trump,
                                                )
                                            ) {
                                                grantedHintCardId = null
                                                grantedHint = latestHintTurnKey to
                                                    strings.hintShowTrumpLabel
                                            }
                                          }
                                        }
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
                                            strings.adClosedNoUnlock,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                )
                            }
                        }
                        .padding(horizontal = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lightbulb,
                        contentDescription = if (rewardedHintEnabled) {
                            strings.hintLabel
                        } else {
                            strings.hintLockedLabel
                        },
                        tint = if (rewardedHintEnabled) {
                            DakColors.GoldBright
                        } else {
                            DakColors.SageMuted
                        },
                        modifier = Modifier.size(14.dp),
                    )
                    // Icon-only on compact widths so the HUD row (undo +
                    // hint + pause + settings) cannot overflow/clip.
                    if (!isCompactWidth) {
                        Text(
                            text = if (rewardedHintEnabled) {
                                strings.hintLabel
                            } else {
                                strings.hintLockedLabel
                            },
                            color = if (rewardedHintEnabled) Color.White else DakColors.SageMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
            }

            // 6. Pause Icon (if offline)
            if (state.matchMode == MatchMode.OFFLINE && state.phase != GamePhase.TITLE) {
                HudCircleButton(
                    icon = Icons.Rounded.Pause,
                    contentDescription = strings.pauseLabel,
                    onClick = onOpenPause,
                    panelColors = panelColors,
                )
            }

            // 7. Settings Icon
            HudCircleButton(
                icon = Icons.Rounded.Settings,
                contentDescription = strings.settings,
                onClick = onOpenSettings,
                panelColors = panelColors,
            )
            }
        }

        // High-Visibility Floating Anti-Cheat Screenshot Alert Banner (4 seconds)
        var renderedScreenshotAlert by remember { mutableStateOf<ScreenshotAlert?>(null) }
        if (state.screenshotAlert != null) {
            renderedScreenshotAlert = state.screenshotAlert
        }
        AnimatedVisibility(
            visible = state.screenshotAlert != null,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = tween(180)),
            exit = fadeOut(tween(220)) + scaleOut(targetScale = 0.94f, animationSpec = tween(220)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 52.dp)
                .zIndex(70f),
        ) {
            renderedScreenshotAlert?.let { alert ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .shadow(14.dp, RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(DakColors.DangerDeep, Color(0xFFB45309))
                            )
                        )
                        .border(1.5.dp, DakColors.DangerSoft, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = strings.screenshotToast(alert.username),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Expanded Oval Emerald-Green Felt Table with Mahogany Rim (all 3 opponents + Trump Slot + Pills inside)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = tableTopPad, bottom = tableBottomPad),
            contentAlignment = Alignment.Center,
        ) {
            val maxTableWidth = if (isLargeScreen) 980.dp else 840.dp
            val maxTableHeight = when {
                isLargeScreen -> 540.dp
                isTallWindow -> 480.dp
                else -> 430.dp
            }
            val tableWidth = minOf(maxWidth * 0.94f, maxTableWidth)
            val idealHeightRatio = if (isTallWindow) 0.86f else 0.62f
            val tableHeight = minOf(
                maxHeight,
                maxTableHeight,
                (tableWidth * idealHeightRatio).coerceAtLeast(220.dp),
            )
            val sideCornerPad = (tableWidth * 0.105f).coerceIn(44.dp, 92.dp)

            Box(
                modifier = Modifier
                    .width(tableWidth)
                    .height(tableHeight),
            ) {
                // Mahogany Rim + Theme Oval Felt + Subtle Q-K-A Watermark rendered on Canvas
                EmeraldFeltTableCanvas(
                    tableTheme = state.activeTableTheme,
                    modifier = Modifier.fillMaxSize(),
                )

                // Inner Felt Container (padded inside the 14dp mahogany rim + stitch line)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                ) {
                    // 1. TOP-LEFT INNER FELT: Hidden / Exact Revealed Trump Card Slot
                    // Responsively inset so it sits 100% inside the green felt,
                    // completely clear of the curved mahogany border and the left avatar!
                    TopLeftTrumpSlot(
                        panelColors = panelColors,
                        trump = state.trump,
                        localSeat = bottomSeat,
                        isHumanHideTrumpTurn = state.isHumanHideTrumpTurn,
                        canShowTrump = canHumanShowTrump,
                        onShowTrump = onShowTrump,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = sideCornerPad, top = 8.dp)
                            .zIndex(30f),
                    )

                    // 2. TOP OPPONENT: Centered cleanly inside top inner edge of felt (partner seat in Dak 2v2)
                    OpponentSeatBadge(
                        seat = topSeat,
                        playerName = state.playerNames[topSeat]?.takeIf { it.isNotBlank() } ?: "Bot",
                        avatarBase64 = state.seatAvatarBase64[topSeat],
                        isDealer = state.dealerSeat == topSeat,
                        isActiveTurn = state.activeTurnSeat == topSeat,
                        teamTricksWon = state.roundTricksWon[topSeat.team] ?: 0,
                        teamTarget = teamTargetFor(topSeat.team),
                        bidEntry = visibleBidBubbles[topSeat],
                        showBidBubble = visibleBidBubbles[topSeat] != null,
                        turnTimer = state.turnTimer?.takeIf { it.seat == topSeat },
                        reaction = state.seatReactions[topSeat],
                        isOnline = presenceFor(topSeat),
                        reconnectDeadlineMs = state.peerDisconnectDeadlinesMs[topSeat] ?: 0L,
                        pingMs = pingFor(topSeat),
                        isPaused = state.isPaused,
                        showPlusOneBadge = state.trickResolution?.sweeping == true && state.trickResolution.winnerSeat == topSeat,
                        isPartner = true,
                        isTopSeat = true,
                        isLeftSeat = false,
                        panelColors = panelColors,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 4.dp)
                            .zIndex(28f),
                    )

                    // 3. LEFT OPPONENT: Vertically centered inside left inner edge of felt
                    OpponentSeatBadge(
                        seat = leftSeat,
                        playerName = state.playerNames[leftSeat]?.takeIf { it.isNotBlank() } ?: "Bot",
                        avatarBase64 = state.seatAvatarBase64[leftSeat],
                        isDealer = state.dealerSeat == leftSeat,
                        isActiveTurn = state.activeTurnSeat == leftSeat,
                        teamTricksWon = state.roundTricksWon[leftSeat.team] ?: 0,
                        teamTarget = teamTargetFor(leftSeat.team),
                        bidEntry = visibleBidBubbles[leftSeat],
                        showBidBubble = visibleBidBubbles[leftSeat] != null,
                        turnTimer = state.turnTimer?.takeIf { it.seat == leftSeat },
                        reaction = state.seatReactions[leftSeat],
                        isOnline = presenceFor(leftSeat),
                        reconnectDeadlineMs = state.peerDisconnectDeadlinesMs[leftSeat] ?: 0L,
                        pingMs = pingFor(leftSeat),
                        isPaused = state.isPaused,
                        showPlusOneBadge = state.trickResolution?.sweeping == true && state.trickResolution.winnerSeat == leftSeat,
                        isPartner = false,
                        isTopSeat = false,
                        isLeftSeat = true,
                        panelColors = panelColors,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 8.dp)
                            .zIndex(28f),
                    )

                    // 4. RIGHT OPPONENT: Vertically centered inside right inner edge of felt
                    OpponentSeatBadge(
                        seat = rightSeat,
                        playerName = state.playerNames[rightSeat]?.takeIf { it.isNotBlank() } ?: "Bot",
                        avatarBase64 = state.seatAvatarBase64[rightSeat],
                        isDealer = state.dealerSeat == rightSeat,
                        isActiveTurn = state.activeTurnSeat == rightSeat,
                        teamTricksWon = state.roundTricksWon[rightSeat.team] ?: 0,
                        teamTarget = teamTargetFor(rightSeat.team),
                        bidEntry = visibleBidBubbles[rightSeat],
                        showBidBubble = visibleBidBubbles[rightSeat] != null,
                        turnTimer = state.turnTimer?.takeIf { it.seat == rightSeat },
                        reaction = state.seatReactions[rightSeat],
                        isOnline = presenceFor(rightSeat),
                        reconnectDeadlineMs = state.peerDisconnectDeadlinesMs[rightSeat] ?: 0L,
                        pingMs = pingFor(rightSeat),
                        isPaused = state.isPaused,
                        showPlusOneBadge = state.trickResolution?.sweeping == true && state.trickResolution.winnerSeat == rightSeat,
                        isPartner = false,
                        isTopSeat = false,
                        isLeftSeat = false,
                        panelColors = panelColors,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 8.dp)
                            .zIndex(28f),
                    )

                    // 5. CENTER STAGE: Dealing Flights + Spaced 4-Card Cross Cluster + Live Crown + 3D Reveal Flip
                    CenterTrickStage(
                        phase = state.phase,
                        localSeat = bottomSeat,
                        remainingDeckCount = state.remainingDeckCount,
                        dealFlights = state.dealFlights,
                        centerTrickCards = state.centerTrickCards,
                        currentTrickPlays = state.currentTrickPlays,
                        trump = state.trump,
                        trickResolution = state.trickResolution,
                        teamNames = state.teamNames,
                        localTeam = bottomSeat.team,
                        animationsEnabled = animationsEnabled,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // 6. DEAD-CENTER LUXURY CASINO BIDDING BAR (7..13 & PASS)
                    AnimatedVisibility(
                        visible = state.isHumanBiddingTurn,
                        enter = fadeIn(tween(180)) + scaleIn(
                            initialScale = 0.88f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        ),
                        exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.90f),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .zIndex(35f),
                    ) {
                        val bidderDisplayName = state.highestBidder?.let { bidder ->
                            if (bidder == bottomSeat) {
                                state.playerNames[bidder]?.takeIf { it.isNotBlank() && it != "You" }
                                    ?: state.localPlayerName.ifBlank { "You" }
                            } else {
                                state.playerNames[bidder]?.takeIf { it.isNotBlank() } ?: "Bot"
                            }
                        }
                        BiddingPanel(
                            panelColors = panelColors,
                            highestBid = state.highestBid,
                            highestBidderName = bidderDisplayName,
                            isAutoSevenMandatory = state.isHumanAutoSevenMandatory,
                            suggestedBidAmount = suggestedBidAmount,
                            suggestedPass = showSuggestedBid && suggestedBidAmount == null,
                            onBid = onBid,
                            onPass = onPass,
                        )
                    }

                    // 6b. Guest move in flight: the bid panel and card input hide
                    // while waiting for the host (isHuman*Turn is false), so show
                    // the send state in the same spot instead of a dead table.
                    AnimatedVisibility(
                        visible = state.isWaitingForHostAck && isPrivateMode && state.privateRoom.isConnected,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(140)),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .zIndex(35f),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(panelColors.fill)
                                .border(1.dp, panelColors.accent, RoundedCornerShape(50))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = strings.sendingMove,
                                color = panelColors.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Minimal Golden `Select Trump` Pill with vector Lock icon during human Hidden Trump selection
        AnimatedVisibility(
            visible = state.isHumanHideTrumpTurn,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = selectTrumpBottomPad)
                .zIndex(36f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(panelColors.fill)
                    .border(1.dp, panelColors.accent, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = strings.selectTrumpLabel,
                    tint = panelColors.accent,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = strings.selectTrumpLabel,
                    color = panelColors.ink,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Granted hint pill (item 8): shown only for the exact turn it
        // was earned on; the hinted card is also lifted/glowing in hand.
        if (activeHintText != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = selectTrumpBottomPad)
                    .zIndex(37f)
                    .clip(RoundedCornerShape(50))
                    .background(panelColors.fill)
                    .border(1.dp, DakColors.GoldBright, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lightbulb,
                    contentDescription = activeHintText,
                    tint = DakColors.GoldBright,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = activeHintText,
                    color = panelColors.ink,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // BOTTOM-LEFT: User Avatar Pill + Isolated 20s TurnTimerRing + minimal `YOUR TURN` pill + +1 trick badge
        Column(
            horizontalAlignment = Alignment.Start,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = 12.dp)
                .zIndex(38f),
        ) {
            ChatReactionPill(reaction = state.seatReactions[bottomSeat])
            AnimatedBidStatusPill(bidEntry = visibleBidBubbles[bottomSeat], bottomSpacer = true)
            val showYourTurn = state.activeTurnSeat == bottomSeat &&
                !state.isHumanHideTrumpTurn &&
                state.phase != GamePhase.BIDDING
            AnimatedVisibility(
                visible = showYourTurn,
                enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.88f),
                exit = fadeOut(tween(120)),
            ) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 3.dp, start = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(DakColors.GoldBright)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = strings.yourTurn,
                        color = DakColors.OnGoldText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                    )
                }
            }

            if (isPrivateMode && state.peerOnlineStatus[bottomSeat] == false) {
                ReconnectingPill(deadlineMs = state.peerDisconnectDeadlinesMs[bottomSeat] ?: 0L)
                Spacer(modifier = Modifier.height(3.dp))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(DakColors.PanelDarkAlpha)
                        .border(
                            width = 1.dp,
                            color = if (state.activeTurnSeat == bottomSeat) DakColors.GoldBright
                            else DakColors.GoldWarm.copy(alpha = 0.50f),
                            shape = RoundedCornerShape(50),
                        )
                        .padding(start = 3.dp, end = 12.dp, top = 3.dp, bottom = 3.dp),
                ) {
                    AvatarPortrait(
                        seat = bottomSeat,
                        avatarIndex = state.avatarIndex,
                        avatarBase64 = state.seatAvatarBase64[bottomSeat] ?: state.localAvatarBase64,
                        isActiveTurn = state.activeTurnSeat == bottomSeat,
                        size = 30.dp,
                        turnTimer = state.turnTimer?.takeIf { it.seat == bottomSeat },
                        isPaused = state.isPaused,
                        showDealerBadge = state.dealerSeat == bottomSeat,
                        isOnline = if (isPrivateMode && state.peerOnlineStatus[bottomSeat] == false) false else null,
                    )
                    Column {
                        Text(
                            text = state.playerNames[bottomSeat]?.takeIf { it.isNotBlank() && it != "You" }
                                ?: state.localPlayerName,
                            color = Color(0xFFFFF6DC),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 78.dp),
                        )
                        run {
                            val target = teamTargetFor(bottomSeat.team)
                            Text(
                                text = if (target != null) {
                                    "You • ${strings.num(state.roundTricksWon[bottomSeat.team] ?: 0)}/${strings.num(target)}"
                                } else {
                                    "You"
                                },
                                color = DakColors.MintSoft,
                                style = DakTabularStyle,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                PlusOneTrickBadge(
                    visible = state.trickResolution?.sweeping == true && state.trickResolution.winnerSeat == bottomSeat,
                )
            }
        }

        // Last Trick Floating Popover anchored cleanly beneath unified top-right HUD
        AnimatedVisibility(
            visible = lastTrickOpen && state.lastCompletedTrick != null,
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.92f, animationSpec = tween(150)),
            exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.92f, animationSpec = tween(130)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 52.dp, end = 12.dp)
                .zIndex(62f),
        ) {
            state.lastCompletedTrick?.let { lt ->
                LastTrickFloatingCard(
                    lastTrick = lt,
                    playerNames = state.playerNames,
                    onClose = { lastTrickOpen = false },
                )
            }
        }

        // Classic 1-Tap Quick Chat Popup (Online & Bluetooth)
        AnimatedVisibility(
            visible = isPrivateMode && state.privateRoom.isConnected && quickChatOpen,
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.92f, animationSpec = tween(150)),
            exit = fadeOut(tween(130)) + scaleOut(targetScale = 0.92f, animationSpec = tween(130)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 52.dp, end = 12.dp)
                .zIndex(62f),
        ) {
            QuickChatPopup(
                appLanguage = state.appLanguage,
                onSelectPhrase = { phrase ->
                    quickChatOpen = false
                    onSendQuickChat(phrase)
                },
                onClose = { quickChatOpen = false },
            )
        }

        // ISOLATED BOTTOM 13-CARD FANNED HAND (never receives timer ticks -> 0 timer recompositions)
        BottomPlayerHand(
            cards = localHand,
            selectedCardId = state.selectedCardId,
            legalCardIds = legalCardIds,
            isTrickPlayPhase = state.phase == GamePhase.TRICK_PLAY,
            isHumanTrickTurn = state.isHumanTrickTurn,
            isHumanHideTrumpTurn = state.isHumanHideTrumpTurn,
            hintCardId = activeHintCardId,
            animationsEnabled = animationsEnabled,
            onCardTap = onCardTap,
            onCardSwipePlay = onCardSwipePlay,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 116.dp, end = 12.dp, bottom = handBottomPad)
                .zIndex(34f),
        )
        }
    }
}

@Composable
private fun QuickChatPopup(
    appLanguage: AppLanguage = AppLanguage.ENGLISH,
    onSelectPhrase: (String) -> Unit,
    onClose: () -> Unit,
) {
    val strings = LocalDakStrings.current
    var chatLang by remember(appLanguage) { mutableStateOf(appLanguage) }
    val activeReactions = if (chatLang == AppLanguage.BENGALI) {
        DakRules.QUICK_CHAT_REACTIONS_BENGALI
    } else {
        DakRules.QUICK_CHAT_REACTIONS
    }

    Column(
        modifier = Modifier
            .width(304.dp)
            .shadow(16.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xEB051B12))
            .border(1.2.dp, DakColors.GoldWarm.copy(alpha = 0.70f), RoundedCornerShape(16.dp))
            .padding(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = strings.quickChatTitle,
                color = DakColors.GoldSoft,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .border(0.8.dp, DakColors.GoldWarm.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(2.dp),
                ) {
                    listOf(
                        AppLanguage.ENGLISH to "EN",
                        AppLanguage.BENGALI to "বাংলা",
                    ).forEach { (lang, label) ->
                        val selected = chatLang == lang
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) DakColors.GoldBright else Color.Transparent)
                                .clickable { chatLang = lang }
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = label,
                                color = if (selected) DakColors.OnGoldText else Color.White.copy(alpha = 0.85f),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clickable(onClick = onClose)
                        .semantics { contentDescription = strings.close; role = Role.Button },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            activeReactions.chunked(2).forEach { rowPhrases ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    rowPhrases.forEach { phrase ->
                        val interaction = remember { MutableInteractionSource() }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .dakPressScale(interaction, pressedScale = 0.96f)
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.42f), RoundedCornerShape(10.dp))
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                ) { onSelectPhrase(phrase) }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = phrase,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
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

@Composable
private fun EmeraldFeltTableCanvas(
    tableTheme: TableTheme = TableTheme.LIQUID_GLASS,
    modifier: Modifier = Modifier,
) {
    // Four-stop felt per theme (see tableThemeFeltColors): the extra deep edge
    // stop feeds the vignette so the felt reads worn at the rim, not flat.
    val feltColors = remember(tableTheme) { tableThemeFeltColors(tableTheme) }
    val railColors = remember(tableTheme) { tableThemeRailColors(tableTheme) }
    val trimColor = remember(tableTheme) { tableThemeTrimColor(tableTheme) }
    Canvas(modifier = modifier) {
        val outerRadius = size.height * 0.34f
        // Outer drop shadow beneath sculpted rail
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.56f),
            topLeft = Offset(0f, 8.dp.toPx()),
            size = size,
            cornerRadius = CornerRadius(outerRadius, outerRadius),
        )
        // Sculpted theme rail (mahogany / gold / platinum / rose-gold per theme)
        drawRoundRect(
            brush = Brush.verticalGradient(railColors),
            cornerRadius = CornerRadius(outerRadius, outerRadius),
        )
        // Warm side light playing across the rail so the wood is not one flat slab
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color(0xFFFFE9B0).copy(alpha = 0.07f),
                    Color.Transparent,
                )
            ),
            cornerRadius = CornerRadius(outerRadius, outerRadius),
        )
        // Subtle top specular wood highlight
        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.20f),
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.24f),
                )
            ),
            cornerRadius = CornerRadius(outerRadius, outerRadius),
            style = Stroke(width = 2.dp.toPx()),
        )
        // Warm outer gold trim
        drawRoundRect(
            color = trimColor.copy(alpha = 0.48f),
            cornerRadius = CornerRadius(outerRadius, outerRadius),
            style = Stroke(width = 1.2.dp.toPx()),
        )

        // Layered radial felt gradient matching active TableTheme
        val rimPad = 9.dp.toPx()
        val innerSize = Size(size.width - rimPad * 2, size.height - rimPad * 2)
        val innerRadius = innerSize.height * 0.33f
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = feltColors,
                center = Offset(size.width / 2f, size.height / 2f),
                radius = size.width * 0.54f,
            ),
            topLeft = Offset(rimPad, rimPad),
            size = innerSize,
            cornerRadius = CornerRadius(innerRadius, innerRadius),
        )
        // Hand-worn vignette: light pools slightly above centre and the rims
        // fall off darker, so the felt never reads as a flat perfect radial.
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.10f),
                    Color.Black.copy(alpha = 0.30f),
                ),
                center = Offset(size.width / 2f, size.height * 0.44f),
                radius = size.width * 0.62f,
            ),
            topLeft = Offset(rimPad, rimPad),
            size = innerSize,
            cornerRadius = CornerRadius(innerRadius, innerRadius),
        )
        // Felt grain: a fixed seeded speckle so the surface has cloth texture.
        // The seeded Random is recreated on every draw, so the dots never flicker.
        val grain = Random(20261209)
        val grainCount = 90
        repeat(grainCount) { i ->
            val gx = rimPad + grain.nextFloat() * innerSize.width
            val gy = rimPad + grain.nextFloat() * innerSize.height
            val gDot = 1.6f + grain.nextFloat() * 1.6f
            drawCircle(
                color = if (i % 2 == 0) Color.White.copy(alpha = 0.022f) else Color.Black.copy(alpha = 0.030f),
                radius = gDot,
                center = Offset(gx, gy),
            )
        }
        // Hand-stitched dashed seam instead of a machine-perfect solid pinstripe
        val stitchPad = rimPad + 5.dp.toPx()
        drawRoundRect(
            color = trimColor.copy(alpha = 0.50f),
            topLeft = Offset(stitchPad, stitchPad),
            size = Size(size.width - stitchPad * 2, size.height - stitchPad * 2),
            cornerRadius = CornerRadius(innerRadius - 3.dp.toPx(), innerRadius - 3.dp.toPx()),
            style = Stroke(
                width = 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 6f), 0f),
            ),
        )
        // Corner filigree accents for premium themes — small gold L-flourishes
        // with a dot at each corner, marking the VIP felt without touching play.
        if (tableTheme.isPremium) {
            val filigreePad = stitchPad + 5.dp.toPx()
            val filigreeLen = 13.dp.toPx()
            val filigreeColor = trimColor.copy(alpha = 0.70f)
            val strokeW = 1.4.dp.toPx()
            val w = size.width
            val h = size.height
            // Top-left
            drawLine(filigreeColor, Offset(filigreePad, filigreePad + filigreeLen), Offset(filigreePad, filigreePad), strokeWidth = strokeW)
            drawLine(filigreeColor, Offset(filigreePad, filigreePad), Offset(filigreePad + filigreeLen, filigreePad), strokeWidth = strokeW)
            // Top-right
            drawLine(filigreeColor, Offset(w - filigreePad - filigreeLen, filigreePad), Offset(w - filigreePad, filigreePad), strokeWidth = strokeW)
            drawLine(filigreeColor, Offset(w - filigreePad, filigreePad), Offset(w - filigreePad, filigreePad + filigreeLen), strokeWidth = strokeW)
            // Bottom-left
            drawLine(filigreeColor, Offset(filigreePad, h - filigreePad - filigreeLen), Offset(filigreePad, h - filigreePad), strokeWidth = strokeW)
            drawLine(filigreeColor, Offset(filigreePad, h - filigreePad), Offset(filigreePad + filigreeLen, h - filigreePad), strokeWidth = strokeW)
            // Bottom-right
            drawLine(filigreeColor, Offset(w - filigreePad - filigreeLen, h - filigreePad), Offset(w - filigreePad, h - filigreePad), strokeWidth = strokeW)
            drawLine(filigreeColor, Offset(w - filigreePad, h - filigreePad), Offset(w - filigreePad, h - filigreePad - filigreeLen), strokeWidth = strokeW)
            // Corner dots
            drawCircle(filigreeColor, radius = 1.6.dp.toPx(), center = Offset(filigreePad, filigreePad))
            drawCircle(filigreeColor, radius = 1.6.dp.toPx(), center = Offset(w - filigreePad, filigreePad))
            drawCircle(filigreeColor, radius = 1.6.dp.toPx(), center = Offset(filigreePad, h - filigreePad))
            drawCircle(filigreeColor, radius = 1.6.dp.toPx(), center = Offset(w - filigreePad, h - filigreePad))
        }
        // Heritage alpana: two hand-dotted rows (brass + warm paper,
        // slightly uneven size/alpha) along the inner top and bottom edges.
        if (tableTheme == TableTheme.HERITAGE) {
            val alpana = Random(20261211)
            val dotStep = 26.dp.toPx()
            val insetX = stitchPad + 10.dp.toPx()
            val topY = stitchPad + 7.dp.toPx()
            val bottomY = size.height - stitchPad - 7.dp.toPx()
            var dotX = insetX
            var dotIndex = 0
            while (dotX < size.width - insetX) {
                val isBrass = dotIndex % 2 == 0
                val dotColor = if (isBrass) Color(0xFFD9A441) else Color(0xFFFAF5E9)
                val dotRadius = (if (isBrass) 2.1f else 1.4f) + alpana.nextFloat() * 0.7f
                val dotAlpha = 0.55f + alpana.nextFloat() * 0.35f
                drawCircle(
                    color = dotColor.copy(alpha = dotAlpha),
                    radius = dotRadius.dp.toPx(),
                    center = Offset(dotX, topY + (alpana.nextFloat() - 0.5f) * 2f),
                )
                drawCircle(
                    color = dotColor.copy(alpha = dotAlpha),
                    radius = dotRadius.dp.toPx(),
                    center = Offset(dotX, bottomY + (alpana.nextFloat() - 0.5f) * 2f),
                )
                dotX += dotStep
                dotIndex++
            }
        }
    }
}

/**
 * Top-Left Inner Felt Trump Slot:
 * - Animated spring vault arrival when a card is hidden as trump.
 * - While hidden: Locked blue card-back + `Show` button (when legal) or `Peek` for human bidder.
 * - Once revealed: Performs crisp 180° Y-axis 3D flip (`cameraDistance = 12f * density`) with golden burst ring,
 *   permanently displaying the exact face-up hidden trump card until the round finishes.
 */
@Composable
private fun TopLeftTrumpSlot(
    panelColors: ThemePanelColors,
    trump: TrumpState,
    localSeat: SeatId,
    isHumanHideTrumpTurn: Boolean,
    canShowTrump: Boolean,
    onShowTrump: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalDakStrings.current
    var peekingOwnTrump by remember(trump.hiddenCard?.id, trump.isRevealed) { mutableStateOf(false) }

    val canHumanPeek = !trump.isRevealed &&
        trump.hiddenCard != null &&
        trump.hiddenCard.id != "hidden-masked" &&
        trump.hiddenBy == localSeat &&
        trump.cardInCenterSlot

    val visible = (trump.isRevealed && trump.hiddenCard != null && trump.hiddenCard.id != "hidden-masked") ||
        (trump.hiddenCard != null && trump.cardInCenterSlot) ||
        isHumanHideTrumpTurn

    if (!visible) return

    // Smooth spring vault arrival when trump is first placed
    val entryScale = remember(trump.hiddenCard?.id) { Animatable(0.65f) }
    LaunchedEffect(trump.hiddenCard?.id) {
        entryScale.snapTo(0.65f)
        entryScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
            ),
        )
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.graphicsLayer {
            scaleX = entryScale.value
            scaleY = entryScale.value
        },
    ) {
        when {
            trump.isRevealed && trump.hiddenCard != null && trump.hiddenCard.id != "hidden-masked" -> {
                var flipToFaceUp by remember(trump.hiddenCard.id) {
                    mutableStateOf(trump.revealStage == RevealStage.RETURNED)
                }
                LaunchedEffect(trump.hiddenCard.id, trump.isRevealed) {
                    flipToFaceUp = true
                }
                FlippingTrumpCard(
                    card = trump.hiddenCard,
                    isFaceUp = flipToFaceUp,
                    width = 38.dp,
                    height = 54.dp,
                    showRevealBurst = true,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(panelColors.fill)
                        .border(1.dp, panelColors.accent.copy(alpha = 0.85f), RoundedCornerShape(50))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = strings.trumpLabel,
                        color = panelColors.ink,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                        maxLines = 1,
                    )
                }
            }
            trump.hiddenCard != null && trump.cardInCenterSlot -> {
                FlippingTrumpCard(
                    card = trump.hiddenCard,
                    isFaceUp = canHumanPeek && peekingOwnTrump,
                    width = 38.dp,
                    height = 54.dp,
                    onClick = if (canHumanPeek) ({ peekingOwnTrump = !peekingOwnTrump }) else null,
                )
                if (canShowTrump) {
                    Spacer(modifier = Modifier.height(3.dp))
                    val showInteraction = remember { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .dakPressScale(showInteraction)
                            .shadow(6.dp, RoundedCornerShape(50))
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.verticalGradient(listOf(DakColors.GoldSoft, DakColors.GoldWarm))
                            )
                            .clickable(
                                interactionSource = showInteraction,
                                indication = null,
                                onClick = onShowTrump,
                            )
                            .height(44.dp)
                            .padding(horizontal = 12.dp, vertical = 2.5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = strings.showTrumpLabel,
                            tint = DakColors.OnGoldText,
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            text = strings.showTrumpLabel,
                            color = DakColors.OnGoldText,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                } else if (canHumanPeek) {
                    Spacer(modifier = Modifier.height(2.dp))
                    val peekInteraction = remember { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .dakPressScale(peekInteraction)
                            .clip(RoundedCornerShape(50))
                            .background(panelColors.fill)
                            .border(1.dp, panelColors.border, RoundedCornerShape(50))
                            .clickable(
                                interactionSource = peekInteraction,
                                indication = null,
                            ) { peekingOwnTrump = !peekingOwnTrump }
                            .height(44.dp)
                            .padding(horizontal = 10.dp, vertical = 1.5.dp),
                    ) {
                        Icon(
                            imageVector = if (peekingOwnTrump) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (peekingOwnTrump) strings.hideLabel else strings.peekLabel,
                            tint = panelColors.ink,
                            modifier = Modifier.size(9.5.dp),
                        )
                        Text(
                            text = if (peekingOwnTrump) strings.hideLabel else strings.peekLabel,
                            color = panelColors.ink,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            isHumanHideTrumpTurn -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 38.dp, height = 54.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(panelColors.fill)
                        .border(1.dp, panelColors.accent, RoundedCornerShape(7.dp)),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = strings.selectTrumpLabel,
                            tint = panelColors.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = strings.trumpLabel,
                            color = panelColors.ink,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Hardware-accelerated center play stage:
 * - 3D stacked dealing deck + curved parabolic 5-4-4 dealing flights (`graphicsLayer`)
 * - Spaced 4-card cross layout (`54dp × 76dp`) with realistic 3D throw trajectories from each player's seat
 * - Breathing golden aura + bobbing crown (`👑`) on the live winning card
 * - 3D `rotationY` Show Trump center reveal animation with golden shockwave
 * - "+1 [Winning Team]" badge & two-stage gather-and-sweep animation toward the winner
 */
@Composable
private fun CenterTrickStage(
    phase: GamePhase,
    localSeat: SeatId,
    remainingDeckCount: Int,
    dealFlights: List<DealFlight>,
    centerTrickCards: Map<Int, Card>,
    currentTrickPlays: List<TrickPlay>,
    trump: TrumpState,
    trickResolution: TrickResolution?,
    teamNames: Map<TeamId, String>,
    localTeam: TeamId = TeamId.X,
    animationsEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val isDealing = phase == GamePhase.DEALING_WAVE_1 ||
        phase == GamePhase.DEALING_WAVE_2 ||
        phase == GamePhase.DEALING_WAVE_3

    // Strictly 1 card per seatIndex (0..3), never allowing duplicate cards stacked on the same seat
    val deduplicatedPlays = remember(centerTrickCards, currentTrickPlays) {
        if (centerTrickCards.isNotEmpty()) {
            centerTrickCards.entries
                .sortedBy { it.key }
                .map { (seatIdx, card) -> TrickPlay(SeatId.fromIndex(seatIdx), card) }
        } else {
            currentTrickPlays.distinctBy { it.seat.seatIndex }
        }
    }

    val activeTrumpSuit = if (trump.isRevealed) {
        trump.suit ?: trump.hiddenCard?.takeIf { it.id != "hidden-masked" }?.suit
    } else {
        null
    }
    val liveWinnerCardId = remember(currentTrickPlays, deduplicatedPlays, activeTrumpSuit, trickResolution) {
        trickResolution?.winningCardId
            ?: DakRules.determineTrickWinner(
                if (currentTrickPlays.isNotEmpty()) currentTrickPlays else deduplicatedPlays,
                activeTrumpSuit,
            )?.card?.id
    }

    // Continuous 60fps breathing pulse for the live winning card's golden crown & halo
    val infiniteTransition = rememberInfiniteTransition(label = "winner_pulse")
    val crownBobDp by infiniteTransition.animateFloat(
        initialValue = -12f,
        targetValue = -16f,
        animationSpec = infiniteRepeatable(
            animation = tween(580, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "crown_bob",
    )
    val winnerGlowPulse by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "winner_glow_pulse",
    )

    fun relativeVisualSeat(seat: SeatId): SeatId {
        val right = localSeat.nextRightSeat()
        val top = right.nextRightSeat()
        return when (seat) {
            localSeat -> SeatId.SOUTH
            right -> SeatId.EAST
            top -> SeatId.NORTH
            else -> SeatId.WEST
        }
    }

    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = modifier,
    ) {
        val crossDx = (maxWidth.value * 0.088f).coerceIn(44f, 62f)
        val crossDy = (maxHeight.value * 0.115f).coerceIn(26f, 38f)
        val throwDx = (maxWidth.value * 0.36f).coerceIn(175f, 250f)
        val throwDyTop = (maxHeight.value * 0.44f).coerceIn(105f, 140f)
        val throwDyBottom = (maxHeight.value * 0.54f).coerceIn(130f, 170f)

        // Subtle center felt Q K A watermark — ONLY on an empty felt
        // (v46): it used to ghost through trick cards and the +1 badge.
        AnimatedVisibility(
            visible = deduplicatedPlays.isEmpty() && trickResolution == null && !isDealing,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(120)),
        ) {
            Text(
                text = "Q  K  A",
                color = Color(0xFFE9FFF3).copy(alpha = 0.07f),
                fontSize = 36.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 6.sp,
                maxLines = 1,
            )
        }

        // Central 3D stacked dealing deck + curved GPU flying deal cards
        if (isDealing && remainingDeckCount > 0) {
            Box(contentAlignment = Alignment.Center) {
                // Bottom & middle deck thickness layers
                PlayingCardCanvas(
                    faceDown = true,
                    compact = true,
                    width = 48.dp,
                    height = 68.dp,
                    modifier = Modifier.offset(x = 3.dp, y = 3.dp),
                )
                PlayingCardCanvas(
                    faceDown = true,
                    compact = true,
                    width = 48.dp,
                    height = 68.dp,
                    modifier = Modifier.offset(x = 1.5.dp, y = 1.5.dp),
                )
                PlayingCardCanvas(
                    faceDown = true,
                    highlightGold = true,
                    compact = true,
                    width = 48.dp,
                    height = 68.dp,
                )
                dealFlights.forEach { flight ->
                    key(flight.id) {
                        DealFlightCard(
                            flight = flight,
                            animationsEnabled = animationsEnabled,
                            visualSeat = relativeVisualSeat(flight.toSeat),
                            throwDx = throwDx,
                            throwDyTop = throwDyTop,
                            throwDyBottom = throwDyBottom,
                        )
                    }
                }
            }
        }

        // Spaced 4-Card Cross Cluster with 3D Throw Trajectory, Live Golden Halo & Floating Crown (👑)
        deduplicatedPlays.forEach { play ->
            key(play.card.id) {
                val isSweeping = trickResolution?.sweeping == true
                val isWinning = !isSweeping && liveWinnerCardId == play.card.id
                val visualSeat = relativeVisualSeat(play.seat)

                val targetOffset = when (visualSeat) {
                    SeatId.NORTH -> Pair(0f, -crossDy)
                    SeatId.WEST -> Pair(-crossDx, 0f)
                    SeatId.EAST -> Pair(crossDx, 0f)
                    SeatId.SOUTH -> Pair(0f, crossDy)
                }
                val startOffset = when (visualSeat) {
                    SeatId.NORTH -> Pair(0f, -throwDyTop)
                    SeatId.WEST -> Pair(-throwDx, 0f)
                    SeatId.EAST -> Pair(throwDx, 0f)
                    SeatId.SOUTH -> Pair(0f, throwDyBottom)
                }
                val targetRot = when (visualSeat) {
                    SeatId.NORTH -> -2.5f
                    SeatId.WEST -> -6f
                    SeatId.EAST -> 6f
                    SeatId.SOUTH -> 2.5f
                }
                val startRot = when (visualSeat) {
                    SeatId.NORTH -> 22f
                    SeatId.WEST -> -34f
                    SeatId.EAST -> 34f
                    SeatId.SOUTH -> -18f
                }
                val baseZ = when (visualSeat) {
                    SeatId.NORTH -> 1f
                    SeatId.WEST -> 2f
                    SeatId.EAST -> 3f
                    SeatId.SOUTH -> 4f
                }

                val sweepDest = if (isSweeping && trickResolution != null) {
                    when (relativeVisualSeat(trickResolution.winnerSeat)) {
                        SeatId.NORTH -> Pair(0f, -(throwDyTop + 10f))
                        SeatId.WEST -> Pair(-(throwDx + 10f), 0f)
                        SeatId.EAST -> Pair(throwDx + 10f, 0f)
                        SeatId.SOUTH -> Pair(0f, throwDyBottom)
                    }
                } else {
                    null
                }

                // Throw progress (0f = in player's hand/seat, 1f = landed on center felt)
                val throwProgress = remember { Animatable(0f) }
                // Sweep progress (0f = on table, 0.3f = gathered in center pile, 1f = swept to winner avatar)
                val sweepProgress = remember { Animatable(0f) }
                // Smooth winning scale pop
                val winScale by animateFloatAsState(
                    targetValue = if (isWinning) 1.07f else 1f,
                    animationSpec = if (animationsEnabled) {
                        spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium,
                        )
                    } else {
                        snap()
                    },
                    label = "win_scale",
                )

                // Item 9: animations off = card lands instantly (the
                // ViewModel still paces bot turns/trick resolution).
                LaunchedEffect(play.card.id, animationsEnabled) {
                    if (animationsEnabled) {
                        throwProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = spring(
                                dampingRatio = 0.76f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        )
                    } else {
                        throwProgress.snapTo(1f)
                    }
                }

                LaunchedEffect(isSweeping, animationsEnabled) {
                    if (isSweeping && sweepDest != null) {
                        if (animationsEnabled) {
                            sweepProgress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
                            )
                        } else {
                            sweepProgress.snapTo(1f)
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .zIndex(if (isWinning) 10f else baseZ)
                        .graphicsLayer {
                            val tp = throwProgress.value.coerceIn(0f, 1.15f)
                            val sp = sweepProgress.value.coerceIn(0f, 1f)

                            if (sp > 0f && sweepDest != null) {
                                // Two-phase trick sweep: first gather tightly at (0,0) then whoosh to winner seat
                                val curX = if (sp < 0.28f) {
                                    val g = sp / 0.28f
                                    targetOffset.first * (1f - g)
                                } else {
                                    val w = (sp - 0.28f) / 0.72f
                                    sweepDest.first * w
                                }
                                val curY = if (sp < 0.28f) {
                                    val g = sp / 0.28f
                                    targetOffset.second * (1f - g)
                                } else {
                                    val w = (sp - 0.28f) / 0.72f
                                    sweepDest.second * w
                                }
                                translationX = with(density) { curX.dp.toPx() }
                                translationY = with(density) { curY.dp.toPx() }
                                rotationZ = targetRot * (1f - sp) + 18f * sp
                                val s = 1f - 0.52f * sp
                                scaleX = s
                                scaleY = s
                                alpha = (1f - (sp - 0.35f).coerceAtLeast(0f) / 0.65f).coerceIn(0f, 1f)
                            } else {
                                // Curved parabolic card throw from seat to center table
                                val arcHop = -sin(tp.coerceIn(0f, 1f) * Math.PI.toFloat()) * 24f
                                val curX = startOffset.first + (targetOffset.first - startOffset.first) * tp
                                val curY = startOffset.second + (targetOffset.second - startOffset.second) * tp + arcHop
                                translationX = with(density) { curX.dp.toPx() }
                                translationY = with(density) { curY.dp.toPx() }
                                rotationZ = startRot + (targetRot - startRot) * tp
                                rotationX = (1f - tp.coerceIn(0f, 1f)) * 24f
                                cameraDistance = 14f * density.density
                                val baseScale = 0.78f + 0.22f * tp
                                val pulse = if (isWinning && animationsEnabled) winnerGlowPulse else 1f
                                scaleX = baseScale * winScale * pulse
                                scaleY = baseScale * winScale * pulse
                                alpha = (tp * 3.2f).coerceIn(0f, 1f)
                            }
                        },
                ) {
                    // Golden glowing border when currently winning
                    Box(
                        modifier = Modifier
                            .then(
                                if (isWinning) {
                                    Modifier
                                        .shadow(
                                            elevation = 16.dp,
                                            shape = RoundedCornerShape(9.dp),
                                            ambientColor = DakColors.GoldBright,
                                            spotColor = DakColors.GoldBright,
                                        )
                                        .border(2.5.dp, DakColors.GoldBright, RoundedCornerShape(9.dp))
                                } else {
                                    Modifier
                                }
                            ),
                    ) {
                        PlayingCardCanvas(
                            card = play.card,
                            highlightGold = isWinning,
                            compact = true,
                            width = 54.dp,
                            height = 76.dp,
                        )
                    }

                    // Bobbing metallic gold vector crown badge floating on top edge of winning card
                    AnimatedVisibility(
                        visible = isWinning,
                        enter = fadeIn(tween(140)) + scaleIn(
                            initialScale = 0.3f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        ),
                        exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.3f),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = (if (animationsEnabled) crownBobDp else -12f).dp)
                            .zIndex(20f),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(22.dp)
                                .shadow(6.dp, CircleShape, ambientColor = DakColors.GoldBright)
                                .clip(CircleShape)
                                .background(DakColors.PanelDarkAlpha)
                                .border(1.dp, DakColors.GoldBright, CircleShape),
                        ) {
                            Canvas(modifier = Modifier.size(13.dp)) {
                                drawKingCrownEmblem(
                                    center = Offset(size.width / 2f, size.height * 0.56f),
                                    width = size.width * 0.90f,
                                    gold = DakColors.GoldBright,
                                    accent = DakColors.GoldWarm,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Center 3D `rotationY` Trump Reveal Animation (decoupled from persistent Top-Left Slot)
        if (trump.isRevealed && trump.hiddenCard != null && trump.hiddenCard.id != "hidden-masked" &&
            (trump.revealStage == RevealStage.FLIPPING || trump.revealStage == RevealStage.GLIDING_BACK)
        ) {
            val glideBack = trump.revealStage == RevealStage.GLIDING_BACK
            val dest = when (trump.hiddenBy?.let(::relativeVisualSeat)) {
                SeatId.NORTH -> Pair(0f, -throwDyTop)
                SeatId.WEST -> Pair(-throwDx, 0f)
                SeatId.EAST -> Pair(throwDx, 0f)
                SeatId.SOUTH, null -> Pair(0f, throwDyBottom)
            }
            val revX by animateFloatAsState(
                targetValue = if (glideBack) dest.first else 0f,
                animationSpec = if (animationsEnabled) {
                    tween(360, easing = FastOutSlowInEasing)
                } else {
                    snap()
                },
                label = "revX",
            )
            val revY by animateFloatAsState(
                targetValue = if (glideBack) dest.second else 0f,
                animationSpec = if (animationsEnabled) {
                    tween(360, easing = FastOutSlowInEasing)
                } else {
                    snap()
                },
                label = "revY",
            )
            val revScale by animateFloatAsState(
                targetValue = if (glideBack) 0.56f else 1.24f,
                animationSpec = if (animationsEnabled) {
                    spring(dampingRatio = Spring.DampingRatioMediumBouncy)
                } else {
                    snap()
                },
                label = "revS",
            )
            val revAlpha by animateFloatAsState(
                if (glideBack) 0f else 1f,
                if (animationsEnabled) tween(340) else snap(),
                label = "revA",
            )
            var flipped by remember(trump.hiddenCard.id) { mutableStateOf(false) }
            LaunchedEffect(trump.hiddenCard.id) { flipped = true }

            FlippingTrumpCard(
                card = trump.hiddenCard,
                isFaceUp = flipped,
                width = 56.dp,
                height = 78.dp,
                showRevealBurst = true,
                modifier = Modifier
                    .zIndex(32f)
                    .graphicsLayer {
                        translationX = with(density) { revX.dp.toPx() }
                        translationY = with(density) { revY.dp.toPx() }
                        scaleX = revScale
                        scaleY = revScale
                        alpha = revAlpha
                    },
            )
        }

        // "+1 [Winning Team]" badge dead-center during hold before sweep.
        // Keyed by the winning card (v46) so a previous trick's badge
        // can never ghost into the next one.
        key(trickResolution?.winningCardId ?: "none") {
        AnimatedVisibility(
            visible = trickResolution != null && !trickResolution.sweeping,
            enter = fadeIn(tween(150)) + scaleIn(
                initialScale = 0.5f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            ),
            exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.85f),
            modifier = Modifier.zIndex(36f),
        ) {
            if (trickResolution != null) {
                val ownTeamWon = trickResolution.winningTeam == localTeam
                val teamLabel = if (ownTeamWon) "You+Partner" else "Opponents"
                Box(
                    modifier = Modifier
                        .widthIn(max = 200.dp)
                        .shadow(12.dp, RoundedCornerShape(50))
                        .clip(RoundedCornerShape(50))
                        .background(Color.White)
                        .border(
                            2.dp,
                            if (ownTeamWon) Color(0xFF10B981) else Color(0xFFF43F5E),
                            RoundedCornerShape(50),
                        )
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "+1 $teamLabel",
                        color = Color(0xFF064E3B),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun DealFlightCard(
    flight: DealFlight,
    animationsEnabled: Boolean = true,
    visualSeat: SeatId = flight.toSeat,
    throwDx: Float = 235f,
    throwDyTop: Float = 125f,
    throwDyBottom: Float = 155f,
) {
    val density = LocalDensity.current
    val dest = when (visualSeat) {
        SeatId.NORTH -> Pair(0f, -throwDyTop)
        SeatId.SOUTH -> Pair(0f, throwDyBottom)
        SeatId.WEST -> Pair(-throwDx, 0f)
        SeatId.EAST -> Pair(throwDx, 0f)
    }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(flight.id, animationsEnabled) {
        if (animationsEnabled) {
            progress.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
        } else {
            // Instant deal: flight card is done (invisible) at once;
            // the ViewModel's dealing-wave pacing is unchanged.
            progress.snapTo(1f)
        }
    }

    PlayingCardCanvas(
        faceDown = true,
        compact = true,
        width = 48.dp,
        height = 68.dp,
        modifier = Modifier.graphicsLayer {
            val p = progress.value
            val arcLift = -sin(p * Math.PI.toFloat()) * 24f
            translationX = with(density) { (dest.first * p).dp.toPx() }
            translationY = with(density) { (dest.second * p + arcLift).dp.toPx() }
            rotationZ = flight.spinDeg * (1f - 2.4f * p)
            rotationX = 20f * sin(p * Math.PI.toFloat())
            cameraDistance = 12f * density.density
            val s = 1.0f - 0.16f * p
            scaleX = s
            scaleY = s
            alpha = if (p < 0.82f) 1f else ((1f - p) / 0.18f).coerceIn(0f, 1f)
        },
    )
}

@Composable
private fun BiddingPanel(
    panelColors: ThemePanelColors,
    highestBid: Int?,
    highestBidderName: String?,
    isAutoSevenMandatory: Boolean,
    suggestedBidAmount: Int? = null,
    suggestedPass: Boolean = false,
    onBid: (Int) -> Unit,
    onPass: () -> Unit,
) {
    val strings = LocalDakStrings.current
    val minAllowed = if (highestBid == null) 7 else highestBid + 1
    val statusText = when {
        isAutoSevenMandatory -> strings.forcedSeven
        highestBid != null -> strings.currentBidLabel(highestBid, highestBidderName)
        else -> strings.minBidLabel(7)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .widthIn(min = 248.dp, max = 368.dp)
            .shadow(18.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(panelColors.fill)
            .border(1.2.dp, panelColors.border, RoundedCornerShape(18.dp))
            .padding(horizontal = 13.dp, vertical = 10.dp),
    ) {
        // Header Row: Left "YOUR BID" (gold uppercase) + Right status pill
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = strings.yourBid,
                color = panelColors.accent,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.4.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .widthIn(max = 176.dp)
                    .clip(RoundedCornerShape(50))
                    .background(panelColors.fill)
                    .border(
                        width = 1.dp,
                        color = if (isAutoSevenMandatory) panelColors.accent.copy(alpha = 0.85f)
                        else panelColors.border,
                        shape = RoundedCornerShape(50),
                    )
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                Text(
                    text = statusText,
                    color = if (isAutoSevenMandatory) panelColors.accent else panelColors.muted,
                    style = DakTabularStyle,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Free suggested bid (item 8) from the player's own 5 cards.
        if (suggestedBidAmount != null || suggestedPass) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (suggestedBidAmount != null) {
                    strings.suggestedBidLabel(suggestedBidAmount)
                } else {
                    strings.suggestedPassLabel
                },
                color = panelColors.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Single clean horizontal row of sleek luxury casino chips: 7..13
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            (7..13).forEach { value ->
                val enabled = value >= minAllowed
                // Highlight the suggested bid when there is one,
                // otherwise the minimum allowed bid as before.
                val isRecommended = enabled &&
                    value == (suggestedBidAmount ?: minAllowed)
                val chipInteraction = remember(value) { MutableInteractionSource() }
                val onChipClick = remember(value, onBid) { { onBid(value) } }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .dakPressScale(chipInteraction, enabled = enabled)
                        .height(44.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = strings.bidChipLabel(value, enabled)
                            role = Role.Button
                            selected = isRecommended
                            stateDescription = if (enabled) strings.playableLabel else strings.notPlayableLabel
                        }
                        .graphicsLayer { alpha = if (enabled) 1f else 0.30f }
                        .then(
                            if (isRecommended) {
                                Modifier.shadow(
                                    elevation = 10.dp,
                                    shape = RoundedCornerShape(18.dp),
                                    ambientColor = panelColors.accent,
                                    spotColor = panelColors.accent,
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clip(RoundedCornerShape(18.dp))
                        .background(panelColors.fill)
                        .border(
                            width = if (isRecommended) 1.5.dp else 1.dp,
                            color = if (isRecommended) panelColors.accent else panelColors.border,
                            shape = RoundedCornerShape(18.dp),
                        )
                        .clickable(
                            interactionSource = chipInteraction,
                            indication = null,
                            enabled = enabled,
                            onClick = onChipClick,
                        )
                ) {
                    Text(
                        text = strings.num(value),
                        color = if (isRecommended) panelColors.accent else panelColors.ink,
                        style = DakTabularStyle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(9.dp))

        // Cleanly separated distinct PASS button (deep crimson #7F1D1D + soft red border #EF4444)
        val canPass = !isAutoSevenMandatory
        val passInteraction = remember { MutableInteractionSource() }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth(0.56f)
                .dakPressScale(passInteraction, enabled = canPass)
                .height(44.dp)
                .graphicsLayer { alpha = if (canPass) 1f else 0.30f }
                .clip(RoundedCornerShape(12.dp))
                .background(DakColors.DangerDeep)
                .border(1.dp, DakColors.TimerRed, RoundedCornerShape(12.dp))
                .semantics(mergeDescendants = true) {
                    contentDescription = if (canPass) strings.passLabel else strings.forcedSeven
                    role = Role.Button
                }
                .clickable(
                    interactionSource = passInteraction,
                    indication = null,
                    enabled = canPass,
                    onClick = onPass,
                ),
        ) {
            Text(
                text = if (canPass) strings.passLabel else strings.forcedSeven,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LastTrickFloatingCard(
    lastTrick: LastCompletedTrick,
    playerNames: Map<SeatId, String>,
    onClose: () -> Unit,
) {
    val strings = LocalDakStrings.current
    Column(
        modifier = Modifier
            .shadow(14.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xF5071E14))
            .border(1.4.dp, DakColors.GoldWarm.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(10.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.width(210.dp),
        ) {
            Text(
                text = strings.lastTrickNumber(lastTrick.trickNumber),
                color = DakColors.GoldSoft,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clickable(onClick = onClose)
                    .semantics { contentDescription = strings.close; role = Role.Button },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            lastTrick.plays.forEach { play ->
                key(play.card.id) {
                    val isWinner = play.seat == lastTrick.winnerSeat
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        PlayingCardCanvas(
                            card = play.card,
                            highlightGold = isWinner,
                            compact = true,
                            width = 40.dp,
                            height = 56.dp,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = playerNames[play.seat] ?: play.seat.name,
                            color = if (isWinner) DakColors.GoldSoft else Color.White.copy(alpha = 0.8f),
                            fontSize = 9.sp,
                            fontWeight = if (isWinner) FontWeight.Black else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 46.dp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Isolated 13-card fanned hand with:
 * - 100% opaque cards (zero see-through overlap bleed-through)
 * - Responsive full-width fan spacing (`BoxWithConstraints`)
 * - Smooth spring deal-in entrance animation from center deck into the hand
 * - Animated horizontal re-centering (`animateDpAsState`) when cards are dealt or played
 * - Spring lift for legal playable cards vs lowered dimmed cards + upward swipe-to-play gesture
 */
@Composable
private fun BottomPlayerHand(
    cards: List<Card>,
    selectedCardId: String?,
    legalCardIds: Set<String>,
    isTrickPlayPhase: Boolean,
    isHumanTrickTurn: Boolean,
    isHumanHideTrumpTurn: Boolean,
    hintCardId: String? = null,
    animationsEnabled: Boolean = true,
    onCardTap: (Card) -> Unit,
    onCardSwipePlay: (Card) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (cards.isEmpty()) return
    val count = cards.size

    BoxWithConstraints(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier,
    ) {
        val isWideFan = maxWidth >= 680.dp
        val isCompactFan = maxWidth < 440.dp
        val cardWidth: Dp = when {
            isWideFan -> 66.dp
            isCompactFan -> 50.dp
            else -> 58.dp
        }
        // Exact 2.5 : 3.5 card aspect ratio (height = width × 1.4)
        val cardHeight: Dp = cardWidth * 1.4f
        val effectiveContainerWidth = minOf(maxWidth, 820.dp)
        val maxAvailable = (effectiveContainerWidth - cardWidth).coerceAtLeast(0.dp)
        val idealStep = when {
            isWideFan -> when {
                count <= 5 -> 60.dp
                count <= 9 -> 50.dp
                else -> 44.dp
            }
            count <= 5 -> 54.dp
            count <= 9 -> 44.dp
            // 42dp exposed strip (was 39) when the fan width allows it;
            // maxAvailable below still caps the step on narrow windows.
            else -> 42.dp
        }
        val stepDp: Dp = if (count <= 1) {
            0.dp
        } else {
            minOf(idealStep, maxAvailable / (count - 1))
        }
        val totalWidth = cardWidth + stepDp * (count - 1)

        Box(
            contentAlignment = Alignment.BottomStart,
            modifier = Modifier
                .width(totalWidth)
                .height(cardHeight + 28.dp),
        ) {
            val mid = (count - 1) / 2f
            cards.forEachIndexed { idx, card ->
                key(card.id) {
                    val isSelected = isHumanTrickTurn && card.id == selectedCardId
                    val isLegal = isHumanTrickTurn && card.id in legalCardIds
                    val isPlayable = isLegal || isHumanHideTrumpTurn
                    // During TRICK_PLAY, strictly dim & lock all cards unless all 4 turn-lock conditions pass
                    val isIllegalDimmed = isTrickPlayPhase && !isLegal

                    FannedHandCardItem(
                        card = card,
                        idx = idx,
                        mid = mid,
                        count = count,
                        stepDp = stepDp,
                        cardWidth = cardWidth,
                        cardHeight = cardHeight,
                        isSelected = isSelected,
                        isLegal = isLegal,
                        isPlayable = isPlayable,
                        isIllegalDimmed = isIllegalDimmed,
                        isHumanTrickTurn = isHumanTrickTurn,
                        isHumanHideTrumpTurn = isHumanHideTrumpTurn,
                        isHinted = isHumanTrickTurn && card.id == hintCardId,
                        animationsEnabled = animationsEnabled,
                        onCardTap = onCardTap,
                        onCardSwipePlay = onCardSwipePlay,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
            }
        }
    }
}

@Composable
private fun FannedHandCardItem(
    card: Card,
    idx: Int,
    mid: Float,
    count: Int,
    stepDp: Dp,
    cardWidth: Dp,
    cardHeight: Dp,
    isSelected: Boolean,
    isLegal: Boolean,
    isPlayable: Boolean,
    isIllegalDimmed: Boolean,
    isHumanTrickTurn: Boolean,
    isHumanHideTrumpTurn: Boolean,
    isHinted: Boolean = false,
    animationsEnabled: Boolean = true,
    onCardTap: (Card) -> Unit,
    onCardSwipePlay: (Card) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val offsetFromMid = idx - mid
    // Every hand card stays strictly upright (0° rotation) — the gentle arch is
    // vertical offset only, so the bottom-right inverted index stays readable.
    val archY = abs(offsetFromMid) * (if (count <= 5) 1.3f else 0.65f)

    // Deal-in entrance spring animation when card first enters the hand
    // (instant when animations are off, item 9).
    val entryProgress = remember(card.id) { Animatable(0f) }
    LaunchedEffect(card.id, animationsEnabled) {
        if (animationsEnabled) {
            entryProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.74f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        } else {
            entryProgress.snapTo(1f)
        }
    }

    var dragY by remember(card.id) { mutableFloatStateOf(0f) }

    // Smooth horizontal glide whenever cards are added, sorted, or played
    val animatedXDp by animateDpAsState(
        targetValue = stepDp * idx,
        animationSpec = if (animationsEnabled) {
            spring(
                dampingRatio = 0.80f,
                stiffness = Spring.StiffnessMediumLow,
            )
        } else {
            snap()
        },
        label = "card_x",
    )

    // Spring vertical lift: ONLY the touched/selected card rises, -12.dp
    // with snappy spring(0.7f, 450f) & golden glow. Every other card —
    // playable or not — shares the exact same fan baseline (archY), so an
    // unplayable card is never shifted down and a playable one never lifted.
    val liftDp by animateDpAsState(
        targetValue = if (isSelected || isHinted) (-12).dp else archY.dp,
        animationSpec = if (animationsEnabled) {
            spring(
                dampingRatio = 0.7f,
                stiffness = 450f,
            )
        } else {
            snap()
        },
        label = "card_lift",
    )
    val cardScale by animateFloatAsState(
        targetValue = if (isSelected || isHinted) 1.07f else 1f,
        animationSpec = if (animationsEnabled) {
            spring(
                dampingRatio = 0.7f,
                stiffness = 450f,
            )
        } else {
            snap()
        },
        label = "card_scale",
    )
    val rememberedTap = remember(card.id, isPlayable, onCardTap) {
        if (isPlayable) ({ onCardTap(card) }) else null
    }

    Box(
        modifier = modifier
            .zIndex(if (isSelected || isHinted || dragY < -6f) 45f else idx.toFloat())
            .graphicsLayer {
                val ep = entryProgress.value
                val dealDropY = with(density) { ((-95).dp * (1f - ep)).toPx() }
                translationX = with(density) { animatedXDp.toPx() }
                translationY = with(density) { liftDp.toPx() } + dragY + dealDropY
                rotationZ = 0f // strictly upright — never tilted, even mid-drag
                val s = (0.65f + 0.35f * ep) * (if (dragY < -10f) 1.07f else cardScale)
                scaleX = s
                scaleY = s
            }
            .then(
                if (isPlayable) {
                    Modifier.pointerInput(card.id, isPlayable, onCardSwipePlay) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragY < -38f) {
                                    onCardSwipePlay(card)
                                }
                                dragY = 0f
                            },
                            onDragCancel = { dragY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                dragY = (dragY + dragAmount).coerceIn(-120f, 0f)
                            },
                        )
                    }
                } else {
                    Modifier
                }
            ),
    ) {
        PlayingCardCanvas(
            card = card,
            highlightGold = isSelected || isHinted || isHumanHideTrumpTurn,
            dimmed = isIllegalDimmed,
            playable = isPlayable,
            selected = isSelected || isHinted,
            announcePlayable = true,
            width = cardWidth,
            height = cardHeight,
            onClick = rememberedTap,
        )
    }
}
