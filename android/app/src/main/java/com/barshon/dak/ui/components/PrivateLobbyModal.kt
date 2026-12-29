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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.provider.Settings
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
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
import com.barshon.dak.engine.NearbyDiscoveredHost
import com.barshon.dak.engine.PrivateChannel
import com.barshon.dak.engine.PrivateFormat
import com.barshon.dak.engine.PrivateRoomState
import com.barshon.dak.network.OnlineProtocol
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.TeamId
import com.barshon.dak.network.NearbyBluetoothManager
import com.barshon.dak.network.UpdateManager
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.theme.dakPressScale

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
                color = DakColors.MintCream,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            PrivacyPolicyLinkRow(onClick = { openPrivacyPolicyUrl(context) })
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = DakColors.GoldBright, contentColor = DakColors.OnGoldText),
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
                .border(1.5.dp, DakColors.InfoBlue.copy(alpha = 0.78f), RoundedCornerShape(20.dp))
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
                    Text(strings.privateRoomTitle.uppercase(), color = DakColors.InfoBlueSoft, fontSize = 14.sp, fontWeight = FontWeight.Black)
                    if (room.isConnected) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF14532D))
                                .border(1.dp, DakColors.TimerGreen, RoundedCornerShape(50))
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = if (room.isHost) "HOST LIVE" else "CONNECTED",
                                color = DakColors.SuccessSoft,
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
                            .background(if (active) Color(0xFF1D4ED8) else DakColors.BgPanel)
                            .border(1.dp, if (active) DakColors.InfoBlueSoft else Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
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
                            .background(if (selected) Color(0xFF0F3B27) else DakColors.BgInk)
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
                            color = if (selected) DakColors.GoldSoft else DakColors.SageMuted,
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
                                color = if (active) DakColors.OnGoldText else Color.White,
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
                            focusedBorderColor = DakColors.InfoBlue,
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
                                .background(DakColors.BgInk)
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
                                        tint = DakColors.InfoBlueSoft,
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
                                            .background(DakColors.PanelMid)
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
                                    colors = ButtonDefaults.buttonColors(containerColor = DakColors.GoldBright, contentColor = DakColors.OnGoldText),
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
                                        focusedBorderColor = DakColors.InfoBlue,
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
                                .background(DakColors.BgInk)
                                .border(
                                    width = 1.dp,
                                    color = if (room.isNearbyHosting) DakColors.TimerGreen.copy(alpha = 0.7f) else DakColors.InfoBlue.copy(alpha = 0.35f),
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
                                        color = if (room.isNearbyHosting) DakColors.SuccessSoft else DakColors.GoldSoft,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Black,
                                    )
                                    Text(
                                        text = if (room.isNearbyHosting) {
                                            "Auto-accepting peers • ${room.connectedPeerCount}/3 joined"
                                        } else {
                                            "No internet or Wi-Fi needed (P2P_STAR)"
                                        },
                                        color = DakColors.MintSoft,
                                        fontSize = 9.5.sp,
                                    )
                                }
                            }
                            Button(
                                onClick = { requestNearbyAndRun("HOST") },
                                enabled = !room.isBusy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (room.isNearbyHosting) Color(0xFF15803D) else DakColors.GoldBright,
                                    contentColor = if (room.isNearbyHosting) Color.White else DakColors.OnGoldText,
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
                                .background(DakColors.BgInk)
                                .border(1.dp, DakColors.InfoBlue.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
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
                                            color = DakColors.MintSoft,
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
                                                .border(1.dp, DakColors.TimerGreen.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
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
                                                        .background(DakColors.TimerGreen),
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
                                                    color = DakColors.OnGoldText,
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
                        .border(1.dp, DakColors.TimerRed, RoundedCornerShape(9.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = strings.localizeErrorMessage(bannerError),
                        color = DakColors.DangerSoft,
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
                                color = DakColors.OnGoldText,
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
                        .border(1.dp, DakColors.TimerGreen.copy(alpha = 0.6f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(bannerStatus, color = DakColors.SuccessSoft, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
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
                                .background(DakColors.DangerDeep)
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
                    color = DakColors.SageMuted,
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
                            .background(DakColors.PanelMid)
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
                            color = if (seat.team == TeamId.X) DakColors.GoldSoft else DakColors.InfoBlueSoft,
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
                                    .background(DakColors.BgPanel)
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
                                        .background(if (online != false) DakColors.TimerGreen else DakColors.TimerRed),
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
                        .background(DakColors.BgPanelDeep)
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
                        colors = ButtonDefaults.buttonColors(containerColor = DakColors.DangerDeep, contentColor = Color.White),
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
                        colors = ButtonDefaults.buttonColors(containerColor = DakColors.GoldBright, contentColor = DakColors.OnGoldText),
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
                    color = DakColors.TimerGreen.copy(alpha = (1f - p1) * 0.7f),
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
                    color = DakColors.TimerGreen.copy(alpha = 0.30f),
                    startAngle = sweepAngle,
                    sweepAngle = 56f,
                    useCenter = true,
                )
            }
            // Center beacon dot
            drawCircle(
                color = if (active) Color(0xFF4ADE80) else DakColors.InfoBlue,
                radius = 4.dp.toPx(),
                center = center,
            )
        }
    }
}

