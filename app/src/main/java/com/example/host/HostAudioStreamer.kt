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
        private const val FRAME_DURATION_MS = 40
    }

    private data class CaptureCandidate(
        val sampleRateHz: Int,
        val channelMask: Int,
        val channels: Int,
    )

    @Volatile
    var activeSampleRateHz: Int = SAMPLE_RATE_HZ
        private set

    @Volatile
    var activeChannels: Int = CHANNELS
        private set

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
                return "Grant Screen Share on Host to capture Device Audio, or switch source to Microphone."
            }
        }

        val nativeRate = runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            am?.getProperty(android.media.AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
        }.getOrNull()?.takeIf { it in 8_000..96_000 }

        val candidates = if (sourceMode == AudioSourceMode.DEVICE_PLAYBACK) {
            buildList {
                if (nativeRate != null) {
                    add(CaptureCandidate(nativeRate, AudioFormat.CHANNEL_IN_STEREO, 2))
                }
                add(CaptureCandidate(48_000, AudioFormat.CHANNEL_IN_STEREO, 2))
                add(CaptureCandidate(44_100, AudioFormat.CHANNEL_IN_STEREO, 2))
                add(CaptureCandidate(48_000, AudioFormat.CHANNEL_IN_MONO, 1))
                add(CaptureCandidate(44_100, AudioFormat.CHANNEL_IN_MONO, 1))
                add(CaptureCandidate(24_000, AudioFormat.CHANNEL_IN_MONO, 1))
                add(CaptureCandidate(16_000, AudioFormat.CHANNEL_IN_MONO, 1))
            }.distinct()
        } else {
            listOf(
                CaptureCandidate(24_000, AudioFormat.CHANNEL_IN_MONO, 1),
                CaptureCandidate(48_000, AudioFormat.CHANNEL_IN_MONO, 1),
                CaptureCandidate(44_100, AudioFormat.CHANNEL_IN_MONO, 1),
                CaptureCandidate(16_000, AudioFormat.CHANNEL_IN_MONO, 1),
            )
        }

        var selectedRecord: AudioRecord? = null
        var selectedCandidate: CaptureCandidate? = null
        var selectedChunkBytes = 1920

        for (candidate in candidates) {
            val bytesPerSampleFrame = candidate.channels * 2
            val rawChunkBytes = (candidate.sampleRateHz * bytesPerSampleFrame * FRAME_DURATION_MS) / 1000
            val chunkBytes = ((rawChunkBytes + bytesPerSampleFrame - 1) / bytesPerSampleFrame) * bytesPerSampleFrame
            val minBuf = AudioRecord.getMinBufferSize(
                candidate.sampleRateHz,
                candidate.channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) continue

            val bufferSize = minBuf.coerceAtLeast(chunkBytes * 4)
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(candidate.sampleRateHz)
                .setChannelMask(candidate.channelMask)
                .build()

            val attempt = runCatching {
                if (sourceMode == AudioSourceMode.DEVICE_PLAYBACK &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    mediaProjection != null
                ) {
                    val playbackConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                        .addMatchingUsage(AudioAttributes.USAGE_ASSISTANT)
                        .addMatchingUsage(AudioAttributes.USAGE_ALARM)
                        .build()
                    AudioRecord.Builder()
                        .setAudioPlaybackCaptureConfig(playbackConfig)
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(bufferSize)
                        .build()
                } else {
                    createMicrophoneRecord(format, bufferSize)
                }
            }.getOrNull()

            if (attempt != null && attempt.state == AudioRecord.STATE_INITIALIZED) {
                selectedRecord = attempt
                selectedCandidate = candidate
                selectedChunkBytes = chunkBytes.coerceAtLeast(640)
                break
            } else {
                runCatching { attempt?.release() }
            }
        }

        val record = selectedRecord
        val candidate = selectedCandidate
        if (record == null || candidate == null) {
            return if (sourceMode == AudioSourceMode.DEVICE_PLAYBACK) {
                "Device Audio capture unavailable on this device/app (system or DRM restriction). Try Microphone."
            } else {
                "Unable to open Microphone capture on Host."
            }
        }

        activeSampleRateHz = candidate.sampleRateHz
        activeChannels = candidate.channels
        audioRecord = record
        running = true

        captureThread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val buffer = ByteArray(selectedChunkBytes)
            try {
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    runCatching { Thread.sleep(25L) }
                    if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                        running = false
                        onStreamError(
                            if (sourceMode == AudioSourceMode.DEVICE_PLAYBACK) {
                                "Device Audio could not start (blocked by call or protected playback)."
                            } else {
                                "Microphone capture is busy or blocked on Host."
                            },
                        )
                        return@Thread
                    }
                }
                while (running) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        val copy = buffer.copyOf(read)
                        onAudioFrame(
                            AudioFramePacket(
                                ptsUs = System.nanoTime() / 1000L,
                                sampleRateHz = candidate.sampleRateHz,
                                channels = candidate.channels,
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
        val micAttempt = runCatching {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize)
                .build()
        }.getOrNull()
        if (micAttempt != null && micAttempt.state == AudioRecord.STATE_INITIALIZED) {
            return micAttempt
        }
        runCatching { micAttempt?.release() }

        return runCatching {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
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
