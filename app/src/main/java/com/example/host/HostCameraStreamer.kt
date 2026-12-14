package com.example.host

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import androidx.core.content.ContextCompat
import com.example.core.model.VideoFramePacket
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

class HostCameraStreamer(
    private val onVideoFrame: (VideoFramePacket) -> Unit,
    private val onCameraError: (String) -> Unit = {},
    private val onCameraOpened: (width: Int, height: Int, isFront: Boolean) -> Unit = { _, _, _ -> },
) {
    companion object {
        private const val TARGET_WIDTH = 640
        private const val TARGET_HEIGHT = 480
        private const val MIN_FRAME_INTERVAL_MS = 55L
        private const val JPEG_QUALITY = 62
    }

    @Volatile
    private var running = false

    @Volatile
    private var activeUseFront = false

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private val sessionExecutor by lazy { Executors.newSingleThreadExecutor() }

    private var lastFrameSentAtMs: Long = 0L
    private var sensorOrientation: Int = 90
    private var outputReported = false
    private val nv21Baos = ByteArrayOutputStream(64 * 1024)
    private val jpegBaos = ByteArrayOutputStream(48 * 1024)

    @SuppressLint("MissingPermission")
    @Synchronized
    fun start(
        context: Context,
        useFrontCamera: Boolean,
    ): String? {
        stop()

        val hasCameraPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCameraPerm) {
            return "Grant Camera permission on the Host device to view live camera."
        }

        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return "Camera service unavailable on Host device."

        val cameraIds = runCatching { manager.cameraIdList }.getOrNull().orEmpty()
        if (cameraIds.isEmpty()) {
            return "No camera hardware found on Host device."
        }

        val desiredFacing = if (useFrontCamera) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }

        var selectedCameraId: String? = null
        var selectedChars: CameraCharacteristics? = null
        for (id in cameraIds) {
            val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == desiredFacing) {
                selectedCameraId = id
                selectedChars = chars
                break
            }
        }
        if (selectedCameraId == null) {
            selectedCameraId = cameraIds.first()
            selectedChars = runCatching { manager.getCameraCharacteristics(selectedCameraId) }.getOrNull()
        }

        val chars = selectedChars ?: return "Unable to inspect camera capabilities on Host."
        val actualFacing = chars.get(CameraCharacteristics.LENS_FACING)
        activeUseFront = actualFacing == CameraCharacteristics.LENS_FACING_FRONT
        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: if (activeUseFront) 270 else 90

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val supportedSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
        val chosenSize = pickBestCaptureSize(supportedSizes)

        val thread = HandlerThread("WiFiLinkCameraThread").apply {
            isDaemon = true
            start()
        }
        val handler = Handler(thread.looper)
        cameraThread = thread
        cameraHandler = handler
        running = true
        outputReported = false
        lastFrameSentAtMs = 0L

        val reader = ImageReader.newInstance(
            chosenSize.width,
            chosenSize.height,
            ImageFormat.YUV_420_888,
            2,
        )
        reader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                if (!running) return@setOnImageAvailableListener
                val now = System.currentTimeMillis()
                if (now - lastFrameSentAtMs < MIN_FRAME_INTERVAL_MS) {
                    return@setOnImageAvailableListener
                }
                lastFrameSentAtMs = now
                processYuvImage(image)
            } finally {
                runCatching { image.close() }
            }
        }, handler)
        imageReader = reader

        return try {
            manager.openCamera(
                selectedCameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (!running) {
                            runCatching { camera.close() }
                            return
                        }
                        cameraDevice = camera
                        createCameraSession(camera, reader, handler)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        runCatching { camera.close() }
                        if (running) {
                            onCameraError("Host camera was disconnected or claimed by another app.")
                        }
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        runCatching { camera.close() }
                        if (running) {
                            val reason = when (error) {
                                ERROR_CAMERA_IN_USE -> "Host camera is already in use by another app."
                                ERROR_MAX_CAMERAS_IN_USE -> "Too many cameras open on Host."
                                ERROR_CAMERA_DISABLED -> "Camera is disabled by Host device policy (screen may need wake/unlock)."
                                ERROR_CAMERA_DEVICE -> "Host camera hardware error."
                                ERROR_CAMERA_SERVICE -> "Host camera service unavailable."
                                else -> "Host camera unavailable (code $error)."
                            }
                            onCameraError(reason)
                        }
                    }
                },
                handler,
            )
            null
        } catch (sec: SecurityException) {
            stop()
            "Camera access denied in background on Host (${sec.localizedMessage ?: "SecurityException"})."
        } catch (err: Exception) {
            stop()
            err.localizedMessage ?: "Failed to open Host camera."
        }
    }

    @Synchronized
    fun stop() {
        running = false
        runCatching { captureSession?.stopRepeating() }
        runCatching { captureSession?.abortCaptures() }
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { cameraThread?.quitSafely() }
        cameraThread = null
        cameraHandler = null
        outputReported = false
    }

    private fun createCameraSession(
        camera: CameraDevice,
        reader: ImageReader,
        handler: Handler,
    ) {
        val surface = reader.surface
        val stateCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (!running || cameraDevice !== camera) {
                    runCatching { session.close() }
                    return
                }
                captureSession = session
                runCatching {
                    val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(surface)
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    }
                    session.setRepeatingRequest(builder.build(), null, handler)
                }.onFailure { err ->
                    if (running) {
                        onCameraError(err.localizedMessage ?: "Failed to start Host camera preview.")
                    }
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                runCatching { session.close() }
                if (running) {
                    onCameraError("Host camera session configuration failed.")
                }
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val config = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    listOf(OutputConfiguration(surface)),
                    sessionExecutor,
                    stateCallback,
                )
                camera.createCaptureSession(config)
            } else {
                @Suppress("DEPRECATION")
                camera.createCaptureSession(listOf(surface), stateCallback, handler)
            }
        }.onFailure { err ->
            if (running) {
                onCameraError(err.localizedMessage ?: "Unable to configure Host camera.")
            }
        }
    }

    private fun processYuvImage(image: Image) {
        val width = image.width
        val height = image.height
        val nv21 = yuv420ToNv21(image)

        nv21Baos.reset()
        YuvImage(nv21, ImageFormat.NV21, width, height, null).compressToJpeg(
            Rect(0, 0, width, height),
            if (sensorOrientation % 360 == 0) JPEG_QUALITY else 76,
            nv21Baos,
        )
        val rawJpeg = nv21Baos.toByteArray()

        val rotationDegrees = sensorOrientation % 360
        val finalPacketBytes: ByteArray
        val outWidth: Int
        val outHeight: Int

        if (rotationDegrees == 0) {
            finalPacketBytes = rawJpeg
            outWidth = width
            outHeight = height
        } else {
            val decoded = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size) ?: return
            val matrix = Matrix().apply {
                postRotate(rotationDegrees.toFloat())
            }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, false)
            if (rotated !== decoded) {
                decoded.recycle()
            }
            outWidth = rotated.width
            outHeight = rotated.height
            jpegBaos.reset()
            rotated.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, jpegBaos)
            rotated.recycle()
            finalPacketBytes = jpegBaos.toByteArray()
        }

        if (!outputReported) {
            outputReported = true
            onCameraOpened(outWidth, outHeight, activeUseFront)
        }

        onVideoFrame(
            VideoFramePacket(
                flags = VideoFramePacket.FLAG_JPEG_IMAGE,
                ptsUs = System.nanoTime() / 1000L,
                width = outWidth,
                height = outHeight,
                rotation = 0,
                data = finalPacketBytes,
            ),
        )
    }

    private fun yuv420ToNv21(image: Image): ByteArray {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val nv21 = ByteArray(ySize + ySize / 2)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        var outPos = 0
        if (yPixelStride == 1 && yRowStride == width) {
            yBuf.get(nv21, 0, ySize)
            outPos = ySize
        } else {
            for (row in 0 until height) {
                val rowOffset = row * yRowStride
                for (col in 0 until width) {
                    nv21[outPos++] = yBuf.get(rowOffset + col * yPixelStride)
                }
            }
        }

        val chromaHeight = height / 2
        val chromaWidth = width / 2
        val uRowStride = uPlane.rowStride
        val vRowStride = vPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vPixelStride = vPlane.pixelStride

        for (row in 0 until chromaHeight) {
            val uRowOffset = row * uRowStride
            val vRowOffset = row * vRowStride
            for (col in 0 until chromaWidth) {
                nv21[outPos++] = vBuf.get(vRowOffset + col * vPixelStride)
                nv21[outPos++] = uBuf.get(uRowOffset + col * uPixelStride)
            }
        }
        return nv21
    }

    private fun pickBestCaptureSize(sizes: List<Size>): Size {
        if (sizes.isEmpty()) return Size(TARGET_WIDTH, TARGET_HEIGHT)
        val reasonable = sizes.filter {
            it.width in 320..960 && it.height in 240..720
        }
        val pool = if (reasonable.isNotEmpty()) reasonable else sizes
        return pool.minByOrNull {
            kotlin.math.abs(it.width - TARGET_WIDTH) + kotlin.math.abs(it.height - TARGET_HEIGHT)
        } ?: Size(TARGET_WIDTH, TARGET_HEIGHT)
    }
}
