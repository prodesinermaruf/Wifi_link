package com.example.controller

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.example.core.model.AudioFramePacket
import com.example.core.model.AudioRecordingItem
import com.example.core.model.AudioSourceMode
import com.example.core.model.ControlMessage
import com.example.core.model.RemoteAudioState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

class WavAudioRecorder {
    companion object {
        const val DEFAULT_SAMPLE_RATE = 24_000
        const val DEFAULT_CHANNELS = 1
        const val BITS_PER_SAMPLE = 16

        fun recordingsDir(context: Context): File {
            val sharedRoot = File(context.filesDir, "WiFiLinkShared")
            if (!sharedRoot.exists()) sharedRoot.mkdirs()
            val dir = File(sharedRoot, "Recordings")
            if (!dir.exists()) dir.mkdirs()
            return dir
        }

        fun createRecordingFile(context: Context, nowMs: Long = System.currentTimeMillis()): File {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMs))
            return File(recordingsDir(context), "WiFiLink_Audio_$stamp.wav")
        }

        fun listRecordings(context: Context): List<AudioRecordingItem> {
            val dir = recordingsDir(context)
            return dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".wav", ignoreCase = true) }
                ?.sortedByDescending { it.lastModified() }
                ?.map { file ->
                    val pcmBytes = (file.length() - 44L).coerceAtLeast(0L)
                    val sampleRate = readWavSampleRate(file) ?: DEFAULT_SAMPLE_RATE
                    val channels = readWavChannels(file) ?: DEFAULT_CHANNELS
                    val bytesPerSec = (sampleRate * channels * (BITS_PER_SAMPLE / 8)).coerceAtLeast(1)
                    val durationMs = (pcmBytes * 1000L) / bytesPerSec
                    AudioRecordingItem(
                        name = file.name,
                        filePath = file.absolutePath,
                        sizeBytes = file.length(),
                        durationMs = durationMs,
                        createdAtMs = file.lastModified(),
                    )
                } ?: emptyList()
        }

        fun deleteRecording(filePath: String): Boolean {
            val file = File(filePath)
            return file.exists() && file.delete()
        }

        fun computePcmLevel(pcmBytes: ByteArray): Float {
            if (pcmBytes.size < 2) return 0f
            var sumSq = 0.0
            var samples = 0
            var i = 0
            while (i + 1 < pcmBytes.size) {
                val lo = pcmBytes[i].toInt() and 0xFF
                val hi = pcmBytes[i + 1].toInt()
                val sample = (hi shl 8) or lo
                val norm = sample / 32768.0
                sumSq += norm * norm
                samples++
                i += 2
            }
            if (samples == 0) return 0f
            val rms = sqrt(sumSq / samples).toFloat()
            return (rms * 2.4f).coerceIn(0f, 1f)
        }

        fun createWavHeader(
            sampleRateHz: Int,
            channels: Int,
            bitsPerSample: Int = BITS_PER_SAMPLE,
            dataByteCount: Long = 0L,
        ): ByteArray {
            val header = ByteArray(44)
            val byteRate = sampleRateHz.toLong() * channels * (bitsPerSample / 8)
            val blockAlign = (channels * (bitsPerSample / 8)).toShort()
            val totalDataLen = 36L + dataByteCount

            // RIFF chunk descriptor
            header[0] = 'R'.code.toByte()
            header[1] = 'I'.code.toByte()
            header[2] = 'F'.code.toByte()
            header[3] = 'F'.code.toByte()
            writeIntLE(header, 4, totalDataLen.toInt())
            header[8] = 'W'.code.toByte()
            header[9] = 'A'.code.toByte()
            header[10] = 'V'.code.toByte()
            header[11] = 'E'.code.toByte()

            // fmt sub-chunk
            header[12] = 'f'.code.toByte()
            header[13] = 'm'.code.toByte()
            header[14] = 't'.code.toByte()
            header[15] = ' '.code.toByte()
            writeIntLE(header, 16, 16) // PCM subchunk size
            writeShortLE(header, 20, 1) // AudioFormat = 1 (PCM)
            writeShortLE(header, 22, channels.toShort())
            writeIntLE(header, 24, sampleRateHz)
            writeIntLE(header, 28, byteRate.toInt())
            writeShortLE(header, 32, blockAlign)
            writeShortLE(header, 34, bitsPerSample.toShort())

            // data sub-chunk
            header[36] = 'd'.code.toByte()
            header[37] = 'a'.code.toByte()
            header[38] = 't'.code.toByte()
            header[39] = 'a'.code.toByte()
            writeIntLE(header, 40, dataByteCount.toInt())
            return header
        }

        fun patchWavHeaderSizes(file: File, dataByteCount: Long) {
            if (!file.exists() || file.length() < 44L) return
            RandomAccessFile(file, "rw").use { raf ->
                val riffBytes = ByteArray(4)
                val dataBytes = ByteArray(4)
                writeIntLE(riffBytes, 0, (36L + dataByteCount).toInt())
                writeIntLE(dataBytes, 0, dataByteCount.toInt())
                raf.seek(4L)
                raf.write(riffBytes)
                raf.seek(40L)
                raf.write(dataBytes)
            }
        }

        private fun readWavSampleRate(file: File): Int? = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < 44L) return@runCatching null
                val buf = ByteArray(4)
                raf.seek(24L)
                raf.readFully(buf)
                readIntLE(buf, 0).takeIf { it > 0 }
            }
        }.getOrNull()

        private fun readWavChannels(file: File): Int? = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < 44L) return@runCatching null
                val buf = ByteArray(2)
                raf.seek(22L)
                raf.readFully(buf)
                ((buf[0].toInt() and 0xFF) or ((buf[1].toInt() and 0xFF) shl 8)).takeIf { it in 1..8 }
            }
        }.getOrNull()

        private fun writeIntLE(out: ByteArray, offset: Int, value: Int) {
            out[offset] = (value and 0xFF).toByte()
            out[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            out[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            out[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }

        private fun writeShortLE(out: ByteArray, offset: Int, value: Short) {
            val v = value.toInt()
            out[offset] = (v and 0xFF).toByte()
            out[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        }

        private fun readIntLE(buf: ByteArray, offset: Int): Int {
            return (buf[offset].toInt() and 0xFF) or
                ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                ((buf[offset + 3].toInt() and 0xFF) shl 24)
        }
    }

    private var targetFile: File? = null
    private var outputStream: BufferedOutputStream? = null
    private var sampleRateHz = DEFAULT_SAMPLE_RATE
    private var channels = DEFAULT_CHANNELS
    private var bytesWritten: Long = 0L

    @Synchronized
    fun start(
        outputFile: File,
        sampleRateHz: Int = DEFAULT_SAMPLE_RATE,
        channels: Int = DEFAULT_CHANNELS,
    ) {
        stop()
        outputFile.parentFile?.mkdirs()
        val fos = BufferedOutputStream(FileOutputStream(outputFile))
        fos.write(createWavHeader(sampleRateHz, channels, BITS_PER_SAMPLE, 0L))
        fos.flush()
        this.targetFile = outputFile
        this.outputStream = fos
        this.sampleRateHz = sampleRateHz
        this.channels = channels
        this.bytesWritten = 0L
    }

    @Synchronized
    fun restartWithFormatIfEmpty(newSampleRateHz: Int, newChannels: Int): Boolean {
        val file = targetFile ?: return false
        val clampedSr = newSampleRateHz.coerceIn(8_000, 48_000)
        val clampedCh = newChannels.coerceIn(1, 2)
        if (bytesWritten > 0L || outputStream == null) return false
        if (sampleRateHz == clampedSr && channels == clampedCh) return false
        runCatching { outputStream?.close() }
        val fos = BufferedOutputStream(FileOutputStream(file, false))
        fos.write(createWavHeader(clampedSr, clampedCh, BITS_PER_SAMPLE, 0L))
        fos.flush()
        this.outputStream = fos
        this.sampleRateHz = clampedSr
        this.channels = clampedCh
        return true
    }

    @Synchronized
    fun writePcm(pcmBytes: ByteArray): Pair<Long, Long> {
        val stream = outputStream ?: return 0L to 0L
        if (pcmBytes.isNotEmpty()) {
            stream.write(pcmBytes)
            bytesWritten += pcmBytes.size
        }
        return bytesWritten to currentDurationMs()
    }

    @Synchronized
    fun currentDurationMs(): Long {
        val bytesPerSec = (sampleRateHz * channels * (BITS_PER_SAMPLE / 8)).coerceAtLeast(1)
        return (bytesWritten * 1000L) / bytesPerSec
    }

    @Synchronized
    fun stop(): AudioRecordingItem? {
        val file = targetFile ?: return null
        val stream = outputStream
        targetFile = null
        outputStream = null
        runCatching {
            stream?.flush()
            stream?.close()
        }
        patchWavHeaderSizes(file, bytesWritten)
        val duration = currentDurationMs()
        val size = file.length()
        bytesWritten = 0L
        return AudioRecordingItem(
            name = file.name,
            filePath = file.absolutePath,
            sizeBytes = size,
            durationMs = duration,
            createdAtMs = file.lastModified(),
        )
    }
}

class RemoteAudioEngine(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val trackLock = Any()

    private val _state = MutableStateFlow(RemoteAudioState())
    val state: StateFlow<RemoteAudioState> = _state.asStateFlow()

    private val _recordings = MutableStateFlow(WavAudioRecorder.listRecordings(appContext))
    val recordings: StateFlow<List<AudioRecordingItem>> = _recordings.asStateFlow()

    private val _playingPath = MutableStateFlow<String?>(null)
    val playingPath: StateFlow<String?> = _playingPath.asStateFlow()

    private var activeRemoteSampleRateHz: Int = WavAudioRecorder.DEFAULT_SAMPLE_RATE
    private var activeRemoteChannels: Int = WavAudioRecorder.DEFAULT_CHANNELS

    private val playbackQueue = ArrayBlockingQueue<AudioFramePacket>(20)
    @Volatile
    private var playbackWorkerRunning = false
    private var playbackThread: Thread? = null

    private var audioTrack: AudioTrack? = null
    private var trackSampleRate = 0
    private var trackChannels = 0

    private var wavRecorder: WavAudioRecorder? = null
    private var recordingFromLocalMic = false
    @Volatile
    private var localMicRunning = false
    private var localMicThread: Thread? = null
    private var localMicRecord: AudioRecord? = null

    private var mediaPlayer: MediaPlayer? = null

    fun setSource(source: AudioSourceMode) {
        _state.value = _state.value.copy(source = source)
    }

    fun setListeningIntent(listening: Boolean, source: AudioSourceMode = _state.value.source) {
        synchronized(lock) {
            if (listening) {
                ensurePlaybackWorkerLocked()
            } else {
                stopPlaybackWorkerLocked()
            }
            _state.value = _state.value.copy(
                isListening = listening,
                source = source,
                liveLevel = if (listening) _state.value.liveLevel else 0f,
                statusMessage = if (listening) "Connecting live audio (${source.label})…" else null,
            )
        }
    }

    fun setMuted(muted: Boolean) {
        if (muted) {
            playbackQueue.clear()
            synchronized(trackLock) {
                runCatching { audioTrack?.pause() }
                runCatching { audioTrack?.flush() }
            }
        } else {
            synchronized(trackLock) {
                runCatching { audioTrack?.play() }
            }
        }
        _state.value = _state.value.copy(isControllerMuted = muted)
    }

    fun onRemoteAudioStatus(status: ControlMessage.AudioStreamStatus) {
        synchronized(lock) {
            if (status.sampleRateHz in 8_000..48_000) {
                activeRemoteSampleRateHz = status.sampleRateHz
            }
            if (status.channels in 1..2) {
                activeRemoteChannels = status.channels
            }
            if (!status.active) {
                stopPlaybackWorkerLocked()
                _state.value = _state.value.copy(
                    isListening = false,
                    hostStreaming = false,
                    source = status.source,
                    liveLevel = 0f,
                    statusMessage = status.message,
                )
            } else {
                _state.value = _state.value.copy(
                    hostStreaming = true,
                    source = status.source,
                    statusMessage = status.message ?: "Streaming ${status.source.label}",
                )
            }
        }
    }

    fun onRemoteAudioFrame(frame: AudioFramePacket) {
        val level = WavAudioRecorder.computePcmLevel(frame.data)
        var recBytes = _state.value.recordingBytes
        var recDur = _state.value.recordingDurationMs
        val validSr = frame.sampleRateHz.coerceIn(8_000, 48_000)
        val validCh = frame.channels.coerceIn(1, 2)

        synchronized(lock) {
            activeRemoteSampleRateHz = validSr
            activeRemoteChannels = validCh

            val current = _state.value
            if (current.isListening && !current.isControllerMuted && frame.data.isNotEmpty()) {
                ensurePlaybackWorkerLocked()
                while (!playbackQueue.offer(frame)) {
                    playbackQueue.poll() ?: break
                }
            }
            val recorder = wavRecorder
            if (recorder != null && current.isRecording && !recordingFromLocalMic) {
                recorder.restartWithFormatIfEmpty(validSr, validCh)
                val (bytes, dur) = recorder.writePcm(frame.data)
                recBytes = bytes
                recDur = dur
            }
        }

        _state.value = _state.value.copy(
            hostStreaming = true,
            liveLevel = level,
            recordingBytes = recBytes,
            recordingDurationMs = recDur,
        )
    }

    fun startStreamRecording(): Boolean {
        synchronized(lock) {
            if (_state.value.isRecording) return true
            val file = WavAudioRecorder.createRecordingFile(appContext)
            val recorder = WavAudioRecorder()
            recorder.start(
                outputFile = file,
                sampleRateHz = activeRemoteSampleRateHz,
                channels = activeRemoteChannels,
            )
            wavRecorder = recorder
            recordingFromLocalMic = false
            _state.value = _state.value.copy(
                isRecording = true,
                recordingFileName = file.name,
                recordingDurationMs = 0L,
                recordingBytes = 0L,
                statusMessage = "Recording remote audio to ${file.name}",
            )
            return true
        }
    }

    @SuppressLint("MissingPermission")
    fun startLocalMicRecording(): String? {
        val hasPerm = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            val msg = "Connect to a device or grant Audio / Mic permission to record locally."
            _state.value = _state.value.copy(statusMessage = msg)
            return msg
        }

        synchronized(lock) {
            if (_state.value.isRecording) return null
            val sr = WavAudioRecorder.DEFAULT_SAMPLE_RATE
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sr)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            val minBuf = AudioRecord.getMinBufferSize(
                sr,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(3840)

            val record = runCatching {
                AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(minBuf)
                    .build()
            }.getOrNull()

            if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record?.release() }
                val err = "Unable to open local microphone for recording."
                _state.value = _state.value.copy(statusMessage = err)
                return err
            }

            val file = WavAudioRecorder.createRecordingFile(appContext)
            val recorder = WavAudioRecorder()
            recorder.start(outputFile = file, sampleRateHz = sr, channels = 1)
            wavRecorder = recorder
            recordingFromLocalMic = true
            localMicRecord = record
            localMicRunning = true
            _state.value = _state.value.copy(
                isRecording = true,
                recordingFileName = file.name,
                recordingDurationMs = 0L,
                recordingBytes = 0L,
                statusMessage = "Recording local microphone to ${file.name}",
            )

            localMicThread = Thread({
                val buf = ByteArray(1920)
                try {
                    record.startRecording()
                    while (localMicRunning) {
                        val read = record.read(buf, 0, buf.size)
                        if (read > 0) {
                            val slice = buf.copyOf(read)
                            val level = WavAudioRecorder.computePcmLevel(slice)
                            val (bytes, dur) = synchronized(lock) {
                                wavRecorder?.writePcm(slice) ?: (0L to 0L)
                            }
                            _state.value = _state.value.copy(
                                liveLevel = level,
                                recordingBytes = bytes,
                                recordingDurationMs = dur,
                            )
                        } else if (read < 0) {
                            break
                        }
                    }
                } finally {
                    localMicRunning = false
                    runCatching { record.stop() }
                    runCatching { record.release() }
                }
            }, "WiFiLinkLocalMicRec").apply {
                isDaemon = true
                start()
            }
            return null
        }
    }

    fun stopRecording(): AudioRecordingItem? {
        localMicRunning = false
        runCatching { localMicRecord?.stop() }
        runCatching { localMicThread?.join(350L) }
        localMicThread = null
        runCatching { localMicRecord?.release() }
        localMicRecord = null

        val saved = synchronized(lock) {
            val item = wavRecorder?.stop()
            wavRecorder = null
            recordingFromLocalMic = false
            _state.value = _state.value.copy(
                isRecording = false,
                recordingFileName = null,
                recordingDurationMs = 0L,
                recordingBytes = 0L,
                liveLevel = if (_state.value.isListening) _state.value.liveLevel else 0f,
                statusMessage = item?.let { "Saved recording: ${it.name}" },
            )
            item
        }
        refreshRecordings()
        return saved
    }

    fun refreshRecordings() {
        _recordings.value = WavAudioRecorder.listRecordings(appContext)
    }

    fun togglePlayRecording(filePath: String) {
        if (_playingPath.value == filePath) {
            stopSavedPlayback()
            return
        }
        stopSavedPlayback()
        runCatching {
            val player = MediaPlayer().apply {
                setDataSource(filePath)
                setOnCompletionListener {
                    if (_playingPath.value == filePath) {
                        _playingPath.value = null
                    }
                    runCatching { release() }
                }
                prepare()
                start()
            }
            mediaPlayer = player
            _playingPath.value = filePath
        }.onFailure {
            _playingPath.value = null
            _state.value = _state.value.copy(statusMessage = "Unable to play recording file.")
        }
    }

    fun stopSavedPlayback() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        _playingPath.value = null
    }

    fun deleteRecording(filePath: String) {
        if (_playingPath.value == filePath) {
            stopSavedPlayback()
        }
        WavAudioRecorder.deleteRecording(filePath)
        refreshRecordings()
    }

    fun resetRemoteSession() {
        if (_state.value.isRecording && !recordingFromLocalMic) {
            stopRecording()
        }
        synchronized(lock) {
            stopPlaybackWorkerLocked()
            activeRemoteSampleRateHz = WavAudioRecorder.DEFAULT_SAMPLE_RATE
            activeRemoteChannels = WavAudioRecorder.DEFAULT_CHANNELS
            _state.value = _state.value.copy(
                isListening = false,
                hostStreaming = false,
                liveLevel = 0f,
                statusMessage = null,
            )
        }
    }

    private fun ensurePlaybackWorkerLocked() {
        if (playbackWorkerRunning && playbackThread?.isAlive == true) return
        playbackWorkerRunning = true
        playbackThread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            try {
                while (playbackWorkerRunning) {
                    val frame = try {
                        playbackQueue.poll(150L, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        continue
                    } ?: continue

                    val current = _state.value
                    if (!playbackWorkerRunning || !current.isListening || current.isControllerMuted || frame.data.isEmpty()) {
                        continue
                    }

                    val track = synchronized(trackLock) {
                        ensureAudioTrackLocked(frame.sampleRateHz, frame.channels)
                    } ?: continue

                    val written = runCatching {
                        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                            track.play()
                        }
                        track.write(frame.data, 0, frame.data.size, AudioTrack.WRITE_BLOCKING)
                    }.getOrDefault(-1)

                    if (written < 0) {
                        synchronized(trackLock) {
                            releaseAudioTrackLocked()
                        }
                    }
                }
            } finally {
                synchronized(trackLock) {
                    releaseAudioTrackLocked()
                }
            }
        }, "WiFiLinkAudioPlayback").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopPlaybackWorkerLocked() {
        playbackWorkerRunning = false
        playbackQueue.clear()
        val worker = playbackThread
        playbackThread = null
        worker?.interrupt()
        if (worker != null && worker !== Thread.currentThread()) {
            runCatching { worker.join(300L) }
        }
        synchronized(trackLock) {
            releaseAudioTrackLocked()
        }
    }

    private fun ensureAudioTrackLocked(sampleRateHz: Int, channels: Int): AudioTrack? {
        val sr = sampleRateHz.coerceIn(8_000, 48_000)
        val ch = channels.coerceIn(1, 2)
        if (audioTrack != null && trackSampleRate == sr && trackChannels == ch && audioTrack?.state == AudioTrack.STATE_INITIALIZED) {
            return audioTrack
        }
        releaseAudioTrackLocked()
        val channelMask = if (ch == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(sr, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(4096)
        val targetBufferSize = maxOf(minBuf * 4, (sr * ch * 2) / 2)
        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(channelMask)
                        .build(),
                )
                .setBufferSizeInBytes(targetBufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .apply {
                    runCatching { setVolume(AudioTrack.getMaxVolume()) }
                    play()
                    audioTrack = this
                    trackSampleRate = sr
                    trackChannels = ch
                }
        }.getOrNull()
    }

    private fun releaseAudioTrackLocked() {
        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.release() }
        audioTrack = null
        trackSampleRate = 0
        trackChannels = 0
    }
}
