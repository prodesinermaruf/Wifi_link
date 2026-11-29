package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.KeyEvent as AndroidKeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.controller.MediaCodecVideoDecoder
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AppControlSupport
import com.example.core.model.AudioSourceMode
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.KeyEventAction
import com.example.core.model.RemoteAudioState
import com.example.core.model.SystemActionType
import com.example.core.model.TouchControlMode
import com.example.core.model.VideoFramePacket
import com.example.core.network.WiFiLinkClient
import com.example.ui.components.StatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStatusColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import java.util.Locale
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
    onToggleRealtimeAudio: () -> Unit = {},
    onToggleAudioRecord: () -> Unit = {},
    onToggleAudioMute: () -> Unit = {},
    onSelectAudioSource: (AudioSourceMode) -> Unit = {},
    onToggleTouchMode: (TouchControlMode) -> Unit,
    onSendInput: (ControlMessage) -> Unit,
    onReconnectNow: () -> Unit,
    onExitViewer: () -> Unit,
    onDisconnect: () -> Unit,
) {
    BackHandler { onExitViewer() }

    val statusColors = LocalStatusColors.current
    var videoWidth by remember { mutableStateOf(720) }
    var videoHeight by remember { mutableStateOf(1280) }
    var isViewOnly by remember(initialViewOnly) { mutableStateOf(initialViewOnly) }
    var showKeyboardBar by remember { mutableStateOf(false) }
    var showPowerChoices by remember { mutableStateOf(false) }
    var textDraft by remember { mutableStateOf("") }

    // Trackpad virtual cursor normalized coordinates
    var cursorNormX by remember { mutableFloatStateOf(0.5f) }
    var cursorNormY by remember { mutableFloatStateOf(0.5f) }

    // Draggable floating control pill offset
    var pillOffsetX by remember { mutableFloatStateOf(0f) }
    var pillOffsetY by remember { mutableFloatStateOf(0f) }

    var snapshotBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var isMirrorMode by remember { mutableStateOf(false) }
    var fastUiMirrorEnabled by remember { mutableStateOf(false) }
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
                if ((frame.flags and VideoFramePacket.FLAG_JPEG_IMAGE) != 0) {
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
            },
        )
        onSendInput(ControlMessage.StreamControl(requestKeyframe = true))
        onDispose {
            client.clearVideoListener()
            jpegFrameChannel.close()
            decoder.stop()
        }
    }

    val remoteAspectRatio = remember(videoWidth, videoHeight) {
        if (videoHeight > 0) (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.35f, 2.5f)
        else 9f / 16f
    }

    var surfaceSize by remember { mutableStateOf(IntSize(1, 1)) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF05080D))
            .onPreviewKeyEvent { keyEvent ->
                // Pass physical hardware keyboard (DeX / USB / Bluetooth) events directly to Host
                val native = keyEvent.nativeKeyEvent
                if (native.keyCode != AndroidKeyEvent.KEYCODE_BACK) {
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
                        )
                    )
                    if (keyEvent.type == KeyEventType.KeyDown && native.unicodeChar != 0) {
                        val ch = native.unicodeChar.toChar().toString()
                        if (ch.isNotBlank() || ch == " ") {
                            onSendInput(ControlMessage.InputText(ch))
                        }
                    }
                    true
                } else {
                    false
                }
            },
    ) {
        // Remote Display Canvas preserving remote aspect ratio
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val containerAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 1f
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
                    // Direct Touch OR Virtual Trackpad Gesture Handler
                    .pointerInput(touchMode, surfaceSize, isViewOnly) {
                        if (isViewOnly) return@pointerInput
                        detectTapGestures(
                            onTap = { pos ->
                                if (touchMode == TouchControlMode.DIRECT_TOUCH) {
                                    val nx = (pos.x / surfaceSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val ny = (pos.y / surfaceSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    onSendInput(ControlMessage.InputTap(nx, ny))
                                } else {
                                    onSendInput(ControlMessage.InputTap(cursorNormX, cursorNormY))
                                }
                            },
                            onLongPress = { pos ->
                                if (touchMode == TouchControlMode.DIRECT_TOUCH) {
                                    val nx = (pos.x / surfaceSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val ny = (pos.y / surfaceSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    onSendInput(ControlMessage.InputTap(nx, ny, longPress = true))
                                } else {
                                    onSendInput(ControlMessage.InputTap(cursorNormX, cursorNormY, longPress = true))
                                }
                            },
                        )
                    }
                    .pointerInput(touchMode, surfaceSize, isViewOnly) {
                        if (isViewOnly) return@pointerInput
                        var dragStartNorm = Offset.Zero
                        var dragLastNorm = Offset.Zero
                        detectDragGestures(
                            onDragStart = { start ->
                                dragStartNorm = Offset(
                                    (start.x / surfaceSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                    (start.y / surfaceSize.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                                )
                                dragLastNorm = dragStartNorm
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                if (touchMode == TouchControlMode.TRACKPAD_CURSOR) {
                                    cursorNormX = (cursorNormX + (dragAmount.x / surfaceSize.width.coerceAtLeast(1)) * 1.4f).coerceIn(0f, 1f)
                                    cursorNormY = (cursorNormY + (dragAmount.y / surfaceSize.height.coerceAtLeast(1)) * 1.4f).coerceIn(0f, 1f)
                                    onSendInput(ControlMessage.InputMove(cursorNormX, cursorNormY, 0))
                                } else {
                                    dragLastNorm = Offset(
                                        (change.position.x / surfaceSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                        (change.position.y / surfaceSize.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                                    )
                                }
                            },
                            onDragEnd = {
                                if (touchMode == TouchControlMode.DIRECT_TOUCH) {
                                    onSendInput(
                                        ControlMessage.InputDrag(
                                            startXNorm = dragStartNorm.x,
                                            startYNorm = dragStartNorm.y,
                                            endXNorm = dragLastNorm.x,
                                            endYNorm = dragLastNorm.y,
                                            durationMs = 200L,
                                        )
                                    )
                                }
                            },
                        )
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
                )

                val currentSnapshot = snapshotBitmap
                if (isMirrorMode && currentSnapshot != null) {
                    Image(
                        bitmap = currentSnapshot,
                        contentDescription = "Remote device screen",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("remote_snapshot_frame"),
                    )
                }

                // Trackpad virtual cursor reticle
                if (touchMode == TouchControlMode.TRACKPAD_CURSOR) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = cursorNormX * size.width
                        val cy = cursorNormY * size.height
                        drawCircle(
                            color = Color(0xFF22D3EE),
                            radius = 14.dp.toPx(),
                            center = Offset(cx, cy),
                            style = Stroke(width = 2.5.dp.toPx()),
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 4.dp.toPx(),
                            center = Offset(cx, cy),
                        )
                    }
                }
            }
        }

        // Top Connection Quality, Status & Active Remote App HUD
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp, start = 12.dp, end = 12.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (connectionState) {
                    is ConnectionState.Connected -> {
                        val m = connectionState.metrics
                        StatusBadge(
                            text = "${m.peerName} · ${m.rttMs}ms · ${m.fps}fps · ${m.bitrateKbps}kbps",
                            textColor = statusColors.healthy,
                            containerColor = Color(0xCC0B1117),
                            icon = Icons.Filled.Lock,
                        )
                        if (isMirrorMode && !isViewOnly) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    onClick = {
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
                                    color = if (fastUiMirrorEnabled) Color(0xCC164E63) else Color(0xCC0B1117),
                                    border = BorderStroke(
                                        1.dp,
                                        if (fastUiMirrorEnabled) Color(0xFF22D3EE) else Color(0xFF475569),
                                    ),
                                    modifier = Modifier.testTag("viewer_fast_ui_toggle_button"),
                                ) {
                                    Text(
                                        text = if (fastUiMirrorEnabled) "Fast UI 60 FPS: ON" else "30–60 FPS UI (No Cast)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (fastUiMirrorEnabled) Color(0xFF67E8F9) else Color(0xFFE2E8F0),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                                Surface(
                                    onClick = {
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
                                    border = BorderStroke(1.dp, Color(0xFF22D3EE)),
                                    modifier = Modifier.testTag("viewer_boost_fps_button"),
                                ) {
                                    Text(
                                        text = "Boost 60 FPS",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color(0xFF22D3EE),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        } else if (!m.isScreenReceiving && snapshotBitmap == null) {
                            StatusBadge(
                                text = "Waiting for Screen…",
                                textColor = statusColors.warning,
                                containerColor = Color(0xCC0B1117),
                            )
                        }
                    }
                    is ConnectionState.Reconnecting -> {
                        StatusBadge(
                            text = "Reconnecting #${connectionState.attempt}…",
                            textColor = statusColors.warning,
                            containerColor = Color(0xCC0B1117),
                        )
                    }
                    else -> {
                        StatusBadge(
                            text = "Connecting…",
                            textColor = Color(0xFF22D3EE),
                            containerColor = Color(0xCC0B1117),
                        )
                    }
                }
            }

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

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xCC0B1117),
                    border = BorderStroke(1.dp, Color(0xFF283747)),
                    modifier = Modifier.testTag("viewer_active_app_hud"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = activeRemoteApp.appName,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    append(activeRemoteApp.packageName)
                                    activeRemoteApp.shortActivityName?.let { append(" · $it") }
                                },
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
            }

            if (remoteAudioState.isListening || remoteAudioState.isRecording || remoteAudioState.statusMessage != null) {
                val animatedLevel by animateFloatAsState(
                    targetValue = remoteAudioState.liveLevel.coerceIn(0f, 1f),
                    label = "viewer_audio_level",
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xCC0B1117),
                    border = BorderStroke(
                        1.dp,
                        if (remoteAudioState.isRecording) Color(0xFFFB7185) else Color(0xFF22D3EE).copy(alpha = 0.6f),
                    ),
                    modifier = Modifier.testTag("viewer_audio_hud"),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                    else -> remoteAudioState.statusMessage ?: "Audio Ready"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (remoteAudioState.isRecording) Color(0xFFFB7185) else Color.White,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            FilterChip(
                                selected = remoteAudioState.source == AudioSourceMode.DEVICE_PLAYBACK,
                                onClick = {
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
                                onClick = onToggleAudioMute,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (remoteAudioState.isControllerMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = if (remoteAudioState.isControllerMuted) "Unmute speaker" else "Mute speaker",
                                    tint = if (remoteAudioState.isControllerMuted) statusColors.warning else Color(0xFF22D3EE),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        if (remoteAudioState.isListening || remoteAudioState.isRecording) {
                            LinearProgressIndicator(
                                progress = { animatedLevel },
                                modifier = Modifier.fillMaxWidth(),
                                color = if (remoteAudioState.isRecording) Color(0xFFFB7185) else Color(0xFF22D3EE),
                            )
                        } else if (remoteAudioState.statusMessage != null) {
                            Text(
                                text = remoteAudioState.statusMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (connectionState is ConnectionState.Reconnecting) {
                        CircularProgressIndicator(color = statusColors.warning, modifier = Modifier.size(28.dp))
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
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onReconnectNow) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reconnect Now")
                        }
                    }
                }
            }
        }

        // Bottom Keyboard + Navigation Controls + Floating Draggable Pill
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 12.dp, start = 12.dp, end = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnimatedVisibility(visible = showKeyboardBar) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xEB131C26),
                    border = BorderStroke(1.dp, statusColors.hairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = textDraft,
                                onValueChange = { textDraft = it },
                                placeholder = { Text("Type text to send to remote device…") },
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.BACK)) },
                                label = { Text("Back") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(16.dp)) },
                            )
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.HOME)) },
                                label = { Text("Home") },
                                leadingIcon = { Icon(Icons.Filled.Home, null, Modifier.size(16.dp)) },
                            )
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.RECENTS)) },
                                label = { Text("Recents") },
                                leadingIcon = { Icon(Icons.Filled.ViewAgenda, null, Modifier.size(16.dp)) },
                            )
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.NOTIFICATIONS)) },
                                label = { Text("Shade") },
                                leadingIcon = { Icon(Icons.Filled.Notifications, null, Modifier.size(16.dp)) },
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
                                label = { Text("Scroll Up") },
                                leadingIcon = { Icon(Icons.Filled.ArrowUpward, null, Modifier.size(16.dp)) },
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
                                label = { Text("Scroll Down") },
                                leadingIcon = { Icon(Icons.Filled.ArrowDownward, null, Modifier.size(16.dp)) },
                                modifier = Modifier.testTag("scroll_down_chip"),
                            )
                            AssistChip(
                                onClick = {
                                    onSendInput(ControlMessage.InputKey(keyCode = AndroidKeyEvent.KEYCODE_ENTER))
                                },
                                label = { Text("Enter") },
                            )
                            AssistChip(
                                onClick = {
                                    onSendInput(ControlMessage.InputKey(keyCode = AndroidKeyEvent.KEYCODE_ESCAPE))
                                },
                                label = { Text("Esc") },
                            )
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.VOLUME_DOWN)) },
                                label = { Text("Vol -") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeDown, null, Modifier.size(16.dp)) },
                            )
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.VOLUME_MUTE)) },
                                label = { Text("Mute") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeOff, null, Modifier.size(16.dp)) },
                            )
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.VOLUME_UP)) },
                                label = { Text("Vol +") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(16.dp)) },
                            )
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.WAKE_SCREEN)) },
                                label = { Text("Screen On") },
                                leadingIcon = { Icon(Icons.Filled.WbSunny, null, Modifier.size(16.dp)) },
                                modifier = Modifier.testTag("chip_screen_on"),
                            )
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.LOCK_SCREEN)) },
                                label = { Text("Lock") },
                                leadingIcon = { Icon(Icons.Filled.Lock, null, Modifier.size(16.dp)) },
                            )
                            AssistChip(
                                onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.POWER_DIALOG)) },
                                label = { Text("Power Menu") },
                                leadingIcon = { Icon(Icons.Filled.PowerSettingsNew, null, Modifier.size(16.dp)) },
                            )
                        }
                    }
                }
            }

            if (!isViewOnly) {
                AnimatedVisibility(visible = showPowerChoices) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xEB131C26),
                        border = BorderStroke(1.dp, Color(0xFF283747)),
                        tonalElevation = 6.dp,
                    ) {
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            androidx.compose.material3.OutlinedButton(
                                onClick = {
                                    onSendInput(ControlMessage.InputSystemAction(SystemActionType.WAKE_SCREEN))
                                    showPowerChoices = false
                                },
                                modifier = Modifier.testTag("power_action_wake_screen"),
                            ) {
                                Icon(
                                    Icons.Filled.WbSunny,
                                    contentDescription = null,
                                    tint = Color(0xFFFACC15),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Screen On", color = Color.White)
                            }
                            androidx.compose.material3.OutlinedButton(
                                onClick = {
                                    onSendInput(ControlMessage.InputSystemAction(SystemActionType.LOCK_SCREEN))
                                    showPowerChoices = false
                                },
                                modifier = Modifier.testTag("power_action_lock_screen"),
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Lock Screen", color = Color.White)
                            }
                            androidx.compose.material3.OutlinedButton(
                                onClick = {
                                    onSendInput(ControlMessage.InputSystemAction(SystemActionType.POWER_DIALOG))
                                    showPowerChoices = false
                                },
                                modifier = Modifier.testTag("power_action_power_dialog"),
                            ) {
                                Icon(
                                    Icons.Filled.PowerSettingsNew,
                                    contentDescription = null,
                                    tint = Color(0xFFFB7185),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Power Menu", color = Color.White)
                            }
                        }
                    }
                }

                // Hardware Quick Bar: Device Audio +/-, Mute, Real-Time Audio, Audio Record, Screen On & Power Button
                Surface(
                    shape = CircleShape,
                    color = Color(0xEB131C26),
                    border = BorderStroke(1.dp, Color(0xFF283747)),
                    tonalElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilledTonalIconButton(
                            onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.VOLUME_DOWN)) },
                            modifier = Modifier.testTag("remote_volume_down_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeDown,
                                contentDescription = "Volume Down",
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.VOLUME_MUTE)) },
                            modifier = Modifier.testTag("remote_volume_mute_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = "Mute Device Audio",
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.VOLUME_UP)) },
                            modifier = Modifier.testTag("remote_volume_up_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Volume Up",
                            )
                        }
                        FilledTonalIconButton(
                            onClick = onToggleRealtimeAudio,
                            modifier = Modifier.testTag("remote_realtime_audio_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = if (remoteAudioState.isListening) "Stop real-time audio" else "Listen to real-time audio",
                                tint = if (remoteAudioState.isListening) Color(0xFF22D3EE) else Color.White,
                            )
                        }
                        FilledTonalIconButton(
                            onClick = onToggleAudioRecord,
                            modifier = Modifier.testTag("remote_audio_record_button"),
                        ) {
                            Icon(
                                imageVector = if (remoteAudioState.isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                                contentDescription = if (remoteAudioState.isRecording) "Stop recording audio" else "Record audio",
                                tint = if (remoteAudioState.isRecording) Color(0xFFFB7185) else Color(0xFFF43F5E),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { onSendInput(ControlMessage.InputSystemAction(SystemActionType.WAKE_SCREEN)) },
                            modifier = Modifier.testTag("remote_screen_on_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WbSunny,
                                contentDescription = "Turn target screen on",
                                tint = Color(0xFFFACC15),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { showPowerChoices = !showPowerChoices },
                            modifier = Modifier.testTag("remote_power_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PowerSettingsNew,
                                contentDescription = "Power options: Screen On, Lock screen or Power menu",
                                tint = if (showPowerChoices) Color(0xFFFB7185) else Color(0xFF22D3EE),
                            )
                        }
                    }
                }
            }

            // Floating Draggable Control Pill
            Surface(
                shape = CircleShape,
                color = Color(0xEB131C26),
                border = BorderStroke(1.dp, Color(0xFF283747)),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .offset { IntOffset(pillOffsetX.roundToInt(), pillOffsetY.roundToInt()) }
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            pillOffsetX += drag.x
                            pillOffsetY += drag.y
                        }
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DragIndicator,
                        contentDescription = "Drag floating controls",
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(18.dp),
                    )
                    FilledTonalIconButton(
                        onClick = {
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
                        modifier = Modifier.testTag("toggle_touch_mode_button"),
                    ) {
                        Icon(
                            imageVector = if (touchMode == TouchControlMode.DIRECT_TOUCH) Icons.Filled.TouchApp else Icons.Filled.Mouse,
                            contentDescription = if (isViewOnly) "Enable remote touch control" else "Switch touch or trackpad mode",
                        )
                    }
                    if (!isViewOnly) {
                        FilledTonalIconButton(
                            onClick = { showKeyboardBar = !showKeyboardBar },
                            modifier = Modifier.testTag("toggle_virtual_keyboard_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Keyboard,
                                contentDescription = "Toggle virtual keyboard and system actions",
                            )
                        }
                    }
                    FilledTonalIconButton(
                        onClick = onReconnectNow,
                        modifier = Modifier.testTag("viewer_reconnect_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Reconnect stream",
                        )
                    }
                    IconButton(
                        onClick = {
                            onDisconnect()
                            onExitViewer()
                        },
                        modifier = Modifier.testTag("viewer_disconnect_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Disconnect remote session",
                            tint = statusColors.danger,
                        )
                    }
                }
            }
        }
    }
}
