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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Public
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.data.AppPreferences
import com.example.core.data.ConnectionHistoryEntity
import com.example.core.data.TrustedPeerEntity
import com.example.core.firebase.AuditLogEntry
import com.example.core.firebase.OnlineDeviceNode
import com.example.core.firebase.ParentalCommandAction
import com.example.core.model.AccountRole
import com.example.core.model.ActiveAppInfo
import com.example.core.model.ActiveTransportKind
import com.example.core.model.AudioRecordingItem
import com.example.core.model.AudioSourceMode
import com.example.core.model.AuthenticatedUser
import com.example.core.model.ConnectionMode
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DesktopProcessSummary
import com.example.core.model.DesktopWindowSummary
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.FileTransferProgress
import com.example.core.model.HybridConnectionDiagnostics
import com.example.core.model.InstalledAppSummary
import com.example.core.model.NetworkReadiness
import com.example.core.model.PermissionSetupSummary
import com.example.core.model.RemoteAudioState
import com.example.core.model.RemoteFileEntry
import com.example.core.model.StreamQualityPreset
import com.example.core.model.SystemActionType
import com.example.core.model.ThemePreference
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.core.model.TrustStatus
import com.example.core.model.WiFiLinkPermissionKind
import com.example.core.model.WindowControlAction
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
import com.example.ui.theme.LocalRemoteColors
import com.example.ui.theme.LocalStatusColors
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

private enum class UnifiedDeviceFilter(val label: String) {
    ALL("All"),
    ONLINE("Online"),
    OFFLINE("Offline"),
}

internal data class UnifiedDeviceRowModel(
    val peerId: String,
    val name: String,
    val platform: DevicePlatform,
    val host: String,
    val port: Int,
    val isOnline: Boolean,
    val trustStatus: TrustStatus,
    val discoveredPeer: DiscoveredPeer?,
    val trustedEntity: TrustedPeerEntity?,
    val cloudNode: OnlineDeviceNode? = null,
    val isCrossAccount: Boolean = false,
)

private data class DedupeCandidate(
    val row: UnifiedDeviceRowModel,
    val fingerprint: String,
    val ownerKey: String,
    val lastSeenMs: Long,
    val isLocalDevice: Boolean,
)

private fun nodeLastSeenMs(node: OnlineDeviceNode?): Long =
    node?.lastSeenAt?.toDate()?.time ?: 0L

private fun pickBestCloudNode(a: OnlineDeviceNode?, b: OnlineDeviceNode?): OnlineDeviceNode? {
    if (a == null) return b
    if (b == null) return a
    val aScore = (if (a.online && !a.revoked) 4 else 0) + (if (a.pairingApproved) 2 else 0) + (if (!a.revoked) 1 else 0)
    val bScore = (if (b.online && !b.revoked) 4 else 0) + (if (b.pairingApproved) 2 else 0) + (if (!b.revoked) 1 else 0)
    return when {
        aScore != bScore -> if (aScore > bScore) a else b
        else -> if (nodeLastSeenMs(a) >= nodeLastSeenMs(b)) a else b
    }
}

private fun pickBestTrustedPeer(a: TrustedPeerEntity?, b: TrustedPeerEntity?): TrustedPeerEntity? {
    if (a == null) return b
    if (b == null) return a
    if (a.isRevoked != b.isRevoked) return if (!a.isRevoked) a else b
    return if (a.lastConnectedMs >= b.lastConnectedMs) a else b
}

private fun shouldMergePhysicalDevice(a: DedupeCandidate, b: DedupeCandidate): Boolean {
    if (a.row.peerId == b.row.peerId) return true
    if (a.isLocalDevice && b.isLocalDevice) return true
    val conflictFp = a.fingerprint.isNotBlank() &&
        b.fingerprint.isNotBlank() &&
        !a.fingerprint.equals(b.fingerprint, ignoreCase = true)
    if (a.fingerprint.isNotBlank() && a.fingerprint.equals(b.fingerprint, ignoreCase = true)) return true
    if (conflictFp) return false

    if (a.row.host.isNotBlank() && b.row.host.isNotBlank() && a.row.host == b.row.host) {
        if (a.row.port > 0 && a.row.port == b.row.port) return true
        if (a.row.platform == b.row.platform && a.row.name.equals(b.row.name, ignoreCase = true)) return true
    }

    val sameNameAndPlat = a.row.name.isNotBlank() &&
        a.row.name.trim().equals(b.row.name.trim(), ignoreCase = true) &&
        a.row.platform == b.row.platform
    if (sameNameAndPlat) {
        if (a.ownerKey.isNotBlank() && b.ownerKey.isNotBlank() && a.ownerKey == b.ownerKey) return true
        if ((a.isLocalDevice || b.isLocalDevice) &&
            (a.ownerKey.isBlank() || b.ownerKey.isBlank() || a.ownerKey == b.ownerKey)
        ) {
            return true
        }
    }
    return false
}

internal fun deduplicateUnifiedDevices(
    localDeviceId: String,
    localFingerprint: String,
    discoveredPeers: List<DiscoveredPeer>,
    trustedPeers: List<TrustedPeerEntity>,
    onlineDevices: List<OnlineDeviceNode>,
    globalDevices: List<OnlineDeviceNode>,
    isSuperAdminUnlocked: Boolean,
    currentUserUid: String?,
    evaluateTrustStatus: (TrustedPeerEntity) -> TrustStatus,
): List<UnifiedDeviceRowModel> {
    val discoveredById = discoveredPeers.associateBy { it.peerId }
    val trustedById = trustedPeers.associateBy { it.peerId }
    val cloudById = linkedMapOf<String, OnlineDeviceNode>()
    val rawCloud = if (isSuperAdminUnlocked && globalDevices.isNotEmpty()) {
        globalDevices + onlineDevices
    } else {
        onlineDevices
    }
    rawCloud.forEach { node ->
        if (node.deviceId.isNotBlank()) {
            cloudById[node.deviceId] = pickBestCloudNode(cloudById[node.deviceId], node)!!
        }
    }

    val allIds = (discoveredById.keys + trustedById.keys + cloudById.keys).distinct()
    val rawCandidates = allIds.mapNotNull { id ->
        val disc = discoveredById[id]
        val saved = trustedById[id]
        val cloud = cloudById[id]
        if (disc == null && saved == null && cloud == null) return@mapNotNull null

        val isCrossAccount = cloud != null &&
            !currentUserUid.isNullOrBlank() &&
            cloud.userId.isNotBlank() &&
            cloud.userId != currentUserUid
        val effectiveOnline = when {
            disc != null -> true
            cloud != null && cloud.online && !cloud.revoked -> true
            else -> false
        }
        val trustStatus = when {
            saved != null -> evaluateTrustStatus(saved)
            disc != null -> disc.trustStatus
            cloud?.revoked == true -> TrustStatus.REVOKED
            cloud?.pairingApproved == true -> TrustStatus.TRUSTED_ACTIVE
            else -> TrustStatus.UNTRUSTED
        }
        val fp = disc?.fingerprint?.takeIf { it.isNotBlank() }
            ?: saved?.fingerprint?.takeIf { it.isNotBlank() }
            ?: cloud?.fingerprint?.takeIf { it.isNotBlank() }
            ?: if (localDeviceId.isNotBlank() && id == localDeviceId) localFingerprint else ""
        val ownerKey = cloud?.let { c ->
            c.email.trim().lowercase().ifBlank { c.userId.trim() }
        }.orEmpty()
        val lastSeen = maxOf(
            nodeLastSeenMs(cloud),
            saved?.lastConnectedMs ?: 0L,
            disc?.lastSeenMs ?: 0L,
        )
        val isLocal = (localDeviceId.isNotBlank() && id == localDeviceId) ||
            (fp.isNotBlank() && localFingerprint.isNotBlank() && fp.equals(localFingerprint, ignoreCase = true))

        DedupeCandidate(
            row = UnifiedDeviceRowModel(
                peerId = id,
                name = disc?.deviceName ?: saved?.deviceName ?: cloud?.deviceName.orEmpty().ifBlank { id },
                platform = disc?.platform
                    ?: saved?.platform?.let { p -> runCatching { DevicePlatform.valueOf(p) }.getOrNull() }
                    ?: cloud?.platformEnum()
                    ?: DevicePlatform.ANDROID_PHONE,
                host = disc?.host
                    ?: cloud?.localIp?.takeIf { it.isNotBlank() }
                    ?: saved?.lastHost.orEmpty(),
                port = disc?.port ?: cloud?.hostPort ?: saved?.lastPort ?: 0,
                isOnline = effectiveOnline,
                trustStatus = trustStatus,
                discoveredPeer = disc,
                trustedEntity = saved,
                cloudNode = cloud,
                isCrossAccount = isCrossAccount,
            ),
            fingerprint = fp,
            ownerKey = ownerKey,
            lastSeenMs = lastSeen,
            isLocalDevice = isLocal,
        )
    }.sortedWith(
        compareByDescending<DedupeCandidate> { it.isLocalDevice }
            .thenByDescending { it.row.isOnline }
            .thenByDescending { it.row.discoveredPeer != null }
            .thenByDescending { it.lastSeenMs },
    )

    val merged = mutableListOf<DedupeCandidate>()
    for (cand in rawCandidates) {
        val matchIdx = merged.indexOfFirst { existing -> shouldMergePhysicalDevice(existing, cand) }
        if (matchIdx < 0) {
            merged += cand
        } else {
            val existing = merged[matchIdx]
            val bestDisc = existing.row.discoveredPeer ?: cand.row.discoveredPeer
            val bestSaved = pickBestTrustedPeer(existing.row.trustedEntity, cand.row.trustedEntity)
            val bestCloud = pickBestCloudNode(existing.row.cloudNode, cand.row.cloudNode)
            val isLocal = existing.isLocalDevice || cand.isLocalDevice
            val bestPeerId = when {
                isLocal && localDeviceId.isNotBlank() -> localDeviceId
                bestDisc != null -> bestDisc.peerId
                bestCloud != null && bestCloud.online && !bestCloud.revoked -> bestCloud.deviceId
                bestSaved != null -> bestSaved.peerId
                bestCloud != null -> bestCloud.deviceId
                else -> existing.row.peerId
            }
            val combinedOnline = existing.row.isOnline || cand.row.isOnline
            val combinedTrust = when {
                bestSaved != null -> evaluateTrustStatus(bestSaved)
                bestDisc != null -> bestDisc.trustStatus
                bestCloud?.revoked == true -> TrustStatus.REVOKED
                bestCloud?.pairingApproved == true -> TrustStatus.TRUSTED_ACTIVE
                else -> existing.row.trustStatus
            }
            val bestHost = bestDisc?.host?.takeIf { it.isNotBlank() }
                ?: bestCloud?.localIp?.takeIf { it.isNotBlank() }
                ?: bestSaved?.lastHost?.takeIf { it.isNotBlank() }
                ?: existing.row.host.ifBlank { cand.row.host }
            val bestPort = bestDisc?.port?.takeIf { it in 1..65535 }
                ?: bestCloud?.hostPort?.takeIf { it in 1..65535 }
                ?: bestSaved?.lastPort?.takeIf { it in 1..65535 }
                ?: existing.row.port.takeIf { it in 1..65535 }
                ?: cand.row.port
            val isCrossAccount = bestCloud != null &&
                !currentUserUid.isNullOrBlank() &&
                bestCloud.userId.isNotBlank() &&
                bestCloud.userId != currentUserUid
            merged[matchIdx] = DedupeCandidate(
                row = UnifiedDeviceRowModel(
                    peerId = bestPeerId,
                    name = bestDisc?.deviceName
                        ?: bestCloud?.deviceName?.takeIf { it.isNotBlank() }
                        ?: bestSaved?.deviceName
                        ?: existing.row.name,
                    platform = existing.row.platform,
                    host = bestHost,
                    port = bestPort,
                    isOnline = combinedOnline,
                    trustStatus = combinedTrust,
                    discoveredPeer = bestDisc,
                    trustedEntity = bestSaved,
                    cloudNode = bestCloud,
                    isCrossAccount = isCrossAccount,
                ),
                fingerprint = existing.fingerprint.ifBlank { cand.fingerprint },
                ownerKey = existing.ownerKey.ifBlank { cand.ownerKey },
                lastSeenMs = maxOf(existing.lastSeenMs, cand.lastSeenMs),
                isLocalDevice = isLocal,
            )
        }
    }

    return merged
        .map { it.row }
        .distinctBy { it.peerId }
        .sortedWith(
            compareByDescending<UnifiedDeviceRowModel> { it.isOnline }
                .thenBy { it.peerId != localDeviceId }
                .thenBy { it.name.lowercase() },
        )
}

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
    globalDevices: List<OnlineDeviceNode> = emptyList(),
    localDeviceId: String = "",
    onlineCommandBusy: Boolean = false,
    onlineStatusNotice: String? = null,
    hybridDiagnostics: HybridConnectionDiagnostics = HybridConnectionDiagnostics(),
    auditLogs: List<AuditLogEntry> = emptyList(),
    onSearchLocalFiles: (String, String) -> Unit = { _, _ -> },
    onSetConnectionMode: (ConnectionMode) -> Unit = {},
    onSetTurnConfig: (String, String, String) -> Unit = { _, _, _ -> },
    onSetCustomRtdbUrl: (String) -> Unit = {},
    onConnectHybrid: (OnlineDeviceNode) -> Unit = {},
    onApproveOnlineDevice: (OnlineDeviceNode) -> Unit = {},
    onRevokeOnlineDevice: (OnlineDeviceNode) -> Unit = {},
    onSendOnlineCommand: (OnlineDeviceNode, ParentalCommandAction, Int?) -> Unit = { _, _, _ -> },
    onConnectOnlineLan: (OnlineDeviceNode) -> Unit = {},
    onDismissOnlineNotice: () -> Unit = {},
    onUnlockSuperAdmin: (String) -> Unit = {},
    onLockSuperAdmin: () -> Unit = {},
    onSyncAllDevicesToFirebase: () -> Unit = {},
    onDeleteSyncedDevice: (OnlineDeviceNode) -> Unit = {},
    onOpenSuperAdminCamera: (
        peerId: String,
        discoveredPeer: DiscoveredPeer?,
        trustedEntity: TrustedPeerEntity?,
        cloudNode: OnlineDeviceNode?,
        useFrontCamera: Boolean,
    ) -> Unit = { _, _, _, _, _ -> },
    onSetTheme: (ThemePreference) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val remoteColors = LocalRemoteColors.current
    var activeTab by rememberSaveable { mutableStateOf(RemoteSubTab.DEVICES) }
    var deviceFilter by rememberSaveable { mutableStateOf(UnifiedDeviceFilter.ALL) }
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
                    onSearchLocal = onSearchLocalFiles,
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
                    hybridDiagnostics = hybridDiagnostics,
                    onSetConnectionMode = onSetConnectionMode,
                    onSetTurnConfig = onSetTurnConfig,
                    onSetCustomRtdbUrl = onSetCustomRtdbUrl,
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
                    onSetTheme = onSetTheme,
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

    val isSuperAdminUnlocked = currentUser?.canAccessSuperAdmin == true
    val unifiedDevices = remember(
        localDeviceId,
        localFingerprint,
        discoveredPeers,
        trustedPeers,
        onlineDevices,
        globalDevices,
        isSuperAdminUnlocked,
        currentUser?.firebaseUid,
    ) {
        deduplicateUnifiedDevices(
            localDeviceId = localDeviceId,
            localFingerprint = localFingerprint,
            discoveredPeers = discoveredPeers,
            trustedPeers = trustedPeers,
            onlineDevices = onlineDevices,
            globalDevices = globalDevices,
            isSuperAdminUnlocked = isSuperAdminUnlocked,
            currentUserUid = currentUser?.firebaseUid,
            evaluateTrustStatus = evaluateTrustStatus,
        )
    }
    val onlineCount = remember(unifiedDevices) { unifiedDevices.count { it.isOnline } }
    val offlineCount = remember(unifiedDevices) { unifiedDevices.count { !it.isOnline } }
    val filteredUnifiedDevices = remember(unifiedDevices, deviceFilter) {
        when (deviceFilter) {
            UnifiedDeviceFilter.ALL -> unifiedDevices
            UnifiedDeviceFilter.ONLINE -> unifiedDevices.filter { it.isOnline }
            UnifiedDeviceFilter.OFFLINE -> unifiedDevices.filter { !it.isOnline }
        }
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
            .background(remoteColors.navyDeep),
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
                                            .background(remoteColors.navyCard),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Radar,
                                            contentDescription = null,
                                            tint = remoteColors.cyanGlow,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Text(
                                        text = "My Computers & Devices",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = remoteColors.textPrimary,
                                        modifier = Modifier.testTag("my_computers_heading"),
                                    )
                                }

                                Surface(
                                    onClick = onRefreshDiscovery,
                                    shape = CircleShape,
                                    color = remoteColors.navyCard,
                                    border = BorderStroke(1.dp, remoteColors.glassStroke),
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
                                                color = remoteColors.cyanGlow,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.Refresh,
                                                contentDescription = "Scan again",
                                                tint = remoteColors.cyanGlow,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        Text(
                                            text = "Scan Again",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = remoteColors.textPrimary,
                                        )
                                    }
                                }
                            }
                        }

                        if (currentUser?.role == AccountRole.ADVANCED) {
                            item {
                                val quickCameraTarget = unifiedDevices.firstOrNull {
                                    it.peerId == connectedMetrics?.peerId && it.peerId != localDeviceId
                                } ?: unifiedDevices.firstOrNull {
                                    it.peerId != localDeviceId && it.isOnline && it.trustStatus != TrustStatus.REVOKED
                                }
                                SuperAdminDashboardCard(
                                    user = currentUser,
                                    busy = onlineCommandBusy,
                                    totalDevices = unifiedDevices.size,
                                    onlineDevices = onlineCount,
                                    offlineDevices = offlineCount,
                                    hasCameraTarget = quickCameraTarget != null,
                                    onUnlockSuperAdmin = onUnlockSuperAdmin,
                                    onLockSuperAdmin = onLockSuperAdmin,
                                    onSyncCloud = onSyncAllDevicesToFirebase,
                                    onQuickCamera = { useFront ->
                                        onOpenSuperAdminCamera(
                                            quickCameraTarget?.peerId.orEmpty(),
                                            quickCameraTarget?.discoveredPeer,
                                            quickCameraTarget?.trustedEntity,
                                            quickCameraTarget?.cloudNode,
                                            useFront,
                                        )
                                    },
                                )
                            }
                        }

                        if (currentUser?.isGoogleLinked == true) {
                            item {
                                OnlineParentalModeHeaderCard(
                                    user = currentUser,
                                    preferences = preferences,
                                    hybridDiagnostics = hybridDiagnostics,
                                    deviceCount = if (isSuperAdminUnlocked) unifiedDevices.size else onlineDevices.size,
                                    statusNotice = onlineStatusNotice,
                                    onSetConnectionMode = onSetConnectionMode,
                                    onDismissNotice = onDismissOnlineNotice,
                                )
                            }
                        }

                        // Filter Chips: All / Online / Offline on the same unified page
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                UnifiedDeviceFilter.entries.forEach { filter ->
                                    val count = when (filter) {
                                        UnifiedDeviceFilter.ALL -> unifiedDevices.size
                                        UnifiedDeviceFilter.ONLINE -> onlineCount
                                        UnifiedDeviceFilter.OFFLINE -> offlineCount
                                    }
                                    FilterChip(
                                        selected = deviceFilter == filter,
                                        onClick = { deviceFilter = filter },
                                        label = { Text("${filter.label} ($count)") },
                                        modifier = Modifier.testTag("device_filter_${filter.name}"),
                                    )
                                }
                            }
                        }

                        // Unified Devices List (LAN + Offline + Cloud + Super Admin all together)
                        if (filteredUnifiedDevices.isEmpty()) {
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
                                            tint = remoteColors.cyanGlow,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (isDiscovering) "Auto-scanning Wi-Fi & Hotspot LAN…" else "No devices in \"${deviceFilter.label}\" view",
                                                color = remoteColors.textPrimary,
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            Text(
                                                text = "Sign into an Advanced Account or unlock Super Admin to manage all online & offline devices together.",
                                                color = remoteColors.textMuted,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = remoteColors.textMuted,
                                        )
                                    }
                                }
                            }
                        } else {
                            items(filteredUnifiedDevices, key = { it.peerId }) { item ->
                                UnifiedSamePageDeviceCard(
                                    device = item,
                                    isThisDevice = item.peerId == localDeviceId,
                                    isCurrentlyConnected = connectedMetrics?.peerId == item.peerId,
                                    isSuperAdminUnlocked = isSuperAdminUnlocked,
                                    busy = onlineCommandBusy,
                                    onConnectLocalOrOpen = {
                                        if (connectedMetrics?.peerId == item.peerId) {
                                            onOpenViewer(false)
                                        } else {
                                            when {
                                                item.discoveredPeer != null -> onConnectPeer(item.discoveredPeer)
                                                item.trustedEntity != null -> onConnectTrusted(item.trustedEntity)
                                                item.cloudNode != null && item.cloudNode.localIp.isNotBlank() && item.cloudNode.hostPort in 1..65535 -> onConnectOnlineLan(item.cloudNode)
                                                item.cloudNode != null -> onConnectHybrid(item.cloudNode)
                                                else -> showPairingSheet = true
                                            }
                                        }
                                    },
                                    onConnectHybrid = { item.cloudNode?.let(onConnectHybrid) },
                                    onApproveDevice = { item.cloudNode?.let(onApproveOnlineDevice) },
                                    onRevokeDevice = {
                                        if (item.cloudNode != null) {
                                            onRevokeOnlineDevice(item.cloudNode)
                                        } else {
                                            onRevokePeer(item.peerId)
                                        }
                                    },
                                    onSendCommand = { action ->
                                        item.cloudNode?.let { onSendOnlineCommand(it, action, null) }
                                    },
                                    onConnectLan = {
                                        when {
                                            item.discoveredPeer != null -> onConnectPeer(item.discoveredPeer)
                                            item.trustedEntity != null -> onConnectTrusted(item.trustedEntity)
                                            item.cloudNode != null -> onConnectOnlineLan(item.cloudNode)
                                        }
                                    },
                                    onDeleteOffline = {
                                        if (item.trustedEntity != null) onDeletePeer(item.peerId)
                                        if (item.cloudNode != null) onDeleteSyncedDevice(item.cloudNode)
                                    },
                                    onOpenCamera = { useFront ->
                                        onOpenSuperAdminCamera(
                                            item.peerId,
                                            item.discoveredPeer,
                                            item.trustedEntity,
                                            item.cloudNode,
                                            useFront,
                                        )
                                    },
                                )
                            }
                        }

                        if (currentUser?.isGoogleLinked == true && auditLogs.isNotEmpty()) {
                            item {
                                AuditLogSummaryCard(auditLogs = auditLogs)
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
    val remoteColors = LocalRemoteColors.current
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
                        color = remoteColors.textPrimary,
                        modifier = Modifier.testTag("remote_brand_title"),
                    )
                    Text(
                        text = "Link",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = remoteColors.cyanGlow,
                    )
                }
                Text(
                    text = "Parental Control • Remote Access",
                    style = MaterialTheme.typography.bodySmall,
                    color = remoteColors.textMuted,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = remoteColors.proGoldContainer,
                border = BorderStroke(1.dp, remoteColors.proGold.copy(alpha = 0.55f)),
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
                        tint = remoteColors.proGold,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Pro",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = remoteColors.proGold,
                    )
                }
            }
            Surface(
                onClick = onOpenSettings,
                shape = CircleShape,
                color = remoteColors.navyCard,
                border = BorderStroke(1.dp, remoteColors.glassStroke),
                modifier = Modifier
                    .size(40.dp)
                    .testTag("remote_header_settings_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Device Settings",
                        tint = remoteColors.textMuted,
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
    val remoteColors = LocalRemoteColors.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) remoteColors.cyanGlow else remoteColors.navyCard,
        border = BorderStroke(1.dp, if (selected) remoteColors.cyanGlow else remoteColors.glassStroke),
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
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else remoteColors.cyanGlow,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) MaterialTheme.colorScheme.onPrimary else remoteColors.textPrimary,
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
    val remoteColors = LocalRemoteColors.current
    GlassNavyCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("main_device_card"),
        borderBrush = SolidColor(remoteColors.glassStroke),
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
                        color = remoteColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        shape = CircleShape,
                        color = remoteColors.electricBlue.copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, remoteColors.electricBlue.copy(alpha = 0.55f)),
                    ) {
                        Text(
                            text = if (isRemoteTarget) "Connected" else "This Device",
                            style = MaterialTheme.typography.labelSmall,
                            color = remoteColors.cyanGlow,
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
                            .background(if (isOnline) remoteColors.onlineGreen else remoteColors.offlineSlate),
                    )
                    Text(
                        text = "${if (isOnline) "Online" else "Offline"} • $ipAddress",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = remoteColors.textPrimary,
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
                            tint = remoteColors.onlineGreen,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = batteryPercent?.let { "$it%" } ?: "N/A",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = remoteColors.textPrimary,
                        )
                    }
                    Text("|", color = remoteColors.glassStroke)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Wifi,
                            contentDescription = "Wi-Fi",
                            tint = if (isWifiConnected) remoteColors.cyanGlow else remoteColors.offlineSlate,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (isWifiConnected) "Wi-Fi" else "Offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = remoteColors.textPrimary,
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = remoteColors.onlineGreenContainer,
                    border = BorderStroke(1.dp, remoteColors.onlineGreen.copy(alpha = 0.55f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = remoteColors.onlineGreen,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = remoteColors.onlineGreen,
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Open device controls",
                tint = remoteColors.textMuted,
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
    val remoteColors = LocalRemoteColors.current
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
                    iconTint = remoteColors.cyanGlow,
                    title = "Remote Desktop",
                    subtitle = "Full Linux screen",
                    testTag = "action_card_view_screen",
                    onClick = onViewScreen,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.SportsEsports,
                    iconTint = remoteColors.cyanGlow,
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
                    iconTint = remoteColors.cyanGlow,
                    title = "Mouse & Keyboard",
                    subtitle = "Trackpad & keys",
                    testTag = "action_card_mouse_keyboard",
                    onClick = onMouseKeyboard,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.Folder,
                    iconTint = remoteColors.electricBlue,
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
                    iconTint = remoteColors.cyanGlow,
                    title = "System Information",
                    subtitle = "CPU, RAM, OS, Wi-Fi",
                    testTag = "action_card_system_info",
                    onClick = onSystemInfo,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.GridView,
                    iconTint = remoteColors.cyanGlow,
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
                    iconTint = remoteColors.onlineGreen,
                    title = "Permissions & Security",
                    subtitle = "Access & disconnect",
                    testTag = "action_card_permissions_security",
                    onClick = onPermissionsSecurity,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.Lan,
                    iconTint = remoteColors.cyanGlow,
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
                    iconTint = remoteColors.cyanGlow,
                    title = "Screen Activity",
                    subtitle = "Unlimited • No limits",
                    testTag = "action_card_screen_time",
                    onClick = onScreenTime,
                    modifier = Modifier.weight(1f),
                )
                RemoteActionTile(
                    icon = Icons.Filled.Shield,
                    iconTint = remoteColors.onlineGreen,
                    title = "Device Settings",
                    subtitle = "Manage settings",
                    testTag = "action_card_device_settings",
                    onClick = onDeviceSettings,
                    modifier = Modifier.weight(1f),
                )
            }
            RemoteActionTile(
                icon = Icons.Filled.GraphicEq,
                iconTint = remoteColors.cyanGlow,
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
    val remoteColors = LocalRemoteColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = remoteColors.navyMid,
        border = BorderStroke(1.dp, remoteColors.glassStroke),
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
                    color = remoteColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = remoteColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = remoteColors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ControlAnyDevicePromoCard(
    onStartRemoteAccess: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    GlassNavyCard(
        borderBrush = Brush.linearGradient(
            listOf(remoteColors.purpleAccent.copy(alpha = 0.55f), remoteColors.cyanGlow.copy(alpha = 0.5f)),
        ),
        containerBrush = Brush.linearGradient(
            listOf(remoteColors.navyCardElevated, remoteColors.navyCard),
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
                    color = remoteColors.textPrimary,
                )
                Text(
                    text = "Devices on the same Wi-Fi or hotspot auto-pair with Accessibility screen & control.",
                    style = MaterialTheme.typography.bodySmall,
                    color = remoteColors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    onClick = onStartRemoteAccess,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = remoteColors.cyanGlow,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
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
    val remoteColors = LocalRemoteColors.current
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
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = remoteColors.cyanGlow)
                    Text(
                        text = "Connecting to ${connectionState.peerName} (${connectionState.host})…",
                        style = MaterialTheme.typography.bodySmall,
                        color = remoteColors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDisconnect) { Text("Cancel", color = remoteColors.cyanGlow) }
                }
                is ConnectionState.AwaitingHostApproval -> {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = statusColors.warning)
                    Text(
                        text = "Waiting for approval on ${connectionState.peerName}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = remoteColors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDisconnect) { Text("Cancel", color = remoteColors.cyanGlow) }
                }
                is ConnectionState.Reconnecting -> {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = statusColors.warning)
                    Text(
                        text = "Reconnecting #${connectionState.attempt} to ${connectionState.peerName}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = remoteColors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onReconnectNow) { Text("Retry", color = remoteColors.cyanGlow) }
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
                        TextButton(onClick = onReconnectNow) { Text("Reconnect", color = remoteColors.cyanGlow) }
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
    val remoteColors = LocalRemoteColors.current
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
                        color = remoteColors.textPrimary,
                        modifier = Modifier.testTag("permissions_subscreen_title"),
                    )
                    Text(
                        text = "Status persists across launches and rechecks on reconnect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = remoteColors.textMuted,
                    )
                }
                OutlinedButton(
                    onClick = onOpenSetupWizard,
                    border = BorderStroke(1.dp, remoteColors.cyanGlow),
                    modifier = Modifier.testTag("open_guided_setup_button"),
                ) {
                    Text("Setup Guide", color = remoteColors.cyanGlow)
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
    val remoteColors = LocalRemoteColors.current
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
                    color = remoteColors.textPrimary,
                )
                Text(
                    text = "Paired Wi-Fi or Hotspot devices stay trusted until revoked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = remoteColors.textMuted,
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
                            Icon(Icons.Filled.Shield, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(34.dp))
                            Text("No Trusted Devices Yet", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Any WiFiLink device on the same Wi-Fi or hotspot auto-pairs here with infinite access.",
                                color = remoteColors.textMuted,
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
                            Icon(platformIcon(platform), platform.label, tint = remoteColors.cyanGlow)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(peer.deviceName, color = remoteColors.textPrimary, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${peer.lastHost}:${peer.lastPort} · ${peer.fingerprint.take(20)}…",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = remoteColors.textMuted,
                                )
                            }
                            IconButton(
                                onClick = { onDeletePeer(peer.peerId) },
                                modifier = Modifier.testTag("delete_trusted_${peer.peerId}"),
                            ) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove device record", tint = remoteColors.textMuted)
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TrustStatusBadge(trustStatus = status, expiresAtMs = peer.expiresAtMs)
                            if (status == TrustStatus.TRUST_EXPIRED) {
                                TextButton(onClick = { onUpdateDuration(peer.peerId, TrustDuration.UNTIL_REVOKED) }) {
                                    Text("Set Infinite", color = remoteColors.cyanGlow)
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
                                    Text("Connect", color = remoteColors.cyanGlow)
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
    preferences: AppPreferences,
    hybridDiagnostics: HybridConnectionDiagnostics,
    deviceCount: Int,
    statusNotice: String?,
    onSetConnectionMode: (ConnectionMode) -> Unit,
    onDismissNotice: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    GlassNavyCard(
        borderBrush = SolidColor(remoteColors.cyanGlow.copy(alpha = 0.45f)),
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("online_parental_header_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.Cloud, contentDescription = null, tint = remoteColors.cyanGlow)
                Text(
                    text = "Hybrid Cloud & LAN Control ($deviceCount devices)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = remoteColors.textPrimary,
                )
            }
            Text(
                text = "Account: ${user.email.orEmpty()} · Mobile: ${user.mobileNumber.orEmpty()}",
                style = MaterialTheme.typography.bodySmall,
                color = remoteColors.textMuted,
            )
            val latencyText = if (hybridDiagnostics.latencyMs > 0) "${hybridDiagnostics.latencyMs}ms" else "--"
            val flags = listOfNotNull(
                if (hybridDiagnostics.rtdbActive) "RTDB" else null,
                if (hybridDiagnostics.usingTurnRelay) "TURN" else null,
            ).joinToString(" · ")
            Text(
                text = "Transport: ${hybridDiagnostics.activeTransport.label} · ${hybridDiagnostics.networkType} · RTT $latencyText · ICE ${hybridDiagnostics.iceState}" +
                    if (flags.isNotBlank()) " · $flags" else "",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = remoteColors.cyanGlow,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ConnectionMode.entries.forEach { mode ->
                    FilterChip(
                        selected = preferences.connectionMode == mode,
                        onClick = { onSetConnectionMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("dashboard_connection_mode_${mode.name}"),
                    )
                }
            }
            if (statusNotice != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = remoteColors.cyanGlow.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, remoteColors.cyanGlow.copy(alpha = 0.45f)),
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
                            color = remoteColors.cyanGlow,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissNotice) {
                            Text("OK", color = remoteColors.cyanGlow)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuperAdminDashboardCard(
    user: AuthenticatedUser,
    busy: Boolean,
    totalDevices: Int,
    onlineDevices: Int,
    offlineDevices: Int,
    hasCameraTarget: Boolean,
    onUnlockSuperAdmin: (String) -> Unit,
    onLockSuperAdmin: () -> Unit,
    onSyncCloud: () -> Unit,
    onQuickCamera: (useFrontCamera: Boolean) -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    var passwordInput by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(user.canAccessSuperAdmin) {
        if (user.canAccessSuperAdmin) {
            passwordInput = ""
        }
    }
    GlassNavyCard(
        borderBrush = SolidColor(
            if (user.canAccessSuperAdmin) remoteColors.proGold.copy(alpha = 0.7f) else remoteColors.glassStroke,
        ),
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("super_admin_dashboard_card"),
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (user.canAccessSuperAdmin) Icons.Filled.LockOpen else Icons.Filled.Shield,
                    contentDescription = null,
                    tint = remoteColors.proGold,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (user.canAccessSuperAdmin) {
                            "Super Admin Active · Unified Online & Offline View"
                        } else {
                            "Super Admin Console (Password Required)"
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = remoteColors.textPrimary,
                    )
                    Text(
                        text = if (user.canAccessSuperAdmin) {
                            "Total: $totalDevices · Online: $onlineDevices · Offline: $offlineDevices"
                        } else {
                            "Enter Super Admin password to manage all Online + Offline & global devices on this page."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = remoteColors.textMuted,
                    )
                }
            }
            if (!user.canAccessSuperAdmin) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { if (it.length <= 64) passwordInput = it },
                        label = { Text("Super Admin Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dashboard_super_admin_password_input"),
                    )
                    Button(
                        onClick = { onUnlockSuperAdmin(passwordInput) },
                        enabled = !busy && passwordInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = remoteColors.proGold,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("dashboard_unlock_super_admin_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Unlock", fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = onSyncCloud,
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = remoteColors.cyanGlow,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("dashboard_sync_cloud_button"),
                    ) {
                        Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sync All to Cloud", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { onQuickCamera(false) },
                        enabled = !busy && hasCameraTarget,
                        border = BorderStroke(1.dp, remoteColors.cyanGlow),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("super_admin_quick_back_camera"),
                    ) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp), tint = remoteColors.cyanGlow)
                        Spacer(Modifier.width(4.dp))
                        Text("Back Camera", color = remoteColors.cyanGlow)
                    }
                    OutlinedButton(
                        onClick = { onQuickCamera(true) },
                        enabled = !busy && hasCameraTarget,
                        border = BorderStroke(1.dp, remoteColors.cyanGlow),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("super_admin_quick_front_camera"),
                    ) {
                        Icon(Icons.Filled.Cameraswitch, contentDescription = null, modifier = Modifier.size(16.dp), tint = remoteColors.cyanGlow)
                        Spacer(Modifier.width(4.dp))
                        Text("Front Camera", color = remoteColors.cyanGlow)
                    }
                    OutlinedButton(
                        onClick = onLockSuperAdmin,
                        enabled = !busy,
                        border = BorderStroke(1.dp, remoteColors.proGold),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("dashboard_lock_super_admin_button"),
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp), tint = remoteColors.proGold)
                        Spacer(Modifier.width(4.dp))
                        Text("Lock Super Admin", color = remoteColors.proGold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnifiedSamePageDeviceCard(
    device: UnifiedDeviceRowModel,
    isThisDevice: Boolean,
    isCurrentlyConnected: Boolean,
    isSuperAdminUnlocked: Boolean,
    busy: Boolean,
    onConnectLocalOrOpen: () -> Unit,
    onConnectHybrid: () -> Unit,
    onApproveDevice: () -> Unit,
    onRevokeDevice: () -> Unit,
    onSendCommand: (ParentalCommandAction) -> Unit,
    onConnectLan: () -> Unit,
    onDeleteOffline: () -> Unit,
    onOpenCamera: (useFrontCamera: Boolean) -> Unit,
) {
    val statusColors = LocalStatusColors.current
    val remoteColors = LocalRemoteColors.current
    val node = device.cloudNode
    val isRevoked = node?.revoked == true || device.trustStatus == TrustStatus.REVOKED
    val isPendingApproval = node != null && !node.pairingApproved && !isRevoked
    GlassNavyCard(
        borderBrush = SolidColor(
            when {
                isCurrentlyConnected -> remoteColors.cyanGlow
                device.isCrossAccount -> remoteColors.proGold.copy(alpha = 0.65f)
                else -> remoteColors.glassStroke
            },
        ),
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("online_device_card_${device.peerId}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !isThisDevice, onClick = onConnectLocalOrOpen)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = platformIcon(device.platform),
                    contentDescription = device.platform.label,
                    tint = if (device.isOnline && !isRevoked) remoteColors.cyanGlow else remoteColors.offlineSlate,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isThisDevice) "${device.name} (This Device)" else device.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = remoteColors.textPrimary,
                    )
                    val addressText = if (device.host.isNotBlank() && device.port in 1..65535) {
                        "${device.host}:${device.port}"
                    } else if (node != null) {
                        "Cloud Sync (${node.networkType})"
                    } else {
                        "Offline Saved Device"
                    }
                    val metaParts = buildList {
                        add(device.platform.label)
                        add(addressText)
                        if (node != null && node.batteryPercent in 0..100) add("${node.batteryPercent}% batt")
                        if (node != null && node.activeAppName.isNotBlank()) add(node.activeAppName)
                        if (device.isCrossAccount && node != null) add("Acct: ${node.email}")
                    }
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = remoteColors.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val badgeText = when {
                    isCurrentlyConnected -> "Connected"
                    isRevoked -> "Revoked"
                    isPendingApproval -> "Pending"
                    device.isOnline -> "Online"
                    else -> "Offline"
                }
                val badgeColor = when {
                    isCurrentlyConnected -> remoteColors.cyanGlow
                    isRevoked -> statusColors.danger
                    isPendingApproval -> statusColors.warning
                    device.isOnline -> remoteColors.onlineGreen
                    else -> remoteColors.textMuted
                }
                val badgeContainer = when {
                    isCurrentlyConnected -> remoteColors.cyanGlow.copy(alpha = 0.16f)
                    isRevoked -> statusColors.dangerContainer
                    isPendingApproval -> statusColors.warningContainer
                    device.isOnline -> remoteColors.onlineGreenContainer
                    else -> remoteColors.offlineSlateContainer
                }
                StatusBadge(
                    text = badgeText,
                    textColor = badgeColor,
                    containerColor = badgeContainer,
                )
            }

            if (!isThisDevice) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (node != null && !isRevoked && node.pairingApproved) {
                        Button(
                            onClick = onConnectHybrid,
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = remoteColors.cyanGlow,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("connect_hybrid_${device.peerId}"),
                        ) {
                            Icon(Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Connect Hybrid", fontWeight = FontWeight.Bold)
                        }
                    } else if ((device.discoveredPeer != null || device.trustedEntity != null) && !isRevoked) {
                        Button(
                            onClick = onConnectLocalOrOpen,
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PrimaryBlueAction,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("connect_lan_primary_${device.peerId}"),
                        ) {
                            Icon(Icons.Filled.Lan, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isCurrentlyConnected) "Open Screen" else "Connect", fontWeight = FontWeight.Bold)
                        }
                    }

                    if (device.host.isNotBlank() && device.port in 1..65535 && !isRevoked) {
                        OutlinedButton(
                            onClick = onConnectLan,
                            enabled = !busy,
                            border = BorderStroke(1.dp, remoteColors.cyanGlow),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Filled.Lan, contentDescription = null, modifier = Modifier.size(16.dp), tint = remoteColors.cyanGlow)
                            Spacer(Modifier.width(4.dp))
                            Text("LAN", color = remoteColors.cyanGlow)
                        }
                    }

                    if (isSuperAdminUnlocked && !isRevoked) {
                        OutlinedButton(
                            onClick = { onOpenCamera(false) },
                            enabled = !busy,
                            border = BorderStroke(1.dp, remoteColors.proGold),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("super_admin_camera_${device.peerId}"),
                        ) {
                            Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp), tint = remoteColors.proGold)
                            Spacer(Modifier.width(4.dp))
                            Text("Camera", color = remoteColors.proGold)
                        }
                        OutlinedButton(
                            onClick = { onOpenCamera(true) },
                            enabled = !busy,
                            border = BorderStroke(1.dp, remoteColors.proGold.copy(alpha = 0.8f)),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("super_admin_front_camera_${device.peerId}"),
                        ) {
                            Icon(Icons.Filled.Cameraswitch, contentDescription = null, modifier = Modifier.size(16.dp), tint = remoteColors.proGold)
                            Spacer(Modifier.width(4.dp))
                            Text("Front Cam", color = remoteColors.proGold)
                        }
                    }

                    if (node != null) {
                        if (!node.pairingApproved || node.revoked) {
                            OutlinedButton(
                                onClick = onApproveDevice,
                                enabled = !busy,
                                border = BorderStroke(1.dp, remoteColors.onlineGreen),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("approve_online_${device.peerId}"),
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = remoteColors.onlineGreen)
                                Spacer(Modifier.width(4.dp))
                                Text("Approve", color = remoteColors.onlineGreen)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onRevokeDevice,
                                enabled = !busy,
                                border = BorderStroke(1.dp, statusColors.danger),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("revoke_online_${device.peerId}"),
                            ) {
                                Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(16.dp), tint = statusColors.danger)
                                Spacer(Modifier.width(4.dp))
                                Text("Revoke", color = statusColors.danger)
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

                    if (!device.isOnline) {
                        OutlinedButton(
                            onClick = onDeleteOffline,
                            enabled = !busy,
                            border = BorderStroke(1.dp, statusColors.danger.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("delete_device_${device.peerId}"),
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = statusColors.danger)
                            Spacer(Modifier.width(4.dp))
                            Text("Remove", color = statusColors.danger)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditLogSummaryCard(
    auditLogs: List<AuditLogEntry>,
) {
    val remoteColors = LocalRemoteColors.current
    GlassNavyCard(
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("audit_logs_card"),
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
                Icon(Icons.Filled.History, contentDescription = null, tint = remoteColors.cyanGlow)
                Text(
                    text = "Security & Activity Audit Log",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = remoteColors.textPrimary,
                )
            }
            auditLogs.take(6).forEach { entry ->
                Text(
                    text = "• [${entry.transportMode}] ${entry.eventType}: ${entry.details}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = remoteColors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}


