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
import android.provider.Settings
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Security
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import com.barshon.dak.data.AvatarStorage
import com.barshon.dak.network.StatsReporter
import com.barshon.dak.engine.AppLanguage
import com.barshon.dak.engine.SeatId
import com.barshon.dak.network.AdManager
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.theme.dakPressScale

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
                    color = DakColors.MintSoft,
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
                        .background(DakColors.BgInk)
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
                            color = DakColors.MintSoft,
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
                                color = DakColors.MintSoft,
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
                    .background(DakColors.BgPanel)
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
                            .border(1.5.dp, DakColors.BgPanel, CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = strings.uploadPhoto,
                            tint = DakColors.OnGoldText,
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
                        color = DakColors.MintSoft,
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
                                .border(1.dp, DakColors.TimerRed.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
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
                                tint = DakColors.DangerSoft,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = strings.removePhoto,
                                color = DakColors.DangerSoft,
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
                        errorBorderColor = DakColors.TimerRed,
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
                        color = if (rejectedInvalidChars) DakColors.DangerSoft else DakColors.MintSoft,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${strings.num(nameDraft.length)}/${strings.num(MAX_USERNAME_LENGTH)}",
                        color = if (nameDraft.length >= MAX_USERNAME_LENGTH) DakColors.GoldBright else DakColors.MintSoft,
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
                        colors = ButtonDefaults.buttonColors(containerColor = DakColors.PanelMid, contentColor = Color.White),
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
                        contentColor = DakColors.OnGoldText,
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
            color = DakColors.MintSoft,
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

internal fun openPrivacyPolicyUrl(context: Context) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

@Composable
internal fun PrivacyPolicyLinkRow(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .dakPressScale(interaction)
            .clip(RoundedCornerShape(10.dp))
            .background(DakColors.BgPanel)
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
                color = DakColors.MintCream,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Icon(
            imageVector = Icons.Rounded.OpenInNew,
            contentDescription = LocalDakStrings.current.privacyPolicyLabel,
            tint = DakColors.SageMuted,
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
internal fun PlayerUidRow(playerUid: String) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(DakColors.BgPanel)
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Player UID",
                color = DakColors.SageMuted,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
            )
            Text(
                text = playerUid.ifBlank { "—" },
                color = DakColors.MintCream,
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
internal fun AdsDiagnosticsRow() {
    val errors by AdManager.lastAdLoadErrors.collectAsStateWithLifecycle()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(DakColors.BgPanel)
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(
            text = "Ads status",
            color = DakColors.MintCream,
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
            color = DakColors.SageMuted,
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
internal fun FeedbackSection(language: AppLanguage) {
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
            color = DakColors.MintMuted,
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
                        .background(if (active) DakColors.GoldBright else DakColors.BgPanelDeep)
                        .border(
                            width = if (active) 1.2.dp else 1.dp,
                            color = if (active) DakColors.GoldSoft else Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickable { category = value },
                ) {
                    Text(
                        text = label,
                        color = if (active) DakColors.OnGoldText else Color.White,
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

