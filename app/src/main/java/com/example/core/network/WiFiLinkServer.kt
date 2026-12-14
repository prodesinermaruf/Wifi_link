package com.example.core.network

import com.example.core.data.ConnectionHistoryRecorder
import com.example.core.data.TrustedPeerStore
import com.example.core.firebase.FirebaseClientProvider
import com.example.core.model.AudioFramePacket
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.IncomingPairingRequest
import com.example.core.model.TrustDuration
import com.example.core.model.VideoFramePacket
import com.example.core.model.WireCodec
import com.example.core.model.WirePacket
import com.example.core.security.CryptoIdentityManager
import com.example.core.security.DeviceCryptoIdentity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

data class HostSessionInfo(
    val controllerPeerId: String,
    val controllerName: String,
    val controllerPlatform: DevicePlatform,
    val controllerFingerprint: String,
    val remoteAddress: String,
    val connectedAtMs: Long,
    val controllerAccountName: String? = null,
    val controllerAccountEmail: String? = null,
)

class WiFiLinkServer(
    private val cryptoManager: CryptoIdentityManager,
    private val trustedPeerRepository: TrustedPeerStore,
    private val connectionHistoryRecorder: ConnectionHistoryRecorder? = null,
) {
    private class ClientSession(
        val info: HostSessionInfo,
        val socket: SSLSocket,
        val output: DataOutputStream,
        val writeMutex: Mutex = Mutex(),
        val h264Queue: Channel<VideoFramePacket> = Channel(capacity = 120),
        val audioQueue: Channel<AudioFramePacket> = Channel(capacity = 32),
        val pendingJpegFrame: AtomicReference<VideoFramePacket?> = AtomicReference(null),
        val jpegSendScheduled: AtomicBoolean = AtomicBoolean(false),
    ) {
        var writerJob: Job? = null
        var audioWriterJob: Job? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _listeningPort = MutableStateFlow<Int?>(null)
    val listeningPort: StateFlow<Int?> = _listeningPort.asStateFlow()

    private val _connectedClients = MutableStateFlow<List<HostSessionInfo>>(emptyList())
    val connectedClients: StateFlow<List<HostSessionInfo>> = _connectedClients.asStateFlow()

    private val _activeClient = MutableStateFlow<HostSessionInfo?>(null)
    val activeClient: StateFlow<HostSessionInfo?> = _activeClient.asStateFlow()

    private val _pendingPairing = MutableStateFlow<IncomingPairingRequest?>(null)
    val pendingPairing: StateFlow<IncomingPairingRequest?> = _pendingPairing.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private var serverSocket: SSLServerSocket? = null
    private var acceptJob: Job? = null
    private val sessions = ConcurrentHashMap<String, ClientSession>()

    private var currentPin: String = cryptoManager.generateSixDigitPin()
    private val pendingDecisions = ConcurrentHashMap<String, CompletableDeferred<TrustDuration?>>()
    private val cancelledDownloadIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var autoAcceptSameLanPeers: Boolean = false

    fun setAutoAcceptSameLan(enabled: Boolean) {
        autoAcceptSameLanPeers = enabled
    }

    private var screenSharingActiveProvider: () -> Boolean = { false }
    private var remoteInputReadyProvider: () -> Boolean = { false }
    private var batteryPercentProvider: () -> Int? = { null }
    private var activeAppStatusProvider: () -> ControlMessage.ActiveAppStatus? = { null }
    private var fileListProvider: (String) -> ControlMessage.FileListResponse = { path ->
        ControlMessage.FileListResponse(relativePath = path, error = "File sharing unavailable")
    }
    private var fileActionHandler: (ControlMessage.FileActionRequest) -> Pair<ControlMessage.FileListResponse, ControlMessage.FilePreviewResponse?> = { req ->
        ControlMessage.FileListResponse(req.relativePath, error = "File actions unavailable") to null
    }
    private var fileDownloadStreamProvider: (String) -> com.example.host.TransferSourceFile? = { null }
    private var fileUploadDestinationProvider: (String, String, String?) -> com.example.host.TransferDestinationFile? = { _, _, _ -> null }
    private var installedAppsProvider: () -> List<com.example.core.model.InstalledAppSummary> = { emptyList() }
    private var launchAppHandler: (String) -> Unit = {}
    private var screenTimePolicyHandler: (ControlMessage.ScreenTimePolicy) -> Unit = {}
    private var systemInfoProvider: () -> ControlMessage.SystemInfoResponse = { ControlMessage.SystemInfoResponse() }
    private var fileSearchHandler: (ControlMessage.FileSearchRequest) -> ControlMessage.FileListResponse = { req ->
        fileListProvider(req.relativePath)
    }
    private var onRemoteInputCommand: ((ControlMessage) -> Unit)? = null
    private var onStreamControlRequested: ((ControlMessage.StreamControl) -> Unit)? = null
    private var onAudioControlRequested: ((ControlMessage.AudioStreamControl) -> Unit)? = null
    private var onCameraControlRequested: ((ControlMessage.CameraStreamControl) -> Unit)? = null
    private var onClientSessionChanged: ((Boolean) -> Unit)? = null
    private var accountEmailProvider: () -> String? = { null }
    private var accountMobileProvider: () -> String? = { null }
    private var audioStatusProvider: () -> ControlMessage.AudioStreamStatus? = { null }
    private var cameraStatusProvider: () -> ControlMessage.CameraStreamStatus? = { null }
    private var isExternalSessionActiveProvider: () -> Boolean = { false }
    private var externalAudioFrameSink: ((AudioFramePacket) -> Unit)? = null
    private var externalControlBroadcastSink: ((ControlMessage) -> Unit)? = null

    private data class IncomingUploadState(
        val destination: com.example.host.TransferDestinationFile,
        val destinationDirPath: String,
    )

    private val externalUploadsBySession =
        ConcurrentHashMap<String, MutableMap<String, IncomingUploadState>>()

    fun currentPin(): String = currentPin

    fun rotatePin(): String {
        currentPin = cryptoManager.generateSixDigitPin()
        return currentPin
    }

    fun setExternalBroadcastSinks(
        onAudioFrame: ((AudioFramePacket) -> Unit)?,
        onControlBroadcast: ((ControlMessage) -> Unit)?,
    ) {
        externalAudioFrameSink = onAudioFrame
        externalControlBroadcastSink = onControlBroadcast
    }

    fun configureCallbacks(
        isScreenSharingActive: () -> Boolean,
        isRemoteInputReady: () -> Boolean,
        batteryPercentProvider: () -> Int? = { null },
        activeAppProvider: () -> ControlMessage.ActiveAppStatus? = { null },
        fileListProvider: (String) -> ControlMessage.FileListResponse = { path ->
            ControlMessage.FileListResponse(relativePath = path, error = "File sharing unavailable")
        },
        fileActionHandler: (ControlMessage.FileActionRequest) -> Pair<ControlMessage.FileListResponse, ControlMessage.FilePreviewResponse?> = { req ->
            ControlMessage.FileListResponse(req.relativePath, error = "File actions unavailable") to null
        },
        fileDownloadStreamProvider: (String) -> com.example.host.TransferSourceFile? = { null },
        fileUploadDestinationProvider: (String, String, String?) -> com.example.host.TransferDestinationFile? = { _, _, _ -> null },
        installedAppsProvider: () -> List<com.example.core.model.InstalledAppSummary> = { emptyList() },
        onLaunchApp: (String) -> Unit = {},
        onScreenTimePolicyReceived: (ControlMessage.ScreenTimePolicy) -> Unit = {},
        systemInfoProvider: () -> ControlMessage.SystemInfoResponse = { ControlMessage.SystemInfoResponse() },
        fileSearchHandler: (ControlMessage.FileSearchRequest) -> ControlMessage.FileListResponse = { req ->
            fileListProvider(req.relativePath)
        },
        onInputCommand: (ControlMessage) -> Unit,
        onStreamControl: (ControlMessage.StreamControl) -> Unit,
        onAudioControl: (ControlMessage.AudioStreamControl) -> Unit = {},
        onCameraControl: (ControlMessage.CameraStreamControl) -> Unit = {},
        onClientSessionChanged: (Boolean) -> Unit = {},
        accountEmailProvider: () -> String? = { null },
        accountMobileProvider: () -> String? = { null },
        audioStatusProvider: () -> ControlMessage.AudioStreamStatus? = { null },
        cameraStatusProvider: () -> ControlMessage.CameraStreamStatus? = { null },
        isExternalSessionActive: () -> Boolean = { false },
    ) {
        screenSharingActiveProvider = isScreenSharingActive
        remoteInputReadyProvider = isRemoteInputReady
        this.batteryPercentProvider = batteryPercentProvider
        activeAppStatusProvider = activeAppProvider
        this.fileListProvider = fileListProvider
        this.fileActionHandler = fileActionHandler
        this.fileDownloadStreamProvider = fileDownloadStreamProvider
        this.fileUploadDestinationProvider = fileUploadDestinationProvider
        this.installedAppsProvider = installedAppsProvider
        this.launchAppHandler = onLaunchApp
        this.screenTimePolicyHandler = onScreenTimePolicyReceived
        this.systemInfoProvider = systemInfoProvider
        this.fileSearchHandler = fileSearchHandler
        onRemoteInputCommand = onInputCommand
        onStreamControlRequested = onStreamControl
        onAudioControlRequested = onAudioControl
        onCameraControlRequested = onCameraControl
        this.onClientSessionChanged = onClientSessionChanged
        this.accountEmailProvider = accountEmailProvider
        this.accountMobileProvider = accountMobileProvider
        this.audioStatusProvider = audioStatusProvider
        this.cameraStatusProvider = cameraStatusProvider
        this.isExternalSessionActiveProvider = isExternalSessionActive
    }

    suspend fun handleExternalControlMessage(
        sessionKey: String,
        msg: ControlMessage,
        reply: suspend (ControlMessage) -> Unit,
    ) {
        val uploads = externalUploadsBySession.getOrPut(sessionKey) {
            ConcurrentHashMap<String, IncomingUploadState>()
        }
        dispatchControlMessage(
            msg = msg,
            incomingUploads = uploads,
            isClosed = { !externalUploadsBySession.containsKey(sessionKey) },
            reply = reply,
        )
    }

    fun cleanupExternalSession(sessionKey: String) {
        val uploads = externalUploadsBySession.remove(sessionKey) ?: return
        uploads.values.forEach { upload ->
            runCatching { upload.destination.outputStream.close() }
        }
        uploads.clear()
    }

    private suspend fun dispatchControlMessage(
        msg: ControlMessage,
        incomingUploads: MutableMap<String, IncomingUploadState>,
        isClosed: () -> Boolean,
        reply: suspend (ControlMessage) -> Unit,
    ) {
        when (msg) {
            is ControlMessage.HeartbeatPing -> {
                reply(
                    ControlMessage.HeartbeatPong(
                        seq = msg.seq,
                        echoedSentAtMs = msg.sentAtMs,
                        hostScreenSharing = screenSharingActiveProvider(),
                        hostRemoteControlReady = remoteInputReadyProvider(),
                        batteryPercent = batteryPercentProvider(),
                    ),
                )
            }
            is ControlMessage.FileListRequest -> {
                reply(fileListProvider(msg.relativePath))
            }
            is ControlMessage.FileSearchRequest -> {
                reply(fileSearchHandler(msg))
            }
            is ControlMessage.FileActionRequest -> {
                val (listResp, previewResp) = fileActionHandler(msg)
                reply(listResp)
                if (previewResp != null) {
                    reply(previewResp)
                }
            }
            is ControlMessage.FileDownloadRequest -> {
                scope.launch(Dispatchers.IO) {
                    val transferId = java.util.UUID.randomUUID().toString()
                    val src = fileDownloadStreamProvider(msg.relativePath)
                    if (src == null) {
                        runCatching {
                            reply(
                                ControlMessage.FileTransferComplete(
                                    transferId = transferId,
                                    success = false,
                                    error = "File unavailable on connected device",
                                ),
                            )
                        }
                        return@launch
                    }
                    try {
                        reply(
                            ControlMessage.FileTransferStart(
                                transferId = transferId,
                                fileName = src.fileName,
                                destinationDirPath = "",
                                totalBytes = src.totalBytes,
                                mimeType = src.mimeType,
                            ),
                        )
                        val buf = ByteArray(48 * 1024)
                        var idx = 0
                        var cancelled = false
                        src.inputStream.use { stream ->
                            while (isActive && !isClosed()) {
                                if (cancelledDownloadIds.remove(transferId)) {
                                    cancelled = true
                                    break
                                }
                                val read = stream.read(buf)
                                if (read <= 0) break
                                if (cancelledDownloadIds.remove(transferId)) {
                                    cancelled = true
                                    break
                                }
                                val b64 = android.util.Base64.encodeToString(buf, 0, read, android.util.Base64.NO_WRAP)
                                reply(
                                    ControlMessage.FileTransferChunk(
                                        transferId = transferId,
                                        chunkIndex = idx++,
                                        dataBase64 = b64,
                                    ),
                                )
                            }
                        }
                        if (cancelled) {
                            reply(
                                ControlMessage.FileTransferComplete(
                                    transferId = transferId,
                                    success = false,
                                    error = "Transfer cancelled",
                                ),
                            )
                        } else {
                            reply(
                                ControlMessage.FileTransferComplete(
                                    transferId = transferId,
                                    success = true,
                                ),
                            )
                        }
                    } catch (e: Exception) {
                        runCatching {
                            reply(
                                ControlMessage.FileTransferComplete(
                                    transferId = transferId,
                                    success = false,
                                    error = e.localizedMessage ?: "Transfer failed",
                                ),
                            )
                        }
                    }
                }
            }
            is ControlMessage.FileTransferStart -> {
                val dest = fileUploadDestinationProvider(
                    msg.destinationDirPath,
                    msg.fileName,
                    msg.mimeType,
                )
                if (dest != null) {
                    incomingUploads.remove(msg.transferId)?.destination?.outputStream?.let {
                        runCatching { it.close() }
                    }
                    incomingUploads[msg.transferId] = IncomingUploadState(dest, msg.destinationDirPath)
                }
            }
            is ControlMessage.FileTransferChunk -> {
                incomingUploads[msg.transferId]?.let { upload ->
                    runCatching {
                        val bytes = android.util.Base64.decode(msg.dataBase64, android.util.Base64.DEFAULT)
                        upload.destination.outputStream.write(bytes)
                    }
                }
            }
            is ControlMessage.FileTransferComplete -> {
                val upload = incomingUploads.remove(msg.transferId)
                if (upload != null) {
                    runCatching {
                        upload.destination.outputStream.flush()
                        upload.destination.outputStream.close()
                    }
                    if (msg.success) {
                        reply(fileListProvider(upload.destinationDirPath))
                    }
                }
            }
            is ControlMessage.FileTransferCancel -> {
                cancelledDownloadIds.add(msg.transferId)
                val cancelledUpload = incomingUploads.remove(msg.transferId)
                if (cancelledUpload != null) {
                    runCatching { cancelledUpload.destination.outputStream.close() }
                }
            }
            is ControlMessage.InstalledAppsRequest -> {
                reply(ControlMessage.InstalledAppsResponse(installedAppsProvider()))
            }
            is ControlMessage.LaunchAppRequest -> launchAppHandler(msg.packageName)
            is ControlMessage.ScreenTimePolicy -> screenTimePolicyHandler(msg)
            is ControlMessage.SystemInfoRequest -> {
                reply(systemInfoProvider())
            }
            is ControlMessage.StreamControl -> onStreamControlRequested?.invoke(msg)
            is ControlMessage.AudioStreamControl -> onAudioControlRequested?.invoke(msg)
            is ControlMessage.CameraStreamControl -> onCameraControlRequested?.invoke(msg)
            is ControlMessage.InputTap,
            is ControlMessage.InputTouch,
            is ControlMessage.InputMove,
            is ControlMessage.InputDrag,
            is ControlMessage.InputScroll,
            is ControlMessage.InputKey,
            is ControlMessage.InputText,
            is ControlMessage.InputSystemAction -> onRemoteInputCommand?.invoke(msg)
            else -> {}
        }
    }

    fun start(identity: DeviceCryptoIdentity, localDeviceName: String, localPlatform: DevicePlatform, preferredPort: Int = 49152): Int? {
        if (serverSocket != null && _listeningPort.value != null) {
            return _listeningPort.value
        }

        val sslContext = cryptoManager.createTlsContext(identity = identity)
        val server = runCatching {
            (sslContext.serverSocketFactory.createServerSocket(preferredPort) as SSLServerSocket)
        }.getOrElse {
            runCatching {
                (sslContext.serverSocketFactory.createServerSocket(0) as SSLServerSocket)
            }.getOrNull()
        } ?: return null

        server.needClientAuth = true
        serverSocket = server
        val port = server.localPort
        _listeningPort.value = port

        acceptJob = scope.launch {
            while (isActive && !server.isClosed) {
                val clientSocket = runCatching { server.accept() as SSLSocket }.getOrNull() ?: break
                launch {
                    handleClient(clientSocket, identity, localDeviceName, localPlatform)
                }
            }
        }
        return port
    }

    fun approvePendingPairing(peerId: String, duration: TrustDuration) {
        pendingDecisions.remove(peerId)?.complete(duration)
        _pendingPairing.value = null
    }

    fun denyPendingPairing(peerId: String) {
        pendingDecisions.remove(peerId)?.complete(null)
        _pendingPairing.value = null
    }

    private fun publishConnectedClients() {
        val sorted = sessions.values
            .map { it.info }
            .sortedByDescending { it.connectedAtMs }
        _connectedClients.value = sorted
        _activeClient.value = sorted.firstOrNull()
    }

    private fun startH264DrainLoop(session: ClientSession) {
        if (session.writerJob?.isActive == true) return
        session.writerJob = scope.launch {
            for (pkt in session.h264Queue) {
                if (session.socket.isClosed) break
                session.writeMutex.withLock {
                    runCatching { WireCodec.writeVideoFrame(session.output, pkt) }
                }
            }
        }
    }

    private fun sendJpegToSession(session: ClientSession, frame: VideoFramePacket) {
        if (session.socket.isClosed) return
        session.pendingJpegFrame.set(frame)
        if (session.jpegSendScheduled.compareAndSet(false, true)) {
            scope.launch {
                try {
                    while (!session.socket.isClosed) {
                        val next = session.pendingJpegFrame.getAndSet(null) ?: break
                        session.writeMutex.withLock {
                            runCatching { WireCodec.writeVideoFrame(session.output, next) }
                        }
                    }
                } finally {
                    session.jpegSendScheduled.set(false)
                    if (session.pendingJpegFrame.get() != null && !session.socket.isClosed) {
                        val latest = session.pendingJpegFrame.getAndSet(null)
                        if (latest != null) sendJpegToSession(session, latest)
                    }
                }
            }
        }
    }

    fun sendVideoFrame(frame: VideoFramePacket) {
        val currentSessions = ArrayList(sessions.values)
        if (currentSessions.isEmpty()) return
        if ((frame.flags and VideoFramePacket.FLAG_JPEG_IMAGE) != 0) {
            for (session in currentSessions) {
                sendJpegToSession(session, frame)
            }
            return
        }
        for (session in currentSessions) {
            if (session.socket.isClosed) continue
            startH264DrainLoop(session)
            if (!session.h264Queue.trySend(frame).isSuccess) {
                // Drain oldest frame only if network is backed up beyond 2s (120 frames)
                session.h264Queue.tryReceive()
                session.h264Queue.trySend(frame)
            }
        }
    }

    private fun startAudioDrainLoop(session: ClientSession) {
        if (session.audioWriterJob?.isActive == true) return
        session.audioWriterJob = scope.launch {
            for (pkt in session.audioQueue) {
                if (session.socket.isClosed) break
                session.writeMutex.withLock {
                    runCatching { WireCodec.writeAudioFrame(session.output, pkt) }
                }
            }
        }
    }

    fun sendAudioFrame(frame: AudioFramePacket) {
        externalAudioFrameSink?.invoke(frame)
        val currentSessions = ArrayList(sessions.values)
        if (currentSessions.isEmpty()) return
        for (session in currentSessions) {
            if (session.socket.isClosed) continue
            startAudioDrainLoop(session)
            if (!session.audioQueue.trySend(frame).isSuccess) {
                session.audioQueue.tryReceive()
                session.audioQueue.trySend(frame)
            }
        }
    }

    fun notifyStreamStatus(status: ControlMessage.StreamStatus) {
        externalControlBroadcastSink?.invoke(status)
        val currentSessions = ArrayList(sessions.values)
        if (currentSessions.isEmpty()) return
        for (session in currentSessions) {
            scope.launch {
                session.writeMutex.withLock {
                    runCatching { WireCodec.writeControl(session.output, status) }
                }
            }
        }
    }

    fun notifyAudioStatus(status: ControlMessage.AudioStreamStatus) {
        externalControlBroadcastSink?.invoke(status)
        val currentSessions = ArrayList(sessions.values)
        if (currentSessions.isEmpty()) return
        for (session in currentSessions) {
            scope.launch {
                session.writeMutex.withLock {
                    runCatching { WireCodec.writeControl(session.output, status) }
                }
            }
        }
    }

    fun notifyCameraStatus(status: ControlMessage.CameraStreamStatus) {
        externalControlBroadcastSink?.invoke(status)
        val currentSessions = ArrayList(sessions.values)
        if (currentSessions.isEmpty()) return
        for (session in currentSessions) {
            scope.launch {
                session.writeMutex.withLock {
                    runCatching { WireCodec.writeControl(session.output, status) }
                }
            }
        }
    }

    fun sendActiveAppStatus(status: ControlMessage.ActiveAppStatus) {
        externalControlBroadcastSink?.invoke(status)
        val currentSessions = ArrayList(sessions.values)
        if (currentSessions.isEmpty()) return
        for (session in currentSessions) {
            scope.launch {
                session.writeMutex.withLock {
                    runCatching { WireCodec.writeControl(session.output, status) }
                }
            }
        }
    }

    fun disconnectClient(
        peerId: String,
        reason: String = "Host stopped session",
        revoked: Boolean = false,
    ) {
        val session = sessions.remove(peerId) ?: return
        closeClientSession(session, reason, revoked, sendNotice = true)
        publishConnectedClients()
        if (sessions.isEmpty()) {
            if (!isExternalSessionActiveProvider()) {
                onAudioControlRequested?.invoke(ControlMessage.AudioStreamControl(enabled = false))
                onCameraControlRequested?.invoke(ControlMessage.CameraStreamControl(enabled = false))
            }
            onClientSessionChanged?.invoke(false)
        }
    }

    fun disconnectActiveClient(reason: String = "Host stopped session", revoked: Boolean = false) {
        if (!isExternalSessionActiveProvider()) {
            onAudioControlRequested?.invoke(ControlMessage.AudioStreamControl(enabled = false))
            onCameraControlRequested?.invoke(ControlMessage.CameraStreamControl(enabled = false))
        }
        val all = ArrayList(sessions.values)
        sessions.clear()
        for (session in all) {
            closeClientSession(session, reason, revoked, sendNotice = true)
        }
        publishConnectedClients()
        onClientSessionChanged?.invoke(false)
    }

    private fun closeClientSession(
        session: ClientSession,
        reason: String,
        revoked: Boolean,
        sendNotice: Boolean,
    ) {
        if (sendNotice && !session.socket.isClosed) {
            scope.launch {
                runCatching {
                    session.writeMutex.withLock {
                        WireCodec.writeControl(session.output, ControlMessage.DisconnectNotice(reason, revoked))
                    }
                }
                runCatching { session.output.close() }
                runCatching { session.socket.close() }
            }
        } else {
            runCatching { session.output.close() }
            runCatching { session.socket.close() }
        }
        session.pendingJpegFrame.set(null)
        session.h264Queue.close()
        session.audioQueue.close()
        session.writerJob?.cancel()
        session.writerJob = null
        session.audioWriterJob?.cancel()
        session.audioWriterJob = null
    }

    fun stop() {
        disconnectActiveClient("Host offline")
        pendingDecisions.values.forEach { it.complete(null) }
        pendingDecisions.clear()
        _pendingPairing.value = null
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _listeningPort.value = null
    }

    private suspend fun handleClient(
        socket: SSLSocket,
        identity: DeviceCryptoIdentity,
        localDeviceName: String,
        localPlatform: DevicePlatform,
    ) {
        var registeredSession: ClientSession? = null
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 10_000
            socket.startHandshake()

            val peerCert = socket.session.peerCertificates.firstOrNull() as? X509Certificate
            if (peerCert == null) {
                socket.close()
                return
            }
            val peerFingerprint = cryptoManager.computeCertificateFingerprint(peerCert)
            val input = DataInputStream(BufferedInputStream(socket.inputStream))
            val output = DataOutputStream(BufferedOutputStream(socket.outputStream))

            val helloPacket = WireCodec.readPacket(input) as? WirePacket.Control ?: return
            val clientHello = helloPacket.message as? ControlMessage.Hello ?: return

            val hostEmail = FirebaseClientProvider.normalizeEmail(accountEmailProvider())
            val hostMobile = FirebaseClientProvider.normalizeMobileNumber(accountMobileProvider()).takeIf { it.isNotEmpty() }
            val clientEmail = FirebaseClientProvider.normalizeEmail(clientHello.accountEmail)
            val clientMobile = FirebaseClientProvider.normalizeMobileNumber(clientHello.accountMobile).takeIf { it.isNotEmpty() }

            val hostNonce = cryptoManager.generateNonceBase64()
            WireCodec.writeControl(
                output,
                ControlMessage.Hello(
                    peerId = identity.peerId,
                    deviceName = localDeviceName,
                    platform = localPlatform,
                    fingerprint = identity.fingerprint,
                    nonce = hostNonce,
                    accountEmail = hostEmail,
                    accountMobile = hostMobile,
                ),
            )

            val proofPacket = WireCodec.readPacket(input) as? WirePacket.Control ?: return
            val proof = proofPacket.message as? ControlMessage.AuthProof ?: return

            if (!cryptoManager.verifySignature(peerCert, hostNonce, proof.signatureBase64)) {
                WireCodec.writeControl(
                    output,
                    ControlMessage.AuthResult(accepted = false, reason = "Cryptographic signature verification failed"),
                )
                return
            }

            if (hostEmail != null && (clientEmail == null || clientEmail != hostEmail)) {
                WireCodec.writeControl(
                    output,
                    ControlMessage.AuthResult(
                        accepted = false,
                        reason = "Account mismatch: both devices must sign in with the same Google email.",
                    ),
                )
                return
            }

            if (hostMobile != null && (clientMobile == null || clientMobile != hostMobile)) {
                WireCodec.writeControl(
                    output,
                    ControlMessage.AuthResult(
                        accepted = false,
                        reason = "Mobile number mismatch: use the same registered mobile number on both devices.",
                    ),
                )
                return
            }

            val existingPeer = trustedPeerRepository.getPeer(clientHello.peerId)
            val isAlreadyTrusted = trustedPeerRepository.isTrustedAndValid(clientHello.peerId, peerFingerprint)
            var expiresAtMs: Long? = existingPeer?.expiresAtMs

            if (!isAlreadyTrusted) {
                val pinValid = cryptoManager.constantTimePinEquals(currentPin, proof.pinCode)
                if (proof.pinCode != null && !pinValid) {
                    WireCodec.writeControl(
                        output,
                        ControlMessage.AuthResult(accepted = false, reason = "Invalid 6-digit pairing PIN"),
                    )
                    return
                }

                val isExplicitlyRevoked = existingPeer?.isRevoked == true &&
                    existingPeer.fingerprint.equals(peerFingerprint, ignoreCase = true)
                val canAutoAcceptSameLan = autoAcceptSameLanPeers &&
                    !isExplicitlyRevoked &&
                    isSameLocalNetwork(socket.inetAddress) &&
                    (proof.pinCode == null || pinValid)

                val approvedDuration: TrustDuration? = if (canAutoAcceptSameLan) {
                    TrustDuration.UNTIL_REVOKED
                } else {
                    // Require explicit Host approval when auto-accept is off or peer was previously revoked
                    WireCodec.writeControl(
                        output,
                        ControlMessage.AuthResult(accepted = false, awaitingUserApproval = true),
                    )

                    val deferred = CompletableDeferred<TrustDuration?>()
                    pendingDecisions[clientHello.peerId] = deferred
                    _pendingPairing.value = IncomingPairingRequest(
                        peerId = clientHello.peerId,
                        peerName = clientHello.deviceName,
                        platform = clientHello.platform,
                        fingerprint = peerFingerprint,
                        remoteAddress = socket.inetAddress?.hostAddress ?: "LAN Peer",
                        pinMatched = pinValid,
                    )

                    val decision = withTimeoutOrNull(45_000L) { deferred.await() }
                    pendingDecisions.remove(clientHello.peerId)
                    if (_pendingPairing.value?.peerId == clientHello.peerId) {
                        _pendingPairing.value = null
                    }
                    decision
                }

                if (approvedDuration == null) {
                    WireCodec.writeControl(
                        output,
                        ControlMessage.AuthResult(accepted = false, reason = "Pairing request declined or timed out on Host"),
                    )
                    return
                }

                val saved = trustedPeerRepository.saveTrustedPeer(
                    peerId = clientHello.peerId,
                    deviceName = clientHello.deviceName,
                    platform = clientHello.platform,
                    fingerprint = peerFingerprint,
                    host = socket.inetAddress?.hostAddress ?: "",
                    port = socket.port,
                    duration = approvedDuration,
                )
                expiresAtMs = saved.expiresAtMs
                if (!canAutoAcceptSameLan) {
                    rotatePin()
                }
            } else {
                trustedPeerRepository.touchLastConnected(
                    peerId = clientHello.peerId,
                    host = socket.inetAddress?.hostAddress ?: "",
                    port = socket.port,
                )
            }

            // Replace only an older stale socket for this exact peerId; keep other accounts/controllers connected concurrently!
            val previousForSamePeer = sessions.remove(clientHello.peerId)
            if (previousForSamePeer != null && previousForSamePeer.socket !== socket) {
                closeClientSession(
                    previousForSamePeer,
                    reason = "Replaced by newer session from ${clientHello.deviceName}",
                    revoked = false,
                    sendNotice = true,
                )
            }

            val sessionStartedAtMs = System.currentTimeMillis()
            val sessionInfo = HostSessionInfo(
                controllerPeerId = clientHello.peerId,
                controllerName = clientHello.deviceName,
                controllerPlatform = clientHello.platform,
                controllerFingerprint = peerFingerprint,
                remoteAddress = socket.inetAddress?.hostAddress ?: "",
                connectedAtMs = sessionStartedAtMs,
                controllerAccountName = clientHello.accountName?.takeIf { it.isNotBlank() },
                controllerAccountEmail = clientEmail,
            )
            val session = ClientSession(
                info = sessionInfo,
                socket = socket,
                output = output,
            )
            registeredSession = session
            sessions[clientHello.peerId] = session
            publishConnectedClients()

            session.writeMutex.withLock {
                WireCodec.writeControl(
                    output,
                    ControlMessage.AuthResult(
                        accepted = true,
                        trustExpiresAtMs = expiresAtMs,
                        hostScreenSharing = screenSharingActiveProvider(),
                        hostRemoteControlReady = remoteInputReadyProvider(),
                        batteryPercent = batteryPercentProvider(),
                    ),
                )
                activeAppStatusProvider()?.let { status ->
                    WireCodec.writeControl(output, status)
                }
                audioStatusProvider()?.let { audioStatus ->
                    WireCodec.writeControl(output, audioStatus)
                }
                cameraStatusProvider()?.let { camStatus ->
                    WireCodec.writeControl(output, camStatus)
                }
            }
            onClientSessionChanged?.invoke(true)

            socket.soTimeout = 8_000
            var hostOutcome = "Host session ended"
            val incomingUploads = mutableMapOf<String, IncomingUploadState>()
            try {
                while (!socket.isClosed) {
                    val packet = WireCodec.readPacket(input)
                    if (packet is WirePacket.Control) {
                        val msg = packet.message
                        if (msg is ControlMessage.DisconnectNotice) {
                            hostOutcome = msg.reason
                            break
                        }
                        dispatchControlMessage(
                            msg = msg,
                            incomingUploads = incomingUploads,
                            isClosed = { socket.isClosed },
                            reply = { response ->
                                session.writeMutex.withLock {
                                    runCatching { WireCodec.writeControl(output, response) }
                                }
                            },
                        )
                    }
                }
            } finally {
                incomingUploads.values.forEach { upload ->
                    runCatching { upload.destination.outputStream.close() }
                }
                incomingUploads.clear()
                connectionHistoryRecorder?.let { recorder ->
                    val endedAt = System.currentTimeMillis()
                    scope.launch {
                        runCatching {
                            recorder.recordSession(
                                peerId = clientHello.peerId,
                                peerName = clientHello.deviceName,
                                platform = clientHello.platform.name,
                                host = socket.inetAddress?.hostAddress ?: "",
                                port = socket.port,
                                sessionRole = "HOST",
                                startedAtMs = sessionStartedAtMs,
                                endedAtMs = endedAt,
                                outcome = hostOutcome,
                            )
                        }
                    }
                }
            }
        } catch (err: Exception) {
            _lastError.value = "${err::class.java.simpleName}: ${err.message}"
        } finally {
            val session = registeredSession
            if (session != null && sessions[session.info.controllerPeerId] === session) {
                sessions.remove(session.info.controllerPeerId, session)
                closeClientSession(session, reason = "Session closed", revoked = false, sendNotice = false)
                publishConnectedClients()
                if (sessions.isEmpty()) {
                    if (!isExternalSessionActiveProvider()) {
                        onAudioControlRequested?.invoke(ControlMessage.AudioStreamControl(enabled = false))
                        onCameraControlRequested?.invoke(ControlMessage.CameraStreamControl(enabled = false))
                    }
                    onClientSessionChanged?.invoke(false)
                }
            } else if (session != null) {
                closeClientSession(session, reason = "Session replaced", revoked = false, sendNotice = false)
            } else {
                runCatching { socket.close() }
            }
        }
    }

    private fun isSameLocalNetwork(addr: InetAddress?): Boolean {
        if (addr == null) return false
        if (addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isLoopbackAddress) {
            return true
        }
        val bytes = addr.address
        // RFC 6598 CGNAT / Hotspot Carrier NAT range 100.64.0.0/10 sometimes used by tethering bridges
        if (bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 100 && b1 in 64..127) return true
        }
        return false
    }
}
