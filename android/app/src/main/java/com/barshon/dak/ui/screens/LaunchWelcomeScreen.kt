package com.barshon.dak.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoCamera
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barshon.dak.data.AvatarStorage
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.Suit
import com.barshon.dak.ui.components.AvatarPortrait
import com.barshon.dak.ui.components.PlayingCardCanvas
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.theme.dakPressScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

private const val WELCOME_MAX_USERNAME_LENGTH = 32
// Any-script letters (incl. Bengali) + combining marks + digits; see DakModals.
private val WELCOME_USERNAME_REGEX = Regex("^[\\p{L}\\p{M}\\p{N} _\\-\\u200C\\u200D]*$")

@Composable
fun LaunchWelcomeScreen(
    playerName: String,
    avatarIndex: Int,
    localAvatarBase64: String?,
    savedScore: Int,
    isPrefsLoaded: Boolean,
    onPlayCardSlideSound: () -> Unit,
    onPlaySweepSound: () -> Unit,
    onSaveFirstTimeProfile: (name: String, avatarIndex: Int, customBitmap: Bitmap?) -> Unit,
    onOpenProfileEdit: () -> Unit,
    onEnterHome: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val isReturning = isPrefsLoaded && playerName.isNotBlank()

    // First-time setup state
    var nameDraft by remember { mutableStateOf("") }
    var rejectedInvalidChars by remember { mutableStateOf(false) }
    var avatarDraft by remember(avatarIndex) { mutableIntStateOf(avatarIndex) }
    var pickedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isProcessingPhoto by remember { mutableStateOf(false) }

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
                    pickedBitmap = processed.first
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        }
    }

    // Breathing emerald vignette
    val breatheTransition = rememberInfiniteTransition(label = "welcome_vignette")
    val vignettePulse by breatheTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "vignette_pulse",
    )

    // 4-Ace signature hand (`A♠, A♥, A♣, A♦`) dealt with organic spring physics staggered 90ms apart
    val aceCards = remember {
        listOf(
            Card("welcome-spades-14", Suit.SPADES, 14),
            Card("welcome-hearts-14", Suit.HEARTS, 14),
            Card("welcome-clubs-14", Suit.CLUBS, 14),
            Card("welcome-diamonds-14", Suit.DIAMONDS, 14),
        )
    }
    val cardProgress = remember { List(4) { Animatable(0f) } }
    val panelAlpha = remember { Animatable(0f) }
    val sweepProgress = remember { Animatable(0f) }
    var isSweepingOut by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        launch {
            panelAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
            )
        }
        aceCards.indices.forEach { idx ->
            launch {
                delay(idx * 90L)
                onPlayCardSlideSound()
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                cardProgress[idx].animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.72f,
                        stiffness = 240f,
                    ),
                )
            }
        }
    }

    val strings = LocalDakStrings.current
    val timeGreeting = remember(strings) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when (hour) {
            in 5..11 -> strings.goodMorning
            in 12..16 -> strings.goodAfternoon
            else -> strings.goodEvening
        }
    }

    fun triggerTableSweepAndEnter(beforeSweep: () -> Unit = {}) {
        if (isSweepingOut) return
        isSweepingOut = true
        beforeSweep()
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onPlaySweepSound()
        scope.launch {
            sweepProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
            )
            onEnterHome()
        }
    }

    val trimmedName = nameDraft.trim()
    val isFirstTimeValid = trimmedName.isNotEmpty() &&
        !trimmedName.equals("You", ignoreCase = true) &&
        nameDraft.length <= WELCOME_MAX_USERNAME_LENGTH &&
        WELCOME_USERNAME_REGEX.matches(nameDraft)

    val ctaInteraction = remember { MutableInteractionSource() }
    val avatarInteraction = remember { MutableInteractionSource() }
    val editInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DakColors.BgDeepWood),
    ) {
        // Rich Emerald Felt Table Canvas + Gently Breathing Ambient Vignette
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerAlpha = 0.54f + 0.14f * vignettePulse
            val radiusScale = 0.64f + 0.06f * vignettePulse
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        DakColors.FeltCenter.copy(alpha = centerAlpha),
                        DakColors.FeltMid.copy(alpha = 0.78f),
                        DakColors.FeltEdge.copy(alpha = 0.94f),
                        DakColors.BgDeepWood,
                    ),
                    center = Offset(size.width * 0.44f, size.height * 0.48f),
                    radius = size.width * radiusScale,
                ),
            )
            // Warm subtle candlelight halo behind the dealt Aces
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        DakColors.GoldBright.copy(alpha = 0.06f + 0.04f * vignettePulse),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.28f, size.height * 0.50f),
                    radius = size.height * 0.58f,
                ),
                radius = size.height * 0.58f,
                center = Offset(size.width * 0.28f, size.height * 0.50f),
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            val compactHeight = maxHeight < 380.dp
            // Fan scales with the actual window height so it can never grow
            // into the wordmark below it, on short landscape phones too.
            val cardHeight = (maxHeight * 0.38f).coerceIn(70.dp, 112.dp)
            val cardWidth = cardHeight * 0.71f

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactHeight) 14.dp else 22.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = sweepProgress.value
                        alpha = (1f - s * 0.92f).coerceIn(0f, 1f)
                    },
            ) {
                // LEFT: Fanned 4-Ace Signature Hand with Organic Spring Deal & Smooth Sweep Exit
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(0.95f)
                        .fillMaxHeight(),
                ) {
                  Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(cardHeight + 34.dp),
                  ) {
                    val angles = listOf(-21f, -7f, 7f, 21f)
                    val xOffsets = listOf(-0.72f, -0.24f, 0.24f, 0.72f)
                        .map { it * cardWidth.value }
                    val yOffsets = listOf(10f, -3f, -3f, 10f)

                    aceCards.forEachIndexed { idx, card ->
                        Box(
                            modifier = Modifier.graphicsLayer {
                                val deal = cardProgress[idx].value
                                val sweep = sweepProgress.value
                                val dealEase = deal.coerceIn(0f, 1.15f)
                                val sweepX = -sweep * (260.dp.toPx() + idx * 45.dp.toPx())
                                val sweepY = -sweep * (160.dp.toPx() + idx * 18.dp.toPx())
                                val sweepRot = -sweep * (28f + idx * 9f)

                                alpha = (deal.coerceIn(0f, 1f)) * (1f - sweep).coerceIn(0f, 1f)
                                translationX = xOffsets[idx].dp.toPx() * dealEase + sweepX
                                translationY = ((1f - deal) * 110.dp.toPx()) + (yOffsets[idx].dp.toPx() * deal) + sweepY
                                rotationZ = (angles[idx] * deal) + sweepRot
                                val scale = (0.76f + 0.24f * dealEase) * (1f - 0.15f * sweep)
                                scaleX = scale
                                scaleY = scale
                            },
                        ) {
                            PlayingCardCanvas(
                                card = card,
                                faceDown = false,
                                width = cardWidth,
                                height = cardHeight,
                            )
                        }
                    }

                  }
                    // "DAK" wordmark in flow beneath the fan — never overlapped
                    Spacer(modifier = Modifier.height(2.dp))
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .graphicsLayer {
                                alpha = panelAlpha.value * (1f - sweepProgress.value)
                            },
                    ) {
                        Text(
                            text = "DAK",
                            color = DakColors.GoldFoil,
                            fontFamily = FontFamily.Serif,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 8.sp,
                        )
                        Text(
                            text = "2 v 2 · HIDDEN TRUMP",
                            color = DakColors.CreamMuted,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.8.sp,
                        )
                    }
                }

                // RIGHT: Warm Time-Aware Greeting & Returning / First-Time Player Setup Card
                Column(
                    verticalArrangement = Arrangement.spacedBy(if (compactHeight) 6.dp else 9.dp),
                    modifier = Modifier
                        .weight(1.25f)
                        .widthIn(max = 430.dp)
                        .graphicsLayer {
                            val p = panelAlpha.value
                            val s = sweepProgress.value
                            alpha = (p * (1f - s)).coerceIn(0f, 1f)
                            translationY = (1f - p) * 16.dp.toPx() + s * 14.dp.toPx()
                        }
                        .shadow(16.dp, RoundedCornerShape(22.dp))
                        .clip(RoundedCornerShape(22.dp))
                        .background(DakColors.PanelDarkAlpha)
                        .border(1.2.dp, DakColors.GoldWarm.copy(alpha = 0.58f), RoundedCornerShape(22.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = if (compactHeight) 10.dp else 14.dp),
                ) {
                    if (!isPrefsLoaded) {
                        Text(
                            text = "$timeGreeting...",
                            color = DakColors.GoldSoft,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                        )
                        Text(
                            text = "Setting the felt and shuffling the cards.",
                            color = Color(0xFFB7D3C5),
                            fontSize = 12.sp,
                        )
                    } else if (isReturning) {
                        // Returning Player Personalized Experience
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                modifier = Modifier
                                    .dakPressScale(avatarInteraction, pressedScale = 0.96f)
                                    .clickable(
                                        interactionSource = avatarInteraction,
                                        indication = null,
                                    ) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenProfileEdit()
                                    },
                            ) {
                                AvatarPortrait(
                                    seat = SeatId.SOUTH,
                                    avatarIndex = avatarIndex,
                                    avatarBase64 = localAvatarBase64,
                                    isActiveTurn = true,
                                    size = 54.dp,
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$timeGreeting, $playerName",
                                    color = DakColors.GoldSoft,
                                    fontSize = 16.5.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = strings.readyForQuickHand,
                                    color = DakColors.MintCream,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (savedScore != 0) {
                                    Text(
                                        text = "${strings.scorePrefix}: $savedScore pts",
                                        color = DakColors.MintSoft,
                                        style = DakTabularStyle,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .dakPressScale(editInteraction, pressedScale = 0.96f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0E2B1E))
                                    .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    .clickable(
                                        interactionSource = editInteraction,
                                        indication = null,
                                    ) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenProfileEdit()
                                    }
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = strings.edit,
                                    tint = DakColors.GoldSoft,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = strings.edit,
                                    color = DakColors.GoldSoft,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        Button(
                            onClick = { triggerTableSweepAndEnter() },
                            enabled = !isSweepingOut,
                            interactionSource = ctaInteraction,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DakColors.GoldBright,
                                contentColor = DakColors.OnGoldText,
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .dakPressScale(ctaInteraction, enabled = !isSweepingOut, pressedScale = 0.96f),
                        ) {
                            Text(
                                text = strings.pullUpAChair,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.4.sp,
                            )
                        }
                    } else {
                        // First-Time Player Setup Experience
                        Text(
                            text = "$timeGreeting — Welcome to the Table",
                            color = DakColors.GoldSoft,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Choose your name & face for the game",
                            color = Color(0xFFB7D3C5),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .dakPressScale(avatarInteraction, pressedScale = 0.96f)
                                    .clickable(
                                        interactionSource = avatarInteraction,
                                        indication = null,
                                    ) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                            ) {
                                AvatarPortrait(
                                    seat = SeatId.SOUTH,
                                    avatarIndex = avatarDraft,
                                    customBitmap = pickedBitmap,
                                    isActiveTurn = true,
                                    size = 46.dp,
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(DakColors.GoldBright)
                                        .border(1.5.dp, DakColors.BgPanel, CircleShape),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PhotoCamera,
                                        contentDescription = strings.uploadPhoto,
                                        tint = DakColors.OnGoldText,
                                        modifier = Modifier.size(11.dp),
                                    )
                                }
                            }

                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                OutlinedTextField(
                                    value = nameDraft,
                                    onValueChange = { incoming ->
                                        if (incoming.length <= WELCOME_MAX_USERNAME_LENGTH &&
                                            WELCOME_USERNAME_REGEX.matches(incoming)
                                        ) {
                                            nameDraft = incoming
                                            rejectedInvalidChars = false
                                        } else if (!WELCOME_USERNAME_REGEX.matches(incoming)) {
                                            rejectedInvalidChars = true
                                        }
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            if (isFirstTimeValid) {
                                                triggerTableSweepAndEnter {
                                                    onSaveFirstTimeProfile(trimmedName, avatarDraft, pickedBitmap)
                                                }
                                            }
                                        },
                                    ),
                                    shape = RoundedCornerShape(50),
                                    placeholder = {
                                        Text(
                                            text = strings.nicknameLabel,
                                            color = Color.White.copy(alpha = 0.45f),
                                            fontSize = 12.sp,
                                        )
                                    },
                                    isError = rejectedInvalidChars,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = DakColors.GoldBright,
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
                                        errorBorderColor = DakColors.TimerRed,
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedContainerColor = DakColors.BgInk,
                                        unfocusedContainerColor = DakColors.BgInk,
                                    ),
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                )
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                                ) {
                                    Text(
                                        text = when {
                                            rejectedInvalidChars -> strings.nameCharsHint
                                            trimmedName.equals("You", ignoreCase = true) -> "\"You\" is reserved — pick another name"
                                            isProcessingPhoto -> "Preparing photo preview..."
                                            else -> "Tap avatar to add a photo (optional)"
                                        },
                                        color = if (rejectedInvalidChars) DakColors.DangerSoft else DakColors.MintSoft,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${strings.num(nameDraft.length)}/${strings.num(WELCOME_MAX_USERNAME_LENGTH)}",
                                        color = DakColors.MintSoft,
                                        style = DakTabularStyle,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        // Compact preset avatar pills
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = strings.badgeLabel,
                                color = DakColors.MintSoft,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            for (i in 0..5) {
                                val selected = pickedBitmap == null && avatarDraft == i
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .border(
                                            width = if (selected) 2.dp else 0.dp,
                                            color = if (selected) DakColors.GoldBright else Color.Transparent,
                                            shape = CircleShape,
                                        )
                                        .clickable {
                                            pickedBitmap = null
                                            avatarDraft = i
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        .padding(2.dp),
                                ) {
                                    AvatarPortrait(seat = SeatId.SOUTH, avatarIndex = i, size = 24.dp)
                                }
                            }
                        }

                        Button(
                            onClick = {
                                if (isFirstTimeValid) {
                                    triggerTableSweepAndEnter {
                                        onSaveFirstTimeProfile(trimmedName, avatarDraft, pickedBitmap)
                                    }
                                }
                            },
                            enabled = isFirstTimeValid && !isSweepingOut,
                            interactionSource = ctaInteraction,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DakColors.GoldBright,
                                contentColor = DakColors.OnGoldText,
                                disabledContainerColor = Color(0xFF1A3A2A),
                                disabledContentColor = Color(0xFF6B8E7B),
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .dakPressScale(ctaInteraction, enabled = isFirstTimeValid && !isSweepingOut, pressedScale = 0.96f),
                        ) {
                            Text(
                                text = strings.takeYourSeat,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Black,
                            )
                        }
                    }
                }
            }
        }
    }
}
