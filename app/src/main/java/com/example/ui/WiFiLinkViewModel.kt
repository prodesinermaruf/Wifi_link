package com.example.ui

import android.app.Application
import android.content.Intent
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.WiFiLinkApplication
import com.example.core.data.AppPreferences
import com.example.core.data.AuthResult
import com.example.core.data.ConnectionHistoryEntity
import com.example.core.data.SpeedTestResultEntity
import com.example.core.data.TrustedPeerEntity
import com.example.core.firebase.FirebaseClientProvider
import com.example.core.firebase.GoogleAuthHelper
import com.example.core.firebase.OnlineAccountTier
import com.example.core.firebase.OnlineDeviceNode
import com.example.core.firebase.OnlinePresenceSnapshot
import com.example.core.firebase.ParentalCommandAction
import com.example.core.firebase.UserAccountProfile
import com.example.core.firebase.authStateFlow
import com.example.core.model.AccountRole
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AudioRecordingItem
import com.example.core.model.AudioSourceMode
import com.example.core.model.AuthenticatedUser
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DesktopProcessSummary
import com.example.core.model.DesktopWindowSummary
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.FileTransferProgress
import com.example.core.model.IncomingPairingRequest
import com.example.core.model.InstalledAppSummary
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalCoroutinesApi::class)
class WiFiLinkViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    val container = (application as WiFiLinkApplication).container

    private val _identity = MutableStateFlow<DeviceCryptoIdentity?>(null)
    val identity: StateFlow<DeviceCryptoIdentity?> = _identity.asStateFlow()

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

    private val firebaseAuth = FirebaseClientProvider.getAuth(appContext)
    private val firebaseUserFlow: StateFlow<FirebaseUser?> =
        (firebaseAuth?.authStateFlow() ?: flowOf(null))
            .stateIn(viewModelScope, SharingStarted.Eagerly, firebaseAuth?.currentUser)

    val firebaseUserProfile: StateFlow<UserAccountProfile?> = firebaseUserFlow
        .flatMapLatest { fbUser ->
            if (fbUser == null) flowOf(null)
            else container.onlineParentalRepository.observeUserProfile(fbUser.uid)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val onlineDevices: StateFlow<List<OnlineDeviceNode>> = firebaseUserFlow
        .flatMapLatest { fbUser ->
            if (fbUser == null) flowOf(emptyList())
            else container.onlineParentalRepository.observeOnlineDevices(fbUser.uid)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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
    val fileTransferState: StateFlow<FileTransferProgress?> = container.client.fileTransferState

    private val _selectedMonitorIndex = MutableStateFlow(0)
    val selectedMonitorIndex: StateFlow<Int> = _selectedMonitorIndex.asStateFlow()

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
            container.tryAutoGrantAdminPermissions()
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
        // Auto-start Host Mode whenever Wi-Fi/LAN is active (does NOT block on Camera/Mic or UI),
        // and auto-start Controller mDNS/UDP discovery when signed into an Advanced Account.
        viewModelScope.launch {
            combine(
                currentUser,
                preferences,
                networkReadiness,
                _identity,
            ) { user, prefs, net, id ->
                Quad(user, prefs, net, id)
            }.collect { (user, prefs, net, id) ->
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
                previousWifi = nowWifi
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
                if (hostConnectedClients.value.isNotEmpty() || hostDiscoverable.value) {
                    val hasUsageAccess = permissionSummary.value
                        .stateFor(WiFiLinkPermissionKind.USAGE_STATS)?.isGranted == true
                    container.activeAppMonitor.pollUsageStatsIfPermitted(
                        hasUsageAccess = hasUsageAccess,
                        isAccessibilityEnabled = isAccessibilityEnabled.value,
                    )
                }
            }
        }
        // Sync FirebaseUser + Firestore UserAccountProfile into AuthRepository session
        viewModelScope.launch {
            combine(firebaseUserFlow, firebaseUserProfile) { fbUser, profile ->
                fbUser to profile
            }.collect { (fbUser, profile) ->
                if (fbUser != null) {
                    val email = FirebaseClientProvider.normalizeEmail(fbUser.email)
                        ?: FirebaseClientProvider.normalizeEmail(profile?.email)
                    if (email != null) {
                        val phone = profile?.mobileNumber?.takeIf { it.isNotBlank() }
                        val role = if (profile?.tierEnum() == OnlineAccountTier.ADVANCED &&
                            FirebaseClientProvider.isValidMobileNumber(phone)
                        ) {
                            AccountRole.ADVANCED
                        } else {
                            AccountRole.NORMAL
                        }
                        val displayName = profile?.displayName?.takeIf { it.isNotBlank() }
                            ?: fbUser.displayName?.takeIf { it.isNotBlank() }
                            ?: email
                        container.authRepository.setGoogleSessionUser(
                            firebaseUid = fbUser.uid,
                            email = email,
                            displayName = displayName,
                            mobileNumber = phone,
                            role = role,
                        )
                    }
                } else if (currentUser.value?.isGoogleLinked == true) {
                    container.authRepository.logout()
                }
            }
        }
        // Publish Online Device Presence whenever signed into Google Online Mode
        viewModelScope.launch {
            combine(
                currentUser,
                _identity,
                preferences,
                networkReadiness,
                hostPort,
                _localBatteryPercent,
                localActiveApp,
            ) { values ->
                val user = values[0] as AuthenticatedUser?
                val id = values[1] as DeviceCryptoIdentity?
                val prefs = values[2] as AppPreferences
                val net = values[3] as NetworkReadiness
                val port = values[4] as Int?
                val battery = values[5] as Int?
                val app = values[6] as ActiveAppInfo?
                if (user?.isGoogleLinked != true || id == null) {
                    null
                } else {
                    val tier = if (user.role == AccountRole.ADVANCED &&
                        FirebaseClientProvider.isValidMobileNumber(user.mobileNumber)
                    ) {
                        OnlineAccountTier.ADVANCED
                    } else {
                        OnlineAccountTier.NORMAL
                    }
                    OnlinePresenceSnapshot(
                        deviceId = id.peerId,
                        deviceName = prefs.deviceName,
                        platform = container.lanNetworkMonitor.detectLocalPlatform(),
                        localIp = net.localIpAddress,
                        hostPort = port ?: 0,
                        fingerprint = id.fingerprint,
                        batteryPercent = battery,
                        activeAppName = app?.appName,
                        downtimeEnabled = prefs.screenTimeDowntimeEnabled,
                        dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                        screenLocked = false,
                        accountTier = tier,
                        mobileNumber = user.mobileNumber.orEmpty(),
                    )
                }
            }.distinctUntilChanged().collect { snapshot ->
                if (snapshot != null && firebaseAuth?.currentUser != null) {
                    container.onlineParentalRepository.publishDevicePresence(snapshot, online = true)
                }
            }
        }
        // Execute incoming Online Parental Commands targeted at this device when email & mobile match
        viewModelScope.launch {
            combine(firebaseUserFlow, _identity) { fbUser, id -> fbUser to id }
                .flatMapLatest { (fbUser, id) ->
                    if (fbUser == null || id == null) {
                        flowOf(emptyList())
                    } else {
                        container.onlineParentalRepository.observePendingCommands(fbUser.uid, id.peerId)
                            .map { list -> list.map { cmd -> fbUser.uid to cmd } }
                    }
                }
                .collect { items ->
                    for ((uid, cmd) in items) {
                        val user = currentUser.value
                        val sameEmail = user?.isGoogleLinked == true &&
                            FirebaseClientProvider.normalizeEmail(user.email) ==
                            FirebaseClientProvider.normalizeEmail(cmd.email)
                        val sameMobile = user?.role == AccountRole.ADVANCED &&
                            FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber) ==
                            FirebaseClientProvider.normalizeMobileNumber(cmd.mobileNumber) &&
                            FirebaseClientProvider.isValidMobileNumber(user.mobileNumber)

                        if (!sameEmail || !sameMobile) {
                            container.onlineParentalRepository.acknowledgeCommand(uid, cmd.id, completed = false)
                            continue
                        }

                        var executed = true
                        val prefs = preferences.value
                        when (cmd.actionEnum()) {
                            ParentalCommandAction.LOCK_DEVICE -> {
                                AccessibilityBridge.dispatchRemoteCommand(
                                    ControlMessage.InputSystemAction(SystemActionType.LOCK_SCREEN),
                                )
                            }
                            ParentalCommandAction.WAKE_SCREEN -> {
                                com.example.host.wakeDeviceScreen(appContext)
                            }
                            ParentalCommandAction.ENABLE_DOWNTIME -> {
                                container.preferencesRepository.setScreenTimePolicy(
                                    dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                                    downtimeEnabled = true,
                                    blockedPackages = prefs.screenTimeBlockedPackages,
                                )
                            }
                            ParentalCommandAction.DISABLE_DOWNTIME -> {
                                container.preferencesRepository.setScreenTimePolicy(
                                    dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                                    downtimeEnabled = false,
                                    blockedPackages = prefs.screenTimeBlockedPackages,
                                )
                            }
                            ParentalCommandAction.SYNC_POLICY -> {
                                container.preferencesRepository.setScreenTimePolicy(
                                    dailyLimitMinutes = cmd.dailyLimitMinutes,
                                    downtimeEnabled = prefs.screenTimeDowntimeEnabled,
                                    blockedPackages = prefs.screenTimeBlockedPackages,
                                )
                            }
                            ParentalCommandAction.PING_ONLINE -> {
                                val id = _identity.value
                                if (id != null) {
                                    container.onlineParentalRepository.publishDevicePresence(
                                        OnlinePresenceSnapshot(
                                            deviceId = id.peerId,
                                            deviceName = prefs.deviceName,
                                            platform = container.lanNetworkMonitor.detectLocalPlatform(),
                                            localIp = networkReadiness.value.localIpAddress,
                                            hostPort = hostPort.value ?: 0,
                                            fingerprint = id.fingerprint,
                                            batteryPercent = _localBatteryPercent.value,
                                            activeAppName = localActiveApp.value?.appName,
                                            downtimeEnabled = prefs.screenTimeDowntimeEnabled,
                                            dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                                            screenLocked = false,
                                            accountTier = OnlineAccountTier.ADVANCED,
                                            mobileNumber = user.mobileNumber.orEmpty(),
                                        ),
                                        online = true,
                                    )
                                }
                            }
                        }
                        if (executed) {
                            container.onlineParentalRepository.acknowledgeCommand(uid, cmd.id, completed = true)
                        }
                    }
                }
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    // region Permission Setup & Monitoring

    fun recheckPermissions() {
        viewModelScope.launch {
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
                container.authRepository.setGoogleSessionUser(
                    firebaseUid = user.uid,
                    email = profile.email.ifBlank { cleanEmail },
                    displayName = profile.displayName.ifBlank { cleanEmail },
                    mobileNumber = profile.mobileNumber.takeIf { it.isNotBlank() },
                    role = if (isAdv) AccountRole.ADVANCED else AccountRole.NORMAL,
                )
            }
        }
    }

    fun onFirebaseGoogleSignedIn(
        user: FirebaseUser,
        mobileNumberInput: String,
        requestedTier: OnlineAccountTier,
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
                _authError.value = "Enter a valid mobile number (7–16 digits) to unlock Advanced Account."
                _authBusy.value = false
                return@launch
            }

            val result = container.onlineParentalRepository.upsertUserProfile(
                requestedTier = requestedTier,
                mobileNumberInput = normalizedPhone,
                displayNameOverride = user.displayName,
            )
            result.onSuccess { profile ->
                val isAdv = profile.tierEnum() == OnlineAccountTier.ADVANCED &&
                    FirebaseClientProvider.isValidMobileNumber(profile.mobileNumber)
                val role = if (isAdv) AccountRole.ADVANCED else AccountRole.NORMAL
                container.authRepository.setGoogleSessionUser(
                    firebaseUid = user.uid,
                    email = profile.email.ifBlank { cleanEmail },
                    displayName = profile.displayName.ifBlank { cleanEmail },
                    mobileNumber = profile.mobileNumber.takeIf { it.isNotBlank() },
                    role = role,
                )
                _authNotice.value = if (isAdv) {
                    "Signed in with Google ($cleanEmail) & mobile ${profile.mobileNumber}. Full Remote & Online Parental Control unlocked."
                } else {
                    "Signed in with Google ($cleanEmail) as Normal Account. Add a mobile number anytime for Advanced access."
                }
            }.onFailure { err ->
                _authError.value = err.localizedMessage ?: "Failed to sync Google account with Cloud Firestore."
            }
            _authBusy.value = false
        }
    }

    fun linkMobileNumberForAdvanced(mobileNumberInput: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authError.value = null
            _authNotice.value = null
            val result = container.onlineParentalRepository.linkMobileToUpgradeAdvanced(mobileNumberInput)
            result.onSuccess { profile ->
                container.authRepository.setGoogleSessionUser(
                    firebaseUid = profile.userId,
                    email = profile.email,
                    displayName = profile.displayName.ifBlank { profile.email },
                    mobileNumber = profile.mobileNumber,
                    role = AccountRole.ADVANCED,
                )
                _authNotice.value = "Mobile ${profile.mobileNumber} linked! Advanced Online & LAN Control unlocked."
            }.onFailure { err ->
                _authError.value = err.localizedMessage ?: "Unable to link mobile number."
            }
            _authBusy.value = false
        }
    }

    fun sendOnlineParentalCommand(
        targetDevice: OnlineDeviceNode,
        action: ParentalCommandAction,
        dailyLimitMinutes: Int? = null,
    ) {
        val user = currentUser.value ?: return
        if (user.role != AccountRole.ADVANCED || !user.isGoogleLinked) {
            _onlineStatusNotice.value = "Sign in with Google email + mobile number (Advanced) to send Online Parental Control commands."
            return
        }
        val userEmail = FirebaseClientProvider.normalizeEmail(user.email)
        val targetEmail = FirebaseClientProvider.normalizeEmail(targetDevice.email)
        val userPhone = FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber)
        val targetPhone = FirebaseClientProvider.normalizeMobileNumber(targetDevice.mobileNumber)
        if (userEmail == null || userEmail != targetEmail ||
            !FirebaseClientProvider.isValidMobileNumber(userPhone) || userPhone != targetPhone
        ) {
            _onlineStatusNotice.value = "Account mismatch: Online commands require the exact same Google email and mobile number."
            return
        }
        val senderId = _identity.value?.peerId ?: "controller"
        viewModelScope.launch {
            _onlineCommandBusy.value = true
            val res = container.onlineParentalRepository.sendParentalCommand(
                mobileNumber = userPhone,
                senderDeviceId = senderId,
                targetDeviceId = targetDevice.deviceId,
                action = action,
                payloadNote = "From ${preferences.value.deviceName}",
                dailyLimitMinutes = dailyLimitMinutes,
            )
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
        val userEmail = FirebaseClientProvider.normalizeEmail(user.email)
        val nodeEmail = FirebaseClientProvider.normalizeEmail(node.email)
        val userPhone = FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber)
        val nodePhone = FirebaseClientProvider.normalizeMobileNumber(node.mobileNumber)
        if (userEmail != null && nodeEmail != null && userEmail != nodeEmail) {
            _onlineStatusNotice.value = "Account mismatch: Google email does not match ${node.deviceName}."
            return
        }
        if (FirebaseClientProvider.isValidMobileNumber(nodePhone) && userPhone != nodePhone) {
            _onlineStatusNotice.value = "Mobile number mismatch for ${node.deviceName}."
            return
        }
        if (node.localIp.isBlank() || node.hostPort !in 1..65535) {
            _onlineStatusNotice.value = "${node.deviceName} does not have an active LAN endpoint right now."
            return
        }
        val id = _identity.value ?: return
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

    fun logout(credentialManager: CredentialManager? = null) {
        val wasGoogle = currentUser.value?.isGoogleLinked == true
        val deviceId = _identity.value?.peerId
        _remoteWorkspaceActive.value = false
        container.clearManualDisconnects()
        stopControllerSessionsOnly("Signed out of account")
        viewModelScope.launch {
            container.authRepository.logout()
            if (wasGoogle) {
                if (!deviceId.isNullOrBlank()) {
                    withTimeoutOrNull(1_200L) {
                        container.onlineParentalRepository.markDeviceOffline(deviceId)
                    }
                }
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
            localAccountName = currentUser.value?.username,
            localAccountEmail = currentUser.value?.email,
            localAccountMobile = currentUser.value?.mobileNumber,
        )
    }

    fun reconnectNow() {
        if (!isAdvancedAuthorized()) return
        val id = _identity.value ?: return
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
        container.client.disconnect("Disconnected all devices")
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
        if (container.authRepository.currentUser.value?.canAccessRemoteControl != true) {
            container.nsdDiscoveryManager.stopDiscovery()
        }
        super.onCleared()
    }
}
