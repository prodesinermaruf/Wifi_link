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
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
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
        const val ACTION_EMERGENCY_STOP = "com.example.action.EMERGENCY_STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_AUDIO_SOURCE = "extra_audio_source"

        private val _isSharingScreen = MutableStateFlow(false)
        val isSharingScreen: StateFlow<Boolean> = _isSharingScreen.asStateFlow()

        @androidx.annotation.VisibleForTesting
        internal fun setSharingScreenForTesting(active: Boolean) {
            _isSharingScreen.value = active
        }

        private val _isStreamingAudio = MutableStateFlow(false)
        val isStreamingAudio: StateFlow<Boolean> = _isStreamingAudio.asStateFlow()

        private val _needsFreshProjectionConsent = MutableStateFlow(false)
        val needsFreshProjectionConsent: StateFlow<Boolean> = _needsFreshProjectionConsent.asStateFlow()

        private val _currentBitrateKbps = MutableStateFlow(4000)
        val currentBitrateKbps: StateFlow<Int> = _currentBitrateKbps.asStateFlow()

        fun startListening(context: Context) {
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_START_LISTENING
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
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
            context.startService(intent)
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

        fun emergencyStop(context: Context) {
            val intent = Intent(context, HostForegroundService::class.java).apply {
                action = ACTION_EMERGENCY_STOP
            }
            runCatching { context.startService(intent) }
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var streamer: MediaCodecScreenStreamer? = null
    private var audioStreamer: HostAudioStreamer? = null
    private var audioStreamRequested = false
    private var requestedAudioSource = AudioSourceMode.DEVICE_PLAYBACK

    private val appContainer
        get() = (application as WiFiLinkApplication).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_LISTENING -> {
                promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = _isStreamingAudio.value)
            }
            ACTION_START_PROJECTION -> {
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
                stopAudioCapture("Real-time audio stopped")
                if (_isSharingScreen.value) {
                    promoteToForeground(isSharing = true, isAudioStreaming = false)
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            ACTION_EMERGENCY_STOP -> {
                audioStreamRequested = false
                stopAudioCapture(null)
                stopMediaProjection(requireFreshConsent = false)
                appContainer.server.disconnectActiveClient(reason = "Host triggered Emergency Stop")
                appContainer.server.stop()
                appContainer.nsdDiscoveryManager.stopAdvertising()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun promoteToForeground(isSharing: Boolean, isAudioStreaming: Boolean) {
        val notification = buildNotification(isSharing, isAudioStreaming)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val includeAudio = isAudioStreaming &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                hasRecordAudioPermission()
            val serviceTypes = when {
                isSharing && includeAudio ->
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                isSharing ->
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                includeAudio ->
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                else -> 0
            }
            if (serviceTypes == 0) {
                // On Android 14+, neither mediaProjection nor microphone FGS can be declared without active consent/permission.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    runCatching { startForeground(NOTIFICATION_ID, notification) }
                }
                return
            }
            runCatching {
                startForeground(NOTIFICATION_ID, notification, serviceTypes)
            }.onFailure {
                if (includeAudio) {
                    runCatching {
                        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                    }
                }
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun beginAudioCapture(source: AudioSourceMode) {
        if (!hasRecordAudioPermission()) {
            _isStreamingAudio.value = false
            promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = false)
            appContainer.server.notifyAudioStatus(
                ControlMessage.AudioStreamStatus(
                    active = false,
                    source = source,
                    message = "Grant Audio / Mic permission on Host to stream live audio.",
                ),
            )
            if (!_isSharingScreen.value) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }

        // Promote with MICROPHONE FGS type before opening AudioRecord
        promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = true)

        audioStreamer?.stop()
        val capture = HostAudioStreamer(
            onAudioFrame = { packet -> appContainer.server.sendAudioFrame(packet) },
            onStreamError = { errMsg ->
                _isStreamingAudio.value = false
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
            promoteToForeground(isSharing = _isSharingScreen.value, isAudioStreaming = false)
            appContainer.server.notifyAudioStatus(
                ControlMessage.AudioStreamStatus(
                    active = false,
                    source = source,
                    message = err,
                ),
            )
        } else {
            audioStreamer = capture
            _isStreamingAudio.value = true
            appContainer.server.notifyAudioStatus(
                ControlMessage.AudioStreamStatus(
                    active = true,
                    source = source,
                    sampleRateHz = HostAudioStreamer.SAMPLE_RATE_HZ,
                    channels = HostAudioStreamer.CHANNELS,
                    message = "Streaming ${source.label}",
                ),
            )
        }
    }

    private fun stopAudioCapture(noticeMessage: String?) {
        audioStreamer?.stop()
        audioStreamer = null
        val wasStreaming = _isStreamingAudio.value
        _isStreamingAudio.value = false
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

    private fun beginMediaProjection(resultCode: Int, data: Intent) {
        stopMediaProjection(requireFreshConsent = false)
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching {
            projectionManager.getMediaProjection(resultCode, data)
        }.getOrNull()

        if (projection == null) {
            _isSharingScreen.value = false
            _needsFreshProjectionConsent.value = true
            return
        }

        val (displayW, displayH, dpi) = currentDisplayDimensions()
        val scaled = MediaCodecScreenStreamer.scaleKeepingAspect(displayW, displayH, maxDimension = 1280)

        mediaProjection = projection
        _needsFreshProjectionConsent.value = false
        _isSharingScreen.value = true

        val screenStreamer = MediaCodecScreenStreamer(
            mediaProjection = projection,
            densityDpi = dpi,
            initialWidth = scaled.first,
            initialHeight = scaled.second,
            initialBitrateBps = 4_000_000,
            onEncodedFrame = { packet ->
                appContainer.server.sendVideoFrame(packet)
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
                    )
                )
            },
            onProjectionStopped = {
                _isSharingScreen.value = false
                _needsFreshProjectionConsent.value = true
                if (requestedAudioSource == AudioSourceMode.DEVICE_PLAYBACK) {
                    stopAudioCapture("Screen capture stopped; Device Audio stream paused.")
                }
                appContainer.server.notifyStreamStatus(
                    ControlMessage.StreamStatus(
                        active = false,
                        message = "Screen capture stopped by system or user; fresh Host consent needed to resume.",
                    )
                )
                promoteToForeground(isSharing = false, isAudioStreaming = _isStreamingAudio.value)
            },
        )
        streamer = screenStreamer
        appContainer.activeStreamerController.attach(screenStreamer)
        screenStreamer.start()
        promoteToForeground(isSharing = true, isAudioStreaming = _isStreamingAudio.value)

        if (audioStreamRequested && requestedAudioSource == AudioSourceMode.DEVICE_PLAYBACK) {
            beginAudioCapture(AudioSourceMode.DEVICE_PLAYBACK)
        }
    }

    private fun stopMediaProjection(requireFreshConsent: Boolean) {
        appContainer.activeStreamerController.detach()
        streamer?.stop()
        streamer = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        _isSharingScreen.value = false
        if (requireFreshConsent) {
            _needsFreshProjectionConsent.value = true
        }
        appContainer.server.notifyStreamStatus(
            ControlMessage.StreamStatus(
                active = false,
                message = "Host paused screen sharing",
            )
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

    private fun buildNotification(isSharing: Boolean, isAudioStreaming: Boolean): Notification {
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
        val title = when {
            isSharing && isAudioStreaming -> "WiFiLink Screen & Audio Live"
            isSharing -> getString(R.string.host_notification_title_sharing)
            isAudioStreaming -> "WiFiLink Live Audio Active"
            else -> getString(R.string.host_notification_title_listening)
        }
        val text = when {
            isSharing && isAudioStreaming -> "Live screen & PCM audio over TLS. Tap Emergency Stop to terminate."
            isSharing -> "Live H.264 stream active over TLS. Tap Emergency Stop to terminate immediately."
            isAudioStreaming -> "Live encrypted audio stream active. Tap Emergency Stop to stop immediately."
            else -> "Listening for paired LAN controllers on local Wi-Fi."
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.host_notification_action_stop),
                stopIntent,
            )
            .build()
    }

    override fun onDestroy() {
        audioStreamRequested = false
        stopAudioCapture(null)
        stopMediaProjection(requireFreshConsent = false)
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
