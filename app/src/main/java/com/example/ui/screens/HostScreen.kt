package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.controller.QrCodeTools
import com.example.core.model.ActiveAppInfo
import com.example.core.model.HybridConnectionDiagnostics
import com.example.core.model.IncomingPairingRequest
import com.example.core.model.NetworkReadiness
import com.example.core.model.TrustDuration
import com.example.core.network.HostSessionInfo
import com.example.ui.components.DetectedAppPanel
import com.example.ui.components.IncomingPairingApprovalDialog
import com.example.ui.components.StatusBadge
import com.example.ui.components.createEntireScreenCaptureIntent
import com.example.ui.components.launchAllFilesAccessRequest
import com.example.ui.components.launchDeviceAdminActivation
import com.example.ui.components.openDeviceAdminSettings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRemoteColors
import com.example.ui.theme.LocalStatusColors

@Composable
fun HostScreen(
    deviceName: String,
    localFingerprint: String,
    networkReadiness: NetworkReadiness,
    hostDiscoverable: Boolean,
    hostPin: String,
    hostPort: Int?,
    pairingQrUri: String?,
    activeClient: HostSessionInfo?,
    connectedClients: List<HostSessionInfo> = emptyList(),
    incomingPairing: IncomingPairingRequest?,
    isSharingScreen: Boolean,
    needsFreshProjectionConsent: Boolean,
    isAccessibilityEnabled: Boolean,
    hasUsageAccess: Boolean,
    isAudioPermissionGranted: Boolean = false,
    isStreamingAudio: Boolean = false,
    isDeviceAdminActive: Boolean = false,
    isAllFilesAccessGranted: Boolean = false,
    localActiveApp: ActiveAppInfo?,
    defaultTrustDuration: TrustDuration,
    isExpandedWidth: Boolean,
    onToggleDiscoverable: (Boolean) -> Unit,
    onRotatePin: () -> Unit,
    onApprovePairing: (String, TrustDuration) -> Unit,
    onDenyPairing: (String) -> Unit,
    onMediaProjectionResult: (Int, Intent?) -> Unit,
    onStopScreenSharing: () -> Unit,
    onEmergencyStop: () -> Unit,
    onDisconnectClient: (String) -> Unit = {},
    onPermissionsChanged: () -> Unit = {},
    hybridDiagnostics: HybridConnectionDiagnostics = HybridConnectionDiagnostics(),
    isInternetAvailable: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val statusColors = LocalStatusColors.current
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            onMediaProjectionResult(result.resultCode, result.data)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(createEntireScreenCaptureIntent(mpm))
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        onPermissionsChanged()
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { _ ->
        onPermissionsChanged()
    }

    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        onPermissionsChanged()
    }

    fun requestScreenCaptureConsent() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(createEntireScreenCaptureIntent(mpm))
        }
    }

    if (incomingPairing != null) {
        IncomingPairingApprovalDialog(
            request = incomingPairing,
            defaultDuration = defaultTrustDuration,
            onApprove = { duration -> onApprovePairing(incomingPairing.peerId, duration) },
            onDeny = { onDenyPairing(incomingPairing.peerId) },
        )
    }

    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            icon = { Icon(Icons.Filled.TouchApp, contentDescription = null) },
            title = { Text("Enable Remote Input Control") },
            text = {
                Text(
                    "To inject remote taps, swipes, drag-and-drop, and navigation actions on this device, Android requires you to explicitly turn on the \"WiFiLink Remote Control\" accessibility service in System Settings.\n\n" +
                        "WiFiLink only dispatches gestures from paired LAN controllers while Host Mode is active and never reads or collects screen content.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAccessibilityDisclosure = false
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            },
                        )
                    },
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAccessibilityDisclosure = false }) {
                    Text("Not Now")
                }
            },
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (isExpandedWidth) 1080.dp else 680.dp)
                .testTag("host_lazy_column"),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val effectiveClients = if (connectedClients.isNotEmpty()) {
                connectedClients
            } else {
                listOfNotNull(activeClient)
            }

            item {
                HostHeroCard(
                    deviceName = deviceName,
                    networkReadiness = networkReadiness,
                    hostDiscoverable = hostDiscoverable,
                    isSharingScreen = isSharingScreen,
                    isAccessibilityEnabled = isAccessibilityEnabled,
                    hybridDiagnostics = hybridDiagnostics,
                    isInternetAvailable = isInternetAvailable,
                    onToggleDiscoverable = onToggleDiscoverable,
                    onEmergencyStop = onEmergencyStop,
                )
            }

            if (effectiveClients.isNotEmpty()) {
                item {
                    ConnectedControllersCard(
                        clients = effectiveClients,
                        onDisconnectClient = onDisconnectClient,
                        onDisconnectAll = onEmergencyStop,
                    )
                }
            }

            if (hostDiscoverable && localActiveApp != null) {
                item {
                    DetectedAppPanel(
                        deviceName = deviceName,
                        activeApp = localActiveApp,
                        title = "App Broadcast to Paired Controller",
                    )
                }
            }

            if (isExpandedWidth) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            PairingCredentialsCard(
                                hostDiscoverable = hostDiscoverable,
                                hostPin = hostPin,
                                hostPort = hostPort,
                                localIp = networkReadiness.localIpAddress,
                                fingerprint = localFingerprint,
                                pairingQrUri = pairingQrUri,
                                onRotatePin = onRotatePin,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            PermissionGatesCard(
                                hostDiscoverable = hostDiscoverable,
                                connectedClients = effectiveClients,
                                isSharingScreen = isSharingScreen,
                                needsFreshConsent = needsFreshProjectionConsent,
                                isAccessibilityEnabled = isAccessibilityEnabled,
                                hasUsageAccess = hasUsageAccess,
                                isAudioPermissionGranted = isAudioPermissionGranted,
                                isStreamingAudio = isStreamingAudio,
                                isDeviceAdminActive = isDeviceAdminActive,
                                isAllFilesAccessGranted = isAllFilesAccessGranted,
                                onRequestScreenCapture = { requestScreenCaptureConsent() },
                                onStopScreenSharing = onStopScreenSharing,
                                onOpenAccessibility = { showAccessibilityDisclosure = true },
                                onOpenUsageAccess = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                    )
                                },
                                onRequestAudioPermission = {
                                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                onRequestDeviceAdmin = {
                                    launchDeviceAdminActivation(context) { intent ->
                                        deviceAdminLauncher.launch(intent)
                                    }
                                },
                                onManageDeviceAdmin = {
                                    openDeviceAdminSettings(context)
                                },
                                onRequestAllFilesAccess = {
                                    launchAllFilesAccessRequest(context) {
                                        legacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                    }
                                },
                            )
                        }
                    }
                }
            } else {
                item {
                    PairingCredentialsCard(
                        hostDiscoverable = hostDiscoverable,
                        hostPin = hostPin,
                        hostPort = hostPort,
                        localIp = networkReadiness.localIpAddress,
                        fingerprint = localFingerprint,
                        pairingQrUri = pairingQrUri,
                        onRotatePin = onRotatePin,
                    )
                }

                item {
                    PermissionGatesCard(
                        hostDiscoverable = hostDiscoverable,
                        connectedClients = effectiveClients,
                        isSharingScreen = isSharingScreen,
                        needsFreshConsent = needsFreshProjectionConsent,
                        isAccessibilityEnabled = isAccessibilityEnabled,
                        hasUsageAccess = hasUsageAccess,
                        isAudioPermissionGranted = isAudioPermissionGranted,
                        isStreamingAudio = isStreamingAudio,
                        isDeviceAdminActive = isDeviceAdminActive,
                        isAllFilesAccessGranted = isAllFilesAccessGranted,
                        onRequestScreenCapture = { requestScreenCaptureConsent() },
                        onStopScreenSharing = onStopScreenSharing,
                        onOpenAccessibility = { showAccessibilityDisclosure = true },
                        onOpenUsageAccess = {
                            context.startActivity(
                                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                },
                            )
                        },
                        onRequestAudioPermission = {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onRequestDeviceAdmin = {
                            launchDeviceAdminActivation(context) { intent ->
                                deviceAdminLauncher.launch(intent)
                            }
                        },
                        onManageDeviceAdmin = {
                            openDeviceAdminSettings(context)
                        },
                        onRequestAllFilesAccess = {
                            launchAllFilesAccessRequest(context) {
                                legacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HostHeroCard(
    deviceName: String,
    networkReadiness: NetworkReadiness,
    hostDiscoverable: Boolean,
    isSharingScreen: Boolean,
    isAccessibilityEnabled: Boolean,
    hybridDiagnostics: HybridConnectionDiagnostics,
    isInternetAvailable: Boolean,
    onToggleDiscoverable: (Boolean) -> Unit,
    onEmergencyStop: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    val remoteColors = LocalRemoteColors.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box {
            Image(
                painter = painterResource(id = R.drawable.img_lan_topology_hero),
                contentDescription = "WiFiLink LAN topology illustration",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(114.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(114.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                remoteColors.scrimTop,
                                remoteColors.scrimBottom,
                            ),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Host Mode · $deviceName",
                            style = MaterialTheme.typography.titleLarge,
                            color = remoteColors.textPrimary,
                        )
                        Text(
                            text = "${networkReadiness.networkLabel} · ${hybridDiagnostics.networkType}",
                            style = MaterialTheme.typography.labelSmall,
                            color = remoteColors.textMuted,
                        )
                    }
                    Switch(
                        checked = hostDiscoverable,
                        onCheckedChange = onToggleDiscoverable,
                        enabled = networkReadiness.isWifiOrLanConnected || isInternetAvailable || hostDiscoverable,
                        modifier = Modifier.testTag("host_discoverable_switch"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(
                        text = when {
                            isSharingScreen -> "LIVE SCREEN SHARING"
                            hostDiscoverable && isInternetAvailable && isAccessibilityEnabled -> "HYBRID LAN + ONLINE READY"
                            hostDiscoverable && isAccessibilityEnabled -> "AUTO-HOST & SCREEN READY"
                            hostDiscoverable -> "DISCOVERABLE ON LAN"
                            isInternetAvailable -> "ONLINE WEBRTC STANDBY"
                            else -> "HOST OFFLINE"
                        },
                        textColor = when {
                            isSharingScreen || (hostDiscoverable && isAccessibilityEnabled) -> statusColors.healthy
                            hostDiscoverable || isInternetAvailable -> remoteColors.cyanGlow
                            else -> remoteColors.textMuted
                        },
                        containerColor = remoteColors.badgeContainer,
                    )
                    if (hostDiscoverable || isSharingScreen) {
                        Button(
                            onClick = onEmergencyStop,
                            colors = ButtonDefaults.buttonColors(containerColor = statusColors.danger),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("emergency_stop_button"),
                        ) {
                            Icon(Icons.Filled.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Emergency Stop")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectedControllersCard(
    clients: List<HostSessionInfo>,
    onDisconnectClient: (String) -> Unit,
    onDisconnectAll: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = statusColors.healthyContainer,
        border = BorderStroke(1.dp, statusColors.healthy.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("connected_controllers_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (clients.size == 1) {
                        "Active Controller (1)"
                    } else {
                        "Connected Controllers (${clients.size})"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = statusColors.healthy,
                )
                if (clients.size > 1) {
                    TextButton(onClick = onDisconnectAll) {
                        Text("Disconnect All", color = statusColors.danger)
                    }
                }
            }

            clients.forEach { client ->
                val accountSuffix = client.controllerAccountName
                    ?.takeIf { it.isNotBlank() }
                    ?.let { " · Account: $it" }
                    .orEmpty()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("host_client_row_${client.controllerPeerId}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${client.controllerName}$accountSuffix",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${client.controllerPlatform.label} · ${client.remoteAddress}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = { onDisconnectClient(client.controllerPeerId) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = statusColors.danger),
                        border = BorderStroke(1.dp, statusColors.danger),
                        modifier = Modifier.testTag("disconnect_host_client_${client.controllerPeerId}"),
                    ) {
                        Text("Disconnect")
                    }
                }
            }
        }
    }
}

@Composable
private fun PairingCredentialsCard(
    hostDiscoverable: Boolean,
    hostPin: String,
    hostPort: Int?,
    localIp: String?,
    fingerprint: String,
    pairingQrUri: String?,
    onRotatePin: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    val qrBitmap = remember(pairingQrUri) {
        pairingQrUri?.let { runCatching { QrCodeTools.generateQrBitmap(it, 420) }.getOrNull() }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Pairing QR & 6-Digit PIN", style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onRotatePin, modifier = Modifier.testTag("rotate_pin_button")) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Generate new PIN")
                }
            }

            if (hostDiscoverable && qrBitmap != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "WiFiLink Host Pairing QR Code",
                        modifier = Modifier
                            .size(96.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .padding(4.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "PAIRING PIN",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${hostPin.take(3)} ${hostPin.drop(3)}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("host_pin_display"),
                        )
                        Text(
                            text = "${localIp ?: "--"}:${hostPort ?: "--"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(
                    text = "Turn on Discoverable on LAN above to generate a live pairing QR code + PIN.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (fingerprint.isNotEmpty()) {
                Text(
                    text = "TLS SHA-256: $fingerprint",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PermissionGatesCard(
    hostDiscoverable: Boolean,
    connectedClients: List<HostSessionInfo>,
    isSharingScreen: Boolean,
    needsFreshConsent: Boolean,
    isAccessibilityEnabled: Boolean,
    hasUsageAccess: Boolean,
    isAudioPermissionGranted: Boolean,
    isStreamingAudio: Boolean,
    isDeviceAdminActive: Boolean,
    isAllFilesAccessGranted: Boolean,
    onRequestScreenCapture: () -> Unit,
    onStopScreenSharing: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onManageDeviceAdmin: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Security & Permission Separation",
                style = MaterialTheme.typography.titleMedium,
            )

            // Gate 1: Connection Authorization
            GateRow(
                icon = Icons.Filled.Lock,
                title = "1. Connection Authorization",
                subtitle = when {
                    connectedClients.size > 1 -> "Authorized (${connectedClients.size}): " +
                        connectedClients.joinToString(", ") { client ->
                            val acct = client.controllerAccountName?.takeIf { it.isNotBlank() }
                            if (acct != null) "${client.controllerName} ($acct)" else client.controllerName
                        }
                    connectedClients.size == 1 -> {
                        val c = connectedClients.first()
                        val acct = c.controllerAccountName?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                        "Authorized: ${c.controllerName}$acct"
                    }
                    hostDiscoverable -> "Waiting for paired or approved controller"
                    else -> "Host offline — enable discoverability when ready"
                },
                isReady = connectedClients.isNotEmpty(),
                actionLabel = null,
                onAction = null,
            )

            // Gate 2: High-FPS Screen Sharing (30–60 FPS H.264) or Accessibility Fallback
            GateRow(
                icon = Icons.Filled.Cast,
                title = if (isSharingScreen) "2. High-FPS Screen Stream (30–60 FPS)" else "2. Screen Mirroring",
                subtitle = when {
                    isSharingScreen -> "Hardware 30–60 FPS H.264 MediaProjection active"
                    isAccessibilityEnabled -> "Accessibility Mirror (~1 FPS Android OS cap) — tap Enable 60 FPS for 30–60 FPS hardware capture"
                    else -> "Accessibility off & capture off. Enable Accessibility or tap Enable 60 FPS"
                },
                isReady = isSharingScreen || isAccessibilityEnabled,
                actionLabel = if (isSharingScreen) "Pause Share" else "Enable 60 FPS",
                onAction = if (isSharingScreen) onStopScreenSharing else onRequestScreenCapture,
                buttonTestTag = "screen_share_toggle_button",
            )

            // Gate 3: Remote Input & Active App Detection (AccessibilityService)
            GateRow(
                icon = Icons.Filled.TouchApp,
                title = "3. Remote Input & App Detection",
                subtitle = if (isAccessibilityEnabled) {
                    "WiFiLink Accessibility Service active for cross-app gestures & active-app detection"
                } else {
                    "View-only until you explicitly activate Remote Control in Accessibility Settings"
                },
                isReady = isAccessibilityEnabled,
                actionLabel = if (isAccessibilityEnabled) "Manage" else "Activate",
                onAction = onOpenAccessibility,
                buttonTestTag = "accessibility_setup_button",
            )

            // Gate 4: Required App Usage Access
            GateRow(
                icon = Icons.Filled.QueryStats,
                title = "4. App Usage Access",
                subtitle = if (hasUsageAccess) {
                    "Granted — resolves foreground activity & icon metadata where Android permits"
                } else {
                    "Required for foreground app detection across third-party apps"
                },
                isReady = hasUsageAccess,
                actionLabel = if (hasUsageAccess) null else "Allow",
                onAction = if (hasUsageAccess) null else onOpenUsageAccess,
                buttonTestTag = "usage_access_setup_button",
            )

            // Gate 5: Real-Time Device Audio & Microphone Streaming
            GateRow(
                icon = Icons.Filled.Mic,
                title = "5. Device Audio & Microphone",
                subtitle = when {
                    isStreamingAudio && isSharingScreen -> "Streaming live Screen + Device Audio over LAN / WebRTC"
                    isStreamingAudio -> "Live microphone audio streaming active over LAN / WebRTC"
                    isAudioPermissionGranted && isSharingScreen -> "Granted — Microphone & Screen Share Device Audio ready"
                    isAudioPermissionGranted -> "Mic ready — enable Screen Share (Gate 2) for internal Device Audio capture"
                    else -> "Required for Real-Time Audio streaming & recording from Host device"
                },
                isReady = isAudioPermissionGranted,
                actionLabel = if (isAudioPermissionGranted) null else "Grant Audio",
                onAction = if (isAudioPermissionGranted) null else onRequestAudioPermission,
                buttonTestTag = "audio_permission_setup_button",
            )

            // Gate 6: Zero-permission Always-On Background Running
            val context = LocalContext.current
            GateRow(
                icon = Icons.Filled.Refresh,
                title = "6. Always-On Background Running",
                subtitle = "Active automatically via Foreground Service, JobScheduler & FCM wake — no battery permission required",
                isReady = true,
                actionLabel = "Active",
                onAction = {
                    com.example.host.HostForegroundService.startListening(context)
                    com.example.host.BackgroundKeepaliveJobService.ensurePeriodicScheduled(context)
                },
                buttonTestTag = "host_background_active_button",
            )

            // Gate 7: Device Administrator
            GateRow(
                icon = Icons.Filled.AdminPanelSettings,
                title = "7. Device Administrator",
                subtitle = if (isDeviceAdminActive) {
                    "Active — WiFiLink is registered as a Device Administrator"
                } else {
                    "Activate Android Device Administrator directly from WiFiLink"
                },
                isReady = isDeviceAdminActive,
                actionLabel = if (isDeviceAdminActive) "Manage" else "Activate",
                onAction = if (isDeviceAdminActive) onManageDeviceAdmin else onRequestDeviceAdmin,
                buttonTestTag = "host_device_admin_button",
            )

            // Gate 8: Full Device File Manager (All Files Access)
            GateRow(
                icon = Icons.Filled.FolderOpen,
                title = "8. All Files Access (File Manager)",
                subtitle = if (isAllFilesAccessGranted) {
                    "Granted — full device storage (Downloads, DCIM, Documents, APKs) accessible"
                } else {
                    "Required for full device file manager browsing & drag-and-drop sharing"
                },
                isReady = isAllFilesAccessGranted,
                actionLabel = if (isAllFilesAccessGranted) null else "Allow",
                onAction = if (isAllFilesAccessGranted) null else onRequestAllFilesAccess,
                buttonTestTag = "host_all_files_access_button",
            )
        }
    }
}

@Composable
private fun GateRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    isReady: Boolean,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    buttonTestTag: String? = null,
) {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isReady) Icons.Filled.CheckCircle else icon,
                contentDescription = null,
                tint = if (isReady) statusColors.healthy else statusColors.warning,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            if (actionLabel != null && onAction != null) {
                FilledTonalButton(
                    onClick = onAction,
                    modifier = if (buttonTestTag != null) Modifier.testTag(buttonTestTag) else Modifier,
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}
