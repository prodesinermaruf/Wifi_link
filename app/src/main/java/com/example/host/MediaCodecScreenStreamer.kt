package com.example.host

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.example.core.model.VideoFramePacket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

class MediaCodecScreenStreamer(
    private val mediaProjection: MediaProjection,
    private val densityDpi: Int,
    initialWidth: Int,
    initialHeight: Int,
    initialBitrateBps: Int,
    private val onEncodedFrame: (VideoFramePacket) -> Unit,
    private val onStreamDimensionsChanged: (Int, Int, Int) -> Unit,
    private val onProjectionStopped: () -> Unit,
    private val registerProjectionCallback: Boolean = true,
) {
    private val running = AtomicBoolean(false)
    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    private var drainThread: Thread? = null

    private var streamWidth: Int = alignEven(initialWidth.coerceIn(360, 1920))
    private var streamHeight: Int = alignEven(initialHeight.coerceIn(360, 1920))
    private var targetBitrateBps: Int = initialBitrateBps

    @Volatile
    private var cachedCodecConfig: VideoFramePacket? = null

    @Volatile
    private var cachedKeyFrame: VideoFramePacket? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stop()
            onProjectionStopped()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            handleCapturedContentResize(width, height)
        }
    }

    fun handleCapturedContentResize(width: Int, height: Int) {
        val scaled = scaleKeepingAspect(width, height, maxDimension = 1280)
        if (scaled.first != streamWidth || scaled.second != streamHeight) {
            reconfigureDimensions(scaled.first, scaled.second)
        }
    }

    fun start() {
        if (running.getAndSet(true)) return
        val thread = HandlerThread("WiFiLinkProjection").apply { start() }
        handlerThread = thread
        handler = Handler(thread.looper)

        if (registerProjectionCallback) {
            // Register callback before createVirtualDisplay (required on Android 14+)
            mediaProjection.registerCallback(projectionCallback, handler)
        }
        startEncoderAndDisplay()
    }

    fun requestKeyFrame() {
        cachedCodecConfig?.let(onEncodedFrame)
        cachedKeyFrame?.let(onEncodedFrame)
        runCatching {
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            }
            encoder?.setParameters(params)
        }
    }

    fun updateBitrate(newBitrateBps: Int) {
        val clamped = newBitrateBps.coerceIn(800_000, 12_000_000)
        if (clamped == targetBitrateBps) return
        targetBitrateBps = clamped
        runCatching {
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, clamped)
            }
            encoder?.setParameters(params)
        }
    }

    fun updateMaxBounds(maxWidth: Int, maxHeight: Int) {
        val maxDim = maxOf(maxWidth, maxHeight).coerceIn(720, 1920)
        val scaled = scaleKeepingAspect(streamWidth, streamHeight, maxDimension = maxDim)
        if (scaled.first != streamWidth || scaled.second != streamHeight) {
            reconfigureDimensions(scaled.first, scaled.second)
        }
    }

    @Synchronized
    private fun reconfigureDimensions(newWidth: Int, newHeight: Int) {
        if (!running.get()) return
        stopEncoderAndDisplayOnly()
        cachedCodecConfig = null
        cachedKeyFrame = null
        streamWidth = alignEven(newWidth)
        streamHeight = alignEven(newHeight)
        startEncoderAndDisplay()
        onStreamDimensionsChanged(streamWidth, streamHeight, targetBitrateBps)
    }

    private fun startEncoderAndDisplay() {
        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            streamWidth,
            streamHeight,
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, targetBitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, 60)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 16_666L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setInteger(MediaFormat.KEY_LATENCY, 0)
            }
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = codec.createInputSurface()
        codec.start()

        encoder = codec
        inputSurface = surface
        virtualDisplay = mediaProjection.createVirtualDisplay(
            "WiFiLinkDisplay",
            streamWidth,
            streamHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            surface,
            null,
            handler,
        )

        onStreamDimensionsChanged(streamWidth, streamHeight, targetBitrateBps)

        drainThread = Thread {
            drainEncoderLoop(codec)
        }.apply {
            name = "WiFiLinkH264Drain"
            start()
        }
    }

    private fun drainEncoderLoop(codec: MediaCodec) {
        val bufferInfo = MediaCodec.BufferInfo()
        while (running.get() && encoder === codec) {
            val index = runCatching { codec.dequeueOutputBuffer(bufferInfo, 10_000L) }.getOrElse { break }
            if (index >= 0) {
                val encodedBuffer: ByteBuffer? = runCatching { codec.getOutputBuffer(index) }.getOrNull()
                if (encodedBuffer != null && bufferInfo.size > 0) {
                    encodedBuffer.position(bufferInfo.offset)
                    encodedBuffer.limit(bufferInfo.offset + bufferInfo.size)
                    val bytes = ByteArray(bufferInfo.size)
                    encodedBuffer.get(bytes)

                    val rotation = if (streamWidth > streamHeight) 90 else 0
                    val packet = VideoFramePacket(
                        flags = bufferInfo.flags,
                        ptsUs = bufferInfo.presentationTimeUs,
                        width = streamWidth,
                        height = streamHeight,
                        rotation = rotation,
                        data = bytes,
                    )
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        cachedCodecConfig = packet
                    }
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0) {
                        cachedKeyFrame = packet
                    }
                    onEncodedFrame(packet)
                }
                runCatching { codec.releaseOutputBuffer(index, false) }
            }
        }
    }

    private fun stopEncoderAndDisplayOnly() {
        val currentEncoder = encoder
        encoder = null
        runCatching { drainThread?.join(300) }
        drainThread = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { currentEncoder?.stop() }
        runCatching { currentEncoder?.release() }
        runCatching { inputSurface?.release() }
        inputSurface = null
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        cachedCodecConfig = null
        cachedKeyFrame = null
        stopEncoderAndDisplayOnly()
        if (registerProjectionCallback) {
            runCatching { mediaProjection.unregisterCallback(projectionCallback) }
        }
        runCatching { handlerThread?.quitSafely() }
        handlerThread = null
        handler = null
    }

    companion object {
        fun alignEven(value: Int): Int = (value / 2) * 2

        fun scaleKeepingAspect(width: Int, height: Int, maxDimension: Int): Pair<Int, Int> {
            if (width <= 0 || height <= 0) return 720 to 1280
            val longest = maxOf(width, height)
            if (longest <= maxDimension) {
                return alignEven(width) to alignEven(height)
            }
            val scale = maxDimension.toFloat() / longest.toFloat()
            return alignEven((width * scale).toInt().coerceAtLeast(360)) to
                alignEven((height * scale).toInt().coerceAtLeast(360))
        }
    }
}
