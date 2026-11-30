package com.example.controller

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import com.example.core.model.VideoFramePacket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class MediaCodecVideoDecoder(
    private val onResolutionChanged: (Int, Int) -> Unit,
    private val onDecoderNeedsKeyframe: () -> Unit,
    private val onFirstFrameRendered: () -> Unit = {},
) {
    private val frameQueue = LinkedBlockingQueue<VideoFramePacket>(90)
    private val running = AtomicBoolean(false)

    @Volatile
    private var outputSurface: Surface? = null
    private var workerThread: Thread? = null
    private var decoder: MediaCodec? = null
    private var configuredWidth = 0
    private var configuredHeight = 0
    private var cachedCsdPacket: VideoFramePacket? = null
    private var hasConfiguredCsd = false
    private var waitingForKeyFrame = true
    private var reportedFirstFrame = false
    private var lastKeyframeRequestMs = 0L

    fun attachSurface(surface: Surface) {
        outputSurface = surface
        startIfNeeded()
    }

    fun detachSurface() {
        outputSurface = null
        stop(clearBufferedCsd = false)
    }

    fun enqueueFrame(packet: VideoFramePacket) {
        val isCodecConfig = (packet.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
        if (isCodecConfig) {
            cachedCsdPacket = packet
        }
        if (frameQueue.remainingCapacity() == 0) {
            frameQueue.poll()
        }
        frameQueue.offer(packet)
        if (outputSurface != null && !running.get()) {
            startIfNeeded()
        }
    }

    private fun startIfNeeded() {
        if (running.getAndSet(true)) return
        workerThread = Thread {
            decodeLoop()
        }.apply {
            name = "WiFiLinkH264Decode"
            start()
        }
    }

    private fun requestKeyframeThrottled() {
        val now = System.currentTimeMillis()
        if (now - lastKeyframeRequestMs >= 500L) {
            lastKeyframeRequestMs = now
            onDecoderNeedsKeyframe()
        }
    }

    private fun queuePacketToCodec(codec: MediaCodec, packet: VideoFramePacket): Boolean {
        val inIndex = runCatching { codec.dequeueInputBuffer(15_000L) }.getOrElse { -1 }
        if (inIndex < 0) return false
        val inBuf = codec.getInputBuffer(inIndex) ?: return false
        inBuf.clear()
        inBuf.put(packet.data)
        codec.queueInputBuffer(
            inIndex,
            0,
            packet.data.size,
            packet.ptsUs,
            packet.flags,
        )
        return true
    }

    private fun decodeLoop() {
        val bufferInfo = MediaCodec.BufferInfo()
        try {
            while (running.get()) {
                val packet = frameQueue.poll(30, TimeUnit.MILLISECONDS) ?: continue
                val surface = outputSurface ?: continue
                val isCodecConfig = (packet.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                val isKeyFrame = (packet.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                val hasEmbeddedSps = !isCodecConfig && isKeyFrame && containsAnnexBSps(packet.data)

                if (decoder == null ||
                    (packet.width > 0 && packet.height > 0 &&
                        (packet.width != configuredWidth || packet.height != configuredHeight))
                ) {
                    val targetW = packet.width.takeIf { it > 0 } ?: configuredWidth.coerceAtLeast(720)
                    val targetH = packet.height.takeIf { it > 0 } ?: configuredHeight.coerceAtLeast(1280)
                    recreateDecoder(surface, targetW, targetH)
                    if (!isCodecConfig && !hasEmbeddedSps) {
                        val csd = cachedCsdPacket
                        if (csd != null && (csd.width <= 0 || (csd.width == targetW && csd.height == targetH))) {
                            decoder?.let { codec ->
                                if (queuePacketToCodec(codec, csd)) {
                                    hasConfiguredCsd = true
                                }
                            }
                        } else {
                            requestKeyframeThrottled()
                        }
                    }
                }

                val codec = decoder ?: continue
                if (isCodecConfig) {
                    cachedCsdPacket = packet
                    if (queuePacketToCodec(codec, packet)) {
                        hasConfiguredCsd = true
                    }
                    continue
                }

                if (!hasConfiguredCsd) {
                    if (hasEmbeddedSps) {
                        hasConfiguredCsd = true
                    } else {
                        val csd = cachedCsdPacket
                        if (csd != null && (csd.width <= 0 || (csd.width == configuredWidth && csd.height == configuredHeight))) {
                            if (queuePacketToCodec(codec, csd)) {
                                hasConfiguredCsd = true
                            }
                        }
                        if (!hasConfiguredCsd) {
                            requestKeyframeThrottled()
                            continue
                        }
                    }
                }

                if (waitingForKeyFrame) {
                    if (!isKeyFrame) {
                        requestKeyframeThrottled()
                        continue
                    }
                    waitingForKeyFrame = false
                }

                queuePacketToCodec(codec, packet)

                var outIndex = runCatching { codec.dequeueOutputBuffer(bufferInfo, 0L) }.getOrElse { -1 }
                if (outIndex < 0 && frameQueue.isEmpty()) {
                    outIndex = runCatching { codec.dequeueOutputBuffer(bufferInfo, 2_000L) }.getOrElse { -1 }
                }
                while (outIndex >= 0) {
                    codec.releaseOutputBuffer(outIndex, true)
                    if (!reportedFirstFrame) {
                        reportedFirstFrame = true
                        onFirstFrameRendered()
                    }
                    outIndex = runCatching { codec.dequeueOutputBuffer(bufferInfo, 0L) }.getOrElse { -1 }
                }
            }
        } catch (_: Exception) {
            requestKeyframeThrottled()
        } finally {
            running.set(false)
            releaseDecoder()
        }
    }

    private fun recreateDecoder(surface: Surface, width: Int, height: Int) {
        releaseDecoder()
        configuredWidth = width
        configuredHeight = height
        hasConfiguredCsd = false
        waitingForKeyFrame = true
        reportedFirstFrame = false
        onResolutionChanged(width, height)

        val lowLatencyFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
        }
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            codec.configure(lowLatencyFormat, surface, null, 0)
        } catch (_: Exception) {
            runCatching { codec.release() }
            val fallbackCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val basicFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
            fallbackCodec.configure(basicFormat, surface, null, 0)
            fallbackCodec.start()
            decoder = fallbackCodec
            return
        }
        codec.start()
        decoder = codec
    }

    private fun releaseDecoder() {
        val current = decoder
        decoder = null
        runCatching { current?.stop() }
        runCatching { current?.release() }
    }

    fun stop(clearBufferedCsd: Boolean = true) {
        running.set(false)
        frameQueue.clear()
        if (clearBufferedCsd) {
            cachedCsdPacket = null
        }
        runCatching { workerThread?.join(300) }
        workerThread = null
        releaseDecoder()
    }

    companion object {
        fun containsAnnexBSps(data: ByteArray): Boolean {
            if (data.size < 5) return false
            var i = 0
            while (i <= data.size - 4) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                    val nalStart = when {
                        data[i + 2] == 1.toByte() -> i + 3
                        i <= data.size - 5 && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte() -> i + 4
                        else -> -1
                    }
                    if (nalStart in 0 until data.size) {
                        val nalType = data[nalStart].toInt() and 0x1F
                        if (nalType == 7) return true
                        i = nalStart + 1
                        continue
                    }
                }
                i++
            }
            return false
        }
    }
}
