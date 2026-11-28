package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.model.DevicePlatform
import com.example.ui.theme.RemoteCyanGlow
import com.example.ui.theme.RemoteElectricBlue
import com.example.ui.theme.RemoteGlassStroke
import com.example.ui.theme.RemoteNavyCard
import com.example.ui.theme.RemoteOnlineGreen
import com.example.ui.theme.RemotePurpleAccent
import com.example.ui.theme.RemoteTextMuted
import com.example.ui.theme.RemoteTextPrimary

@Composable
fun WiFiLinkBrandWavesIcon(
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width * 0.5f, this.size.height * 0.78f)
        val dotRadius = this.size.minDimension * 0.085f
        drawCircle(color = RemoteCyanGlow, radius = dotRadius, center = center)

        val radii = listOf(0.28f, 0.48f, 0.68f)
        val alphas = listOf(1f, 0.85f, 0.65f)
        radii.forEachIndexed { idx, frac ->
            val r = this.size.minDimension * frac
            drawArc(
                color = RemoteCyanGlow.copy(alpha = alphas[idx]),
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(center.x - r, center.y - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = this.size.minDimension * 0.09f, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
fun GlassNavyCard(
    modifier: Modifier = Modifier,
    borderBrush: Brush = Brush.linearGradient(
        listOf(
            RemoteCyanGlow.copy(alpha = 0.45f),
            RemoteGlassStroke,
            RemotePurpleAccent.copy(alpha = 0.35f),
        ),
    ),
    containerBrush: Brush = Brush.linearGradient(
        listOf(
            RemoteNavyCard,
            Color(0xD90A1830),
        ),
    ),
    cornerRadius: Dp = 20.dp,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderBrush),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(containerBrush),
        ) {
            content()
        }
    }
}

@Composable
fun MainDeviceHeroIllustration(
    platform: DevicePlatform,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val pulse = rememberInfiniteTransition(label = "online_dot_pulse")
    val glowAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_alpha",
    )

    Box(
        modifier = modifier.size(width = 76.dp, height = 104.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val padX = if (platform == DevicePlatform.DESKTOP || platform == DevicePlatform.ANDROID_DEX) 4.dp.toPx() else 10.dp.toPx()
            val padY = if (platform == DevicePlatform.DESKTOP || platform == DevicePlatform.ANDROID_DEX) 16.dp.toPx() else 6.dp.toPx()
            val bodyW = w - padX * 2f
            val bodyH = h - padY * 2f

            // Ambient outer neon aura
            drawRoundRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        RemoteCyanGlow.copy(alpha = 0.25f),
                        RemotePurpleAccent.copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                ),
                topLeft = Offset(0f, 0f),
                size = size,
                cornerRadius = CornerRadius(18.dp.toPx()),
            )

            // Device screen wallpaper gradient
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF0A1D47), RemoteElectricBlue, RemotePurpleAccent),
                    start = Offset(padX, padY),
                    end = Offset(padX + bodyW, padY + bodyH),
                ),
                topLeft = Offset(padX, padY),
                size = Size(bodyW, bodyH),
                cornerRadius = CornerRadius(12.dp.toPx()),
            )

            // Flowing wave ribbon inside the device screen
            val wave = Path().apply {
                moveTo(padX, padY + bodyH * 0.65f)
                cubicTo(
                    padX + bodyW * 0.35f,
                    padY + bodyH * 0.30f,
                    padX + bodyW * 0.65f,
                    padY + bodyH * 0.85f,
                    padX + bodyW,
                    padY + bodyH * 0.42f,
                )
                lineTo(padX + bodyW, padY + bodyH)
                lineTo(padX, padY + bodyH)
                close()
            }
            drawPath(
                path = wave,
                brush = Brush.verticalGradient(
                    listOf(RemoteCyanGlow.copy(alpha = 0.55f), Color(0xAA1E1B4B)),
                ),
            )

            // Glowing cyan/blue device frame outline
            drawRoundRect(
                brush = Brush.linearGradient(listOf(RemoteCyanGlow, RemoteElectricBlue)),
                topLeft = Offset(padX, padY),
                size = Size(bodyW, bodyH),
                cornerRadius = CornerRadius(12.dp.toPx()),
                style = Stroke(width = 2.dp.toPx()),
            )

            // Top speaker notch
            drawRoundRect(
                color = Color(0xCC040A18),
                topLeft = Offset(padX + bodyW * 0.34f, padY + 5.dp.toPx()),
                size = Size(bodyW * 0.32f, 3.5.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )

            // Status indicator dot on top-right corner
            val dotCenter = Offset(padX + bodyW - 2.dp.toPx(), padY + 4.dp.toPx())
            val dotColor = if (isOnline) RemoteOnlineGreen else Color(0xFF64748B)
            if (isOnline) {
                drawCircle(
                    color = dotColor.copy(alpha = glowAlpha * 0.45f),
                    radius = 9.dp.toPx(),
                    center = dotCenter,
                )
            }
            drawCircle(
                color = dotColor,
                radius = 5.dp.toPx(),
                center = dotCenter,
            )
        }
    }
}

@Composable
fun MultiDevicePromoIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = 114.dp, height = 84.dp)) {
        val w = size.width
        val h = size.height

        // Laptop silhouette
        val lapLeft = w * 0.16f
        val lapTop = h * 0.08f
        val lapW = w * 0.78f
        val lapH = h * 0.66f
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF0E295E), RemotePurpleAccent.copy(alpha = 0.75f))),
            topLeft = Offset(lapLeft, lapTop),
            size = Size(lapW, lapH),
            cornerRadius = CornerRadius(8.dp.toPx()),
        )
        drawRoundRect(
            color = RemoteCyanGlow.copy(alpha = 0.85f),
            topLeft = Offset(lapLeft, lapTop),
            size = Size(lapW, lapH),
            cornerRadius = CornerRadius(8.dp.toPx()),
            style = Stroke(width = 1.6.dp.toPx()),
        )
        // Laptop base
        drawRoundRect(
            color = RemoteElectricBlue.copy(alpha = 0.65f),
            topLeft = Offset(lapLeft - 6.dp.toPx(), lapTop + lapH + 1.dp.toPx()),
            size = Size(lapW + 12.dp.toPx(), 4.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx()),
        )

        // Foreground Tablet
        val tabLeft = w * 0.10f
        val tabTop = h * 0.24f
        val tabW = w * 0.42f
        val tabH = h * 0.64f
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF0A1F4D), RemoteElectricBlue)),
            topLeft = Offset(tabLeft, tabTop),
            size = Size(tabW, tabH),
            cornerRadius = CornerRadius(7.dp.toPx()),
        )
        drawRoundRect(
            color = RemoteCyanGlow,
            topLeft = Offset(tabLeft, tabTop),
            size = Size(tabW, tabH),
            cornerRadius = CornerRadius(7.dp.toPx()),
            style = Stroke(width = 1.8.dp.toPx()),
        )

        // Foreground Phone
        val phLeft = w * 0.02f
        val phTop = h * 0.36f
        val phW = w * 0.24f
        val phH = h * 0.56f
        drawRoundRect(
            brush = Brush.linearGradient(listOf(RemoteCyanGlow.copy(alpha = 0.45f), RemotePurpleAccent)),
            topLeft = Offset(phLeft, phTop),
            size = Size(phW, phH),
            cornerRadius = CornerRadius(6.dp.toPx()),
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.9f),
            topLeft = Offset(phLeft, phTop),
            size = Size(phW, phH),
            cornerRadius = CornerRadius(6.dp.toPx()),
            style = Stroke(width = 1.5.dp.toPx()),
        )
    }
}

@Composable
fun DevicePairingSheetDialog(
    onScanQr: () -> Unit,
    onManualIpPin: () -> Unit,
    onRescanLan: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0C1830),
        titleContentColor = RemoteTextPrimary,
        textContentColor = RemoteTextMuted,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(RemoteCyanGlow.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    WiFiLinkBrandWavesIcon(size = 22.dp)
                }
                Text(
                    text = "Start Remote Access",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.testTag("start_remote_access_dialog_title"),
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Devices on the same Wi-Fi or mobile hotspot connect automatically with infinite access. Use QR or IP only as an optional manual fallback.",
                    style = MaterialTheme.typography.bodySmall,
                    color = RemoteTextMuted,
                )
                Button(
                    onClick = {
                        onDismiss()
                        onScanQr()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RemoteCyanGlow,
                        contentColor = Color(0xFF031422),
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("scan_qr_button"),
                ) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Pair with QR Code", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onManualIpPin()
                    },
                    border = BorderStroke(1.dp, RemoteGlassStroke),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("manual_ip_button"),
                ) {
                    Icon(Icons.Filled.Lan, contentDescription = null, tint = RemoteCyanGlow, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Connect by IP & 6-Digit PIN", color = RemoteTextPrimary)
                }
                OutlinedButton(
                    onClick = {
                        onRescanLan()
                        onDismiss()
                    },
                    border = BorderStroke(1.dp, RemoteGlassStroke),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = RemoteElectricBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Refresh LAN Discovery", color = RemoteTextPrimary)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = RemoteTextMuted)
            }
        },
    )
}
