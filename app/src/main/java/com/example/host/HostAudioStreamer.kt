package com.example.host

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.core.model.AudioFramePacket
import com.example.core.model.AudioSourceMode

class HostAudioStreamer(
    private val onAudioFrame: (AudioFramePacket) -> Unit,
    private val onStreamError: (String) -> Unit = {},
) {
    companion object {
        const val SAMPLE_RATE_HZ = 24_000
        const val CHANNELS = 1
        private const val CHUNK_BYTES = 1920 // 40ms @ 24kHz 16-bit mono
    }

    @Volatile
    private var running = false
    private var captureThread: Thread? = null
    private var audioRecord: AudioRecord? = null

    @SuppressLint("MissingPermission")
    fun start(
        context: Context,
        sourceMode: AudioSourceMode,
        mediaProjection: MediaProjection?,
    ): String? {
        stop()

        val hasRecordAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasRecordAudio) {
            return "Grant Audio / Mic permission on the Host device to stream live audio."
        }

        if (sourceMode == AudioSourceMode.DEVICE_PLAYBACK) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return "Device audio capture requires Android 10 or newer. Switch source to Microphone."
            }
            if (mediaProjection == null) {
                return "Start Screen Share on Host for Device Audio capture, or switch source to Microphone."
            }
        }

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE_HZ)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(CHUNK_BYTES * 4)

        val record = runCatching {
            if (sourceMode == AudioSourceMode.DEVICE_PLAYBACK &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                mediaProjection != null
            ) {
                val playbackConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(playbackConfig)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(minBuf)
                    .build()
            } else {
                createMicrophoneRecord(format, minBuf)
            }
        }.getOrNull()

        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record?.release() }
            return "Unable to open audio capture for ${sourceMode.label} on Host."
        }

        audioRecord = record
        running = true

        captureThread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val buffer = ByteArray(CHUNK_BYTES)
            try {
                record.startRecording()
                while (running) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        val copy = buffer.copyOf(read)
                        onAudioFrame(
                            AudioFramePacket(
                                ptsUs = System.nanoTime() / 1000L,
                                sampleRateHz = SAMPLE_RATE_HZ,
                                channels = CHANNELS,
                                data = copy,
                            ),
                        )
                    } else if (read < 0) {
                        onStreamError("Audio capture interrupted (code $read)")
                        break
                    }
                }
            } catch (err: Exception) {
                if (running) {
                    onStreamError(err.localizedMessage ?: "Host audio stream stopped")
                }
            } finally {
                running = false
                runCatching { record.stop() }
                runCatching { record.release() }
                if (audioRecord === record) {
                    audioRecord = null
                }
            }
        }, "WiFiLinkAudioCapture").apply {
            isDaemon = true
            start()
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun createMicrophoneRecord(format: AudioFormat, bufferSize: Int): AudioRecord? {
        val voiceAttempt = runCatching {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .build()
        }.getOrNull()
        if (voiceAttempt != null && voiceAttempt.state == AudioRecord.STATE_INITIALIZED) {
            return voiceAttempt
        }
        runCatching { voiceAttempt?.release() }

        return runCatching {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .build()
        }.getOrNull()
    }

    fun stop() {
        running = false
        runCatching { audioRecord?.stop() }
        runCatching { captureThread?.join(350L) }
        captureThread = null
        runCatching { audioRecord?.release() }
        audioRecord = null
    }
}
