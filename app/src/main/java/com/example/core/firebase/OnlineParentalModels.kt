package com.example.core.firebase

import androidx.annotation.Keep
import com.example.core.model.DevicePlatform
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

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
}

enum class ParentalCommandStatus {
    PENDING,
    COMPLETED,
    REJECTED,
}

@Keep
@IgnoreExtraProperties
data class UserAccountProfile(
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val mobileNumber: String = "",
    val accountTier: String = OnlineAccountTier.NORMAL.name,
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
    val platform: String = DevicePlatform.ANDROID_PHONE.name,
    val localIp: String = "",
    val hostPort: Int = 0,
    val fingerprint: String = "",
    val online: Boolean = false,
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
    val action: String = ParentalCommandAction.PING_ONLINE.name,
    val status: String = ParentalCommandStatus.PENDING.name,
    val payloadNote: String = "",
    val dailyLimitMinutes: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun actionEnum(): ParentalCommandAction =
        enumValues<ParentalCommandAction>().firstOrNull { it.name == action } ?: ParentalCommandAction.PING_ONLINE

    fun statusEnum(): ParentalCommandStatus =
        enumValues<ParentalCommandStatus>().firstOrNull { it.name == status } ?: ParentalCommandStatus.PENDING
}

data class OnlinePresenceSnapshot(
    val deviceId: String,
    val deviceName: String,
    val platform: DevicePlatform,
    val localIp: String?,
    val hostPort: Int,
    val fingerprint: String,
    val batteryPercent: Int?,
    val activeAppName: String?,
    val downtimeEnabled: Boolean,
    val dailyLimitMinutes: Int,
    val screenLocked: Boolean,
    val accountTier: OnlineAccountTier,
    val mobileNumber: String,
)
