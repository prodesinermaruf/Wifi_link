package com.example.host

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.core.model.ControlMessage
import com.example.core.model.SystemActionType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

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
    private val reusableBaos = ByteArrayOutputStream(48 * 1024)
    private val fastScalePaint = Paint().apply { isFilterBitmap = false }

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

    override fun onInterrupt() {}

    override fun onDestroy() {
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
        if (fastUiOnly) {
            executor.execute {
                onResult(buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = false, fastUi = true))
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
                                        ?: return@runCatching buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = false)
                                    try {
                                        hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                    } finally {
                                        hwBitmap.recycle()
                                    }
                                } finally {
                                    hwBuffer.close()
                                }
                                if (softBitmap == null) {
                                    return@runCatching buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = false)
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

                                val packet = AccessibilityScreenRenderer.encodeBitmapToJpegPacket(
                                    bitmap = targetBitmap,
                                    quality = 56,
                                    reusableBaos = reusableBaos,
                                )
                                AccessibilityCaptureOutcome.Frame(packet, "takeScreenshot")
                            }.getOrElse {
                                buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = false)
                            }
                            onResult(outcome)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                                onResult(AccessibilityCaptureOutcome.Throttled)
                            } else {
                                onResult(
                                    buildWindowTreeOutcome(
                                        screenW = screenW,
                                        screenH = screenH,
                                        maxDimension = maxDimension,
                                        isSecure = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                                            errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW),
                                    ),
                                )
                            }
                        }
                    },
                )
            }.onFailure {
                onResult(buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = false))
            }
        } else {
            executor.execute {
                onResult(buildWindowTreeOutcome(screenW, screenH, maxDimension, isSecure = false))
            }
        }
    }

    private fun buildWindowTreeOutcome(
        screenW: Int,
        screenH: Int,
        maxDimension: Int,
        isSecure: Boolean,
        fastUi: Boolean = false,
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
                jpegQuality = if (fastUi) 50 else 58,
            )
            val kind = when {
                isSecure -> "secureWindowMirror"
                fastUi -> "fastUiMirror"
                else -> "windowTree"
            }
            AccessibilityCaptureOutcome.Frame(packet, kind)
        }.getOrElse {
            AccessibilityCaptureOutcome.Unavailable
        }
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
                val label = node.text?.toString()?.takeIf { it.isNotBlank() }
                    ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                    ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        node.hintText?.toString()?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                if (label != null || node.isClickable || node.isEditable || node.isScrollable || depth in 1..4) {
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
            is ControlMessage.InputTap -> {
                val x = (command.xNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
                val y = (command.yNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                val duration = if (command.longPress) 600L else 55L
                dispatchStroke(x, y, x, y, duration)
            }
            is ControlMessage.InputMove -> {
                if ((command.buttonsMask and 1) != 0) {
                    val x = (command.xNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
                    val y = (command.yNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                    dispatchStroke(x, y, x, y, 40L)
                }
            }
            is ControlMessage.InputDrag -> {
                val sx = (command.startXNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
                val sy = (command.startYNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                val ex = (command.endXNorm.coerceIn(0f, 1f) * screenW).coerceIn(1f, (screenW - 1).toFloat())
                val ey = (command.endYNorm.coerceIn(0f, 1f) * screenH).coerceIn(1f, (screenH - 1).toFloat())
                dispatchStroke(sx, sy, ex, ey, command.durationMs.coerceIn(60L, 1200L))
            }
            is ControlMessage.InputScroll -> {
                val sx = (command.xNorm.coerceIn(0.1f, 0.9f) * screenW)
                val sy = (command.yNorm.coerceIn(0.1f, 0.9f) * screenH)
                val ex = (sx + command.deltaXNorm * screenW * 0.45f).coerceIn(1f, (screenW - 1).toFloat())
                val ey = (sy + command.deltaYNorm * screenH * 0.45f).coerceIn(1f, (screenH - 1).toFloat())
                dispatchStroke(sx, sy, ex, ey, 160L)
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
