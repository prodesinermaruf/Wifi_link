package com.example.core.model

import kotlinx.serialization.Serializable

enum class WiFiLinkPermissionKind(
    val title: String,
    val whyNeeded: String,
    val isRequiredForHost: Boolean,
    val isSessionBased: Boolean,
    val isRequiredToOpenApp: Boolean,
) {
    NOTIFICATIONS(
        title = "Host & Sharing Notifications",
        whyNeeded = "Displays the mandatory visible notification when sharing your screen or listening for trusted controllers.",
        isRequiredForHost = true,
        isSessionBased = false,
        isRequiredToOpenApp = true,
    ),
    CAMERA(
        title = "QR Code Pairing Camera",
        whyNeeded = "Required to scan pairing QR codes and verify trusted TLS device identities.",
        isRequiredForHost = false,
        isSessionBased = false,
        isRequiredToOpenApp = true,
    ),
    USAGE_STATS(
        title = "App Usage Access (Foreground App Detection)",
        whyNeeded = "Required to identify the currently active foreground app name, activity, and icon across apps.",
        isRequiredForHost = true,
        isSessionBased = false,
        isRequiredToOpenApp = true,
    ),
    ACCESSIBILITY(
        title = "Remote Input Accessibility Service",
        whyNeeded = "Required by Android so an authorized controller can send taps, scrolling, text, and navigation across supported apps.",
        isRequiredForHost = true,
        isSessionBased = false,
        isRequiredToOpenApp = true,
    ),
    MICROPHONE(
        title = "Device Audio & Microphone Capture",
        whyNeeded = "Required for Real-Time Audio streaming, device playback capture, and audio recording.",
        isRequiredForHost = true,
        isSessionBased = false,
        isRequiredToOpenApp = true,
    ),
    SCREEN_CAPTURE(
        title = "Screen Capture Permission (Off)",
        whyNeeded = "Turned off — WiFiLink uses Accessibility Screen Mirroring automatically so Advanced Accounts can view and control the screen without the system screen-capture popup.",
        isRequiredForHost = false,
        isSessionBased = true,
        isRequiredToOpenApp = false,
    ),
    DEVICE_ADMIN(
        title = "Device Administrator",
        whyNeeded = "Required to activate Android Device Administrator for WiFiLink so background services stay protected and Device Owner auto-permissions work when provisioned.",
        isRequiredForHost = false,
        isSessionBased = false,
        isRequiredToOpenApp = true,
    ),
    ALL_FILES_ACCESS(
        title = "All Files Access (File Manager)",
        whyNeeded = "Required so WiFiLink works as a full device file manager across Internal Storage, Downloads, Photos, Documents, and APKs.",
        isRequiredForHost = true,
        isSessionBased = false,
        isRequiredToOpenApp = true,
    ),
}

enum class PermissionGrantStatus(val label: String) {
    GRANTED("Granted"),
    NOT_REQUESTED("Required"),
    DENIED("Denied"),
    REVOKED("Revoked / Reset"),
}

data class ManagedPermissionState(
    val kind: WiFiLinkPermissionKind,
    val status: PermissionGrantStatus,
    val lastCheckedMs: Long,
    val actionHint: String,
) {
    val isGranted: Boolean
        get() = status == PermissionGrantStatus.GRANTED
}

data class PermissionSetupSummary(
    val states: List<ManagedPermissionState> = emptyList(),
    val setupAcknowledged: Boolean = false,
    val revokedPermissions: List<WiFiLinkPermissionKind> = emptyList(),
    val lastRecheckedMs: Long = 0L,
) {
    val hasRevocationWarning: Boolean
        get() = revokedPermissions.isNotEmpty()

    val persistentStates: List<ManagedPermissionState>
        get() = states.filterNot { it.kind.isSessionBased }

    val requiredToOpenStates: List<ManagedPermissionState>
        get() = states.filter { it.kind.isRequiredToOpenApp }

    val missingRequiredPermissions: List<ManagedPermissionState>
        get() = requiredToOpenStates.filterNot { it.isGranted }

    val allRequiredPermissionsGranted: Boolean
        get() = lastRecheckedMs > 0L &&
            requiredToOpenStates.isNotEmpty() &&
            requiredToOpenStates.all { it.isGranted }

    val grantedPersistentCount: Int
        get() = persistentStates.count { it.isGranted }

    val totalPersistentCount: Int
        get() = persistentStates.size

    fun stateFor(kind: WiFiLinkPermissionKind): ManagedPermissionState? =
        states.firstOrNull { it.kind == kind }
}

@Serializable
enum class AppControlSupport(val label: String) {
    SUPPORTED_FULL_CONTROL("Remote Control Ready"),
    SUPPORTED_NATIVE_DESKTOP("Native Desktop Control"),
    DETECTED_PROTECTED("Detected · Protected System UI"),
    DETECTED_UNSUPPORTED("Detected Only · Control Off"),
}

@Serializable
data class ActiveAppInfo(
    val packageName: String,
    val appName: String,
    val activityName: String? = null,
    val appIconBase64: String? = null,
    val controlSupport: AppControlSupport = AppControlSupport.DETECTED_UNSUPPORTED,
    val controlNote: String = "",
    val detectedVia: String = "Accessibility",
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val canInjectInput: Boolean
        get() = controlSupport == AppControlSupport.SUPPORTED_FULL_CONTROL ||
            controlSupport == AppControlSupport.SUPPORTED_NATIVE_DESKTOP

    val shortActivityName: String?
        get() = activityName?.let { raw ->
            val lastDot = raw.lastIndexOf('.')
            if (lastDot >= 0 && lastDot < raw.length - 1) raw.substring(lastDot) else raw
        }
}
