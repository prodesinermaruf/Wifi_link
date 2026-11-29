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
) {
    private val frameQueue = LinkedBlockingQueue<VideoFramePacket>(90)
    private val running = AtomicBoolean(false)

    @Volatile
    private var outputSurface: Surface? = null
    private var workerThread: Thread? = null
    private var decoder: MediaCodec? = null
    private var configuredWidth = 0
    private var configuredHeight = 0

    fun attachSurface(surface: Surface) {
        outputSurface = surface
        startIfNeeded()
    }

    fun detachSurface() {
        outputSurface = null
        stop()
    }

    fun enqueueFrame(packet: VideoFramePacket) {
        if (!running.get()) return
        if (frameQueue.remainingCapacity() == 0) {
            frameQueue.poll()
        }
        frameQueue.offer(packet)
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

    private fun decodeLoop() {
        val bufferInfo = MediaCodec.BufferInfo()
        try {
            while (running.get()) {
                val packet = frameQueue.poll(30, TimeUnit.MILLISECONDS) ?: continue
                val surface = outputSurface ?: continue

                if (decoder == null ||
                    (packet.width > 0 && packet.height > 0 &&
                        (packet.width != configuredWidth || packet.height != configuredHeight))
                ) {
                    val isCodecConfig = (packet.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (decoder != null && !isCodecConfig) {
                        recreateDecoder(surface, packet.width, packet.height)
                        onDecoderNeedsKeyframe()
                    } else {
                        recreateDecoder(surface, packet.width.coerceAtLeast(720), packet.height.coerceAtLeast(1280))
                    }
                }

                val codec = decoder ?: continue
                val inIndex = runCatching { codec.dequeueInputBuffer(15_000L) }.getOrElse { -1 }
                if (inIndex >= 0) {
                    val inBuf = codec.getInputBuffer(inIndex)
                    if (inBuf != null) {
                        inBuf.clear()
                        inBuf.put(packet.data)
                        codec.queueInputBuffer(
                            inIndex,
                            0,
                            packet.data.size,
                            packet.ptsUs,
                            packet.flags,
                        )
                    }
                }

                var outIndex = runCatching { codec.dequeueOutputBuffer(bufferInfo, 0L) }.getOrElse { -1 }
                if (outIndex < 0 && frameQueue.isEmpty()) {
                    outIndex = runCatching { codec.dequeueOutputBuffer(bufferInfo, 2_000L) }.getOrElse { -1 }
                }
                while (outIndex >= 0) {
                    codec.releaseOutputBuffer(outIndex, true)
                    outIndex = runCatching { codec.dequeueOutputBuffer(bufferInfo, 0L) }.getOrElse { -1 }
                }
            }
        } catch (_: Exception) {
            onDecoderNeedsKeyframe()
        } finally {
            releaseDecoder()
        }
    }

    private fun recreateDecoder(surface: Surface, width: Int, height: Int) {
        releaseDecoder()
        configuredWidth = width
        configuredHeight = height
        onResolutionChanged(width, height)

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
        }
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, surface, null, 0)
        codec.start()
        decoder = codec
    }

    private fun releaseDecoder() {
        val current = decoder
        decoder = null
        runCatching { current?.stop() }
        runCatching { current?.release() }
    }

    fun stop() {
        running.set(false)
        frameQueue.clear()
        runCatching { workerThread?.join(300) }
        workerThread = null
        releaseDecoder()
    }
}
