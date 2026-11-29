package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AppControlSupport
import com.example.core.model.ManagedPermissionState
import com.example.core.model.PermissionGrantStatus
import com.example.core.model.PermissionSetupSummary
import com.example.core.model.WiFiLinkPermissionKind
import com.example.host.WiFiLinkDeviceAdminReceiver
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.RemoteCyanGlow
import com.example.ui.theme.RemoteElectricBlue
import com.example.ui.theme.RemoteGlassStroke
import com.example.ui.theme.RemoteNavyCard
import com.example.ui.theme.RemoteNavyDeep
import com.example.ui.theme.RemoteNavyMid
import com.example.ui.theme.RemoteTextMuted
import com.example.ui.theme.RemoteTextPrimary

fun permissionIcon(kind: WiFiLinkPermissionKind): ImageVector = when (kind) {
    WiFiLinkPermissionKind.NOTIFICATIONS -> Icons.Filled.Notifications
    WiFiLinkPermissionKind.CAMERA -> Icons.Filled.CameraAlt
    WiFiLinkPermissionKind.MICROPHONE -> Icons.Filled.Mic
    WiFiLinkPermissionKind.USAGE_STATS -> Icons.Filled.QueryStats
    WiFiLinkPermissionKind.ACCESSIBILITY -> Icons.Filled.TouchApp
    WiFiLinkPermissionKind.SCREEN_CAPTURE -> Icons.Filled.Cast
    WiFiLinkPermissionKind.DEVICE_ADMIN -> Icons.Filled.AdminPanelSettings
    WiFiLinkPermissionKind.ALL_FILES_ACCESS -> Icons.Filled.FolderOpen
}

fun isDeviceAdminActive(context: Context): Boolean {
    val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return false
    val admin = ComponentName(context, WiFiLinkDeviceAdminReceiver::class.java)
    return runCatching {
        dpm.isAdminActive(admin) ||
            dpm.isDeviceOwnerApp(context.packageName) ||
            dpm.isProfileOwnerApp(context.packageName)
    }.getOrDefault(false)
}

fun isDeviceOrProfileOwner(context: Context): Boolean {
    val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return false
    return runCatching {
        dpm.isDeviceOwnerApp(context.packageName) || dpm.isProfileOwnerApp(context.packageName)
    }.getOrDefault(false)
}

fun createAddDeviceAdminIntent(context: Context): Intent {
    val adminComponent = ComponentName(context, WiFiLinkDeviceAdminReceiver::class.java)
    return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
        putExtra(
            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
            context.getString(R.string.device_admin_description),
        )
    }
}

fun openDeviceAdminSettings(context: Context) {
    val deviceAdminSettings = Intent("android.settings.DEVICE_ADMIN_SETTINGS").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val securitySettings = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(deviceAdminSettings) }
        .onFailure { runCatching { context.startActivity(securitySettings) } }
}

fun launchDeviceAdminActivation(
    context: Context,
    launchForResult: ((Intent) -> Unit)? = null,
) {
    val intent = createAddDeviceAdminIntent(context)
    val launched = runCatching {
        if (launchForResult != null) {
            launchForResult(intent)
        } else {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
        true
    }.getOrDefault(false)
    if (!launched) {
        openDeviceAdminSettings(context)
    }
}

fun createEntireScreenCaptureIntent(mediaProjectionManager: MediaProjectionManager): Intent =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        mediaProjectionManager.createScreenCaptureIntent(
            MediaProjectionConfig.createConfigForDefaultDisplay(),
        )
    } else {
        mediaProjectionManager.createScreenCaptureIntent()
    }

fun launchAllFilesAccessRequest(
    context: Context,
    requestLegacyWriteStorage: () -> Unit = {},
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val appIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallbackIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(appIntent) }
            .onFailure { runCatching { context.startActivity(fallbackIntent) } }
    } else {
        requestLegacyWriteStorage()
    }
}

fun launchPermissionRequest(
    context: Context,
    kind: WiFiLinkPermissionKind,
    requestNotificationPermission: () -> Unit,
    requestCameraPermission: () -> Unit,
    requestAudioPermission: () -> Unit = {},
    requestScreenCapturePermission: () -> Unit = {},
    requestDeviceAdmin: () -> Unit = { launchDeviceAdminActivation(context) },
    requestLegacyStorage: () -> Unit = {},
) {
    when (kind) {
        WiFiLinkPermissionKind.NOTIFICATIONS -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestNotificationPermission()
            }
        }
        WiFiLinkPermissionKind.CAMERA -> requestCameraPermission()
        WiFiLinkPermissionKind.MICROPHONE -> requestAudioPermission()
        WiFiLinkPermissionKind.USAGE_STATS -> {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val fallback = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
                .onFailure { runCatching { context.startActivity(fallback) } }
        }
        WiFiLinkPermissionKind.ACCESSIBILITY -> {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }
        WiFiLinkPermissionKind.SCREEN_CAPTURE -> requestScreenCapturePermission()
        WiFiLinkPermissionKind.DEVICE_ADMIN -> requestDeviceAdmin()
        WiFiLinkPermissionKind.ALL_FILES_ACCESS -> launchAllFilesAccessRequest(context, requestLegacyStorage)
    }
}

@Composable
fun DeviceAdminActivationCard(
    isDeviceAdminActive: Boolean,
    onRecheckPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val statusColors = LocalStatusColors.current
    val isOwner = remember(isDeviceAdminActive) { isDeviceOrProfileOwner(context) }
    val adminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { _ ->
        onRecheckPermissions()
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDeviceAdminActive) {
                statusColors.healthy.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("device_admin_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (isDeviceAdminActive) Icons.Filled.VerifiedUser else Icons.Filled.AdminPanelSettings,
                    contentDescription = "Device Administrator",
                    tint = if (isDeviceAdminActive) statusColors.healthy else MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Device Administrator Permission",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = when {
                            isOwner -> "Device Owner & Administrator active"
                            isDeviceAdminActive -> "Device Administrator is active"
                            else -> "Tap below to activate Device Admin on this device"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDeviceAdminActive) statusColors.healthy else MaterialTheme.colorScheme.primary,
                    )
                }
                StatusBadge(
                    text = if (isDeviceAdminActive) "Active" else "Off",
                    textColor = if (isDeviceAdminActive) statusColors.healthy else statusColors.warning,
                    containerColor = if (isDeviceAdminActive) statusColors.healthyContainer else statusColors.warningContainer,
                )
            }

            Text(
                text = if (isDeviceAdminActive && !isOwner) {
                    "Device Administrator is enabled for WiFiLink. Silent auto-granting of runtime permissions also requires Device Owner provisioning on managed devices."
                } else {
                    "Use this app to grant Android Device Administrator permission directly so WiFiLink stays protected in the background."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isDeviceAdminActive) {
                    OutlinedButton(
                        onClick = { openDeviceAdminSettings(context) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("manage_device_admin_button"),
                    ) {
                        Text("Manage Admin Settings")
                    }
                } else {
                    Button(
                        onClick = {
                            launchDeviceAdminActivation(context) { intent ->
                                adminLauncher.launch(intent)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("activate_device_admin_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Give Administrator Permission")
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionRevocationBanner(
    revokedPermissions: List<WiFiLinkPermissionKind>,
    onReviewPermissions: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (revokedPermissions.isEmpty()) return
    val statusColors = LocalStatusColors.current
    val names = revokedPermissions.joinToString(", ") { it.title }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = statusColors.dangerContainer,
        border = BorderStroke(1.dp, statusColors.danger.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("revocation_warning_banner"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = "Permission revoked warning",
                    tint = statusColors.danger,
                )
                Text(
                    text = "Permission Revoked or Reset",
                    style = MaterialTheme.typography.titleSmall,
                    color = statusColors.danger,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = "Previously authorized access is no longer active for: $names. Affected remote-control or detection features are paused until re-enabled.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dismiss_revocation_button"),
                ) {
                    Text("Dismiss")
                }
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = onReviewPermissions,
                    colors = ButtonDefaults.buttonColors(containerColor = statusColors.danger),
                    modifier = Modifier.testTag("fix_revoked_permissions_button"),
                ) {
                    Text("Restore")
                }
            }
        }
    }
}

@Composable
fun PermissionSetupPromptCard(
    summary: PermissionSetupSummary,
    onOpenSetup: () -> Unit,
    onAcknowledge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("first_launch_permission_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "One-Time Permission Setup",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${summary.grantedPersistentCount} of ${summary.totalPersistentCount} reusable permissions ready",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColors.healthy,
                    )
                }
            }
            Text(
                text = "Review why each Android permission is needed once and enable only the features you plan to use. Granted permissions are saved automatically and never asked again unless revoked.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onAcknowledge,
                    modifier = Modifier.testTag("skip_permission_setup_button"),
                ) {
                    Text("Dismiss")
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = onOpenSetup,
                    modifier = Modifier.testTag("open_permission_setup_button"),
                ) {
                    Text("Review Setup")
                }
            }
        }
    }
}

@Composable
fun PermissionSetupDialog(
    summary: PermissionSetupSummary,
    onRecheckPermissions: () -> Unit,
    onCompleteSetup: () -> Unit,
    onDismiss: () -> Unit,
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

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Security, contentDescription = null) },
        title = {
            Text(
                text = "WiFiLink One-Time Permission Setup",
                modifier = Modifier.testTag("permission_setup_dialog_title"),
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        text = "Each permission is requested only when needed. Granted statuses persist across restarts and are automatically rechecked when connecting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(summary.persistentStates, key = { it.kind.name }) { item ->
                    PermissionChecklistRow(
                        state = item,
                        onAction = {
                            launchPermissionRequest(
                                context = context,
                                kind = item.kind,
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
        },
        confirmButton = {
            Button(
                onClick = {
                    onCompleteSetup()
                    onDismiss()
                },
                modifier = Modifier.testTag("finish_permission_setup_button"),
            ) {
                Text("Save & Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
fun PermissionChecklistRow(
    state: ManagedPermissionState,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalStatusColors.current
    val badgeColor = when (state.status) {
        PermissionGrantStatus.GRANTED -> statusColors.healthy
        PermissionGrantStatus.REVOKED -> statusColors.danger
        PermissionGrantStatus.DENIED,
        PermissionGrantStatus.NOT_REQUESTED -> statusColors.warning
    }
    val badgeContainer = when (state.status) {
        PermissionGrantStatus.GRANTED -> statusColors.healthyContainer
        PermissionGrantStatus.REVOKED -> statusColors.dangerContainer
        PermissionGrantStatus.DENIED,
        PermissionGrantStatus.NOT_REQUESTED -> statusColors.warningContainer
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(
            width = 1.dp,
            color = if (state.status == PermissionGrantStatus.REVOKED) {
                statusColors.danger.copy(alpha = 0.6f)
            } else {
                statusColors.hairlineBorder
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("permission_row_${state.kind.name}"),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (state.isGranted) Icons.Filled.CheckCircle else permissionIcon(state.kind),
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.kind.title,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                StatusBadge(
                    text = if (state.kind == WiFiLinkPermissionKind.SCREEN_CAPTURE && !state.isGranted) "Off" else state.status.label,
                    textColor = badgeColor,
                    containerColor = badgeContainer,
                )
            }

            Text(
                text = state.kind.whyNeeded,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            // Show action button whenever a required/persistent permission is NOT granted
            if (!state.isGranted && state.kind != WiFiLinkPermissionKind.SCREEN_CAPTURE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = onAction,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("grant_permission_${state.kind.name}"),
                    ) {
                        Text(state.actionHint)
                    }
                }
            }
        }
    }
}

@Composable
fun DetectedAppPanel(
    deviceName: String,
    activeApp: ActiveAppInfo?,
    title: String = "Active App on Connected Device",
    onOpenRemoteScreen: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalStatusColors.current
    val decodedIcon: ImageBitmap? = remember(activeApp?.appIconBase64) {
        activeApp?.appIconBase64?.let { b64 ->
            runCatching {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("active_remote_app_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = deviceName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (activeApp == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Apps,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Waiting for foreground app telemetry from $deviceName (updates automatically when an app opens).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (decodedIcon != null) {
                                Image(
                                    bitmap = decodedIcon,
                                    contentDescription = "${activeApp.appName} icon",
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .testTag("active_app_icon"),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Apps,
                                    contentDescription = "${activeApp.appName} icon",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .testTag("active_app_fallback_icon"),
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = activeApp.appName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("active_app_name"),
                        )
                        Text(
                            text = activeApp.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("active_app_package"),
                        )
                        if (!activeApp.activityName.isNullOrBlank()) {
                            Text(
                                text = "Activity: ${activeApp.shortActivityName ?: activeApp.activityName} · ${activeApp.detectedVia}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("active_app_activity"),
                            )
                        }
                    }
                }

                val (badgeColor, badgeBg, badgeIcon) = when (activeApp.controlSupport) {
                    AppControlSupport.SUPPORTED_FULL_CONTROL,
                    AppControlSupport.SUPPORTED_NATIVE_DESKTOP ->
                        Triple(statusColors.healthy, statusColors.healthyContainer, Icons.Filled.VerifiedUser)
                    AppControlSupport.DETECTED_PROTECTED ->
                        Triple(statusColors.danger, statusColors.dangerContainer, Icons.Filled.Warning)
                    AppControlSupport.DETECTED_UNSUPPORTED ->
                        Triple(statusColors.warning, statusColors.warningContainer, Icons.Filled.Apps)
                }

                StatusBadge(
                    text = activeApp.controlSupport.label,
                    textColor = badgeColor,
                    containerColor = badgeBg,
                    icon = badgeIcon,
                    modifier = Modifier.testTag("active_app_support_badge"),
                )

                if (activeApp.controlNote.isNotBlank()) {
                    Text(
                        text = activeApp.controlNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (onOpenRemoteScreen != null) {
                Button(
                    onClick = onOpenRemoteScreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("active_app_open_viewer_button"),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Control Screen")
                }
            }
        }
    }
}

@Composable
fun MandatoryPermissionGateScreen(
    summary: PermissionSetupSummary,
    onRecheckPermissions: () -> Unit,
    onMediaProjectionResult: (Int, Intent?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val statusColors = LocalStatusColors.current
    val inspector = remember(context) { com.example.core.permissions.AndroidPermissionSystemInspector(context) }
    val autoChainActive = remember { androidx.compose.runtime.mutableStateOf(false) }
    val allowSettingsChain = remember { androidx.compose.runtime.mutableStateOf(false) }
    val firstOpenRuntimePrompted = remember { androidx.compose.runtime.mutableStateOf(false) }
    val promptedInChain = remember { androidx.compose.runtime.mutableStateListOf<WiFiLinkPermissionKind>() }
    val pendingSettingsKind = remember { androidx.compose.runtime.mutableStateOf<WiFiLinkPermissionKind?>(null) }

    val requiredStates = summary.requiredToOpenStates
    val grantedCount = requiredStates.count { it.isGranted }
    val totalCount = requiredStates.size.coerceAtLeast(1)
    val nextMissing = summary.missingRequiredPermissions.firstOrNull()

    lateinit var triggerGrantFor: (WiFiLinkPermissionKind) -> Unit

    fun nextChainedKind(): WiFiLinkPermissionKind? {
        val ordered = listOf(
            WiFiLinkPermissionKind.NOTIFICATIONS,
            WiFiLinkPermissionKind.CAMERA,
            WiFiLinkPermissionKind.MICROPHONE,
            WiFiLinkPermissionKind.DEVICE_ADMIN,
            WiFiLinkPermissionKind.ALL_FILES_ACCESS,
            WiFiLinkPermissionKind.USAGE_STATS,
            WiFiLinkPermissionKind.ACCESSIBILITY,
        )
        return ordered.firstOrNull { kind ->
            val isSettingsOrAdmin = kind == WiFiLinkPermissionKind.DEVICE_ADMIN ||
                (kind == WiFiLinkPermissionKind.ALL_FILES_ACCESS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ||
                kind == WiFiLinkPermissionKind.USAGE_STATS ||
                kind == WiFiLinkPermissionKind.ACCESSIBILITY
            (!isSettingsOrAdmin || allowSettingsChain.value) &&
                kind !in promptedInChain &&
                !inspector.isGranted(kind)
        }
    }

    fun isSettingsStep(kind: WiFiLinkPermissionKind): Boolean {
        return kind == WiFiLinkPermissionKind.USAGE_STATS ||
            kind == WiFiLinkPermissionKind.ACCESSIBILITY ||
            (kind == WiFiLinkPermissionKind.ALL_FILES_ACCESS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
    }

    fun advanceAutoChain() {
        onRecheckPermissions()
        if (!autoChainActive.value) return
        val next = nextChainedKind()
        if (next == null) {
            autoChainActive.value = false
            allowSettingsChain.value = false
            pendingSettingsKind.value = null
            promptedInChain.clear()
            return
        }
        promptedInChain.add(next)
        if (isSettingsStep(next)) {
            pendingSettingsKind.value = next
        }
        triggerGrantFor(next)
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> advanceAutoChain() }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> advanceAutoChain() }
    val audioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> advanceAutoChain() }
    val legacyStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> advanceAutoChain() }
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
        advanceAutoChain()
    }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                onRecheckPermissions()
                val pending = pendingSettingsKind.value
                if (pending != null) {
                    pendingSettingsKind.value = null
                    if (autoChainActive.value && inspector.isGranted(pending)) {
                        advanceAutoChain()
                    } else {
                        autoChainActive.value = false
                        allowSettingsChain.value = false
                        promptedInChain.clear()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    triggerGrantFor = { kind ->
        launchPermissionRequest(
            context = context,
            kind = kind,
            requestNotificationPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    advanceAutoChain()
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
    }

    // Automatically re-check all permissions on open and periodically while gate is open
    androidx.compose.runtime.LaunchedEffect(Unit) {
        onRecheckPermissions()
        while (true) {
            kotlinx.coroutines.delay(1_200L)
            onRecheckPermissions()
        }
    }

    // On first time open, automatically start granting all missing permissions in sequence
    androidx.compose.runtime.LaunchedEffect(summary.lastRecheckedMs) {
        if (summary.lastRecheckedMs > 0L &&
            !summary.setupAcknowledged &&
            !firstOpenRuntimePrompted.value
        ) {
            firstOpenRuntimePrompted.value = true
            promptedInChain.clear()
            autoChainActive.value = true
            allowSettingsChain.value = true
            val first = nextChainedKind()
            if (first != null) {
                promptedInChain.add(first)
                if (isSettingsStep(first)) {
                    pendingSettingsKind.value = first
                }
                triggerGrantFor(first)
            } else {
                autoChainActive.value = false
                allowSettingsChain.value = false
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("mandatory_permission_gate"),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = RemoteNavyDeep,
        bottomBar = {
            Surface(
                color = RemoteNavyCard,
                border = BorderStroke(1.dp, RemoteGlassStroke),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (nextMissing != null) {
                        Button(
                            onClick = {
                                promptedInChain.clear()
                                promptedInChain.add(nextMissing.kind)
                                autoChainActive.value = true
                                allowSettingsChain.value = true
                                pendingSettingsKind.value = if (isSettingsStep(nextMissing.kind)) {
                                    nextMissing.kind
                                } else {
                                    null
                                }
                                triggerGrantFor(nextMissing.kind)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RemoteCyanGlow,
                                contentColor = Color(0xFF031422),
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("grant_next_permission_button"),
                        ) {
                            Icon(
                                imageVector = permissionIcon(nextMissing.kind),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Auto-Grant Next: ${nextMissing.kind.title}",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onRecheckPermissions,
                        border = BorderStroke(1.dp, RemoteGlassStroke),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("recheck_permissions_gate_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            tint = RemoteCyanGlow,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Re-check All Permissions", color = RemoteTextPrimary)
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(RemoteNavyDeep, RemoteNavyMid, RemoteNavyDeep)))
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Pinned Header & Progress Card (never scrolls away while granting permissions)
                GlassNavyCard(
                    borderBrush = Brush.linearGradient(
                        listOf(RemoteCyanGlow.copy(alpha = 0.65f), RemoteElectricBlue.copy(alpha = 0.55f)),
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                WiFiLinkBrandWavesIcon(size = 28.dp)
                                Column {
                                    Text(
                                        text = "All Permissions Required",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = RemoteTextPrimary,
                                        modifier = Modifier.testTag("mandatory_gate_title"),
                                    )
                                    Text(
                                        text = "Grant every required permission to unlock WiFiLink",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RemoteCyanGlow,
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = statusColors.dangerContainer,
                                border = BorderStroke(1.dp, statusColors.danger.copy(alpha = 0.6f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Lock,
                                        contentDescription = "App locked",
                                        tint = statusColors.danger,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = "Locked",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = statusColors.danger,
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Screen Capture remains OFF by default — Accessibility mirroring is used automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = RemoteTextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )

                        LinearProgressIndicator(
                            progress = { grantedCount.toFloat() / totalCount.toFloat() },
                            color = RemoteCyanGlow,
                            trackColor = Color(0x331E293B),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                        )

                        Text(
                            text = "$grantedCount of $totalCount Required Permissions Granted",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            fontFamily = JetBrainsMonoFontFamily,
                            color = if (grantedCount == totalCount) statusColors.healthy else RemoteCyanGlow,
                            modifier = Modifier.testTag("mandatory_gate_progress_text"),
                        )
                    }
                }

                if (summary.hasRevocationWarning) {
                    val revokedNames = summary.revokedPermissions.joinToString(", ") { it.title }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = statusColors.dangerContainer,
                        border = BorderStroke(1.dp, statusColors.danger.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mandatory_gate_revocation_alert"),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = "Revoked permission alert",
                                tint = statusColors.danger,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Access revoked for: $revokedNames. Re-grant to unlock WiFiLink.",
                                style = MaterialTheme.typography.bodySmall,
                                color = RemoteTextPrimary,
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("mandatory_permission_gate_list"),
                    contentPadding = PaddingValues(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(requiredStates, key = { it.kind.name }) { item ->
                        PermissionChecklistRow(
                            state = item,
                            onAction = {
                                autoChainActive.value = false
                                allowSettingsChain.value = false
                                pendingSettingsKind.value = null
                                promptedInChain.clear()
                                triggerGrantFor(item.kind)
                            },
                        )
                    }
                }
            }
        }
    }
}
