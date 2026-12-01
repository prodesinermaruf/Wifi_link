package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.data.AppPreferences
import com.example.core.data.ConnectionHistoryEntity
import com.example.core.data.TrustedPeerEntity
import com.example.core.firebase.OnlineDeviceNode
import com.example.core.firebase.ParentalCommandAction
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AudioRecordingItem
import com.example.core.model.AudioSourceMode
import com.example.core.model.AuthenticatedUser
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.FileTransferProgress
import com.example.core.model.InstalledAppSummary
import com.example.core.model.NetworkReadiness
import com.example.core.model.PermissionSetupSummary
import com.example.core.model.RemoteAudioState
import com.example.core.model.RemoteFileEntry
import com.example.core.model.StreamQualityPreset
import com.example.core.model.SystemActionType
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.core.model.TrustStatus
import com.example.core.model.WiFiLinkPermissionKind
import com.example.ui.components.DevicePairingSheetDialog
import com.example.ui.components.GlassNavyCard
import com.example.ui.components.MainDeviceHeroIllustration
import com.example.ui.components.ManualConnectDialog
import com.example.ui.components.MultiDevicePromoIllustration
import com.example.ui.components.PairingPinDialog
import com.example.ui.components.PermissionChecklistRow
import com.example.ui.components.PermissionRevocationBanner
import com.example.ui.components.PermissionSetupDialog
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.StatusBadge
import com.example.ui.components.TrustStatusBadge
import com.example.ui.components.WiFiLinkBrandWavesIcon
import com.example.ui.components.createEntireScreenCaptureIntent
import com.example.ui.components.launchDeviceAdminActivation
import com.example.ui.components.launchPermissionRequest
import com.example.ui.components.platformIcon
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.RemoteCyanGlow
import com.example.ui.theme.RemoteElectricBlue
import com.example.ui.theme.RemoteGlassStroke
import com.example.ui.theme.RemoteNavyCard
import com.example.ui.theme.RemoteNavyDeep
import com.example.ui.theme.RemoteNavyMid
import com.example.ui.theme.RemoteOfflineSlate
import com.example.ui.theme.RemoteOfflineSlateContainer
import com.example.ui.theme.RemoteOnlineGreen
import com.example.ui.theme.RemoteOnlineGreenContainer
import com.example.ui.theme.RemoteProGold
import com.example.ui.theme.RemoteProGoldContainer
import com.example.ui.theme.RemotePurpleAccent
import com.example.ui.theme.RemotePurpleGlowContainer
import com.example.ui.theme.RemoteTextMuted
import com.example.ui.theme.RemoteTextPrimary

import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.Mouse
import com.example.core.model.DesktopProcessSummary
import com.example.core.model.DesktopWindowSummary
import com.example.core.model.WindowControlAction
import com.example.ui.theme.PrimaryBlueAction

enum class RemoteSubTab {
    DEVICES,
    PERMISSIONS,
    TRUSTED,
}

enum class RemoteActionRoute {
    NONE,
    FILE_MANAGER,
    APP_MANAGEMENT,
    SCREEN_TIME,
    DEVICE_SETTINGS,
    REAL_TIME_AUDIO,
    MOUSE_KEYBOARD,
    SYSTEM_INFO,
    PERMISSIONS_SECURITY,
    CONNECTION_SETTINGS,
}

private data class UnifiedDeviceRowModel(
    val peerId: String,
    val name: String,
    val platform: DevicePlatform,
    val host: String,
    val port: Int,
    val isOnline: Boolean,
    val trustStatus: TrustStatus,
    val discoveredPeer: DiscoveredPeer?,
    val trustedEntity: TrustedPeerEntity?,
)

@Composable
fun RemoteDashboardScreen(
    deviceName: String,
    localPlatform: DevicePlatform,
    localFingerprint: String,
    localBatteryPercent: Int?,
    networkReadiness: NetworkReadiness,
    discoveredPeers: List<DiscoveredPeer>,
    trustedPeers: List<TrustedPeerEntity>,
    connectionHistory: List<ConnectionHistoryEntity>,
    preferences: AppPreferences,
    permissionSummary: PermissionSetupSummary,
    activeRemoteApp: ActiveAppInfo?,
    localActiveApp: ActiveAppInfo?,
    localFileList: ControlMessage.FileListResponse,
    remoteFileList: ControlMessage.FileListResponse,
    localFilePreview: ControlMessage.FilePreviewResponse?,
    remoteFilePreview: ControlMessage.FilePreviewResponse?,
    fileTransferState: FileTransferProgress?,
    installedApps: List<InstalledAppSummary>,
    identityChangeWarning: String?,
    isDiscovering: Boolean,
    connectionState: ConnectionState,
    onRefreshDiscovery: () -> Unit,
    onConnectPeer: (DiscoveredPeer) -> Unit,
    onConnectTrusted: (TrustedPeerEntity) -> Unit,
    onConnectQr: (String, TrustDuration) -> Boolean,
    onConnectManual: (String, Int, String?, TrustDuration) -> Unit,
    onSubmitPairingPin: (String, TrustDuration) -> Unit,
    onReconnectNow: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenViewer: (viewOnly: Boolean) -> Unit,
    evaluateTrustStatus: (TrustedPeerEntity) -> TrustStatus,
    onUpdateDuration: (String, TrustDuration) -> Unit,
    onRevokePeer: (String) -> Unit,
    onDeletePeer: (String) -> Unit,
    onClearConnectionHistory: () -> Unit,
    onSetDeviceName: (String) -> Unit,
    onSetDefaultTrust: (TrustDuration) -> Unit,
    onSetStreamQuality: (StreamQualityPreset) -> Unit,
    onSetDefaultTouchMode: (TouchControlMode) -> Unit,
    onSetAutoReconnectTrusted: (Boolean) -> Unit,
    onRecheckPermissions: () -> Unit,
    onMarkSetupCompleted: () -> Unit,
    onDismissRevocations: () -> Unit,
    onClearIdentityChangeWarning: () -> Unit,
    onSetLocalStorageTreeUri: (String?) -> Unit,
    onRefreshLocalFiles: (String, Boolean) -> Unit,
    onRefreshRemoteFiles: (String) -> Unit,
    onOpenFileEntry: (isRemoteTab: Boolean, RemoteFileEntry) -> Unit,
    onRenameFileEntry: (isRemoteTab: Boolean, String, String) -> Unit,
    onCopyOrMoveFiles: (isRemoteTab: Boolean, List<String>, String, Boolean) -> Unit,
    onDeleteFileEntries: (isRemoteTab: Boolean, List<String>) -> Unit,
    onUploadLocalEntries: (List<RemoteFileEntry>, String) -> Unit,
    onUploadPickedUri: (Uri, String) -> Unit,
    onDownloadRemoteEntries: (List<RemoteFileEntry>) -> Unit,
    onDismissFilePreview: () -> Unit,
    onDismissTransferState: () -> Unit,
    onRefreshApps: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onUpdateScreenTimePolicy: (Int, Boolean, Set<String>) -> Unit,
    onSendSystemAction: (SystemActionType) -> Unit,
    remoteAudioState: RemoteAudioState = RemoteAudioState(),
    audioRecordings: List<AudioRecordingItem> = emptyList(),
    playingAudioPath: String? = null,
    onToggleRealtimeAudio: (Boolean) -> Unit = {},
    onSelectAudioSource: (AudioSourceMode) -> Unit = {},
    onSetRemoteAudioMuted: (Boolean) -> Unit = {},
    onToggleAudioRecording: () -> Unit = {},
    onRefreshAudioRecordings: () -> Unit = {},
    onTogglePlayRecording: (String) -> Unit = {},
    onSendRecordingToRemote: (AudioRecordingItem) -> Unit = {},
    onDeleteAudioRecording: (String) -> Unit = {},
    onMediaProjectionResult: (Int, Intent?) -> Unit = { _, _ -> },
    remoteSystemInfo: ControlMessage.SystemInfoResponse? = null,
    remoteWindows: List<DesktopWindowSummary> = emptyList(),
    remoteProcesses: List<DesktopProcessSummary> = emptyList(),
    remotePermissionPolicy: ControlMessage.PermissionPolicyStatus = ControlMessage.PermissionPolicyStatus(),
    onCancelTransfer: (String) -> Unit = {},
    onCreateManagedFolder: (Boolean, String, String) -> Unit = { _, _, _ -> },
    onSearchRemoteFiles: (String, String) -> Unit = { _, _ -> },
    onRefreshSystemInfo: () -> Unit = {},
    onRefreshWindows: () -> Unit = {},
    onPerformWindowAction: (WindowControlAction, String) -> Unit = { _, _ -> },
    onRefreshProcesses: () -> Unit = {},
    onSetTargetFps: (Int) -> Unit = {},
    onSetCursorSensitivity: (Float) -> Unit = {},
    onSetRelayConfig: (Boolean, String, String) -> Unit = { _, _, _ -> },
    onUpdateRemotePermissionPolicy: (Boolean?, Boolean?, Boolean?, Boolean?) -> Unit = { _, _, _, _ -> },
    onDisconnectAllDevices: () -> Unit = {},
    onSendRemoteInput: (ControlMessage) -> Unit = {},
    currentUser: AuthenticatedUser? = null,
    onlineDevices: List<OnlineDeviceNode> = emptyList(),
    localDeviceId: String = "",
    onlineCommandBusy: Boolean = false,
    onlineStatusNotice: String? = null,
    onSendOnlineCommand: (OnlineDeviceNode, ParentalCommandAction, Int?) -> Unit = { _, _, _ -> },
    onConnectOnlineLan: (OnlineDeviceNode) -> Unit = {},
    onDismissOnlineNotice: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var activeTab by rememberSaveable { mutableStateOf(RemoteSubTab.DEVICES) }
    var actionRoute by rememberSaveable { mutableStateOf(RemoteActionRoute.NONE) }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var showPairingSheet by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var qrParseError by remember { mutableStateOf<String?>(null) }
    var pendingViewerViewOnly by remember { mutableStateOf<Boolean?>(null) }

    val connectedMetrics = (connectionState as? ConnectionState.Connected)?.metrics
    val isRemoteConnected = connectedMetrics != null
    val activeTargetName = connectedMetrics?.peerName ?: deviceName

    androidx.compose.runtime.LaunchedEffect(isRemoteConnected, pendingViewerViewOnly) {
        val pending = pendingViewerViewOnly
        if (isRemoteConnected && pending != null) {
            pendingViewerViewOnly = null
            onOpenViewer(pending)
        }
    }
    val hasUsageAccess = permissionSummary.stateFor(WiFiLinkPermissionKind.USAGE_STATS)?.isGranted == true

    if (showPermissionDialog) {
        PermissionSetupDialog(
            summary = permissionSummary,
            onRecheckPermissions = onRecheckPermissions,
            onCompleteSetup = onMarkSetupCompleted,
            onDismiss = { showPermissionDialog = false },
        )
    }

    if (showPairingSheet) {
        DevicePairingSheetDialog(
            onScanQr = { showQrScanner = true },
            onManualIpPin = { showManualDialog = true },
            onRescanLan = onRefreshDiscovery,
            onDismiss = { showPairingSheet = false },
        )
    }

    if (showQrScanner) {
        QrScannerDialog(
            defaultDuration = preferences.defaultTrustDuration,
            onQrScanned = { raw, dur ->
                val ok = onConnectQr(raw, dur)
                if (ok) {
                    qrParseError = null
                    showQrScanner = false
                } else {
                    qrParseError = "Unrecognized WiFiLink pairing QR code."
                }
            },
            onDismiss = { showQrScanner = false },
        )
    }

    if (showManualDialog) {
        ManualConnectDialog(
            defaultDuration = preferences.defaultTrustDuration,
            onConnect = { host, port, pin, dur ->
                showManualDialog = false
                onConnectManual(host, port, pin, dur)
            },
            onDismiss = { showManualDialog = false },
        )
    }

    if (connectionState is ConnectionState.PairingRequired) {
        PairingPinDialog(
            peerName = connectionState.peerName,
            host = connectionState.host,
            fingerprint = connectionState.fingerprint,
            errorMessage = connectionState.errorMessage,
            defaultDuration = preferences.defaultTrustDuration,
            onSubmit = { pin, dur -> onSubmitPairingPin(pin, dur) },
            onDismiss = onDisconnect,
        )
    }

    if (actionRoute != RemoteActionRoute.NONE) {
        AnimatedContent(
            targetState = actionRoute,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "remote_action_route",
        ) { route ->
            when (route) {
                RemoteActionRoute.FILE_MANAGER -> FileManagerActionScreen(
                    targetName = activeTargetName,
                    localDeviceName = deviceName,
                    isRemoteConnected = isRemoteConnected,
                    localFileList = localFileList,
                    remoteFileList = remoteFileList,
                    localPreview = localFilePreview,
                    remotePreview = remoteFilePreview,
                    localStorageTreeUri = preferences.localStorageTreeUri,
                    fileTransferState = fileTransferState,
                    onSetLocalStorageTreeUri = onSetLocalStorageTreeUri,
                    onRefreshLocal = onRefreshLocalFiles,
                    onRefreshRemote = onRefreshRemoteFiles,
                    onOpenEntry = onOpenFileEntry,
                    onRenameEntry = onRenameFileEntry,
                    onCopyOrMoveEntries = onCopyOrMoveFiles,
                    onDeleteEntries = onDeleteFileEntries,
                    onUploadLocalEntries = onUploadLocalEntries,
                    onUploadPickedUri = onUploadPickedUri,
                    onDownloadRemoteEntries = onDownloadRemoteEntries,
                    onCreateFolder = onCreateManagedFolder,
                    onSearchRemote = onSearchRemoteFiles,
                    onCancelTransfer = onCancelTransfer,
                    onDismissPreview = onDismissFilePreview,
                    onDismissTransferState = onDismissTransferState,
                    onBack = { actionRoute = RemoteActionRoute.NONE },
                )

                RemoteActionRoute.APP_MANAGEMENT -> LinuxApplicationManagerScreen(
                    targetName = activeTargetName,
                    isRemoteConnected = isRemoteConnected,
                    windows = remoteWindows,
                    processes = remoteProcesses,
                    apps = installedApps,
                    onRefreshWindows = onRefreshWindows,
                    onPerformWindowAction = onPerformWindowAction,
                    onRefreshProcesses = onRefreshProcesses,
                    onRefreshApps = onRefreshApps,
                    onLaunchApp = onLaunchApp,
                    onBack = { actionRoute = RemoteActionRoute.NONE },
                )

                RemoteActionRoute.MOUSE_KEYBOARD -> MouseKeyboardWorkspaceScreen(
                    targetName = activeTargetName,
                    isRemoteConnected = isRemoteConnected,
                    cursorSensitivity = preferences.cursorSensitivity,
                    onSetCursorSensitivity = onSetCursorSensitivity,
                    onSendInput = onSendRemoteInput,
                    onOpenRemoteDesktop = {
                        actionRoute = RemoteActionRoute.NONE
                        if (isRemoteConnected) onOpenViewer(false) else showPairingSheet = true
                    },
                    onBack = { actionRoute = RemoteActionRoute.NONE },
                )

                RemoteActionRoute.SYSTEM_INFO -> LinuxSystemInfoScreen(
                    isRemoteConnected = isRemoteConnected,
                    targetName = activeTargetName,
                    systemInfo = remoteSystemInfo,
                    onRefresh = onRefreshSystemInfo,
                    onBack = { actionRoute = RemoteActionRoute.NONE },
                )

                RemoteActionRoute.PERMISSIONS_SECURITY -> SecurityPermissionsWorkspaceScreen(
                    isRemoteConnected = isRemoteConnected,
                    targetName = activeTargetName,
                    policy = remotePermissionPolicy,
                    trustedPeers = trustedPeers,
                    permissionSummary = permissionSummary,
                    evaluateTrustStatus = evaluateTrustStatus,
                    onUpdatePolicy = onUpdateRemotePermissionPolicy,
                    onDisconnectAllDevices = onDisconnectAllDevices,
                    onRevokePeer = onRevokePeer,
                    onDeletePeer = onDeletePeer,
                    onOpenLocalPermissionSetup = { showPermissionDialog = true },
                    onBack = { actionRoute = RemoteActionRoute.NONE },
                )

                RemoteActionRoute.CONNECTION_SETTINGS -> ConnectionSettingsWorkspaceScreen(
                    preferences = preferences,
                    localFingerprint = localFingerprint,
                    onSetAutoReconnect = onSetAutoReconnectTrusted,
                    onSetStreamQuality = onSetStreamQuality,
                    onSetTargetFps = onSetTargetFps,
                    onSetCursorSensitivity = onSetCursorSensitivity,
                    onSetRelayConfig = onSetRelayConfig,
                    onOpenQrPair = { showQrScanner = true },
                    onOpenManualConnect = { showManualDialog = true },
                    onBack = { actionRoute = RemoteActionRoute.NONE },
                )

                RemoteActionRoute.SCREEN_TIME -> ScreenTimeActionScreen(
                    targetName = activeTargetName,
                    isRemoteConnected = isRemoteConnected,
                    hasUsageAccess = hasUsageAccess,
                    preferences = preferences,
                    apps = installedApps,
                    onRefreshApps = onRefreshApps,
                    onSavePolicy = onUpdateScreenTimePolicy,
                    onBack = { actionRoute = RemoteActionRoute.NONE },
                )

                RemoteActionRoute.DEVICE_SETTINGS -> DeviceSettingsActionScreen(
                    preferences = preferences,
                    localFingerprint = localFingerprint,
                    isRemoteConnected = isRemoteConnected,
                    connectedPeerName = connectedMetrics?.peerName,
                    connectionHistory = connectionHistory,
                    onSetDeviceName = onSetDeviceName,
                    onSetAutoReconnectTrusted = onSetAutoReconnectTrusted,
                    onSetDefaultTrust = onSetDefaultTrust,
                    onSetStreamQuality = onSetStreamQuality,
                    onSetDefaultTouchMode = onSetDefaultTouchMode,
                    onSendSystemAction = onSendSystemAction,
                    onClearConnectionHistory = onClearConnectionHistory,
                    onBack = { actionRoute = RemoteActionRoute.NONE },
                )

                RemoteActionRoute.REAL_TIME_AUDIO -> RealTimeAudioActionScreen(
                    targetName = activeTargetName,
                    isRemoteConnected = isRemoteConnected,
                    audioState = remoteAudioState,
                    recordings = audioRecordings,
                    playingAudioPath = playingAudioPath,
                    hasLocalAudioPermission = permissionSummary.stateFor(WiFiLinkPermissionKind.MICROPHONE)?.isGranted == true,
                    onToggleRealtimeAudio = onToggleRealtimeAudio,
                    onSelectSource = onSelectAudioSource,
                    onToggleMuted = onSetRemoteAudioMuted,
                    onToggleRecording = onToggleAudioRecording,
                    onRefreshRecordings = onRefreshAudioRecordings,
                    onTogglePlayRecording = onTogglePlayRecording,
                    onSendRecordingToRemote = onSendRecordingToRemote,
                    onDeleteRecording = onDeleteAudioRecording,
                    onSendSystemAction = onSendSystemAction,
                    onPermissionUpdated = onRecheckPermissions,
                    onBack = { actionRoute = RemoteActionRoute.NONE },
                )

                RemoteActionRoute.NONE -> Unit
            }
        }
        return
    }

    val unifiedDevices = remember(discoveredPeers, trustedPeers) {
        val discoveredById = discoveredPeers.associateBy { it.peerId }
        val trustedById = trustedPeers.associateBy { it.peerId }
        val allIds = (discoveredById.keys + trustedById.keys).distinct()
        allIds.mapNotNull { id ->
            val disc = discoveredById[id]
            val saved = trustedById[id]
            when {
                disc != null -> UnifiedDeviceRowModel(
                    peerId = disc.peerId,
                    name = disc.deviceName,
                    platform = disc.platform,
                    host = disc.host,
                    port = disc.port,
                    isOnline = true,
                    trustStatus = saved?.let { evaluateTrustStatus(it) } ?: disc.trustStatus,
                    discoveredPeer = disc,
                    trustedEntity = saved,
                )
                saved != null -> UnifiedDeviceRowModel(
                    peerId = saved.peerId,
                    name = saved.deviceName,
                    platform = runCatching { DevicePlatform.valueOf(saved.platform) }
                        .getOrDefault(DevicePlatform.ANDROID_PHONE),
                    host = saved.lastHost,
                    port = saved.lastPort,
                    isOnline = false,
                    trustStatus = evaluateTrustStatus(saved),
                    discoveredPeer = null,
                    trustedEntity = saved,
                )
                else -> null
            }
        }.sortedWith(compareByDescending<UnifiedDeviceRowModel> { it.isOnline }.thenBy { it.name.lowercase() })
    }

    val openRemoteScreenOrPrompt: (viewOnly: Boolean) -> Unit = { viewOnly ->
        if (isRemoteConnected) {
            onOpenViewer(viewOnly)
        } else {
            val firstOnline = unifiedDevices.firstOrNull {
                it.isOnline && it.discoveredPeer != null
            } ?: unifiedDevices.firstOrNull { it.trustedEntity != null }
            when {
                firstOnline?.discoveredPeer != null -> {
                    pendingViewerViewOnly = viewOnly
                    onConnectPeer(firstOnline.discoveredPeer)
                }
                firstOnline?.trustedEntity != null -> {
                    pendingViewerViewOnly = viewOnly
                    onConnectTrusted(firstOnline.trustedEntity)
                }
                else -> {
                    onRefreshDiscovery()
                    showPairingSheet = true
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RemoteNavyDeep),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
        ) {
            // 1. Header: WiFiLink Brand + Subtitle + Pro Badge + Settings Gear
            RemoteHubHeader(
                onOpenSettings = { actionRoute = RemoteActionRoute.DEVICE_SETTINGS },
            )

            // 2. Top Navigation Pills: Devices / Permissions / Trusted + 9-Section Quick Links
            RemoteTopTabRow(
                activeTab = activeTab,
                deviceCount = unifiedDevices.size,
                grantedPermissions = permissionSummary.grantedPersistentCount,
                totalPermissions = permissionSummary.totalPersistentCount,
                hasRevocationAlert = permissionSummary.hasRevocationWarning,
                trustedCount = trustedPeers.size,
                onSelectTab = { activeTab = it },
                onOpenSection = { route -> actionRoute = route },
                onOpenRemoteDesktop = { openRemoteScreenOrPrompt(false) },
            )

            // 3. Sub-page body
            when (activeTab) {
                RemoteSubTab.DEVICES -> {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("remote_devices_list"),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (permissionSummary.hasRevocationWarning) {
                            item {
                                PermissionRevocationBanner(
                                    revokedPermissions = permissionSummary.revokedPermissions,
                                    onReviewPermissions = { activeTab = RemoteSubTab.PERMISSIONS },
                                    onDismiss = onDismissRevocations,
                                )
                            }
                        }

                        if (identityChangeWarning != null) {
                            item {
                                IdentityAlertBanner(
                                    message = identityChangeWarning,
                                    onDismiss = onClearIdentityChangeWarning,
                                )
                            }
                        }

                        if (qrParseError != null) {
                            item {
                                Text(
                                    text = qrParseError.orEmpty(),
                                    color = LocalStatusColors.current.danger,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }

                        if (connectionState !is ConnectionState.Idle &&
                            connectionState !is ConnectionState.Discovering &&
                            connectionState !is ConnectionState.Connected
                        ) {
                            item {
                                ActiveConnectionProgressStrip(
                                    connectionState = connectionState,
                                    onReconnectNow = onReconnectNow,
                                    onDisconnect = onDisconnect,
                                )
                            }
                        }

                        // Main Device Hero Card
                        item {
                            MainDeviceHeroCard(
                                deviceName = connectedMetrics?.peerName ?: deviceName,
                                isRemoteTarget = isRemoteConnected,
                                platform = connectedMetrics?.peerPlatform ?: localPlatform,
                                ipAddress = connectedMetrics?.host
                                    ?: networkReadiness.localIpAddress
                                    ?: "Wi-Fi / Hotspot Offline",
                                isOnline = isRemoteConnected || networkReadiness.isWifiOrLanConnected,
                                batteryPercent = connectedMetrics?.batteryPercent ?: localBatteryPercent,
                                isWifiConnected = networkReadiness.isWifiOrLanConnected || isRemoteConnected,
                                statusLabel = when {
                                    isRemoteConnected -> "Auto-Connected • Infinite"
                                    networkReadiness.isWifiOrLanConnected -> "Auto-Host Ready • Wi-Fi / Hotspot"
                                    else -> "Connect Wi-Fi or Hotspot"
                                },
                                onClick = {
                                    if (isRemoteConnected) {
                                        onOpenViewer(false)
                                    } else {
                                        openRemoteScreenOrPrompt(false)
                                    }
                                },
                            )
                        }

                        // Linux Desktop & Remote Actions Panel (all 9 sections reachable)
                        item {
                            SixActionsGridCard(
                                onViewScreen = { openRemoteScreenOrPrompt(true) },
                                onRemoteControl = { openRemoteScreenOrPrompt(false) },
                                onMouseKeyboard = { actionRoute = RemoteActionRoute.MOUSE_KEYBOARD },
                                onFileManager = { actionRoute = RemoteActionRoute.FILE_MANAGER },
                                onSystemInfo = { actionRoute = RemoteActionRoute.SYSTEM_INFO },
                                onAppManagement = { actionRoute = RemoteActionRoute.APP_MANAGEMENT },
                                onPermissionsSecurity = { actionRoute = RemoteActionRoute.PERMISSIONS_SECURITY },
                                onConnectionSettings = { actionRoute = RemoteActionRoute.CONNECTION_SETTINGS },
                                onScreenTime = { actionRoute = RemoteActionRoute.SCREEN_TIME },
                                onDeviceSettings = { actionRoute = RemoteActionRoute.DEVICE_SETTINGS },
                                onRealTimeAudio = { actionRoute = RemoteActionRoute.REAL_TIME_AUDIO },
                            )
                        }

                        // Available Devices ("My Computers") Header + Scan Again Button
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(RemoteNavyCard),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Radar,
                                            contentDescription = null,
                                            tint = RemoteCyanGlow,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Text(
                                        text = "My Computers & Devices",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = RemoteTextPrimary,
                                        modifier = Modifier.testTag("my_computers_heading"),
                                    )
                                }

                                Surface(
                                    onClick = onRefreshDiscovery,
                                    shape = CircleShape,
                                    color = RemoteNavyCard,
                                    border = BorderStroke(1.dp, RemoteGlassStroke),
                                    modifier = Modifier.testTag("scan_again_button"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (isDiscovering) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp,
                                                color = RemoteCyanGlow,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.Refresh,
                                                contentDescription = "Scan again",
                                                tint = RemoteCyanGlow,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        Text(
                                            text = "Scan Again",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = RemoteTextPrimary,
                                        )
                                    }
                                }
                            }
                        }

                        // Available Devices List
                        if (unifiedDevices.isEmpty()) {
                            item {
                                GlassNavyCard(cornerRadius = 16.dp) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showPairingSheet = true }
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Lan,
                                            contentDescription = null,
                                            tint = RemoteCyanGlow,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (isDiscovering) "Auto-scanning Wi-Fi & Hotspot LAN…" else "Waiting for Wi-Fi or Hotspot devices",
                                                color = RemoteTextPrimary,
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            Text(
                                                text = "Sign into an Advanced Account on another device on this Wi-Fi or Hotspot to auto-connect with no setup.",
                                                color = RemoteTextMuted,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = RemoteTextMuted,
                                        )
                                    }
                                }
                            }
                        } else {
                            items(unifiedDevices, key = { it.peerId }) { item ->
                                AvailableDeviceRowCard(
                                    device = item,
                                    isCurrentlyConnected = connectedMetrics?.peerId == item.peerId,
                                    onClick = {
                                        if (connectedMetrics?.peerId == item.peerId) {
                                            onOpenViewer(false)
                                        } else {
                                            when {
                                                item.discoveredPeer != null -> onConnectPeer(item.discoveredPeer)
                                                item.trustedEntity != null -> onConnectTrusted(item.trustedEntity)
                                                else -> showPairingSheet = true
                                            }
                                        }
                                    },
                                )
                            }
                        }

                        if (currentUser?.isGoogleLinked == true) {
                            item {
                                OnlineParentalModeHeaderCard(
                                    user = currentUser,
                                    deviceCount = onlineDevices.size,
                                    statusNotice = onlineStatusNotice,
                                    onDismissNotice = onDismissOnlineNotice,
                                )
                            }
                            if (onlineDevices.isNotEmpty()) {
                                items(onlineDevices, key = { "online_${it.deviceId}" }) { node ->
                                    OnlineDeviceControlCard(
                                        node = node,
                                        isThisDevice = node.deviceId == localDeviceId,
                                        busy = onlineCommandBusy,
                                        onSendCommand = { action ->
                                            onSendOnlineCommand(node, action, null)
                                        },
                                        onConnectLan = { onConnectOnlineLan(node) },
                                    )
                                }
                            }
                        }

                        // Bottom "Control Any Device" Promo Card
                        item {
                            ControlAnyDevicePromoCard(
                                onStartRemoteAccess = { showPairingSheet = true },
                            )
                        }
                    }
                }

                RemoteSubTab.PERMISSIONS -> Box(modifier = Modifier.weight(1f)) {
                    PermissionsManagementSubScreen(
                        summary = permissionSummary,
                        onRecheckPermissions = onRecheckPermissions,
                        onMediaProjectionResult = onMediaProjectionResult,
                        onOpenSetupWizard = { showPermissionDialog = true },
                    )
                }

                RemoteSubTab.TRUSTED -> Box(modifier = Modifier.weight(1f)) {
                    RemoteTrustedDevicesSubScreen(
                        trustedPeers = trustedPeers,
                        evaluateTrustStatus = evaluateTrustStatus,
                        onUpdateDuration = onUpdateDuration,
                        onRevokePeer = onRevokePeer,
                        onDeletePeer = onDeletePeer,
                        onConnectTrusted = { peer ->
                            onConnectTrusted(peer)
                            activeTab = RemoteSubTab.DEVICES
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteHubHeader(
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
        ) {
            WiFiLinkBrandWavesIcon(size = 38.dp)
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "WiFi",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = RemoteTextPrimary,
                        modifier = Modifier.testTag("remote_brand_title"),
                    )
                    Text(
                        text = "Link",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = RemoteCyanGlow,
                    )
                }
                Text(
                    text = "Parental Control • Remote Access",
                    style = MaterialTheme.typography.bodySmall,
                    color = RemoteTextMuted,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = RemoteProGoldContainer,
                border = BorderStroke(1.dp, RemoteProGold.copy(alpha = 0.55f)),
                modifier = Modifier.testTag("pro_account_badge"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.WorkspacePremium,
                        contentDescription = "Pro Account",
                        tint = RemoteProGold,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Pro",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = RemoteProGold,
                    )
                }
            }
            Surface(
                onClick = onOpenSettings,
                shape = CircleShape,
                color = RemoteNavyCard,
                border = BorderStroke(1.dp, RemoteGlassStroke),
                modifier = Modifier
                    .size(40.dp)
                    .testTag("remote_header_settings_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Device Settings",
                        tint = RemoteTextMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteTopTabRow(
    activeTab: RemoteSubTab,
    deviceCount: Int,
    grantedPermissions: Int,
    totalPermissions: Int,
    hasRevocationAlert: Boolean,
    trustedCount: Int,
    onSelectTab: (RemoteSubTab) -> Unit,
    onOpenSection: (RemoteActionRoute) -> Unit,
    onOpenRemoteDesktop: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RemotePillTab(
            selected = activeTab == RemoteSubTab.DEVICES,
            label = "Dashboard ($deviceCount)",
            icon = Icons.Filled.Computer,
            testTag = "remote_tab_devices",
            onClick = { onSelectTab(RemoteSubTab.DEVICES) },
        )
        RemotePillTab(
            selected = false,
            label = "Remote Desktop",
            icon = Icons.Filled.Monitor,
            testTag = "remote_pill_desktop",
            onClick = onOpenRemoteDesktop,
        )
        RemotePillTab(
            selected = false,
            label = "Mouse & Keyboard",
            icon = Icons.Filled.Mouse,
            testTag = "remote_pill_mouse_keyboard",
            onClick = { onOpenSection(RemoteActionRoute.MOUSE_KEYBOARD) },
        )
        RemotePillTab(
            selected = false,
            label = "System Info",
            icon = Icons.Filled.Memory,
            testTag = "remote_pill_system_info",
            onClick = { onOpenSection(RemoteActionRoute.SYSTEM_INFO) },
        )
        RemotePillTab(
            selected = false,
            label = "Connection",
            icon = Icons.Filled.Lan,
            testTag = "remote_pill_connection",
            onClick = { onOpenSection(RemoteActionRoute.CONNECTION_SETTINGS) },
        )
        RemotePillTab(
            selected = activeTab == RemoteSubTab.PERMISSIONS,
            label = if (hasRevocationAlert) "Permissions (!)" else "Permissions ($grantedPermissions/$totalPermissions)",
            icon = Icons.Filled.Security,
            testTag = "remote_tab_permissions",
            onClick = { onSelectTab(RemoteSubTab.PERMISSIONS) },
        )
        RemotePillTab(
            selected = activeTab == RemoteSubTab.TRUSTED,
            label = "Trusted ($trustedCount)",
            icon = Icons.Filled.VerifiedUser,
            testTag = "remote_tab_trusted",
            onClick = { onSelectTab(RemoteSubTab.TRUSTED) },
        )
    }
}

@Composable
private fun RemotePillTab(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) RemoteCyanGlow else RemoteNavyCard,
        border = BorderStroke(1.dp, if (selected) RemoteCyanGlow else RemoteGlassStroke),
        modifier = Modifier
            .height(40.dp)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color(0xFF031422) else RemoteCyanGlow,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) Color(0xFF031422) else RemoteTextPrimary,
            )
        }
    }
}

@Composable
private fun MainDeviceHeroCard(
    deviceName: String,
    isRemoteTarget: Boolean,
    platform: DevicePlatform,
    ipAddress: String,
    isOnline: Boolean,
    batteryPercent: Int?,
    isWifiConnected: Boolean,
    statusLabel: String,
    onClick: () -> Unit,
) {
    GlassNavyCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("main_device_card"),
        borderBrush = Brush.linearGradient(
            listOf(RemoteCyanGlow.copy(alpha = 0.65f), RemoteElectricBlue.copy(alpha = 0.45f), RemotePurpleAccent.copy(alpha = 0.45f)),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MainDeviceHeroIllustration(platform = platform, isOnline = isOnline)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = deviceName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = RemoteTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        shape = CircleShape,
                        color = RemoteElectricBlue.copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, RemoteElectricBlue.copy(alpha = 0.55f)),
                    ) {
                        Text(
                            text = if (isRemoteTarget) "Connected" else "This Device",
                            style = MaterialTheme.typography.labelSmall,
                            color = RemoteCyanGlow,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isOnline) RemoteOnlineGreen else RemoteOfflineSlate),
                    )
                    Text(
                        text = "${if (isOnline) "Online" else "Offline"} • $ipAddress",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = RemoteTextPrimary,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BatteryChargingFull,
                            contentDescription = "Battery",
                            tint = RemoteOnlineGreen,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = batteryPercent?.let { "$it%" } ?: "N/A",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = RemoteTextPrimary,
                        )
                    }
                    Text("|", color = RemoteGlassStroke)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Wifi,
                            contentDescription = "Wi-Fi",
                            tint = if (isWifiConnected) RemoteCyanGlow else RemoteOfflineSlate,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (isWifiConnected) "Wi-Fi" else "Offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = RemoteTextPrimary,
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = RemoteOnlineGreenContainer,
                    border = BorderStroke(1.dp, RemoteOnlineGreen.copy(alpha = 0.55f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = RemoteOnlineGreen,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = RemoteOnlineGreen,
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Open device controls",
                tint = RemoteTextMuted,
            )
        }
    }
}

@Composable
private fun SixActionsGridCard(
    onViewScreen: () -> Unit,
    onRemoteControl: () -> Unit,
    onMouseKeyboard: () -> Unit,
    onFileManager: () -> Unit,
    onSystemInfo: () -> Unit,
    onAppManagement: () -> Unit,
    onPermissionsSecurity: () -> Unit,
    onConnectionSettings: () -> Unit,
    onScreenTime: () -> Unit,
    onDeviceSettings: () -> Unit,
    onRealTimeAudio: () -> Unit,
) {
    GlassNavyCard(
        cornerRadius = 18.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RemoteActionTile(
                    icon = Icons.Filled.Visibility,
                    iconTint = RemoteCyanGlow,
                    title = "Remote Desktop",
                    subtitle = "Full Linux screen",
                    testTag = "action_card_view_screen",
                    onClick = onViewScreen,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.SportsEsports,
                    iconTint = RemoteCyanGlow,
                    title = "Remote Control",
                    subtitle = "Live touch & cursor",
                    testTag = "action_card_remote_control",
                    onClick = onRemoteControl,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RemoteActionTile(
                    icon = Icons.Filled.Mouse,
                    iconTint = RemoteCyanGlow,
                    title = "Mouse & Keyboard",
                    subtitle = "Trackpad & keys",
                    testTag = "action_card_mouse_keyboard",
                    onClick = onMouseKeyboard,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.Folder,
                    iconTint = RemoteElectricBlue,
                    title = "File Manager",
                    subtitle = "Browse & transfer",
                    testTag = "action_card_file_manager",
                    onClick = onFileManager,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RemoteActionTile(
                    icon = Icons.Filled.Memory,
                    iconTint = RemoteCyanGlow,
                    title = "System Information",
                    subtitle = "CPU, RAM, OS, Wi-Fi",
                    testTag = "action_card_system_info",
                    onClick = onSystemInfo,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.GridView,
                    iconTint = RemoteCyanGlow,
                    title = "Application Manager",
                    subtitle = "Windows & processes",
                    testTag = "action_card_app_management",
                    onClick = onAppManagement,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RemoteActionTile(
                    icon = Icons.Filled.Security,
                    iconTint = RemoteOnlineGreen,
                    title = "Permissions & Security",
                    subtitle = "Access & disconnect",
                    testTag = "action_card_permissions_security",
                    onClick = onPermissionsSecurity,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.Lan,
                    iconTint = RemoteCyanGlow,
                    title = "Connection Settings",
                    subtitle = "LAN, QR, FPS & relay",
                    testTag = "action_card_connection_settings",
                    onClick = onConnectionSettings,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RemoteActionTile(
                    icon = Icons.Filled.AccessTime,
                    iconTint = RemoteCyanGlow,
                    title = "Screen Activity",
                    subtitle = "Unlimited • No limits",
                    testTag = "action_card_screen_time",
                    onClick = onScreenTime,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.Shield,
                    iconTint = RemoteOnlineGreen,
                    title = "Device Settings",
                    subtitle = "Manage settings",
                    testTag = "action_card_device_settings",
                    onClick = onDeviceSettings,
                    modifier = Modifier.weight(1f),
                )
            }
            RemoteActionTile(
                icon = Icons.Filled.GraphicEq,
                iconTint = RemoteCyanGlow,
                title = "Real-Time Audio & Record",
                subtitle = "Device audio control, live stream & WAV recorder",
                testTag = "action_card_real_time_audio",
                onClick = onRealTimeAudio,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RemoteActionTile(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = RemoteNavyMid,
        border = BorderStroke(1.dp, RemoteGlassStroke),
        modifier = modifier
            .height(56.dp)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = RemoteTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = RemoteTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = RemoteTextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun AvailableDeviceRowCard(
    device: UnifiedDeviceRowModel,
    isCurrentlyConnected: Boolean = false,
    onClick: () -> Unit,
) {
    GlassNavyCard(
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("available_device_row_${device.peerId}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = platformIcon(device.platform),
                    contentDescription = device.platform.label,
                    tint = RemoteCyanGlow,
                    modifier = Modifier.size(28.dp),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isCurrentlyConnected -> RemoteCyanGlow
                                device.isOnline -> RemoteOnlineGreen
                                else -> RemoteOfflineSlate
                            },
                        ),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = RemoteTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val osShort = when (device.platform) {
                    DevicePlatform.DESKTOP -> "Desktop"
                    DevicePlatform.ANDROID_DEX -> "Android DeX"
                    DevicePlatform.ANDROID_TABLET,
                    DevicePlatform.ANDROID_PHONE -> "Android"
                }
                Text(
                    text = "$osShort • ${device.host}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = RemoteTextMuted,
                )
            }

            Surface(
                shape = CircleShape,
                color = when {
                    isCurrentlyConnected -> RemoteCyanGlow.copy(alpha = 0.16f)
                    device.isOnline -> RemoteOnlineGreenContainer
                    else -> RemoteOfflineSlateContainer
                },
                border = BorderStroke(
                    1.dp,
                    when {
                        isCurrentlyConnected -> RemoteCyanGlow.copy(alpha = 0.75f)
                        device.isOnline -> RemoteOnlineGreen.copy(alpha = 0.65f)
                        else -> RemoteGlassStroke
                    },
                ),
            ) {
                Text(
                    text = when {
                        isCurrentlyConnected -> "Connected"
                        device.isOnline -> "Online"
                        else -> "Offline"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = when {
                        isCurrentlyConnected -> RemoteCyanGlow
                        device.isOnline -> RemoteOnlineGreen
                        else -> RemoteTextMuted
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = if (isCurrentlyConnected) "Open remote viewer" else "Connect or pair",
                tint = RemoteTextMuted,
            )
        }
    }
}

@Composable
private fun ControlAnyDevicePromoCard(
    onStartRemoteAccess: () -> Unit,
) {
    GlassNavyCard(
        borderBrush = Brush.linearGradient(
            listOf(RemotePurpleAccent.copy(alpha = 0.55f), RemoteCyanGlow.copy(alpha = 0.5f)),
        ),
        containerBrush = Brush.linearGradient(
            listOf(Color(0xD910193B), Color(0xD90A152C)),
        ),
        cornerRadius = 20.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("control_any_device_card"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MultiDevicePromoIllustration()

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Auto-Connect Wi-Fi & Hotspot",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = RemoteTextPrimary,
                )
                Text(
                    text = "Devices on the same Wi-Fi or hotspot auto-pair with Accessibility screen & control.",
                    style = MaterialTheme.typography.bodySmall,
                    color = RemoteTextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    onClick = onStartRemoteAccess,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RemoteCyanGlow,
                        contentColor = Color(0xFF031422),
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("start_remote_access_button"),
                ) {
                    Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Manual Pair / Refresh", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ActiveConnectionProgressStrip(
    connectionState: ConnectionState,
    onReconnectNow: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    GlassNavyCard(cornerRadius = 14.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (connectionState) {
                is ConnectionState.Connecting -> {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = RemoteCyanGlow)
                    Text(
                        text = "Connecting to ${connectionState.peerName} (${connectionState.host})…",
                        style = MaterialTheme.typography.bodySmall,
                        color = RemoteTextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDisconnect) { Text("Cancel", color = RemoteCyanGlow) }
                }
                is ConnectionState.AwaitingHostApproval -> {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = statusColors.warning)
                    Text(
                        text = "Waiting for approval on ${connectionState.peerName}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = RemoteTextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDisconnect) { Text("Cancel", color = RemoteCyanGlow) }
                }
                is ConnectionState.Reconnecting -> {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = statusColors.warning)
                    Text(
                        text = "Reconnecting #${connectionState.attempt} to ${connectionState.peerName}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = RemoteTextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onReconnectNow) { Text("Retry", color = RemoteCyanGlow) }
                }
                is ConnectionState.Error -> {
                    Icon(Icons.Filled.Warning, null, tint = statusColors.danger, modifier = Modifier.size(20.dp))
                    Text(
                        text = connectionState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColors.danger,
                        modifier = Modifier.weight(1f),
                    )
                    if (connectionState.recoverable) {
                        TextButton(onClick = onReconnectNow) { Text("Reconnect", color = RemoteCyanGlow) }
                    }
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun IdentityAlertBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = statusColors.dangerContainer,
        border = BorderStroke(1.dp, statusColors.danger),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("identity_change_warning_banner"),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = statusColors.danger)
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = statusColors.danger,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text("Dismiss")
            }
        }
    }
}

@Composable
private fun PermissionsManagementSubScreen(
    summary: PermissionSetupSummary,
    onRecheckPermissions: () -> Unit,
    onMediaProjectionResult: (Int, Intent?) -> Unit,
    onOpenSetupWizard: () -> Unit,
) {
    val context = LocalContext.current
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        onRecheckPermissions()
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        onRecheckPermissions()
    }
    val audioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        onRecheckPermissions()
    }
    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            onMediaProjectionResult(result.resultCode, result.data)
        }
        onRecheckPermissions()
    }
    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { _ ->
        onRecheckPermissions()
    }
    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        onRecheckPermissions()
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Persistent Permissions & Consent",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = RemoteTextPrimary,
                        modifier = Modifier.testTag("permissions_subscreen_title"),
                    )
                    Text(
                        text = "Status persists across launches and rechecks on reconnect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = RemoteTextMuted,
                    )
                }
                OutlinedButton(
                    onClick = onOpenSetupWizard,
                    border = BorderStroke(1.dp, RemoteCyanGlow),
                    modifier = Modifier.testTag("open_guided_setup_button"),
                ) {
                    Text("Setup Guide", color = RemoteCyanGlow)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("permissions_subscreen_list"),
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(summary.persistentStates, key = { it.kind.name }) { state ->
                    PermissionChecklistRow(
                        state = state,
                        onAction = {
                            launchPermissionRequest(
                                context = context,
                                kind = state.kind,
                                requestNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                requestCameraPermission = {
                                    cameraLauncher.launch(Manifest.permission.CAMERA)
                                },
                                requestAudioPermission = {
                                    audioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                requestScreenCapturePermission = {
                                    val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                                    if (mpm != null) {
                                        mediaProjectionLauncher.launch(createEntireScreenCaptureIntent(mpm))
                                    }
                                },
                                requestDeviceAdmin = {
                                    launchDeviceAdminActivation(context) { intent ->
                                        deviceAdminLauncher.launch(intent)
                                    }
                                },
                                requestLegacyStorage = {
                                    legacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoteTrustedDevicesSubScreen(
    trustedPeers: List<TrustedPeerEntity>,
    evaluateTrustStatus: (TrustedPeerEntity) -> TrustStatus,
    onUpdateDuration: (String, TrustDuration) -> Unit,
    onRevokePeer: (String) -> Unit,
    onDeletePeer: (String) -> Unit,
    onConnectTrusted: (TrustedPeerEntity) -> Unit,
) {
    val statusColors = LocalStatusColors.current
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Trusted Devices",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = RemoteTextPrimary,
                )
                Text(
                    text = "Paired Wi-Fi or Hotspot devices stay trusted until revoked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = RemoteTextMuted,
                )
            }

            if (trustedPeers.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    GlassNavyCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Shield, null, tint = RemoteCyanGlow, modifier = Modifier.size(34.dp))
                            Text("No Trusted Devices Yet", color = RemoteTextPrimary, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Any WiFiLink device on the same Wi-Fi or hotspot auto-pairs here with infinite access.",
                                color = RemoteTextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(trustedPeers, key = { it.peerId }) { peer ->
                val status = evaluateTrustStatus(peer)
                val platform = runCatching { DevicePlatform.valueOf(peer.platform) }.getOrDefault(DevicePlatform.ANDROID_PHONE)

                GlassNavyCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("trusted_device_card_${peer.peerId}"),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(platformIcon(platform), platform.label, tint = RemoteCyanGlow)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(peer.deviceName, color = RemoteTextPrimary, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${peer.lastHost}:${peer.lastPort} · ${peer.fingerprint.take(20)}…",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = RemoteTextMuted,
                                )
                            }
                            IconButton(
                                onClick = { onDeletePeer(peer.peerId) },
                                modifier = Modifier.testTag("delete_trusted_${peer.peerId}"),
                            ) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove device record", tint = RemoteTextMuted)
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TrustStatusBadge(trustStatus = status, expiresAtMs = peer.expiresAtMs)
                            if (status == TrustStatus.TRUST_EXPIRED) {
                                TextButton(onClick = { onUpdateDuration(peer.peerId, TrustDuration.UNTIL_REVOKED) }) {
                                    Text("Set Infinite", color = RemoteCyanGlow)
                                }
                            }
                        }

                        if (status == TrustStatus.TRUSTED_ACTIVE) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(onClick = { onConnectTrusted(peer) }) {
                                    Text("Connect", color = RemoteCyanGlow)
                                }
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = { onRevokePeer(peer.peerId) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = statusColors.danger),
                                    border = BorderStroke(1.dp, statusColors.danger),
                                    modifier = Modifier.testTag("revoke_trusted_${peer.peerId}"),
                                ) {
                                    Icon(Icons.Filled.Block, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Revoke")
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineParentalModeHeaderCard(
    user: AuthenticatedUser,
    deviceCount: Int,
    statusNotice: String?,
    onDismissNotice: () -> Unit,
) {
    GlassNavyCard(
        borderBrush = Brush.linearGradient(
            listOf(RemoteCyanGlow.copy(alpha = 0.6f), RemoteOnlineGreen.copy(alpha = 0.5f)),
        ),
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("online_parental_header_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.Cloud, contentDescription = null, tint = RemoteCyanGlow)
                Text(
                    text = "Online Mode · Cloud Parental Control ($deviceCount)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = RemoteTextPrimary,
                )
            }
            Text(
                text = "Account: ${user.email.orEmpty()} · Mobile: ${user.mobileNumber.orEmpty()}",
                style = MaterialTheme.typography.bodySmall,
                color = RemoteTextMuted,
            )
            if (statusNotice != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = RemoteCyanGlow.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, RemoteCyanGlow.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = statusNotice,
                            style = MaterialTheme.typography.labelSmall,
                            color = RemoteCyanGlow,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissNotice) {
                            Text("OK", color = RemoteCyanGlow)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnlineDeviceControlCard(
    node: OnlineDeviceNode,
    isThisDevice: Boolean,
    busy: Boolean,
    onSendCommand: (ParentalCommandAction) -> Unit,
    onConnectLan: () -> Unit,
) {
    GlassNavyCard(
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("online_device_card_${node.deviceId}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = platformIcon(node.platformEnum()),
                    contentDescription = node.platformEnum().label,
                    tint = if (node.online) RemoteCyanGlow else RemoteOfflineSlate,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isThisDevice) "${node.deviceName} (This Device)" else node.deviceName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = RemoteTextPrimary,
                    )
                    val batteryText = if (node.batteryPercent in 0..100) "${node.batteryPercent}% batt" else "Online synced"
                    val lanText = if (node.localIp.isNotBlank() && node.hostPort in 1..65535) {
                        "${node.localIp}:${node.hostPort}"
                    } else {
                        "Cloud only"
                    }
                    Text(
                        text = "$lanText · $batteryText · ${node.accountTier}",
                        style = MaterialTheme.typography.labelSmall,
                        color = RemoteTextMuted,
                    )
                }
                StatusBadge(
                    text = if (node.online) "Online" else "Offline",
                    textColor = if (node.online) RemoteOnlineGreen else RemoteTextMuted,
                    containerColor = if (node.online) RemoteOnlineGreenContainer else RemoteOfflineSlateContainer,
                )
            }

            if (!isThisDevice) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (node.localIp.isNotBlank() && node.hostPort in 1..65535) {
                        OutlinedButton(
                            onClick = onConnectLan,
                            enabled = !busy,
                            border = BorderStroke(1.dp, RemoteCyanGlow),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Filled.Lan, contentDescription = null, modifier = Modifier.size(16.dp), tint = RemoteCyanGlow)
                            Spacer(Modifier.width(4.dp))
                            Text("Connect LAN", color = RemoteCyanGlow)
                        }
                    }
                    OutlinedButton(
                        onClick = { onSendCommand(ParentalCommandAction.LOCK_DEVICE) },
                        enabled = !busy,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Lock")
                    }
                    OutlinedButton(
                        onClick = { onSendCommand(ParentalCommandAction.WAKE_SCREEN) },
                        enabled = !busy,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(Icons.Filled.WbSunny, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Wake")
                    }
                    OutlinedButton(
                        onClick = {
                            onSendCommand(
                                if (node.downtimeEnabled) ParentalCommandAction.DISABLE_DOWNTIME
                                else ParentalCommandAction.ENABLE_DOWNTIME,
                            )
                        },
                        enabled = !busy,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(Icons.Filled.Nightlight, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (node.downtimeEnabled) "End Downtime" else "Downtime")
                    }
                    OutlinedButton(
                        onClick = { onSendCommand(ParentalCommandAction.PING_ONLINE) },
                        enabled = !busy,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ping")
                    }
                }
            }
        }
    }
}


