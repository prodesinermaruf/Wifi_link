package com.example.core.model

enum class AccountRole(val label: String) {
    LOGGED_OUT("Guest"),
    NORMAL("Normal Account"),
    ADVANCED("Advanced Account"),
}

data class AuthenticatedUser(
    val username: String,
    val role: AccountRole,
    val createdAtMs: Long,
    val isLocalOnly: Boolean = true,
    val firebaseUid: String? = null,
    val email: String? = null,
    val mobileNumber: String? = null,
    val isGoogleLinked: Boolean = false,
    val isSuperAdmin: Boolean = false,
) {
    val canAccessSpeedHistory: Boolean
        get() = role == AccountRole.NORMAL || role == AccountRole.ADVANCED

    val canAccessRemoteControl: Boolean
        get() = role == AccountRole.ADVANCED

    val canAccessSuperAdmin: Boolean
        get() = role == AccountRole.ADVANCED && isSuperAdmin
}

enum class SpeedTestPhase(val label: String) {
    IDLE("Ready"),
    MEASURING_PING("Measuring Ping & Jitter"),
    MEASURING_DOWNLOAD("Testing Download Speed"),
    MEASURING_UPLOAD("Testing Upload Speed"),
    COMPLETED("Completed"),
    FAILED("Test Failed"),
}

data class LiveSpeedState(
    val phase: SpeedTestPhase = SpeedTestPhase.IDLE,
    val progress: Float = 0f,
    val pingMs: Double? = null,
    val jitterMs: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
    val endpointLabel: String = "speed.cloudflare.com",
    val errorMessage: String? = null,
    val lastMeasuredAtMs: Long? = null,
) {
    val isRunning: Boolean
        get() = phase == SpeedTestPhase.MEASURING_PING ||
            phase == SpeedTestPhase.MEASURING_DOWNLOAD ||
            phase == SpeedTestPhase.MEASURING_UPLOAD
}

data class NetworkDiagnosticsInfo(
    val isInternetAvailable: Boolean = false,
    val isValidatedInternet: Boolean = false,
    val isWifiOrLanConnected: Boolean = false,
    val transportLabel: String = "Checking...",
    val localIpv4: String? = null,
    val interfaceName: String? = null,
    val dnsServers: List<String> = emptyList(),
    val linkDownstreamKbps: Int? = null,
    val linkUpstreamKbps: Int? = null,
    val isMetered: Boolean = false,
    val isDexMode: Boolean = false,
)

data class SpeedEndpointConfig(
    val label: String = "Cloudflare Global Speed",
    val baseUrl: String = DEFAULT_SPEED_TEST_BASE_URL,
) {
    companion object {
        const val DEFAULT_SPEED_TEST_BASE_URL = "https://speed.cloudflare.com"
    }
}
