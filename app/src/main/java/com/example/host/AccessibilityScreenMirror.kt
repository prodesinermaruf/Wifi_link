package com.example.host

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.example.core.model.ControlMessage
import com.example.core.model.VideoFramePacket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

data class AccessibilityNodeVisual(
    val boundsInScreen: Rect,
    val label: String?,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isFocused: Boolean,
    val depth: Int,
)

sealed interface AccessibilityCaptureOutcome {
    data class Frame(val packet: VideoFramePacket, val sourceKind: String) : AccessibilityCaptureOutcome
    data object Throttled : AccessibilityCaptureOutcome
    data object Unavailable : AccessibilityCaptureOutcome
}

object AccessibilityScreenRenderer {
    fun encodeBitmapToJpegPacket(
        bitmap: Bitmap,
        quality: Int = 56,
        ptsUs: Long = System.nanoTime() / 1000L,
        reusableBaos: ByteArrayOutputStream? = null,
    ): VideoFramePacket {
        val width = bitmap.width
        val height = bitmap.height
        val baos = reusableBaos?.apply { reset() } ?: ByteArrayOutputStream(32 * 1024)
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 92), baos)
        val jpegBytes = baos.toByteArray()
        return VideoFramePacket(
            flags = VideoFramePacket.FLAG_JPEG_IMAGE,
            ptsUs = ptsUs,
            width = width,
            height = height,
            rotation = if (width > height) 90 else 0,
            data = jpegBytes,
        )
    }

    fun renderNodeTreeToPacket(
        screenWidth: Int,
        screenHeight: Int,
        nodes: List<AccessibilityNodeVisual>,
        activePackageLabel: String?,
        isSecureWindow: Boolean,
        maxDimension: Int = 720,
        reusableBitmap: Bitmap? = null,
        reusableBaos: ByteArrayOutputStream? = null,
        jpegQuality: Int = 58,
        isScreenOff: Boolean = false,
    ): VideoFramePacket {
        val safeW = screenWidth.coerceAtLeast(360)
        val safeH = screenHeight.coerceAtLeast(360)
        val (targetW, targetH) = MediaCodecScreenStreamer.scaleKeepingAspect(safeW, safeH, maxDimension)
        val scaleX = targetW.toFloat() / safeW.toFloat()
        val scaleY = targetH.toFloat() / safeH.toFloat()

        val ownsBitmap = reusableBitmap == null ||
            reusableBitmap.isRecycled ||
            reusableBitmap.width != targetW ||
            reusableBitmap.height != targetH
        val bitmap = if (ownsBitmap) {
            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
        } else {
            reusableBitmap!!
        }
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.parseColor("#0B1117"))

            val containerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
                color = Color.parseColor("#1E293B")
            }
            val clickableFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.parseColor("#2422D3EE")
            }
            val clickableStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = Color.parseColor("#AA22D3EE")
            }
            val editableFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.parseColor("#2838BDF8")
            }
            val editableStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = Color.parseColor("#FF38BDF8")
            }
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F1F5F9")
                textSize = (targetW / 32f).coerceIn(13f, 24f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val bannerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = if (isSecureWindow) Color.parseColor("#CC7C2D12") else Color.parseColor("#CC0F172A")
            }
            val bannerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isSecureWindow) Color.parseColor("#FED7AA") else Color.parseColor("#38BDF8")
                textSize = (targetW / 34f).coerceIn(12f, 22f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }

            for (node in nodes) {
                val left = (node.boundsInScreen.left * scaleX).coerceIn(0f, targetW.toFloat())
                val top = (node.boundsInScreen.top * scaleY).coerceIn(0f, targetH.toFloat())
                val right = (node.boundsInScreen.right * scaleX).coerceIn(0f, targetW.toFloat())
                val bottom = (node.boundsInScreen.bottom * scaleY).coerceIn(0f, targetH.toFloat())
                val w = right - left
                val h = bottom - top
                if (w < 4f || h < 4f) continue

                val rect = RectF(left, top, right, bottom)
                val radius = (minOf(w, h) * 0.14f).coerceIn(4f, 16f)

                when {
                    node.isEditable -> {
                        canvas.drawRoundRect(rect, radius, radius, editableFillPaint)
                        canvas.drawRoundRect(rect, radius, radius, editableStrokePaint)
                    }
                    node.isClickable -> {
                        canvas.drawRoundRect(rect, radius, radius, clickableFillPaint)
                        canvas.drawRoundRect(rect, radius, radius, clickableStrokePaint)
                    }
                    node.depth in 1..6 -> {
                        canvas.drawRoundRect(rect, radius, radius, containerPaint)
                    }
                }

                val label = node.label?.trim()
                if (!label.isNullOrBlank() && w >= 20f && h >= 14f) {
                    val availW = (w - 12f).coerceAtLeast(12f)
                    val ellipsized = TextUtils.ellipsize(label, textPaint, availW, TextUtils.TruncateAt.END).toString()
                    val textY = top + (h / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
                    canvas.drawText(ellipsized, left + 6f, textY.coerceIn(top + 12f, bottom - 4f), textPaint)
                }
            }

            if (isScreenOff || isSecureWindow || !activePackageLabel.isNullOrBlank()) {
                val bannerText = when {
                    isScreenOff -> "Screen Off · Tap Wake Button to Light Up Display"
                    isSecureWindow -> "Locked / Protected Screen · Remote Control Active"
                    else -> "Live UI Mirror · $activePackageLabel"
                }
                val bannerH = (targetH * 0.05f).coerceIn(30f, 52f)
                canvas.drawRect(0f, 0f, targetW.toFloat(), bannerH, bannerBgPaint)
                val availW = (targetW - 24f).coerceAtLeast(40f)
                val clipped = TextUtils.ellipsize(bannerText, bannerTextPaint, availW, TextUtils.TruncateAt.END).toString()
                val textY = (bannerH / 2f) - ((bannerTextPaint.descent() + bannerTextPaint.ascent()) / 2f)
                canvas.drawText(clipped, 12f, textY, bannerTextPaint)
            } else if (nodes.isEmpty()) {
                val bannerText = "Display Active · Tap Wake or Fast UI if Blank"
                val bannerH = (targetH * 0.05f).coerceIn(30f, 52f)
                canvas.drawRect(0f, 0f, targetW.toFloat(), bannerH, bannerBgPaint)
                val availW = (targetW - 24f).coerceAtLeast(40f)
                val clipped = TextUtils.ellipsize(bannerText, bannerTextPaint, availW, TextUtils.TruncateAt.END).toString()
                val textY = (bannerH / 2f) - ((bannerTextPaint.descent() + bannerTextPaint.ascent()) / 2f)
                canvas.drawText(clipped, 12f, textY, bannerTextPaint)
            }

            return encodeBitmapToJpegPacket(
                bitmap = bitmap,
                quality = jpegQuality,
                reusableBaos = reusableBaos,
            )
        } finally {
            if (ownsBitmap) {
                bitmap.recycle()
            }
        }
    }
}

class AccessibilityScreenMirror(
    private val onVideoFrame: (VideoFramePacket) -> Unit,
    private val onStreamStatus: (ControlMessage.StreamStatus) -> Unit,
    private val captureProvider: (
        maxDimension: Int,
        fastUiOnly: Boolean,
        executor: Executor,
        onResult: (AccessibilityCaptureOutcome) -> Unit,
    ) -> Unit = { maxDim, fastUiOnly, executor, callback ->
        AccessibilityBridge.captureScreenFrame(
            maxDimension = maxDim,
            executor = executor,
            fastUiOnly = fastUiOnly,
            onResult = callback,
        )
    },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val captureExecutor: Executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "WiFiLinkA11yMirror").apply { isDaemon = true }
    }
    private val refreshSignals = Channel<Unit>(Channel.CONFLATED)

    private val controllerConnected = AtomicBoolean(false)
    private val mediaProjectionActive = AtomicBoolean(false)
    private val accessibilityEnabled = AtomicBoolean(false)
    private val fastUiMirrorMode = AtomicBoolean(false)
    private val captureInFlight = AtomicBoolean(false)

    val isFastUiMirrorEnabled: Boolean
        get() = fastUiMirrorMode.get()

    private val targetMaxDimension = AtomicInteger(720)
    private val adaptiveIntervalMs = AtomicLong(42L)
    private val lastNotifyAtMs = AtomicLong(0L)

    @Volatile
    private var mirrorJob: Job? = null

    @Volatile
    private var postInputRefreshJob: Job? = null

    @Volatile
    private var lastReportedW: Int = 0

    @Volatile
    private var lastReportedH: Int = 0

    @Volatile
    private var lastReportedSource: String? = null

    fun setControllerConnected(connected: Boolean) {
        controllerConnected.set(connected)
        if (!connected) {
            lastReportedW = 0
            lastReportedH = 0
            lastReportedSource = null
            fastUiMirrorMode.set(false)
        }
        evaluateLoopState()
        if (connected) {
            refreshSignals.trySend(Unit)
        }
    }

    fun onMediaProjectionStateChanged(active: Boolean) {
        mediaProjectionActive.set(active)
        evaluateLoopState()
        if (!active && controllerConnected.get()) {
            refreshSignals.trySend(Unit)
        }
    }

    fun onAccessibilityServiceChanged(enabled: Boolean) {
        accessibilityEnabled.set(enabled)
        evaluateLoopState()
        if (enabled && controllerConnected.get()) {
            refreshSignals.trySend(Unit)
        }
    }

    fun setFastUiMirror(enabled: Boolean) {
        fastUiMirrorMode.set(enabled)
        adaptiveIntervalMs.set(if (enabled) 16L else 42L)
        if (shouldRun()) {
            refreshSignals.trySend(Unit)
        }
    }

    fun onStreamControl(control: ControlMessage.StreamControl) {
        if (control.maxWidth != null && control.maxHeight != null) {
            val requestedMax = maxOf(control.maxWidth, control.maxHeight)
            targetMaxDimension.set(((requestedMax * 3) / 4).coerceIn(540, 960))
        }
        control.preferFastUiMirror?.let { preferFast ->
            setFastUiMirror(preferFast)
        }
        if (control.requestKeyframe && shouldRun()) {
            refreshSignals.trySend(Unit)
        }
    }

    fun notifyWindowUpdated() {
        if (!shouldRun()) return
        val now = System.currentTimeMillis()
        val prev = lastNotifyAtMs.get()
        val minGapMs = if (fastUiMirrorMode.get()) 16L else 35L
        if (now - prev >= minGapMs && lastNotifyAtMs.compareAndSet(prev, now)) {
            refreshSignals.trySend(Unit)
        }
    }

    fun notifyInputDispatched() {
        if (!shouldRun()) return
        postInputRefreshJob?.cancel()
        postInputRefreshJob = scope.launch {
            delay(if (fastUiMirrorMode.get()) 18L else 45L)
            if (shouldRun()) {
                refreshSignals.trySend(Unit)
            }
        }
    }

    private fun shouldRun(): Boolean =
        controllerConnected.get() && !mediaProjectionActive.get() && accessibilityEnabled.get()

    @Synchronized
    private fun evaluateLoopState() {
        if (shouldRun()) {
            if (mirrorJob?.isActive != true) {
                mirrorJob = scope.launch { runMirrorLoop() }
            }
        } else {
            mirrorJob?.cancel()
            mirrorJob = null
            postInputRefreshJob?.cancel()
            postInputRefreshJob = null
            captureInFlight.set(false)
        }
    }

    private suspend fun runMirrorLoop() {
        while (scope.isActive && shouldRun()) {
            val cycleStartMs = System.currentTimeMillis()
            val fastUiOnly = fastUiMirrorMode.get()
            if (captureInFlight.compareAndSet(false, true)) {
                try {
                    val outcome = withTimeoutOrNull(2_000L) {
                        suspendCancellableCoroutine<AccessibilityCaptureOutcome> { cont ->
                            captureProvider(
                                targetMaxDimension.get(),
                                fastUiOnly,
                                captureExecutor,
                            ) { result ->
                                if (cont.isActive) cont.resume(result)
                            }
                        }
                    } ?: AccessibilityCaptureOutcome.Unavailable

                    when (outcome) {
                        is AccessibilityCaptureOutcome.Frame -> {
                            val frame = outcome.packet
                            val minTargetInterval = if (fastUiOnly) 16L else 33L
                            val currentInterval = adaptiveIntervalMs.get()
                            if (currentInterval > minTargetInterval) {
                                adaptiveIntervalMs.set((currentInterval - 15L).coerceAtLeast(minTargetInterval))
                            }
                            if (frame.width != lastReportedW ||
                                frame.height != lastReportedH ||
                                outcome.sourceKind != lastReportedSource
                            ) {
                                lastReportedW = frame.width
                                lastReportedH = frame.height
                                lastReportedSource = outcome.sourceKind
                                val statusMessage = if (outcome.sourceKind == "fastUiMirror") {
                                    "Fast UI Mirror (30–60 FPS · No Cast)"
                                } else {
                                    "Accessibility Screen Mirror"
                                }
                                onStreamStatus(
                                    ControlMessage.StreamStatus(
                                        active = true,
                                        width = frame.width,
                                        height = frame.height,
                                        rotation = frame.rotation,
                                        bitrateBps = 4_000_000,
                                        message = statusMessage,
                                    ),
                                )
                            }
                            onVideoFrame(frame)
                        }
                        AccessibilityCaptureOutcome.Throttled -> {
                            val nextInterval = (adaptiveIntervalMs.get() + 45L).coerceAtMost(280L)
                            adaptiveIntervalMs.set(nextInterval)
                        }
                        AccessibilityCaptureOutcome.Unavailable -> {
                            val nextInterval = (adaptiveIntervalMs.get() + 40L).coerceAtMost(280L)
                            adaptiveIntervalMs.set(nextInterval)
                        }
                    }
                } finally {
                    captureInFlight.set(false)
                }
            }
            val elapsedMs = System.currentTimeMillis() - cycleStartMs
            val waitMs = (adaptiveIntervalMs.get() - elapsedMs).coerceAtLeast(0L)
            if (waitMs > 0L) {
                withTimeoutOrNull(waitMs) {
                    refreshSignals.receive()
                }
            } else {
                refreshSignals.tryReceive()
            }
        }
    }
}
