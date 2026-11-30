package com.example.host

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.core.model.ControlMessage
import com.example.core.model.SystemActionType
import com.example.core.model.TouchPointerAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import kotlin.math.hypot

@Suppress("DEPRECATION")
internal fun wakeDeviceScreen(context: Context) {
    runCatching {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val wakeLock = powerManager.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE,
            "WiFiLink:RemoteWakeScreen",
        )
        wakeLock.acquire(4_000L)
    }
}

object AccessibilityBridge {
    private val _isServiceEnabled = MutableStateFlow(false)
    val isServiceEnabled: StateFlow<Boolean> = _isServiceEnabled.asStateFlow()

    @Volatile
    private var activeService: RemoteInputAccessibilityService? = null

    @Volatile
    private var windowChangeListener: ((packageName: String?, className: String?, isProtected: Boolean) -> Unit)? = null

    @Volatile
    private var screenContentListener: (() -> Unit)? = null

    fun setWindowChangeListener(
        listener: ((packageName: String?, className: String?, isProtected: Boolean) -> Unit)?,
    ) {
        windowChangeListener = listener
    }

    fun setScreenContentListener(listener: (() -> Unit)?) {
        screenContentListener = listener
    }

    internal fun onConnected(service: RemoteInputAccessibilityService) {
        activeService = service
        _isServiceEnabled.value = true
    }

    internal fun onDisconnected() {
        activeService = null
        _isServiceEnabled.value = false
    }

    internal fun onWindowChanged(packageName: String?, className: String?, isProtected: Boolean) {
        windowChangeListener?.invoke(packageName, className, isProtected)
        screenContentListener?.invoke()
    }

    internal fun onScreenContentChanged() {
        screenContentListener?.invoke()
    }

    fun dispatchRemoteCommand(command: ControlMessage) {
        activeService?.handleRemoteCommand(command)
    }

    fun captureScreenFrame(
        maxDimension: Int,
        executor: Executor,
        fastUiOnly: Boolean = false,
        onResult: (AccessibilityCaptureOutcome) -> Unit,
    ) {
        val service = activeService
        if (service == null) {
            onResult(AccessibilityCaptureOutcome.Unavailable)
            return
        }
        service.captureScreenSnapshot(maxDimension, executor, fastUiOnly, onResult)
    }
}

class RemoteInputAccessibilityService : AccessibilityService() {

    private var reusableScaledBitmap: Bitmap? = null
    private var reusableTreeBitmap: Bitmap? = null
    private val reusableBaos = ByteArrayOutputStream(64 * 1024)
    private val fastScalePaint = Paint().apply { isFilterBitmap = false }
    private val mainHandler = Handler(Looper.getMainLooper())

    // Live continuous touch state machine (runs exclusively on mainHandler)
    private var liveStroke: GestureDescription.StrokeDescription? = null
    private var gestureInFlight: Boolean = false
    private var isFingerDown: Boolean = false
    private var gestureStartedAtMs: Long = 0L
    private var activeTouchX: Float = 0f
    private var activeTouchY: Float = 0f
    private var pendingTouchX: Float = 0f
    private var pendingTouchY: Float = 0f
    private var hasPendingMove: Boolean = false
    private var legacyDownX: Float = 0f
    private var legacyDownY: Float = 0f
    private var legacyDownAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBridge.onConnected(this)
        (application as? com.example.WiFiLinkApplication)?.container?.onBackgroundAccessibilityConnected()
        val rootPkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (!rootPkg.isNullOrBlank()) {
            AccessibilityBridge.onWindowChanged(rootPkg, null, false)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = event.packageName?.toString()
                    ?: runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
                val cls = event.className?.toString()
                val isPasswordOrSecured = event.isPassword
                AccessibilityBridge.onWindowChanged(pkg, cls, isPasswordOrSecured)
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                AccessibilityBridge.onScreenContentChanged()
            }
        }
    }

    override fun onInterrupt() {
        mainHandler.post { resetLiveTouchState() }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        reusableScaledBitmap?.let {
            if (!it.isRecycled) it.recycle()
        }
        reusableScaledBitmap = null
        reusableTreeBitmap?.let {
            if (!it.isRecycled) it.recycle()
        }
        reusableTreeBitmap = null
        AccessibilityBridge.onDisconnected()
        super.onDestroy()
    }

    fun captureScreenSnapshot(
        maxDimension: Int,
        executor: Executor,
        fastUiOnly: Boolean = false,
        onResult: (AccessibilityCaptureOutcome) -> Unit,
    ) {
        val (screenW, screenH) = currentScreenPixels()
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isInteractive = powerManager?.isInteractive ?: true
        val isLocked = keyguardManager?.isKeyguardLocked ?: false

        if (!isInteractive) {
            executor.execute {
                onResult(
                    buildWindowTreeOutcome(
                        screenW = screenW,
                        screenH = screenH,
                        maxDimension = maxDimension,
                        isSecure = isLocked,
                        fastUi = true,
                        isScreenOff = true,
                    ),
                )
            }
            return
        }

        if (fastUiOnly) {
            executor.execute {
                onResult(
                    buildWindowTreeOutcome(
                        screenW = screenW,
                        screenH = screenH,
                        maxDimension = maxDimension,
                        isSecure = isLocked,
                        fastUi = true,
                        isScreenOff = false,
                    ),
                )
            }
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    executor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val outcome = runCatching {
                                val hwBuffer = screenshot.hardwareBuffer
                                val softBitmap = try {
                                    val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                                        ?: return@runCatching buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = isLocked)
                                    try {
                                        hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                    } finally {
                                        hwBitmap.recycle()
                                    }
                                } finally {
                                    hwBuffer.close()
                                }
                                if (softBitmap == null) {
                                    return@runCatching buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = isLocked)
                                }
                                val (dstW, dstH) = MediaCodecScreenStreamer.scaleKeepingAspect(
                                    softBitmap.width,
                                    softBitmap.height,
                                    maxDimension,
                                )
                                val targetBitmap = reusableScaledBitmap?.takeIf {
                                    !it.isRecycled && it.width == dstW && it.height == dstH
                                } ?: run {
                                    reusableScaledBitmap?.let { if (!it.isRecycled) it.recycle() }
                                    Bitmap.createBitmap(dstW, dstH, Bitmap.Config.RGB_565).also {
                                        reusableScaledBitmap = it
                                    }
                                }
                                val srcRect = Rect(0, 0, softBitmap.width, softBitmap.height)
                                val dstRect = Rect(0, 0, dstW, dstH)
                                Canvas(targetBitmap).drawBitmap(softBitmap, srcRect, dstRect, fastScalePaint)
                                softBitmap.recycle()

                                if (isBitmapMostlyBlack(targetBitmap)) {
                                    return@runCatching buildWindowTreeOutcome(
                                        screenW = screenW,
                                        screenH = screenH,
                                        maxDimension = maxDimension,
                                        isSecure = isLocked,
                                        fastUi = false,
                                        isScreenOff = false,
                                    )
                                }

                                val packet = AccessibilityScreenRenderer.encodeBitmapToJpegPacket(
                                    bitmap = targetBitmap,
                                    quality = 64,
                                    reusableBaos = reusableBaos,
                                )
                                AccessibilityCaptureOutcome.Frame(packet, "takeScreenshot")
                            }.getOrElse {
                                buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = isLocked)
                            }
                            onResult(outcome)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                                onResult(AccessibilityCaptureOutcome.Throttled)
                            } else {
                                val isSecure = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                                    errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW
                                onResult(
                                    buildWindowTreeOutcome(
                                        screenW = screenW,
                                        screenH = screenH,
                                        maxDimension = maxDimension,
                                        isSecure = isSecure || isLocked,
                                    ),
                                )
                            }
                        }
                    },
                )
            }.onFailure {
                onResult(buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = isLocked))
            }
        } else {
            executor.execute {
                onResult(buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = isLocked))
            }
        }
    }

    private fun isBitmapMostlyBlack(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return true
        val stepX = (w / 8).coerceAtLeast(1)
        val stepY = (h / 8).coerceAtLeast(1)
        var y = stepY / 2
        while (y < h) {
            var x = stepX / 2
            while (x < w) {
                val c = bitmap.getPixel(x, y)
                val maxChannel = maxOf(Color.red(c), Color.green(c), Color.blue(c))
                if (maxChannel > 4) {
                    return false
                }
                x += stepX
            }
            y += stepY
        }
        return true
    }

    private fun buildWindowTreeOutcome(
        screenW: Int,
        screenH: Int,
        maxDimension: Int,
        isSecure: Boolean,
        fastUi: Boolean = false,
        isScreenOff: Boolean = false,
    ): AccessibilityCaptureOutcome {
        return runCatching {
            val collected = mutableListOf<AccessibilityNodeVisual>()
            val roots = mutableListOf<AccessibilityNodeInfo>()
            runCatching {
                windows?.sortedBy { it.layer }?.forEach { win ->
                    win.root?.let { roots += it }
                }
            }
            if (roots.isEmpty()) {
                runCatching { rootInActiveWindow }.getOrNull()?.let { roots += it }
            }
            val pkgLabel = roots.lastOrNull()?.packageName?.toString()
            for (root in roots) {
                collectNodeVisuals(root, depth = 0, out = collected)
            }
            val safeW = screenW.coerceAtLeast(360)
            val safeH = screenH.coerceAtLeast(360)
            val (dstW, dstH) = MediaCodecScreenStreamer.scaleKeepingAspect(safeW, safeH, maxDimension)
            val treeBitmap = reusableTreeBitmap?.takeIf {
                !it.isRecycled && it.width == dstW && it.height == dstH
            } ?: run {
                reusableTreeBitmap?.let { if (!it.isRecycled) it.recycle() }
                Bitmap.createBitmap(dstW, dstH, Bitmap.Config.RGB_565).also {
                    reusableTreeBitmap = it
                }
            }
            val packet = AccessibilityScreenRenderer.renderNodeTreeToPacket(
                screenWidth = screenW,
                screenHeight = screenH,
                nodes = collected,
                activePackageLabel = pkgLabel,
                isSecureWindow = isSecure,
                maxDimension = maxDimension,
                reusableBitmap = treeBitmap,
                reusableBaos = reusableBaos,
                jpegQuality = if (fastUi) 54 else 60,
                isScreenOff = isScreenOff,
            )
            val kind = when {
                isScreenOff -> "screenOffMirror"
                isSecure -> "secureWindowMirror"
                fastUi -> "fastUiMirror"
                else -> "windowTree"
            }
            AccessibilityCaptureOutcome.Frame(packet, kind)
        }.getOrElse {
            AccessibilityCaptureOutcome.Unavailable
        }
    }

    private fun hasDescendantText(node: AccessibilityNodeInfo): Boolean {
        val count = node.childCount.coerceAtMost(8)
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            if (!child.text.isNullOrBlank()) return true
            if (child.childCount > 0 && hasDescendantText(child)) return true
        }
        return false
    }

    private fun collectNodeVisuals(
        node: AccessibilityNodeInfo,
        depth: Int,
        out: MutableList<AccessibilityNodeVisual>,
    ) {
        if (out.size >= 160 || depth > 14) return
        if (node.isVisibleToUser) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 2 && rect.height() > 2) {
                val rawLabel = node.text?.toString()?.takeIf { it.isNotBlank() }
                    ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                    ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        node.hintText?.toString()?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                val label = if (node.text.isNullOrBlank() && node.childCount > 0 && hasDescendantText(node)) {
                    null
                } else {
                    rawLabel
                }
                if (label != null || node.isClickable || node.isEditable) {
                    out += AccessibilityNodeVisual(
                        boundsInScreen = rect,
                        label = label,
                        isClickable = node.isClickable,
                        isEditable = node.isEditable,
                        isScrollable = node.isScrollable,
                        isFocused = node.isFocused,
                        depth = depth,
                    )
                }
            }
        }
        val childCount = node.childCount.coerceAtMost(24)
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            collectNodeVisuals(child, depth + 1, out)
        }
    }

    fun handleRemoteCommand(command: ControlMessage) {
        val (screenW, screenH) = currentScreenPixels()
        when (command) {
            is ControlMessage.InputTouch -> {
                val x = (command.xNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
                val y = (command.yNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                mainHandler.post {
                    handleLiveTouchOnMain(command.action, x, y)
                }
            }
            is ControlMessage.InputTap -> {
                val x = (command.xNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
                val y = (command.yNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                val duration = if (command.longPress) 580L else 40L
                mainHandler.post {
                    resetLiveTouchState()
                    dispatchStroke(x, y, x, y, duration)
                }
            }
            is ControlMessage.InputMove -> {
                if ((command.buttonsMask and 1) != 0) {
                    val x = (command.xNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
                    val y = (command.yNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                    mainHandler.post {
                        if (isFingerDown) {
                            handleLiveTouchOnMain(TouchPointerAction.MOVE, x, y)
                        } else {
                            dispatchStroke(x, y, x, y, 28L)
                        }
                    }
                }
            }
            is ControlMessage.InputDrag -> {
                val sx = (command.startXNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
                val sy = (command.startYNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                val ex = (command.endXNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
                val ey = (command.endYNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                mainHandler.post {
                    resetLiveTouchState()
                    dispatchStroke(sx, sy, ex, ey, command.durationMs.coerceIn(45L, 1200L))
                }
            }
            is ControlMessage.InputScroll -> {
                val sx = (command.xNorm.coerceIn(0.1f, 0.9f) * screenW)
                val sy = (command.yNorm.coerceIn(0.1f, 0.9f) * screenH)
                val ex = (sx + command.deltaXNorm * screenW * 0.45f).coerceIn(1f, (screenW - 1).toFloat())
                val ey = (sy + command.deltaYNorm * screenH * 0.45f).coerceIn(1f, (screenH - 1).toFloat())
                mainHandler.post {
                    resetLiveTouchState()
                    dispatchStroke(sx, sy, ex, ey, 140L)
                }
            }
            is ControlMessage.InputSystemAction -> {
                when (command.action) {
                    SystemActionType.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
                    SystemActionType.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
                    SystemActionType.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
                    SystemActionType.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                    SystemActionType.LOCK_SCREEN -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                        }
                    }
                    SystemActionType.POWER_DIALOG -> {
                        performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
                    }
                    SystemActionType.WAKE_SCREEN -> {
                        wakeDeviceScreen(this)
                    }
                    SystemActionType.VOLUME_UP -> {
                        val am = getSystemService(AUDIO_SERVICE) as? AudioManager
                        am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    }
                    SystemActionType.VOLUME_DOWN -> {
                        val am = getSystemService(AUDIO_SERVICE) as? AudioManager
                        am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    }
                    SystemActionType.VOLUME_MUTE -> {
                        val am = getSystemService(AUDIO_SERVICE) as? AudioManager
                        am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
                    }
                }
            }
            is ControlMessage.InputKey -> {
                when (command.keyCode) {
                    KeyEvent.KEYCODE_BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
                    KeyEvent.KEYCODE_HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
                    KeyEvent.KEYCODE_APP_SWITCH -> performGlobalAction(GLOBAL_ACTION_RECENTS)
                    KeyEvent.KEYCODE_DEL -> applyTextEdit("\b")
                    KeyEvent.KEYCODE_ENTER -> {
                        val focus = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                        if (focus != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            focus.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                        }
                    }
                }
            }
            is ControlMessage.InputText -> {
                applyTextEdit(command.text)
            }
            else -> {}
        }
    }

    private fun resetLiveTouchState() {
        isFingerDown = false
        hasPendingMove = false
        gestureInFlight = false
        liveStroke = null
    }

    private fun handleLiveTouchOnMain(action: TouchPointerAction, x: Float, y: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            when (action) {
                TouchPointerAction.DOWN -> {
                    legacyDownX = x
                    legacyDownY = y
                    legacyDownAtMs = SystemClock.uptimeMillis()
                }
                TouchPointerAction.MOVE -> {
                    if (hypot((x - legacyDownX).toDouble(), (y - legacyDownY).toDouble()) > 16.0) {
                        dispatchStroke(legacyDownX, legacyDownY, x, y, 40L)
                        legacyDownX = x
                        legacyDownY = y
                    }
                }
                TouchPointerAction.UP -> {
                    val elapsed = (SystemClock.uptimeMillis() - legacyDownAtMs).coerceAtLeast(30L)
                    if (hypot((x - legacyDownX).toDouble(), (y - legacyDownY).toDouble()) < 10.0) {
                        dispatchStroke(x, y, x, y, if (elapsed >= 450L) 580L else 40L)
                    } else {
                        dispatchStroke(legacyDownX, legacyDownY, x, y, 45L)
                    }
                }
                TouchPointerAction.CANCEL -> Unit
            }
            return
        }

        when (action) {
            TouchPointerAction.DOWN -> {
                resetLiveTouchState()
                isFingerDown = true
                gestureStartedAtMs = SystemClock.uptimeMillis()
                activeTouchX = x
                activeTouchY = y
                pendingTouchX = x
                pendingTouchY = y
                hasPendingMove = false

                val initialPath = Path().apply { moveTo(x, y) }
                val stroke = GestureDescription.StrokeDescription(initialPath, 0L, 20L, true)
                liveStroke = stroke
                gestureInFlight = true
                dispatchContinuationStroke(stroke)
            }
            TouchPointerAction.MOVE -> {
                if (!isFingerDown) {
                    handleLiveTouchOnMain(TouchPointerAction.DOWN, x, y)
                    return
                }
                pendingTouchX = x
                pendingTouchY = y
                if (hypot((x - activeTouchX).toDouble(), (y - activeTouchY).toDouble()) >= 1.5) {
                    hasPendingMove = true
                }
            }
            TouchPointerAction.UP, TouchPointerAction.CANCEL -> {
                if (action == TouchPointerAction.UP) {
                    pendingTouchX = x
                    pendingTouchY = y
                    if (hypot((x - activeTouchX).toDouble(), (y - activeTouchY).toDouble()) >= 1.5) {
                        hasPendingMove = true
                    }
                }
                isFingerDown = false
                if (!gestureInFlight && liveStroke != null) {
                    continueLiveGestureStep()
                }
            }
        }
    }

    private fun dispatchContinuationStroke(stroke: GestureDescription.StrokeDescription) {
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = runCatching {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (liveStroke !== stroke) return
                        gestureInFlight = false
                        continueLiveGestureStep()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (liveStroke === stroke) {
                            resetLiveTouchState()
                        }
                    }
                },
                mainHandler,
            )
        }.getOrDefault(false)
        if (!dispatched) {
            resetLiveTouchState()
        }
    }

    private fun continueLiveGestureStep() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val currentStroke = liveStroke ?: return

        val moved = hasPendingMove ||
            hypot((pendingTouchX - activeTouchX).toDouble(), (pendingTouchY - activeTouchY).toDouble()) >= 1.5
        val path = Path().apply {
            moveTo(activeTouchX, activeTouchY)
            if (moved) {
                lineTo(pendingTouchX, pendingTouchY)
            }
        }
        val timedOutHold = (SystemClock.uptimeMillis() - gestureStartedAtMs) > 12_000L

        if (!isFingerDown || timedOutHold) {
            val endDuration = if (moved) 14L else 8L
            val finishStroke = currentStroke.continueStroke(path, 0L, endDuration, false)
            activeTouchX = pendingTouchX
            activeTouchY = pendingTouchY
            hasPendingMove = false
            isFingerDown = false
            liveStroke = finishStroke
            gestureInFlight = true
            dispatchGesture(
                GestureDescription.Builder().addStroke(finishStroke).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (liveStroke === finishStroke) {
                            resetLiveTouchState()
                        }
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (liveStroke === finishStroke) {
                            resetLiveTouchState()
                        }
                    }
                },
                mainHandler,
            )
            return
        }

        val segmentDuration: Long
        val nextStroke = if (moved) {
            segmentDuration = 18L
            hasPendingMove = false
            activeTouchX = pendingTouchX
            activeTouchY = pendingTouchY
            currentStroke.continueStroke(path, 0L, segmentDuration, true)
        } else {
            // Keep finger held in short intervals so release is crisp AND native long-press works naturally
            segmentDuration = 40L
            currentStroke.continueStroke(path, 0L, segmentDuration, true)
        }
        liveStroke = nextStroke
        gestureInFlight = true
        dispatchContinuationStroke(nextStroke)
    }

    private fun applyTextEdit(text: String) {
        val focus = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focus != null && focus.isEditable) {
            val existing = focus.text?.toString().orEmpty()
            val updated = if (text == "\b") {
                existing.dropLast(1)
            } else {
                existing + text
            }
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
            }
            focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }
    }

    private fun dispatchStroke(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long) {
        val path = Path().apply {
            moveTo(startX, startY)
            if (startX != endX || startY != endY) {
                lineTo(endX, endY)
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun currentScreenPixels(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(WindowManager::class.java)
            val bounds = wm.maximumWindowMetrics.bounds
            return bounds.width() to bounds.height()
        }
        val dm = resources.displayMetrics
        return dm.widthPixels to dm.heightPixels
    }
}

