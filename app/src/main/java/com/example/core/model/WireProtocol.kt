package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException

@Serializable
enum class SystemActionType {
    BACK,
    HOME,
    RECENTS,
    LOCK_SCREEN,
    WAKE_SCREEN,
    NOTIFICATIONS,
    POWER_DIALOG,
    VOLUME_UP,
    VOLUME_DOWN,
    VOLUME_MUTE,
}

@Serializable
enum class AudioSourceMode(val label: String) {
    DEVICE_PLAYBACK("Device Audio"),
    MICROPHONE("Microphone"),
}

@Serializable
enum class KeyEventAction {
    DOWN,
    UP,
    CLICK,
}

@Serializable
enum class TouchPointerAction {
    DOWN,
    MOVE,
    UP,
    CANCEL,
}

@Serializable
sealed interface ControlMessage {
    @Serializable
    @SerialName("hello")
    data class Hello(
        val peerId: String,
        val deviceName: String,
        val platform: DevicePlatform,
        val fingerprint: String,
        val nonce: String,
        val protocolVersion: Int = 1,
        val accountName: String? = null,
        val accountEmail: String? = null,
        val accountMobile: String? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("auth_proof")
    data class AuthProof(
        val peerId: String,
        val signatureBase64: String,
        val pinCode: String? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("auth_result")
    data class AuthResult(
        val accepted: Boolean,
        val awaitingUserApproval: Boolean = false,
        val reason: String? = null,
        val trustExpiresAtMs: Long? = null,
        val hostScreenSharing: Boolean = false,
        val hostRemoteControlReady: Boolean = false,
        val batteryPercent: Int? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("ping")
    data class HeartbeatPing(
        val seq: Long,
        val sentAtMs: Long,
    ) : ControlMessage

    @Serializable
    @SerialName("pong")
    data class HeartbeatPong(
        val seq: Long,
        val echoedSentAtMs: Long,
        val hostScreenSharing: Boolean,
        val hostRemoteControlReady: Boolean,
        val batteryPercent: Int? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("stream_control")
    data class StreamControl(
        val requestKeyframe: Boolean = false,
        val targetBitrateBps: Int? = null,
        val maxWidth: Int? = null,
        val maxHeight: Int? = null,
        val requestHighFpsCapture: Boolean = false,
        val preferFastUiMirror: Boolean? = null,
        val monitorIndex: Int? = null,
        val targetFps: Int? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("stream_status")
    data class StreamStatus(
        val active: Boolean,
        val width: Int = 0,
        val height: Int = 0,
        val rotation: Int = 0,
        val bitrateBps: Int = 0,
        val message: String? = null,
        val isHostScreenOff: Boolean = false,
        val isHostLocked: Boolean = false,
    ) : ControlMessage

    @Serializable
    @SerialName("audio_control")
    data class AudioStreamControl(
        val enabled: Boolean,
        val source: AudioSourceMode = AudioSourceMode.DEVICE_PLAYBACK,
    ) : ControlMessage

    @Serializable
    @SerialName("audio_status")
    data class AudioStreamStatus(
        val active: Boolean,
        val source: AudioSourceMode = AudioSourceMode.DEVICE_PLAYBACK,
        val sampleRateHz: Int = 24_000,
        val channels: Int = 1,
        val message: String? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("camera_control")
    data class CameraStreamControl(
        val enabled: Boolean,
        val useFrontCamera: Boolean = false,
    ) : ControlMessage

    @Serializable
    @SerialName("camera_status")
    data class CameraStreamStatus(
        val active: Boolean,
        val useFrontCamera: Boolean = false,
        val message: String? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("input_tap")
    data class InputTap(
        val xNorm: Float,
        val yNorm: Float,
        val button: Int = 1, // 1=primary/left, 2=secondary/right, 3=middle
        val longPress: Boolean = false,
        val clickCount: Int = 1,
    ) : ControlMessage

    @Serializable
    @SerialName("input_touch")
    data class InputTouch(
        val action: TouchPointerAction,
        val xNorm: Float,
        val yNorm: Float,
        val pointerId: Int = 0,
        val eventTimeMs: Long = 0L,
    ) : ControlMessage

    @Serializable
    @SerialName("input_move")
    data class InputMove(
        val xNorm: Float,
        val yNorm: Float,
        val buttonsMask: Int = 0,
    ) : ControlMessage

    @Serializable
    @SerialName("input_drag")
    data class InputDrag(
        val startXNorm: Float,
        val startYNorm: Float,
        val endXNorm: Float,
        val endYNorm: Float,
        val durationMs: Long = 220L,
    ) : ControlMessage

    @Serializable
    @SerialName("input_scroll")
    data class InputScroll(
        val xNorm: Float,
        val yNorm: Float,
        val deltaXNorm: Float,
        val deltaYNorm: Float,
    ) : ControlMessage

    @Serializable
    @SerialName("input_key")
    data class InputKey(
        val keyCode: Int,
        val metaState: Int = 0,
        val action: KeyEventAction = KeyEventAction.CLICK,
    ) : ControlMessage

    @Serializable
    @SerialName("input_text")
    data class InputText(
        val text: String,
    ) : ControlMessage

    @Serializable
    @SerialName("input_system")
    data class InputSystemAction(
        val action: SystemActionType,
    ) : ControlMessage

    @Serializable
    @SerialName("active_app_status")
    data class ActiveAppStatus(
        val packageName: String,
        val appName: String,
        val activityName: String? = null,
        val appIconBase64: String? = null,
        val controlSupport: AppControlSupport = AppControlSupport.DETECTED_UNSUPPORTED,
        val controlNote: String = "",
        val detectedVia: String = "Accessibility",
        val updatedAtMs: Long = System.currentTimeMillis(),
    ) : ControlMessage

    @Serializable
    @SerialName("file_list_request")
    data class FileListRequest(
        val relativePath: String = "",
    ) : ControlMessage

    @Serializable
    @SerialName("file_list_response")
    data class FileListResponse(
        val relativePath: String,
        val entries: List<RemoteFileEntry> = emptyList(),
        val error: String? = null,
        val rootLabel: String = "Internal Storage",
        val isInternalStorage: Boolean = false,
        val freeBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val storageRootPath: String? = null,
        val bookmarks: List<BookmarkFolder> = emptyList(),
    ) : ControlMessage

    @Serializable
    @SerialName("file_action_request")
    data class FileActionRequest(
        val action: RemoteFileAction,
        val relativePath: String,
        val argument: String? = null,
        val destinationPath: String? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("file_preview_response")
    data class FilePreviewResponse(
        val relativePath: String,
        val fileName: String,
        val textPreview: String? = null,
        val imageBase64: String? = null,
        val mimeType: String? = null,
        val sizeBytes: Long = 0L,
        val error: String? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("file_download_request")
    data class FileDownloadRequest(
        val relativePath: String,
    ) : ControlMessage

    @Serializable
    @SerialName("file_transfer_start")
    data class FileTransferStart(
        val transferId: String,
        val fileName: String,
        val destinationDirPath: String = "",
        val totalBytes: Long = 0L,
        val mimeType: String? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("file_transfer_chunk")
    data class FileTransferChunk(
        val transferId: String,
        val chunkIndex: Int,
        val dataBase64: String,
    ) : ControlMessage

    @Serializable
    @SerialName("file_transfer_complete")
    data class FileTransferComplete(
        val transferId: String,
        val success: Boolean,
        val error: String? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("installed_apps_request")
    data object InstalledAppsRequest : ControlMessage

    @Serializable
    @SerialName("installed_apps_response")
    data class InstalledAppsResponse(
        val apps: List<InstalledAppSummary> = emptyList(),
    ) : ControlMessage

    @Serializable
    @SerialName("launch_app_request")
    data class LaunchAppRequest(
        val packageName: String,
    ) : ControlMessage

    @Serializable
    @SerialName("screen_time_policy")
    data class ScreenTimePolicy(
        val dailyLimitMinutes: Int,
        val downtimeEnabled: Boolean,
        val blockedPackages: List<String> = emptyList(),
    ) : ControlMessage

    @Serializable
    @SerialName("file_search_request")
    data class FileSearchRequest(
        val query: String,
        val relativePath: String = "",
        val bookmarkId: String? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("file_transfer_cancel")
    data class FileTransferCancel(
        val transferId: String,
    ) : ControlMessage

    @Serializable
    @SerialName("system_info_request")
    data object SystemInfoRequest : ControlMessage

    @Serializable
    @SerialName("system_info_response")
    data class SystemInfoResponse(
        val hostname: String = "",
        val distro: String = "",
        val osVersion: String = "",
        val kernelVersion: String = "",
        val cpuPercent: Float = 0f,
        val cpuCores: Int = 1,
        val ramUsedBytes: Long = 0L,
        val ramTotalBytes: Long = 0L,
        val diskUsedBytes: Long = 0L,
        val diskTotalBytes: Long = 0L,
        val batteryPercent: Int? = null,
        val isCharging: Boolean = false,
        val wifiSsid: String? = null,
        val interfaceName: String? = null,
        val ipAddresses: List<String> = emptyList(),
        val uptimeSeconds: Long = 0L,
        val monitors: List<DisplayMonitorInfo> = emptyList(),
        val runningAppsCount: Int = 0,
        val captureBackend: String = "",
        val inputBackend: String = "",
    ) : ControlMessage

    @Serializable
    @SerialName("window_list_request")
    data object WindowListRequest : ControlMessage

    @Serializable
    @SerialName("window_list_response")
    data class WindowListResponse(
        val windows: List<DesktopWindowSummary> = emptyList(),
    ) : ControlMessage

    @Serializable
    @SerialName("window_action_request")
    data class WindowActionRequest(
        val action: WindowControlAction,
        val windowId: String,
    ) : ControlMessage

    @Serializable
    @SerialName("process_list_request")
    data object ProcessListRequest : ControlMessage

    @Serializable
    @SerialName("process_list_response")
    data class ProcessListResponse(
        val processes: List<DesktopProcessSummary> = emptyList(),
    ) : ControlMessage

    @Serializable
    @SerialName("permission_policy_status")
    data class PermissionPolicyStatus(
        val allowScreenShare: Boolean = true,
        val allowRemoteInput: Boolean = true,
        val allowFileAccess: Boolean = true,
        val allowAppControl: Boolean = true,
        val sessionLocked: Boolean = false,
    ) : ControlMessage

    @Serializable
    @SerialName("permission_policy_update")
    data class PermissionPolicyUpdate(
        val allowScreenShare: Boolean? = null,
        val allowRemoteInput: Boolean? = null,
        val allowFileAccess: Boolean? = null,
        val allowAppControl: Boolean? = null,
        val sessionLocked: Boolean? = null,
    ) : ControlMessage

    @Serializable
    @SerialName("disconnect_all")
    data class DisconnectAllNotice(
        val reason: String = "Disconnected all devices by user",
    ) : ControlMessage

    @Serializable
    @SerialName("disconnect")
    data class DisconnectNotice(
        val reason: String,
        val revoked: Boolean = false,
    ) : ControlMessage
}

@Serializable
enum class RemoteFileAction {
    PREVIEW_TEXT,
    CREATE_FOLDER,
    CREATE_NOTE,
    RENAME,
    COPY,
    MOVE,
    DELETE,
}

@Serializable
enum class WindowControlAction {
    FOCUS,
    MINIMIZE,
    MAXIMIZE,
    CLOSE,
}

@Serializable
data class BookmarkFolder(
    val id: String,
    val label: String,
    val relativePath: String,
)

@Serializable
data class DisplayMonitorInfo(
    val index: Int,
    val name: String,
    val width: Int,
    val height: Int,
    val isPrimary: Boolean = false,
)

@Serializable
data class DesktopWindowSummary(
    val windowId: String,
    val title: String,
    val appName: String = "",
    val pid: Int = 0,
    val isMinimized: Boolean = false,
    val isMaximized: Boolean = false,
    val isActive: Boolean = false,
)

@Serializable
data class DesktopProcessSummary(
    val pid: Int,
    val name: String,
    val cpuPercent: Float = 0f,
    val memoryBytes: Long = 0L,
    val command: String = "",
)

@Serializable
data class RemoteFileEntry(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String? = null,
)

@Serializable
data class InstalledAppSummary(
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean = false,
    val dailyMinutesUsed: Int = 0,
)

data class VideoFramePacket(
    val flags: Int,
    val ptsUs: Long,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val data: ByteArray,
) {
    companion object {
        const val FLAG_JPEG_IMAGE: Int = 1 shl 16
    }
}

data class AudioFramePacket(
    val ptsUs: Long,
    val sampleRateHz: Int,
    val channels: Int,
    val data: ByteArray,
)

sealed interface WirePacket {
    data class Control(val message: ControlMessage) : WirePacket
    data class Video(val frame: VideoFramePacket) : WirePacket
    data class Audio(val frame: AudioFramePacket) : WirePacket
}

object WireCodec {
    private const val MAGIC = 0x574C // "WL"
    private const val TYPE_CONTROL: Byte = 0x01
    private const val TYPE_VIDEO: Byte = 0x02
    private const val TYPE_AUDIO: Byte = 0x03
    private const val MAX_PACKET_BYTES = 8 * 1024 * 1024

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    fun writeControl(out: DataOutputStream, message: ControlMessage) {
        val bytes = json.encodeToString(ControlMessage.serializer(), message).encodeToByteArray()
        out.writeShort(MAGIC)
        out.writeByte(TYPE_CONTROL.toInt())
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    fun writeVideoFrame(out: DataOutputStream, frame: VideoFramePacket) {
        out.writeShort(MAGIC)
        out.writeByte(TYPE_VIDEO.toInt())
        out.writeInt(frame.flags)
        out.writeLong(frame.ptsUs)
        out.writeShort(frame.width)
        out.writeShort(frame.height)
        out.writeByte(frame.rotation)
        out.writeInt(frame.data.size)
        out.write(frame.data)
        out.flush()
    }

    fun writeAudioFrame(out: DataOutputStream, frame: AudioFramePacket) {
        out.writeShort(MAGIC)
        out.writeByte(TYPE_AUDIO.toInt())
        out.writeLong(frame.ptsUs)
        out.writeInt(frame.sampleRateHz)
        out.writeByte(frame.channels)
        out.writeInt(frame.data.size)
        out.write(frame.data)
        out.flush()
    }

    fun readPacket(input: DataInputStream): WirePacket {
        val magic = input.readUnsignedShort()
        if (magic != MAGIC) {
            throw IOException("Invalid WiFiLink wire magic: 0x${magic.toString(16)}")
        }
        return when (val type = input.readByte()) {
            TYPE_CONTROL -> {
                val len = input.readInt()
                if (len <= 0 || len > MAX_PACKET_BYTES) {
                    throw IOException("Invalid control payload length: $len")
                }
                val bytes = ByteArray(len)
                input.readFully(bytes)
                val msg = json.decodeFromString(ControlMessage.serializer(), bytes.decodeToString())
                WirePacket.Control(msg)
            }
            TYPE_VIDEO -> {
                val flags = input.readInt()
                val ptsUs = input.readLong()
                val width = input.readUnsignedShort()
                val height = input.readUnsignedShort()
                val rotation = input.readUnsignedByte()
                val len = input.readInt()
                if (len < 0 || len > MAX_PACKET_BYTES) {
                    throw IOException("Invalid video payload length: $len")
                }
                val data = ByteArray(len)
                input.readFully(data)
                WirePacket.Video(
                    VideoFramePacket(
                        flags = flags,
                        ptsUs = ptsUs,
                        width = width,
                        height = height,
                        rotation = rotation,
                        data = data,
                    )
                )
            }
            TYPE_AUDIO -> {
                val ptsUs = input.readLong()
                val sampleRateHz = input.readInt()
                val channels = input.readUnsignedByte()
                val len = input.readInt()
                if (len < 0 || len > MAX_PACKET_BYTES) {
                    throw IOException("Invalid audio payload length: $len")
                }
                val data = ByteArray(len)
                input.readFully(data)
                WirePacket.Audio(
                    AudioFramePacket(
                        ptsUs = ptsUs,
                        sampleRateHz = sampleRateHz,
                        channels = channels,
                        data = data,
                    )
                )
            }
            else -> throw EOFException("Unknown wire packet type: $type")
        }
    }
}
