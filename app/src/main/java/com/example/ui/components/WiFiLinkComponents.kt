package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.controller.QrCodeAnalyzer
import com.example.core.model.DevicePlatform
import com.example.core.model.IncomingPairingRequest
import com.example.core.model.ManualTargetParseResult
import com.example.core.model.ManualTargetParser
import com.example.core.model.TrustDuration
import com.example.core.model.TrustStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStatusColors
import java.util.concurrent.Executors

fun platformIcon(platform: DevicePlatform): ImageVector = when (platform) {
    DevicePlatform.ANDROID_PHONE -> Icons.Filled.PhoneAndroid
    DevicePlatform.ANDROID_TABLET -> Icons.Filled.TabletAndroid
    DevicePlatform.ANDROID_DEX -> Icons.Filled.DesktopWindows
    DevicePlatform.DESKTOP -> Icons.Filled.Computer
}

@Composable
fun StatusBadge(
    text: String,
    textColor: Color,
    containerColor: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun TrustStatusBadge(trustStatus: TrustStatus, expiresAtMs: Long?) {
    val statusColors = LocalStatusColors.current
    when (trustStatus) {
        TrustStatus.TRUSTED_ACTIVE -> {
            val suffix = formatRemainingTrust(expiresAtMs)
            StatusBadge(
                text = "Trusted · $suffix",
                textColor = statusColors.healthy,
                containerColor = statusColors.healthyContainer,
                icon = Icons.Filled.VerifiedUser,
            )
        }
        TrustStatus.TRUST_EXPIRED -> {
            StatusBadge(
                text = "Trust Expired",
                textColor = statusColors.warning,
                containerColor = statusColors.warningContainer,
                icon = Icons.Filled.Warning,
            )
        }
        TrustStatus.REVOKED -> {
            StatusBadge(
                text = "Revoked",
                textColor = statusColors.danger,
                containerColor = statusColors.dangerContainer,
            )
        }
        TrustStatus.UNTRUSTED -> {
            StatusBadge(
                text = "Pairing Required",
                textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                icon = Icons.Filled.Lock,
            )
        }
    }
}

fun formatRemainingTrust(expiresAtMs: Long?, nowMs: Long = System.currentTimeMillis()): String {
    if (expiresAtMs == null) return "Infinite"
    val diff = expiresAtMs - nowMs
    if (diff <= 0L) return "Expired"
    val minutes = diff / 60_000L
    val hours = minutes / 60L
    val days = hours / 24L
    return when {
        days >= 1 -> "${days}d left"
        hours >= 1 -> "${hours}h left"
        else -> "${minutes.coerceAtLeast(1)}m left"
    }
}

@Composable
fun PairingPinDialog(
    peerName: String,
    host: String,
    fingerprint: String,
    errorMessage: String?,
    defaultDuration: TrustDuration,
    onSubmit: (pin: String, duration: TrustDuration) -> Unit,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Security, contentDescription = null) },
        title = { Text("Pair with $peerName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Verify the 6-digit PIN shown on $peerName ($host) and confirm its TLS fingerprint.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "SHA-256: ${fingerprint.take(29)}…",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                OutlinedTextField(
                    value = pin,
                    onValueChange = { input ->
                        if (input.length <= 6 && input.all(Char::isDigit)) pin = input
                    },
                    label = { Text("6-Digit Host PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = errorMessage != null,
                    supportingText = errorMessage?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pairing_pin_input"),
                )
                Text(
                    text = "Access Duration: Infinite (Until Revoked)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(pin, TrustDuration.UNTIL_REVOKED) },
                enabled = pin.length == 6,
                modifier = Modifier.testTag("submit_pairing_pin_button"),
            ) {
                Text("Verify & Pair")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun IncomingPairingApprovalDialog(
    request: IncomingPairingRequest,
    defaultDuration: TrustDuration,
    onApprove: (TrustDuration) -> Unit,
    onDeny: () -> Unit,
) {
    val statusColors = LocalStatusColors.current

    AlertDialog(
        onDismissRequest = onDeny,
        icon = {
            Icon(
                imageVector = platformIcon(request.platform),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Incoming Connection Request") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${request.peerName} (${request.platform.label}) at ${request.remoteAddress} wants to pair and control this device.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (request.pinMatched) {
                    StatusBadge(
                        text = "6-Digit PIN Verified",
                        textColor = statusColors.healthy,
                        containerColor = statusColors.healthyContainer,
                        icon = Icons.Filled.VerifiedUser,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Fingerprint:\n${request.fingerprint}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Text(
                    text = "Trusted Access: Infinite (Until Revoked)",
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColors.healthy,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onApprove(TrustDuration.UNTIL_REVOKED) },
                modifier = Modifier.testTag("approve_pairing_button"),
            ) {
                Text("Approve Device")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDeny,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = statusColors.danger),
                border = BorderStroke(1.dp, statusColors.danger),
                modifier = Modifier.testTag("deny_pairing_button"),
            ) {
                Text("Deny")
            }
        },
    )
}

@Composable
fun ManualConnectDialog(
    defaultDuration: TrustDuration,
    onConnect: (host: String, port: Int, pin: String?, duration: TrustDuration) -> Unit,
    onDismiss: () -> Unit,
) {
    var host by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("49152") }
    var pin by remember { mutableStateOf("") }
    val parsedTarget = remember(host, portText) { ManualTargetParser.parse(host, portText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Direct PC / LAN Connect") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Host IP, IP:Port, URL, or Pairing Link") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_host_input"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { if (it.all(Char::isDigit)) portText = it },
                        label = { Text("Port (49152 / 3000)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                        label = { Text("6-Digit PIN (optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1.3f),
                    )
                }
                Text(
                    text = "Access Window: Infinite (No Expiration)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (parsedTarget) {
                        is ManualTargetParseResult.QrUri -> {
                            onConnect(parsedTarget.rawUri, ManualTargetParser.DEFAULT_TLS_PORT, pin.takeIf { it.length == 6 }, TrustDuration.UNTIL_REVOKED)
                        }
                        is ManualTargetParseResult.HostPort -> {
                            onConnect(parsedTarget.host, parsedTarget.port, pin.takeIf { it.length == 6 }, TrustDuration.UNTIL_REVOKED)
                        }
                        ManualTargetParseResult.Invalid -> Unit
                    }
                },
                enabled = parsedTarget !is ManualTargetParseResult.Invalid,
                modifier = Modifier.testTag("manual_connect_submit"),
            ) {
                Text("Connect")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun QrScannerDialog(
    defaultDuration: TrustDuration,
    onQrScanned: (rawUri: String, duration: TrustDuration) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var manualUri by remember { mutableStateOf("") }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.QrCodeScanner, contentDescription = null) },
        title = { Text("Scan Host Pairing QR") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hasCameraPermission) {
                    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
                    DisposableEffect(Unit) {
                        onDispose { cameraExecutor.shutdown() }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp)),
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                val previewView = PreviewView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                }
                                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                                providerFuture.addListener(
                                    {
                                        runCatching {
                                            val provider = providerFuture.get()
                                            val preview = Preview.Builder().build().also {
                                                it.surfaceProvider = previewView.surfaceProvider
                                            }
                                            val analysis = ImageAnalysis.Builder()
                                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                                .build()
                                                .also {
                                                    it.setAnalyzer(
                                                        cameraExecutor,
                                                        QrCodeAnalyzer { raw ->
                                                            onQrScanned(raw, TrustDuration.UNTIL_REVOKED)
                                                        },
                                                    )
                                                }
                                            provider.unbindAll()
                                            provider.bindToLifecycle(
                                                lifecycleOwner,
                                                CameraSelector.DEFAULT_BACK_CAMERA,
                                                preview,
                                                analysis,
                                            )
                                        }
                                    },
                                    ContextCompat.getMainExecutor(ctx),
                                )
                                previewView
                            },
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Camera permission is optional. Grant camera access to scan QR codes, or paste a pairing link / use 6-digit PIN.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedButton(
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            ) {
                                Text("Enable Camera")
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = manualUri,
                    onValueChange = { manualUri = it },
                    label = { Text("Or paste wifilink://pair? link") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Access Duration: Infinite (Until Revoked)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onQrScanned(manualUri, TrustDuration.UNTIL_REVOKED) },
                enabled = manualUri.startsWith("wifilink://pair?"),
            ) {
                Text("Pair Link")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
