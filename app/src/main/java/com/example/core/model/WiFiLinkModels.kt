package com.example.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class DevicePlatform(val label: String) {
    ANDROID_PHONE("Android Phone"),
    ANDROID_TABLET("Android Tablet"),
    ANDROID_DEX("Samsung DeX"),
    DESKTOP("Desktop"),
}

@Serializable
enum class TrustDuration(val label: String, val durationMs: Long?) {
    ONE_HOUR("1 Hour", 60L * 60L * 1000L),
    TWENTY_FOUR_HOURS("24 Hours", 24L * 60L * 60L * 1000L),
    SEVEN_DAYS("7 Days", 7L * 24L * 60L * 60L * 1000L),
    UNTIL_REVOKED("Infinite (Until Revoked)", null),
}

enum class TrustStatus {
    UNTRUSTED,
    TRUSTED_ACTIVE,
    TRUST_EXPIRED,
    REVOKED,
}

enum class ThemePreference(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
}

enum class StreamQualityPreset(
    val label: String,
    val maxWidth: Int,
    val maxHeight: Int,
    val initialBitrateBps: Int,
    val minBitrateBps: Int,
    val maxBitrateBps: Int,
) {
    AUTO_ADAPTIVE(
        label = "Auto Adaptive",
        maxWidth = 1280,
        maxHeight = 720,
        initialBitrateBps = 6_000_000,
        minBitrateBps = 1_500_000,
        maxBitrateBps = 10_000_000,
    ),
    LOW_LATENCY_720P(
        label = "Low Latency (720p)",
        maxWidth = 1280,
        maxHeight = 720,
        initialBitrateBps = 4_000_000,
        minBitrateBps = 1_200_000,
        maxBitrateBps = 6_000_000,
    ),
    CRISP_1080P(
        label = "Crisp Detail (1080p)",
        maxWidth = 1920,
        maxHeight = 1080,
        initialBitrateBps = 6_500_000,
        minBitrateBps = 2_000_000,
        maxBitrateBps = 12_000_000,
    ),
}

enum class TouchControlMode(val label: String) {
    DIRECT_TOUCH("Direct Touch"),
    TRACKPAD_CURSOR("Trackpad"),
}

data class DiscoveredPeer(
    val peerId: String,
    val deviceName: String,
    val platform: DevicePlatform,
    val host: String,
    val port: Int,
    val fingerprint: String,
    val trustStatus: TrustStatus = TrustStatus.UNTRUSTED,
    val trustExpiresAtMs: Long? = null,
    val lastSeenMs: Long = System.currentTimeMillis(),
)

data class SessionMetrics(
    val peerId: String,
    val peerName: String,
    val peerPlatform: DevicePlatform,
    val peerFingerprint: String,
    val host: String,
    val port: Int,
    val peerAccountName: String? = null,
    val rttMs: Long = 0L,
    val fps: Int = 0,
    val bitrateKbps: Int = 0,
    val streamWidth: Int = 0,
    val streamHeight: Int = 0,
    val tlsProtocol: String = "TLSv1.3",
    val isScreenReceiving: Boolean = false,
    val remoteInputReady: Boolean = false,
    val batteryPercent: Int? = null,
    val activeApp: ActiveAppInfo? = null,
)

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data object Discovering : ConnectionState
    data class Connecting(
        val peerName: String,
        val host: String,
        val attempt: Int = 1,
    ) : ConnectionState

    data class PairingRequired(
        val peerId: String,
        val peerName: String,
        val host: String,
        val port: Int,
        val fingerprint: String,
        val platform: DevicePlatform,
        val pinRequired: Boolean = true,
        val errorMessage: String? = null,
    ) : ConnectionState

    data class AwaitingHostApproval(
        val peerName: String,
        val fingerprint: String,
    ) : ConnectionState

    data class Connected(
        val metrics: SessionMetrics,
    ) : ConnectionState

    data class Reconnecting(
        val peerName: String,
        val attempt: Int,
        val nextRetryInMs: Long,
        val reason: String,
    ) : ConnectionState

    data class Error(
        val message: String,
        val recoverable: Boolean = true,
    ) : ConnectionState
}

data class IncomingPairingRequest(
    val peerId: String,
    val peerName: String,
    val platform: DevicePlatform,
    val fingerprint: String,
    val remoteAddress: String,
    val pinMatched: Boolean,
)

data class NetworkReadiness(
    val isWifiOrLanConnected: Boolean = false,
    val localIpAddress: String? = null,
    val networkLabel: String = "Checking LAN...",
    val isDexMode: Boolean = false,
)

enum class FileTransferDirection {
    UPLOAD,
    DOWNLOAD,
}

data class FileTransferProgress(
    val transferId: String,
    val fileName: String,
    val direction: FileTransferDirection,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val savedLocation: String? = null,
    val isComplete: Boolean = false,
    val errorMessage: String? = null,
)

data class RemoteAudioState(
    val isListening: Boolean = false,
    val hostStreaming: Boolean = false,
    val source: AudioSourceMode = AudioSourceMode.DEVICE_PLAYBACK,
    val isControllerMuted: Boolean = false,
    val isRecording: Boolean = false,
    val recordingFileName: String? = null,
    val recordingDurationMs: Long = 0L,
    val recordingBytes: Long = 0L,
    val liveLevel: Float = 0f,
    val statusMessage: String? = null,
)

data class AudioRecordingItem(
    val name: String,
    val filePath: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val createdAtMs: Long,
)

@Serializable
data class PairingQrPayload(
    val peerId: String,
    val deviceName: String,
    val platform: DevicePlatform,
    val host: String,
    val port: Int,
    val fingerprint: String,
    val pin: String,
) {
    fun toUriString(): String {
        val encodedName = java.net.URLEncoder.encode(deviceName, "UTF-8")
        return "wifilink://pair?id=$peerId&name=$encodedName&plat=${platform.name}&host=$host&port=$port&fp=$fingerprint&pin=$pin"
    }

    companion object {
        fun parse(raw: String): PairingQrPayload? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("wifilink://pair?")) return null
            val query = trimmed.substringAfter("wifilink://pair?")
            val params = query.split("&").mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx) to java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
            }.toMap()

            val peerId = params["id"]?.takeIf { it.isNotBlank() } ?: return null
            val name = params["name"]?.takeIf { it.isNotBlank() } ?: "WiFiLink Device"
            val plat = params["plat"]?.let { runCatching { DevicePlatform.valueOf(it) }.getOrNull() }
                ?: DevicePlatform.ANDROID_PHONE
            val host = params["host"]?.takeIf { it.isNotBlank() } ?: return null
            val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val fp = params["fp"]?.takeIf { it.isNotBlank() } ?: return null
            val pin = params["pin"]?.takeIf { it.length == 6 && it.all(Char::isDigit) } ?: return null
            return PairingQrPayload(
                peerId = peerId,
                deviceName = name,
                platform = plat,
                host = host,
                port = port,
                fingerprint = fp,
                pin = pin,
            )
        }
    }
}

sealed interface ManualTargetParseResult {
    data class QrUri(val rawUri: String) : ManualTargetParseResult
    data class HostPort(val host: String, val port: Int) : ManualTargetParseResult
    data object Invalid : ManualTargetParseResult
}

object ManualTargetParser {
    const val DEFAULT_TLS_PORT = 49152

    fun parse(rawInput: String, portInput: String): ManualTargetParseResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ManualTargetParseResult.Invalid
        if (trimmed.startsWith("wifilink://pair?", ignoreCase = true)) {
            return if (PairingQrPayload.parse(trimmed) != null) {
                ManualTargetParseResult.QrUri(trimmed)
            } else {
                ManualTargetParseResult.Invalid
            }
        }

        val strippedScheme = trimmed
            .removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("tcp://")
            .removePrefix("tls://")
            .substringBefore('/')
            .trim()
        if (strippedScheme.isEmpty()) return ManualTargetParseResult.Invalid

        var parsedHost = strippedScheme
        var embeddedPort: Int? = null
        if (strippedScheme.startsWith("[")) {
            val closeIdx = strippedScheme.indexOf(']')
            if (closeIdx > 1) {
                parsedHost = strippedScheme.substring(1, closeIdx).trim()
                val after = strippedScheme.substring(closeIdx + 1)
                if (after.startsWith(":")) {
                    embeddedPort = after.drop(1).toIntOrNull()?.takeIf { it in 1..65535 }
                }
            }
        } else {
            val firstColon = strippedScheme.indexOf(':')
            val lastColon = strippedScheme.lastIndexOf(':')
            if (firstColon > 0 && firstColon == lastColon) {
                val portCandidate = strippedScheme.substring(lastColon + 1).toIntOrNull()
                if (portCandidate != null && portCandidate in 1..65535) {
                    parsedHost = strippedScheme.substring(0, lastColon).trim()
                    embeddedPort = portCandidate
                }
            }
        }

        if (parsedHost.isBlank()) return ManualTargetParseResult.Invalid
        val explicitFieldPort = portInput.trim().toIntOrNull()?.takeIf { it in 1..65535 }
        val resolvedPort = embeddedPort ?: explicitFieldPort ?: DEFAULT_TLS_PORT
        return ManualTargetParseResult.HostPort(host = parsedHost, port = resolvedPort)
    }
}

fun isJpegVideoFrame(flags: Int, data: ByteArray): Boolean {
    return (flags and VideoFramePacket.FLAG_JPEG_IMAGE) != 0 ||
        (data.size >= 2 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte())
}

@Serializable
enum class ConnectionMode(val label: String, val shortLabel: String) {
    AUTO("Auto (LAN + Online)", "Auto"),
    LAN_ONLY("LAN Only (Direct Wi-Fi)", "LAN"),
    ONLINE_ONLY("Online Only (Internet WebRTC)", "Online"),
}

@Serializable
enum class ParentalDeviceRole(val label: String) {
    PARENT("Parent Controller"),
    CHILD("Child Device"),
}

@Serializable
enum class ActiveTransportKind(val label: String) {
    NONE("Disconnected"),
    LAN_MTLS("LAN mTLS (Direct)"),
    ONLINE_WEBRTC("Online WebRTC (DTLS-SRTP)"),
    CLOUD_RELAY("Cloud Signaling Relay"),
}

@Serializable
enum class HybridConnectionQuality(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Poor"),
    OFFLINE("Offline"),
}

data class HybridConnectionDiagnostics(
    val selectedMode: ConnectionMode = ConnectionMode.AUTO,
    val activeTransport: ActiveTransportKind = ActiveTransportKind.NONE,
    val isConnected: Boolean = false,
    val isFallbackInProgress: Boolean = false,
    val iceState: String = "IDLE",
    val quality: HybridConnectionQuality = HybridConnectionQuality.OFFLINE,
    val latencyMs: Long = -1L,
    val networkType: String = "UNKNOWN",
    val targetDeviceId: String? = null,
    val targetDeviceName: String? = null,
    val usingTurnRelay: Boolean = false,
    val rtdbActive: Boolean = false,
    val lastSyncEpochMs: Long = 0L,
    val statusDetail: String = "Ready",
)
