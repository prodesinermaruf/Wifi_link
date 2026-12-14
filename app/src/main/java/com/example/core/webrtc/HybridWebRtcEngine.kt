package com.example.core.webrtc

import android.content.Context
import android.content.Intent
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import com.example.core.firebase.OnlineParentalRepository
import com.example.core.firebase.WebRtcIceCandidateDto
import com.example.core.firebase.WebRtcSessionDoc
import com.example.core.firebase.WebRtcSessionStatus
import com.example.core.model.AudioFramePacket
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.HybridConnectionQuality
import com.example.core.model.SessionMetrics
import com.example.core.model.StreamQualityPreset
import com.example.core.model.VideoFramePacket
import com.example.core.model.WireCodec
import com.example.core.network.WiFiLinkClient
import com.example.core.network.WiFiLinkServer
import com.example.host.HostForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.webrtc.CapturerObserver
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class HybridWebRtcEngine(
    private val context: Context,
    private val repository: OnlineParentalRepository,
    private val client: WiFiLinkClient,
    private val server: WiFiLinkServer,
) {
    companion object {
        private const val TAG = "HybridWebRtcEngine"
        private const val DATA_CHANNEL_CONTROL = "control"
        private const val DATA_CHANNEL_VIDEO_FRAMES = "video_frames"
        private const val DATA_CHANNEL_AUDIO_FRAMES = "audio_frames"
        private const val MAX_BUFFERED_BYTES = 1_500_000L
        private const val MAX_AUDIO_BUFFERED_BYTES = 192_000L

        private val DEFAULT_STUN_URLS = listOf(
            "stun:stun.l.google.com:19302",
            "stun:stun1.l.google.com:19302",
        )

        internal fun encodeBinaryVideoFrame(frame: VideoFramePacket): ByteBuffer {
            val buf = ByteBuffer.allocate(20 + frame.data.size)
            buf.putInt(frame.flags)
            buf.putLong(frame.ptsUs)
            buf.putInt(frame.width)
            buf.putShort(frame.height.toShort())
            buf.putShort(frame.rotation.toShort())
            buf.put(frame.data)
            buf.flip()
            return buf
        }

        internal fun decodeBinaryVideoFrame(buf: ByteBuffer): VideoFramePacket? {
            if (buf.remaining() < 20) return null
            val flags = buf.int
            val ptsUs = buf.long
            val width = buf.int
            val height = buf.short.toInt() and 0xFFFF
            val rotation = buf.short.toInt() and 0xFFFF
            val bytes = ByteArray(buf.remaining())
            buf.get(bytes)
            return VideoFramePacket(
                flags = flags,
                ptsUs = ptsUs,
                width = width,
                height = height,
                rotation = rotation,
                data = bytes,
            )
        }

        internal fun encodeBinaryAudioFrame(frame: AudioFramePacket): ByteBuffer {
            val buf = ByteBuffer.allocate(16 + frame.data.size)
            buf.putLong(frame.ptsUs)
            buf.putInt(frame.sampleRateHz)
            buf.putInt(frame.channels)
            buf.put(frame.data)
            buf.flip()
            return buf
        }

        internal fun decodeBinaryAudioFrame(buf: ByteBuffer): AudioFramePacket? {
            if (buf.remaining() < 16) return null
            val ptsUs = buf.long
            val sampleRateHz = buf.int
            val channels = buf.int
            if (sampleRateHz !in 8_000..192_000 || channels !in 1..8) return null
            val bytes = ByteArray(buf.remaining())
            buf.get(bytes)
            return AudioFramePacket(
                ptsUs = ptsUs,
                sampleRateHz = sampleRateHz,
                channels = channels,
                data = bytes,
            )
        }

        private fun alignEven(value: Int): Int = (value / 2) * 2
    }

    private inner class SharedProjectionVideoCapturer : VideoCapturer {
        private var surfaceHelper: SurfaceTextureHelper? = null
        private var capturerObserver: CapturerObserver? = null
        private var virtualDisplay: VirtualDisplay? = null
        private var outputSurface: Surface? = null

        @Volatile
        var isActivelyCapturing: Boolean = false
            private set

        @Volatile
        private var currentWidth: Int = 720

        @Volatile
        private var currentHeight: Int = 1280

        override fun initialize(
            surfaceTextureHelper: SurfaceTextureHelper,
            applicationContext: Context,
            capturerObserver: CapturerObserver,
        ) {
            this.surfaceHelper = surfaceTextureHelper
            this.capturerObserver = capturerObserver
        }

        override fun startCapture(width: Int, height: Int, framerate: Int) {
            if (!HostForegroundService.isMediaProjectionReady()) {
                isActivelyCapturing = false
                capturerObserver?.onCapturerStarted(false)
                return
            }
            val helper = surfaceHelper ?: return
            val observer = capturerObserver ?: return
            val w = alignEven(width.coerceIn(360, 1280))
            val h = alignEven(height.coerceIn(360, 1280))
            currentWidth = w
            currentHeight = h

            stopDisplayOnly()
            runCatching {
                helper.setTextureSize(w, h)
                val surface = Surface(helper.surfaceTexture)
                val dpi = context.resources.displayMetrics.densityDpi.coerceAtLeast(160)
                val vd = HostForegroundService.createSharedVirtualDisplay(
                    name = "WiFiLinkWebRtcDisplay",
                    width = w,
                    height = h,
                    dpi = dpi,
                    surface = surface,
                    handler = helper.handler,
                )
                if (vd != null) {
                    outputSurface = surface
                    virtualDisplay = vd
                    isActivelyCapturing = true
                    observer.onCapturerStarted(true)
                    helper.stopListening()
                    helper.startListening { frame ->
                        observer.onFrameCaptured(frame)
                    }
                } else {
                    runCatching { surface.release() }
                    isActivelyCapturing = false
                    observer.onCapturerStarted(false)
                }
            }.onFailure { err ->
                Log.w(TAG, "SharedProjectionVideoCapturer startCapture failed: ${err.message}")
                stopDisplayOnly()
                isActivelyCapturing = false
                observer.onCapturerStarted(false)
            }
        }

        override fun stopCapture() {
            val wasCapturing = isActivelyCapturing
            isActivelyCapturing = false
            stopDisplayOnly()
            if (wasCapturing) {
                capturerObserver?.onCapturerStopped()
            }
        }

        override fun changeCaptureFormat(width: Int, height: Int, framerate: Int) {
            if (!isActivelyCapturing) return
            val helper = surfaceHelper ?: return
            val w = alignEven(width.coerceIn(360, 1280))
            val h = alignEven(height.coerceIn(360, 1280))
            if (w == currentWidth && h == currentHeight) return
            currentWidth = w
            currentHeight = h
            val dpi = context.resources.displayMetrics.densityDpi.coerceAtLeast(160)
            runCatching {
                helper.setTextureSize(w, h)
                virtualDisplay?.resize(w, h, dpi)
            }
        }

        override fun dispose() {
            stopCapture()
            surfaceHelper = null
            capturerObserver = null
        }

        override fun isScreencast(): Boolean = true

        private fun stopDisplayOnly() {
            runCatching { surfaceHelper?.stopListening() }
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { outputSurface?.release() }
            outputSurface = null
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val factoryLock = Any()

    @Volatile
    private var eglBase: EglBase? = null

    @Volatile
    private var peerConnectionFactory: PeerConnectionFactory? = null

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

    private val _controllerSessionActive = MutableStateFlow(false)
    val controllerSessionActive: StateFlow<Boolean> = _controllerSessionActive.asStateFlow()

    private val _hostSessionActive = MutableStateFlow(false)
    val hostSessionActive: StateFlow<Boolean> = _hostSessionActive.asStateFlow()

    private val _iceState = MutableStateFlow("IDLE")
    val iceState: StateFlow<String> = _iceState.asStateFlow()

    private val _latencyMs = MutableStateFlow(-1L)
    val latencyMs: StateFlow<Long> = _latencyMs.asStateFlow()

    private val _connectionQuality = MutableStateFlow(HybridConnectionQuality.OFFLINE)
    val connectionQuality: StateFlow<HybridConnectionQuality> = _connectionQuality.asStateFlow()

    private val _usingTurnRelay = MutableStateFlow(false)
    val usingTurnRelay: StateFlow<Boolean> = _usingTurnRelay.asStateFlow()

    private val _statusDetail = MutableStateFlow("WebRTC standby")
    val statusDetail: StateFlow<String> = _statusDetail.asStateFlow()

    private val _controllerTargetDeviceId = MutableStateFlow<String?>(null)
    val controllerTargetDeviceId: StateFlow<String?> = _controllerTargetDeviceId.asStateFlow()

    // Controller state
    private var controllerPc: PeerConnection? = null
    private var controllerControlChannel: DataChannel? = null
    private var controllerVideoFramesChannel: DataChannel? = null
    private var controllerAudioFramesChannel: DataChannel? = null
    private var controllerSignalingJob: Job? = null
    private var controllerStatsJob: Job? = null
    private var activeControllerUserId: String? = null
    private var activeControllerSessionId: String? = null
    private val controllerAppliedIce = ConcurrentHashMap.newKeySet<String>()

    // Host state
    private var hostListenerJob: Job? = null
    private var hostSessionObserverJob: Job? = null
    private var hostAudioSenderJob: Job? = null
    private var hostPc: PeerConnection? = null
    private var hostControlChannel: DataChannel? = null
    private var hostVideoFramesChannel: DataChannel? = null
    private var hostAudioFramesChannel: DataChannel? = null
    private var hostSharedCapturer: SharedProjectionVideoCapturer? = null
    private var hostVideoSource: VideoSource? = null
    private var hostVideoTrack: VideoTrack? = null
    private var hostVideoSender: RtpSender? = null
    private var hostSurfaceTextureHelper: SurfaceTextureHelper? = null
    private var activeHostUserId: String? = null
    private var activeHostSessionId: String? = null
    private val hostAppliedIce = ConcurrentHashMap.newKeySet<String>()
    private val hostControlWriteMutex = Mutex()
    private val hostVideoWriteMutex = Mutex()
    private val hostFrameCooldown = AtomicLong(0L)
    private val hostAudioQueue = Channel<AudioFramePacket>(
        capacity = 24,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    fun getOrCreateEglContext(): EglBase.Context {
        ensureFactoryInitialized()
        return requireNotNull(eglBase).eglBaseContext
    }

    private fun ensureFactoryInitialized(): PeerConnectionFactory {
        synchronized(factoryLock) {
            peerConnectionFactory?.let { return it }
            val egl = eglBase ?: EglBase.create().also { eglBase = it }
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions(),
            )
            val encoderFactory = DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)
            val decoderFactory = DefaultVideoDecoderFactory(egl.eglBaseContext)
            val factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()
            peerConnectionFactory = factory
            return factory
        }
    }

    private fun buildIceServers(
        turnUrl: String,
        turnUsername: String,
        turnCredential: String,
    ): List<PeerConnection.IceServer> {
        val list = mutableListOf<PeerConnection.IceServer>()
        DEFAULT_STUN_URLS.forEach { stun ->
            list += PeerConnection.IceServer.builder(stun).createIceServer()
        }
        val cleanTurn = turnUrl.trim()
        if (cleanTurn.startsWith("turn:") || cleanTurn.startsWith("turns:") || cleanTurn.startsWith("stun:")) {
            val builder = PeerConnection.IceServer.builder(cleanTurn)
            if (turnUsername.isNotBlank()) builder.setUsername(turnUsername.trim())
            if (turnCredential.isNotBlank()) builder.setPassword(turnCredential)
            list += builder.createIceServer()
            _usingTurnRelay.value = cleanTurn.startsWith("turn")
        } else {
            _usingTurnRelay.value = false
        }
        return list
    }

    fun onHostMediaProjectionAvailable() {
        val capturer = hostSharedCapturer ?: return
        if (!HostForegroundService.isMediaProjectionReady()) return
        val (w, h) = currentHostCaptureDimensions()
        capturer.startCapture(w, h, 30)
        if (capturer.isActivelyCapturing) {
            sendHostControlBroadcast(
                ControlMessage.StreamStatus(
                    active = true,
                    width = w,
                    height = h,
                    message = "WebRTC Screen Share active",
                ),
            )
        }
    }

    fun onHostMediaProjectionStopped() {
        val wasCapturing = hostSharedCapturer?.isActivelyCapturing == true
        hostSharedCapturer?.stopCapture()
        if (wasCapturing) {
            sendHostControlBroadcast(
                ControlMessage.StreamStatus(
                    active = false,
                    message = "Screen capture stopped",
                ),
            )
        }
    }

    fun onHostCameraStateChanged(active: Boolean) {
        if (active) {
            if (hostSharedCapturer?.isActivelyCapturing == true) {
                hostSharedCapturer?.stopCapture()
            }
        } else if (_hostSessionActive.value && HostForegroundService.isMediaProjectionReady()) {
            onHostMediaProjectionAvailable()
        }
    }

    fun onHostScreenDimensionsChanged(width: Int, height: Int) {
        val capturer = hostSharedCapturer ?: return
        if (!capturer.isActivelyCapturing || width <= 0 || height <= 0) return
        val (w, h) = scaleKeepingAspect(width, height, maxDimension = 1280)
        capturer.changeCaptureFormat(w, h, 30)
    }

    @Suppress("UNUSED_PARAMETER")
    fun attachMediaProjectionConsent(data: Intent) {
        onHostMediaProjectionAvailable()
    }

    fun clearMediaProjectionConsent() {
        onHostMediaProjectionStopped()
    }

    fun startControllerSession(
        userId: String,
        parentDeviceId: String,
        targetDeviceId: String,
        targetDeviceName: String,
        targetPlatform: DevicePlatform,
        targetFingerprint: String,
        qualityPreset: StreamQualityPreset,
        turnUrl: String,
        turnUsername: String,
        turnCredential: String,
        onSessionConnected: (String) -> Unit = {},
        onSessionFailed: (String) -> Unit = {},
    ) {
        stopControllerSession(reason = "Starting new online WebRTC session")
        val factory = runCatching { ensureFactoryInitialized() }.getOrElse { err ->
            onSessionFailed("WebRTC init failed: ${err.localizedMessage}")
            return
        }

        _controllerTargetDeviceId.value = targetDeviceId
        _iceState.value = "GATHERING"
        _statusDetail.value = "Creating encrypted WebRTC offer for $targetDeviceName..."
        _connectionQuality.value = HybridConnectionQuality.FAIR
        controllerAppliedIce.clear()

        val rtcConfig = PeerConnection.RTCConfiguration(
            buildIceServers(turnUrl, turnUsername, turnCredential),
        ).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = factory.createPeerConnection(
            rtcConfig,
            object : SimplePeerConnectionObserver() {
                override fun onIceCandidate(candidate: IceCandidate) {
                    val sid = activeControllerSessionId ?: return
                    val dto = WebRtcIceCandidateDto(candidate.sdpMid, candidate.sdpMLineIndex, candidate.sdp)
                    val raw = WireCodec.json.encodeToString(WebRtcIceCandidateDto.serializer(), dto)
                    scope.launch {
                        repository.appendIceCandidate(userId, sid, isParent = true, candidateJson = raw)
                    }
                }

                override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                    val track = receiver?.track() as? VideoTrack ?: return
                    track.setEnabled(true)
                    _remoteVideoTrack.value = track
                    client.updateExternalMetrics { current ->
                        current.copy(isScreenReceiving = true, remoteInputReady = true)
                    }
                }

                override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                    handleControllerIceState(newState, userId, onSessionConnected, onSessionFailed)
                }
            },
        )
        if (pc == null) {
            onSessionFailed("Unable to allocate WebRTC PeerConnection")
            return
        }
        controllerPc = pc
        activeControllerUserId = userId

        val controlInit = DataChannel.Init().apply { ordered = true }
        val controlDc = pc.createDataChannel(DATA_CHANNEL_CONTROL, controlInit)
        controllerControlChannel = controlDc
        attachControllerControlChannel(
            dc = controlDc,
            targetDeviceId = targetDeviceId,
            targetDeviceName = targetDeviceName,
            targetPlatform = targetPlatform,
            targetFingerprint = targetFingerprint,
            qualityPreset = qualityPreset,
            onSessionConnected = onSessionConnected,
        )

        val videoFramesInit = DataChannel.Init().apply { ordered = true }
        val videoDc = pc.createDataChannel(DATA_CHANNEL_VIDEO_FRAMES, videoFramesInit)
        controllerVideoFramesChannel = videoDc
        attachControllerVideoFramesChannel(videoDc)

        val audioFramesInit = DataChannel.Init().apply { ordered = true }
        val audioDc = pc.createDataChannel(DATA_CHANNEL_AUDIO_FRAMES, audioFramesInit)
        controllerAudioFramesChannel = audioDc
        attachControllerAudioFramesChannel(audioDc)

        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
        }

        pc.createOffer(
            object : SimpleSdpObserver() {
                override fun onCreateSuccess(sdp: SessionDescription) {
                    pc.setLocalDescription(
                        object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                scope.launch {
                                    val tokenHash = sha256Hex(UUID.randomUUID().toString() + System.nanoTime())
                                    val createRes = repository.createWebRtcSession(
                                        parentDeviceId = parentDeviceId,
                                        childDeviceId = targetDeviceId,
                                        sessionTokenHash = tokenHash,
                                        sdpOffer = sdp.description,
                                        targetUserId = userId,
                                    )
                                    val sessionId = createRes.getOrNull()
                                    if (sessionId == null) {
                                        val msg = createRes.exceptionOrNull()?.localizedMessage
                                            ?: "Failed to publish WebRTC offer (ensure device is paired as Parent & child approved)."
                                        stopControllerSession(msg)
                                        onSessionFailed(msg)
                                        return@launch
                                    }
                                    activeControllerSessionId = sessionId
                                    _statusDetail.value = "Waiting for $targetDeviceName to answer via Firebase..."
                                    observeControllerSessionSignaling(userId, sessionId, onSessionFailed)
                                }
                            }

                            override fun onSetFailure(err: String?) {
                                val msg = "WebRTC local SDP error: $err"
                                stopControllerSession(msg)
                                onSessionFailed(msg)
                            }
                        },
                        sdp,
                    )
                }

                override fun onCreateFailure(err: String?) {
                    val msg = "WebRTC offer creation failed: $err"
                    stopControllerSession(msg)
                    onSessionFailed(msg)
                }
            },
            constraints,
        )
    }

    private fun attachControllerControlChannel(
        dc: DataChannel,
        targetDeviceId: String,
        targetDeviceName: String,
        targetPlatform: DevicePlatform,
        targetFingerprint: String,
        qualityPreset: StreamQualityPreset,
        onSessionConnected: (String) -> Unit,
    ) {
        dc.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}

                override fun onStateChange() {
                    val st = dc.state()
                    if (st == DataChannel.State.OPEN) {
                        _controllerSessionActive.value = true
                        _connectionQuality.value = HybridConnectionQuality.GOOD
                        _statusDetail.value = "Connected online via WebRTC DataChannel & Media"
                        val metrics = SessionMetrics(
                            peerId = targetDeviceId,
                            peerName = targetDeviceName,
                            peerPlatform = targetPlatform,
                            peerFingerprint = targetFingerprint,
                            host = "Online WebRTC",
                            port = 443,
                            tlsProtocol = "WebRTC DTLS-SRTP",
                            isScreenReceiving = _remoteVideoTrack.value != null,
                            remoteInputReady = true,
                        )
                        client.attachExternalSession(
                            metrics = metrics,
                            sender = { msg -> sendControlOverChannel(controllerControlChannel, msg) },
                            onDisconnect = { reason ->
                                scope.launch { stopControllerSession(reason) }
                            },
                        )
                        sendControlOverChannel(
                            dc,
                            ControlMessage.StreamControl(
                                requestKeyframe = true,
                                targetBitrateBps = qualityPreset.initialBitrateBps,
                                maxWidth = qualityPreset.maxWidth,
                                maxHeight = qualityPreset.maxHeight,
                            ),
                        )
                        sendControlOverChannel(dc, ControlMessage.SystemInfoRequest)
                        sendControlOverChannel(dc, ControlMessage.FileListRequest(""))
                        startControllerStatsLoop()
                        onSessionConnected("Online WebRTC")
                    } else if (st == DataChannel.State.CLOSED) {
                        if (_controllerSessionActive.value) {
                            scope.launch { stopControllerSession("Remote WebRTC channel closed") }
                        }
                    }
                }

                override fun onMessage(buffer: DataChannel.Buffer) {
                    if (buffer.binary) return
                    val bytes = ByteArray(buffer.data.remaining())
                    buffer.data.get(bytes)
                    runCatching {
                        val msg = WireCodec.json.decodeFromString(
                            ControlMessage.serializer(),
                            bytes.decodeToString(),
                        )
                        client.injectExternalControlMessage(msg)
                    }.onFailure { err ->
                        Log.w(TAG, "Decode control msg error: ${err.message}")
                    }
                }
            },
        )
    }

    private fun attachControllerVideoFramesChannel(dc: DataChannel) {
        dc.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}
                override fun onStateChange() {}
                override fun onMessage(buffer: DataChannel.Buffer) {
                    if (!buffer.binary) return
                    val packet = decodeBinaryVideoFrame(buffer.data) ?: return
                    client.injectExternalVideoFrame(packet)
                }
            },
        )
    }

    private fun attachControllerAudioFramesChannel(dc: DataChannel) {
        dc.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}
                override fun onStateChange() {}
                override fun onMessage(buffer: DataChannel.Buffer) {
                    if (!buffer.binary) return
                    val packet = decodeBinaryAudioFrame(buffer.data) ?: return
                    client.injectExternalAudioFrame(packet)
                }
            },
        )
    }

    private fun observeControllerSessionSignaling(
        userId: String,
        sessionId: String,
        onSessionFailed: (String) -> Unit,
    ) {
        controllerSignalingJob?.cancel()
        controllerSignalingJob = scope.launch {
            var answerApplied = false
            val timeoutJob = launch {
                delay(22_000L)
                if (!answerApplied && !_controllerSessionActive.value) {
                    val msg = "Online target did not respond within 22s (ensure target app is active & paired)."
                    stopControllerSession(msg)
                    onSessionFailed(msg)
                }
            }
            repository.observeWebRtcSession(userId, sessionId).collectLatest { doc ->
                if (doc == null) return@collectLatest
                if (doc.statusEnum() == WebRtcSessionStatus.CLOSED || doc.statusEnum() == WebRtcSessionStatus.EXPIRED) {
                    timeoutJob.cancel()
                    if (_controllerSessionActive.value) {
                        stopControllerSession("Remote session closed")
                    }
                    return@collectLatest
                }
                if (!answerApplied && doc.sdpAnswer.isNotBlank()) {
                    answerApplied = true
                    timeoutJob.cancel()
                    controllerPc?.setRemoteDescription(
                        object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                _statusDetail.value = "Negotiating P2P ICE path..."
                            }

                            override fun onSetFailure(err: String?) {
                                Log.w(TAG, "Failed remote SDP answer: $err")
                            }
                        },
                        SessionDescription(SessionDescription.Type.ANSWER, doc.sdpAnswer),
                    )
                }
                doc.childIceCandidates.forEach { rawJson ->
                    if (controllerAppliedIce.add(rawJson)) {
                        runCatching {
                            val dto = WireCodec.json.decodeFromString(WebRtcIceCandidateDto.serializer(), rawJson)
                            controllerPc?.addIceCandidate(IceCandidate(dto.sdpMid, dto.sdpMLineIndex, dto.candidate))
                        }
                    }
                }
            }
        }
    }

    private fun handleControllerIceState(
        newState: PeerConnection.IceConnectionState,
        userId: String,
        onSessionConnected: (String) -> Unit,
        onSessionFailed: (String) -> Unit,
    ) {
        _iceState.value = newState.name
        when (newState) {
            PeerConnection.IceConnectionState.CONNECTED,
            PeerConnection.IceConnectionState.COMPLETED -> {
                _connectionQuality.value = HybridConnectionQuality.EXCELLENT
                _statusDetail.value = "Online WebRTC P2P Connected"
                val sid = activeControllerSessionId
                if (sid != null) {
                    scope.launch {
                        repository.updateWebRtcSessionStatus(
                            userId,
                            sid,
                            WebRtcSessionStatus.CONNECTED,
                            HybridConnectionQuality.EXCELLENT.name,
                        )
                    }
                }
                onSessionConnected("Online WebRTC")
            }
            PeerConnection.IceConnectionState.DISCONNECTED -> {
                _connectionQuality.value = HybridConnectionQuality.POOR
                _statusDetail.value = "Network interrupted — attempting ICE restart..."
                controllerPc?.restartIce()
            }
            PeerConnection.IceConnectionState.FAILED -> {
                _connectionQuality.value = HybridConnectionQuality.OFFLINE
                _statusDetail.value = "WebRTC ICE connection failed (TURN recommended on strict NAT)"
                if (!_controllerSessionActive.value) {
                    onSessionFailed("WebRTC ICE negotiation failed across current NAT/firewall.")
                }
            }
            PeerConnection.IceConnectionState.CLOSED -> {
                _connectionQuality.value = HybridConnectionQuality.OFFLINE
            }
            else -> {}
        }
    }

    private fun startControllerStatsLoop() {
        controllerStatsJob?.cancel()
        controllerStatsJob = scope.launch {
            while (isActive && _controllerSessionActive.value) {
                delay(2_000L)
                val now = System.currentTimeMillis()
                sendControlOverChannel(controllerControlChannel, ControlMessage.HeartbeatPing(now, now))
                controllerPc?.getStats { report ->
                    var rttSec: Double? = null
                    for (stats in report.statsMap.values) {
                        if (stats.type == "candidate-pair") {
                            val state = stats.members["state"]?.toString()
                            if (state == "succeeded") {
                                val rawRtt = (stats.members["currentRoundTripTime"] as? Number)?.toDouble()
                                if (rawRtt != null && rawRtt > 0) {
                                    rttSec = rawRtt
                                    break
                                }
                            }
                        }
                    }
                    val ms = rttSec?.let { (it * 1000.0).toLong().coerceAtLeast(1L) } ?: _latencyMs.value
                    if (ms > 0) {
                        _latencyMs.value = ms
                        val qual = when {
                            ms < 60L -> HybridConnectionQuality.EXCELLENT
                            ms < 140L -> HybridConnectionQuality.GOOD
                            ms < 300L -> HybridConnectionQuality.FAIR
                            else -> HybridConnectionQuality.POOR
                        }
                        _connectionQuality.value = qual
                        client.updateExternalMetrics { it.copy(rttMs = ms) }
                    }
                }
            }
        }
    }

    fun restartIce() {
        controllerPc?.restartIce()
        hostPc?.restartIce()
        _statusDetail.value = "Refreshing WebRTC ICE candidates after network switch..."
    }

    fun stopControllerSession(reason: String = "Online session closed") {
        controllerStatsJob?.cancel()
        controllerStatsJob = null
        controllerSignalingJob?.cancel()
        controllerSignalingJob = null
        val uid = activeControllerUserId
        val sid = activeControllerSessionId
        activeControllerUserId = null
        activeControllerSessionId = null
        if (uid != null && sid != null) {
            scope.launch {
                repository.updateWebRtcSessionStatus(uid, sid, WebRtcSessionStatus.CLOSED)
            }
        }
        runCatching { controllerControlChannel?.close() }
        runCatching { controllerVideoFramesChannel?.close() }
        runCatching { controllerAudioFramesChannel?.close() }
        controllerControlChannel = null
        controllerVideoFramesChannel = null
        controllerAudioFramesChannel = null
        runCatching { controllerPc?.close() }
        runCatching { controllerPc?.dispose() }
        controllerPc = null
        _remoteVideoTrack.value = null
        _controllerSessionActive.value = false
        _controllerTargetDeviceId.value = null
        _iceState.value = "IDLE"
        _latencyMs.value = -1L
        _connectionQuality.value = HybridConnectionQuality.OFFLINE
        _statusDetail.value = reason
        if (client.hasExternalSession()) {
            client.detachExternalSession(reason)
        }
    }

    // =========================================================================
    // HOST / CHILD INCOMING WEBRTC SESSION HANDLER
    // =========================================================================

    fun startHostOfferListener(
        userId: String,
        localDeviceId: String,
        turnUrl: String,
        turnUsername: String,
        turnCredential: String,
        onRemoteControllerEvent: (event: String, details: String) -> Unit = { _, _ -> },
    ) {
        hostListenerJob?.cancel()
        hostListenerJob = scope.launch {
            repository.observeIncomingWebRtcOffers(userId, localDeviceId).collectLatest { offers ->
                val latest = offers.maxByOrNull { it.expiresAtMs } ?: return@collectLatest
                if (latest.id.isBlank() || latest.id == activeHostSessionId) return@collectLatest
                if (latest.sdpOffer.isBlank()) return@collectLatest
                acceptIncomingHostOffer(
                    userId = userId,
                    offer = latest,
                    turnUrl = turnUrl,
                    turnUsername = turnUsername,
                    turnCredential = turnCredential,
                    onRemoteControllerEvent = onRemoteControllerEvent,
                )
            }
        }
    }

    fun stopHostOfferListener() {
        hostListenerJob?.cancel()
        hostListenerJob = null
        stopHostSession("Host stopped online listener")
    }

    private fun acceptIncomingHostOffer(
        userId: String,
        offer: WebRtcSessionDoc,
        turnUrl: String,
        turnUsername: String,
        turnCredential: String,
        onRemoteControllerEvent: (String, String) -> Unit,
    ) {
        stopHostSession("Replacing previous remote WebRTC session")
        val factory = runCatching { ensureFactoryInitialized() }.getOrNull() ?: return
        activeHostUserId = userId
        activeHostSessionId = offer.id
        hostAppliedIce.clear()

        val rtcConfig = PeerConnection.RTCConfiguration(
            buildIceServers(turnUrl, turnUsername, turnCredential),
        ).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = factory.createPeerConnection(
            rtcConfig,
            object : SimplePeerConnectionObserver() {
                override fun onIceCandidate(candidate: IceCandidate) {
                    val dto = WebRtcIceCandidateDto(candidate.sdpMid, candidate.sdpMLineIndex, candidate.sdp)
                    val raw = WireCodec.json.encodeToString(WebRtcIceCandidateDto.serializer(), dto)
                    scope.launch {
                        repository.appendIceCandidate(userId, offer.id, isParent = false, candidateJson = raw)
                    }
                }

                override fun onDataChannel(dc: DataChannel) {
                    when (dc.label()) {
                        DATA_CHANNEL_CONTROL -> attachHostControlChannel(dc, offer.id)
                        DATA_CHANNEL_VIDEO_FRAMES -> attachHostVideoFramesChannel(dc, offer.id)
                        DATA_CHANNEL_AUDIO_FRAMES -> attachHostAudioFramesChannel(dc)
                    }
                }

                override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                    _iceState.value = newState.name
                    when (newState) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            _hostSessionActive.value = true
                            _connectionQuality.value = HybridConnectionQuality.EXCELLENT
                            onRemoteControllerEvent("ONLINE_VIEWER_CONNECTED", "Parent connected over WebRTC")
                        }
                        PeerConnection.IceConnectionState.DISCONNECTED -> {
                            pcRefRestart()
                        }
                        PeerConnection.IceConnectionState.FAILED,
                        PeerConnection.IceConnectionState.CLOSED -> {
                            if (_hostSessionActive.value) {
                                scope.launch { stopHostSession("WebRTC connection closed") }
                            }
                        }
                        else -> {}
                    }
                }

                private fun pcRefRestart() {
                    hostPc?.restartIce()
                }
            },
        ) ?: return
        hostPc = pc

        startHostAudioSenderLoop()
        // Always pre-attach shared VideoTrack before answering SDP so MediaProjection consent can start streaming mid-session without renegotiation
        attachSharedCapturerToPeerConnection(pc)

        pc.setRemoteDescription(
            object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    pc.createAnswer(
                        object : SimpleSdpObserver() {
                            override fun onCreateSuccess(answerSdp: SessionDescription) {
                                pc.setLocalDescription(
                                    object : SimpleSdpObserver() {
                                        override fun onSetSuccess() {
                                            scope.launch {
                                                repository.submitWebRtcAnswer(userId, offer.id, answerSdp.description)
                                                observeHostSessionIce(userId, offer.id)
                                            }
                                        }
                                    },
                                    answerSdp,
                                )
                            }
                        },
                        MediaConstraints(),
                    )
                }
            },
            SessionDescription(SessionDescription.Type.OFFER, offer.sdpOffer),
        )
    }

    private fun startHostAudioSenderLoop() {
        hostAudioSenderJob?.cancel()
        while (hostAudioQueue.tryReceive().isSuccess) {
            // Clear stale buffered frames
        }
        hostAudioSenderJob = scope.launch {
            for (frame in hostAudioQueue) {
                if (!_hostSessionActive.value) continue
                val dc = hostAudioFramesChannel ?: continue
                if (dc.state() != DataChannel.State.OPEN) continue
                if (dc.bufferedAmount() > MAX_AUDIO_BUFFERED_BYTES) continue
                val buf = encodeBinaryAudioFrame(frame)
                runCatching { dc.send(DataChannel.Buffer(buf, true)) }
            }
        }
    }

    private fun attachHostControlChannel(dc: DataChannel, sessionId: String) {
        hostControlChannel = dc
        dc.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}
                override fun onStateChange() {
                    if (dc.state() == DataChannel.State.OPEN) {
                        _hostSessionActive.value = true
                        val hwCapturing = hostSharedCapturer?.isActivelyCapturing == true
                        val (w, h) = currentHostCaptureDimensions()
                        scope.launch {
                            hostControlWriteMutex.withLock {
                                sendControlOverChannel(
                                    dc,
                                    ControlMessage.StreamStatus(
                                        active = hwCapturing,
                                        width = if (hwCapturing) w else 0,
                                        height = if (hwCapturing) h else 0,
                                        message = if (hwCapturing) "WebRTC hardware stream active" else "UI mirror stream active",
                                    ),
                                )
                                HostForegroundService.currentActiveAudioStatus()?.let { audioStatus ->
                                    sendControlOverChannel(dc, audioStatus)
                                }
                                HostForegroundService.currentActiveCameraStatus()?.let { camStatus ->
                                    sendControlOverChannel(dc, camStatus)
                                }
                            }
                        }
                    } else if (dc.state() == DataChannel.State.CLOSED) {
                        server.cleanupExternalSession(sessionId)
                    }
                }

                override fun onMessage(buffer: DataChannel.Buffer) {
                    if (buffer.binary) return
                    val bytes = ByteArray(buffer.data.remaining())
                    buffer.data.get(bytes)
                    val msg = runCatching {
                        WireCodec.json.decodeFromString(
                            ControlMessage.serializer(),
                            bytes.decodeToString(),
                        )
                    }.getOrNull() ?: return

                    if (msg is ControlMessage.DisconnectNotice) {
                        scope.launch { stopHostSession(msg.reason) }
                        return
                    }
                    if (msg is ControlMessage.StreamControl) {
                        adaptHostVideoBitrate(msg.targetBitrateBps)
                    }
                    scope.launch {
                        server.handleExternalControlMessage(
                            sessionKey = sessionId,
                            msg = msg,
                            reply = { resp ->
                                // Throttle slightly if DataChannel buffer backs up on large file transfers
                                var waits = 0
                                while ((hostControlChannel?.bufferedAmount() ?: 0L) > MAX_BUFFERED_BYTES && waits < 30) {
                                    delay(25L)
                                    waits++
                                }
                                hostControlWriteMutex.withLock {
                                    sendControlOverChannel(hostControlChannel, resp)
                                }
                            },
                        )
                    }
                }
            },
        )
    }

    private fun attachHostVideoFramesChannel(dc: DataChannel, sessionId: String) {
        hostVideoFramesChannel = dc
        dc.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}
                override fun onMessage(buffer: DataChannel.Buffer) {}
                override fun onStateChange() {
                    if (dc.state() == DataChannel.State.OPEN) {
                        _hostSessionActive.value = true
                        if (hostSharedCapturer?.isActivelyCapturing != true) {
                            scope.launch {
                                server.handleExternalControlMessage(
                                    sessionKey = "${sessionId}_video_ready",
                                    msg = ControlMessage.StreamControl(requestKeyframe = true),
                                    reply = {},
                                )
                            }
                        }
                    }
                }
            },
        )
    }

    private fun attachHostAudioFramesChannel(dc: DataChannel) {
        hostAudioFramesChannel = dc
        dc.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}
                override fun onMessage(buffer: DataChannel.Buffer) {}
                override fun onStateChange() {
                    if (dc.state() == DataChannel.State.OPEN) {
                        _hostSessionActive.value = true
                        HostForegroundService.currentActiveAudioStatus()?.let { audioStatus ->
                            sendHostControlBroadcast(audioStatus)
                        }
                    }
                }
            },
        )
    }

    private fun observeHostSessionIce(userId: String, sessionId: String) {
        hostSessionObserverJob?.cancel()
        hostSessionObserverJob = scope.launch {
            repository.observeWebRtcSession(userId, sessionId).collectLatest { doc ->
                if (doc == null) return@collectLatest
                if (doc.statusEnum() == WebRtcSessionStatus.CLOSED || doc.statusEnum() == WebRtcSessionStatus.EXPIRED) {
                    stopHostSession("Remote session closed by parent")
                    return@collectLatest
                }
                doc.parentIceCandidates.forEach { rawJson ->
                    if (hostAppliedIce.add(rawJson)) {
                        runCatching {
                            val dto = WireCodec.json.decodeFromString(WebRtcIceCandidateDto.serializer(), rawJson)
                            hostPc?.addIceCandidate(IceCandidate(dto.sdpMid, dto.sdpMLineIndex, dto.candidate))
                        }
                    }
                }
            }
        }
    }

    private fun attachSharedCapturerToPeerConnection(pc: PeerConnection) {
        releaseHostScreenCapturer()
        runCatching {
            val factory = ensureFactoryInitialized()
            val eglCtx = getOrCreateEglContext()
            val capturer = SharedProjectionVideoCapturer()
            val surfaceHelper = SurfaceTextureHelper.create("WebRtcScreenCapture", eglCtx)
            val source = factory.createVideoSource(capturer.isScreencast)
            capturer.initialize(surfaceHelper, context.applicationContext, source.capturerObserver)

            val track = factory.createVideoTrack("wifilink_screen", source)
            track.setEnabled(true)
            val sender = pc.addTrack(track, listOf("wifilink_stream"))

            hostSharedCapturer = capturer
            hostSurfaceTextureHelper = surfaceHelper
            hostVideoSource = source
            hostVideoTrack = track
            hostVideoSender = sender

            if (HostForegroundService.isMediaProjectionReady() && !HostForegroundService.isStreamingCamera.value) {
                val (maxW, maxH) = currentHostCaptureDimensions()
                capturer.startCapture(maxW, maxH, 30)
            }
        }.onFailure { err ->
            Log.e(TAG, "SharedProjectionVideoCapturer setup failed: ${err.message}", err)
            releaseHostScreenCapturer()
        }
    }

    private fun currentHostCaptureDimensions(): Pair<Int, Int> {
        val (rawW, rawH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = context.getSystemService(WindowManager::class.java)
            val bounds = wm?.maximumWindowMetrics?.bounds
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                bounds.width() to bounds.height()
            } else {
                val m = context.resources.displayMetrics
                m.widthPixels to m.heightPixels
            }
        } else {
            val m = context.resources.displayMetrics
            m.widthPixels to m.heightPixels
        }
        return scaleKeepingAspect(rawW, rawH, maxDimension = 1280)
    }

    private fun scaleKeepingAspect(width: Int, height: Int, maxDimension: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 720 to 1280
        val longest = maxOf(width, height)
        if (longest <= maxDimension) {
            return alignEven(width.coerceAtLeast(360)) to alignEven(height.coerceAtLeast(360))
        }
        val scale = maxDimension.toFloat() / longest.toFloat()
        return alignEven((width * scale).toInt().coerceAtLeast(360)) to
            alignEven((height * scale).toInt().coerceAtLeast(360))
    }

    private fun adaptHostVideoBitrate(targetBitrateBps: Int?) {
        val sender = hostVideoSender ?: return
        val bps = (targetBitrateBps ?: return).coerceIn(300_000, 8_000_000)
        runCatching {
            val params = sender.parameters
            params.encodings.forEach { enc ->
                enc.maxBitrateBps = bps
                enc.minBitrateBps = (bps / 4).coerceAtLeast(150_000)
            }
            sender.setParameters(params)
        }
    }

    fun sendHostAudioFrame(frame: AudioFramePacket) {
        if (!_hostSessionActive.value) return
        val dc = hostAudioFramesChannel ?: return
        if (dc.state() != DataChannel.State.OPEN) return
        hostAudioQueue.trySend(frame)
    }

    fun sendHostControlBroadcast(msg: ControlMessage) {
        if (!_hostSessionActive.value) return
        val dc = hostControlChannel ?: return
        if (dc.state() != DataChannel.State.OPEN) return
        scope.launch {
            hostControlWriteMutex.withLock {
                sendControlOverChannel(hostControlChannel, msg)
            }
        }
    }

    fun sendHostFallbackVideoFrame(frame: VideoFramePacket) {
        if (!_hostSessionActive.value) return
        if (hostSharedCapturer?.isActivelyCapturing == true && !HostForegroundService.isStreamingCamera.value) return
        val dc = hostVideoFramesChannel ?: return
        if (dc.state() != DataChannel.State.OPEN) return
        if ((frame.flags and VideoFramePacket.FLAG_JPEG_IMAGE) == 0) return

        val now = System.currentTimeMillis()
        if (now - hostFrameCooldown.get() < 55L) return
        if (dc.bufferedAmount() > MAX_BUFFERED_BYTES / 2) return
        hostFrameCooldown.set(now)

        scope.launch {
            hostVideoWriteMutex.withLock {
                if (dc.state() != DataChannel.State.OPEN) return@withLock
                val buf = encodeBinaryVideoFrame(frame)
                runCatching { dc.send(DataChannel.Buffer(buf, true)) }
            }
        }
    }

    private fun releaseHostScreenCapturer() {
        runCatching { hostSharedCapturer?.stopCapture() }
        runCatching { hostSharedCapturer?.dispose() }
        hostSharedCapturer = null
        runCatching { hostVideoTrack?.dispose() }
        hostVideoTrack = null
        hostVideoSender = null
        runCatching { hostVideoSource?.dispose() }
        hostVideoSource = null
        runCatching { hostSurfaceTextureHelper?.dispose() }
        hostSurfaceTextureHelper = null
    }

    fun stopHostSession(reason: String = "Host stopped session") {
        hostSessionObserverJob?.cancel()
        hostSessionObserverJob = null
        hostAudioSenderJob?.cancel()
        hostAudioSenderJob = null
        while (hostAudioQueue.tryReceive().isSuccess) {
            // discard pending audio
        }
        val uid = activeHostUserId
        val sid = activeHostSessionId
        activeHostUserId = null
        activeHostSessionId = null
        if (sid != null) {
            server.cleanupExternalSession(sid)
        }
        if (uid != null && sid != null) {
            scope.launch {
                repository.updateWebRtcSessionStatus(uid, sid, WebRtcSessionStatus.CLOSED)
            }
        }
        releaseHostScreenCapturer()
        runCatching { hostControlChannel?.close() }
        runCatching { hostVideoFramesChannel?.close() }
        runCatching { hostAudioFramesChannel?.close() }
        hostControlChannel = null
        hostVideoFramesChannel = null
        hostAudioFramesChannel = null
        runCatching { hostPc?.close() }
        runCatching { hostPc?.dispose() }
        hostPc = null
        val wasHostActive = _hostSessionActive.getAndSet(false)
        if (wasHostActive && server.connectedClients.value.isEmpty()) {
            if (HostForegroundService.isStreamingAudio.value) {
                HostForegroundService.stopAudioStream(context)
            }
            if (HostForegroundService.isStreamingCamera.value) {
                HostForegroundService.stopCameraStream(context)
            }
        }
    }

    private fun MutableStateFlow<Boolean>.getAndSet(newValue: Boolean): Boolean {
        val prev = value
        value = newValue
        return prev
    }

    private fun sendControlOverChannel(dc: DataChannel?, msg: ControlMessage): Boolean {
        if (dc == null || dc.state() != DataChannel.State.OPEN) return false
        if (dc.bufferedAmount() > MAX_BUFFERED_BYTES * 2L) return false
        return runCatching {
            val payload = WireCodec.json.encodeToString(ControlMessage.serializer(), msg)
                .encodeToByteArray()
            dc.send(DataChannel.Buffer(ByteBuffer.wrap(payload), false))
        }.getOrDefault(false)
    }

    private fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private open class SimplePeerConnectionObserver : PeerConnection.Observer {
        override fun onSignalingChange(newState: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState) {}
        override fun onIceCandidate(candidate: IceCandidate) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onAddStream(stream: MediaStream) {}
        override fun onRemoveStream(stream: MediaStream) {}
        override fun onDataChannel(dataChannel: DataChannel) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {}
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }
}
