package com.example.core.firebase

import androidx.annotation.Keep
import com.example.core.model.ConnectionMode
import com.example.core.model.DevicePlatform
import com.example.core.model.HybridConnectionQuality
import com.example.core.model.ParentalDeviceRole
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.serialization.Serializable

enum class OnlineAccountTier {
    NORMAL,
    ADVANCED,
}

enum class ParentalCommandAction(val label: String) {
    LOCK_DEVICE("Lock Screen"),
    WAKE_SCREEN("Wake Screen"),
    ENABLE_DOWNTIME("Enable Downtime"),
    DISABLE_DOWNTIME("Disable Downtime"),
    SYNC_POLICY("Sync Policy"),
    PING_ONLINE("Ping Device"),
    APPROVE_PAIRING("Approve Pairing"),
    REVOKE_DEVICE("Revoke Device"),
    START_REMOTE_SESSION("Start Remote Session"),
    STOP_REMOTE_SESSION("Stop Remote Session"),
    SYNC_FILES_BOOKMARK("Open Storage Bookmark"),
    START_CAMERA_BACK("Remote Camera (Back)"),
    START_CAMERA_FRONT("Remote Camera (Front)"),
    STOP_CAMERA("Stop Camera"),
}

enum class ParentalCommandStatus {
    PENDING,
    COMPLETED,
    REJECTED,
}

enum class WebRtcSessionStatus {
    OFFERED,
    ANSWERED,
    CONNECTED,
    CLOSED,
    EXPIRED,
}

@Serializable
data class WebRtcIceCandidateDto(
    val sdpMid: String,
    val sdpMLineIndex: Int,
    val candidate: String,
)

@Keep
@IgnoreExtraProperties
data class UserAccountProfile(
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val mobileNumber: String = "",
    val accountTier: String = OnlineAccountTier.NORMAL.name,
    val advancedPasswordSalt: String = "",
    val advancedPasswordHash: String = "",
    val superAdminEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun tierEnum(): OnlineAccountTier =
        enumValues<OnlineAccountTier>().firstOrNull { it.name == accountTier } ?: OnlineAccountTier.NORMAL
}

@Keep
@IgnoreExtraProperties
data class OnlineDeviceNode(
    val userId: String = "",
    val email: String = "",
    val mobileNumber: String = "",
    val accountTier: String = OnlineAccountTier.NORMAL.name,
    val deviceId: String = "",
    val deviceName: String = "",
    val deviceRole: String = ParentalDeviceRole.PARENT.name,
    val pairingApproved: Boolean = true,
    val revoked: Boolean = false,
    val credentialVersion: Int = 1,
    val platform: String = DevicePlatform.ANDROID_PHONE.name,
    val localIp: String = "",
    val hostPort: Int = 0,
    val fingerprint: String = "",
    val fcmToken: String = "",
    val networkType: String = "UNKNOWN",
    val connectionMode: String = ConnectionMode.AUTO.name,
    val latencyMs: Int = -1,
    val connectionQuality: String = HybridConnectionQuality.OFFLINE.name,
    val screenTimeTodayMinutes: Int = 0,
    val osVersion: String = "",
    val online: Boolean = false,
    @get:PropertyName("isSyncedLanPeer")
    val isSyncedLanPeer: Boolean = false,
    val batteryPercent: Int = -1,
    val activeAppName: String = "",
    val downtimeEnabled: Boolean = false,
    val dailyLimitMinutes: Int = 0,
    val screenLocked: Boolean = false,
    @ServerTimestamp val lastSeenAt: Timestamp? = null,
) {
    fun platformEnum(): DevicePlatform =
        enumValues<DevicePlatform>().firstOrNull { it.name == platform } ?: DevicePlatform.ANDROID_PHONE

    fun tierEnum(): OnlineAccountTier =
        enumValues<OnlineAccountTier>().firstOrNull { it.name == accountTier } ?: OnlineAccountTier.NORMAL

    fun roleEnum(): ParentalDeviceRole =
        enumValues<ParentalDeviceRole>().firstOrNull { it.name == deviceRole } ?: ParentalDeviceRole.PARENT

    fun qualityEnum(): HybridConnectionQuality =
        enumValues<HybridConnectionQuality>().firstOrNull { it.name == connectionQuality }
            ?: if (online) HybridConnectionQuality.GOOD else HybridConnectionQuality.OFFLINE

    fun connectionModeEnum(): ConnectionMode =
        enumValues<ConnectionMode>().firstOrNull { it.name == connectionMode } ?: ConnectionMode.AUTO
}

@Keep
@IgnoreExtraProperties
data class OnlineParentalCommand(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val mobileNumber: String = "",
    val targetDeviceId: String = "",
    val senderDeviceId: String = "",
    val senderRole: String = ParentalDeviceRole.PARENT.name,
    val action: String = ParentalCommandAction.PING_ONLINE.name,
    val status: String = ParentalCommandStatus.PENDING.name,
    val payloadNote: String = "",
    val dailyLimitMinutes: Int = 0,
    val expiresAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun actionEnum(): ParentalCommandAction =
        enumValues<ParentalCommandAction>().firstOrNull { it.name == action } ?: ParentalCommandAction.PING_ONLINE

    fun statusEnum(): ParentalCommandStatus =
        enumValues<ParentalCommandStatus>().firstOrNull { it.name == status } ?: ParentalCommandStatus.PENDING
}

@Keep
@IgnoreExtraProperties
data class GlobalSuperAdminCommand(
    @DocumentId val id: String = "",
    val targetUserId: String = "",
    val targetDeviceId: String = "",
    val senderUserId: String = "",
    val senderEmail: String = "",
    val senderDeviceId: String = "",
    val senderRole: String = "SUPER_ADMIN",
    val action: String = ParentalCommandAction.PING_ONLINE.name,
    val status: String = ParentalCommandStatus.PENDING.name,
    val payloadNote: String = "",
    val dailyLimitMinutes: Int = 0,
    val expiresAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun actionEnum(): ParentalCommandAction =
        enumValues<ParentalCommandAction>().firstOrNull { it.name == action } ?: ParentalCommandAction.PING_ONLINE

    fun statusEnum(): ParentalCommandStatus =
        enumValues<ParentalCommandStatus>().firstOrNull { it.name == status } ?: ParentalCommandStatus.PENDING
}

@Keep
@IgnoreExtraProperties
data class WebRtcSessionDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val parentDeviceId: String = "",
    val childDeviceId: String = "",
    val sessionTokenHash: String = "",
    val status: String = WebRtcSessionStatus.OFFERED.name,
    val sdpOffer: String = "",
    val sdpAnswer: String = "",
    val parentIceCandidates: List<String> = emptyList(),
    val childIceCandidates: List<String> = emptyList(),
    val transportQuality: String = HybridConnectionQuality.GOOD.name,
    val expiresAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun statusEnum(): WebRtcSessionStatus =
        enumValues<WebRtcSessionStatus>().firstOrNull { it.name == status } ?: WebRtcSessionStatus.OFFERED
}

@Keep
@IgnoreExtraProperties
data class AuditLogEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val eventType: String = "",
    val actorDeviceId: String = "",
    val targetDeviceId: String = "",
    val transportMode: String = "SYSTEM",
    val details: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
)

data class OnlinePresenceSnapshot(
    val deviceId: String,
    val deviceName: String,
    val deviceRole: ParentalDeviceRole,
    val pairingApproved: Boolean = true,
    val revoked: Boolean = false,
    val credentialVersion: Int = 1,
    val platform: DevicePlatform,
    val localIp: String?,
    val hostPort: Int,
    val fingerprint: String,
    val fcmToken: String? = null,
    val networkType: String = "UNKNOWN",
    val connectionMode: ConnectionMode = ConnectionMode.AUTO,
    val latencyMs: Int = -1,
    val connectionQuality: HybridConnectionQuality = HybridConnectionQuality.GOOD,
    val screenTimeTodayMinutes: Int = 0,
    val osVersion: String = "",
    val batteryPercent: Int?,
    val activeAppName: String?,
    val downtimeEnabled: Boolean,
    val dailyLimitMinutes: Int,
    val screenLocked: Boolean,
    val accountTier: OnlineAccountTier,
    val mobileNumber: String,
    val isSyncedLanPeer: Boolean = false,
)
