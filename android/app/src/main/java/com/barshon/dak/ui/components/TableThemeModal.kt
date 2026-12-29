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
import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.engine.adRetryInMinutes
import com.barshon.dak.engine.canWatchAd
import com.barshon.dak.engine.isTimedUnlockActive
import com.barshon.dak.engine.minutesLeft
import com.barshon.dak.network.AdManager
import com.barshon.dak.network.userMessage
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.theme.dakPressScale
import com.barshon.dak.ui.theme.tableThemeFeltColors
import com.barshon.dak.ui.theme.tableThemeRailColors
import com.barshon.dak.ui.theme.tableThemeTrimColor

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
                        color = DakColors.MintMuted,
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
                                            else -> DakColors.BgPanelDeep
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
                                        color = if (isUnlocked) DakColors.MintMuted else DakColors.GoldSoft,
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
            .background(DakColors.BgPanel)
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
                    color = DakColors.DangerDeep,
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
                    color = if (isUnlocked) DakColors.SuccessSoft else DakColors.GoldBright,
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
                            color = DakColors.SuccessSoft,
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
                            color = DakColors.OnGoldText,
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
                            .background(DakColors.PanelSage)
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
                    ) {
                        Text(
                            text = strings.adLimitRetryMinutes(retryMinutes),
                            color = DakColors.SageMuted,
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
                            .background(DakColors.PanelSage)
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
                    ) {
                        Text(
                            text = strings.previewOnlyLocked,
                            color = DakColors.SageMuted,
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

