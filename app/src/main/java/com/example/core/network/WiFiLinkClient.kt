package com.example.core.network

import com.example.core.data.ConnectionHistoryRecorder
import com.example.core.data.TrustedPeerStore
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AppControlSupport
import com.example.core.model.AudioFramePacket
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DesktopProcessSummary
import com.example.core.model.DesktopWindowSummary
import com.example.core.model.DevicePlatform
import com.example.core.model.FileTransferDirection
import com.example.core.model.FileTransferProgress
import com.example.core.model.InstalledAppSummary
import com.example.core.model.SessionMetrics
import com.example.core.model.StreamQualityPreset
import com.example.core.model.TouchPointerAction
import com.example.core.model.TrustDuration
import com.example.core.model.VideoFramePacket
import com.example.core.model.WireCodec
import com.example.core.model.WirePacket
import com.example.core.security.CryptoIdentityManager
import com.example.core.security.DeviceCryptoIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import javax.net.ssl.SSLSocket

class WiFiLinkClient(
    private val cryptoManager: CryptoIdentityManager,
    private val trustedPeerRepository: TrustedPeerStore,
    private val reconnectionPolicy: ReconnectionPolicy = ReconnectionPolicy(),
    private val connectionHistoryRecorder: ConnectionHistoryRecorder? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionGuard = SessionSingleFlightGuard()
    private val writeMutex = Mutex()

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _activeRemoteApp = MutableStateFlow<ActiveAppInfo?>(null)
    val activeRemoteApp: StateFlow<ActiveAppInfo?> = _activeRemoteApp.asStateFlow()

    private val _remoteFileList = MutableStateFlow<ControlMessage.FileListResponse?>(null)
    val remoteFileList: StateFlow<ControlMessage.FileListResponse?> = _remoteFileList.asStateFlow()

    private val _remoteFilePreview = MutableStateFlow<ControlMessage.FilePreviewResponse?>(null)
    val remoteFilePreview: StateFlow<ControlMessage.FilePreviewResponse?> = _remoteFilePreview.asStateFlow()

    private val _remoteInstalledApps = MutableStateFlow<List<InstalledAppSummary>>(emptyList())
    val remoteInstalledApps: StateFlow<List<InstalledAppSummary>> = _remoteInstalledApps.asStateFlow()

    private val _remoteSystemInfo = MutableStateFlow<ControlMessage.SystemInfoResponse?>(null)
    val remoteSystemInfo: StateFlow<ControlMessage.SystemInfoResponse?> = _remoteSystemInfo.asStateFlow()

    private val _remoteWindows = MutableStateFlow<List<DesktopWindowSummary>>(emptyList())
    val remoteWindows: StateFlow<List<DesktopWindowSummary>> = _remoteWindows.asStateFlow()

    private val _remoteProcesses = MutableStateFlow<List<DesktopProcessSummary>>(emptyList())
    val remoteProcesses: StateFlow<List<DesktopProcessSummary>> = _remoteProcesses.asStateFlow()

    private val _remotePermissionPolicy = MutableStateFlow<ControlMessage.PermissionPolicyStatus?>(null)
    val remotePermissionPolicy: StateFlow<ControlMessage.PermissionPolicyStatus?> = _remotePermissionPolicy.asStateFlow()

    private val _fileTransferState = MutableStateFlow<FileTransferProgress?>(null)
    val fileTransferState: StateFlow<FileTransferProgress?> = _fileTransferState.asStateFlow()

    private val _remoteCameraStatus = MutableStateFlow(ControlMessage.CameraStreamStatus(active = false))
    val remoteCameraStatus: StateFlow<ControlMessage.CameraStreamStatus> = _remoteCameraStatus.asStateFlow()

    private val cancelledTransferIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private var downloadDestinationFactory: (String, String?) -> com.example.host.TransferDestinationFile? = { _, _ -> null }
    private var onLocalFileSavedCallback: () -> Unit = {}

    fun configureFileTransfer(
        downloadDestinationFactory: (fileName: String, mimeType: String?) -> com.example.host.TransferDestinationFile?,
        onLocalFileSaved: () -> Unit,
    ) {
        this.downloadDestinationFactory = downloadDestinationFactory
        this.onLocalFileSavedCallback = onLocalFileSaved
    }

    fun clearRemoteFilePreview() {
        _remoteFilePreview.value = null
    }

    fun clearFileTransferState() {
        _fileTransferState.value = null
    }

    fun cancelFileTransfer(transferId: String? = _fileTransferState.value?.transferId) {
        val id = transferId?.takeIf { it.isNotBlank() } ?: return
        cancelledTransferIds.add(id)
        sendCommand(ControlMessage.FileTransferCancel(id))
        val current = _fileTransferState.value
        if (current != null && !current.isComplete) {
            _fileTransferState.value = current.copy(
                isComplete = true,
                errorMessage = "Transfer cancelled by user",
            )
        }
    }

    private data class IncomingDownload(
        val fileName: String,
        val destination: com.example.host.TransferDestinationFile,
        val totalBytes: Long,
        var receivedBytes: Long = 0L,
    )

    private var activeJob: Job? = null
    private var activeSocket: SSLSocket? = null
    private var activeOutput: DataOutputStream? = null
    private var externalTransportSender: ((ControlMessage) -> Boolean)? = null
    private var externalDisconnectHandler: ((String) -> Unit)? = null
    private var externalWriterJob: Job? = null
    private val externalDownloads = java.util.concurrent.ConcurrentHashMap<String, IncomingDownload>()
    private var userRequestedDisconnect = false
    private val commandChannel = Channel<ControlMessage>(Channel.UNLIMITED)

    private var onVideoFrameListener: ((VideoFramePacket) -> Unit)? = null
    private var onStreamStatusListener: ((ControlMessage.StreamStatus) -> Unit)? = null
    private var onAudioFrameListener: ((AudioFramePacket) -> Unit)? = null
    private var onAudioStatusListener: ((ControlMessage.AudioStreamStatus) -> Unit)? = null

    private var lastTarget: TargetSpec? = null
    private var lastLocalAccountName: String? = null
    private var lastLocalAccountEmail: String? = null
    private var lastLocalAccountMobile: String? = null

    data class TargetSpec(
        val peerId: String?,
        val peerName: String,
        val platform: DevicePlatform,
        val host: String,
        val port: Int,
        val expectedFingerprint: String?,
        val pinCode: String?,
        val trustDuration: TrustDuration,
    )

    fun setVideoListener(
        onFrame: (VideoFramePacket) -> Unit,
        onStatus: (ControlMessage.StreamStatus) -> Unit,
    ) {
        onVideoFrameListener = onFrame
        onStreamStatusListener = onStatus
    }

    fun clearVideoListener() {
        onVideoFrameListener = null
        onStreamStatusListener = null
    }

    fun setAudioListener(
        onFrame: (AudioFramePacket) -> Unit,
        onStatus: (ControlMessage.AudioStreamStatus) -> Unit,
    ) {
        onAudioFrameListener = onFrame
        onAudioStatusListener = onStatus
    }

    fun clearAudioListener() {
        onAudioFrameListener = null
        onAudioStatusListener = null
    }

    fun connect(
        identity: DeviceCryptoIdentity,
        localDeviceName: String,
        localPlatform: DevicePlatform,
        qualityPreset: StreamQualityPreset,
        target: TargetSpec,
        localAccountName: String? = null,
        localAccountEmail: String? = null,
        localAccountMobile: String? = null,
    ) {
        val targetKey = "${target.host}:${target.port}"
        if (!connectionGuard.tryAcquire(targetKey)) {
            if (connectionGuard.currentTarget() == targetKey) return
            disconnect(reason = "Switching target", clearTarget = false)
            if (!connectionGuard.tryAcquire(targetKey)) return
        }

        userRequestedDisconnect = false
        lastTarget = target
        val resolvedAccountName = localAccountName?.takeIf { it.isNotBlank() } ?: lastLocalAccountName
        val resolvedEmail = localAccountEmail?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        val resolvedMobile = localAccountMobile?.trim()?.takeIf { it.isNotBlank() }
        lastLocalAccountName = resolvedAccountName
        lastLocalAccountEmail = resolvedEmail
        lastLocalAccountMobile = resolvedMobile
        activeJob?.cancel()
        activeJob = scope.launch {
            runSessionWithReconnect(
                identity = identity,
                localDeviceName = localDeviceName,
                localPlatform = localPlatform,
                qualityPreset = qualityPreset,
                target = target,
                targetKey = targetKey,
                localAccountName = resolvedAccountName,
                localAccountEmail = resolvedEmail,
                localAccountMobile = resolvedMobile,
            )
        }
    }

    fun reconnectNow(
        identity: DeviceCryptoIdentity,
        localDeviceName: String,
        localPlatform: DevicePlatform,
        qualityPreset: StreamQualityPreset,
        localAccountName: String? = null,
        localAccountEmail: String? = null,
        localAccountMobile: String? = null,
    ) {
        val target = lastTarget ?: return
        val resolvedAccountName = localAccountName?.takeIf { it.isNotBlank() } ?: lastLocalAccountName
        val resolvedEmail = localAccountEmail?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: lastLocalAccountEmail
        val resolvedMobile = localAccountMobile?.trim()?.takeIf { it.isNotBlank() } ?: lastLocalAccountMobile
        disconnect(reason = "Manual reconnect", clearTarget = false)
        connect(
            identity = identity,
            localDeviceName = localDeviceName,
            localPlatform = localPlatform,
            qualityPreset = qualityPreset,
            target = target,
            localAccountName = resolvedAccountName,
            localAccountEmail = resolvedEmail,
            localAccountMobile = resolvedMobile,
        )
    }

    fun submitPairingPin(
        identity: DeviceCryptoIdentity,
        localDeviceName: String,
        localPlatform: DevicePlatform,
        qualityPreset: StreamQualityPreset,
        pinCode: String,
        trustDuration: TrustDuration,
        localAccountName: String? = null,
        localAccountEmail: String? = null,
        localAccountMobile: String? = null,
    ) {
        val target = lastTarget ?: return
        val resolvedAccountName = localAccountName?.takeIf { it.isNotBlank() } ?: lastLocalAccountName
        val resolvedEmail = localAccountEmail?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: lastLocalAccountEmail
        val resolvedMobile = localAccountMobile?.trim()?.takeIf { it.isNotBlank() } ?: lastLocalAccountMobile
        disconnect(reason = "Submitting PIN", clearTarget = false)
        connect(
            identity = identity,
            localDeviceName = localDeviceName,
            localPlatform = localPlatform,
            qualityPreset = qualityPreset,
            target = target.copy(pinCode = pinCode, trustDuration = trustDuration),
            localAccountName = resolvedAccountName,
            localAccountEmail = resolvedEmail,
            localAccountMobile = resolvedMobile,
        )
    }

    fun hasExternalSession(): Boolean = externalTransportSender != null

    fun attachExternalSession(
        metrics: SessionMetrics,
        sender: (ControlMessage) -> Boolean,
        onDisconnect: (String) -> Unit,
    ) {
        activeJob?.cancel()
        activeJob = null
        closeActiveSocket()
        externalWriterJob?.cancel()
        externalDownloads.values.forEach { dl -> runCatching { dl.destination.outputStream.close() } }
        externalDownloads.clear()
        externalTransportSender = sender
        externalDisconnectHandler = onDisconnect
        userRequestedDisconnect = false
        connectionGuard.tryAcquire("webrtc:${metrics.peerId}")
        _state.value = ConnectionState.Connected(metrics)
        while (commandChannel.tryReceive().isSuccess) {
            // discard stale commands from prior disconnected state
        }
        externalWriterJob = scope.launch {
            while (isActive && externalTransportSender != null) {
                val msg = commandChannel.receive()
                var sent = false
                for (attempt in 0 until 5) {
                    if (!isActive || externalTransportSender == null) break
                    if (externalTransportSender?.invoke(msg) == true) {
                        sent = true
                        break
                    }
                    delay(35L)
                }
                if (!sent && externalTransportSender == null) break
            }
        }
    }

    fun detachExternalSession(reason: String = "Online session ended") {
        val hadExternalSession = externalTransportSender != null
        externalWriterJob?.cancel()
        externalWriterJob = null
        externalTransportSender = null
        externalDisconnectHandler = null
        externalDownloads.values.forEach { dl -> runCatching { dl.destination.outputStream.close() } }
        externalDownloads.clear()
        connectionGuard.release()
        if (hadExternalSession) {
            onAudioStatusListener?.invoke(
                ControlMessage.AudioStreamStatus(
                    active = false,
                    source = com.example.core.model.AudioSourceMode.DEVICE_PLAYBACK,
                    message = reason,
                ),
            )
        }
        _remoteCameraStatus.value = ControlMessage.CameraStreamStatus(active = false)
        if (_state.value is ConnectionState.Connected) {
            _state.value = ConnectionState.Idle
        }
    }

    fun updateExternalMetrics(transform: (SessionMetrics) -> SessionMetrics) {
        val current = (_state.value as? ConnectionState.Connected)?.metrics ?: return
        _state.value = ConnectionState.Connected(transform(current))
    }

    fun injectExternalVideoFrame(frame: VideoFramePacket) {
        onVideoFrameListener?.invoke(frame)
        updateExternalMetrics { current ->
            current.copy(
                streamWidth = if (frame.width > 0) frame.width else current.streamWidth,
                streamHeight = if (frame.height > 0) frame.height else current.streamHeight,
                isScreenReceiving = true,
            )
        }
    }

    fun injectExternalAudioFrame(frame: AudioFramePacket) {
        onAudioFrameListener?.invoke(frame)
    }

    fun injectExternalControlMessage(msg: ControlMessage) {
        when (msg) {
            is ControlMessage.StreamStatus -> {
                onStreamStatusListener?.invoke(msg)
                updateExternalMetrics { current ->
                    current.copy(
                        isScreenReceiving = msg.active,
                        streamWidth = if (msg.width > 0) msg.width else current.streamWidth,
                        streamHeight = if (msg.height > 0) msg.height else current.streamHeight,
                    )
                }
            }
            is ControlMessage.AudioStreamStatus -> onAudioStatusListener?.invoke(msg)
            is ControlMessage.CameraStreamStatus -> _remoteCameraStatus.value = msg
            is ControlMessage.ActiveAppStatus -> {
                val appInfo = ActiveAppInfo(
                    packageName = msg.packageName,
                    appName = msg.appName,
                    activityName = msg.activityName,
                    appIconBase64 = msg.appIconBase64,
                    controlSupport = msg.controlSupport,
                    controlNote = msg.controlNote,
                    detectedVia = msg.detectedVia,
                    updatedAtMs = msg.updatedAtMs,
                )
                _activeRemoteApp.value = appInfo
                updateExternalMetrics { current -> current.copy(activeApp = appInfo) }
            }
            is ControlMessage.FileListResponse -> _remoteFileList.value = msg
            is ControlMessage.FilePreviewResponse -> _remoteFilePreview.value = msg
            is ControlMessage.FileTransferStart -> {
                val dest = downloadDestinationFactory(msg.fileName, msg.mimeType)
                if (dest != null) {
                    externalDownloads.remove(msg.transferId)?.destination?.outputStream?.let {
                        runCatching { it.close() }
                    }
                    externalDownloads[msg.transferId] = IncomingDownload(
                        fileName = msg.fileName,
                        destination = dest,
                        totalBytes = msg.totalBytes,
                    )
                    _fileTransferState.value = FileTransferProgress(
                        transferId = msg.transferId,
                        fileName = msg.fileName,
                        direction = FileTransferDirection.DOWNLOAD,
                        bytesTransferred = 0L,
                        totalBytes = msg.totalBytes,
                    )
                } else {
                    _fileTransferState.value = FileTransferProgress(
                        transferId = msg.transferId,
                        fileName = msg.fileName,
                        direction = FileTransferDirection.DOWNLOAD,
                        isComplete = true,
                        errorMessage = "Unable to save downloaded file to This Device storage",
                    )
                }
            }
            is ControlMessage.FileTransferChunk -> {
                externalDownloads[msg.transferId]?.let { dl ->
                    runCatching {
                        val bytes = android.util.Base64.decode(msg.dataBase64, android.util.Base64.DEFAULT)
                        dl.destination.outputStream.write(bytes)
                        dl.receivedBytes += bytes.size
                        _fileTransferState.value = FileTransferProgress(
                            transferId = msg.transferId,
                            fileName = dl.fileName,
                            direction = FileTransferDirection.DOWNLOAD,
                            bytesTransferred = dl.receivedBytes,
                            totalBytes = dl.totalBytes.coerceAtLeast(dl.receivedBytes),
                        )
                    }
                }
            }
            is ControlMessage.FileTransferComplete -> {
                val dl = externalDownloads.remove(msg.transferId)
                if (dl != null) {
                    runCatching {
                        dl.destination.outputStream.flush()
                        dl.destination.outputStream.close()
                    }
                    _fileTransferState.value = FileTransferProgress(
                        transferId = msg.transferId,
                        fileName = dl.fileName,
                        direction = FileTransferDirection.DOWNLOAD,
                        bytesTransferred = dl.receivedBytes,
                        totalBytes = dl.totalBytes.coerceAtLeast(dl.receivedBytes),
                        savedLocation = dl.destination.displayLocation,
                        isComplete = true,
                        errorMessage = if (msg.success) null else (msg.error ?: "Download interrupted"),
                    )
                    if (msg.success) onLocalFileSavedCallback()
                }
            }
            is ControlMessage.InstalledAppsResponse -> _remoteInstalledApps.value = msg.apps
            is ControlMessage.SystemInfoResponse -> _remoteSystemInfo.value = msg
            is ControlMessage.WindowListResponse -> _remoteWindows.value = msg.windows
            is ControlMessage.ProcessListResponse -> _remoteProcesses.value = msg.processes
            is ControlMessage.PermissionPolicyStatus -> _remotePermissionPolicy.value = msg
            is ControlMessage.HeartbeatPong -> {
                val rtt = (System.currentTimeMillis() - msg.echoedSentAtMs).coerceAtLeast(1L)
                updateExternalMetrics { current ->
                    current.copy(
                        rttMs = rtt,
                        isScreenReceiving = msg.hostScreenSharing || current.isScreenReceiving,
                        remoteInputReady = msg.hostRemoteControlReady,
                        batteryPercent = msg.batteryPercent ?: current.batteryPercent,
                    )
                }
            }
            is ControlMessage.DisconnectNotice -> {
                externalDisconnectHandler?.invoke(msg.reason)
                detachExternalSession(msg.reason)
            }
            else -> {}
        }
    }

    fun sendCommand(message: ControlMessage) {
        if (activeOutput == null && externalTransportSender == null) return
        commandChannel.trySend(message)
    }

    fun requestDownload(relativePath: String, displayFileName: String) {
        val extSender = externalTransportSender
        val out = activeOutput
        if (out == null && extSender == null) return
        _fileTransferState.value = FileTransferProgress(
            transferId = relativePath,
            fileName = displayFileName,
            direction = FileTransferDirection.DOWNLOAD,
            bytesTransferred = 0L,
            totalBytes = 0L,
        )
        scope.launch {
            if (extSender != null) {
                val ok = extSender(ControlMessage.FileDownloadRequest(relativePath))
                if (!ok) {
                    _fileTransferState.value = FileTransferProgress(
                        transferId = relativePath,
                        fileName = displayFileName,
                        direction = FileTransferDirection.DOWNLOAD,
                        isComplete = true,
                        errorMessage = "Online WebRTC channel not ready for download",
                    )
                }
            } else if (out != null) {
                writeMutex.withLock {
                    runCatching {
                        WireCodec.writeControl(out, ControlMessage.FileDownloadRequest(relativePath))
                    }.onFailure { err ->
                        _fileTransferState.value = FileTransferProgress(
                            transferId = relativePath,
                            fileName = displayFileName,
                            direction = FileTransferDirection.DOWNLOAD,
                            isComplete = true,
                            errorMessage = err.localizedMessage ?: "Failed to request download",
                        )
                    }
                }
            }
        }
    }

    fun uploadFile(
        source: com.example.host.TransferSourceFile,
        destinationDirPath: String,
    ) {
        val extSender = externalTransportSender
        val out = activeOutput
        if (out == null && extSender == null) {
            runCatching { source.inputStream.close() }
            _fileTransferState.value = FileTransferProgress(
                transferId = "offline",
                fileName = source.fileName,
                direction = FileTransferDirection.UPLOAD,
                isComplete = true,
                errorMessage = "Not connected to a device",
            )
            return
        }
        val transferId = java.util.UUID.randomUUID().toString()
        _fileTransferState.value = FileTransferProgress(
            transferId = transferId,
            fileName = source.fileName,
            direction = FileTransferDirection.UPLOAD,
            bytesTransferred = 0L,
            totalBytes = source.totalBytes,
        )
        scope.launch(Dispatchers.IO) {
            suspend fun dispatchCtrl(ctrl: ControlMessage) {
                if (extSender != null) {
                    check(extSender(ctrl)) { "WebRTC channel closed during upload" }
                } else if (out != null) {
                    writeMutex.withLock { WireCodec.writeControl(out, ctrl) }
                }
            }
            try {
                dispatchCtrl(
                    ControlMessage.FileTransferStart(
                        transferId = transferId,
                        fileName = source.fileName,
                        destinationDirPath = destinationDirPath,
                        totalBytes = source.totalBytes,
                        mimeType = source.mimeType,
                    ),
                )
                val buf = ByteArray(if (extSender != null) 48 * 1024 else 96 * 1024)
                var chunkIndex = 0
                var sentBytes = 0L
                source.inputStream.use { stream ->
                    while (isActive && !cancelledTransferIds.contains(transferId)) {
                        val read = stream.read(buf)
                        if (read <= 0) break
                        val b64 = android.util.Base64.encodeToString(buf, 0, read, android.util.Base64.NO_WRAP)
                        dispatchCtrl(
                            ControlMessage.FileTransferChunk(
                                transferId = transferId,
                                chunkIndex = chunkIndex++,
                                dataBase64 = b64,
                            ),
                        )
                        sentBytes += read
                        _fileTransferState.value = FileTransferProgress(
                            transferId = transferId,
                            fileName = source.fileName,
                            direction = FileTransferDirection.UPLOAD,
                            bytesTransferred = sentBytes,
                            totalBytes = source.totalBytes.coerceAtLeast(sentBytes),
                        )
                        if (extSender != null) delay(8L)
                    }
                }
                if (cancelledTransferIds.remove(transferId)) {
                    runCatching {
                        dispatchCtrl(
                            ControlMessage.FileTransferComplete(
                                transferId = transferId,
                                success = false,
                                error = "Cancelled by user",
                            ),
                        )
                    }
                    _fileTransferState.value = FileTransferProgress(
                        transferId = transferId,
                        fileName = source.fileName,
                        direction = FileTransferDirection.UPLOAD,
                        bytesTransferred = sentBytes,
                        totalBytes = source.totalBytes.coerceAtLeast(sentBytes),
                        isComplete = true,
                        errorMessage = "Transfer cancelled by user",
                    )
                    return@launch
                }
                dispatchCtrl(ControlMessage.FileTransferComplete(transferId = transferId, success = true))
                _fileTransferState.value = FileTransferProgress(
                    transferId = transferId,
                    fileName = source.fileName,
                    direction = FileTransferDirection.UPLOAD,
                    bytesTransferred = sentBytes,
                    totalBytes = source.totalBytes.coerceAtLeast(sentBytes),
                    savedLocation = if (destinationDirPath.isBlank()) "Connected Device Root" else "Connected Device/$destinationDirPath",
                    isComplete = true,
                )
            } catch (e: Exception) {
                runCatching {
                    dispatchCtrl(
                        ControlMessage.FileTransferComplete(
                            transferId = transferId,
                            success = false,
                            error = e.localizedMessage,
                        ),
                    )
                }
                _fileTransferState.value = FileTransferProgress(
                    transferId = transferId,
                    fileName = source.fileName,
                    direction = FileTransferDirection.UPLOAD,
                    isComplete = true,
                    errorMessage = e.localizedMessage ?: "Upload failed",
                )
            }
        }
    }

    fun disconnect(reason: String = "Disconnected by user", clearTarget: Boolean = true) {
        userRequestedDisconnect = true
        if (clearTarget) lastTarget = null
        externalDisconnectHandler?.invoke(reason)
        externalWriterJob?.cancel()
        externalWriterJob = null
        externalTransportSender = null
        externalDisconnectHandler = null
        externalDownloads.values.forEach { dl -> runCatching { dl.destination.outputStream.close() } }
        externalDownloads.clear()

        val currentOut = activeOutput
        if (currentOut != null) {
            scope.launch {
                runCatching {
                    writeMutex.withLock {
                        WireCodec.writeControl(
                            currentOut,
                            ControlMessage.DisconnectNotice(reason = reason),
                        )
                    }
                }
            }
        }
        activeJob?.cancel()
        activeJob = null
        closeActiveSocket()
        connectionGuard.release()
        _activeRemoteApp.value = null
        _remoteFileList.value = null
        _remoteFilePreview.value = null
        _remoteInstalledApps.value = emptyList()
        _remoteSystemInfo.value = null
        _remoteWindows.value = emptyList()
        _remoteProcesses.value = emptyList()
        _remotePermissionPolicy.value = null
        _remoteCameraStatus.value = ControlMessage.CameraStreamStatus(active = false)
        cancelledTransferIds.clear()
        _state.value = ConnectionState.Idle
    }

    private suspend fun runSessionWithReconnect(
        identity: DeviceCryptoIdentity,
        localDeviceName: String,
        localPlatform: DevicePlatform,
        qualityPreset: StreamQualityPreset,
        target: TargetSpec,
        targetKey: String,
        localAccountName: String?,
        localAccountEmail: String?,
        localAccountMobile: String?,
    ) {
        var attempt = 1
        var currentTarget = target
        try {
            while (!userRequestedDisconnect && scope.isActive) {
                _state.value = ConnectionState.Connecting(
                    peerName = currentTarget.peerName,
                    host = currentTarget.host,
                    attempt = attempt,
                )

                val outcome = executeSingleSession(
                    identity = identity,
                    localDeviceName = localDeviceName,
                    localPlatform = localPlatform,
                    qualityPreset = qualityPreset,
                    initialTarget = currentTarget,
                    localAccountName = localAccountName,
                    localAccountEmail = localAccountEmail,
                    localAccountMobile = localAccountMobile,
                )

                when (outcome) {
                    is SessionOutcome.NeedsPairing -> {
                        _state.value = ConnectionState.PairingRequired(
                            peerId = outcome.peerId,
                            peerName = outcome.peerName,
                            host = currentTarget.host,
                            port = currentTarget.port,
                            fingerprint = outcome.fingerprint,
                            platform = outcome.platform,
                            pinRequired = true,
                            errorMessage = outcome.errorMessage,
                        )
                        return
                    }
                    is SessionOutcome.TerminalError -> {
                        _state.value = ConnectionState.Error(outcome.message, recoverable = false)
                        return
                    }
                    is SessionOutcome.Dropped -> {
                        if (userRequestedDisconnect) return
                        if (outcome.wasAuthenticated) {
                            attempt = 1
                            // Ensure reconnect uses trusted credentials without re-sending old PIN
                            currentTarget = currentTarget.copy(pinCode = null)
                        }
                        if (!reconnectionPolicy.shouldRetry(attempt)) {
                            _state.value = ConnectionState.Error(
                                message = "Unable to reach ${currentTarget.peerName} after $attempt attempts (${outcome.reason}).",
                                recoverable = true,
                            )
                            return
                        }
                        val delayMs = reconnectionPolicy.delayForAttemptMs(attempt)
                        _state.value = ConnectionState.Reconnecting(
                            peerName = currentTarget.peerName,
                            attempt = attempt,
                            nextRetryInMs = delayMs,
                            reason = outcome.reason,
                        )
                        delay(delayMs)
                        attempt++
                    }
                }
            }
        } catch (_: CancellationException) {
            // Normal cancellation
        } finally {
            connectionGuard.release(targetKey)
        }
    }

    private sealed interface SessionOutcome {
        data class NeedsPairing(
            val peerId: String,
            val peerName: String,
            val platform: DevicePlatform,
            val fingerprint: String,
            val errorMessage: String?,
        ) : SessionOutcome

        data class Dropped(val reason: String, val wasAuthenticated: Boolean) : SessionOutcome
        data class TerminalError(val message: String) : SessionOutcome
    }

    private fun resolvePcHttpBootstrap(target: TargetSpec): TargetSpec? {
        return runCatching {
            val bootstrapUrl = URL("http://${target.host}:${NsdDiscoveryManager.HOST_HTTP_PORT}/api/bootstrap")
            val getConn = (bootstrapUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 1_500
                readTimeout = 1_500
                requestMethod = "GET"
            }
            val code = getConn.responseCode
            if (code !in 200..299) {
                getConn.disconnect()
                return null
            }
            val body = getConn.inputStream.bufferedReader().use { it.readText() }
            getConn.disconnect()

            val root = WireCodec.json.parseToJsonElement(body).jsonObject
            val idObj = root["identity"]?.jsonObject
            val peerId = idObj?.get("peerId")?.jsonPrimitive?.content ?: target.peerId
            val deviceName = idObj?.get("deviceName")?.jsonPrimitive?.content ?: target.peerName
            val fingerprint = idObj?.get("fingerprint")?.jsonPrimitive?.content ?: target.expectedFingerprint
            var hostState = root["hostState"]?.jsonObject
            var discoverable = hostState?.get("discoverable")?.jsonPrimitive?.booleanOrNull == true
            var tlsPort = hostState?.get("port")?.jsonPrimitive?.intOrNull?.takeIf { it in 1..65535 }

            if (!discoverable || tlsPort == null) {
                val toggleConn = (URL("http://${target.host}:${NsdDiscoveryManager.HOST_HTTP_PORT}/api/host/toggle").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2_000
                    readTimeout = 2_000
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                toggleConn.outputStream.use { it.write("""{"discoverable":true}""".toByteArray(Charsets.UTF_8)) }
                if (toggleConn.responseCode in 200..299) {
                    val toggleBody = toggleConn.inputStream.bufferedReader().use { it.readText() }
                    hostState = WireCodec.json.parseToJsonElement(toggleBody).jsonObject
                    discoverable = hostState["discoverable"]?.jsonPrimitive?.booleanOrNull == true
                    tlsPort = hostState["port"]?.jsonPrimitive?.intOrNull?.takeIf { it in 1..65535 }
                }
                toggleConn.disconnect()
            }

            val resolvedPort = tlsPort ?: NsdDiscoveryManager.DEFAULT_TLS_PORT
            target.copy(
                peerId = peerId,
                peerName = deviceName,
                platform = DevicePlatform.DESKTOP,
                port = resolvedPort,
                expectedFingerprint = fingerprint?.takeIf { it.isNotBlank() },
            )
        }.getOrNull()
    }

    private suspend fun executeSingleSession(
        identity: DeviceCryptoIdentity,
        localDeviceName: String,
        localPlatform: DevicePlatform,
        qualityPreset: StreamQualityPreset,
        initialTarget: TargetSpec,
        localAccountName: String?,
        localAccountEmail: String?,
        localAccountMobile: String?,
    ): SessionOutcome {
        var target = initialTarget
        if (target.port == NsdDiscoveryManager.HOST_HTTP_PORT) {
            val resolved = resolvePcHttpBootstrap(target)
                ?: return SessionOutcome.Dropped(
                    reason = "PC web dashboard at ${target.host}:3000 did not return Host TLS port",
                    wasAuthenticated = false,
                )
            target = resolved
        }

        var observedFingerprint = target.expectedFingerprint
        fun buildSslContext(expectedFp: String?) = cryptoManager.createTlsContext(
            identity = identity,
            expectedPeerFingerprint = expectedFp,
            onPeerCertificateObserved = { _, fp -> observedFingerprint = fp },
        )

        var socket = runCatching {
            val s = buildSslContext(target.expectedFingerprint).socketFactory.createSocket() as SSLSocket
            s.connect(InetSocketAddress(target.host, target.port), 2_500)
            s.tcpNoDelay = true
            s.soTimeout = 4_000
            s.startHandshake()
            s
        }.getOrElse { firstErr ->
            // If direct TLS connect failed, check if Wifi_linkPC HTTP dashboard (:3000) is reachable & wake its Host mode
            val wokeTarget = if (target.port != NsdDiscoveryManager.HOST_HTTP_PORT) {
                resolvePcHttpBootstrap(target)
            } else null
            if (wokeTarget != null && wokeTarget.port != NsdDiscoveryManager.HOST_HTTP_PORT) {
                target = wokeTarget
                observedFingerprint = target.expectedFingerprint
                runCatching {
                    val s = buildSslContext(target.expectedFingerprint).socketFactory.createSocket() as SSLSocket
                    s.connect(InetSocketAddress(target.host, target.port), 2_500)
                    s.tcpNoDelay = true
                    s.soTimeout = 4_000
                    s.startHandshake()
                    s
                }.getOrElse { secondErr ->
                    return SessionOutcome.Dropped(secondErr.localizedMessage ?: "Connection failed", wasAuthenticated = false)
                }
            } else {
                return SessionOutcome.Dropped(firstErr.localizedMessage ?: "Connection failed", wasAuthenticated = false)
            }
        }

        activeSocket = socket
        val input = DataInputStream(BufferedInputStream(socket.inputStream))
        val output = DataOutputStream(BufferedOutputStream(socket.outputStream))
        activeOutput = output

        val myNonce = cryptoManager.generateNonceBase64()
        val tlsProtocol = socket.session.protocol ?: "TLSv1.3"

        return try {
            WireCodec.writeControl(
                output,
                ControlMessage.Hello(
                    peerId = identity.peerId,
                    deviceName = localDeviceName,
                    platform = localPlatform,
                    fingerprint = identity.fingerprint,
                    nonce = myNonce,
                    accountName = localAccountName,
                    accountEmail = localAccountEmail,
                    accountMobile = localAccountMobile,
                ),
            )

            val hostHelloPacket = WireCodec.readPacket(input) as? WirePacket.Control
                ?: return SessionOutcome.Dropped("Protocol error during handshake", false)
            val hostHello = hostHelloPacket.message as? ControlMessage.Hello
                ?: return SessionOutcome.Dropped("Missing host Hello", false)

            val peerFp = observedFingerprint ?: hostHello.fingerprint
            val sig = cryptoManager.signNonce(identity.keyPair.private, hostHello.nonce)
            WireCodec.writeControl(
                output,
                ControlMessage.AuthProof(
                    peerId = identity.peerId,
                    signatureBase64 = sig,
                    pinCode = target.pinCode,
                ),
            )

            // Wait for AuthResult (host may take up to 45s for user approval)
            socket.soTimeout = 45_000
            var authResult: ControlMessage.AuthResult
            while (true) {
                val pkt = WireCodec.readPacket(input) as? WirePacket.Control
                    ?: return SessionOutcome.Dropped("Unexpected stream before auth", false)
                when (val msg = pkt.message) {
                    is ControlMessage.AuthResult -> {
                        if (msg.awaitingUserApproval) {
                            _state.value = ConnectionState.AwaitingHostApproval(
                                peerName = hostHello.deviceName,
                                fingerprint = peerFp,
                            )
                            continue
                        }
                        authResult = msg
                        break
                    }
                    is ControlMessage.DisconnectNotice -> {
                        return if (msg.revoked) {
                            trustedPeerRepository.revokePeer(hostHello.peerId)
                            SessionOutcome.TerminalError(msg.reason)
                        } else {
                            SessionOutcome.Dropped(msg.reason, false)
                        }
                    }
                    else -> continue
                }
            }

            if (!authResult.accepted) {
                val reason = authResult.reason ?: "Pairing verification required"
                if (reason.contains("mismatch", ignoreCase = true) ||
                    reason.contains("Account access", ignoreCase = true)
                ) {
                    return SessionOutcome.TerminalError(reason)
                }
                return SessionOutcome.NeedsPairing(
                    peerId = hostHello.peerId,
                    peerName = hostHello.deviceName,
                    platform = hostHello.platform,
                    fingerprint = peerFp,
                    errorMessage = reason,
                )
            }

            // Persist or refresh trusted host locally
            val existing = trustedPeerRepository.getPeer(hostHello.peerId)
            if (existing == null || target.pinCode != null || existing.isRevoked) {
                trustedPeerRepository.saveTrustedPeer(
                    peerId = hostHello.peerId,
                    deviceName = hostHello.deviceName,
                    platform = hostHello.platform,
                    fingerprint = peerFp,
                    host = target.host,
                    port = target.port,
                    duration = target.trustDuration,
                )
            } else {
                trustedPeerRepository.touchLastConnected(hostHello.peerId, target.host, target.port)
            }

            // Configure stream quality & keyframe request
            socket.soTimeout = 6_000
            WireCodec.writeControl(
                output,
                ControlMessage.StreamControl(
                    requestKeyframe = true,
                    targetBitrateBps = qualityPreset.initialBitrateBps,
                    maxWidth = qualityPreset.maxWidth,
                    maxHeight = qualityPreset.maxHeight,
                ),
            )

            val initialActiveApp = if (hostHello.platform == DevicePlatform.DESKTOP) {
                ActiveAppInfo(
                    packageName = "desktop.session",
                    appName = "${hostHello.deviceName} Desktop",
                    activityName = "Native Display",
                    controlSupport = AppControlSupport.SUPPORTED_NATIVE_DESKTOP,
                    controlNote = "Native OS mouse, wheel, and keyboard integration active.",
                    detectedVia = "Desktop Agent",
                )
            } else null
            _activeRemoteApp.value = initialActiveApp

            val sessionStartedAtMs = System.currentTimeMillis()
            var currentMetrics = SessionMetrics(
                peerId = hostHello.peerId,
                peerName = hostHello.deviceName,
                peerPlatform = hostHello.platform,
                peerFingerprint = peerFp,
                host = target.host,
                port = target.port,
                peerAccountName = hostHello.accountName,
                tlsProtocol = tlsProtocol,
                isScreenReceiving = authResult.hostScreenSharing,
                remoteInputReady = authResult.hostRemoteControlReady,
                batteryPercent = authResult.batteryPercent,
                activeApp = initialActiveApp,
            )
            _state.value = ConnectionState.Connected(currentMetrics)

            var pingSeq = 0L
            var lastPongMs = System.currentTimeMillis()
            var framesInWindow = 0
            var bytesInWindow = 0L
            var lastStatsWindowMs = System.currentTimeMillis()

            // Drain any stale queued commands from prior sessions before starting writer
            while (commandChannel.tryReceive().isSuccess) {
                // discard stale commands
            }

            val commandWriterJob = scope.launch {
                var pending: ControlMessage? = null
                while (isActive && !userRequestedDisconnect) {
                    var current = pending ?: commandChannel.receive()
                    pending = null
                    // Coalesce consecutive buffered MOVE events while preserving DOWN/UP/Tap order
                    while ((current is ControlMessage.InputTouch && current.action == TouchPointerAction.MOVE) ||
                        current is ControlMessage.InputMove
                    ) {
                        val peeked = commandChannel.tryReceive().getOrNull() ?: break
                        val canCoalesceTouch = current is ControlMessage.InputTouch &&
                            peeked is ControlMessage.InputTouch &&
                            peeked.action == TouchPointerAction.MOVE &&
                            peeked.pointerId == current.pointerId
                        val canCoalesceMove = current is ControlMessage.InputMove &&
                            peeked is ControlMessage.InputMove
                        if (canCoalesceTouch || canCoalesceMove) {
                            current = peeked
                        } else {
                            pending = peeked
                            break
                        }
                    }
                    writeMutex.withLock {
                        runCatching { WireCodec.writeControl(output, current) }
                    }
                }
            }

            val heartbeatJob = scope.launch {
                while (isActive && !userRequestedDisconnect) {
                    delay(1_500L)
                    val now = System.currentTimeMillis()
                    if (now - lastPongMs > 5_000L) {
                        closeSocketIfCurrent(socket, output)
                        break
                    }
                    pingSeq++
                    writeMutex.withLock {
                        runCatching {
                            WireCodec.writeControl(output, ControlMessage.HeartbeatPing(pingSeq, now))
                        }
                    }
                }
            }

            var sessionOutcomeLabel = "Disconnected"
            val incomingDownloads = mutableMapOf<String, IncomingDownload>()
            try {
                while (!userRequestedDisconnect && scope.isActive) {
                    when (val packet = WireCodec.readPacket(input)) {
                        is WirePacket.Video -> {
                            onVideoFrameListener?.invoke(packet.frame)
                            framesInWindow++
                            bytesInWindow += packet.frame.data.size
                            val now = System.currentTimeMillis()
                            val elapsed = now - lastStatsWindowMs
                            if (elapsed >= 1_000L) {
                                val fps = ((framesInWindow * 1000L) / elapsed).toInt()
                                val kbps = ((bytesInWindow * 8L) / elapsed).toInt()
                                currentMetrics = currentMetrics.copy(
                                    fps = fps,
                                    bitrateKbps = kbps,
                                    streamWidth = packet.frame.width,
                                    streamHeight = packet.frame.height,
                                    isScreenReceiving = true,
                                )
                                _state.value = ConnectionState.Connected(currentMetrics)
                                framesInWindow = 0
                                bytesInWindow = 0L
                                lastStatsWindowMs = now
                            } else if (!currentMetrics.isScreenReceiving ||
                                currentMetrics.streamWidth != packet.frame.width ||
                                currentMetrics.streamHeight != packet.frame.height
                            ) {
                                currentMetrics = currentMetrics.copy(
                                    streamWidth = packet.frame.width,
                                    streamHeight = packet.frame.height,
                                    isScreenReceiving = true,
                                )
                                _state.value = ConnectionState.Connected(currentMetrics)
                            }
                        }
                        is WirePacket.Audio -> {
                            onAudioFrameListener?.invoke(packet.frame)
                        }
                        is WirePacket.Control -> {
                            when (val msg = packet.message) {
                                is ControlMessage.HeartbeatPong -> {
                                    val now = System.currentTimeMillis()
                                    lastPongMs = now
                                    val rtt = (now - msg.echoedSentAtMs).coerceAtLeast(1L)
                                    currentMetrics = currentMetrics.copy(
                                        rttMs = rtt,
                                        isScreenReceiving = msg.hostScreenSharing,
                                        remoteInputReady = msg.hostRemoteControlReady,
                                        batteryPercent = msg.batteryPercent ?: currentMetrics.batteryPercent,
                                    )
                                    _state.value = ConnectionState.Connected(currentMetrics)
                                    if (qualityPreset == StreamQualityPreset.AUTO_ADAPTIVE) {
                                        val adaptedBitrate = when {
                                            rtt > 120L -> qualityPreset.minBitrateBps
                                            rtt > 60L -> 2_500_000
                                            else -> qualityPreset.initialBitrateBps
                                        }
                                        writeMutex.withLock {
                                            runCatching {
                                                WireCodec.writeControl(
                                                    output,
                                                    ControlMessage.StreamControl(targetBitrateBps = adaptedBitrate),
                                                )
                                            }
                                        }
                                    }
                                }
                                is ControlMessage.StreamStatus -> {
                                    onStreamStatusListener?.invoke(msg)
                                    currentMetrics = currentMetrics.copy(
                                        isScreenReceiving = msg.active,
                                        streamWidth = if (msg.width > 0) msg.width else currentMetrics.streamWidth,
                                        streamHeight = if (msg.height > 0) msg.height else currentMetrics.streamHeight,
                                    )
                                    _state.value = ConnectionState.Connected(currentMetrics)
                                }
                                is ControlMessage.AudioStreamStatus -> {
                                    onAudioStatusListener?.invoke(msg)
                                }
                                is ControlMessage.CameraStreamStatus -> {
                                    _remoteCameraStatus.value = msg
                                }
                                is ControlMessage.ActiveAppStatus -> {
                                    val appInfo = ActiveAppInfo(
                                        packageName = msg.packageName,
                                        appName = msg.appName,
                                        activityName = msg.activityName,
                                        appIconBase64 = msg.appIconBase64,
                                        controlSupport = msg.controlSupport,
                                        controlNote = msg.controlNote,
                                        detectedVia = msg.detectedVia,
                                        updatedAtMs = msg.updatedAtMs,
                                    )
                                    _activeRemoteApp.value = appInfo
                                    currentMetrics = currentMetrics.copy(activeApp = appInfo)
                                    _state.value = ConnectionState.Connected(currentMetrics)
                                }
                                is ControlMessage.FileListResponse -> {
                                    _remoteFileList.value = msg
                                }
                                is ControlMessage.FilePreviewResponse -> {
                                    _remoteFilePreview.value = msg
                                }
                                is ControlMessage.FileTransferStart -> {
                                    val dest = downloadDestinationFactory(msg.fileName, msg.mimeType)
                                    if (dest != null) {
                                        incomingDownloads.remove(msg.transferId)?.destination?.outputStream?.let {
                                            runCatching { it.close() }
                                        }
                                        incomingDownloads[msg.transferId] = IncomingDownload(
                                            fileName = msg.fileName,
                                            destination = dest,
                                            totalBytes = msg.totalBytes,
                                        )
                                        _fileTransferState.value = FileTransferProgress(
                                            transferId = msg.transferId,
                                            fileName = msg.fileName,
                                            direction = FileTransferDirection.DOWNLOAD,
                                            bytesTransferred = 0L,
                                            totalBytes = msg.totalBytes,
                                        )
                                    } else {
                                        _fileTransferState.value = FileTransferProgress(
                                            transferId = msg.transferId,
                                            fileName = msg.fileName,
                                            direction = FileTransferDirection.DOWNLOAD,
                                            isComplete = true,
                                            errorMessage = "Unable to write downloaded file to This Device storage",
                                        )
                                    }
                                }
                                is ControlMessage.FileTransferChunk -> {
                                    incomingDownloads[msg.transferId]?.let { dl ->
                                        runCatching {
                                            val bytes = android.util.Base64.decode(msg.dataBase64, android.util.Base64.DEFAULT)
                                            dl.destination.outputStream.write(bytes)
                                            dl.receivedBytes += bytes.size
                                            _fileTransferState.value = FileTransferProgress(
                                                transferId = msg.transferId,
                                                fileName = dl.fileName,
                                                direction = FileTransferDirection.DOWNLOAD,
                                                bytesTransferred = dl.receivedBytes,
                                                totalBytes = dl.totalBytes.coerceAtLeast(dl.receivedBytes),
                                            )
                                        }
                                    }
                                }
                                is ControlMessage.FileTransferComplete -> {
                                    val dl = incomingDownloads.remove(msg.transferId)
                                    if (dl != null) {
                                        runCatching {
                                            dl.destination.outputStream.flush()
                                            dl.destination.outputStream.close()
                                        }
                                        _fileTransferState.value = FileTransferProgress(
                                            transferId = msg.transferId,
                                            fileName = dl.fileName,
                                            direction = FileTransferDirection.DOWNLOAD,
                                            bytesTransferred = dl.receivedBytes,
                                            totalBytes = dl.totalBytes.coerceAtLeast(dl.receivedBytes),
                                            savedLocation = dl.destination.displayLocation,
                                            isComplete = true,
                                            errorMessage = if (msg.success) null else (msg.error ?: "Download interrupted"),
                                        )
                                        if (msg.success) {
                                            onLocalFileSavedCallback()
                                        }
                                    } else if (!msg.success) {
                                        _fileTransferState.value = FileTransferProgress(
                                            transferId = msg.transferId,
                                            fileName = _fileTransferState.value?.fileName ?: "File",
                                            direction = FileTransferDirection.DOWNLOAD,
                                            isComplete = true,
                                            errorMessage = msg.error ?: "Download failed",
                                        )
                                    }
                                }
                                is ControlMessage.InstalledAppsResponse -> {
                                    _remoteInstalledApps.value = msg.apps
                                }
                                is ControlMessage.SystemInfoResponse -> {
                                    _remoteSystemInfo.value = msg
                                }
                                is ControlMessage.WindowListResponse -> {
                                    _remoteWindows.value = msg.windows
                                }
                                is ControlMessage.ProcessListResponse -> {
                                    _remoteProcesses.value = msg.processes
                                }
                                is ControlMessage.PermissionPolicyStatus -> {
                                    _remotePermissionPolicy.value = msg
                                }
                                is ControlMessage.DisconnectNotice -> {
                                    if (msg.revoked) {
                                        sessionOutcomeLabel = "Revoked: ${msg.reason}"
                                        trustedPeerRepository.revokePeer(hostHello.peerId)
                                        return SessionOutcome.TerminalError(msg.reason)
                                    }
                                    sessionOutcomeLabel = msg.reason
                                    return SessionOutcome.Dropped(msg.reason, wasAuthenticated = true)
                                }
                                else -> {}
                            }
                        }
                    }
                }
                sessionOutcomeLabel = if (userRequestedDisconnect) "User disconnected" else "Session ended"
                SessionOutcome.Dropped("Session ended", wasAuthenticated = true)
            } finally {
                incomingDownloads.values.forEach { dl ->
                    runCatching { dl.destination.outputStream.close() }
                }
                incomingDownloads.clear()
                commandWriterJob.cancel()
                heartbeatJob.cancel()
                connectionHistoryRecorder?.let { recorder ->
                    val endedAt = System.currentTimeMillis()
                    scope.launch {
                        runCatching {
                            recorder.recordSession(
                                peerId = hostHello.peerId,
                                peerName = hostHello.deviceName,
                                platform = hostHello.platform.name,
                                host = target.host,
                                port = target.port,
                                sessionRole = "CONTROLLER",
                                startedAtMs = sessionStartedAtMs,
                                endedAtMs = endedAt,
                                outcome = sessionOutcomeLabel,
                            )
                        }
                    }
                }
            }
        } catch (err: Exception) {
            SessionOutcome.Dropped(
                reason = err.localizedMessage ?: "Network interrupted",
                wasAuthenticated = true,
            )
        } finally {
            closeSocketIfCurrent(socket, output)
        }
    }

    private fun closeSocketIfCurrent(socket: SSLSocket, output: DataOutputStream) {
        if (activeSocket === socket) {
            activeSocket = null
        }
        if (activeOutput === output) {
            activeOutput = null
        }
        runCatching { output.close() }
        runCatching { socket.close() }
    }

    private fun closeActiveSocket() {
        val currentOut = activeOutput
        val currentSocket = activeSocket
        activeOutput = null
        activeSocket = null
        runCatching { currentOut?.close() }
        runCatching { currentSocket?.close() }
    }
}
