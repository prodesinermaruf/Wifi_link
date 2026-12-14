package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Minimize
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.core.data.AppPreferences
import com.example.core.data.TrustedPeerEntity
import com.example.core.model.ConnectionMode
import com.example.core.model.ControlMessage
import com.example.core.model.DesktopProcessSummary
import com.example.core.model.DesktopWindowSummary
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.HybridConnectionDiagnostics
import com.example.core.model.InstalledAppSummary
import com.example.core.model.KeyEventAction
import com.example.core.model.PermissionSetupSummary
import com.example.core.model.StreamQualityPreset
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.core.model.TrustStatus
import com.example.core.model.WindowControlAction
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRemoteColors
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.PrimaryBlueAction
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun WorkspaceScaffold(
    title: String,
    subtitle: String,
    titleTestTag: String,
    onBack: () -> Unit,
    trailingAction: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    BackHandler { onBack() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(remoteColors.navyDeep),
    ) {
        Surface(
            color = remoteColors.navyMid,
            border = BorderStroke(1.dp, remoteColors.glassStroke),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("action_subscreen_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Dashboard",
                        tint = remoteColors.textPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = remoteColors.textPrimary,
                        modifier = Modifier.testTag(titleTestTag),
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = remoteColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (trailingAction != null) {
                    trailingAction()
                }
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            content()
        }
    }
}

@Composable
private fun WorkspaceCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = remoteColors.navyCard,
        border = BorderStroke(1.dp, remoteColors.glassStroke),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MouseKeyboardWorkspaceScreen(
    targetName: String,
    isRemoteConnected: Boolean,
    cursorSensitivity: Float,
    onSetCursorSensitivity: (Float) -> Unit,
    onSendInput: (ControlMessage) -> Unit,
    onOpenRemoteDesktop: () -> Unit,
    onBack: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    var cursorX by remember { mutableFloatStateOf(0.5f) }
    var cursorY by remember { mutableFloatStateOf(0.5f) }
    var padSize by remember { mutableStateOf(IntSize(1, 1)) }
    var dragLock by remember { mutableStateOf(false) }
    var modCtrl by remember { mutableStateOf(false) }
    var modAlt by remember { mutableStateOf(false) }
    var modShift by remember { mutableStateOf(false) }
    var modSuper by remember { mutableStateOf(false) }
    var textDraft by remember { mutableStateOf("") }

    fun sendChord(keyCode: Int, label: String? = null) {
        if (!isRemoteConnected) return
        val modifiers = listOfNotNull(
            if (modCtrl) 0x71 else null,
            if (modAlt) 0x39 else null,
            if (modShift) 0x3B else null,
            if (modSuper) 0x75 else null,
        )
        modifiers.forEach { onSendInput(ControlMessage.InputKey(keyCode = it, action = KeyEventAction.DOWN)) }
        onSendInput(ControlMessage.InputKey(keyCode = keyCode, action = KeyEventAction.DOWN))
        onSendInput(ControlMessage.InputKey(keyCode = keyCode, action = KeyEventAction.UP))
        modifiers.reversed().forEach { onSendInput(ControlMessage.InputKey(keyCode = it, action = KeyEventAction.UP)) }
        if (label != null && modCtrl && modAlt) {
            modCtrl = false
            modAlt = false
        }
    }

    WorkspaceScaffold(
        title = "Mouse & Keyboard",
        subtitle = if (isRemoteConnected) "Controlling Linux desktop on $targetName" else "Connect to a Linux computer to control input",
        titleTestTag = "mouse_keyboard_title",
        onBack = onBack,
        trailingAction = {
            TextButton(onClick = onOpenRemoteDesktop) {
                Text("View Screen", color = remoteColors.cyanGlow)
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                WorkspaceCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Mouse, null, tint = remoteColors.cyanGlow)
                            Text("Touch-to-Mouse Trackpad", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            text = "${(cursorX * 100).roundToInt()}%, ${(cursorY * 100).roundToInt()}%",
                            color = remoteColors.textMuted,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(remoteColors.navyDeep)
                            .onSizeChanged { padSize = it }
                            .pointerInput(isRemoteConnected, cursorSensitivity, dragLock) {
                                detectTapGestures(
                                    onTap = {
                                        if (isRemoteConnected) {
                                            onSendInput(ControlMessage.InputTap(cursorX, cursorY, button = 1, clickCount = 1))
                                        }
                                    },
                                    onDoubleTap = {
                                        if (isRemoteConnected) {
                                            onSendInput(ControlMessage.InputTap(cursorX, cursorY, button = 1, clickCount = 2))
                                        }
                                    },
                                )
                            }
                            .pointerInput(isRemoteConnected, cursorSensitivity, dragLock) {
                                detectDragGestures(
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val dx = (dragAmount.x / padSize.width.coerceAtLeast(1)) * cursorSensitivity
                                        val dy = (dragAmount.y / padSize.height.coerceAtLeast(1)) * cursorSensitivity
                                        cursorX = (cursorX + dx).coerceIn(0f, 1f)
                                        cursorY = (cursorY + dy).coerceIn(0f, 1f)
                                        if (isRemoteConnected) {
                                            onSendInput(
                                                ControlMessage.InputMove(
                                                    xNorm = cursorX,
                                                    yNorm = cursorY,
                                                    buttonsMask = if (dragLock) 1 else 0,
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                            .testTag("mouse_trackpad_surface"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.TouchApp, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(30.dp))
                            Text(
                                text = if (dragLock) "Drag Lock Active — Slide to drag" else "Slide to move cursor · Tap to click · Double-tap",
                                color = remoteColors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { if (isRemoteConnected) onSendInput(ControlMessage.InputTap(cursorX, cursorY, button = 1, clickCount = 1)) },
                            enabled = isRemoteConnected,
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlueAction),
                            modifier = Modifier.height(48.dp).testTag("workspace_left_click_btn"),
                        ) { Text("Left Click") }

                        OutlinedButton(
                            onClick = { if (isRemoteConnected) onSendInput(ControlMessage.InputTap(cursorX, cursorY, button = 2, clickCount = 1)) },
                            enabled = isRemoteConnected,
                            modifier = Modifier.height(48.dp).testTag("workspace_right_click_btn"),
                        ) { Text("Right Click", color = remoteColors.textPrimary) }

                        OutlinedButton(
                            onClick = { if (isRemoteConnected) onSendInput(ControlMessage.InputTap(cursorX, cursorY, button = 1, clickCount = 2)) },
                            enabled = isRemoteConnected,
                            modifier = Modifier.height(48.dp).testTag("workspace_double_click_btn"),
                        ) { Text("Double Click", color = remoteColors.textPrimary) }

                        FilterChip(
                            selected = dragLock,
                            onClick = {
                                val next = !dragLock
                                dragLock = next
                                if (isRemoteConnected) {
                                    onSendInput(
                                        ControlMessage.InputMove(
                                            xNorm = cursorX,
                                            yNorm = cursorY,
                                            buttonsMask = if (next) 1 else 0,
                                        ),
                                    )
                                }
                            },
                            label = { Text(if (dragLock) "Drag: ON" else "Drag Lock") },
                            modifier = Modifier.testTag("workspace_drag_lock_chip"),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Sensitivity ${String.format(Locale.US, "%.1fx", cursorSensitivity)}",
                            color = remoteColors.textMuted,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Slider(
                            value = cursorSensitivity,
                            onValueChange = onSetCursorSensitivity,
                            valueRange = 0.4f..2.5f,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { if (isRemoteConnected) onSendInput(ControlMessage.InputScroll(cursorX, cursorY, 0f, 0.25f)) },
                            modifier = Modifier.testTag("workspace_scroll_up_btn"),
                        ) { Icon(Icons.Filled.KeyboardArrowUp, "Scroll up", tint = remoteColors.textPrimary) }
                        IconButton(
                            onClick = { if (isRemoteConnected) onSendInput(ControlMessage.InputScroll(cursorX, cursorY, 0f, -0.25f)) },
                            modifier = Modifier.testTag("workspace_scroll_down_btn"),
                        ) { Icon(Icons.Filled.KeyboardArrowDown, "Scroll down", tint = remoteColors.textPrimary) }
                    }
                }
            }

            item {
                WorkspaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Keyboard, null, tint = remoteColors.cyanGlow)
                        Text("Linux Keyboard & Shortcuts", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(selected = modCtrl, onClick = { modCtrl = !modCtrl }, label = { Text("Ctrl") })
                        FilterChip(selected = modAlt, onClick = { modAlt = !modAlt }, label = { Text("Alt") })
                        FilterChip(selected = modShift, onClick = { modShift = !modShift }, label = { Text("Shift") })
                        FilterChip(selected = modSuper, onClick = { modSuper = !modSuper }, label = { Text("Super") })
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                modCtrl = true
                                sendChord(31)
                                modCtrl = false
                            },
                            enabled = isRemoteConnected,
                            modifier = Modifier.testTag("workspace_shortcut_copy"),
                        ) { Text("Ctrl+C", color = remoteColors.textPrimary) }
                        OutlinedButton(
                            onClick = {
                                modCtrl = true
                                sendChord(50)
                                modCtrl = false
                            },
                            enabled = isRemoteConnected,
                            modifier = Modifier.testTag("workspace_shortcut_paste"),
                        ) { Text("Ctrl+V", color = remoteColors.textPrimary) }
                        OutlinedButton(
                            onClick = {
                                modAlt = true
                                sendChord(61)
                                modAlt = false
                            },
                            enabled = isRemoteConnected,
                            modifier = Modifier.testTag("workspace_shortcut_alttab"),
                        ) { Text("Alt+Tab", color = remoteColors.textPrimary) }
                        OutlinedButton(
                            onClick = {
                                modCtrl = true
                                modAlt = true
                                sendChord(48)
                                modCtrl = false
                                modAlt = false
                            },
                            enabled = isRemoteConnected,
                            modifier = Modifier.testTag("workspace_shortcut_terminal"),
                        ) { Text("Ctrl+Alt+T", color = remoteColors.textPrimary) }
                        OutlinedButton(
                            onClick = { sendChord(111) },
                            enabled = isRemoteConnected,
                        ) { Text("Esc", color = remoteColors.textPrimary) }
                        OutlinedButton(
                            onClick = { sendChord(66) },
                            enabled = isRemoteConnected,
                        ) { Text("Enter", color = remoteColors.textPrimary) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = textDraft,
                            onValueChange = { textDraft = it },
                            placeholder = { Text("Type text to send to Linux desktop") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("workspace_keyboard_input"),
                        )
                        Button(
                            onClick = {
                                if (isRemoteConnected && textDraft.isNotEmpty()) {
                                    onSendInput(ControlMessage.InputText(textDraft))
                                    textDraft = ""
                                }
                            },
                            enabled = isRemoteConnected && textDraft.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlueAction),
                            modifier = Modifier.height(48.dp).testTag("workspace_send_text_btn"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, "Send text")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LinuxSystemInfoScreen(
    isRemoteConnected: Boolean,
    targetName: String,
    systemInfo: ControlMessage.SystemInfoResponse?,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    LaunchedEffect(isRemoteConnected) {
        if (isRemoteConnected) onRefresh()
    }

    WorkspaceScaffold(
        title = "System Information",
        subtitle = if (isRemoteConnected) "Live hardware & OS telemetry from $targetName" else "Connect to a Linux computer for live telemetry",
        titleTestTag = "system_info_title",
        onBack = onBack,
        trailingAction = {
            IconButton(onClick = onRefresh, modifier = Modifier.testTag("refresh_system_info_button")) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh system info", tint = remoteColors.cyanGlow)
            }
        },
    ) {
        if (!isRemoteConnected || systemInfo == null) {
            Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                WorkspaceCard {
                    Icon(Icons.Filled.Computer, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(32.dp))
                    Text(
                        text = if (isRemoteConnected) "Fetching Linux telemetry…" else "No Linux Desktop Connected",
                        color = remoteColors.textPrimary,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Pair with WiFiLink Desktop over Wi-Fi to inspect CPU, RAM, disk, battery, displays, and network state.",
                        color = remoteColors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (isRemoteConnected) {
                        Button(onClick = onRefresh, colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlueAction)) {
                            Text("Retry Telemetry Request")
                        }
                    }
                }
            }
            return@WorkspaceScaffold
        }

        val ramFrac = if (systemInfo.ramTotalBytes > 0) (systemInfo.ramUsedBytes.toFloat() / systemInfo.ramTotalBytes).coerceIn(0f, 1f) else 0f
        val diskFrac = if (systemInfo.diskTotalBytes > 0) (systemInfo.diskUsedBytes.toFloat() / systemInfo.diskTotalBytes).coerceIn(0f, 1f) else 0f

        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 760.dp),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                WorkspaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.Computer, null, tint = remoteColors.cyanGlow)
                        Column {
                            Text(systemInfo.hostname.ifBlank { targetName }, color = remoteColors.textPrimary, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${systemInfo.distro} ${systemInfo.osVersion} · Kernel ${systemInfo.kernelVersion}",
                                color = remoteColors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Text(
                        text = "Running Apps: ${systemInfo.runningAppsCount} · Capture: ${systemInfo.captureBackend.ifBlank { "Auto" }} · Input: ${systemInfo.inputBackend.ifBlank { "Auto" }}",
                        color = remoteColors.textMuted,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }

            item {
                WorkspaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Memory, null, tint = remoteColors.cyanGlow)
                        Text("Compute & Storage", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    }
                    MetricBarRow("CPU (${systemInfo.cpuCores} cores)", "${systemInfo.cpuPercent.roundToInt()}%", (systemInfo.cpuPercent / 100f).coerceIn(0f, 1f))
                    MetricBarRow("RAM", "${formatGb(systemInfo.ramUsedBytes)} / ${formatGb(systemInfo.ramTotalBytes)}", ramFrac)
                    MetricBarRow("Disk", "${formatGb(systemInfo.diskUsedBytes)} / ${formatGb(systemInfo.diskTotalBytes)}", diskFrac)
                    systemInfo.batteryPercent?.let { pct ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.BatteryChargingFull, null, tint = remoteColors.onlineGreen, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Battery: $pct%${if (systemInfo.isCharging) " (Charging)" else ""}",
                                color = remoteColors.textPrimary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            item {
                WorkspaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Wifi, null, tint = remoteColors.cyanGlow)
                        Text("Network & Displays", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        text = "Wi-Fi SSID: ${systemInfo.wifiSsid ?: "Ethernet / Local"} · Interface: ${systemInfo.interfaceName ?: "N/A"}",
                        color = remoteColors.textPrimary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "IPs: ${systemInfo.ipAddresses.joinToString(", ").ifBlank { "Unavailable" }}",
                        color = remoteColors.textMuted,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    if (systemInfo.monitors.isNotEmpty()) {
                        HorizontalDivider(color = remoteColors.glassStroke)
                        systemInfo.monitors.forEach { mon ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Filled.Monitor, null, tint = remoteColors.textMuted, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "${mon.name} (${mon.width}x${mon.height})${if (mon.isPrimary) " · Primary" else ""}",
                                    color = remoteColors.textPrimary,
                                    style = MaterialTheme.typography.bodySmall,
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
private fun MetricBarRow(label: String, valueText: String, fraction: Float) {
    val remoteColors = LocalRemoteColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = remoteColors.textMuted, style = MaterialTheme.typography.bodySmall)
            Text(valueText, color = remoteColors.textPrimary, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelMedium)
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = PrimaryBlueAction,
            trackColor = remoteColors.navyDeep,
        )
    }
}

private fun formatGb(bytes: Long): String =
    String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinuxApplicationManagerScreen(
    targetName: String,
    isRemoteConnected: Boolean,
    windows: List<DesktopWindowSummary>,
    processes: List<DesktopProcessSummary>,
    apps: List<InstalledAppSummary>,
    onRefreshWindows: () -> Unit,
    onPerformWindowAction: (WindowControlAction, String) -> Unit,
    onRefreshProcesses: () -> Unit,
    onRefreshApps: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onBack: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    var selectedSection by rememberSaveable { mutableIntStateOf(0) }
    var appSearch by rememberSaveable { mutableStateOf("") }
    var closeConfirmTarget by remember { mutableStateOf<DesktopWindowSummary?>(null) }

    LaunchedEffect(isRemoteConnected, selectedSection) {
        when (selectedSection) {
            0 -> if (isRemoteConnected) onRefreshWindows()
            1 -> if (isRemoteConnected) onRefreshProcesses()
            2 -> onRefreshApps()
        }
    }

    if (closeConfirmTarget != null) {
        val target = closeConfirmTarget!!
        AlertDialog(
            onDismissRequest = { closeConfirmTarget = null },
            containerColor = remoteColors.navyCard,
            title = { Text("Close Window?", color = remoteColors.textPrimary) },
            text = { Text("Close \"${target.title}\" on $targetName? Unsaved work inside that application may be lost.", color = remoteColors.textMuted) },
            confirmButton = {
                Button(
                    onClick = {
                        onPerformWindowAction(WindowControlAction.CLOSE, target.windowId)
                        closeConfirmTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.danger),
                ) { Text("Close Application") }
            },
            dismissButton = {
                TextButton(onClick = { closeConfirmTarget = null }) { Text("Cancel") }
            },
        )
    }

    WorkspaceScaffold(
        title = "Application Manager",
        subtitle = if (isRemoteConnected) "Windows, processes & launcher on $targetName" else "Desktop & local application controls",
        titleTestTag = "app_management_title",
        onBack = onBack,
        trailingAction = {
            IconButton(
                onClick = {
                    when (selectedSection) {
                        0 -> onRefreshWindows()
                        1 -> onRefreshProcesses()
                        else -> onRefreshApps()
                    }
                },
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh applications", tint = remoteColors.cyanGlow)
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize().widthIn(max = 760.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedSection == 0,
                    onClick = { selectedSection = 0 },
                    label = { Text("Windows (${windows.size})") },
                    modifier = Modifier.testTag("app_mgr_tab_windows"),
                )
                FilterChip(
                    selected = selectedSection == 1,
                    onClick = { selectedSection = 1 },
                    label = { Text("Processes (${processes.size})") },
                    modifier = Modifier.testTag("app_mgr_tab_processes"),
                )
                FilterChip(
                    selected = selectedSection == 2,
                    onClick = { selectedSection = 2 },
                    label = { Text("Launch (${apps.size})") },
                    modifier = Modifier.testTag("app_mgr_tab_launch"),
                )
            }

            when (selectedSection) {
                0 -> LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (windows.isEmpty()) {
                        item {
                            WorkspaceCard {
                                Text(
                                    text = if (isRemoteConnected) "No open windows reported yet. Tap Refresh above." else "Connect to a Linux desktop to list and control open windows.",
                                    color = remoteColors.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    } else {
                        items(windows, key = { it.windowId }) { win ->
                            WorkspaceCard(modifier = Modifier.testTag("window_card_${win.windowId}")) {
                                Text(win.title.ifBlank { win.appName }, color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${win.appName}${if (win.isMinimized) " · Minimized" else ""}${if (win.isActive) " · Active" else ""}", color = remoteColors.textMuted, style = MaterialTheme.typography.labelSmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(onClick = { onPerformWindowAction(WindowControlAction.FOCUS, win.windowId) }) {
                                        Text("Switch", color = remoteColors.cyanGlow)
                                    }
                                    OutlinedButton(onClick = { onPerformWindowAction(WindowControlAction.MINIMIZE, win.windowId) }) {
                                        Icon(Icons.Filled.Minimize, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Minimize", color = remoteColors.textPrimary)
                                    }
                                    OutlinedButton(onClick = { onPerformWindowAction(WindowControlAction.MAXIMIZE, win.windowId) }) {
                                        Icon(Icons.Filled.OpenInFull, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Maximize", color = remoteColors.textPrimary)
                                    }
                                    OutlinedButton(onClick = { closeConfirmTarget = win }) {
                                        Icon(Icons.Filled.Close, null, Modifier.size(16.dp), tint = LocalStatusColors.current.danger)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Close", color = LocalStatusColors.current.danger)
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(processes.take(60), key = { it.pid }) { proc ->
                        WorkspaceCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(proc.name, color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("PID ${proc.pid}${if (proc.command.isNotBlank()) " · ${proc.command}" else ""}", color = remoteColors.textMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                val memMb = (proc.memoryBytes / (1024.0 * 1024.0)).roundToInt()
                                Text(
                                    text = "CPU ${proc.cpuPercent.roundToInt()}% · ${memMb} MB",
                                    color = remoteColors.cyanGlow,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }

                else -> {
                    val filtered = remember(apps, appSearch) {
                        if (appSearch.isBlank()) apps else apps.filter {
                            it.appName.contains(appSearch, ignoreCase = true) || it.packageName.contains(appSearch, ignoreCase = true)
                        }
                    }
                    OutlinedTextField(
                        value = appSearch,
                        onValueChange = { appSearch = it },
                        placeholder = { Text("Search desktop applications") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered.take(80), key = { it.packageName }) { app ->
                            WorkspaceCard {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Filled.Apps, null, tint = remoteColors.cyanGlow)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(app.appName, color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                                        Text(app.packageName, color = remoteColors.textMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Button(
                                        onClick = { onLaunchApp(app.packageName) },
                                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlueAction),
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Launch")
                                    }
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
fun SecurityPermissionsWorkspaceScreen(
    isRemoteConnected: Boolean,
    targetName: String,
    policy: ControlMessage.PermissionPolicyStatus,
    trustedPeers: List<TrustedPeerEntity>,
    permissionSummary: PermissionSetupSummary,
    evaluateTrustStatus: (TrustedPeerEntity) -> TrustStatus,
    onUpdatePolicy: (Boolean?, Boolean?, Boolean?, Boolean?) -> Unit,
    onDisconnectAllDevices: () -> Unit,
    onRevokePeer: (String) -> Unit,
    onDeletePeer: (String) -> Unit,
    onOpenLocalPermissionSetup: () -> Unit,
    onBack: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    var confirmDisconnectAll by remember { mutableStateOf(false) }

    if (confirmDisconnectAll) {
        AlertDialog(
            onDismissRequest = { confirmDisconnectAll = false },
            containerColor = remoteColors.navyCard,
            title = { Text("Disconnect All Devices?", color = remoteColors.textPrimary) },
            text = { Text("This immediately terminates the active remote desktop session and disconnects all connected clients.", color = remoteColors.textMuted) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDisconnectAll = false
                        onDisconnectAllDevices()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.danger),
                ) { Text("Disconnect All") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnectAll = false }) { Text("Cancel") }
            },
        )
    }

    WorkspaceScaffold(
        title = "Permissions & Security",
        subtitle = "Explicit approvals, visible session state & trusted devices",
        titleTestTag = "security_permissions_title",
        onBack = onBack,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 760.dp),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                WorkspaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Shield, null, tint = if (isRemoteConnected) remoteColors.onlineGreen else remoteColors.cyanGlow)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isRemoteConnected) "Active Remote Session: $targetName" else "No Active Remote Session",
                                color = remoteColors.textPrimary,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = "Encrypted TLS transport · First-time pairing approval required on Linux host.",
                                color = remoteColors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Button(
                        onClick = { confirmDisconnectAll = true },
                        colors = ButtonDefaults.buttonColors(containerColor = LocalStatusColors.current.danger),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("disconnect_all_devices_button"),
                    ) {
                        Icon(Icons.Filled.Block, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Disconnect All Devices")
                    }
                }
            }

            item {
                WorkspaceCard {
                    Text("Linux Host Feature Authorizations", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    PolicyToggleRow("Screen Sharing (PipeWire / X11)", policy.allowScreenShare, isRemoteConnected) {
                        onUpdatePolicy(it, null, null, null)
                    }
                    PolicyToggleRow("Mouse & Keyboard Control", policy.allowRemoteInput, isRemoteConnected) {
                        onUpdatePolicy(null, it, null, null)
                    }
                    PolicyToggleRow("Remote File Access", policy.allowFileAccess, isRemoteConnected) {
                        onUpdatePolicy(null, null, it, null)
                    }
                    PolicyToggleRow("Application & Window Control", policy.allowAppControl, isRemoteConnected) {
                        onUpdatePolicy(null, null, null, it)
                    }
                }
            }

            item {
                WorkspaceCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Android Permissions (${permissionSummary.grantedPersistentCount}/${permissionSummary.totalPersistentCount})", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = onOpenLocalPermissionSetup) {
                            Text("Review Guide", color = remoteColors.cyanGlow)
                        }
                    }
                    Text("Trusted Devices (${trustedPeers.size})", color = remoteColors.textMuted, style = MaterialTheme.typography.labelMedium)
                }
            }

            items(trustedPeers, key = { it.peerId }) { peer ->
                val status = evaluateTrustStatus(peer)
                WorkspaceCard {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.VerifiedUser, null, tint = remoteColors.cyanGlow)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(peer.deviceName, color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                            Text("${peer.lastHost}:${peer.lastPort} · ${status.name}", color = remoteColors.textMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        if (status == TrustStatus.TRUSTED_ACTIVE) {
                            TextButton(onClick = { onRevokePeer(peer.peerId) }) {
                                Text("Revoke", color = LocalStatusColors.current.danger)
                            }
                        }
                        IconButton(onClick = { onDeletePeer(peer.peerId) }) {
                            Icon(Icons.Filled.DeleteOutline, "Remove device", tint = remoteColors.textMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PolicyToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = remoteColors.textPrimary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectionSettingsWorkspaceScreen(
    preferences: AppPreferences,
    localFingerprint: String,
    hybridDiagnostics: HybridConnectionDiagnostics = HybridConnectionDiagnostics(),
    onSetConnectionMode: (ConnectionMode) -> Unit = {},
    onSetTurnConfig: (String, String, String) -> Unit = { _, _, _ -> },
    onSetCustomRtdbUrl: (String) -> Unit = {},
    onSetAutoReconnect: (Boolean) -> Unit,
    onSetStreamQuality: (StreamQualityPreset) -> Unit,
    onSetTargetFps: (Int) -> Unit,
    onSetCursorSensitivity: (Float) -> Unit,
    onSetRelayConfig: (Boolean, String, String) -> Unit,
    onOpenQrPair: () -> Unit,
    onOpenManualConnect: () -> Unit,
    onBack: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    var relayEnabled by remember(preferences.relayEnabled) { mutableStateOf(preferences.relayEnabled) }
    var relayUrl by remember(preferences.relayUrl) { mutableStateOf(preferences.relayUrl) }
    var relayToken by remember(preferences.relayRoomToken) { mutableStateOf(preferences.relayRoomToken) }
    var turnUrl by remember(preferences.turnServerUrl) { mutableStateOf(preferences.turnServerUrl) }
    var turnUsername by remember(preferences.turnUsername) { mutableStateOf(preferences.turnUsername) }
    var turnCredential by remember(preferences.turnCredential) { mutableStateOf(preferences.turnCredential) }
    var rtdbUrl by remember(preferences.customRtdbUrl) { mutableStateOf(preferences.customRtdbUrl) }

    WorkspaceScaffold(
        title = "Connection Settings",
        subtitle = "Hybrid Auto / LAN mTLS / Online WebRTC & STUN/TURN",
        titleTestTag = "connection_settings_title",
        onBack = onBack,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 760.dp).testTag("connection_settings_list"),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                WorkspaceCard {
                    Text("Hybrid Connection Mode", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Active: ${hybridDiagnostics.activeTransport.label} · Network: ${hybridDiagnostics.networkType} · ICE: ${hybridDiagnostics.iceState}",
                        color = remoteColors.cyanGlow,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConnectionMode.entries.forEach { mode ->
                            FilterChip(
                                selected = preferences.connectionMode == mode,
                                onClick = { onSetConnectionMode(mode) },
                                label = { Text(mode.label) },
                                modifier = Modifier.testTag("settings_connection_mode_${mode.name}"),
                            )
                        }
                    }
                }
            }

            item {
                WorkspaceCard {
                    Text("Optional TURN Server & Realtime Database", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Public Google STUN servers are enabled automatically. Add an optional TURN relay for strict symmetric NAT / carrier firewalls or a custom RTDB URL for instant offline hooks.",
                        color = remoteColors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = turnUrl,
                        onValueChange = { turnUrl = it },
                        label = { Text("TURN Server URI (e.g. turn:host:3478)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("turn_url_input"),
                    )
                    OutlinedTextField(
                        value = turnUsername,
                        onValueChange = { turnUsername = it },
                        label = { Text("TURN Username") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("turn_username_input"),
                    )
                    OutlinedTextField(
                        value = turnCredential,
                        onValueChange = { turnCredential = it },
                        label = { Text("TURN Credential") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("turn_credential_input"),
                    )
                    Button(
                        onClick = { onSetTurnConfig(turnUrl, turnUsername, turnCredential) },
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlueAction),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_turn_settings_button"),
                    ) {
                        Text("Save STUN / TURN Config")
                    }
                    OutlinedTextField(
                        value = rtdbUrl,
                        onValueChange = { rtdbUrl = it },
                        label = { Text("Optional Firebase RTDB URL (https://...firebaseio.com)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("rtdb_url_input"),
                    )
                    OutlinedButton(
                        onClick = { onSetCustomRtdbUrl(rtdbUrl) },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_rtdb_url_button"),
                    ) {
                        Text("Save RTDB Presence URL", color = remoteColors.cyanGlow)
                    }
                }
            }

            item {
                WorkspaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Lan, null, tint = remoteColors.cyanGlow)
                        Text("Local Network (Wi-Fi / LAN)", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-discovery & fast reconnect", color = remoteColors.textPrimary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = preferences.autoReconnectTrusted, onCheckedChange = onSetAutoReconnect)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onOpenQrPair,
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlueAction),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scan QR")
                        }
                        OutlinedButton(
                            onClick = onOpenManualConnect,
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text("Manual IP", color = remoteColors.textPrimary)
                        }
                    }
                }
            }

            item {
                WorkspaceCard {
                    Text("Streaming Quality, FPS & Cursor", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StreamQualityPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = preferences.streamQualityPreset == preset,
                                onClick = { onSetStreamQuality(preset) },
                                label = { Text(preset.label) },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 60).forEach { fps ->
                            FilterChip(
                                selected = preferences.targetFps == fps,
                                onClick = { onSetTargetFps(fps) },
                                label = { Text("${fps} FPS") },
                            )
                        }
                    }
                    Text("Cursor sensitivity: ${String.format(Locale.US, "%.1fx", preferences.cursorSensitivity)}", color = remoteColors.textMuted, style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = preferences.cursorSensitivity,
                        onValueChange = onSetCursorSensitivity,
                        valueRange = 0.4f..2.5f,
                    )
                }
            }

            item {
                WorkspaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.SettingsEthernet, null, tint = remoteColors.cyanGlow)
                        Text("Optional Encrypted Remote Relay", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        text = "When direct LAN is unavailable, route authenticated TLS traffic through your configured relay with a pairing token. Unauthenticated internet access is never enabled.",
                        color = remoteColors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Enable Authenticated Relay Fallback", color = remoteColors.textPrimary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = relayEnabled, onCheckedChange = { relayEnabled = it })
                    }
                    OutlinedTextField(
                        value = relayUrl,
                        onValueChange = { relayUrl = it },
                        label = { Text("Relay Endpoint (tls:// or wss://)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = relayToken,
                        onValueChange = { relayToken = it },
                        label = { Text("Authenticated Pairing Token") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onSetRelayConfig(relayEnabled, relayUrl.trim(), relayToken.trim()) },
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlueAction),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_relay_settings_button"),
                    ) {
                        Text("Save Relay Configuration")
                    }
                    Text(
                        text = "Device Cert Fingerprint: ${localFingerprint.take(36)}…",
                        color = remoteColors.textMuted,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}
