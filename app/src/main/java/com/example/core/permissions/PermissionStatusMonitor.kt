package com.example.core.permissions

import android.Manifest
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.core.data.PreferencesRepository
import com.example.core.model.ManagedPermissionState
import com.example.core.model.PermissionGrantStatus
import com.example.core.model.PermissionSetupSummary
import com.example.core.model.WiFiLinkPermissionKind
import com.example.host.AccessibilityBridge
import com.example.host.HostForegroundService
import com.example.host.RemoteInputAccessibilityService
import com.example.host.WiFiLinkDeviceAdminReceiver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface PermissionSystemInspector {
    fun isGranted(kind: WiFiLinkPermissionKind): Boolean
}

class AndroidPermissionSystemInspector(
    private val context: Context,
) : PermissionSystemInspector {
    override fun isGranted(kind: WiFiLinkPermissionKind): Boolean {
        return when (kind) {
            WiFiLinkPermissionKind.NOTIFICATIONS -> {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
            }
            WiFiLinkPermissionKind.CAMERA -> {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            }
            WiFiLinkPermissionKind.ACCESSIBILITY -> {
                AccessibilityBridge.isServiceEnabled.value || isAccessibilityEnabledInSettings()
            }
            WiFiLinkPermissionKind.MICROPHONE -> {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
            }
            WiFiLinkPermissionKind.USAGE_STATS -> {
                hasUsageStatsPermission()
            }
            WiFiLinkPermissionKind.SCREEN_CAPTURE -> {
                HostForegroundService.isSharingScreen.value
            }
            WiFiLinkPermissionKind.DEVICE_ADMIN -> {
                isDeviceAdminActive()
            }
            WiFiLinkPermissionKind.ALL_FILES_ACCESS -> {
                com.example.host.DeviceManagementHelper.hasAllFilesAccess(context)
            }
        }
    }

    private fun isDeviceAdminActive(): Boolean {
        return runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            val admin = ComponentName(context, WiFiLinkDeviceAdminReceiver::class.java)
            dpm.isAdminActive(admin) ||
                dpm.isDeviceOwnerApp(context.packageName) ||
                dpm.isProfileOwnerApp(context.packageName)
        }.getOrDefault(false)
    }

    private fun isAccessibilityEnabledInSettings(): Boolean {
        return runCatching {
            val enabled = Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0,
            ) == 1
            if (!enabled) return false
            val expectedComponent = ComponentName(context, RemoteInputAccessibilityService::class.java)
            val flattened = expectedComponent.flattenToString()
            val shortFlattened = expectedComponent.flattenToShortString()
            val services = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            services.split(':').any {
                it.equals(flattened, ignoreCase = true) ||
                    it.equals(shortFlattened, ignoreCase = true)
            }
        }.getOrDefault(false)
    }

    private fun hasUsageStatsPermission(): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }
}

class PermissionStatusMonitor(
    private val preferencesRepository: PreferencesRepository,
    private val inspector: PermissionSystemInspector,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private val _summary = MutableStateFlow(PermissionSetupSummary())
    val summary: StateFlow<PermissionSetupSummary> = _summary.asStateFlow()

    suspend fun recheckPermissions(): PermissionSetupSummary = withContext(ioDispatcher) {
        mutex.withLock {
            val now = clockMs()
            val setupCompleted = preferencesRepository.isPermissionSetupCompleted()
            val everGranted = preferencesRepository.getEverGrantedPermissions().toMutableSet()

            val newlyGranted = mutableSetOf<String>()
            val revokedList = mutableListOf<WiFiLinkPermissionKind>()

            val states = WiFiLinkPermissionKind.entries.map { kind ->
                val granted = inspector.isGranted(kind)
                val status = if (granted) {
                    if (!kind.isSessionBased && everGranted.add(kind.name)) {
                        newlyGranted += kind.name
                    }
                    PermissionGrantStatus.GRANTED
                } else {
                    if (!kind.isSessionBased && kind.name in everGranted) {
                        revokedList += kind
                        PermissionGrantStatus.REVOKED
                    } else if (setupCompleted && !kind.isSessionBased) {
                        PermissionGrantStatus.DENIED
                    } else {
                        PermissionGrantStatus.NOT_REQUESTED
                    }
                }

                ManagedPermissionState(
                    kind = kind,
                    status = status,
                    lastCheckedMs = now,
                    actionHint = actionHintFor(kind, status),
                )
            }

            if (newlyGranted.isNotEmpty()) {
                preferencesRepository.addEverGrantedPermissions(newlyGranted)
            }

            val allRequiredGranted = states.filter { it.kind.isRequiredToOpenApp }.all { it.isGranted }
            val finalSetupCompleted = if (allRequiredGranted && !setupCompleted) {
                preferencesRepository.setPermissionSetupCompleted(true)
                true
            } else {
                setupCompleted
            }

            val updated = PermissionSetupSummary(
                states = states,
                setupAcknowledged = finalSetupCompleted,
                revokedPermissions = revokedList,
                lastRecheckedMs = now,
            )
            _summary.value = updated
            updated
        }
    }

    suspend fun markSetupCompleted(): PermissionSetupSummary = withContext(ioDispatcher) {
        preferencesRepository.setPermissionSetupCompleted(true)
        recheckPermissions()
    }

    suspend fun acknowledgeRevocations(): PermissionSetupSummary = withContext(ioDispatcher) {
        mutex.withLock {
            val currentRevoked = _summary.value.revokedPermissions.map { it.name }.toSet()
            if (currentRevoked.isNotEmpty()) {
                preferencesRepository.removeEverGrantedPermissions(currentRevoked)
            }
        }
        recheckPermissions()
    }

    private fun actionHintFor(kind: WiFiLinkPermissionKind, status: PermissionGrantStatus): String {
        return when (status) {
            PermissionGrantStatus.GRANTED -> if (kind.isSessionBased) {
                "Active capture session"
            } else {
                "Granted & saved"
            }
            PermissionGrantStatus.REVOKED -> "Permission was revoked or reset by Android — tap to re-enable"
            PermissionGrantStatus.DENIED,
            PermissionGrantStatus.NOT_REQUESTED -> when (kind) {
                WiFiLinkPermissionKind.NOTIFICATIONS -> "Allow Notifications"
                WiFiLinkPermissionKind.CAMERA -> "Grant Camera"
                WiFiLinkPermissionKind.USAGE_STATS -> "Open Usage Access"
                WiFiLinkPermissionKind.ACCESSIBILITY -> "Open Accessibility"
                WiFiLinkPermissionKind.MICROPHONE -> "Grant Audio / Mic"
                WiFiLinkPermissionKind.SCREEN_CAPTURE -> "Off (Using Accessibility)"
                WiFiLinkPermissionKind.DEVICE_ADMIN -> "Activate Device Admin"
                WiFiLinkPermissionKind.ALL_FILES_ACCESS -> "Allow All Files Access"
            }
        }
    }
}
