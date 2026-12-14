package com.example.core.network

import com.example.core.data.AppPreferences
import com.example.core.firebase.OnlineDeviceNode
import com.example.core.firebase.RealtimePresenceSync
import com.example.core.model.ActiveTransportKind
import com.example.core.model.ConnectionMode
import com.example.core.model.ConnectionState
import com.example.core.model.DevicePlatform
import com.example.core.model.HybridConnectionDiagnostics
import com.example.core.model.HybridConnectionQuality
import com.example.core.model.TrustDuration
import com.example.core.security.DeviceCryptoIdentity
import com.example.core.webrtc.HybridWebRtcEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

fun interface LanReachabilityChecker {
    suspend fun isReachable(host: String, port: Int, timeoutMs: Int): Boolean
}

class DefaultLanReachabilityChecker : LanReachabilityChecker {
    override suspend fun isReachable(host: String, port: Int, timeoutMs: Int): Boolean {
        if (host.isBlank() || port !in 1..65535) return false
        return withContext(Dispatchers.IO) {
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                }
                true
            }.getOrDefault(false)
        }
    }
}

class HybridConnectionManager(
    private val client: WiFiLinkClient,
    private val webRtcEngine: HybridWebRtcEngine,
    private val networkMonitor: LanNetworkMonitor,
    private val realtimePresenceSync: RealtimePresenceSync,
    private val lanChecker: LanReachabilityChecker = DefaultLanReachabilityChecker(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectGuard = SessionSingleFlightGuard()

    private val _selectedMode = MutableStateFlow(ConnectionMode.AUTO)
    val selectedMode: StateFlow<ConnectionMode> = _selectedMode.asStateFlow()

    private val _diagnostics = MutableStateFlow(HybridConnectionDiagnostics())
    val diagnostics: StateFlow<HybridConnectionDiagnostics> = _diagnostics.asStateFlow()

    private var activeTargetNode: OnlineDeviceNode? = null
    private var lastNetworkLabel: String = ""
    private var fallbackWatchJob: Job? = null

    init {
        scope.launch {
            combine(
                _selectedMode,
                client.state,
                webRtcEngine.controllerSessionActive,
                webRtcEngine.iceState,
                webRtcEngine.latencyMs,
            ) { mode, connState, webRtcActive, ice, webrtcRtt ->
                val netDiag = networkMonitor.diagnostics.value
                val netType = when {
                    !netDiag.isInternetAvailable && !netDiag.isWifiOrLanConnected -> "OFFLINE"
                    netDiag.transportLabel.contains("Cellular", ignoreCase = true) -> "CELLULAR"
                    netDiag.transportLabel.contains("Ethernet", ignoreCase = true) -> "ETHERNET"
                    netDiag.transportLabel.contains("Wi-Fi", ignoreCase = true) -> "WIFI"
                    else -> "UNKNOWN"
                }
                val isExt = client.hasExternalSession() || webRtcActive
                val transport = when {
                    connState is ConnectionState.Connected && isExt -> ActiveTransportKind.ONLINE_WEBRTC
                    connState is ConnectionState.Connected -> ActiveTransportKind.LAN_MTLS
                    else -> ActiveTransportKind.NONE
                }
                val rtt = when {
                    isExt && webrtcRtt > 0 -> webrtcRtt
                    connState is ConnectionState.Connected && connState.metrics.rttMs > 0 -> connState.metrics.rttMs
                    else -> -1L
                }
                val qual = when {
                    transport == ActiveTransportKind.NONE -> HybridConnectionQuality.OFFLINE
                    rtt in 1L..59L -> HybridConnectionQuality.EXCELLENT
                    rtt in 60L..149L -> HybridConnectionQuality.GOOD
                    rtt in 150L..349L -> HybridConnectionQuality.FAIR
                    rtt >= 350L -> HybridConnectionQuality.POOR
                    else -> webRtcEngine.connectionQuality.value.takeIf { isExt } ?: HybridConnectionQuality.GOOD
                }
                val targetName = (connState as? ConnectionState.Connected)?.metrics?.peerName
                    ?: activeTargetNode?.deviceName
                val targetId = (connState as? ConnectionState.Connected)?.metrics?.peerId
                    ?: activeTargetNode?.deviceId

                val prev = _diagnostics.value
                val candidate = HybridConnectionDiagnostics(
                    selectedMode = mode,
                    activeTransport = transport,
                    isConnected = connState is ConnectionState.Connected,
                    isFallbackInProgress = prev.isFallbackInProgress,
                    iceState = ice,
                    quality = qual,
                    latencyMs = rtt,
                    networkType = netType,
                    targetDeviceId = targetId,
                    targetDeviceName = targetName,
                    usingTurnRelay = webRtcEngine.usingTurnRelay.value,
                    rtdbActive = realtimePresenceSync.isRtdbActive.value,
                    lastSyncEpochMs = prev.lastSyncEpochMs,
                    statusDetail = when (connState) {
                        is ConnectionState.Connected -> "${transport.label} · ${qual.label}"
                        is ConnectionState.Connecting -> "Connecting to ${connState.peerName}..."
                        is ConnectionState.Reconnecting -> "Reconnecting (${connState.reason})..."
                        is ConnectionState.Error -> connState.message
                        else -> webRtcEngine.statusDetail.value
                    },
                )
                candidate
            }.collect { diag ->
                if (diag != _diagnostics.value) {
                    _diagnostics.value = diag.copy(lastSyncEpochMs = System.currentTimeMillis())
                }
            }
        }

        // Handle Wi-Fi <-> Cellular transitions smoothly
        scope.launch {
            networkMonitor.diagnostics.collect { netDiag ->
                val currentLabel = "${netDiag.transportLabel}:${netDiag.isInternetAvailable}"
                if (lastNetworkLabel.isNotEmpty() && lastNetworkLabel != currentLabel) {
                    if (webRtcEngine.controllerSessionActive.value || webRtcEngine.hostSessionActive.value) {
                        webRtcEngine.restartIce()
                    }
                }
                lastNetworkLabel = currentLabel
            }
        }
    }

    fun setConnectionMode(mode: ConnectionMode) {
        _selectedMode.value = mode
    }

    suspend fun connectHybrid(
        node: OnlineDeviceNode,
        userId: String,
        identity: DeviceCryptoIdentity,
        localDeviceName: String,
        localPlatform: DevicePlatform,
        preferences: AppPreferences,
        accountDisplayName: String?,
        accountEmail: String?,
        accountMobile: String?,
        modeOverride: ConnectionMode? = null,
        onStatusMessage: (String) -> Unit = {},
        onAuditLog: (eventType: String, transport: String, details: String) -> Unit = { _, _, _ -> },
    ) {
        val targetKey = "hybrid:${node.deviceId}"
        if (!connectGuard.tryAcquire(targetKey)) {
            if (connectGuard.currentTarget() == targetKey) return
            disconnectHybrid("Switching hybrid target")
            if (!connectGuard.tryAcquire(targetKey)) return
        }

        val effectiveMode = modeOverride ?: preferences.connectionMode
        _selectedMode.value = effectiveMode
        activeTargetNode = node

        try {
            if (node.revoked) {
                onStatusMessage("Device ${node.deviceName} is revoked. Approve pairing again before connecting.")
                return
            }
            if (!node.pairingApproved) {
                onStatusMessage("Device ${node.deviceName} is awaiting pairing approval.")
                return
            }

            fallbackWatchJob?.cancel()
            val canTryLan = effectiveMode != ConnectionMode.ONLINE_ONLY &&
                node.localIp.isNotBlank() &&
                node.hostPort in 1..65535 &&
                networkMonitor.readiness.value.isWifiOrLanConnected

            if (effectiveMode == ConnectionMode.LAN_ONLY) {
                if (!canTryLan) {
                    onStatusMessage("LAN Only mode: ${node.deviceName} is not reachable on your local Wi-Fi network.")
                    return
                }
                val reachable = lanChecker.isReachable(node.localIp, node.hostPort, timeoutMs = 1_800)
                if (!reachable) {
                    onStatusMessage("LAN Only mode: TCP/TLS port ${node.hostPort} on ${node.localIp} did not respond.")
                    return
                }
                startLanConnection(
                    node = node,
                    identity = identity,
                    localDeviceName = localDeviceName,
                    localPlatform = localPlatform,
                    preferences = preferences,
                    accountDisplayName = accountDisplayName,
                    accountEmail = accountEmail,
                    accountMobile = accountMobile,
                )
                onStatusMessage("Connected via LAN Only to ${node.deviceName}")
                onAuditLog("SESSION_LAN_CONNECT", "LAN_MTLS", "Connected to ${node.deviceName} on ${node.localIp}:${node.hostPort}")
                return
            }

            if (effectiveMode == ConnectionMode.AUTO && canTryLan) {
                _diagnostics.value = _diagnostics.value.copy(
                    isFallbackInProgress = false,
                    statusDetail = "Checking direct LAN path to ${node.localIp}...",
                )
                val lanReachable = lanChecker.isReachable(node.localIp, node.hostPort, timeoutMs = 1_500)
                if (lanReachable) {
                    startLanConnection(
                        node = node,
                        identity = identity,
                        localDeviceName = localDeviceName,
                        localPlatform = localPlatform,
                        preferences = preferences,
                        accountDisplayName = accountDisplayName,
                        accountEmail = accountEmail,
                        accountMobile = accountMobile,
                    )
                    onStatusMessage("Auto Mode selected Direct LAN for ${node.deviceName}")
                    onAuditLog("SESSION_LAN_CONNECT", "LAN_MTLS", "Auto Mode connected directly over LAN to ${node.deviceName}")
                    watchLanForOnlineFallback(
                        node = node,
                        userId = userId,
                        identity = identity,
                        preferences = preferences,
                        onStatusMessage = onStatusMessage,
                        onAuditLog = onAuditLog,
                    )
                    return
                }
            }

            // Fall back cleanly to Online WebRTC mode (or ONLINE_ONLY mode)
            startOnlineWebRtc(
                node = node,
                userId = userId,
                identity = identity,
                preferences = preferences,
                isFallback = effectiveMode == ConnectionMode.AUTO,
                onStatusMessage = onStatusMessage,
                onAuditLog = onAuditLog,
            )
        } finally {
            connectGuard.release(targetKey)
        }
    }

    private fun startLanConnection(
        node: OnlineDeviceNode,
        identity: DeviceCryptoIdentity,
        localDeviceName: String,
        localPlatform: DevicePlatform,
        preferences: AppPreferences,
        accountDisplayName: String?,
        accountEmail: String?,
        accountMobile: String?,
    ) {
        if (webRtcEngine.controllerSessionActive.value) {
            webRtcEngine.stopControllerSession("Switching to LAN mTLS")
        }
        client.connect(
            identity = identity,
            localDeviceName = localDeviceName,
            localPlatform = localPlatform,
            qualityPreset = preferences.streamQualityPreset,
            target = WiFiLinkClient.TargetSpec(
                peerId = node.deviceId,
                peerName = node.deviceName,
                platform = node.platformEnum(),
                host = node.localIp,
                port = node.hostPort,
                expectedFingerprint = node.fingerprint.takeIf { it.isNotBlank() },
                pinCode = null,
                trustDuration = TrustDuration.UNTIL_REVOKED,
            ),
            localAccountName = accountDisplayName,
            localAccountEmail = accountEmail,
            localAccountMobile = accountMobile,
        )
    }

    private fun watchLanForOnlineFallback(
        node: OnlineDeviceNode,
        userId: String,
        identity: DeviceCryptoIdentity,
        preferences: AppPreferences,
        onStatusMessage: (String) -> Unit,
        onAuditLog: (String, String, String) -> Unit,
    ) {
        fallbackWatchJob?.cancel()
        fallbackWatchJob = scope.launch {
            client.state.collect { st ->
                if (_selectedMode.value != ConnectionMode.AUTO) return@collect
                if (activeTargetNode?.deviceId != node.deviceId) return@collect
                val shouldFallback = (st is ConnectionState.Reconnecting && st.attempt >= 2) ||
                    (st is ConnectionState.Error && st.recoverable)
                if (shouldFallback && networkMonitor.diagnostics.value.isInternetAvailable) {
                    fallbackWatchJob?.cancel()
                    client.disconnect("Falling back from LAN to Online WebRTC", clearTarget = true)
                    startOnlineWebRtc(
                        node = node,
                        userId = userId,
                        identity = identity,
                        preferences = preferences,
                        isFallback = true,
                        onStatusMessage = onStatusMessage,
                        onAuditLog = onAuditLog,
                    )
                }
            }
        }
    }

    private fun startOnlineWebRtc(
        node: OnlineDeviceNode,
        userId: String,
        identity: DeviceCryptoIdentity,
        preferences: AppPreferences,
        isFallback: Boolean,
        onStatusMessage: (String) -> Unit,
        onAuditLog: (String, String, String) -> Unit,
    ) {
        _diagnostics.value = _diagnostics.value.copy(
            isFallbackInProgress = isFallback,
            statusDetail = if (isFallback) {
                "LAN unreachable — connecting Online via WebRTC..."
            } else {
                "Connecting Online via WebRTC to ${node.deviceName}..."
            },
        )
        webRtcEngine.startControllerSession(
            userId = userId,
            parentDeviceId = identity.peerId,
            targetDeviceId = node.deviceId,
            targetDeviceName = node.deviceName,
            targetPlatform = node.platformEnum(),
            targetFingerprint = node.fingerprint,
            qualityPreset = preferences.streamQualityPreset,
            turnUrl = preferences.turnServerUrl,
            turnUsername = preferences.turnUsername,
            turnCredential = preferences.turnCredential,
            onSessionConnected = {
                _diagnostics.value = _diagnostics.value.copy(isFallbackInProgress = false)
                onStatusMessage("Connected Online via WebRTC to ${node.deviceName}")
                onAuditLog("SESSION_ONLINE_CONNECT", "ONLINE_WEBRTC", "Connected over Internet WebRTC to ${node.deviceName}")
            },
            onSessionFailed = { err ->
                _diagnostics.value = _diagnostics.value.copy(isFallbackInProgress = false, statusDetail = err)
                onStatusMessage(err)
                onAuditLog("SESSION_ONLINE_FAILED", "ONLINE_WEBRTC", "WebRTC failed for ${node.deviceName}: $err")
            },
        )
    }

    fun disconnectHybrid(reason: String = "Disconnected by user") {
        fallbackWatchJob?.cancel()
        fallbackWatchJob = null
        activeTargetNode = null
        if (webRtcEngine.controllerSessionActive.value || webRtcEngine.controllerTargetDeviceId.value != null) {
            webRtcEngine.stopControllerSession(reason)
        }
        client.disconnect(reason, clearTarget = true)
    }
}
