package com.example.host

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.WiFiLinkApplication
import com.example.core.model.AudioSourceMode
import com.example.core.model.ControlMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class HostForegroundService : Service() {
    companion object {
        private const val CHANNEL_ID = "wifilink_host_channel"
        private const val NOTIFICATION_ID = 49152

        const val ACTION_START_LISTENING = "com.example.action.START_LISTENING"
        const val ACTION_START_PROJECTION = "com.example.action.START_PROJECTION"
        const val ACTION_STOP_PROJECTION = "com.example.action.STOP_PROJECTION"
        const val ACTION_START_AUDIO_STREAM = "com.example.action.START_AUDIO_STREAM"
        const val ACTION_STOP_AUDIO_STREAM = "com.example.action.STOP_AUDIO_STREAM"
        const val ACTION_START_CAMERA_STREAM = "com.example.action.START_CAMERA_STREAM"
        const val ACTION_STOP_CAMERA_STREAM = "com.example.action.STOP_CAMERA_STREAM"
        const val ACTION_NOTIFY_HIGH_FPS_REQUEST = "com.example.action.NOTIFY_HIGH_FPS_REQUEST"
        const val ACTION_EMERGENCY_STOP = "com.example.action.EMERGENCY_STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_AUDIO_SOURCE = "extra_audio_source"
        const val EXTRA_CAMERA_USE_FRONT = "extra_camera_use_front"
        const val EXTRA_REQUEST_60FPS_CAPTURE = "extra_request_60fps_capture"

        private val _isSharingScreen = MutableStateFlow(false)
        val isSharingScreen: StateFlow<Boolean> = _isSharingScreen.asStateFlow()

        @androidx.annotation.VisibleForTesting
        internal fun setSharingScreenForTesting(active: Boolean) {
            _isSharingScreen.value = active
        }

        private val _isStreamingAudio = MutableStateFlow(false)
        val isStreamingAudio: StateFlow<Boolean> = _isStreamingAudio.asStateFlow()

        private val _isStreamingCamera = MutableStateFlow(false)
        val isStreamingCamera: StateFlow<Boolean> = _isStreamingCamera.asStateFlow()

        private val _cameraUseFront = MutableStateFlow(false)
        val cameraUseFront: StateFlow<Boolean> = _cameraUseFront.asStateFlow()

        private val _needsFreshProjectionConsent = MutableStateFlow(false)
        val needsFreshProjectionConsent: StateFlow<Boolean> = _needsFreshProjectionConsent.asStateFlow()

        private val _currentBitrateKbps = MutableStateFlow(6000)
        val currentBitrateKbps: StateFlow<Int> = _currentBitrateKbps.asStateFlow()

        @Volatile
        private var sharedProjection: MediaProjection? = null

        @Volatile
        private var sharedDensityDpi: Int = 320

        @Volatile
        private var currentAudioStatusSnapshot: ControlMessage.AudioStreamStatus? = null

        @Volatile
        private var currentCameraStatusSnapshot: ControlMessage.CameraStreamStatus? = null

        fun isMediaProjectionReady(): Boolean = sharedProjection != null

        fun currentActiveAudioStatus(): ControlMessage.AudioStreamStatus? =
            currentAudioStatusSnapshot?.takeIf { _isStreamingAudio.value && it.active }

        fun currentActiveCameraStatus(): ControlMessage.CameraStreamStatus? =
            currentCameraStatusSnapshot?.takeIf { _isStreamingCamera.value && it.active }

        fun createSharedVirtualDisplay(
            name: String,
            width: Int,
            height: Int,
            dpi: Int = sharedDensityDpi,
            surface: Surface,
            handler: Handler? = null,
        ): VirtualDisplay? {
            val projection = sharedProjection ?: return null
            return runCatching {
                projection.createVirtualDisplay(
                    name,
                    width,
                    height,
                    dpi.coerceAtLeast(160),
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    surface,
                    null,
                    handler,
                )
            }.getOrNull()
        }

        @Volatile
        private var isServiceRunning: Boolean = false

        @Volatile
        private var lastStartRequestMs: Long = 0L

        @Volatile
        private var lastKeepaliveEnsureMs: Long = 0L

        fun startListening(context: Context) {
            val now = System.currentTimeMillis()
            if (now - lastKeepaliveEnsureMs >= 60_000L) {
                lastKeepaliveEnsureMs = now
                BackgroundKeepaliveJobService.ensurePeriodicScheduled(context)
            }
            if (isServiceRunning || (now - lastStartRequestMs) < 3_000L) {
                return
            }
            lastStartRequestMs = now
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_START_LISTENING
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                BackgroundKeepaliveJobService.scheduleImmediateRecovery(context)
            }
        }

        fun notifyHighFpsRequested(context: Context) {
            if (_isSharingScreen.value) return
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_NOTIFY_HIGH_FPS_REQUEST
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun startScreenProjection(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_START_PROJECTION
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopScreenProjection(context: Context) {
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_STOP_PROJECTION
            }
            runCatching { context.startService(intent) }
        }

        fun startAudioStream(context: Context, source: AudioSourceMode) {
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_START_AUDIO_STREAM
                putExtra(EXTRA_AUDIO_SOURCE, source.name)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopAudioStream(context: Context) {
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_STOP_AUDIO_STREAM
            }
            runCatching { context.startService(intent) }
        }

        fun startCameraStream(context: Context, useFrontCamera: Boolean = false) {
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_START_CAMERA_STREAM
                putExtra(EXTRA_CAMERA_USE_FRONT, useFrontCamera)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopCameraStream(context: Context) {
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_STOP_CAMERA_STREAM
            }
            runCatching { context.startService(intent) }
        }

        fun emergencyStop(context: Context) {
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_EMERGENCY_STOP
            }
            runCatching { context.startService(intent) }
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var masterProjectionCallback: MediaProjection.Callback? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var streamer: MediaCodecScreenStreamer? = null
    private var audioStreamer: HostAudioStreamer? = null
    private var cameraStreamer: HostCameraStreamer? = null
    private var audioStreamRequested = false
    private var requestedAudioSource = AudioSourceMode.DEVICE_PLAYBACK
    private var highFpsPromptRequested = false
    private var deviceAudioConsentPending = false
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var wifiLowLatencyLock: WifiManager.WifiLock? = null

    private val appContainer
        get() = (application as WiFiLinkApplication).container

    @Volatile
    private var hasPromotedForeground: Boolean = false

    @Volatile
    private var lastForegroundSignature: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            null, ACTION_START_LISTENING -> {
                acquireBackgroundLocks()
                promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = _isStreamingAudio.value)
                appContainer.onBackgroundServiceWake(fromForegroundService = true)
            }
            ACTION_NOTIFY_HIGH_FPS_REQUEST -> {
                highFpsPromptRequested = !_isSharingScreen.value
                acquireBackgroundLocks()
                promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = _isStreamingAudio.value)
            }
            ACTION_START_PROJECTION -> {
                highFpsPromptRequested = false
                deviceAudioConsentPending = false
                acquireBackgroundLocks()
                promoteToForeground(isSharing = true, isAudioStreaming = _isStreamingAudio.value)
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && data != null) {
                    beginMediaProjection(resultCode, data)
                }
            }
            ACTION_STOP_PROJECTION -> {
                stopMediaProjection(requireFreshConsent = false)
                if (audioStreamRequested && requestedAudioSource == AudioSourceMode.DEVICE_PLAYBACK) {
                    stopAudioCapture("Screen Share stopped; Device Audio capture paused.")
                }
                promoteToForeground(isSharing = false, isAudioStreaming = _isStreamingAudio.value)
            }
            ACTION_START_AUDIO_STREAM -> {
                acquireBackgroundLocks()
                val sourceName = intent.getStringExtra(EXTRA_AUDIO_SOURCE)
                val source = sourceName?.let {
                    runCatching { AudioSourceMode.valueOf(it) }.getOrNull()
                } ?: AudioSourceMode.DEVICE_PLAYBACK
                requestedAudioSource = source
                audioStreamRequested = true
                beginAudioCapture(source)
            }
            ACTION_STOP_AUDIO_STREAM -> {
                audioStreamRequested = false
                deviceAudioConsentPending = false
                stopAudioCapture("Real-time audio stopped")
                promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = false)
            }
            ACTION_START_CAMERA_STREAM -> {
                acquireBackgroundLocks()
                val useFront = intent.getBooleanExtra(EXTRA_CAMERA_USE_FRONT, false)
                beginCameraCapture(useFront)
            }
            ACTION_STOP_CAMERA_STREAM -> {
                stopCameraCapture("Remote camera stopped")
                promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = _isStreamingAudio.value)
            }
            ACTION_EMERGENCY_STOP -> {
                highFpsPromptRequested = false
                deviceAudioConsentPending = false
                audioStreamRequested = false
                stopAudioCapture(null)
                stopCameraCapture(null)
                stopMediaProjection(requireFreshConsent = false)
                releaseBackgroundLocks()
                appContainer.hybridWebRtcEngine.stopHostSession("Emergency stop")
                appContainer.hybridConnectionManager.disconnectHybrid("Host triggered Emergency Stop")
                appContainer.server.disconnectActiveClient(reason = "Host triggered Emergency Stop")
                appContainer.server.stop()
                appContainer.nsdDiscoveryManager.stopAdvertising()
                cancelRestartKeepalive()
                BackgroundKeepaliveJobService.cancelAll(applicationContext)
                isServiceRunning = false
                hasPromotedForeground = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // Keep Host & Controller background connection alive when user swipes app from Recents
        acquireBackgroundLocks()
        promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = _isStreamingAudio.value)
        if (!appContainer.isHostManuallyPaused()) {
            scheduleRestartKeepalive()
        }
    }

    private fun scheduleRestartKeepalive() {
        BackgroundKeepaliveJobService.ensurePeriodicScheduled(applicationContext)
        BackgroundKeepaliveJobService.scheduleImmediateRecovery(applicationContext)
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager ?: return
            val pi = createKeepalivePendingIntent()
            val triggerAt = android.os.SystemClock.elapsedRealtime() + 3_000L
            am.set(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        }
    }

    private fun cancelRestartKeepalive() {
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager ?: return
            am.cancel(createKeepalivePendingIntent())
        }
    }

    private fun createKeepalivePendingIntent(): PendingIntent {
        val intent = Intent(applicationContext, HostForegroundService::class.java).apply {
            action = ACTION_START_LISTENING
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                applicationContext,
                49153,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        } else {
            PendingIntent.getService(
                applicationContext,
                49153,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }

    private fun acquireBackgroundLocks() {
        runCatching {
            if (cpuWakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                cpuWakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WiFiLink:BackgroundCpuLock")
            }
            if (cpuWakeLock?.isHeld == false) {
                cpuWakeLock?.acquire(60 * 60 * 1000L)
            }
        }
        runCatching {
            if (wifiLowLatencyLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLowLatencyLock = wm?.createWifiLock(mode, "WiFiLink:LowLatencyWifi")
            }
            if (wifiLowLatencyLock?.isHeld == false) {
                wifiLowLatencyLock?.acquire()
            }
        }
    }

    private fun releaseBackgroundLocks() {
        runCatching {
            if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release()
        }
        cpuWakeLock = null
        runCatching {
            if (wifiLowLatencyLock?.isHeld == true) wifiLowLatencyLock?.release()
        }
        wifiLowLatencyLock = null
    }

    private fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun promoteToForeground(
        isSharing: Boolean,
        isAudioStreaming: Boolean,
        isMicAudio: Boolean = isAudioStreaming && requestedAudioSource == AudioSourceMode.MICROPHONE,
        isCameraStreaming: Boolean = _isStreamingCamera.value,
    ) {
        val signature = (if (isSharing) 1 else 0) or
            (if (isAudioStreaming) 2 else 0) or
            (if (deviceAudioConsentPending) 4 else 0) or
            (if (highFpsPromptRequested) 8 else 0) or
            (if (isMicAudio) 16 else 0) or
            (if (isCameraStreaming) 32 else 0)
        if (hasPromotedForeground && signature == lastForegroundSignature) {
            return
        }
        lastForegroundSignature = signature
        hasPromotedForeground = true
        val notification = buildNotification(isSharing, isAudioStreaming, isCameraStreaming)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val includeMicFgs = isAudioStreaming &&
                isMicAudio &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                hasRecordAudioPermission()
            val includeCameraFgs = isCameraStreaming &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                hasCameraPermission()
            val baseBgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
            } else {
                0
            }
            var serviceTypes = baseBgType
            if (isSharing) {
                serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            if (includeMicFgs) {
                serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (includeCameraFgs) {
                serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (serviceTypes == 0) {
                runCatching { startForeground(NOTIFICATION_ID, notification) }
                return
            }
            runCatching {
                startForeground(NOTIFICATION_ID, notification, serviceTypes)
            }.onFailure {
                val safeFallback = baseBgType or
                    (if (isSharing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
                if (safeFallback != 0) {
                    runCatching { startForeground(NOTIFICATION_ID, notification, safeFallback) }
                } else {
                    runCatching { startForeground(NOTIFICATION_ID, notification) }
                }
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun beginAudioCapture(source: AudioSourceMode) {
        if (!hasRecordAudioPermission()) {
            _isStreamingAudio.value = false
            currentAudioStatusSnapshot = null
            promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = false)
            appContainer.server.notifyAudioStatus(
                ControlMessage.AudioStreamStatus(
                    active = false,
                    source = source,
                    message = "Grant Audio / Mic permission on Host to stream live audio.",
                ),
            )
            return
        }

        if (source == AudioSourceMode.DEVICE_PLAYBACK && mediaProjection == null) {
            deviceAudioConsentPending = true
            _isStreamingAudio.value = false
            currentAudioStatusSnapshot = null
            promoteToForeground(isSharing = false, isAudioStreaming = false)
            appContainer.server.notifyAudioStatus(
                ControlMessage.AudioStreamStatus(
                    active = false,
                    source = source,
                    message = "Tap Allow Screen & Audio on Host notification (or Gate 2) for Device Audio, or switch to Microphone.",
                ),
            )
            return
        }

        // Only request MICROPHONE FGS type when capturing Microphone; DEVICE_PLAYBACK uses MEDIA_PROJECTION FGS type.
        promoteToForeground(
            isSharing = _isSharingScreen.value,
            isAudioStreaming = true,
            isMicAudio = source == AudioSourceMode.MICROPHONE,
        )

        audioStreamer?.stop()
        val capture = HostAudioStreamer(
            onAudioFrame = { packet -> appContainer.server.sendAudioFrame(packet) },
            onStreamError = { errMsg ->
                _isStreamingAudio.value = false
                currentAudioStatusSnapshot = null
                promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = false)
                appContainer.server.notifyAudioStatus(
                    ControlMessage.AudioStreamStatus(
                        active = false,
                        source = source,
                        message = errMsg,
                    ),
                )
            },
        )
        val err = capture.start(
            context = this,
            sourceMode = source,
            mediaProjection = mediaProjection,
        )
        if (err != null) {
            capture.stop()
            audioStreamer = null
            _isStreamingAudio.value = false
            currentAudioStatusSnapshot = null
            if (source == AudioSourceMode.DEVICE_PLAYBACK && mediaProjection == null) {
                deviceAudioConsentPending = true
            }
            promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = false)
            appContainer.server.notifyAudioStatus(
                ControlMessage.AudioStreamStatus(
                    active = false,
                    source = source,
                    message = err,
                ),
            )
        } else {
            deviceAudioConsentPending = false
            audioStreamer = capture
            _isStreamingAudio.value = true
            val status = ControlMessage.AudioStreamStatus(
                active = true,
                source = source,
                sampleRateHz = capture.activeSampleRateHz,
                channels = capture.activeChannels,
                message = "Streaming ${source.label} (${capture.activeSampleRateHz / 1000} kHz)",
            )
            currentAudioStatusSnapshot = status
            appContainer.server.notifyAudioStatus(status)
        }
    }

    private fun stopAudioCapture(noticeMessage: String?) {
        audioStreamer?.stop()
        audioStreamer = null
        val wasStreaming = _isStreamingAudio.value
        _isStreamingAudio.value = false
        currentAudioStatusSnapshot = null
        if (wasStreaming || noticeMessage != null) {
            appContainer.server.notifyAudioStatus(
                ControlMessage.AudioStreamStatus(
                    active = false,
                    source = requestedAudioSource,
                    message = noticeMessage,
                ),
            )
        }
    }

    private fun beginCameraCapture(useFrontCamera: Boolean) {
        if (!hasCameraPermission()) {
            _isStreamingCamera.value = false
            _cameraUseFront.value = useFrontCamera
            currentCameraStatusSnapshot = null
            promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = _isStreamingAudio.value, isCameraStreaming = false)
            appContainer.server.notifyCameraStatus(
                ControlMessage.CameraStreamStatus(
                    active = false,
                    useFrontCamera = useFrontCamera,
                    message = "Grant Camera permission on Host to stream live camera.",
                ),
            )
            return
        }

        _cameraUseFront.value = useFrontCamera
        promoteToForeground(
            isSharing = _isSharingScreen.value,
            isAudioStreaming = _isStreamingAudio.value,
            isCameraStreaming = true,
        )

        cameraStreamer?.stop()
        val capture = HostCameraStreamer(
            onVideoFrame = { packet ->
                appContainer.server.sendVideoFrame(packet)
                appContainer.hybridWebRtcEngine.sendHostFallbackVideoFrame(packet)
            },
            onCameraError = { errMsg ->
                _isStreamingCamera.value = false
                currentCameraStatusSnapshot = null
                promoteToForeground(
                    isSharing = _isSharingScreen.value,
                    isAudioStreaming = _isStreamingAudio.value,
                    isCameraStreaming = false,
                )
                appContainer.server.notifyCameraStatus(
                    ControlMessage.CameraStreamStatus(
                        active = false,
                        useFrontCamera = _cameraUseFront.value,
                        message = errMsg,
                    ),
                )
                streamer?.requestKeyFrame()
            },
            onCameraOpened = { _, _, isFront ->
                val status = ControlMessage.CameraStreamStatus(
                    active = true,
                    useFrontCamera = isFront,
                    message = if (isFront) "Live Front Camera" else "Live Back Camera",
                )
                currentCameraStatusSnapshot = status
                appContainer.server.notifyCameraStatus(status)
            },
        )
        val err = capture.start(context = this, useFrontCamera = useFrontCamera)
        if (err != null) {
            capture.stop()
            cameraStreamer = null
            _isStreamingCamera.value = false
            currentCameraStatusSnapshot = null
            promoteToForeground(
                isSharing = _isSharingScreen.value,
                isAudioStreaming = _isStreamingAudio.value,
                isCameraStreaming = false,
            )
            appContainer.server.notifyCameraStatus(
                ControlMessage.CameraStreamStatus(
                    active = false,
                    useFrontCamera = useFrontCamera,
                    message = err,
                ),
            )
        } else {
            cameraStreamer = capture
            _isStreamingCamera.value = true
            val initialStatus = ControlMessage.CameraStreamStatus(
                active = true,
                useFrontCamera = useFrontCamera,
                message = if (useFrontCamera) "Starting Front Camera…" else "Starting Back Camera…",
            )
            currentCameraStatusSnapshot = initialStatus
            appContainer.server.notifyCameraStatus(initialStatus)
        }
    }

    private fun stopCameraCapture(noticeMessage: String?) {
        cameraStreamer?.stop()
        cameraStreamer = null
        val wasStreaming = _isStreamingCamera.value
        _isStreamingCamera.value = false
        currentCameraStatusSnapshot = null
        if (wasStreaming || noticeMessage != null) {
            appContainer.server.notifyCameraStatus(
                ControlMessage.CameraStreamStatus(
                    active = false,
                    useFrontCamera = _cameraUseFront.value,
                    message = noticeMessage,
                ),
            )
        }
        if (wasStreaming) {
            streamer?.requestKeyFrame()
        }
    }

    private fun beginMediaProjection(resultCode: Int, data: Intent) {
        stopMediaProjection(requireFreshConsent = false)
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching {
            projectionManager.getMediaProjection(resultCode, data)
        }.getOrNull()

        if (projection == null) {
            _isSharingScreen.value = false
            _needsFreshProjectionConsent.value = true
            promoteToForeground(isSharing = false, isAudioStreaming = _isStreamingAudio.value)
            return
        }

        val (displayW, displayH, dpi) = currentDisplayDimensions()
        val scaled = MediaCodecScreenStreamer.scaleKeepingAspect(displayW, displayH, maxDimension = 1280)

        val projectionCb = object : MediaProjection.Callback() {
            override fun onStop() {
                if (mediaProjection !== projection) return
                stopMediaProjection(requireFreshConsent = true)
                if (audioStreamRequested && requestedAudioSource == AudioSourceMode.DEVICE_PLAYBACK) {
                    stopAudioCapture("Screen capture stopped; Device Audio stream paused.")
                }
                appContainer.server.notifyStreamStatus(
                    ControlMessage.StreamStatus(
                        active = false,
                        message = "Screen capture stopped by system or user; fresh Host consent needed to resume.",
                    ),
                )
                promoteToForeground(isSharing = false, isAudioStreaming = _isStreamingAudio.value)
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                streamer?.handleCapturedContentResize(width, height)
                appContainer.hybridWebRtcEngine.onHostScreenDimensionsChanged(width, height)
            }
        }
        projection.registerCallback(projectionCb, mainHandler)

        masterProjectionCallback = projectionCb
        mediaProjection = projection
        sharedProjection = projection
        sharedDensityDpi = dpi
        deviceAudioConsentPending = false
        _needsFreshProjectionConsent.value = false
        _isSharingScreen.value = true

        val screenStreamer = MediaCodecScreenStreamer(
            mediaProjection = projection,
            densityDpi = dpi,
            initialWidth = scaled.first,
            initialHeight = scaled.second,
            initialBitrateBps = 6_000_000,
            onEncodedFrame = { packet ->
                if (!_isStreamingCamera.value) {
                    appContainer.server.sendVideoFrame(packet)
                }
            },
            onStreamDimensionsChanged = { w, h, bitrateBps ->
                _currentBitrateKbps.value = bitrateBps / 1000
                appContainer.server.notifyStreamStatus(
                    ControlMessage.StreamStatus(
                        active = true,
                        width = w,
                        height = h,
                        rotation = if (w > h) 90 else 0,
                        bitrateBps = bitrateBps,
                    ),
                )
            },
            onProjectionStopped = {
                if (mediaProjection === projection) {
                    stopMediaProjection(requireFreshConsent = true)
                }
            },
            registerProjectionCallback = false,
        )
        streamer = screenStreamer
        appContainer.activeStreamerController.attach(screenStreamer)
        screenStreamer.start()
        appContainer.hybridWebRtcEngine.onHostMediaProjectionAvailable()
        promoteToForeground(isSharing = true, isAudioStreaming = _isStreamingAudio.value)

        if (audioStreamRequested && requestedAudioSource == AudioSourceMode.DEVICE_PLAYBACK) {
            beginAudioCapture(AudioSourceMode.DEVICE_PLAYBACK)
        }
    }

    private fun stopMediaProjection(requireFreshConsent: Boolean) {
        appContainer.activeStreamerController.detach()
        appContainer.hybridWebRtcEngine.onHostMediaProjectionStopped()
        streamer?.stop()
        streamer = null
        val projection = mediaProjection
        val cb = masterProjectionCallback
        mediaProjection = null
        masterProjectionCallback = null
        if (sharedProjection === projection) {
            sharedProjection = null
        }
        if (cb != null) {
            runCatching { projection?.unregisterCallback(cb) }
        }
        runCatching { projection?.stop() }
        _isSharingScreen.value = false
        if (requireFreshConsent) {
            _needsFreshProjectionConsent.value = true
        }
        appContainer.server.notifyStreamStatus(
            ControlMessage.StreamStatus(
                active = false,
                message = "Host paused screen sharing",
            ),
        )
    }

    private fun currentDisplayDimensions(): Triple<Int, Int, Int> {
        val dpi = resources.displayMetrics.densityDpi.coerceAtLeast(160)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(WindowManager::class.java)
            val bounds = wm.maximumWindowMetrics.bounds
            return Triple(bounds.width(), bounds.height(), dpi)
        }
        return Triple(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels, dpi)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_host_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_host_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        isSharing: Boolean,
        isAudioStreaming: Boolean,
        isCameraStreaming: Boolean = _isStreamingCamera.value,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, HostForegroundService::class.java).apply { action = ACTION_EMERGENCY_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val boostIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_REQUEST_60FPS_CAPTURE, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = when {
            isCameraStreaming -> "WiFiLink Remote Camera Live"
            isSharing && isAudioStreaming -> "WiFiLink 60 FPS Screen & Audio Live"
            isSharing -> getString(R.string.host_notification_title_sharing)
            deviceAudioConsentPending -> "Controller Requested Device Audio"
            highFpsPromptRequested -> "Controller Requested 60 FPS Stream"
            isAudioStreaming -> "WiFiLink Live Audio Active"
            else -> "WiFiLink Active in Background"
        }
        val text = when {
            isCameraStreaming -> "Super Admin live camera feed active. Tap Emergency Stop to terminate."
            isSharing && isAudioStreaming -> "60 FPS screen & PCM audio active over LAN/WebRTC. Tap Emergency Stop to terminate."
            isSharing -> "30–60 FPS hardware screen & audio capture ready."
            deviceAudioConsentPending -> "Tap Allow Screen & Audio below to stream internal device playback audio."
            highFpsPromptRequested -> "Tap Enable 60 FPS below for smooth 30–60 FPS remote screen & device audio."
            isAudioStreaming -> "Live encrypted audio stream active in background."
            else -> "Running in background for LAN Host & Remote Control. Tap Enable 60 FPS if desired."
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
        if (!isSharing) {
            builder.addAction(
                android.R.drawable.ic_menu_camera,
                if (deviceAudioConsentPending) "Allow Screen & Audio" else "Enable 60 FPS",
                boostIntent,
            )
        }
        return builder
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.host_notification_action_stop),
                stopIntent,
            )
            .build()
    }

    override fun onDestroy() {
        isServiceRunning = false
        hasPromotedForeground = false
        highFpsPromptRequested = false
        deviceAudioConsentPending = false
        audioStreamRequested = false
        stopAudioCapture(null)
        stopCameraCapture(null)
        stopMediaProjection(requireFreshConsent = false)
        releaseBackgroundLocks()
        super.onDestroy()
    }
}

class ActiveStreamerController {
    @Volatile
    private var streamer: MediaCodecScreenStreamer? = null

    fun attach(instance: MediaCodecScreenStreamer) {
        streamer = instance
    }

    fun detach() {
        streamer = null
    }

    fun handleStreamControl(control: ControlMessage.StreamControl) {
        val active = streamer ?: return
        if (control.requestKeyframe) {
            active.requestKeyFrame()
        }
        control.targetBitrateBps?.let { active.updateBitrate(it) }
        if (control.maxWidth != null && control.maxHeight != null) {
            active.updateMaxBounds(control.maxWidth, control.maxHeight)
        }
    }
}
