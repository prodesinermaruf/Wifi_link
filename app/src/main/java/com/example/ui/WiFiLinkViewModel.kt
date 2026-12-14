package com.example.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.WiFiLinkApplication
import com.example.core.data.AppPreferences
import com.example.core.data.AuthResult
import com.example.core.data.ConnectionHistoryEntity
import com.example.core.data.SpeedTestResultEntity
import com.example.core.data.TrustedPeerEntity
import com.example.core.firebase.AuditLogEntry
import com.example.core.firebase.DevicePhoneHelper
import com.example.core.firebase.FirebaseClientProvider
import com.example.core.firebase.GoogleAuthHelper
import com.example.core.firebase.OnlineAccountTier
import com.example.core.firebase.OnlineDeviceNode
import com.example.core.firebase.ParentalCommandAction
import com.example.core.firebase.UserAccountProfile
import com.example.core.model.AccountRole
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AudioRecordingItem
import com.example.core.model.AudioSourceMode
import com.example.core.model.AuthenticatedUser
import com.example.core.model.ConnectionMode
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DesktopProcessSummary
import com.example.core.model.DesktopWindowSummary
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.FileTransferProgress
import com.example.core.model.HybridConnectionDiagnostics
import com.example.core.model.HybridConnectionQuality
import com.example.core.model.IncomingPairingRequest
import com.example.core.model.InstalledAppSummary
import com.example.core.model.ParentalDeviceRole
import com.example.core.model.WindowControlAction
import com.example.core.model.LiveSpeedState
import com.example.core.model.ManualTargetParseResult
import com.example.core.model.ManualTargetParser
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
import com.google.firebase.auth.FirebaseUser
import org.webrtc.EglBase
import org.webrtc.VideoTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalCoroutinesApi::class)
class WiFiLinkViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    val container = (application as WiFiLinkApplication).container

    val identity: StateFlow<DeviceCryptoIdentity?> = container.identity

    val currentUser: StateFlow<AuthenticatedUser?> = container.authRepository.currentUser

    val savedAccounts: StateFlow<List<AuthenticatedUser>> = container.authRepository.savedAccounts
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val accountRole: StateFlow<AccountRole> = currentUser
        .map { it?.role ?: AccountRole.LOGGED_OUT }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AccountRole.LOGGED_OUT)

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _authNotice = MutableStateFlow<String?>(null)
    val authNotice: StateFlow<String?> = _authNotice.asStateFlow()

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    private val firebaseAuth = container.firebaseAuth
    private val firebaseUserFlow: StateFlow<FirebaseUser?> = container.firebaseUserFlow

    val firebaseUserProfile: StateFlow<UserAccountProfile?> = container.firebaseUserProfile

    val onlineDevices: StateFlow<List<OnlineDeviceNode>> = container.onlineDevices

    val globalDevices: StateFlow<List<OnlineDeviceNode>> = container.globalDevices

    val auditLogs: StateFlow<List<AuditLogEntry>> = container.auditLogs

    val hybridDiagnostics: StateFlow<HybridConnectionDiagnostics> = container.hybridConnectionManager.diagnostics
    val remoteWebRtcVideoTrack: StateFlow<VideoTrack?> = container.hybridWebRtcEngine.remoteVideoTrack

    fun getWebRtcEglContext(): EglBase.Context = container.hybridWebRtcEngine.getOrCreateEglContext()

    private val _onlineCommandBusy = MutableStateFlow(false)
    val onlineCommandBusy: StateFlow<Boolean> = _onlineCommandBusy.asStateFlow()

    private val _onlineStatusNotice = MutableStateFlow<String?>(null)
    val onlineStatusNotice: StateFlow<String?> = _onlineStatusNotice.asStateFlow()

    val isAndroidKeystoreActive: Boolean = container.authSecurityManager.isAndroidKeystoreActive()

    val permissionSummary: StateFlow<PermissionSetupSummary> = container.permissionStatusMonitor.summary

    val preferences: StateFlow<AppPreferences> = container.preferencesRepository.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AppPreferences(deviceName = "WiFiLink Device"),
        )

    val autofillMobileNumber: StateFlow<String> = combine(
        currentUser,
        firebaseUserProfile,
        savedAccounts,
        preferences,
    ) { user, profile, saved, prefs ->
        DevicePhoneHelper.resolveAutofillPhoneNumber(
            appContext,
            user?.mobileNumber,
            profile?.mobileNumber,
            *saved.map { it.mobileNumber }.toTypedArray(),
            prefs.lastMobileNumber,
        )
    }.flowOn(Dispatchers.IO).stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = "",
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
    val remoteSystemInfo: StateFlow<ControlMessage.SystemInfoResponse?> = container.client.remoteSystemInfo
    val remoteWindows: StateFlow<List<DesktopWindowSummary>> = container.client.remoteWindows
    val remoteProcesses: StateFlow<List<DesktopProcessSummary>> = container.client.remoteProcesses
    val remotePermissionPolicy: StateFlow<ControlMessage.PermissionPolicyStatus?> = container.client.remotePermissionPolicy
    val remoteCameraStatus: StateFlow<ControlMessage.CameraStreamStatus> = container.client.remoteCameraStatus
    val fileTransferState: StateFlow<FileTransferProgress?> = container.client.fileTransferState

    private val _openViewerEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val openViewerEvents: SharedFlow<Boolean> = _openViewerEvents.asSharedFlow()
    private var pendingAutoCameraTarget: Pair<String, Boolean>? = null

    private val _selectedMonitorIndex = MutableStateFlow(0)
    val selectedMonitorIndex: StateFlow<Int> = _selectedMonitorIndex.asStateFlow()

    val localBatteryPercent: StateFlow<Int?> = container.localBatteryPercent

    private val _localFileList = MutableStateFlow(
        ControlMessage.FileListResponse(relativePath = "", entries = emptyList()),
    )
    val localFileList: StateFlow<ControlMessage.FileListResponse> = _localFileList.asStateFlow()

    private val _localFilePreview = MutableStateFlow<ControlMessage.FilePreviewResponse?>(null)
    val localFilePreview: StateFlow<ControlMessage.FilePreviewResponse?> = _localFilePreview.asStateFlow()

    private val _localInstalledApps = MutableStateFlow<List<InstalledAppSummary>>(emptyList())
    val localInstalledApps: StateFlow<List<InstalledAppSummary>> = _localInstalledApps.asStateFlow()

    val identityChangeWarning: StateFlow<String?> = container.identityChangeWarning

    private val _remoteWorkspaceActive = MutableStateFlow(false)

    val hostDiscoverable: StateFlow<Boolean> = container.hostDiscoverable

    private val _hostPin = MutableStateFlow(container.server.currentPin())
    val hostPin: StateFlow<String> = _hostPin.asStateFlow()

    val hostPort: StateFlow<Int?> = container.server.listeningPort
    val hostActiveClient: StateFlow<HostSessionInfo?> = container.server.activeClient
    val hostConnectedClients: StateFlow<List<HostSessionInfo>> = container.server.connectedClients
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
        identity,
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
        viewModelScope.launch(Dispatchers.IO) {
            container.lanNetworkMonitor.start()
            container.authRepository.restorePersistedSession()
            container.tryAutoGrantAdminPermissions()
            container.permissionStatusMonitor.recheckPermissions()
            container.ensureIdentity()
        }
        container.onSyncFilesBookmarkRequested = { targetPath ->
            if (targetPath == "__SEARCH_APK__") {
                searchLocalFiles(".apk", "")
            } else {
                refreshLocalFiles(targetPath)
            }
        }
        viewModelScope.launch {
            preferences.collect { prefs ->
                _touchMode.value = prefs.defaultTouchMode
                container.hybridConnectionManager.setConnectionMode(prefs.connectionMode)
            }
        }
        viewModelScope.launch {
            firebaseUserProfile.collect { profile ->
                val phone = profile?.mobileNumber.orEmpty()
                if (FirebaseClientProvider.isValidMobileNumber(phone)) {
                    container.preferencesRepository.setLastMobileNumber(phone)
                }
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
        viewModelScope.launch(Dispatchers.IO) {
            combine(isAccessibilityEnabled, isSharingScreen) { acc, share -> acc to share }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    container.permissionStatusMonitor.recheckPermissions()
                }
        }
        // Recheck permissions on connection state transitions; reset remote audio on terminal error
        viewModelScope.launch(Dispatchers.IO) {
            connectionState
                .map { state ->
                    when (state) {
                        is ConnectionState.Connecting -> 1
                        is ConnectionState.Connected -> 2
                        is ConnectionState.Reconnecting -> 3
                        is ConnectionState.Error -> if (!state.recoverable) -1 else 0
                        else -> 0
                    }
                }
                .distinctUntilChanged()
                .collect { phaseCode ->
                    if (phaseCode in 1..3) {
                        container.permissionStatusMonitor.recheckPermissions()
                    } else if (phaseCode == -1) {
                        container.remoteAudioEngine.resetRemoteSession()
                    }
                }
        }
        viewModelScope.launch {
            connectionState.collect { state ->
                val pending = pendingAutoCameraTarget
                when (state) {
                    is ConnectionState.Connected -> {
                        if (pending != null && state.metrics.peerId == pending.first) {
                            pendingAutoCameraTarget = null
                            _openViewerEvents.tryEmit(false)
                            delay(150L)
                            if ((connectionState.value as? ConnectionState.Connected)?.metrics?.peerId == pending.first) {
                                container.client.sendCommand(
                                    ControlMessage.CameraStreamControl(
                                        enabled = true,
                                        useFrontCamera = pending.second,
                                    ),
                                )
                            }
                        }
                    }
                    is ConnectionState.Error -> {
                        if (!state.recoverable) {
                            pendingAutoCameraTarget = null
                        }
                    }
                    is ConnectionState.Idle -> {
                        pendingAutoCameraTarget = null
                    }
                    else -> Unit
                }
            }
        }
        // Auto-start Host Mode whenever Wi-Fi/LAN is active (does NOT block on Camera/Mic or UI),
        // and auto-start Controller mDNS/UDP discovery when signed into an Advanced Account.
        viewModelScope.launch {
            combine(
                currentUser,
                preferences,
                networkReadiness,
                identity,
            ) { user, prefs, net, id ->
                Quad(user, prefs, net, id)
            }.distinctUntilChanged().collect { (user, prefs, net, id) ->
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
                    container.permissionStatusMonitor.recheckPermissions()
                    if (preferences.value.autoStartHostOnAdvancedLogin && identity.value != null && !hostDiscoverable.value) {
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
                previousWifi = nowWifi
            }
        }
        // Online presence, RTDB, FCM token registration, WebRTC host listener & Parental command execution
        // run continuously inside WiFiLinkContainer so background auto-claim works even when MainActivity is closed.
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    // region Permission Setup & Monitoring

    fun recheckPermissions() {
        viewModelScope.launch(Dispatchers.IO) {
            container.tryAutoGrantAdminPermissions()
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
        container.clearIdentityChangeWarning()
    }

    @Volatile
    private var lastWorkspaceScanMs: Long = 0L

    fun setRemoteWorkspaceActive(active: Boolean) {
        val wasActive = _remoteWorkspaceActive.value
        _remoteWorkspaceActive.value = active
        if (active && !wasActive && isAdvancedAuthorized()) {
            val now = System.currentTimeMillis()
            if (now - lastWorkspaceScanMs >= 5_000L) {
                lastWorkspaceScanMs = now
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

    fun switchSavedAccount(username: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            _authNotice.value = null
            val previous = currentUser.value
            when (val res = container.authRepository.switchToSavedAccount(username)) {
                is AuthResult.Success -> {
                    val next = res.user
                    if (previous?.username != next.username) {
                        if (next.canAccessRemoteControl) {
                            container.remoteAudioEngine.resetRemoteSession()
                            container.client.disconnect("Switched account", clearTarget = false)
                            container.resetControllerReconnectStateForAccountSwitch()
                            if (networkReadiness.value.isWifiOrLanConnected) {
                                container.nsdDiscoveryManager.triggerScanBurst()
                            }
                        } else {
                            stopControllerSessionsOnly("Switched to Normal Account")
                        }
                    }
                    _authNotice.value = if (next.canAccessRemoteControl) {
                        "Switched to ${next.username} (Advanced Account)."
                    } else {
                        "Switched to ${next.username} (Normal Account)."
                    }
                }
                is AuthResult.Error -> {
                    _authError.value = res.message
                }
            }
            _authBusy.value = false
        }
    }

    fun deleteSavedAccount(username: String) {
        viewModelScope.launch {
            val wasActive = currentUser.value?.username.equals(username.trim(), ignoreCase = true)
            container.authRepository.deleteSavedAccount(username)
            if (wasActive) {
                _remoteWorkspaceActive.value = false
                container.clearManualDisconnects()
                stopControllerSessionsOnly("Active account removed")
            }
            _authError.value = null
            _authNotice.value = "Removed saved account \"${username.trim()}\"."
        }
    }

    fun setAuthBusy(busy: Boolean) {
        _authBusy.value = busy
    }

    fun onGoogleSignInError(message: String) {
        _authBusy.value = false
        _authError.value = message
    }

    fun clearOnlineStatusNotice() {
        _onlineStatusNotice.value = null
    }

    fun onFirebaseAutoSignInRestored(user: FirebaseUser) {
        viewModelScope.launch {
            val cleanEmail = FirebaseClientProvider.normalizeEmail(user.email) ?: return@launch
            val result = container.onlineParentalRepository.restoreOrCreateProfileIfMissing()
            result.onSuccess { profile ->
                val isAdv = profile.tierEnum() == OnlineAccountTier.ADVANCED &&
                    FirebaseClientProvider.isValidMobileNumber(profile.mobileNumber)
                val email = profile.email.ifBlank { cleanEmail }
                val isSuperAdmin = isAdv &&
                    profile.superAdminEnabled &&
                    FirebaseClientProvider.isBootstrappedSuperAdminEmail(email)
                if (FirebaseClientProvider.isValidMobileNumber(profile.mobileNumber)) {
                    container.preferencesRepository.setLastMobileNumber(profile.mobileNumber)
                }
                container.authRepository.setGoogleSessionUser(
                    firebaseUid = user.uid,
                    email = email,
                    displayName = profile.displayName.ifBlank { cleanEmail },
                    mobileNumber = profile.mobileNumber.takeIf { it.isNotBlank() },
                    role = if (isAdv) AccountRole.ADVANCED else AccountRole.NORMAL,
                    isSuperAdmin = isSuperAdmin,
                )
            }
        }
    }

    fun validateOnlineParentLoginInput(
        mobileNumberInput: String,
        parentPassInput: String,
    ): Boolean {
        _authError.value = null
        _authNotice.value = null
        val normalizedPhone = FirebaseClientProvider.normalizeMobileNumber(mobileNumberInput)
        if (!FirebaseClientProvider.isValidMobileNumber(normalizedPhone)) {
            _authError.value = "Enter a valid mobile number (7–16 digits) for Online Parent login."
            return false
        }
        if (parentPassInput.trim().isEmpty()) {
            _authError.value = "Enter the Online Parent Pass."
            return false
        }
        if (!container.authRepository.verifyOnlineParentPass(parentPassInput)) {
            _authError.value = "Incorrect Online Parent Pass."
            return false
        }
        return true
    }

    fun onFirebaseGoogleSignedIn(
        user: FirebaseUser,
        mobileNumberInput: String,
        requestedTier: OnlineAccountTier,
        advancedPasswordInput: String = "",
    ) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            _authNotice.value = null
            val cleanEmail = FirebaseClientProvider.normalizeEmail(user.email)
            if (cleanEmail == null) {
                _authError.value = "Google account did not provide a verified email address."
                _authBusy.value = false
                return@launch
            }
            val normalizedPhone = FirebaseClientProvider.normalizeMobileNumber(mobileNumberInput)
            if (requestedTier == OnlineAccountTier.ADVANCED &&
                !FirebaseClientProvider.isValidMobileNumber(normalizedPhone)
            ) {
                _authError.value = "Enter a valid mobile number (7–16 digits) for Online Parent login."
                _authBusy.value = false
                return@launch
            }
            if (requestedTier == OnlineAccountTier.ADVANCED) {
                if (advancedPasswordInput.trim().isEmpty()) {
                    _authError.value = "Enter the Online Parent Pass."
                    _authBusy.value = false
                    return@launch
                }
                if (!container.authRepository.verifyOnlineParentPass(advancedPasswordInput)) {
                    _authError.value = "Incorrect Online Parent Pass."
                    _authBusy.value = false
                    return@launch
                }
            }

            val result = container.onlineParentalRepository.upsertUserProfile(
                requestedTier = requestedTier,
                mobileNumberInput = normalizedPhone,
                displayNameOverride = user.displayName,
                advancedPasswordInput = advancedPasswordInput,
            )
            result.onSuccess { profile ->
                val isAdv = profile.tierEnum() == OnlineAccountTier.ADVANCED &&
                    FirebaseClientProvider.isValidMobileNumber(profile.mobileNumber)
                val role = if (isAdv) AccountRole.ADVANCED else AccountRole.NORMAL
                val resolvedEmail = profile.email.ifBlank { cleanEmail }
                val superAdminActive = isAdv &&
                    profile.superAdminEnabled &&
                    FirebaseClientProvider.isBootstrappedSuperAdminEmail(resolvedEmail)
                container.preferencesRepository.setDeviceRole(ParentalDeviceRole.PARENT)
                if (FirebaseClientProvider.isValidMobileNumber(profile.mobileNumber)) {
                    container.preferencesRepository.setLastMobileNumber(profile.mobileNumber)
                }
                container.authRepository.setGoogleSessionUser(
                    firebaseUid = user.uid,
                    email = resolvedEmail,
                    displayName = profile.displayName.ifBlank { cleanEmail },
                    mobileNumber = profile.mobileNumber.takeIf { it.isNotBlank() },
                    role = role,
                    isSuperAdmin = superAdminActive,
                )
                if (isAdv) {
                    container.syncAllPeersToFirebaseNow()
                }
                _authNotice.value = if (isAdv) {
                    "Signed in with Google ($cleanEmail), mobile ${profile.mobileNumber} & Online Parent Pass. Full Remote & Online Control unlocked."
                } else {
                    "Signed in with Google ($cleanEmail) as Normal Account. Enter Mobile + Online Parent Pass anytime for full Online Control."
                }
            }.onFailure { err ->
                _authError.value = err.localizedMessage ?: "Failed to sync Google account with Cloud Firestore."
            }
            _authBusy.value = false
        }
    }

    fun linkMobileNumberForAdvanced(
        mobileNumberInput: String,
        advancedPasswordInput: String,
    ) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            _authNotice.value = null
            if (advancedPasswordInput.trim().isEmpty()) {
                _authError.value = "Enter the Online Parent Pass to unlock Online Parent access."
                _authBusy.value = false
                return@launch
            }
            if (!container.authRepository.verifyOnlineParentPass(advancedPasswordInput)) {
                _authError.value = "Incorrect Online Parent Pass."
                _authBusy.value = false
                return@launch
            }
            val result = container.onlineParentalRepository.linkMobileToUpgradeAdvanced(
                mobileNumberInput = mobileNumberInput,
                advancedPasswordInput = advancedPasswordInput,
            )
            result.onSuccess { profile ->
                val superAdminActive = profile.superAdminEnabled &&
                    FirebaseClientProvider.isBootstrappedSuperAdminEmail(profile.email)
                container.preferencesRepository.setDeviceRole(ParentalDeviceRole.PARENT)
                if (FirebaseClientProvider.isValidMobileNumber(profile.mobileNumber)) {
                    container.preferencesRepository.setLastMobileNumber(profile.mobileNumber)
                }
                container.authRepository.setGoogleSessionUser(
                    firebaseUid = profile.userId,
                    email = profile.email,
                    displayName = profile.displayName.ifBlank { profile.email },
                    mobileNumber = profile.mobileNumber,
                    role = AccountRole.ADVANCED,
                    isSuperAdmin = superAdminActive,
                )
                container.syncAllPeersToFirebaseNow()
                _authNotice.value = "Mobile ${profile.mobileNumber} & Online Parent Pass verified! Full Online & LAN Control unlocked."
            }.onFailure { err ->
                _authError.value = err.localizedMessage ?: "Unable to unlock Online Parent access."
            }
            _authBusy.value = false
        }
    }

    fun unlockSuperAdmin(passwordInput: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            _authNotice.value = null
            when (val res = container.authRepository.unlockSuperAdmin(passwordInput)) {
                is AuthResult.Success -> {
                    container.onlineParentalRepository.setSuperAdminEnabled(true)
                    val synced = container.syncAllPeersToFirebaseNow()
                    if (networkReadiness.value.isWifiOrLanConnected) {
                        container.nsdDiscoveryManager.triggerScanBurst()
                    }
                    val actorId = identity.value?.peerId ?: "super_admin"
                    container.onlineParentalRepository.appendAuditLog(
                        eventType = "SUPER_ADMIN_UNLOCKED",
                        actorDeviceId = actorId,
                        transportMode = "SUPER_ADMIN",
                        details = "Super Admin Mode unlocked for ${res.user.username} ($synced peers synced)",
                    )
                    val msg = "Super Admin Mode unlocked! Full Online + Offline unified control active."
                    _authNotice.value = msg
                    _onlineStatusNotice.value = msg
                }
                is AuthResult.Error -> {
                    _authError.value = res.message
                    _onlineStatusNotice.value = res.message
                }
            }
            _authBusy.value = false
        }
    }

    fun lockSuperAdmin() {
        viewModelScope.launch {
            container.authRepository.lockSuperAdmin()
            container.onlineParentalRepository.setSuperAdminEnabled(false)
            val actorId = identity.value?.peerId ?: "super_admin"
            container.onlineParentalRepository.appendAuditLog(
                eventType = "SUPER_ADMIN_LOCKED",
                actorDeviceId = actorId,
                transportMode = "SUPER_ADMIN",
                details = "Super Admin Mode locked cleanly",
            )
            val msg = "Super Admin Mode locked."
            _authNotice.value = msg
            _onlineStatusNotice.value = msg
        }
    }

    fun syncAllDevicesToFirebaseNow() {
        viewModelScope.launch {
            _onlineCommandBusy.value = true
            val count = container.syncAllPeersToFirebaseNow()
            _onlineStatusNotice.value = if (count > 0) {
                "Synced $count LAN & offline devices to Cloud Firestore."
            } else {
                "No additional LAN or offline devices pending sync."
            }
            _onlineCommandBusy.value = false
        }
    }

    fun deleteSyncedCloudDevice(node: OnlineDeviceNode) {
        val user = currentUser.value ?: return
        if (user.role != AccountRole.ADVANCED) return
        val uid = firebaseAuth?.currentUser?.uid
        val isGlobalCrossUser = !node.userId.isBlank() && node.userId != uid
        if (isGlobalCrossUser && !user.canAccessSuperAdmin) {
            _onlineStatusNotice.value = "Super Admin privileges required to remove cross-account devices."
            return
        }
        viewModelScope.launch {
            _onlineCommandBusy.value = true
            val res = container.onlineParentalRepository.deleteSyncedDevice(
                deviceId = node.deviceId,
                targetUserIdOverride = node.userId.takeIf { it.isNotBlank() },
            )
            _onlineStatusNotice.value = res.fold(
                onSuccess = { "Removed ${node.deviceName} from Cloud synced devices." },
                onFailure = { it.localizedMessage ?: "Failed to remove ${node.deviceName}." },
            )
            _onlineCommandBusy.value = false
        }
    }

    fun sendOnlineParentalCommand(
        targetDevice: OnlineDeviceNode,
        action: ParentalCommandAction,
        dailyLimitMinutes: Int? = null,
    ) {
        val user = currentUser.value ?: return
        val isSuperAdmin = user.canAccessSuperAdmin
        if (user.role != AccountRole.ADVANCED || !user.isGoogleLinked) {
            _onlineStatusNotice.value = "Sign in with Google email + mobile number (Advanced) to send Online commands."
            return
        }
        val uid = firebaseAuth?.currentUser?.uid
        val targetOwnerUid = targetDevice.userId.ifBlank { uid.orEmpty() }
        val isCrossUser = targetOwnerUid.isNotBlank() && uid != null && targetOwnerUid != uid

        if (isCrossUser && !isSuperAdmin) {
            _onlineStatusNotice.value = "Super Admin Mode required to control other accounts' devices."
            return
        }

        val userEmail = FirebaseClientProvider.normalizeEmail(user.email)
        val targetEmail = FirebaseClientProvider.normalizeEmail(targetDevice.email)
        val userPhone = FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber)
        val targetPhone = FirebaseClientProvider.normalizeMobileNumber(targetDevice.mobileNumber)
        if (!isSuperAdmin && (userEmail == null || userEmail != targetEmail ||
                !FirebaseClientProvider.isValidMobileNumber(userPhone) || userPhone != targetPhone)
        ) {
            _onlineStatusNotice.value = "Account mismatch: Online commands require the exact same Google email and mobile number."
            return
        }

        val senderId = identity.value?.peerId ?: "controller"
        viewModelScope.launch {
            _onlineCommandBusy.value = true
            val res = if (isCrossUser || isSuperAdmin) {
                container.onlineParentalRepository.sendGlobalSuperAdminCommand(
                    targetUserId = targetOwnerUid,
                    targetDeviceId = targetDevice.deviceId,
                    senderDeviceId = senderId,
                    action = action,
                    payloadNote = "Super Admin (${preferences.value.deviceName})",
                    dailyLimitMinutes = dailyLimitMinutes,
                )
            } else {
                container.onlineParentalRepository.sendParentalCommand(
                    mobileNumber = userPhone,
                    senderDeviceId = senderId,
                    targetDeviceId = targetDevice.deviceId,
                    action = action,
                    payloadNote = "From ${preferences.value.deviceName}",
                    dailyLimitMinutes = dailyLimitMinutes,
                )
            }
            _onlineStatusNotice.value = res.fold(
                onSuccess = { "Sent ${action.label} to ${targetDevice.deviceName} via Cloud Firestore." },
                onFailure = { err -> err.localizedMessage ?: "Failed to send command to ${targetDevice.deviceName}." },
            )
            _onlineCommandBusy.value = false
        }
    }

    fun connectOnlineDeviceOnLan(node: OnlineDeviceNode) {
        val user = currentUser.value ?: return
        if (user.role != AccountRole.ADVANCED) return
        val isSuperAdmin = user.canAccessSuperAdmin
        val userEmail = FirebaseClientProvider.normalizeEmail(user.email)
        val nodeEmail = FirebaseClientProvider.normalizeEmail(node.email)
        val userPhone = FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber)
        val nodePhone = FirebaseClientProvider.normalizeMobileNumber(node.mobileNumber)
        if (!isSuperAdmin && userEmail != null && nodeEmail != null && userEmail != nodeEmail) {
            _onlineStatusNotice.value = "Account mismatch: Google email does not match ${node.deviceName}."
            return
        }
        if (!isSuperAdmin && FirebaseClientProvider.isValidMobileNumber(nodePhone) && userPhone != nodePhone) {
            _onlineStatusNotice.value = "Mobile number mismatch for ${node.deviceName}."
            return
        }
        if (node.localIp.isBlank() || node.hostPort !in 1..65535) {
            _onlineStatusNotice.value = "${node.deviceName} does not have an active LAN endpoint right now."
            return
        }
        val id = identity.value ?: return
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        container.markPeerConnectedManually(node.deviceId)
        container.client.connect(
            identity = id,
            localDeviceName = prefs.deviceName,
            localPlatform = plat,
            qualityPreset = prefs.streamQualityPreset,
            target = WiFiLinkClient.TargetSpec(
                peerId = node.deviceId,
                peerName = node.deviceName,
                platform = node.platformEnum(),
                host = node.localIp,
                port = node.hostPort,
                expectedFingerprint = node.fingerprint.takeIf { it.isNotBlank() },
                pinCode = null,
                trustDuration = prefs.defaultTrustDuration,
            ),
            localAccountName = user.username,
            localAccountEmail = user.email,
            localAccountMobile = user.mobileNumber,
        )
    }

    fun setConnectionMode(mode: ConnectionMode) {
        container.hybridConnectionManager.setConnectionMode(mode)
        viewModelScope.launch {
            container.preferencesRepository.setConnectionMode(mode)
        }
    }

    fun setParentalDeviceRole(role: ParentalDeviceRole) {
        viewModelScope.launch {
            container.preferencesRepository.setDeviceRole(role)
            val id = identity.value?.peerId
            if (!id.isNullOrBlank() && firebaseAuth?.currentUser != null) {
                container.onlineParentalRepository.appendAuditLog(
                    eventType = "ROLE_CHANGED",
                    actorDeviceId = id,
                    transportMode = "SYSTEM",
                    details = "Device role updated to ${role.label}",
                )
            }
        }
    }

    fun setTurnServerConfig(url: String, username: String, credential: String) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.preferencesRepository.setTurnServerConfig(url, username, credential)
            _onlineStatusNotice.value = "Updated ICE/TURN configuration securely on device."
        }
    }

    fun setCustomRtdbUrl(url: String) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.preferencesRepository.setCustomRtdbUrl(url)
            _onlineStatusNotice.value = if (url.isBlank()) {
                "Cleared custom Firebase Realtime Database URL."
            } else {
                "Updated Firebase Realtime Database URL."
            }
        }
    }

    fun restartHybridIce() {
        container.hybridWebRtcEngine.restartIce()
    }

    fun connectHybrid(node: OnlineDeviceNode, modeOverride: ConnectionMode? = null) {
        val user = currentUser.value ?: return
        if (user.role != AccountRole.ADVANCED || !user.isGoogleLinked) {
            _onlineStatusNotice.value = "Sign in with Google email + mobile number (Advanced) for Hybrid Remote Control."
            return
        }
        val uid = firebaseAuth?.currentUser?.uid ?: return
        val isSuperAdmin = user.canAccessSuperAdmin
        val userEmail = FirebaseClientProvider.normalizeEmail(user.email)
        val nodeEmail = FirebaseClientProvider.normalizeEmail(node.email)
        val userPhone = FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber)
        val nodePhone = FirebaseClientProvider.normalizeMobileNumber(node.mobileNumber)
        if (!isSuperAdmin && (userEmail == null || userEmail != nodeEmail ||
                !FirebaseClientProvider.isValidMobileNumber(userPhone) || userPhone != nodePhone)
        ) {
            _onlineStatusNotice.value = "Account mismatch: Hybrid access requires the same verified Google email & mobile number."
            return
        }
        val id = identity.value ?: return
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        container.markPeerConnectedManually(node.deviceId)
        val targetOwnerUid = node.userId.ifBlank { uid }
        viewModelScope.launch {
            container.hybridConnectionManager.connectHybrid(
                node = node,
                userId = targetOwnerUid,
                identity = id,
                localDeviceName = prefs.deviceName,
                localPlatform = plat,
                preferences = prefs,
                accountDisplayName = user.username,
                accountEmail = user.email,
                accountMobile = user.mobileNumber,
                modeOverride = modeOverride,
                onStatusMessage = { msg -> _onlineStatusNotice.value = msg },
                onAuditLog = { eventType, transport, details ->
                    viewModelScope.launch {
                        container.onlineParentalRepository.appendAuditLog(
                            eventType = eventType,
                            actorDeviceId = id.peerId,
                            targetDeviceId = node.deviceId,
                            transportMode = transport,
                            details = details,
                        )
                    }
                },
            )
        }
    }

    fun approveOnlineDevice(node: OnlineDeviceNode) {
        val user = currentUser.value ?: return
        if (!isAdvancedAuthorized()) return
        val actorId = identity.value?.peerId ?: "parent"
        val uid = firebaseAuth?.currentUser?.uid
        val targetOwnerUid = node.userId.ifBlank { uid.orEmpty() }
        val isCrossUser = targetOwnerUid.isNotBlank() && uid != null && targetOwnerUid != uid
        if (isCrossUser && !user.canAccessSuperAdmin) return
        viewModelScope.launch {
            _onlineCommandBusy.value = true
            val res = container.onlineParentalRepository.approveOrRevokeDevice(
                deviceId = node.deviceId,
                approved = true,
                revoked = false,
                targetUserIdOverride = targetOwnerUid,
            )
            res.onSuccess {
                container.onlineParentalRepository.appendAuditLog(
                    eventType = "PAIRING_APPROVED",
                    actorDeviceId = actorId,
                    targetDeviceId = node.deviceId,
                    transportMode = if (isCrossUser) "SUPER_ADMIN" else "CLOUD_FIRESTORE",
                    details = "Approved ${node.deviceName} for hybrid remote control",
                )
            }
            _onlineStatusNotice.value = res.fold(
                onSuccess = { "Approved pairing for ${node.deviceName}." },
                onFailure = { it.localizedMessage ?: "Failed to approve ${node.deviceName}." },
            )
            _onlineCommandBusy.value = false
        }
    }

    fun revokeOnlineDevice(node: OnlineDeviceNode) {
        val user = currentUser.value ?: return
        if (!isAdvancedAuthorized()) return
        val actorId = identity.value?.peerId ?: "parent"
        val uid = firebaseAuth?.currentUser?.uid
        val targetOwnerUid = node.userId.ifBlank { uid.orEmpty() }
        val isCrossUser = targetOwnerUid.isNotBlank() && uid != null && targetOwnerUid != uid
        if (isCrossUser && !user.canAccessSuperAdmin) return
        val userPhone = FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber)
        viewModelScope.launch {
            _onlineCommandBusy.value = true
            val res = container.onlineParentalRepository.approveOrRevokeDevice(
                deviceId = node.deviceId,
                approved = false,
                revoked = true,
                incrementCredentialVersion = true,
                targetUserIdOverride = targetOwnerUid,
            )
            res.onSuccess {
                if (isCrossUser || user.canAccessSuperAdmin) {
                    container.onlineParentalRepository.sendGlobalSuperAdminCommand(
                        targetUserId = targetOwnerUid,
                        targetDeviceId = node.deviceId,
                        senderDeviceId = actorId,
                        action = ParentalCommandAction.REVOKE_DEVICE,
                        payloadNote = "Revoked by Super Admin (${preferences.value.deviceName})",
                    )
                } else if (FirebaseClientProvider.isValidMobileNumber(userPhone)) {
                    container.onlineParentalRepository.sendParentalCommand(
                        mobileNumber = userPhone,
                        senderDeviceId = actorId,
                        targetDeviceId = node.deviceId,
                        action = ParentalCommandAction.REVOKE_DEVICE,
                        payloadNote = "Revoked from ${preferences.value.deviceName}",
                    )
                }
                if (hybridDiagnostics.value.targetDeviceId == node.deviceId) {
                    container.hybridConnectionManager.disconnectHybrid("Device revoked")
                }
                container.onlineParentalRepository.appendAuditLog(
                    eventType = "DEVICE_REVOKED",
                    actorDeviceId = actorId,
                    targetDeviceId = node.deviceId,
                    transportMode = if (isCrossUser) "SUPER_ADMIN" else "CLOUD_FIRESTORE",
                    details = "Revoked credentials (v${node.credentialVersion + 1}) for ${node.deviceName}",
                )
            }
            _onlineStatusNotice.value = res.fold(
                onSuccess = { "Revoked credentials & unlinked ${node.deviceName}." },
                onFailure = { it.localizedMessage ?: "Failed to revoke ${node.deviceName}." },
            )
            _onlineCommandBusy.value = false
        }
    }

    fun logout(credentialManager: CredentialManager? = null) {
        val wasGoogle = currentUser.value?.isGoogleLinked == true
        val deviceId = identity.value?.peerId
        _remoteWorkspaceActive.value = false
        container.clearManualDisconnects()
        container.realtimePresenceSync.stop()
        container.hybridWebRtcEngine.stopHostOfferListener()
        stopControllerSessionsOnly("Signed out of account")
        viewModelScope.launch {
            if (wasGoogle) {
                withTimeoutOrNull(1_200L) {
                    container.onlineParentalRepository.setSuperAdminEnabled(false)
                    if (!deviceId.isNullOrBlank()) {
                        container.onlineParentalRepository.markDeviceOffline(deviceId)
                    }
                }
            }
            container.authRepository.logout()
            if (wasGoogle) {
                GoogleAuthHelper.signOutGoogleAndFirebase(appContext, credentialManager)
            }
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
        container.hybridConnectionManager.disconnectHybrid(reason)
    }

    private fun stopAllRemoteControlSessions(reason: String) {
        container.markHostStopped()
        container.remoteAudioEngine.resetRemoteSession()
        container.nsdDiscoveryManager.stopDiscovery()
        container.nsdDiscoveryManager.stopAdvertising()
        container.hybridWebRtcEngine.stopHostSession(reason)
        HostForegroundService.emergencyStop(appContext)
        container.hybridConnectionManager.disconnectHybrid(reason)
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
        container.connectToPeer(peer)
    }

    fun connectToTrustedPeer(entity: TrustedPeerEntity) {
        if (!isAdvancedAuthorized()) return
        val liveMatch = discoveredPeers.value.firstOrNull { it.peerId == entity.peerId }
        container.connectToTrustedPeer(entity, liveMatch)
    }

    fun connectFromQr(rawQr: String, trustDuration: TrustDuration): Boolean {
        if (!isAdvancedAuthorized()) return false
        val payload = PairingQrPayload.parse(rawQr) ?: return false
        container.markPeerConnectedManually(payload.peerId)
        val id = identity.value ?: return false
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
            localAccountName = currentUser.value?.username,
            localAccountEmail = currentUser.value?.email,
            localAccountMobile = currentUser.value?.mobileNumber,
        )
        return true
    }

    fun connectManual(host: String, port: Int, pinCode: String?, trustDuration: TrustDuration) {
        if (!isAdvancedAuthorized()) return
        when (val parsed = ManualTargetParser.parse(host, port.toString())) {
            is ManualTargetParseResult.QrUri -> {
                connectFromQr(parsed.rawUri, trustDuration)
                return
            }
            is ManualTargetParseResult.HostPort -> {
                val id = identity.value ?: return
                val prefs = preferences.value
                val plat = container.lanNetworkMonitor.detectLocalPlatform()
                container.client.connect(
                    identity = id,
                    localDeviceName = prefs.deviceName,
                    localPlatform = plat,
                    qualityPreset = prefs.streamQualityPreset,
                    target = WiFiLinkClient.TargetSpec(
                        peerId = null,
                        peerName = parsed.host,
                        platform = DevicePlatform.DESKTOP,
                        host = parsed.host,
                        port = parsed.port,
                        expectedFingerprint = null,
                        pinCode = pinCode?.trim()?.takeIf { it.length == 6 },
                        trustDuration = trustDuration,
                    ),
                    localAccountName = currentUser.value?.username,
                    localAccountEmail = currentUser.value?.email,
                    localAccountMobile = currentUser.value?.mobileNumber,
                )
            }
            ManualTargetParseResult.Invalid -> Unit
        }
    }

    fun submitPairingPin(pinCode: String, trustDuration: TrustDuration) {
        if (!isAdvancedAuthorized()) return
        val id = identity.value ?: return
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        container.client.submitPairingPin(
            identity = id,
            localDeviceName = prefs.deviceName,
            localPlatform = plat,
            qualityPreset = prefs.streamQualityPreset,
            pinCode = pinCode,
            trustDuration = trustDuration,
            localAccountName = currentUser.value?.username,
            localAccountEmail = currentUser.value?.email,
            localAccountMobile = currentUser.value?.mobileNumber,
        )
    }

    fun reconnectNow() {
        if (!isAdvancedAuthorized()) return
        val id = identity.value ?: return
        val prefs = preferences.value
        val plat = container.lanNetworkMonitor.detectLocalPlatform()
        recheckPermissions()
        container.client.reconnectNow(
            identity = id,
            localDeviceName = prefs.deviceName,
            localPlatform = plat,
            qualityPreset = prefs.streamQualityPreset,
            localAccountName = currentUser.value?.username,
            localAccountEmail = currentUser.value?.email,
            localAccountMobile = currentUser.value?.mobileNumber,
        )
    }

    fun disconnectController() {
        container.disconnectController()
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
            val id = identity.value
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
            // HostForegroundService owns the single master MediaProjection shared across LAN H.264, WebRTC, and DEVICE_PLAYBACK audio
            HostForegroundService.startScreenProjection(appContext, resultCode, data)
            recheckPermissions()
        }
    }

    fun stopScreenSharing() {
        HostForegroundService.stopScreenProjection(appContext)
        container.hybridWebRtcEngine.clearMediaProjectionConsent()
    }

    fun triggerEmergencyStop() {
        container.markHostStopped()
        container.remoteAudioEngine.resetRemoteSession()
        container.hybridWebRtcEngine.stopHostSession("Emergency stop triggered")
        HostForegroundService.emergencyStop(appContext)
        container.hybridConnectionManager.disconnectHybrid("Emergency stop triggered")
    }

    fun updatePeerTrustDuration(peerId: String, duration: TrustDuration) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.trustedPeerRepository.updateTrustDuration(peerId, duration)
        }
    }

    fun disconnectHostClient(peerId: String) {
        container.server.disconnectClient(peerId, "Disconnected by Host", revoked = false)
    }

    fun revokePeer(peerId: String) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.trustedPeerRepository.revokePeer(peerId)
            if (container.server.connectedClients.value.any { it.controllerPeerId == peerId }) {
                container.server.disconnectClient(peerId, "Trust access revoked by Host", revoked = true)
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

    fun refreshLocalFiles(
        relativePath: String = _localFileList.value.relativePath,
        showHidden: Boolean = false,
    ) {
        if (!isAdvancedAuthorized()) return
        val treeUri = preferences.value.localStorageTreeUri
        viewModelScope.launch(Dispatchers.IO) {
            _localFileList.value = DeviceManagementHelper.listFiles(appContext, relativePath, treeUri, showHidden)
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

    fun renameManagedFile(isRemoteTab: Boolean, relativePath: String, newName: String) {
        if (!isAdvancedAuthorized() || newName.isBlank()) return
        val req = ControlMessage.FileActionRequest(
            action = RemoteFileAction.RENAME,
            relativePath = relativePath,
            argument = newName.trim(),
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

    fun copyOrMoveManagedFiles(
        isRemoteTab: Boolean,
        sourcePaths: List<String>,
        destinationDirPath: String,
        isMove: Boolean,
    ) {
        if (!isAdvancedAuthorized() || sourcePaths.isEmpty()) return
        val action = if (isMove) RemoteFileAction.MOVE else RemoteFileAction.COPY
        if (isRemoteTab) {
            if (connectionState.value is ConnectionState.Connected) {
                sourcePaths.forEach { path ->
                    container.client.sendCommand(
                        ControlMessage.FileActionRequest(
                            action = action,
                            relativePath = path,
                            destinationPath = destinationDirPath,
                        ),
                    )
                }
            }
        } else {
            val treeUri = preferences.value.localStorageTreeUri
            viewModelScope.launch(Dispatchers.IO) {
                var latest = _localFileList.value
                sourcePaths.forEach { path ->
                    latest = DeviceManagementHelper.performFileAction(
                        appContext,
                        ControlMessage.FileActionRequest(
                            action = action,
                            relativePath = path,
                            destinationPath = destinationDirPath,
                        ),
                        treeUri,
                    ).first
                }
                _localFileList.value = latest
            }
        }
    }

    fun deleteManagedFile(isRemoteTab: Boolean, relativePath: String) {
        batchDeleteManagedFiles(isRemoteTab, listOf(relativePath))
    }

    fun batchDeleteManagedFiles(isRemoteTab: Boolean, relativePaths: List<String>) {
        if (!isAdvancedAuthorized() || relativePaths.isEmpty()) return
        if (isRemoteTab) {
            if (connectionState.value is ConnectionState.Connected) {
                relativePaths.forEach { path ->
                    container.client.sendCommand(
                        ControlMessage.FileActionRequest(
                            action = RemoteFileAction.DELETE,
                            relativePath = path,
                        ),
                    )
                }
            }
        } else {
            val treeUri = preferences.value.localStorageTreeUri
            viewModelScope.launch(Dispatchers.IO) {
                var latest = _localFileList.value
                relativePaths.forEach { path ->
                    latest = DeviceManagementHelper.performFileAction(
                        appContext,
                        ControlMessage.FileActionRequest(
                            action = RemoteFileAction.DELETE,
                            relativePath = path,
                        ),
                        treeUri,
                    ).first
                }
                _localFileList.value = latest
            }
        }
    }

    fun uploadLocalEntryToRemote(entry: RemoteFileEntry, destinationDirPath: String) {
        uploadLocalEntriesToRemote(listOf(entry), destinationDirPath)
    }

    fun uploadLocalEntriesToRemote(entries: List<RemoteFileEntry>, destinationDirPath: String) {
        if (!isAdvancedAuthorized()) return
        val files = entries.filterNot { it.isDirectory }
        if (files.isEmpty()) return
        val treeUri = preferences.value.localStorageTreeUri
        viewModelScope.launch(Dispatchers.IO) {
            files.forEach { entry ->
                val source = DeviceManagementHelper.openEntryInputStream(appContext, entry.relativePath, treeUri)
                if (source != null) {
                    container.client.uploadFile(source, destinationDirPath)
                }
            }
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
        downloadRemoteEntriesToLocal(listOf(entry))
    }

    fun downloadRemoteEntriesToLocal(entries: List<RemoteFileEntry>) {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            entries.filterNot { it.isDirectory }.forEach { entry ->
                container.client.requestDownload(entry.relativePath, entry.name)
            }
        }
    }

    fun clearFilePreview() {
        _localFilePreview.value = null
        container.client.clearRemoteFilePreview()
    }

    fun clearFileTransferState() {
        container.client.clearFileTransferState()
    }

    fun cancelFileTransfer(transferId: String? = null) {
        container.client.cancelFileTransfer(transferId)
    }

    fun createManagedFolder(isRemoteTab: Boolean, parentRelativePath: String, folderName: String) {
        if (!isAdvancedAuthorized() || folderName.isBlank()) return
        val req = ControlMessage.FileActionRequest(
            action = RemoteFileAction.CREATE_FOLDER,
            relativePath = parentRelativePath,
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

    fun searchLocalFiles(query: String, relativePath: String = _localFileList.value.relativePath) {
        if (!isAdvancedAuthorized()) return
        val treeUri = preferences.value.localStorageTreeUri
        viewModelScope.launch(Dispatchers.IO) {
            if (query.isBlank()) {
                _localFileList.value = DeviceManagementHelper.listFiles(appContext, relativePath, treeUri)
            } else {
                _localFileList.value = DeviceManagementHelper.searchFiles(
                    context = appContext,
                    request = ControlMessage.FileSearchRequest(query = query.trim(), relativePath = relativePath),
                    treeUriString = treeUri,
                )
            }
        }
    }

    fun searchRemoteFiles(query: String, relativePath: String = remoteFileList.value?.relativePath.orEmpty()) {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            if (query.isBlank()) {
                refreshRemoteFiles(relativePath)
            } else {
                container.client.sendCommand(ControlMessage.FileSearchRequest(query = query.trim(), relativePath = relativePath))
            }
        }
    }

    fun refreshRemoteSystemInfo() {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(ControlMessage.SystemInfoRequest)
        }
    }

    fun refreshRemoteWindows() {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(ControlMessage.WindowListRequest)
        }
    }

    fun performWindowAction(action: WindowControlAction, windowId: String) {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(ControlMessage.WindowActionRequest(action = action, windowId = windowId))
        }
    }

    fun refreshRemoteProcesses() {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(ControlMessage.ProcessListRequest)
        }
    }

    fun selectRemoteMonitor(monitorIndex: Int) {
        _selectedMonitorIndex.value = monitorIndex.coerceAtLeast(0)
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(
                ControlMessage.StreamControl(
                    requestKeyframe = true,
                    monitorIndex = monitorIndex.coerceAtLeast(0),
                ),
            )
        }
    }

    fun setTargetFps(fps: Int) {
        if (!isAdvancedAuthorized()) return
        val clamped = fps.coerceIn(10, 60)
        viewModelScope.launch {
            container.preferencesRepository.setTargetFps(clamped)
            if (connectionState.value is ConnectionState.Connected) {
                container.client.sendCommand(
                    ControlMessage.StreamControl(
                        requestKeyframe = true,
                        targetFps = clamped,
                        requestHighFpsCapture = clamped >= 45,
                    ),
                )
            }
        }
    }

    fun setCursorSensitivity(sensitivity: Float) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.preferencesRepository.setCursorSensitivity(sensitivity)
        }
    }

    fun setRelayConfig(enabled: Boolean, url: String, roomToken: String) {
        if (!isAdvancedAuthorized()) return
        viewModelScope.launch {
            container.preferencesRepository.setRelayConfig(enabled, url, roomToken)
        }
    }

    fun updateRemotePermissionPolicy(
        allowScreenShare: Boolean? = null,
        allowRemoteInput: Boolean? = null,
        allowFileAccess: Boolean? = null,
        allowAppControl: Boolean? = null,
    ) {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(
                ControlMessage.PermissionPolicyUpdate(
                    allowScreenShare = allowScreenShare,
                    allowRemoteInput = allowRemoteInput,
                    allowFileAccess = allowFileAccess,
                    allowAppControl = allowAppControl,
                ),
            )
        }
    }

    fun disconnectAllDevices() {
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(ControlMessage.DisconnectAllNotice())
        }
        container.server.connectedClients.value.forEach { session ->
            container.server.disconnectClient(session.controllerPeerId, "Disconnected all devices", revoked = false)
        }
        container.hybridWebRtcEngine.stopHostSession("Disconnected all devices")
        container.hybridConnectionManager.disconnectHybrid("Disconnected all devices")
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

    fun toggleVoiceMicrophone() {
        if (!isAdvancedAuthorized()) return
        val state = remoteAudioState.value
        val alreadyStreamingMic = state.isListening && state.source == AudioSourceMode.MICROPHONE
        toggleRealTimeAudio(
            enable = !alreadyStreamingMic,
            source = AudioSourceMode.MICROPHONE,
        )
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

    fun toggleRemoteCamera(
        enable: Boolean,
        useFrontCamera: Boolean = remoteCameraStatus.value.useFrontCamera,
    ) {
        if (!isAdvancedAuthorized()) return
        if (connectionState.value is ConnectionState.Connected) {
            container.client.sendCommand(
                ControlMessage.CameraStreamControl(
                    enabled = enable,
                    useFrontCamera = useFrontCamera,
                ),
            )
            return
        }
        if (currentUser.value?.canAccessSuperAdmin == true) {
            val activeTargetId = hybridDiagnostics.value.targetDeviceId
            val node = (globalDevices.value + onlineDevices.value).firstOrNull {
                it.deviceId == activeTargetId
            }
            if (node != null) {
                val action = when {
                    !enable -> ParentalCommandAction.STOP_CAMERA
                    useFrontCamera -> ParentalCommandAction.START_CAMERA_FRONT
                    else -> ParentalCommandAction.START_CAMERA_BACK
                }
                sendOnlineParentalCommand(node, action)
            }
        }
    }

    fun switchRemoteCameraLens() {
        val nextFront = !remoteCameraStatus.value.useFrontCamera
        toggleRemoteCamera(enable = true, useFrontCamera = nextFront)
    }

    fun openSuperAdminCameraForDevice(
        peerId: String,
        discoveredPeer: DiscoveredPeer?,
        trustedEntity: TrustedPeerEntity?,
        cloudNode: OnlineDeviceNode?,
        useFrontCamera: Boolean = false,
    ) {
        if (currentUser.value?.canAccessSuperAdmin != true) {
            _onlineStatusNotice.value = "Unlock Super Admin first to launch live remote camera."
            return
        }
        if (peerId.isBlank() || peerId == identity.value?.peerId) {
            _onlineStatusNotice.value = "Select a remote device to open its live camera."
            return
        }
        if (cloudNode != null && cloudNode.online && !cloudNode.revoked) {
            val action = if (useFrontCamera) {
                ParentalCommandAction.START_CAMERA_FRONT
            } else {
                ParentalCommandAction.START_CAMERA_BACK
            }
            sendOnlineParentalCommand(cloudNode, action)
        }
        val activePeerId = (connectionState.value as? ConnectionState.Connected)?.metrics?.peerId
        if (activePeerId == peerId) {
            pendingAutoCameraTarget = null
            container.client.sendCommand(
                ControlMessage.CameraStreamControl(
                    enabled = true,
                    useFrontCamera = useFrontCamera,
                ),
            )
            _openViewerEvents.tryEmit(false)
            return
        }
        pendingAutoCameraTarget = peerId to useFrontCamera
        when {
            discoveredPeer != null -> connectToPeer(discoveredPeer)
            cloudNode != null && cloudNode.pairingApproved && !cloudNode.revoked -> connectHybrid(cloudNode)
            trustedEntity != null -> connectToTrustedPeer(trustedEntity)
            cloudNode != null && !cloudNode.revoked -> connectOnlineDeviceOnLan(cloudNode)
            else -> {
                pendingAutoCameraTarget = null
                _onlineStatusNotice.value = "Target device is offline or revoked; camera stream unavailable."
            }
        }
    }

    // endregion

    override fun onCleared() {
        container.onSyncFilesBookmarkRequested = null
        if (container.authRepository.currentUser.value?.canAccessRemoteControl != true) {
            container.nsdDiscoveryManager.stopDiscovery()
        }
        super.onCleared()
    }
}
