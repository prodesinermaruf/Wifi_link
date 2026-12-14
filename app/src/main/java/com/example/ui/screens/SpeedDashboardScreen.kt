package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.data.SpeedTestResultEntity
import com.example.core.model.AccountRole
import com.example.core.model.AuthenticatedUser
import com.example.core.model.LiveSpeedState
import com.example.core.model.NetworkDiagnosticsInfo
import com.example.core.model.PermissionSetupSummary
import com.example.core.model.SpeedTestPhase
import com.example.core.model.WiFiLinkPermissionKind
import com.example.ui.components.DeviceAdminActivationCard
import com.example.ui.components.PermissionRevocationBanner
import com.example.ui.components.PermissionSetupDialog
import com.example.ui.components.PermissionSetupPromptCard
import com.example.ui.components.StatusBadge
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRemoteColors
import com.example.ui.theme.LocalStatusColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sin

@Composable
fun SpeedDashboardScreen(
    currentUser: AuthenticatedUser?,
    diagnostics: NetworkDiagnosticsInfo,
    speedState: LiveSpeedState,
    recentHistory: List<SpeedTestResultEntity>,
    permissionSummary: PermissionSetupSummary,
    isExpandedWidth: Boolean,
    onRunSpeedTest: () -> Unit,
    onCancelSpeedTest: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenHistory: () -> Unit,
    onRecheckPermissions: () -> Unit,
    onMarkSetupCompleted: () -> Unit,
    onDismissRevocations: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPermissionDialog by remember { mutableStateOf(false) }

    if (showPermissionDialog) {
        PermissionSetupDialog(
            summary = permissionSummary,
            onRecheckPermissions = onRecheckPermissions,
            onCompleteSetup = onMarkSetupCompleted,
            onDismiss = { showPermissionDialog = false },
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (isExpandedWidth) 980.dp else 680.dp)
                .testTag("speed_dashboard_list"),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                DashboardHeaderCard(
                    currentUser = currentUser,
                    diagnostics = diagnostics,
                    onOpenAccount = onOpenAccount,
                )
            }

            if (permissionSummary.hasRevocationWarning) {
                item {
                    PermissionRevocationBanner(
                        revokedPermissions = permissionSummary.revokedPermissions,
                        onReviewPermissions = { showPermissionDialog = true },
                        onDismiss = onDismissRevocations,
                    )
                }
            }

            item {
                SpeedometerHeroCard(
                    speedState = speedState,
                    onRunSpeedTest = onRunSpeedTest,
                    onCancelSpeedTest = onCancelSpeedTest,
                )
            }

            item {
                MetricsGridCard(speedState = speedState)
            }

            if (permissionSummary.stateFor(WiFiLinkPermissionKind.DEVICE_ADMIN)?.isGranted != true) {
                item {
                    DeviceAdminActivationCard(
                        isDeviceAdminActive = false,
                        onRecheckPermissions = onRecheckPermissions,
                    )
                }
            }

            if (!permissionSummary.setupAcknowledged) {
                item {
                    PermissionSetupPromptCard(
                        summary = permissionSummary,
                        onOpenSetup = { showPermissionDialog = true },
                        onAcknowledge = onMarkSetupCompleted,
                    )
                }
            }

            if (currentUser != null && currentUser.canAccessSpeedHistory) {
                item {
                    RecentSpeedHistorySection(
                        recentHistory = recentHistory.take(4),
                        onOpenHistory = onOpenHistory,
                    )
                }
            } else {
                item {
                    GuestAccountPromptCard(onOpenAccount = onOpenAccount)
                }
            }
        }
    }
}

@Composable
private fun DashboardHeaderCard(
    currentUser: AuthenticatedUser?,
    diagnostics: NetworkDiagnosticsInfo,
    onOpenAccount: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    val internetOk = diagnostics.isInternetAvailable

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Internet Speed Monitor",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.testTag("speed_dashboard_title"),
                    )
                    Text(
                        text = "Live download, upload, ping & jitter diagnostics",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalButton(
                    onClick = onOpenAccount,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("header_account_button"),
                ) {
                    Icon(
                        imageVector = when (currentUser?.role) {
                            AccountRole.ADVANCED -> Icons.Filled.VerifiedUser
                            AccountRole.NORMAL -> Icons.Filled.Person
                            else -> Icons.Filled.Lock
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = currentUser?.username ?: "Sign In",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusBadge(
                    text = when {
                        diagnostics.isValidatedInternet -> "Internet Online · ${diagnostics.transportLabel}"
                        internetOk -> "Connected · ${diagnostics.transportLabel}"
                        else -> "Offline · No Internet"
                    },
                    textColor = if (internetOk) statusColors.healthy else statusColors.danger,
                    containerColor = if (internetOk) statusColors.healthyContainer else statusColors.dangerContainer,
                    icon = if (internetOk) Icons.Filled.Public else Icons.Filled.PublicOff,
                    modifier = Modifier.testTag("internet_connectivity_badge"),
                )
                StatusBadge(
                    text = when (currentUser?.role) {
                        AccountRole.ADVANCED -> "Advanced"
                        AccountRole.NORMAL -> "Normal"
                        else -> "Guest"
                    },
                    textColor = if (currentUser?.role == AccountRole.ADVANCED) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    containerColor = if (currentUser?.role == AccountRole.ADVANCED) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun SpeedometerHeroCard(
    speedState: LiveSpeedState,
    onRunSpeedTest: () -> Unit,
    onCancelSpeedTest: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    val downloadMbps = speedState.downloadMbps ?: 0.0
    val uploadMbps = speedState.uploadMbps ?: 0.0

    val activeMbps = when (speedState.phase) {
        SpeedTestPhase.MEASURING_UPLOAD -> uploadMbps
        SpeedTestPhase.MEASURING_DOWNLOAD -> downloadMbps
        SpeedTestPhase.COMPLETED -> downloadMbps
        else -> downloadMbps
    }
    val activeDirectionLabel = when (speedState.phase) {
        SpeedTestPhase.MEASURING_UPLOAD -> "UPLOAD Mbps"
        SpeedTestPhase.MEASURING_DOWNLOAD -> "DOWNLOAD Mbps"
        SpeedTestPhase.MEASURING_PING -> "LATENCY PROBE"
        SpeedTestPhase.COMPLETED -> "DOWNLOAD Mbps"
        SpeedTestPhase.FAILED -> "MEASUREMENT STOPPED"
        SpeedTestPhase.IDLE -> if (speedState.downloadMbps != null) "LAST DOWNLOAD Mbps" else "READY TO MEASURE"
    }

    fun mbpsToGaugeFraction(mbps: Double): Float {
        if (mbps <= 0.0) return 0f
        // Smooth logarithmic curve up to 250+ Mbps so low & high speeds both animate clearly
        val scaled = ln(1.0 + mbps) / ln(1.0 + 250.0)
        return scaled.toFloat().coerceIn(0f, 1f)
    }

    val targetDownloadFraction = mbpsToGaugeFraction(downloadMbps)
    val targetUploadFraction = mbpsToGaugeFraction(uploadMbps)
    val targetActiveFraction = when (speedState.phase) {
        SpeedTestPhase.MEASURING_UPLOAD -> targetUploadFraction
        else -> targetDownloadFraction
    }

    val animatedDownloadSweep by animateFloatAsState(
        targetValue = targetDownloadFraction,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow),
        label = "dl_gauge_sweep",
    )
    val animatedUploadSweep by animateFloatAsState(
        targetValue = targetUploadFraction,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow),
        label = "ul_gauge_sweep",
    )
    val animatedActiveNeedle by animateFloatAsState(
        targetValue = targetActiveFraction,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
        label = "needle_sweep",
    )
    val animatedDisplayMbps by animateFloatAsState(
        targetValue = activeMbps.toFloat(),
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "numeric_mbps",
    )

    val pulseAlpha = if (speedState.isRunning) {
        val pulseTransition = rememberInfiniteTransition(label = "gauge_pulse")
        pulseTransition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.75f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulse_alpha",
        ).value
    } else {
        0f
    }

    val remoteColors = LocalRemoteColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = remoteColors.electricBlue
    val uploadColor = remoteColors.purpleAccent
    val cyanGlow = remoteColors.cyanGlow
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val isUploading = speedState.phase == SpeedTestPhase.MEASURING_UPLOAD
    val dlSweepBrush = remember(cyanGlow, secondaryColor, primaryColor) {
        Brush.sweepGradient(listOf(cyanGlow, secondaryColor, primaryColor, cyanGlow))
    }
    val ulSweepBrush = remember(uploadColor, secondaryColor) {
        Brush.sweepGradient(listOf(uploadColor, secondaryColor, uploadColor))
    }
    val measuredTimeFmt = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(176.dp)
                    .testTag("circular_speed_gauge"),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val outerStroke = 15.dp.toPx()
                    val innerStroke = 8.dp.toPx()
                    val outerInset = outerStroke / 2f + 12.dp.toPx()
                    val outerArcSize = Size(size.width - outerInset * 2f, size.height - outerInset * 2f)
                    val outerTopLeft = Offset(outerInset, outerInset)

                    val innerInset = outerInset + outerStroke + 6.dp.toPx()
                    val innerArcSize = Size(size.width - innerInset * 2f, size.height - innerInset * 2f)
                    val innerTopLeft = Offset(innerInset, innerInset)

                    val center = Offset(size.width / 2f, size.height / 2f)
                    val tickOuterR = (size.minDimension / 2f) - 2.dp.toPx()
                    val tickInnerR = tickOuterR - 6.dp.toPx()

                    // Radial tick marks along the 270° gauge arc
                    val tickCount = 24
                    for (i in 0..tickCount) {
                        val deg = 135.0 + (270.0 * i / tickCount)
                        val rad = deg * PI / 180.0
                        val isMajor = i % 4 == 0
                        val r0 = if (isMajor) tickInnerR - 3.dp.toPx() else tickInnerR
                        val start = Offset(
                            center.x + (r0 * cos(rad)).toFloat(),
                            center.y + (r0 * sin(rad)).toFloat(),
                        )
                        val end = Offset(
                            center.x + (tickOuterR * cos(rad)).toFloat(),
                            center.y + (tickOuterR * sin(rad)).toFloat(),
                        )
                        drawLine(
                            color = if (isMajor) primaryColor.copy(alpha = 0.55f) else tickColor,
                            start = start,
                            end = end,
                            strokeWidth = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }

                    // Active ambient halo when running
                    if (speedState.isRunning) {
                        drawArc(
                            color = (if (isUploading) uploadColor else cyanGlow)
                                .copy(alpha = pulseAlpha * 0.22f),
                            startAngle = 135f,
                            sweepAngle = 270f,
                            useCenter = false,
                            topLeft = outerTopLeft,
                            size = outerArcSize,
                            style = Stroke(width = outerStroke + 10.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }

                    // Outer Download Track & Animated Arc
                    drawArc(
                        color = trackColor,
                        startAngle = 135f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = outerTopLeft,
                        size = outerArcSize,
                        style = Stroke(width = outerStroke, cap = StrokeCap.Round),
                    )
                    if (animatedDownloadSweep > 0.002f) {
                        drawArc(
                            brush = dlSweepBrush,
                            startAngle = 135f,
                            sweepAngle = 270f * animatedDownloadSweep,
                            useCenter = false,
                            topLeft = outerTopLeft,
                            size = outerArcSize,
                            style = Stroke(width = outerStroke, cap = StrokeCap.Round),
                        )
                    }

                    // Inner Upload Track & Animated Arc
                    drawArc(
                        color = trackColor.copy(alpha = 0.55f),
                        startAngle = 135f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = innerTopLeft,
                        size = innerArcSize,
                        style = Stroke(width = innerStroke, cap = StrokeCap.Round),
                    )
                    if (animatedUploadSweep > 0.002f) {
                        drawArc(
                            brush = ulSweepBrush,
                            startAngle = 135f,
                            sweepAngle = 270f * animatedUploadSweep,
                            useCenter = false,
                            topLeft = innerTopLeft,
                            size = innerArcSize,
                            style = Stroke(width = innerStroke, cap = StrokeCap.Round),
                        )
                    }

                    // Glowing tip indicator orb tracking active speed (DL or UL)
                    val activeRadius = if (isUploading) {
                        innerArcSize.width / 2f
                    } else {
                        outerArcSize.width / 2f
                    }
                    val activeAngleDeg = 135.0 + 270.0 * animatedActiveNeedle.toDouble()
                    val activeAngleRad = activeAngleDeg * PI / 180.0
                    val tipOffset = Offset(
                        center.x + (activeRadius * cos(activeAngleRad)).toFloat(),
                        center.y + (activeRadius * sin(activeAngleRad)).toFloat(),
                    )
                    if (animatedActiveNeedle > 0.005f || speedState.isRunning) {
                        val orbColor = if (isUploading) uploadColor else cyanGlow
                        drawCircle(
                            color = orbColor.copy(alpha = 0.35f),
                            radius = 11.dp.toPx(),
                            center = tipOffset,
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 5.dp.toPx(),
                            center = tipOffset,
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = when {
                            isUploading -> Icons.Filled.ArrowUpward
                            speedState.phase == SpeedTestPhase.MEASURING_DOWNLOAD -> Icons.Filled.ArrowDownward
                            else -> Icons.Filled.Speed
                        },
                        contentDescription = null,
                        tint = if (isUploading) uploadColor else primaryColor,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = when {
                            speedState.phase == SpeedTestPhase.MEASURING_PING ->
                                speedState.pingMs?.let { String.format(Locale.US, "%.0f ms", it) } ?: "..."
                            speedState.downloadMbps != null || speedState.uploadMbps != null ->
                                String.format(Locale.US, "%.1f", animatedDisplayMbps.toDouble())
                            else -> "--"
                        },
                        style = MaterialTheme.typography.displaySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("speed_gauge_value"),
                    )
                    Text(
                        text = activeDirectionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Dual ring legend showing Download (outer) and Upload (inner) real-time readout
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(cyanGlow),
                    )
                    Text(
                        text = "DL ${speedState.downloadMbps?.let { String.format(Locale.US, "%.1f", it) } ?: "--"} Mbps",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(uploadColor),
                    )
                    Text(
                        text = "UL ${speedState.uploadMbps?.let { String.format(Locale.US, "%.1f", it) } ?: "--"} Mbps",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                    )
                }
            }

            if (speedState.isRunning) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { speedState.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                    )
                    Text(
                        text = "${speedState.phase.label} · ${speedState.endpointLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else if (speedState.phase == SpeedTestPhase.FAILED && speedState.errorMessage != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = statusColors.dangerContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = speedState.errorMessage,
                        color = statusColors.danger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(12.dp)
                            .testTag("speed_test_error_banner"),
                    )
                }
            } else {
                Text(
                    text = speedState.lastMeasuredAtMs?.let { ts ->
                        "Last measured ${measuredTimeFmt.format(Date(ts))} via ${speedState.endpointLabel}"
                    } ?: "Tap Start Speed Test to measure live download, upload, ping & jitter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (speedState.isRunning) {
                OutlinedButton(
                    onClick = onCancelSpeedTest,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = statusColors.danger),
                    border = BorderStroke(1.dp, statusColors.danger),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("cancel_speed_test_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Stop Speed Test")
                }
            } else {
                Button(
                    onClick = onRunSpeedTest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("run_speed_test_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (speedState.lastMeasuredAtMs == null) "Start Speed Test" else "Run Speed Test Again")
                }
            }
        }
    }
}

@Composable
private fun MetricsGridCard(speedState: LiveSpeedState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricTile(
                icon = Icons.Filled.ArrowDownward,
                label = "Download",
                value = speedState.downloadMbps?.let { String.format(Locale.US, "%.2f Mbps", it) } ?: "--",
                accent = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .weight(1f)
                    .testTag("metric_download_tile"),
            )
            MetricTile(
                icon = Icons.Filled.ArrowUpward,
                label = "Upload",
                value = speedState.uploadMbps?.let { String.format(Locale.US, "%.2f Mbps", it) } ?: "--",
                accent = MaterialTheme.colorScheme.secondary,
                modifier = Modifier
                    .weight(1f)
                    .testTag("metric_upload_tile"),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricTile(
                icon = Icons.Filled.NetworkPing,
                label = "Ping",
                value = speedState.pingMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "--",
                accent = LocalStatusColors.current.healthy,
                modifier = Modifier
                    .weight(1f)
                    .testTag("metric_ping_tile"),
            )
            MetricTile(
                icon = Icons.Filled.Waves,
                label = "Jitter",
                value = speedState.jitterMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "--",
                accent = LocalStatusColors.current.warning,
                modifier = Modifier
                    .weight(1f)
                    .testTag("metric_jitter_tile"),
            )
        }
    }
}

@Composable
private fun MetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun RecentSpeedHistorySection(
    recentHistory: List<SpeedTestResultEntity>,
    onOpenHistory: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Recent Speed History", style = MaterialTheme.typography.titleSmall)
                }
                TextButton(
                    onClick = onOpenHistory,
                    modifier = Modifier.testTag("open_speed_history_button"),
                ) {
                    Text("View All")
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }

            if (recentHistory.isEmpty()) {
                Text(
                    text = "No saved measurements yet. Tap Start Speed Test above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                recentHistory.take(2).forEach { item ->
                    SpeedHistoryRowCompact(item)
                }
            }
        }
    }
}

@Composable
private fun SpeedHistoryRowCompact(item: SpeedTestResultEntity) {
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = String.format(
                        Locale.US,
                        "↓ %.1f Mbps · ↑ %.1f Mbps",
                        item.downloadMbps,
                        item.uploadMbps,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                )
                Text(
                    text = "${item.transportLabel} · ${fmt.format(Date(item.timestampMs))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = String.format(Locale.US, "%.0f ms", item.pingMs),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun GuestAccountPromptCard(onOpenAccount: () -> Unit) {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("Save Speed History Locally", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Sign in to save Speed History or unlock Remote Control.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalButton(
                onClick = onOpenAccount,
                modifier = Modifier.testTag("guest_sign_in_cta"),
            ) {
                Text("Accounts")
            }
        }
    }
}
