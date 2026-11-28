package com.example.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.WiFiLinkApplication
import com.example.core.data.AppPreferences
import com.example.core.data.AuthResult
import com.example.core.data.ConnectionHistoryEntity
import com.example.core.data.SpeedTestResultEntity
import com.example.core.data.TrustedPeerEntity
import com.example.core.model.AccountRole
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AudioRecordingItem
import com.example.core.model.AudioSourceMode
import com.example.core.model.AuthenticatedUser
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.FileTransferProgress
import com.example.core.model.IncomingPairingRequest
import com.example.core.model.InstalledAppSummary
import com.example.core.model.LiveSpeedState
import com.example.core.model.NetworkDiagnosticsInfo
import com.example.core.model.NetworkReadiness
import com.example.core.model.PairingQrPayload
import com.example.core.model.PermissionSetupSummary
import com.example.core.model.RemoteAudioState
import com.example.core.model.RemoteFileAction
import com.example.core.model.RemoteFileEntry
import com.example.core.model.SpeedTestPhase
import com.example.core.model.StreamQualityPreset
import com.example.core.model.SystemActionType
import com.example.core.model.ThemePreference
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.core.model.TrustStatus
import com.example.core.model.WiFiLinkPermissionKind
import com.example.core.network.HostSessionInfo
import com.example.core.network.WiFiLinkClient
import com.example.core.security.DeviceCryptoIdentity
import com.example.host.AccessibilityBridge
import com.example.host.DeviceManagementHelper
import com.example.host.HostForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class WiFiLinkViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    val container = (application as WiFiLinkApplication).container

    private val _identity = MutableStateFlow<DeviceCryptoIdentity?>(null)
    val identity: StateFlow<DeviceCryptoIdentity?> = _identity.asStateFlow()

    val currentUser: StateFlow<AuthenticatedUser?> = container.authRepository.currentUser

    val accountRole: StateFlow<AccountRole> = currentUser
        .map { it?.role ?: AccountRole.LOGGED_OUT }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AccountRole.LOGGED_OUT)

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _authNotice = MutableStateFlow<String?>(null)
    val authNotice: StateFlow<String?> = _authNotice.asStateFlow()

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    val isAndroidKeystoreActive: Boolean = container.authSecurityManager.isAndroidKeystoreActive()

    val permissionSummary: StateFlow<PermissionSetupSummary> = container.permissionStatusMonitor.summary

    val preferences: StateFlow<AppPreferences> = container.preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AppPreferences(deviceName = "WiFiLink Device"),
        )

    val networkReadiness: StateFlow<NetworkReadiness> = container.lanNetworkMonitor.readiness
    val networkDiagnostics: StateFlow<NetworkDiagnosticsInfo> = container.lanNetworkMonitor.diagnostics

    private val _liveSpeedState = MutableStateFlow(LiveSpeedState())
    val liveSpeedState: StateFlow<LiveSpeedState> = _liveSpeedState.asStateFlow()
    private var speedTestJob: Job? = null

    val speedHistory: StateFlow<List<SpeedTestResultEntity>> = currentUser
        .flatMapLatest { user ->
            if (user != null && user.canAccessSpeedHistory) {
                container.speedHistoryRepository.observeForUser(user.username)
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val connectionHistory: StateFlow<List<ConnectionHistoryEntity>> = currentUser
        .flatMapLatest { user ->
            if (user?.canAccessRemoteControl == true) {
                container.connectionHistoryRepository.history
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val trustedPeers: StateFlow<List<TrustedPeerEntity>> = currentUser
        .flatMapLatest { user ->
            if (user?.canAccessRemoteControl == true) {
                container.trustedPeerRepository.allPeers
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    val discoveredPeers: StateFlow<List<DiscoveredPeer>> = combine(
        container.nsdDiscoveryManager.peers,
        trustedPeers,
        currentUser,
    ) { livePeers, stored, user ->
        if (user?.canAccessRemoteControl != true) {
            emptyList()
        } else {
            val storedById = stored.associateBy { it.peerId }
            livePeers.map { peer ->
                val saved = storedById[peer.peerId]
                val status = if (saved != null && saved.fingerprint.equals(peer.fingerprint, ignoreCase = true)) {
                    container.trustedPeerRepository.evaluateTrustStatus(saved)
                } else {
                    TrustStatus.UNTRUSTED
                }
                peer.copy(
                    trustStatus = status,
                    trustExpiresAtMs = saved?.expiresAtMs,
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    val isDiscovering: StateFlow<Boolean> = container.nsdDiscoveryManager.isDiscovering
    val connectionState: StateFlow<ConnectionState> = container.client.state
    val activeRemoteApp: StateFlow<ActiveAppInfo?> = container.client.activeRemoteApp
    val localActiveApp: StateFlow<ActiveAppInfo?> = container.activeAppMonitor.activeApp
    val remoteFileList: StateFlow<ControlMessage.FileListResponse?> = container.client.remoteFileList
    val remoteFilePreview: StateFlow<ControlMessage.FilePreviewResponse?> = container.client.remoteFilePreview
    val remoteInstalledApps: StateFlow<List<InstalledAppSummary>> = container.client.remoteInstalledApps
    val fileTransferState: StateFlow<FileTransferProgress?> = container.client.fileTransferState

    private val _localBatteryPercent = MutableStateFlow(DeviceManagementHelper.readBatteryPercent(appContext))
    val localBatteryPercent: StateFlow<Int?> = _localBatteryPercent.asStateFlow()

    private val _localFileList = MutableStateFlow(
        ControlMessage.FileListResponse(relativePath = "", entries = emptyList()),
    )
    val localFileList: StateFlow<ControlMessage.FileListResponse> = _localFileList.asStateFlow()

    private val _localFilePreview = MutableStateFlow<ControlMessage.FilePreviewResponse?>(null)
    val localFilePreview: StateFlow<ControlMessage.FilePreviewResponse?> = _localFilePreview.asStateFlow()

    private val _localInstalledApps = MutableStateFlow<List<InstalledAppSummary>>(emptyList())
    val localInstalledApps: StateFlow<List<InstalledAppSummary>> = _localInstalledApps.asStateFlow()

    private val _identityChangeWarning = MutableStateFlow<String?>(null)
    val identityChangeWarning: StateFlow<String?> = _identityChangeWarning.asStateFlow()

    private val _remoteWorkspaceActive = MutableStateFlow(false)
    private val manuallyDisconnectedPeerIds = mutableSetOf<String>()
    private var lastAutoReconnectAttemptPeerId: String? = null
    private var lastAutoReconnectAttemptMs: Long = 0L

    val hostDiscoverable: StateFlow<Boolean> = container.hostDiscoverable

    private val _hostPin = MutableStateFlow(container.server.currentPin())
    val hostPin: StateFlow<String> = _hostPin.asStateFlow()

    val hostPort: StateFlow<Int?> = container.server.listeningPort
    val hostActiveClient: StateFlow<HostSessionInfo?> = container.server.activeClient
    val incomingPairingRequest: StateFlow<IncomingPairingRequest?> = container.server.pendingPairing
    val isSharingScreen: StateFlow<Boolean> = HostForegroundService.isSharingScreen
    val isStreamingAudio: StateFlow<Boolean> = HostForegroundService.isStreamingAudio
    val needsFreshProjectionConsent: StateFlow<Boolean> = HostForegroundService.needsFreshProjectionConsent
    val isAccessibilityEnabled: StateFlow<Boolean> = AccessibilityBridge.isServiceEnabled
    val remoteAudioState: StateFlow<RemoteAudioState> = container.remoteAudioEngine.state
    val audioRecordings: StateFlow<List<AudioRecordingItem>> = container.remoteAudioEngine.recordings
    val playingAudioPath: StateFlow<String?> = container.remoteAudioEngine.playingPath

    private val _touchMode = MutableStateFlow(TouchControlMode.DIRECT_TOUCH)
    val touchMode: StateFlow<TouchControlMode> = _touchMode.asStateFlow()

    val hostPairingQrUri: StateFlow<String?> = combine(
        _identity,
        preferences,
        networkReadiness,
        hostPort,
        _hostPin,
    ) { id, prefs, net, port, pin ->
        if (id == null || port == null || net.localIpAddress == null) null
        else {
            PairingQrPayload(
                peerId = id.peerId,
                deviceName = prefs.deviceName,
                platform = container.lanNetworkMonitor.detectLocalPlatform(),
                host = net.localIpAddress,
                port = port,
                fingerprint = id.fingerprint,
                pin = pin,
            ).toUriString()
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        // Start passive network monitor and initial persisted permission status check.
        // Never start mDNS discovery, pairing, or remote-control sessions at app launch.
        container.lanNetworkMonitor.start()
        viewModelScope.launch {
            container.authRepository.restorePersistedSession()
            container.permissionStatusMonitor.recheckPermissions()
            val id = container.preferencesRepository.getOrCreateIdentity()
            container.cachedPeerId = id.peerId
            _identity.value = id
        }
        viewModelScope.launch {
            preferences.collect { prefs ->
                _touchMode.value = prefs.defaultTouchMode
            }
        }
        container.client.configureFileTransfer(
            downloadDestinationFactory = { fileName, mimeType ->
                DeviceManagementHelper.createTransferDestination(
                    context = appContext,
                    destinationDirPath = _localFileList.value.relativePath,
                    fileName = fileName,
                    mimeType = mimeType,
                    treeUriString = preferences.value.localStorageTreeUri,
                )
            },
            onLocalFileSaved = {
                refreshLocalFiles(_localFileList.value.relativePath)
            },
        )
        // Recheck permissions automatically whenever accessibility/screen-share states change
        viewModelScope.launch {
            combine(isAccessibilityEnabled, isSharingScreen) { acc, share -> acc to share }
                .collect {
                    container.permissionStatusMonitor.recheckPermissions()
                }
        }
        // Recheck permissions automatically whenever connecting or reconnecting
        viewModelScope.launch {
            connectionState.collect { state ->
                if (state is ConnectionState.Connecting ||
                    state is ConnectionState.Connected ||
                    state is ConnectionState.Reconnecting
                ) {
                    container.permissionStatusMonitor.recheckPermissions()
                }
            }
        }
        // Auto-start Host Mode whenever all required permissions are granted (no target account required),
        // and auto-start Controller mDNS/UDP discovery when signed into an Advanced Account.
        viewModelScope.launch {
            combine(
                currentUser,
                preferences,
                networkReadiness,
                _identity,
                permissionSummary,
            ) { values ->
                val user = values[0] as AuthenticatedUser?
                val prefs = values[1] as AppPreferences
                val net = values[2] as NetworkReadiness
                val id = values[3] as DeviceCryptoIdentity?
                val perms = values[4] as PermissionSetupSummary
                Quint(user, prefs, net, id, perms)
            }.collect { (user, prefs, net, id, perms) ->
                if (!perms.allRequiredPermissionsGranted) {
                    container.server.setAutoAcceptSameLan(false)
                    if (hostDiscoverable.value || isDiscovering.value) {
                        stopAllRemoteControlSessions("Required permissions inactive")
                    }
                    return@collect
                }

                // Target Host Mode: requires all permissions + Wi-Fi/Hotspot; does NOT require an account on target device
                container.server.setAutoAcceptSameLan(prefs.autoConnectSameLan)
                if (net.isWifiOrLanConnected && prefs.autoStartHostOnAdvancedLogin && id != null && !hostDiscoverable.value) {
                    toggleHostDiscoverable(true)
                }

                // Controller Discovery: strictly requires Advanced Account on the controlling device
                if (user?.canAccessRemoteControl == true) {
                    if (net.isWifiOrLanConnected && !isDiscovering.value) {
                        container.nsdDiscoveryManager.startDiscovery()
                    }
                } else if (isDiscovering.value || connectionState.value !is ConnectionState.Idle) {
                    stopControllerSessionsOnly("Controller account inactive")
                }
            }
        }
        // Recover mDNS / UDP discovery & trusted connection when Wi-Fi or Hotspot restores
        viewModelScope.launch {
            var previousWifi = networkReadiness.value.isWifiOrLanConnected
            networkReadiness.collect { readiness ->
                val nowWifi = readiness.isWifiOrLanConnected
                if (!previousWifi && nowWifi) {
                    val refreshed = container.permissionStatusMonitor.recheckPermissions()
                    if (refreshed.allRequiredPermissionsGranted) {
                        if (preferences.value.autoStartHostOnAdvancedLogin && _identity.value != null && !hostDiscoverable.value) {
                            toggleHostDiscoverable(true)
                        }
                        if (isAdvancedAuthorized()) {
                            container.nsdDiscoveryManager.startDiscovery()
                            val currentConn = connectionState.value
                            if (currentConn is ConnectionState.Error && currentConn.recoverable) {
                                reconnectNow()
                            }
                        }
                    }
                }
                previousWifi = nowWifi
            }
        }
        // Same Wi-Fi / Hotspot Auto-Connect & Auto-Reconnect for Advanced Accounts (no manual connect required)
        viewModelScope.launch {
            combine(
                currentUser,
                preferences,
                networkReadiness,
                container.nsdDiscoveryManager.peers,
                trustedPeers,
                connectionState,
                permissionSummary,
            ) { values ->
                val user = values[0] as AuthenticatedUser?
                val prefs = values[1] as AppPreferences
                val net = values[2] as NetworkReadiness
                @Suppress("UNCHECKED_CAST")
                val livePeers = values[3] as List<DiscoveredPeer>
                @Suppress("UNCHECKED_CAST")
                val stored = values[4] as List<TrustedPeerEntity>
                val conn = values[5] as ConnectionState
                val perms = values[6] as PermissionSetupSummary

                if (user?.canAccessRemoteControl != true || !net.isWifiOrLanConnected || !perms.allRequiredPermissionsGranted) {
                    return@combine null
                }

                // Check for identity/fingerprint changes on any known peer
                val storedById = stored.associateBy { it.peerId }
                val changedPeer = livePeers.firstOrNull { peer ->
                    val saved = storedById[peer.peerId]
                    saved != null && !saved.isRevoked &&
                        peer.fingerprint.isNotBlank() &&
                        !saved.fingerprint.equals(peer.fingerprint, ignoreCase = true)
                }
                if (changedPeer != null) {
                    _identityChangeWarning.value =
                        "Security alert: ${changedPeer.deviceName}'s TLS certificate fingerprint changed. Manual re-verification required."
                }

                if (!prefs.autoReconnectTrusted || !prefs.autoConnectSameLan || conn !is ConnectionState.Idle) {
                    return@combine null
                }

                // Prefer already-trusted active peers first, then any same-LAN/hotspot WiFiLink peer not explicitly disconnected/revoked
                val trustedLive = livePeers.firstOrNull { peer ->
                    val saved = storedById[peer.peerId] ?: return@firstOrNull false
                    peer.peerId !in manuallyDisconnectedPeerIds &&
                        saved.fingerprint.equals(peer.fingerprint, ignoreCase = true) &&
                        container.trustedPeerRepository.evaluateTrustStatus(saved) == TrustStatus.TRUSTED_ACTIVE
                }
                if (trustedLive != null) {
                    return@combine AutoConnectTarget.Live(trustedLive)
                }

                val anyLanPeer = livePeers.firstOrNull { peer ->
                    val saved = storedById[peer.peerId]
                    val isExplicitlyRevoked = saved?.isRevoked == true &&
                        saved.fingerprint.equals(peer.fingerprint, ignoreCase = true)
                    peer.peerId !in manuallyDisconnectedPeerIds && !isExplicitlyRevoked
                }
                if (anyLanPeer != null) {
                    return@combine AutoConnectTarget.Live(anyLanPeer)
                }

                val savedFallback = stored.firstOrNull { saved ->
                    saved.peerId !in manuallyDisconnectedPeerIds &&
                        container.trustedPeerRepository.evaluateTrustStatus(saved) == TrustStatus.TRUSTED_ACTIVE &&
                        saved.lastHost.isNotBlank() &&
                        saved.lastPort in 1..65535
                }
                savedFallback?.let { AutoConnectTarget.Saved(it) }
            }.collect { candidate ->
                if (candidate != null) {
                    val peerId = when (candidate) {
                        is AutoConnectTarget.Live -> candidate.peer.peerId
                        is AutoConnectTarget.Saved -> candidate.entity.peerId
                    }
                    val now = System.currentTimeMillis()
                    val cooldown = if (candidate is AutoConnectTarget.Live) 8_000L else 15_000L
                    val recentlyTried = lastAutoReconnectAttemptPeerId == peerId &&
                        (now - lastAutoReconnectAttemptMs) < cooldown
                    if (!recentlyTried) {
                        lastAutoReconnectAttemptPeerId = peerId
                        lastAutoReconnectAttemptMs = now
                        when (candidate) {
                            is AutoConnectTarget.Live -> connectToPeer(candidate.peer)
                            is AutoConnectTarget.Saved -> connectToTrustedPeer(candidate.entity)
                        }
                    }
                }
            }
        }
        // Poll UsageStats fallback every 1.5s while Host has an active controller connected & refresh battery
        viewModelScope.launch(Dispatchers.IO) {
            var tick = 0
            while (isActive) {
                delay(1_500L)
                tick++
                if (tick % 6 == 0) {
                    _localBatteryPercent.value = DeviceManagementHelper.readBatteryPercent(appContext)
                }
                if (hostActiveClient.value != null || hostDiscoverable.value) {
                    val hasUsageAccess = permissionSummary.value
                        .stateFor(WiFiLinkPermissionKind.USAGE_STATS)?.isGranted == true
                    container.activeAppMonitor.pollUsageStatsIfPermitted(
                        hasUsageAccess = hasUsageAccess,
                        isAccessibilityEnabled = isAccessibilityEnabled.value,
                    )
                }
            }
        }
    }

    private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    private sealed interface AutoConnectTarget {
        data class Live(val peer: DiscoveredPeer) : AutoConnectTarget
        data class Saved(val entity: TrustedPeerEntity) : AutoConnectTarget
    }

    // region Permission Setup & Monitoring

    fun recheckPermissions() {
        viewModelScope.launch {
            container.permissionStatusMonitor.recheckPermissions()
        }
    }

    fun markPermissionSetupCompleted() {
        viewModelScope.launch {
            container.permissionStatusMonitor.markSetupCompleted()
        }
    }

    fun dismissPermissionRevocations() {
        viewModelScope.launch {
            container.permissionStatusMonitor.acknowledgeRevocations()
        }
    }

    fun setAutoReconnectTrusted(enabled: Boolean) {
        if (!isAdvancedAuthorized()) return
        container.server.setAutoAcceptSameLan(enabled)
        viewModelScope.launch {
            container.preferencesRepository.setAutoReconnectTrusted(enabled)
        }
    }

    fun clearIdentityChangeWarning() {
        _identityChangeWarning.value = null
    }

    fun setRemoteWorkspaceActive(active: Boolean) {
        _remoteWorkspaceActive.value = active
        if (active && isAdvancedAuthorized()) {
            recheckPermissions()
            container.lanNetworkMonitor.refresh()
            if (networkReadiness.value.isWifiOrLanConnected) {
                container.nsdDiscoveryManager.triggerScanBurst()
                if (preferences.value.autoStartHostOnAdvancedLogin && !hostDiscoverable.value) {
                    toggleHostDiscoverable(true)
                }
            }
        }
    }

    // endregion

    // region Internet Speed & Diagnostics

    fun refreshNetwork() {
        container.lanNetworkMonitor.refresh()
    }

    fun runSpeedTest() {
        if (speedTestJob?.isActive == true) return
        container.lanNetworkMonitor.refresh()
        val diagnostics = container.lanNetworkMonitor.diagnostics.value
        val baseUrl = preferences.value.speedTestBaseUrl

        if (!diagnostics.isInternetAvailable && baseUrl.startsWith("https://")) {
            _liveSpeedState.value = LiveSpeedState(
                phase = SpeedTestPhase.FAILED,
                progress = 0f,
                endpointLabel = baseUrl.removePrefix("https://").removePrefix("http://"),
                errorMessage = "No active internet connection detected. Connect to Wi-Fi or cellular data and retry.",
            )
            return
        }

        speedTestJob = viewModelScope.launch {
            container.internetSpeedTester.runSpeedTest(baseUrl).collect { state ->
                _liveSpeedState.value = state
                if (state.phase == SpeedTestPhase.COMPLETED) {
                    val user = currentUser.value
                    val dl = state.downloadMbps
                    val ul = state.uploadMbps
                    val ping = state.pingMs
                    val jitter = state.jitterMs
                    if (user != null && user.canAccessSpeedHistory &&
                        dl != null && ul != null && ping != null && jitter != null
                    ) {
                        container.speedHistoryRepository.recordResult(
                            username = user.username,
                            downloadMbps = dl,
                            uploadMbps = ul,
                            pingMs = ping,
                            jitterMs = jitter,
                            transportLabel = container.lanNetworkMonitor.diagnostics.value.transportLabel,
                            endpointLabel = state.endpointLabel,
                        )
                    }
                }
            }
        }
    }

    fun cancelSpeedTest() {
        speedTestJob?.cancel()
        speedTestJob = null
        _liveSpeedState.value = _liveSpeedState.value.copy(
            phase = SpeedTestPhase.IDLE,
            progress = 0f,
            errorMessage = null,
        )
    }

    fun clearSpeedHistory() {
        val user = currentUser.value ?: return
        if (!user.canAccessSpeedHistory) return
        viewModelScope.launch {
            container.speedHistoryRepository.clearForUser(user.username)
        }
    }

    fun setSpeedTestBaseUrl(url: String) {
        viewModelScope.launch {
            container.preferencesRepository.setSpeedTestBaseUrl(url)
        }
    }

    // endregion

    // region Two-Level Local Account Auth

    fun clearAuthFeedback() {
        _authError.value = null
        _authNotice.value = null
    }

    fun validateActivationCode(code: String): Boolean {
        val valid = container.authRepository.validateActivationCode(code)
        _authError.value = if (valid) null else "Invalid activation code. Check your code and try again."
        return valid
    }

    fun registerNormal(username: String, password: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            _authNotice.value = null
            when (val res = container.authRepository.registerNormal(username, password)) {
                is AuthResult.Success -> {
                    _authNotice.value = "Normal Account \"${res.user.username}\" created on this device."
                }
                is AuthResult.Error -> {
                    _authError.value = res.message
                }
            }
            _authBusy.value = false
        }
    }

    fun loginNormal(username: String, password: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            _authNotice.value = null
            when (val res = container.authRepository.loginNormal(username, password)) {
                is AuthResult.Success -> {
                    _authNotice.value = "Signed in as ${res.user.username} (Normal Account)."
                }
                is AuthResult.Error -> {
                    _authError.value = res.message
                }
            }
            _authBusy.value = false
        }
    }

    fun registerAdvanced(activationCode: String, username: String, password: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            _authNotice.value = null
            when (val res = container.authRepository.registerAdvanced(activationCode, username, password)) {
                is AuthResult.Success -> {
                    _authNotice.value = "Advanced Account \"${res.user.username}\" created. Remote Control unlocked."
                }
                is AuthResult.Error -> {
                    _authError.value = res.message
                }
            }
            _authBusy.value = false
        }
    }

    fun loginAdvanced(username: String, password: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            _authNotice.value = null
            when (val res = container.authRepository.loginAdvanced(username, password)) {
                is AuthResult.Success -> {
                    _authNotice.value = "Signed in as ${res.user.username} (Advanced Account). Remote Control unlocked."
                }
                is AuthResult.Error -> {
                    _authError.value = res.message
                }
            }
            _authBusy.value = false
        }
    }

    fun logout() {
        _remoteWorkspaceActive.value = false
        manuallyDisconnectedPeerIds.clear()
        stopControllerSessionsOnly("Signed out of account")
        viewModelScope.launch {
            container.authRepository.logout()
            _authError.value = null
            _authNotice.value = "Signed out securely."
        }
    }

    // endregion

    // region Remote Control (Controller strictly guarded for AccountRole.ADVANCED; Host open when permitted)

    private fun isAdvancedAuthorized(): Boolean =
        currentUser.value?.canAccessRemoteControl == true

    private fun stopControllerSessionsOnly(reason: String) {
        container.remoteAudioEngine.resetRemoteSession()
        container.nsdDiscoveryManager.stopDiscovery()
        container.client.disconnect(reason)
    }

    private fun stopAllRemoteControlSessions(reason: String) {
        container.markHostStopped()
        container.remoteAudioEngine.resetRemoteSession()
        container.nsdDiscoveryManager.stopDiscovery()
        container.nsdDiscoveryManager.stopAdvertising()
        HostForegroundService.emergencyStop(appContext)
        container.client.disconnect(reason)
        container.server.stop()
    }

    fun startDiscovery() {
        if (!isAdvancedAuthorized()) return
        container.lanNetworkMonitor.refresh()
        container.nsdDiscoveryManager.triggerScanBurst()
    }

    fun stopDiscovery() {
        container.nsdDiscoveryManager.stopDiscovery()
    }

    fun connectToPeer(peer: DiscoveredPeer) {
        if (!isAdvancedAuthorized()) return
        manuallyDisconnectedPeerIds.remove(peer.peerId)
        val id = _identity.value ?: return
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        container.client.connect(
            identity = id,
            localDeviceName = prefs.deviceName,
            localPlatform = plat,
            qualityPreset = prefs.streamQualityPreset,
            target = WiFiLinkClient.TargetSpec(
                peerId = peer.peerId,
                peerName = peer.deviceName,
                platform = peer.platform,
                host = peer.host,
                port = peer.port,
                expectedFingerprint = peer.fingerprint.takeIf { it.isNotBlank() },
                pinCode = null,
                trustDuration = prefs.defaultTrustDuration,
            ),
        )
    }

    fun connectToTrustedPeer(entity: TrustedPeerEntity) {
        if (!isAdvancedAuthorized()) return
        manuallyDisconnectedPeerIds.remove(entity.peerId)
        val id = _identity.value ?: return
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        val liveMatch = discoveredPeers.value.firstOrNull { it.peerId == entity.peerId }
        val targetHost = liveMatch?.host ?: entity.lastHost
        val targetPort = liveMatch?.port ?: entity.lastPort
        val peerPlat = runCatching { DevicePlatform.valueOf(entity.platform) }
            .getOrDefault(DevicePlatform.ANDROID_PHONE)
        container.client.connect(
            identity = id,
            localDeviceName = prefs.deviceName,
            localPlatform = plat,
            qualityPreset = prefs.streamQualityPreset,
            target = WiFiLinkClient.TargetSpec(
                peerId = entity.peerId,
                peerName = entity.deviceName,
                platform = peerPlat,
                host = targetHost,
                port = targetPort,
                expectedFingerprint = entity.fingerprint,
                pinCode = null,
                trustDuration = prefs.defaultTrustDuration,
            ),
        )
    }

    fun connectFromQr(rawQr: String, trustDuration: TrustDuration): Boolean {
        if (!isAdvancedAuthorized()) return false
        val payload = PairingQrPayload.parse(rawQr) ?: return false
        manuallyDisconnectedPeerIds.remove(payload.peerId)
        val id = _identity.value ?: return false
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        container.client.connect(
            identity = id,
            localDeviceName = prefs.deviceName,
            localPlatform = plat,
            qualityPreset = prefs.streamQualityPreset,
            target = WiFiLinkClient.TargetSpec(
                peerId = payload.peerId,
                peerName = payload.deviceName,
                platform = payload.platform,
                host = payload.host,
                port = payload.port,
                expectedFingerprint = payload.fingerprint,
                pinCode = payload.pin,
                trustDuration = trustDuration,
            ),
        )
        return true
    }

    fun connectManual(host: String, port: Int, pinCode: String?, trustDuration: TrustDuration) {
        if (!isAdvancedAuthorized()) return
        val id = _identity.value ?: return
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        container.client.connect(
            identity = id,
            localDeviceName = prefs.deviceName,
            localPlatform = plat,
            qualityPreset = prefs.streamQualityPreset,
            target = WiFiLinkClient.TargetSpec(
                peerId = null,
                peerName = host,
                platform = DevicePlatform.DESKTOP,
                host = host.trim(),
                port = port,
                expectedFingerprint = null,
                pinCode = pinCode?.trim()?.takeIf { it.length == 6 },
                trustDuration = trustDuration,
            ),
        )
    }

    fun submitPairingPin(pinCode: String, trustDuration: TrustDuration) {
        if (!isAdvancedAuthorized()) return
        val id = _identity.value ?: return
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        container.client.submitPairingPin(
            identity = id,
            localDeviceName = prefs.deviceName,
            localPlatform = plat,
            qualityPreset = prefs.streamQualityPreset,
            pinCode = pinCode,
            trustDuration = trustDuration,
        )
    }

    fun reconnectNow() {
        if (!isAdvancedAuthorized()) return
        val id = _identity.value ?: return
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        recheckPermissions()
        container.client.reconnectNow(id, prefs.deviceName, plat, prefs.streamQualityPreset)
    }

    fun disconnectController() {
        val currentState = connectionState.value
        if (currentState is ConnectionState.Connected) {
            manuallyDisconnectedPeerIds.add(currentState.metrics.peerId)
        } else if (currentState is ConnectionState.PairingRequired) {
            manuallyDisconnectedPeerIds.add(currentState.peerId)
        }
        container.remoteAudioEngine.resetRemoteSession()
        container.client.disconnect()
    }

    fun sendRemoteInput(command: ControlMessage) {
        if (!isAdvancedAuthorized()) return
        container.client.sendCommand(command)
    }

    fun setTouchMode(mode: TouchControlMode) {
        _touchMode.value = mode
    }

    fun toggleHostDiscoverable(enable: Boolean) {
        if (enable) {
            if (!permissionSummary.value.allRequiredPermissionsGranted) return
            val id = _identity.value
            val prefs = preferences.value
            container.setHostDiscoverable(enable = true, identity = id, prefsOverride = prefs)
            _hostPin.value = container.server.currentPin()
            recheckPermissions()
        } else {
            container.setHostDiscoverable(enable = false)
        }
    }

    fun rotateHostPin() {
        _hostPin.value = container.server.rotatePin()
    }

    fun approveIncomingPairing(peerId: String, duration: TrustDuration) {
        container.server.approvePendingPairing(peerId, duration)
        _hostPin.value = container.server.currentPin()
    }

    fun denyIncomingPairing(peerId: String) {
        container.server.denyPendingPairing(peerId)
    }

    fun onMediaProjectionResult(resultCode: Int, data: Intent?) {
        if (data != null) {
            HostForegroundService.startScreenProjection(appContext, resultCode, data)
            recheckPermissions()
        }
    }

    fun stopScreenSharing() {
        HostForegroundService.stopScreenProjection(appContext)
    }

    fun triggerEmergencyStop() {
        container.markHostStopped()
        container.remoteAudioEngine.resetRemoteSession()
        HostForegroundService.emergencyStop(appContext)
        container.client.disconnect("Emergency stop triggered")
    }

    fun updatePeerTrustDuration(peerId: String, duration: TrustDuration) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.trustedPeerRepository.updateTrustDuration(peerId, duration)
        }
    }

    fun revokePeer(peerId: String) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.trustedPeerRepository.revokePeer(peerId)
            if (container.server.activeClient.value?.controllerPeerId == peerId) {
                container.server.disconnectActiveClient("Trust access revoked by Host", revoked = true)
            }
        }
    }

    fun deletePeer(peerId: String) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.trustedPeerRepository.deletePeer(peerId)
        }
    }

    fun clearConnectionHistory() {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.connectionHistoryRepository.clearAll()
        }
    }

    // endregion

    // region Preferences

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch { container.preferencesRepository.setThemePreference(theme) }
    }

    fun setDefaultTrustDuration(duration: TrustDuration) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch { container.preferencesRepository.setDefaultTrustDuration(duration) }
    }

    fun setStreamQualityPreset(preset: StreamQualityPreset) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.preferencesRepository.setStreamQualityPreset(preset)
            if (connectionState.value is ConnectionState.Connected) {
                container.client.sendCommand(
                    ControlMessage.StreamControl(
                        targetBitrateBps = preset.initialBitrateBps,
                        maxWidth = preset.maxWidth,
                        maxHeight = preset.maxHeight,
                    ),
                )
            }
        }
    }

    fun setDefaultTouchMode(mode: TouchControlMode) {
        if (!isAdvancedAuthorized()) return
        _touchMode.value = mode
        viewModelScope.launch { container.preferencesRepository.setDefaultTouchMode(mode) }
    }

    fun setDeviceName(name: String) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch { container.preferencesRepository.setDeviceName(name) }
    }

    fun setLocalStorageTreeUri(uriString: String?) {
        if (!isAdvancedAuthorized()) return
        container.cachedLocalStorageTreeUri = uriString
        viewModelScope.launch {
            container.preferencesRepository.setLocalStorageTreeUri(uriString)
            refreshLocalFiles("")
        }
    }

    fun refreshLocalFiles(relativePath: String = _localFileList.value.relativePath) {
        if (!isAdvancedAuthorized()) return
        val treeUri = preferences.value.localStorageTreeUri
        viewModelScope.launch(Dispatchers.IO) {
            _localFileList.value = DeviceManagementHelper.listFiles(appContext, relativePath, treeUri)
        }
    }

    fun refreshRemoteFiles(relativePath: String = remoteFileList.value?.relativePath ?: "") {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(ControlMessage.FileListRequest(relativePath))
        }
    }

    fun openFileEntry(isRemoteTab: Boolean, entry: RemoteFileEntry) {
        if (!isAdvancedAuthorized()) return
        if (entry.isDirectory) {
            if (isRemoteTab) refreshRemoteFiles(entry.relativePath) else refreshLocalFiles(entry.relativePath)
            return
        }
        val req = ControlMessage.FileActionRequest(
            action = RemoteFileAction.PREVIEW_TEXT,
            relativePath = entry.relativePath,
        )
        if (isRemoteTab) {
            if (connectionState.value is ConnectionState.Connected) {
                container.client.sendCommand(req)
            }
        } else {
            val treeUri = preferences.value.localStorageTreeUri
            viewModelScope.launch(Dispatchers.IO) {
                val (list, preview) = DeviceManagementHelper.performFileAction(appContext, req, treeUri)
                _localFileList.value = list
                _localFilePreview.value = preview
            }
        }
    }

    fun createManagedFolder(isRemoteTab: Boolean, currentPath: String, folderName: String) {
        if (!isAdvancedAuthorized() || folderName.isBlank()) return
        val req = ControlMessage.FileActionRequest(
            action = RemoteFileAction.CREATE_FOLDER,
            relativePath = currentPath,
            argument = folderName.trim(),
        )
        if (isRemoteTab) {
            if (connectionState.value is ConnectionState.Connected) {
                container.client.sendCommand(req)
            }
        } else {
            val treeUri = preferences.value.localStorageTreeUri
            viewModelScope.launch(Dispatchers.IO) {
                _localFileList.value = DeviceManagementHelper.performFileAction(appContext, req, treeUri).first
            }
        }
    }

    fun createManagedNote(isRemoteTab: Boolean, currentPath: String, fileName: String, content: String) {
        if (!isAdvancedAuthorized()) return
        val req = ControlMessage.FileActionRequest(
            action = RemoteFileAction.CREATE_NOTE,
            relativePath = currentPath,
            argument = "${fileName.trim()}\n$content",
        )
        if (isRemoteTab) {
            if (connectionState.value is ConnectionState.Connected) {
                container.client.sendCommand(req)
            }
        } else {
            val treeUri = preferences.value.localStorageTreeUri
            viewModelScope.launch(Dispatchers.IO) {
                _localFileList.value = DeviceManagementHelper.performFileAction(appContext, req, treeUri).first
            }
        }
    }

    fun deleteManagedFile(isRemoteTab: Boolean, relativePath: String) {
        if (!isAdvancedAuthorized()) return
        val req = ControlMessage.FileActionRequest(
            action = RemoteFileAction.DELETE,
            relativePath = relativePath,
        )
        if (isRemoteTab) {
            if (connectionState.value is ConnectionState.Connected) {
                container.client.sendCommand(req)
            }
        } else {
            val treeUri = preferences.value.localStorageTreeUri
            viewModelScope.launch(Dispatchers.IO) {
                _localFileList.value = DeviceManagementHelper.performFileAction(appContext, req, treeUri).first
            }
        }
    }

    fun uploadLocalEntryToRemote(entry: RemoteFileEntry, destinationDirPath: String) {
        if (!isAdvancedAuthorized() || entry.isDirectory) return
        val treeUri = preferences.value.localStorageTreeUri
        viewModelScope.launch(Dispatchers.IO) {
            val source = DeviceManagementHelper.openEntryInputStream(appContext, entry.relativePath, treeUri)
                ?: return@launch
            container.client.uploadFile(source, destinationDirPath)
        }
    }

    fun uploadPickedUriToRemote(uri: android.net.Uri, destinationDirPath: String) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch(Dispatchers.IO) {
            val source = DeviceManagementHelper.openPickedUriInputStream(appContext, uri)
                ?: return@launch
            container.client.uploadFile(source, destinationDirPath)
        }
    }

    fun downloadRemoteEntryToLocal(entry: RemoteFileEntry) {
        if (!isAdvancedAuthorized() || entry.isDirectory) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.requestDownload(entry.relativePath, entry.name)
        }
    }

    fun clearFilePreview() {
        _localFilePreview.value = null
        container.client.clearRemoteFilePreview()
    }

    fun clearFileTransferState() {
        container.client.clearFileTransferState()
    }

    fun refreshManagedApps() {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(ControlMessage.InstalledAppsRequest)
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                val hasUsage = permissionSummary.value
                    .stateFor(WiFiLinkPermissionKind.USAGE_STATS)?.isGranted == true
                _localInstalledApps.value = DeviceManagementHelper.listInstalledLauncherApps(appContext, hasUsage)
            }
        }
    }

    fun launchManagedApp(packageName: String) {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(ControlMessage.LaunchAppRequest(packageName))
        } else {
            DeviceManagementHelper.launchApp(appContext, packageName)
        }
    }

    fun updateScreenTimePolicy(
        dailyLimitMinutes: Int,
        downtimeEnabled: Boolean,
        blockedPackages: Set<String>,
    ) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.preferencesRepository.setScreenTimePolicy(
                dailyLimitMinutes = dailyLimitMinutes,
                downtimeEnabled = downtimeEnabled,
                blockedPackages = blockedPackages,
            )
            if (connectionState.value is ConnectionState.Connected) {
                container.client.sendCommand(
                    ControlMessage.ScreenTimePolicy(
                        dailyLimitMinutes = dailyLimitMinutes,
                        downtimeEnabled = downtimeEnabled,
                        blockedPackages = blockedPackages.toList(),
                    ),
                )
            }
        }
    }

    fun sendRemoteSystemAction(action: SystemActionType) {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(ControlMessage.InputSystemAction(action))
        }
    }

    fun toggleRealTimeAudio(
        enable: Boolean,
        source: AudioSourceMode = remoteAudioState.value.source,
    ) {
        if (!isAdvancedAuthorized()) return
        if (enable) {
            container.remoteAudioEngine.setListeningIntent(true, source)
            if (connectionState.value is ConnectionState.Connected) {
                container.client.sendCommand(ControlMessage.AudioStreamControl(enabled = true, source = source))
            }
        } else {
            if (remoteAudioState.value.isRecording && connectionState.value is ConnectionState.Connected) {
                container.remoteAudioEngine.stopRecording()
                refreshLocalFiles()
            }
            container.remoteAudioEngine.setListeningIntent(false, source)
            if (connectionState.value is ConnectionState.Connected) {
                container.client.sendCommand(ControlMessage.AudioStreamControl(enabled = false, source = source))
            }
        }
    }

    fun setAudioSourceMode(source: AudioSourceMode) {
        if (!isAdvancedAuthorized()) return
        container.remoteAudioEngine.setSource(source)
        if (remoteAudioState.value.isListening && connectionState.value is ConnectionState.Connected) {
            container.remoteAudioEngine.setListeningIntent(true, source)
            container.client.sendCommand(ControlMessage.AudioStreamControl(enabled = true, source = source))
        }
    }

    fun setRemoteAudioMuted(muted: Boolean) {
        if (!isAdvancedAuthorized()) return
        container.remoteAudioEngine.setMuted(muted)
    }

    fun toggleAudioRecording() {
        if (!isAdvancedAuthorized()) return
        if (remoteAudioState.value.isRecording) {
            container.remoteAudioEngine.stopRecording()
            refreshLocalFiles()
            return
        }
        if (connectionState.value is ConnectionState.Connected) {
            if (!remoteAudioState.value.isListening) {
                toggleRealTimeAudio(enable = true, source = remoteAudioState.value.source)
            }
            container.remoteAudioEngine.startStreamRecording()
        } else {
            container.remoteAudioEngine.startLocalMicRecording()
        }
    }

    fun refreshAudioRecordings() {
        if (!isAdvancedAuthorized()) return
        container.remoteAudioEngine.refreshRecordings()
    }

    fun togglePlayRecording(filePath: String) {
        if (!isAdvancedAuthorized()) return
        container.remoteAudioEngine.togglePlayRecording(filePath)
    }

    fun deleteAudioRecording(filePath: String) {
        if (!isAdvancedAuthorized()) return
        container.remoteAudioEngine.deleteRecording(filePath)
        refreshLocalFiles()
    }

    fun sendRecordingToRemote(item: AudioRecordingItem) {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value !is ConnectionState.Connected) return
        viewModelScope.launch(Dispatchers.IO) {
            val file = java.io.File(item.filePath)
            if (!file.exists()) return@launch
            val source = com.example.host.TransferSourceFile(
                fileName = item.name,
                totalBytes = file.length(),
                mimeType = "audio/wav",
                inputStream = file.inputStream(),
            )
            container.client.uploadFile(source, remoteFileList.value?.relativePath.orEmpty())
        }
    }

    // endregion

    override fun onCleared() {
        container.nsdDiscoveryManager.stopDiscovery()
        super.onCleared()
    }
}
