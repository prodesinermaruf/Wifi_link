package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.KeyEvent as AndroidKeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.runtime.mutableIntStateOf
import com.example.core.model.DisplayMonitorInfo
import com.example.controller.MediaCodecVideoDecoder
import com.example.core.model.ActiveAppInfo
import com.example.core.model.ActiveTransportKind
import com.example.core.model.AppControlSupport
import com.example.core.model.AudioSourceMode
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.HybridConnectionDiagnostics
import com.example.core.model.KeyEventAction
import com.example.core.model.RemoteAudioState
import com.example.core.model.StreamQualityPreset
import com.example.core.model.SystemActionType
import com.example.core.model.TouchControlMode
import com.example.core.model.TouchPointerAction
import com.example.core.model.VideoFramePacket
import com.example.core.model.isJpegVideoFrame
import com.example.core.network.WiFiLinkClient
import com.example.ui.components.StatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStatusColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteViewerScreen(
    client: WiFiLinkClient,
    connectionState: ConnectionState,
    touchMode: TouchControlMode,
    activeRemoteApp: ActiveAppInfo? = null,
    initialViewOnly: Boolean = false,
    remoteAudioState: RemoteAudioState = RemoteAudioState(),
    monitors: List<DisplayMonitorInfo> = emptyList(),
    selectedMonitorIndex: Int = 0,
    cursorSensitivity: Float = 1.0f,
    targetFps: Int = 30,
    remoteWebRtcVideoTrack: VideoTrack? = null,
    eglBaseContext: EglBase.Context? = null,
    hybridDiagnostics: HybridConnectionDiagnostics = HybridConnectionDiagnostics(),
    remoteCameraStatus: ControlMessage.CameraStreamStatus = ControlMessage.CameraStreamStatus(active = false),
    onRestartIce: () -> Unit = {},
    onSelectMonitor: (Int) -> Unit = {},
    onSetTargetFps: (Int) -> Unit = {},
    onToggleRealtimeAudio: () -> Unit = {},
    onToggleVoiceMic: () -> Unit = {},
    onToggleAudioRecord: () -> Unit = {},
    onToggleAudioMute: () -> Unit = {},
    onSelectAudioSource: (AudioSourceMode) -> Unit = {},
    onToggleCamera: () -> Unit = {},
    onSwitchCameraLens: () -> Unit = {},
    onToggleTouchMode: (TouchControlMode) -> Unit,
    onSendInput: (ControlMessage) -> Unit,
    onReconnectNow: () -> Unit,
    onExitViewer: () -> Unit,
    onDisconnect: () -> Unit,
) {
    BackHandler { onExitViewer() }

    val statusColors = LocalStatusColors.current
    val density = LocalDensity.current

    var videoWidth by remember { mutableStateOf(720) }
    var videoHeight by remember { mutableStateOf(1280) }
    var isViewOnly by remember(initialViewOnly) { mutableStateOf(initialViewOnly) }
    var showKeyboardBar by remember { mutableStateOf(false) }
    var showPowerChoices by remember { mutableStateOf(false) }
    var showSessionDetails by remember { mutableStateOf(false) }
    var controlsHidden by remember { mutableStateOf(false) }
    var fullscreenMode by remember { mutableStateOf(false) }
    var ctrlSticky by remember { mutableStateOf(false) }
    var altSticky by remember { mutableStateOf(false) }
    var shiftSticky by remember { mutableStateOf(false) }
    var superSticky by remember { mutableStateOf(false) }
    var currentFpsSetting by remember(targetFps) { mutableIntStateOf(targetFps) }
    var currentQualityPreset by remember { mutableStateOf(StreamQualityPreset.AUTO_ADAPTIVE) }
    var textDraft by remember { mutableStateOf("") }

    fun activeMetaMask(): Int {
        var meta = 0
        if (ctrlSticky) meta = meta or AndroidKeyEvent.META_CTRL_ON
        if (altSticky) meta = meta or AndroidKeyEvent.META_ALT_ON
        if (shiftSticky) meta = meta or AndroidKeyEvent.META_SHIFT_ON
        if (superSticky) meta = meta or AndroidKeyEvent.META_META_ON
        return meta
    }

    // Auto-transparency state: bright on touch/interaction, translucent ghost when idle
    var lastHudInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isHudIdle by remember { mutableStateOf(false) }
    val touchHud: () -> Unit = {
        lastHudInteractionMs = System.currentTimeMillis()
        isHudIdle = false
    }

    LaunchedEffect(
        lastHudInteractionMs,
        controlsHidden,
        showKeyboardBar,
        showPowerChoices,
        showSessionDetails,
    ) {
        if (showKeyboardBar || showPowerChoices || showSessionDetails) {
            isHudIdle = false
        } else {
            delay(2_200L)
            isHudIdle = true
        }
    }

    val hudAlpha by animateFloatAsState(
        targetValue = when {
            isHudIdle && controlsHidden -> 0.24f
            isHudIdle -> 0.28f
            else -> 0.94f
        },
        animationSpec = tween(durationMillis = 240),
        label = "viewer_hud_alpha",
    )

    // Trackpad virtual cursor normalized coordinates & live direct touch ring
    var cursorNormX by remember { mutableFloatStateOf(0.5f) }
    var cursorNormY by remember { mutableFloatStateOf(0.5f) }
    var liveTouchActive by remember { mutableStateOf(false) }
    var liveTouchNormX by remember { mutableFloatStateOf(0.5f) }
    var liveTouchNormY by remember { mutableFloatStateOf(0.5f) }

    // Movable floating controls offsets (X/Y anywhere across screen)
    var dockOffsetX by remember { mutableFloatStateOf(0f) }
    var dockOffsetY by remember { mutableFloatStateOf(0f) }
    var dockSize by remember { mutableStateOf(IntSize(1, 1)) }

    var orbOffsetX by remember { mutableFloatStateOf(0f) }
    var orbOffsetY by remember { mutableFloatStateOf(0f) }
    var orbInitialized by remember { mutableStateOf(false) }

    var snapshotBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var isMirrorMode by remember { mutableStateOf(false) }
    var hasRenderedH264 by remember { mutableStateOf(false) }
    var hasRenderedWebRtcFrame by remember { mutableStateOf(false) }
    LaunchedEffect(remoteWebRtcVideoTrack) {
        hasRenderedWebRtcFrame = false
    }
    val isCameraModeActive = remoteCameraStatus.active
    var wasCameraActive by remember { mutableStateOf(false) }
    LaunchedEffect(isCameraModeActive) {
        if (wasCameraActive && !isCameraModeActive) {
            snapshotBitmap = null
            isMirrorMode = false
            onSendInput(ControlMessage.StreamControl(requestKeyframe = true))
        }
        wasCameraActive = isCameraModeActive
    }
    var fastUiMirrorEnabled by remember { mutableStateOf(false) }
    var streamHintMessage by remember { mutableStateOf<String?>(null) }
    val jpegFrameChannel = remember(client) { Channel<VideoFramePacket>(Channel.CONFLATED) }

    val decoder = remember {
        MediaCodecVideoDecoder(
            onResolutionChanged = { w, h ->
                videoWidth = w
                videoHeight = h
            },
            onDecoderNeedsKeyframe = {
                onSendInput(ControlMessage.StreamControl(requestKeyframe = true))
            },
            onFirstFrameRendered = {
                hasRenderedH264 = true
            },
        )
    }

    LaunchedEffect(client, jpegFrameChannel) {
        val decodeOpts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        for (frame in jpegFrameChannel) {
            val decoded = withContext(Dispatchers.Default) {
                runCatching {
                    BitmapFactory.decodeByteArray(frame.data, 0, frame.data.size, decodeOpts)?.asImageBitmap()
                }.getOrNull()
            }
            if (decoded != null) {
                snapshotBitmap = decoded
                isMirrorMode = true
                if (frame.width > 0 && frame.height > 0) {
                    videoWidth = frame.width
                    videoHeight = frame.height
                }
            }
        }
    }

    DisposableEffect(client) {
        client.setVideoListener(
            onFrame = { frame ->
                if (isJpegVideoFrame(frame.flags, frame.data)) {
                    jpegFrameChannel.trySend(frame)
                } else {
                    isMirrorMode = false
                    snapshotBitmap = null
                    decoder.enqueueFrame(frame)
                }
            },
            onStatus = { status ->
                if (status.width > 0 && status.height > 0) {
                    videoWidth = status.width
                    videoHeight = status.height
                }
                if (!status.message.isNullOrBlank()) {
                    streamHintMessage = status.message
                }
            },
        )
        onSendInput(ControlMessage.StreamControl(requestKeyframe = true))
        onDispose {
            client.clearVideoListener()
            jpegFrameChannel.close()
            decoder.stop()
        }
    }

    LaunchedEffect(connectionState, hasRenderedH264, snapshotBitmap) {
        if (connectionState is ConnectionState.Connected && !hasRenderedH264 && snapshotBitmap == null) {
            delay(1_800L)
            if (!hasRenderedH264 && snapshotBitmap == null) {
                onSendInput(
                    ControlMessage.StreamControl(
                        requestKeyframe = true,
                        preferFastUiMirror = false,
                    ),
                )
            }
        }
    }

    val remoteAspectRatio = remember(videoWidth, videoHeight) {
        if (videoHeight > 0) (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.35f, 2.5f)
        else 9f / 16f
    }

    val isDesktopPeer = (connectionState as? ConnectionState.Connected)?.metrics?.peerPlatform == DevicePlatform.DESKTOP
    var surfaceSize by remember { mutableStateOf(IntSize(1, 1)) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF05080D))
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                if (native.keyCode == AndroidKeyEvent.KEYCODE_BACK) {
                    return@onPreviewKeyEvent false
                }
                if (isDesktopPeer) {
                    // Wifi_linkPC triggers a full OS key press on every input_key and maps unknown keys to SPACE.
                    // Only forward special navigation/control keys once on KeyDown, and forward printable chars as InputText.
                    if (keyEvent.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent true
                    }
                    if (native.keyCode in DESKTOP_SPECIAL_KEYCODES) {
                        onSendInput(
                            ControlMessage.InputKey(
                                keyCode = native.keyCode,
                                metaState = native.metaState,
                                action = KeyEventAction.CLICK,
                            ),
                        )
                    } else if (native.unicodeChar != 0) {
                        val ch = native.unicodeChar.toChar().toString()
                        if (ch.isNotEmpty()) {
                            onSendInput(ControlMessage.InputText(ch))
                        }
                    }
                    true
                } else {
                    val action = when (keyEvent.type) {
                        KeyEventType.KeyDown -> KeyEventAction.DOWN
                        KeyEventType.KeyUp -> KeyEventAction.UP
                        else -> KeyEventAction.CLICK
                    }
                    onSendInput(
                        ControlMessage.InputKey(
                            keyCode = native.keyCode,
                            metaState = native.metaState,
                            action = action,
                        ),
                    )
                    if (keyEvent.type == KeyEventType.KeyDown && native.unicodeChar != 0) {
                        val ch = native.unicodeChar.toChar().toString()
                        if (ch.isNotBlank() || ch == " ") {
                            onSendInput(ControlMessage.InputText(ch))
                        }
                    }
                    true
                }
            },
    ) {
        val rootWidthPx = with(density) { maxWidth.toPx() }
        val rootHeightPx = with(density) { maxHeight.toPx() }
        val containerAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 1f
        val orbSizePx = with(density) { 42.dp.toPx() }

        LaunchedEffect(rootWidthPx, rootHeightPx) {
            if (!orbInitialized && rootWidthPx > 0f && rootHeightPx > 0f) {
                orbOffsetX = (rootWidthPx / 2f) - orbSizePx - with(density) { 14.dp.toPx() }
                orbOffsetY = -with(density) { 80.dp.toPx() }
                orbInitialized = true
            }
        }

        // Remote Display Canvas preserving aspect ratio inside safe system-bar bounds (or edge-to-edge fullscreen when enabled)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (fullscreenMode) Modifier else Modifier.statusBarsPadding().navigationBarsPadding(),
                ),
            contentAlignment = Alignment.Center,
        ) {
            val canvasModifier = if (containerAspect > remoteAspectRatio) {
                Modifier
                    .fillMaxSize()
                    .aspectRatio(remoteAspectRatio, matchHeightConstraintsFirst = true)
            } else {
                Modifier
                    .fillMaxSize()
                    .aspectRatio(remoteAspectRatio, matchHeightConstraintsFirst = false)
            }

            Box(
                modifier = canvasModifier
                    .onSizeChanged { surfaceSize = it }
                    // Hardware mouse / DeX pointer hover, wheel scroll, and right-click
                    .pointerInput(surfaceSize, isViewOnly) {
                        if (isViewOnly) return@pointerInput
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: continue
                                if (change.type == PointerType.Mouse) {
                                    val nx = (change.position.x / surfaceSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val ny = (change.position.y / surfaceSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    cursorNormX = nx
                                    cursorNormY = ny
                                    when (event.type) {
                                        PointerEventType.Move -> {
                                            val mask = if (event.buttons.isSecondaryPressed) 2 else if (change.pressed) 1 else 0
                                            onSendInput(ControlMessage.InputMove(nx, ny, mask))
                                        }
                                        PointerEventType.Press -> {
                                            val btn = if (event.buttons.isSecondaryPressed) 2 else 1
                                            onSendInput(ControlMessage.InputTap(nx, ny, button = btn))
                                        }
                                        PointerEventType.Scroll -> {
                                            val delta = change.scrollDelta
                                            onSendInput(
                                                ControlMessage.InputScroll(
                                                    xNorm = nx,
                                                    yNorm = ny,
                                                    deltaXNorm = -delta.x * 0.08f,
                                                    deltaYNorm = -delta.y * 0.08f,
                                                )
                                            )
                                        }
                                        else -> {}
                                    }
                                }
                            }
                        }
                    }
                    // Unified ultra-low-latency live touch + trackpad + desktop OS pointer processor
                    .pointerInput(touchMode, surfaceSize, isViewOnly, isDesktopPeer) {
                        if (isViewOnly) return@pointerInput
                        val w = surfaceSize.width.coerceAtLeast(1).toFloat()
                        val h = surfaceSize.height.coerceAtLeast(1).toFloat()
                        val touchSlopPx = viewConfiguration.touchSlop

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (down.type == PointerType.Mouse) return@awaitEachGesture

                            val downNormX = (down.position.x / w).coerceIn(0f, 1f)
                            val downNormY = (down.position.y / h).coerceIn(0f, 1f)
                            val downTimeMs = System.currentTimeMillis()
                            var lastMoveSentMs = 0L
                            var lastSentX = down.position.x
                            var lastSentY = down.position.y
                            var totalMovePx = 0f
                            var trackpadDragging = false
                            var desktopDragStarted = false
                            var twoFingerLastCentroid: Offset? = null
                            var lastTwoFingerScrollMs = 0L
                            var maxPointerCount = 1
                            var twoFingerScrolled = false

                            if (touchMode == TouchControlMode.DIRECT_TOUCH) {
                                liveTouchNormX = downNormX
                                liveTouchNormY = downNormY
                                liveTouchActive = true
                                if (isDesktopPeer) {
                                    cursorNormX = downNormX
                                    cursorNormY = downNormY
                                    onSendInput(ControlMessage.InputMove(downNormX, downNormY, buttonsMask = 0))
                                } else {
                                    onSendInput(
                                        ControlMessage.InputTouch(
                                            action = TouchPointerAction.DOWN,
                                            xNorm = downNormX,
                                            yNorm = downNormY,
                                            pointerId = 0,
                                            eventTimeMs = down.uptimeMillis,
                                        ),
                                    )
                                }
                            }

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressedChanges = event.changes.filter { it.pressed }
                                    if (pressedChanges.size > maxPointerCount) {
                                        maxPointerCount = pressedChanges.size
                                    }
                                    if (pressedChanges.isEmpty()) {
                                        val finalChange = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                        val upNx = ((finalChange?.position?.x ?: lastSentX) / w).coerceIn(0f, 1f)
                                        val upNy = ((finalChange?.position?.y ?: lastSentY) / h).coerceIn(0f, 1f)
                                        val elapsed = System.currentTimeMillis() - downTimeMs
                                        if (touchMode == TouchControlMode.DIRECT_TOUCH) {
                                            liveTouchActive = false
                                            if (isDesktopPeer) {
                                                cursorNormX = upNx
                                                cursorNormY = upNy
                                                when {
                                                    desktopDragStarted -> {
                                                        onSendInput(ControlMessage.InputMove(upNx, upNy, buttonsMask = 0))
                                                    }
                                                    maxPointerCount >= 2 && !twoFingerScrolled && elapsed < 400L -> {
                                                        onSendInput(
                                                            ControlMessage.InputTap(
                                                                xNorm = downNormX,
                                                                yNorm = downNormY,
                                                                button = 2,
                                                                longPress = true,
                                                            ),
                                                        )
                                                    }
                                                    totalMovePx < touchSlopPx -> {
                                                        val isLong = elapsed >= 450L
                                                        onSendInput(
                                                            ControlMessage.InputTap(
                                                                xNorm = upNx,
                                                                yNorm = upNy,
                                                                button = if (isLong) 2 else 1,
                                                                longPress = isLong,
                                                            ),
                                                        )
                                                    }
                                                    else -> {
                                                        onSendInput(ControlMessage.InputMove(upNx, upNy, buttonsMask = 0))
                                                    }
                                                }
                                            } else {
                                                onSendInput(
                                                    ControlMessage.InputTouch(
                                                        action = TouchPointerAction.UP,
                                                        xNorm = upNx,
                                                        yNorm = upNy,
                                                        pointerId = 0,
                                                        eventTimeMs = finalChange?.uptimeMillis ?: System.currentTimeMillis(),
                                                    ),
                                                )
                                            }
                                        } else {
                                            if (trackpadDragging) {
                                                if (isDesktopPeer) {
                                                    onSendInput(ControlMessage.InputMove(cursorNormX, cursorNormY, buttonsMask = 0))
                                                } else {
                                                    onSendInput(
                                                        ControlMessage.InputTouch(
                                                            action = TouchPointerAction.UP,
                                                            xNorm = cursorNormX,
                                                            yNorm = cursorNormY,
                                                            pointerId = 0,
                                                        ),
                                                    )
                                                }
                                            } else if (isDesktopPeer && maxPointerCount >= 2 && !twoFingerScrolled && elapsed < 400L) {
                                                onSendInput(
                                                    ControlMessage.InputTap(
                                                        xNorm = cursorNormX,
                                                        yNorm = cursorNormY,
                                                        button = 2,
                                                        longPress = true,
                                                    ),
                                                )
                                            } else if (totalMovePx < touchSlopPx) {
                                                val isLong = elapsed >= 450L
                                                onSendInput(
                                                    ControlMessage.InputTap(
                                                        xNorm = cursorNormX,
                                                        yNorm = cursorNormY,
                                                        button = if (isLong && isDesktopPeer) 2 else 1,
                                                        longPress = isLong,
                                                    ),
                                                )
                                            }
                                        }
                                        break
                                    }

                                    // Two-finger gesture -> smooth scroll on target (or 2-finger tap for desktop right click)
                                    if (pressedChanges.size >= 2) {
                                        val c0 = pressedChanges[0].position
                                        val c1 = pressedChanges[1].position
                                        val centroid = Offset((c0.x + c1.x) / 2f, (c0.y + c1.y) / 2f)
                                        val prev = twoFingerLastCentroid
                                        val now = System.currentTimeMillis()
                                        if (prev != null && (now - lastTwoFingerScrollMs) >= 40L) {
                                            val dxNorm = (centroid.x - prev.x) / w
                                            val dyNorm = (centroid.y - prev.y) / h
                                            if (hypot(dxNorm.toDouble(), dyNorm.toDouble()) > 0.015) {
                                                twoFingerScrolled = true
                                                onSendInput(
                                                    ControlMessage.InputScroll(
                                                        xNorm = (centroid.x / w).coerceIn(0.1f, 0.9f),
                                                        yNorm = (centroid.y / h).coerceIn(0.1f, 0.9f),
                                                        deltaXNorm = dxNorm.coerceIn(-0.6f, 0.6f),
                                                        deltaYNorm = dyNorm.coerceIn(-0.6f, 0.6f),
                                                    ),
                                                )
                                                twoFingerLastCentroid = centroid
                                                lastTwoFingerScrollMs = now
                                            }
                                        } else if (prev == null) {
                                            twoFingerLastCentroid = centroid
                                        }
                                        pressedChanges.forEach { it.consume() }
                                        continue
                                    } else {
                                        twoFingerLastCentroid = null
                                    }

                                    val primary = pressedChanges.firstOrNull { it.id == down.id } ?: pressedChanges.first()
                                    val deltaX = primary.position.x - primary.previousPosition.x
                                    val deltaY = primary.position.y - primary.previousPosition.y
                                    val stepDist = hypot(deltaX.toDouble(), deltaY.toDouble()).toFloat()
                                    totalMovePx += stepDist

                                    if (touchMode == TouchControlMode.DIRECT_TOUCH) {
                                        val nx = (primary.position.x / w).coerceIn(0f, 1f)
                                        val ny = (primary.position.y / h).coerceIn(0f, 1f)
                                        liveTouchNormX = nx
                                        liveTouchNormY = ny
                                        val now = System.currentTimeMillis()
                                        if (isDesktopPeer && !desktopDragStarted && totalMovePx >= touchSlopPx && (now - downTimeMs) >= 240L) {
                                            desktopDragStarted = true
                                            onSendInput(ControlMessage.InputMove(nx, ny, buttonsMask = 1))
                                        }
                                        val movedSinceSent = hypot(
                                            (primary.position.x - lastSentX).toDouble(),
                                            (primary.position.y - lastSentY).toDouble(),
                                        )
                                        if (movedSinceSent >= 2.0 && (now - lastMoveSentMs >= 14L || movedSinceSent >= 8.0)) {
                                            lastSentX = primary.position.x
                                            lastSentY = primary.position.y
                                            lastMoveSentMs = now
                                            if (isDesktopPeer) {
                                                cursorNormX = nx
                                                cursorNormY = ny
                                                onSendInput(
                                                    ControlMessage.InputMove(
                                                        xNorm = nx,
                                                        yNorm = ny,
                                                        buttonsMask = if (desktopDragStarted) 1 else 0,
                                                    ),
                                                )
                                            } else {
                                                onSendInput(
                                                    ControlMessage.InputTouch(
                                                        action = TouchPointerAction.MOVE,
                                                        xNorm = nx,
                                                        yNorm = ny,
                                                        pointerId = 0,
                                                        eventTimeMs = primary.uptimeMillis,
                                                    ),
                                                )
                                            }
                                        }
                                        primary.consume()
                                    } else {
                                        // Trackpad mode: move cursor, or drag if user held briefly first
                                        if (!trackpadDragging &&
                                            totalMovePx >= touchSlopPx &&
                                            (System.currentTimeMillis() - downTimeMs) >= 260L
                                        ) {
                                            trackpadDragging = true
                                            if (isDesktopPeer) {
                                                onSendInput(ControlMessage.InputMove(cursorNormX, cursorNormY, buttonsMask = 1))
                                            } else {
                                                onSendInput(
                                                    ControlMessage.InputTouch(
                                                        action = TouchPointerAction.DOWN,
                                                        xNorm = cursorNormX,
                                                        yNorm = cursorNormY,
                                                        pointerId = 0,
                                                    ),
                                                )
                                            }
                                        }
                                        if (stepDist > 0.5f) {
                                            val sens = cursorSensitivity.coerceIn(0.4f, 3.0f)
                                            cursorNormX = (cursorNormX + (deltaX / w) * 1.45f * sens).coerceIn(0f, 1f)
                                            cursorNormY = (cursorNormY + (deltaY / h) * 1.45f * sens).coerceIn(0f, 1f)
                                            val now = System.currentTimeMillis()
                                            if (now - lastMoveSentMs >= 14L) {
                                                lastMoveSentMs = now
                                                if (trackpadDragging && !isDesktopPeer) {
                                                    onSendInput(
                                                        ControlMessage.InputTouch(
                                                            action = TouchPointerAction.MOVE,
                                                            xNorm = cursorNormX,
                                                            yNorm = cursorNormY,
                                                            pointerId = 0,
                                                        ),
                                                    )
                                                } else {
                                                    onSendInput(
                                                        ControlMessage.InputMove(
                                                            xNorm = cursorNormX,
                                                            yNorm = cursorNormY,
                                                            buttonsMask = if (trackpadDragging) 1 else 0,
                                                        ),
                                                    )
                                                }
                                            }
                                        }
                                        primary.consume()
                                    }
                                }
                            } catch (t: Throwable) {
                                if (touchMode == TouchControlMode.DIRECT_TOUCH && liveTouchActive) {
                                    liveTouchActive = false
                                    if (isDesktopPeer) {
                                        if (desktopDragStarted) {
                                            onSendInput(ControlMessage.InputMove(liveTouchNormX, liveTouchNormY, buttonsMask = 0))
                                        }
                                    } else {
                                        onSendInput(
                                            ControlMessage.InputTouch(
                                                action = TouchPointerAction.CANCEL,
                                                xNorm = liveTouchNormX,
                                                yNorm = liveTouchNormY,
                                                pointerId = 0,
                                            ),
                                        )
                                    }
                                }
                                throw t
                            }
                        }
                    },
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        SurfaceView(ctx).apply {
                            holder.addCallback(
                                object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(holder: SurfaceHolder) {
                                        decoder.attachSurface(holder.surface)
                                    }

                                    override fun surfaceChanged(
                                        holder: SurfaceHolder,
                                        format: Int,
                                        width: Int,
                                        height: Int,
                                    ) {
                                        decoder.attachSurface(holder.surface)
                                    }

                                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                                        decoder.detachSurface()
                                    }
                                },
                            )
                        }
                    },
                    update = { surfaceView ->
                        surfaceView.visibility = if (isCameraModeActive || isMirrorMode || (remoteWebRtcVideoTrack != null && hasRenderedWebRtcFrame)) View.GONE else View.VISIBLE
                    },
                )

                val currentWebRtcTrack = remoteWebRtcVideoTrack
                if (currentWebRtcTrack != null && eglBaseContext != null) {
                    var rendererView by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
                    DisposableEffect(currentWebRtcTrack, rendererView) {
                        val renderer = rendererView
                        if (renderer != null) {
                            runCatching { currentWebRtcTrack.addSink(renderer) }
                        }
                        onDispose {
                            if (renderer != null) {
                                runCatching { currentWebRtcTrack.removeSink(renderer) }
                            }
                        }
                    }
                    DisposableEffect(eglBaseContext) {
                        onDispose {
                            runCatching { rendererView?.release() }
                            rendererView = null
                        }
                    }
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("webrtc_video_renderer"),
                        factory = { ctx ->
                            SurfaceViewRenderer(ctx).apply {
                                init(
                                    eglBaseContext,
                                    object : RendererCommon.RendererEvents {
                                        override fun onFirstFrameRendered() {
                                            post { hasRenderedWebRtcFrame = true }
                                        }

                                        override fun onFrameResolutionChanged(
                                            frameWidth: Int,
                                            frameHeight: Int,
                                            rotation: Int,
                                        ) {
                                            val rotated = (rotation % 180) != 0
                                            val resolvedW = if (rotated) frameHeight else frameWidth
                                            val resolvedH = if (rotated) frameWidth else frameHeight
                                            if (resolvedW > 0 && resolvedH > 0) {
                                                post {
                                                    videoWidth = resolvedW
                                                    videoHeight = resolvedH
                                                }
                                            }
                                        }
                                    },
                                )
                                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                                setEnableHardwareScaler(true)
                                rendererView = this
                            }
                        },
                        update = { renderer ->
                            renderer.visibility = if (isCameraModeActive) View.GONE else View.VISIBLE
                        },
                    )
                }

                val currentSnapshot = snapshotBitmap
                if (currentSnapshot != null && (isCameraModeActive || (isMirrorMode && (currentWebRtcTrack == null || !hasRenderedWebRtcFrame)))) {
                    Image(
                        bitmap = currentSnapshot,
                        contentDescription = if (isCameraModeActive) "Remote live camera feed" else "Remote device screen",
                        contentScale = if (isCameraModeActive) ContentScale.Fit else ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("remote_snapshot_frame"),
                    )
                }

                // Instant visual feedback reticle for Direct Touch & Trackpad Cursor
                if (liveTouchActive && touchMode == TouchControlMode.DIRECT_TOUCH) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = liveTouchNormX * size.width
                        val cy = liveTouchNormY * size.height
                        drawCircle(
                            color = Color(0x6622D3EE),
                            radius = 18.dp.toPx(),
                            center = Offset(cx, cy),
                        )
                        drawCircle(
                            color = Color(0xFF22D3EE),
                            radius = 18.dp.toPx(),
                            center = Offset(cx, cy),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                } else if (touchMode == TouchControlMode.TRACKPAD_CURSOR) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = cursorNormX * size.width
                        val cy = cursorNormY * size.height
                        drawCircle(
                            color = Color(0xFF22D3EE),
                            radius = 13.dp.toPx(),
                            center = Offset(cx, cy),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 3.5.dp.toPx(),
                            center = Offset(cx, cy),
                        )
                    }
                }
            }
        }

        // Minimal, auto-transparent, non-blocking top status pill (hidden completely when controlsHidden = true)
        if (!controlsHidden) {
            val topStatusText = when (connectionState) {
                is ConnectionState.Connected -> {
                    val m = connectionState.metrics
                    val transportTag = if (hybridDiagnostics.activeTransport == ActiveTransportKind.ONLINE_WEBRTC) {
                        "WebRTC (${hybridDiagnostics.iceState})"
                    } else {
                        "LAN"
                    }
                    val rttVal = if (hybridDiagnostics.latencyMs > 0) hybridDiagnostics.latencyMs else m.rttMs
                    val camTag = if (isCameraModeActive) {
                        if (remoteCameraStatus.useFrontCamera) " · Front Cam" else " · Back Cam"
                    } else {
                        ""
                    }
                    "${m.peerName} · $transportTag · ${rttVal}ms · ${m.fps}fps$camTag"
                }
                is ConnectionState.Reconnecting -> "Reconnecting #${connectionState.attempt}…"
                else -> "Connecting…"
            }
            val topColor = when (connectionState) {
                is ConnectionState.Connected -> statusColors.healthy
                is ConnectionState.Reconnecting -> statusColors.warning
                else -> Color(0xFF22D3EE)
            }
            Surface(
                onClick = {
                    touchHud()
                    showSessionDetails = !showSessionDetails
                },
                shape = CircleShape,
                color = Color(0xCC090F17),
                border = BorderStroke(0.75.dp, Color(0xFF233245)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(top = 4.dp, start = 8.dp)
                    .graphicsLayer { alpha = hudAlpha }
                    .testTag("viewer_top_mini_status"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = topColor,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = topStatusText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = Color(0xFFE2E8F0),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (remoteAudioState.isListening || remoteAudioState.isRecording) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = "Audio active",
                            tint = if (remoteAudioState.isRecording) Color(0xFFFB7185) else Color(0xFF22D3EE),
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
        }

        // Helpful AirDroid screen-wait/wake overlay only when no video frame, WebRTC track, or snapshot has rendered yet
        if (connectionState is ConnectionState.Connected &&
            snapshotBitmap == null &&
            ((!hasRenderedH264 && remoteWebRtcVideoTrack == null) || isCameraModeActive)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xCC0C131C),
                border = BorderStroke(1.dp, Color(0xFF223143)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        color = Color(0xFF22D3EE),
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = if (isCameraModeActive) {
                            remoteCameraStatus.message ?: "Starting remote camera stream…"
                        } else {
                            streamHintMessage ?: "Waiting for live display frames…"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFE2E8F0),
                    )
                    if (!isViewOnly) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onSendInput(ControlMessage.InputSystemAction(SystemActionType.WAKE_SCREEN))
                                    onSendInput(ControlMessage.StreamControl(requestKeyframe = true))
                                },
                            ) {
                                Icon(Icons.Filled.WbSunny, null, Modifier.size(14.dp), tint = Color(0xFFFACC15))
                                Spacer(Modifier.width(4.dp))
                                Text("Wake Screen", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = {
                                    fastUiMirrorEnabled = false
                                    onSendInput(
                                        ControlMessage.StreamControl(
                                            requestKeyframe = true,
                                            preferFastUiMirror = false,
                                        )
                                    )
                                },
                            ) {
                                Text("Live Mirror", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        // Reconnecting / Error Center Overlay
        if (connectionState is ConnectionState.Reconnecting || connectionState is ConnectionState.Error) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xE6131C26),
                border = BorderStroke(1.dp, statusColors.warning),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (connectionState is ConnectionState.Reconnecting) {
                        CircularProgressIndicator(color = statusColors.warning, modifier = Modifier.size(26.dp))
                        Text(
                            text = "Wi-Fi Interrupted — Reconnecting (Attempt ${connectionState.attempt})",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                        )
                        Text(
                            text = connectionState.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8),
                        )
                    } else if (connectionState is ConnectionState.Error) {
                        Text(
                            text = "Session Disconnected",
                            style = MaterialTheme.typography.titleSmall,
                            color = statusColors.danger,
                        )
                        Text(
                            text = connectionState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onReconnectNow) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reconnect Now")
                        }
                        if (hybridDiagnostics.activeTransport == ActiveTransportKind.ONLINE_WEBRTC ||
                            hybridDiagnostics.iceState != "IDLE"
                        ) {
                            OutlinedButton(
                                onClick = onRestartIce,
                                modifier = Modifier.testTag("viewer_restart_ice_button"),
                            ) {
                                Text("Restart ICE")
                            }
                        }
                    }
                }
            }
        }

        // Hideable, Movable, Auto-Transparent Floating AirDroid Controls
        if (controlsHidden) {
            val maxOrbX = ((rootWidthPx - orbSizePx) / 2f).coerceAtLeast(0f)
            val minOrbY = -(rootHeightPx - orbSizePx - with(density) { 48.dp.toPx() }).coerceAtLeast(0f)
            Surface(
                onClick = {
                    touchHud()
                    controlsHidden = false
                },
                shape = CircleShape,
                color = Color(0xCC0D1622),
                border = BorderStroke(1.2.dp, Color(0xFF22D3EE)),
                tonalElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp)
                    .offset { IntOffset(orbOffsetX.roundToInt(), orbOffsetY.roundToInt()) }
                    .size(42.dp)
                    .graphicsLayer { alpha = hudAlpha }
                    .pointerInput(rootWidthPx, rootHeightPx) {
                        detectDragGestures(
                            onDragStart = { touchHud() },
                            onDrag = { change, drag ->
                                change.consume()
                                touchHud()
                                orbOffsetX = (orbOffsetX + drag.x).coerceIn(-maxOrbX, maxOrbX)
                                orbOffsetY = (orbOffsetY + drag.y).coerceIn(minOrbY, 0f)
                            },
                        )
                    }
                    .testTag("viewer_show_controls_orb"),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "Show remote control toolbar",
                        tint = Color(0xFF22D3EE),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        } else {
            val maxDockX = ((rootWidthPx - dockSize.width.toFloat()) / 2f).coerceAtLeast(0f)
            val minDockY = -(rootHeightPx - dockSize.height.toFloat() - with(density) { 44.dp.toPx() }).coerceAtLeast(0f)

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = 8.dp, start = 8.dp, end = 8.dp)
                    .offset { IntOffset(dockOffsetX.roundToInt(), dockOffsetY.roundToInt()) }
                    .onSizeChanged { dockSize = it },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Expandable Session Details (Active App + Live Audio controls) — only shown when tapped, never blocks top!
                AnimatedVisibility(visible = showSessionDetails) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xEB0D1520),
                        border = BorderStroke(1.dp, Color(0xFF26384B)),
                        modifier = Modifier.widthIn(max = 360.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (activeRemoteApp != null) {
                                val decodedIcon = remember(activeRemoteApp.appIconBase64) {
                                    activeRemoteApp.appIconBase64?.let { encoded ->
                                        runCatching {
                                            val bytes = Base64.decode(encoded, Base64.DEFAULT)
                                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                        }.getOrNull()
                                    }
                                }
                                val supportColor = when (activeRemoteApp.controlSupport) {
                                    AppControlSupport.SUPPORTED_FULL_CONTROL,
                                    AppControlSupport.SUPPORTED_NATIVE_DESKTOP -> statusColors.healthy
                                    AppControlSupport.DETECTED_PROTECTED -> statusColors.warning
                                    AppControlSupport.DETECTED_UNSUPPORTED -> Color(0xFF94A3B8)
                                }
                                Row(
                                    modifier = Modifier.testTag("viewer_active_app_hud"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (decodedIcon != null) {
                                        Image(
                                            bitmap = decodedIcon,
                                            contentDescription = "${activeRemoteApp.appName} icon",
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(RoundedCornerShape(5.dp)),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.Apps,
                                            contentDescription = null,
                                            tint = Color(0xFF22D3EE),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activeRemoteApp.appName,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = activeRemoteApp.packageName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = Color(0xFF94A3B8),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    StatusBadge(
                                        text = activeRemoteApp.controlSupport.label,
                                        textColor = supportColor,
                                        containerColor = Color(0xFF131C26),
                                        icon = if (activeRemoteApp.canInjectInput) null else Icons.Filled.Shield,
                                    )
                                }
                            }

                            val animatedLevel by animateFloatAsState(
                                targetValue = remoteAudioState.liveLevel.coerceIn(0f, 1f),
                                label = "viewer_audio_level",
                            )
                            Column(
                                modifier = Modifier.testTag("viewer_audio_hud"),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.GraphicEq,
                                        contentDescription = null,
                                        tint = if (remoteAudioState.isRecording) Color(0xFFFB7185) else Color(0xFF22D3EE),
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = when {
                                            remoteAudioState.isRecording -> {
                                                val secs = (remoteAudioState.recordingDurationMs / 1000L)
                                                String.format(Locale.US, "REC %02d:%02d", secs / 60, secs % 60)
                                            }
                                            remoteAudioState.isListening -> "Live Audio (${remoteAudioState.source.label})"
                                            else -> remoteAudioState.statusMessage ?: "Audio Standby"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    FilterChip(
                                        selected = remoteAudioState.source == AudioSourceMode.DEVICE_PLAYBACK,
                                        onClick = {
                                            touchHud()
                                            val next = if (remoteAudioState.source == AudioSourceMode.DEVICE_PLAYBACK) {
                                                AudioSourceMode.MICROPHONE
                                            } else {
                                                AudioSourceMode.DEVICE_PLAYBACK
                                            }
                                            onSelectAudioSource(next)
                                        },
                                        label = {
                                            Text(
                                                text = if (remoteAudioState.source == AudioSourceMode.DEVICE_PLAYBACK) "Device" else "Mic",
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        },
                                    )
                                    IconButton(
                                        onClick = {
                                            touchHud()
                                            onToggleAudioMute()
                                        },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (remoteAudioState.isControllerMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = if (remoteAudioState.isControllerMuted) "Unmute speaker" else "Mute speaker",
                                            tint = if (remoteAudioState.isControllerMuted) statusColors.warning else Color(0xFF22D3EE),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                if (remoteAudioState.isListening || remoteAudioState.isRecording) {
                                    LinearProgressIndicator(
                                        progress = { animatedLevel },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = if (remoteAudioState.isRecording) Color(0xFFFB7185) else Color(0xFF22D3EE),
                                    )
                                }
                            }

                            // Desktop Monitor Selector + Adaptive FPS Controls
                            if (isDesktopPeer) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.testTag("viewer_desktop_stream_controls"),
                                ) {
                                    if (monitors.size > 1) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        ) {
                                            monitors.forEach { mon ->
                                                FilterChip(
                                                    selected = mon.index == selectedMonitorIndex,
                                                    onClick = {
                                                        touchHud()
                                                        onSelectMonitor(mon.index)
                                                    },
                                                    leadingIcon = {
                                                        Icon(Icons.Filled.Monitor, null, modifier = Modifier.size(14.dp))
                                                    },
                                                    label = {
                                                        Text(
                                                            "${mon.name} (${mon.width}x${mon.height})",
                                                            style = MaterialTheme.typography.labelSmall,
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("monitor_chip_${mon.index}"),
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "FPS:",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF9CA3AF),
                                        )
                                        listOf(15, 30, 60).forEach { fpsOpt ->
                                            FilterChip(
                                                selected = currentFpsSetting == fpsOpt,
                                                onClick = {
                                                    touchHud()
                                                    currentFpsSetting = fpsOpt
                                                    onSetTargetFps(fpsOpt)
                                                    onSendInput(
                                                        ControlMessage.StreamControl(
                                                            requestKeyframe = true,
                                                            targetFps = fpsOpt,
                                                            requestHighFpsCapture = fpsOpt >= 45,
                                                        ),
                                                    )
                                                },
                                                label = { Text("$fpsOpt", style = MaterialTheme.typography.labelSmall) },
                                                modifier = Modifier.testTag("viewer_fps_chip_$fpsOpt"),
                                            )
                                        }
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    ) {
                                        Text(
                                            text = "Quality:",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF9CA3AF),
                                        )
                                        listOf(
                                            StreamQualityPreset.AUTO_ADAPTIVE to "Auto",
                                            StreamQualityPreset.LOW_LATENCY_720P to "720p",
                                            StreamQualityPreset.CRISP_1080P to "1080p",
                                        ).forEach { (preset, label) ->
                                            FilterChip(
                                                selected = currentQualityPreset == preset,
                                                onClick = {
                                                    touchHud()
                                                    currentQualityPreset = preset
                                                    onSendInput(
                                                        ControlMessage.StreamControl(
                                                            maxWidth = preset.maxWidth,
                                                            maxHeight = preset.maxHeight,
                                                            targetBitrateBps = preset.initialBitrateBps,
                                                            targetFps = currentFpsSetting,
                                                            requestKeyframe = true,
                                                        ),
                                                    )
                                                },
                                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                                modifier = Modifier.testTag("viewer_quality_chip_${preset.name}"),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Keyboard Input & Extra Quick Shortcuts Drawer
                AnimatedVisibility(visible = showKeyboardBar) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xEB111A24),
                        border = BorderStroke(1.dp, statusColors.hairlineBorder),
                        modifier = Modifier.widthIn(max = 380.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OutlinedTextField(
                                    value = textDraft,
                                    onValueChange = { textDraft = it },
                                    placeholder = { Text("Type text to send…", style = MaterialTheme.typography.bodySmall) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(
                                        onSend = {
                                            if (textDraft.isNotEmpty()) {
                                                onSendInput(ControlMessage.InputText(textDraft))
                                                textDraft = ""
                                            }
                                        },
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("virtual_keyboard_input"),
                                )
                                IconButton(
                                    onClick = {
                                        touchHud()
                                        if (textDraft.isNotEmpty()) {
                                            onSendInput(ControlMessage.InputText(textDraft))
                                            textDraft = ""
                                        }
                                    },
                                    modifier = Modifier.testTag("virtual_keyboard_send"),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send text",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                AssistChip(
                                    onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.NOTIFICATIONS)) },
                                    label = { Text("Shade", style = MaterialTheme.typography.labelSmall) },
                                    leadingIcon = { Icon(Icons.Filled.Notifications, null, Modifier.size(14.dp)) },
                                )
                                AssistChip(
                                    onClick = {
                                        onSendInput(
                                            ControlMessage.InputScroll(
                                                xNorm = 0.5f,
                                                yNorm = 0.5f,
                                                deltaXNorm = 0f,
                                                deltaYNorm = 0.55f,
                                            )
                                        )
                                    },
                                    label = { Text("Scroll Up", style = MaterialTheme.typography.labelSmall) },
                                    leadingIcon = { Icon(Icons.Filled.ArrowUpward, null, Modifier.size(14.dp)) },
                                    modifier = Modifier.testTag("scroll_up_chip"),
                                )
                                AssistChip(
                                    onClick = {
                                        onSendInput(
                                            ControlMessage.InputScroll(
                                                xNorm = 0.5f,
                                                yNorm = 0.5f,
                                                deltaXNorm = 0f,
                                                deltaYNorm = -0.55f,
                                            )
                                        )
                                    },
                                    label = { Text("Scroll Down", style = MaterialTheme.typography.labelSmall) },
                                    leadingIcon = { Icon(Icons.Filled.ArrowDownward, null, Modifier.size(14.dp)) },
                                    modifier = Modifier.testTag("scroll_down_chip"),
                                )
                                AssistChip(
                                    onClick = { onSendInput(ControlMessage.InputKey(keyCode = AndroidKeyEvent.KEYCODE_ENTER, metaState = activeMetaMask())) },
                                    label = { Text("Enter", style = MaterialTheme.typography.labelSmall) },
                                )
                                AssistChip(
                                    onClick = { onSendInput(ControlMessage.InputKey(keyCode = AndroidKeyEvent.KEYCODE_DEL, metaState = activeMetaMask())) },
                                    label = { Text("Backspace", style = MaterialTheme.typography.labelSmall) },
                                )
                                AssistChip(
                                    onClick = { onSendInput(ControlMessage.InputKey(keyCode = AndroidKeyEvent.KEYCODE_ESCAPE, metaState = activeMetaMask())) },
                                    label = { Text("Esc", style = MaterialTheme.typography.labelSmall) },
                                )
                                if (isDesktopPeer) {
                                    AssistChip(
                                        onClick = {
                                            val meta = activeMetaMask()
                                            onSendInput(ControlMessage.InputKey(keyCode = AndroidKeyEvent.KEYCODE_TAB, metaState = meta))
                                        },
                                        label = { Text("Tab", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("desktop_tab_chip"),
                                    )
                                    AssistChip(
                                        onClick = {
                                            onSendInput(
                                                ControlMessage.InputTap(
                                                    xNorm = cursorNormX,
                                                    yNorm = cursorNormY,
                                                    button = 2,
                                                    longPress = true,
                                                ),
                                            )
                                        },
                                        label = { Text("Right Click", style = MaterialTheme.typography.labelSmall) },
                                        leadingIcon = { Icon(Icons.Filled.Mouse, null, Modifier.size(14.dp)) },
                                        modifier = Modifier.testTag("desktop_right_click_chip"),
                                    )
                                    AssistChip(
                                        onClick = {
                                            onSendInput(
                                                ControlMessage.InputTap(
                                                    xNorm = cursorNormX,
                                                    yNorm = cursorNormY,
                                                    button = 1,
                                                    clickCount = 2,
                                                ),
                                            )
                                        },
                                        label = { Text("Double Click", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("desktop_double_click_chip"),
                                    )
                                    FilterChip(
                                        selected = ctrlSticky,
                                        onClick = { ctrlSticky = !ctrlSticky },
                                        label = { Text("Ctrl", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("desktop_mod_ctrl"),
                                    )
                                    FilterChip(
                                        selected = altSticky,
                                        onClick = { altSticky = !altSticky },
                                        label = { Text("Alt", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("desktop_mod_alt"),
                                    )
                                    FilterChip(
                                        selected = shiftSticky,
                                        onClick = { shiftSticky = !shiftSticky },
                                        label = { Text("Shift", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("desktop_mod_shift"),
                                    )
                                    FilterChip(
                                        selected = superSticky,
                                        onClick = { superSticky = !superSticky },
                                        label = { Text("Super", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("desktop_mod_super"),
                                    )
                                    AssistChip(
                                        onClick = {
                                            onSendInput(
                                                ControlMessage.InputKey(
                                                    keyCode = AndroidKeyEvent.KEYCODE_C,
                                                    metaState = AndroidKeyEvent.META_CTRL_ON,
                                                    action = KeyEventAction.CLICK,
                                                ),
                                            )
                                        },
                                        label = { Text("Ctrl+C", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("desktop_shortcut_copy"),
                                    )
                                    AssistChip(
                                        onClick = {
                                            onSendInput(
                                                ControlMessage.InputKey(
                                                    keyCode = AndroidKeyEvent.KEYCODE_V,
                                                    metaState = AndroidKeyEvent.META_CTRL_ON,
                                                    action = KeyEventAction.CLICK,
                                                ),
                                            )
                                        },
                                        label = { Text("Ctrl+V", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("desktop_shortcut_paste"),
                                    )
                                    AssistChip(
                                        onClick = {
                                            onSendInput(
                                                ControlMessage.InputKey(
                                                    keyCode = AndroidKeyEvent.KEYCODE_TAB,
                                                    metaState = AndroidKeyEvent.META_ALT_ON,
                                                    action = KeyEventAction.CLICK,
                                                ),
                                            )
                                        },
                                        label = { Text("Alt+Tab", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("desktop_shortcut_alttab"),
                                    )
                                }
                            }
                        }
                    }
                }

                // Compact Power Choices Popover
                if (!isViewOnly) {
                    AnimatedVisibility(visible = showPowerChoices) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xEB0E1621),
                            border = BorderStroke(1.dp, Color(0xFF283747)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.WAKE_SCREEN))
                                        showPowerChoices = false
                                    },
                                    modifier = Modifier.testTag("power_action_wake_screen"),
                                ) {
                                    Icon(Icons.Filled.WbSunny, null, Modifier.size(14.dp), tint = Color(0xFFFACC15))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Wake", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                                OutlinedButton(
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.LOCK_SCREEN))
                                        showPowerChoices = false
                                    },
                                    modifier = Modifier.testTag("power_action_lock_screen"),
                                ) {
                                    Icon(Icons.Filled.Lock, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Lock", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                                OutlinedButton(
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.POWER_DIALOG))
                                        showPowerChoices = false
                                    },
                                    modifier = Modifier.testTag("power_action_power_dialog"),
                                ) {
                                    Icon(Icons.Filled.PowerSettingsNew, null, Modifier.size(14.dp), tint = Color(0xFFFB7185))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Power", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                            }
                        }
                    }
                }

                val audioBannerText = remoteAudioState.statusMessage?.takeIf {
                    it.isNotBlank() && it != "Real-time audio stopped"
                }
                if (!isViewOnly && (remoteAudioState.isListening || audioBannerText != null)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xEB0E1621),
                        border = BorderStroke(
                            1.dp,
                            if (remoteAudioState.isListening) Color(0xFF10B981) else Color(0xFF334155),
                        ),
                        modifier = Modifier.testTag("remote_audio_status_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (remoteAudioState.source == AudioSourceMode.MICROPHONE) {
                                    Icons.Filled.Mic
                                } else {
                                    Icons.Filled.GraphicEq
                                },
                                contentDescription = null,
                                tint = if (remoteAudioState.isListening) Color(0xFF10B981) else Color(0xFF38BDF8),
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = audioBannerText ?: "Listening to ${remoteAudioState.source.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 230.dp),
                            )
                            if (!remoteAudioState.isListening &&
                                remoteAudioState.source == AudioSourceMode.DEVICE_PLAYBACK
                            ) {
                                Surface(
                                    onClick = {
                                        touchHud()
                                        onToggleVoiceMic()
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF10B981).copy(alpha = 0.2f),
                                    border = BorderStroke(1.dp, Color(0xFF10B981)),
                                    modifier = Modifier.testTag("remote_audio_switch_mic_chip"),
                                ) {
                                    Text(
                                        text = "Use Mic",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color(0xFF6EE7B7),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Main Compact, Auto-Transparent, Movable AirDroid Control Capsule
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xDB0B121B),
                    border = BorderStroke(1.dp, Color(0xFF26384B)),
                    tonalElevation = 4.dp,
                    modifier = Modifier
                        .widthIn(max = 404.dp)
                        .graphicsLayer { alpha = hudAlpha }
                        .pointerInput(rootWidthPx, rootHeightPx, dockSize) {
                            detectDragGestures(
                                onDragStart = { touchHud() },
                                onDrag = { change, drag ->
                                    change.consume()
                                    touchHud()
                                    dockOffsetX = (dockOffsetX + drag.x).coerceIn(-maxDockX, maxDockX)
                                    dockOffsetY = (dockOffsetY + drag.y).coerceIn(minDockY, 0f)
                                },
                            )
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Row 1: Drag + Navigation + Mode + Info + Hide + Close
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DragIndicator,
                                contentDescription = "Move control bar",
                                tint = Color(0xFF64748B),
                                modifier = Modifier.size(16.dp),
                            )
                            if (!isViewOnly) {
                                AirDroidHudButton(
                                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Remote Back",
                                    testTag = "viewer_nav_back_button",
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.BACK))
                                    },
                                )
                                AirDroidHudButton(
                                    icon = Icons.Filled.Home,
                                    contentDescription = "Remote Home",
                                    testTag = "viewer_nav_home_button",
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.HOME))
                                    },
                                )
                                AirDroidHudButton(
                                    icon = Icons.Filled.ViewAgenda,
                                    contentDescription = "Remote Recents",
                                    testTag = "viewer_nav_recents_button",
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.RECENTS))
                                    },
                                )
                            }
                            AirDroidHudButton(
                                icon = if (touchMode == TouchControlMode.DIRECT_TOUCH) Icons.Filled.TouchApp else Icons.Filled.Mouse,
                                contentDescription = if (isViewOnly) "Enable remote touch control" else "Switch touch or trackpad mode",
                                active = !isViewOnly,
                                testTag = "toggle_touch_mode_button",
                                onClick = {
                                    touchHud()
                                    if (isViewOnly) {
                                        isViewOnly = false
                                    } else {
                                        val next = if (touchMode == TouchControlMode.DIRECT_TOUCH) {
                                            TouchControlMode.TRACKPAD_CURSOR
                                        } else {
                                            TouchControlMode.DIRECT_TOUCH
                                        }
                                        onToggleTouchMode(next)
                                    }
                                },
                            )
                            if (!isViewOnly) {
                                AirDroidHudButton(
                                    icon = Icons.Filled.Keyboard,
                                    contentDescription = "Toggle virtual keyboard and shortcuts",
                                    active = showKeyboardBar,
                                    testTag = "toggle_virtual_keyboard_button",
                                    onClick = {
                                        touchHud()
                                        showKeyboardBar = !showKeyboardBar
                                    },
                                )
                            }
                            AirDroidHudButton(
                                icon = Icons.Filled.Info,
                                contentDescription = "Toggle active app and audio info",
                                active = showSessionDetails,
                                testTag = "viewer_info_toggle_button",
                                onClick = {
                                    touchHud()
                                    showSessionDetails = !showSessionDetails
                                },
                            )
                            AirDroidHudButton(
                                icon = Icons.Filled.VisibilityOff,
                                contentDescription = "Hide controls to floating bubble",
                                testTag = "viewer_hide_controls_button",
                                onClick = {
                                    touchHud()
                                    showKeyboardBar = false
                                    showPowerChoices = false
                                    showSessionDetails = false
                                    controlsHidden = true
                                },
                            )
                            AirDroidHudButton(
                                icon = Icons.Filled.Close,
                                contentDescription = "Disconnect remote session",
                                tint = statusColors.danger,
                                testTag = "viewer_disconnect_button",
                                onClick = {
                                    onDisconnect()
                                    onExitViewer()
                                },
                            )
                        }

                        // Row 2: Compact Hardware, Audio, Power & Stream Quick Actions
                        if (!isViewOnly) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                AirDroidHudButton(
                                    icon = Icons.AutoMirrored.Filled.VolumeDown,
                                    contentDescription = "Volume Down",
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "remote_volume_down_button",
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.VOLUME_DOWN))
                                    },
                                )
                                AirDroidHudButton(
                                    icon = Icons.AutoMirrored.Filled.VolumeOff,
                                    contentDescription = "Mute Device Audio",
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "remote_volume_mute_button",
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.VOLUME_MUTE))
                                    },
                                )
                                AirDroidHudButton(
                                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Volume Up",
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "remote_volume_up_button",
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.VOLUME_UP))
                                    },
                                )
                                AirDroidHudButton(
                                    icon = Icons.Filled.GraphicEq,
                                    contentDescription = if (remoteAudioState.isListening) "Stop real-time audio" else "Listen to real-time audio",
                                    tint = if (remoteAudioState.isListening && remoteAudioState.source == AudioSourceMode.DEVICE_PLAYBACK) Color(0xFF22D3EE) else Color(0xFFE2E8F0),
                                    active = remoteAudioState.isListening && remoteAudioState.source == AudioSourceMode.DEVICE_PLAYBACK,
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "remote_realtime_audio_button",
                                    onClick = {
                                        touchHud()
                                        onToggleRealtimeAudio()
                                    },
                                )
                                val micListening = remoteAudioState.isListening &&
                                    remoteAudioState.source == AudioSourceMode.MICROPHONE
                                AirDroidHudButton(
                                    icon = Icons.Filled.Mic,
                                    contentDescription = if (micListening) "Stop host voice microphone" else "Listen to host voice microphone",
                                    tint = if (micListening) Color(0xFF10B981) else Color(0xFFE2E8F0),
                                    active = micListening,
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "remote_voice_mic_button",
                                    onClick = {
                                        touchHud()
                                        onToggleVoiceMic()
                                    },
                                )
                                AirDroidHudButton(
                                    icon = if (remoteAudioState.isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                                    contentDescription = if (remoteAudioState.isRecording) "Stop recording audio" else "Record audio",
                                    tint = if (remoteAudioState.isRecording) Color(0xFFFB7185) else Color(0xFFF43F5E),
                                    active = remoteAudioState.isRecording,
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "remote_audio_record_button",
                                    onClick = {
                                        touchHud()
                                        onToggleAudioRecord()
                                    },
                                )
                                AirDroidHudButton(
                                    icon = if (isCameraModeActive) Icons.Filled.VideocamOff else Icons.Filled.PhotoCamera,
                                    contentDescription = if (isCameraModeActive) "Stop remote camera" else "Start remote camera",
                                    tint = if (isCameraModeActive) Color(0xFF22D3EE) else Color(0xFFE2E8F0),
                                    active = isCameraModeActive,
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "viewer_camera_toggle_button",
                                    onClick = {
                                        touchHud()
                                        onToggleCamera()
                                    },
                                )
                                if (isCameraModeActive) {
                                    AirDroidHudButton(
                                        icon = Icons.Filled.FlipCameraAndroid,
                                        contentDescription = if (remoteCameraStatus.useFrontCamera) "Switch to back camera" else "Switch to front camera",
                                        tint = Color(0xFF38BDF8),
                                        active = true,
                                        size = 25.dp,
                                        iconSize = 14.dp,
                                        testTag = "viewer_camera_flip_button",
                                        onClick = {
                                            touchHud()
                                            onSwitchCameraLens()
                                        },
                                    )
                                }
                                AirDroidHudButton(
                                    icon = Icons.Filled.WbSunny,
                                    contentDescription = "Turn target screen on",
                                    tint = Color(0xFFFACC15),
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "remote_screen_on_button",
                                    onClick = {
                                        touchHud()
                                        onSendInput(ControlMessage.InputSystemAction(SystemActionType.WAKE_SCREEN))
                                    },
                                )
                                AirDroidHudButton(
                                    icon = Icons.Filled.PowerSettingsNew,
                                    contentDescription = "Power options: Screen On, Lock screen or Power menu",
                                    tint = if (showPowerChoices) Color(0xFFFB7185) else Color(0xFF22D3EE),
                                    active = showPowerChoices,
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "remote_power_button",
                                    onClick = {
                                        touchHud()
                                        showPowerChoices = !showPowerChoices
                                    },
                                )
                                AirDroidHudButton(
                                    icon = if (fullscreenMode) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                                    contentDescription = if (fullscreenMode) "Exit Fullscreen" else "Fullscreen Display",
                                    active = fullscreenMode,
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "viewer_fullscreen_button",
                                    onClick = {
                                        touchHud()
                                        fullscreenMode = !fullscreenMode
                                    },
                                )
                                AirDroidHudButton(
                                    icon = Icons.Filled.Refresh,
                                    contentDescription = "Reconnect stream",
                                    size = 25.dp,
                                    iconSize = 14.dp,
                                    testTag = "viewer_reconnect_button",
                                    onClick = {
                                        touchHud()
                                        onReconnectNow()
                                    },
                                )

                                if (isMirrorMode) {
                                    Surface(
                                        onClick = {
                                            touchHud()
                                            val next = !fastUiMirrorEnabled
                                            fastUiMirrorEnabled = next
                                            onSendInput(
                                                ControlMessage.StreamControl(
                                                    requestKeyframe = true,
                                                    preferFastUiMirror = next,
                                                ),
                                            )
                                        },
                                        shape = CircleShape,
                                        color = if (fastUiMirrorEnabled) Color(0xCC164E63) else Color(0xCC16202C),
                                        border = BorderStroke(
                                            0.8.dp,
                                            if (fastUiMirrorEnabled) Color(0xFF22D3EE) else Color(0xFF334155),
                                        ),
                                        modifier = Modifier.testTag("viewer_fast_ui_toggle_button"),
                                    ) {
                                        Text(
                                            text = if (fastUiMirrorEnabled) "Fast 60" else "Fast UI",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (fastUiMirrorEnabled) Color(0xFF67E8F9) else Color(0xFFE2E8F0),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                        )
                                    }
                                    Surface(
                                        onClick = {
                                            touchHud()
                                            onSendInput(
                                                ControlMessage.StreamControl(
                                                    requestKeyframe = true,
                                                    targetBitrateBps = 6_000_000,
                                                    requestHighFpsCapture = true,
                                                ),
                                            )
                                        },
                                        shape = CircleShape,
                                        color = Color(0xCC0F293A),
                                        border = BorderStroke(0.8.dp, Color(0xFF22D3EE)),
                                        modifier = Modifier.testTag("viewer_boost_fps_button"),
                                    ) {
                                        Text(
                                            text = "60 FPS",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = Color(0xFF22D3EE),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AirDroidHudButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    tint: Color = Color(0xFFE2E8F0),
    active: Boolean = false,
    size: Dp = 32.dp,
    iconSize: Dp = 16.dp,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (active) Color(0xFF164E63) else Color(0xFF16212E),
        border = BorderStroke(
            width = 0.75.dp,
            color = if (active) Color(0xFF22D3EE) else Color(0xFF2A3B4F),
        ),
        modifier = Modifier
            .size(size)
            .testTag(testTag),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

private val DESKTOP_SPECIAL_KEYCODES = setOf(
    AndroidKeyEvent.KEYCODE_DEL,
    AndroidKeyEvent.KEYCODE_FORWARD_DEL,
    AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
    AndroidKeyEvent.KEYCODE_TAB,
    AndroidKeyEvent.KEYCODE_ESCAPE,
    AndroidKeyEvent.KEYCODE_DPAD_UP,
    AndroidKeyEvent.KEYCODE_DPAD_DOWN,
    AndroidKeyEvent.KEYCODE_DPAD_LEFT,
    AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
    AndroidKeyEvent.KEYCODE_MOVE_HOME,
    AndroidKeyEvent.KEYCODE_MOVE_END,
    AndroidKeyEvent.KEYCODE_SPACE,
    AndroidKeyEvent.KEYCODE_PAGE_UP,
    AndroidKeyEvent.KEYCODE_PAGE_DOWN,
    AndroidKeyEvent.KEYCODE_INSERT,
)

