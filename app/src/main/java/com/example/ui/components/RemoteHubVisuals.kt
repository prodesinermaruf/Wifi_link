package com.example.ui.components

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.core.model.DevicePlatform
import com.example.ui.theme.LocalRemoteColors
import com.example.ui.theme.PrimaryBlueAction

@Composable
fun WiFiLinkBrandWavesIcon(
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
) {
    val remoteColors = LocalRemoteColors.current
    Canvas(modifier = modifier.size(size)) {
        val center = Offset(this.size.width * 0.5f, this.size.height * 0.78f)
        val dotRadius = this.size.minDimension * 0.085f
        drawCircle(color = remoteColors.cyanGlow, radius = dotRadius, center = center)

        val radii = listOf(0.28f, 0.48f, 0.68f)
        val alphas = listOf(1f, 0.85f, 0.65f)
        radii.forEachIndexed { idx, frac ->
            val r = this.size.minDimension * frac
            drawArc(
                color = remoteColors.cyanGlow.copy(alpha = alphas[idx]),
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
    borderBrush: Brush? = null,
    containerBrush: Brush? = null,
    cornerRadius: Dp = 14.dp,
    content: @Composable () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    val resolvedBorder = borderBrush ?: SolidColor(remoteColors.glassStroke)
    val resolvedContainer = containerBrush ?: SolidColor(remoteColors.navyCard)
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = Color.Transparent,
        border = BorderStroke(1.dp, resolvedBorder),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(resolvedContainer),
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
    val remoteColors = LocalRemoteColors.current
    Box(
        modifier = modifier.size(width = 58.dp, height = 64.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val isDesktop = platform == DevicePlatform.DESKTOP || platform == DevicePlatform.ANDROID_DEX
            val padX = if (isDesktop) 4.dp.toPx() else 12.dp.toPx()
            val padY = if (isDesktop) 10.dp.toPx() else 6.dp.toPx()
            val bodyW = w - padX * 2f
            val bodyH = h - padY * 2f - (if (isDesktop) 6.dp.toPx() else 0f)

            drawRoundRect(
                color = remoteColors.navyCardElevated,
                topLeft = Offset(padX, padY),
                size = Size(bodyW, bodyH),
                cornerRadius = CornerRadius(8.dp.toPx()),
            )
            drawRoundRect(
                color = if (isOnline) remoteColors.cyanGlow else remoteColors.glassStroke,
                topLeft = Offset(padX, padY),
                size = Size(bodyW, bodyH),
                cornerRadius = CornerRadius(8.dp.toPx()),
                style = Stroke(width = 1.6.dp.toPx()),
            )
            if (isDesktop) {
                drawLine(
                    color = remoteColors.glassStroke,
                    start = Offset(w * 0.5f, padY + bodyH),
                    end = Offset(w * 0.5f, padY + bodyH + 5.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                )
                drawLine(
                    color = remoteColors.glassStroke,
                    start = Offset(w * 0.30f, padY + bodyH + 5.dp.toPx()),
                    end = Offset(w * 0.70f, padY + bodyH + 5.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            } else {
                drawRoundRect(
                    color = remoteColors.glassStroke,
                    topLeft = Offset(padX + bodyW * 0.34f, padY + 4.dp.toPx()),
                    size = Size(bodyW * 0.32f, 2.5.dp.toPx()),
                    cornerRadius = CornerRadius(1.5.dp.toPx()),
                )
            }

            val dotCenter = Offset(padX + bodyW - 3.dp.toPx(), padY + 4.dp.toPx())
            val dotColor = if (isOnline) remoteColors.onlineGreen else remoteColors.offlineSlate
            drawCircle(
                color = dotColor,
                radius = 4.5.dp.toPx(),
                center = dotCenter,
            )
        }
    }
}

@Composable
fun MultiDevicePromoIllustration(modifier: Modifier = Modifier) {
    val remoteColors = LocalRemoteColors.current
    Canvas(modifier = modifier.size(width = 76.dp, height = 56.dp)) {
        val w = size.width
        val h = size.height

        // Desktop display
        val lapLeft = w * 0.16f
        val lapTop = h * 0.08f
        val lapW = w * 0.78f
        val lapH = h * 0.64f
        drawRoundRect(
            color = remoteColors.navyCardElevated,
            topLeft = Offset(lapLeft, lapTop),
            size = Size(lapW, lapH),
            cornerRadius = CornerRadius(6.dp.toPx()),
        )
        drawRoundRect(
            color = remoteColors.cyanGlow,
            topLeft = Offset(lapLeft, lapTop),
            size = Size(lapW, lapH),
            cornerRadius = CornerRadius(6.dp.toPx()),
            style = Stroke(width = 1.5.dp.toPx()),
        )
        drawRoundRect(
            color = remoteColors.glassStroke,
            topLeft = Offset(lapLeft - 4.dp.toPx(), lapTop + lapH + 2.dp.toPx()),
            size = Size(lapW + 8.dp.toPx(), 3.dp.toPx()),
            cornerRadius = CornerRadius(1.5.dp.toPx()),
        )

        // Phone silhouette
        val phLeft = w * 0.04f
        val phTop = h * 0.32f
        val phW = w * 0.28f
        val phH = h * 0.58f
        drawRoundRect(
            color = remoteColors.navyMid,
            topLeft = Offset(phLeft, phTop),
            size = Size(phW, phH),
            cornerRadius = CornerRadius(5.dp.toPx()),
        )
        drawRoundRect(
            color = remoteColors.textPrimary.copy(alpha = 0.85f),
            topLeft = Offset(phLeft, phTop),
            size = Size(phW, phH),
            cornerRadius = CornerRadius(5.dp.toPx()),
            style = Stroke(width = 1.4.dp.toPx()),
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
    val remoteColors = LocalRemoteColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = remoteColors.navyCard,
        titleContentColor = remoteColors.textPrimary,
        textContentColor = remoteColors.textMuted,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(PrimaryBlueAction.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    WiFiLinkBrandWavesIcon(size = 22.dp)
                }
                Text(
                    text = "Connect Computer or Device",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.testTag("start_remote_access_dialog_title"),
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "WiFiLink automatically discovers computers on your Wi-Fi network. Use QR code or IP + PIN pairing as an optional fallback.",
                    style = MaterialTheme.typography.bodySmall,
                    color = remoteColors.textMuted,
                )
                Button(
                    onClick = {
                        onDismiss()
                        onScanQr()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PrimaryBlueAction,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(10.dp),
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
                    border = BorderStroke(1.dp, remoteColors.glassStroke),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("manual_ip_button"),
                ) {
                    Icon(Icons.Filled.Lan, contentDescription = null, tint = remoteColors.cyanGlow, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Connect by IP & 6-Digit PIN", color = remoteColors.textPrimary)
                }
                OutlinedButton(
                    onClick = {
                        onRescanLan()
                        onDismiss()
                    },
                    border = BorderStroke(1.dp, remoteColors.glassStroke),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = remoteColors.electricBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Refresh LAN Discovery", color = remoteColors.textPrimary)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = remoteColors.textMuted)
            }
        },
    )
}
