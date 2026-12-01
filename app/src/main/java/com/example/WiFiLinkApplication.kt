package com.example

import android.Manifest
import android.app.Application
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.room.Room
import com.example.controller.RemoteAudioEngine
import com.example.core.data.AppDatabase
import com.example.core.data.AppPreferences
import com.example.core.data.AuthRepository
import com.example.core.data.ConnectionHistoryRepository
import com.example.core.data.PreferencesRepository
import com.example.core.data.SpeedHistoryRepository
import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerRepository
import com.example.core.firebase.OnlineParentalRepository
import com.example.core.model.ConnectionState
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.NetworkReadiness
import com.example.core.model.TrustStatus
import com.example.core.network.InternetSpeedTester
import com.example.core.network.LanNetworkMonitor
import com.example.core.network.NsdDiscoveryManager
import com.example.core.network.WiFiLinkClient
import com.example.core.network.WiFiLinkServer
import com.example.core.permissions.AndroidPermissionSystemInspector
import com.example.core.permissions.PermissionStatusMonitor
import com.example.core.security.AuthSecurityManager
import com.example.core.security.CryptoIdentityManager
import com.example.core.security.DeviceCryptoIdentity
import com.example.host.AccessibilityBridge
import com.example.host.AccessibilityScreenMirror
import com.example.host.ActiveAppMonitor
import com.example.host.ActiveStreamerController
import com.example.host.DeviceManagementHelper
import com.example.host.HostForegroundService
import com.example.host.WiFiLinkDeviceAdminReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections

class WiFiLinkContainer(context: Context) {
    private val appContext = context.applicationContext

    val cryptoManager = CryptoIdentityManager()
    val authSecurityManager = AuthSecurityManager()
    val preferencesRepository = PreferencesRepository(
        context = appContext,
        cryptoManager = cryptoManager,
        authSecurityManager = authSecurityManager,
    )

    val permissionStatusMonitor = PermissionStatusMonitor(
        preferencesRepository = preferencesRepository,
        inspector = AndroidPermissionSystemInspector(appContext),
    )

    val database: AppDatabase = Room.databaseBuilder(
        appContext,
        AppDatabase::class.java,
        "wifilink.db",
    )
        .fallbackToDestructiveMigration(dropAllTables = true)
        .build()

    val trustedPeerRepository = TrustedPeerRepository(
        dao = database.trustedPeerDao(),
        authSecurityManager = authSecurityManager,
    )
    val authRepository = AuthRepository(
        userAccountDao = database.userAccountDao(),
        preferencesRepository = preferencesRepository,
        authSecurityManager = authSecurityManager,
    )
    val speedHistoryRepository = SpeedHistoryRepository(database.speedTestDao())
    val connectionHistoryRepository = ConnectionHistoryRepository(database.connectionHistoryDao())
    val onlineParentalRepository = OnlineParentalRepository(appContext)

    val lanNetworkMonitor = LanNetworkMonitor(appContext)
    val internetSpeedTester = InternetSpeedTester()
    val activeAppMonitor = ActiveAppMonitor(appContext)

    @Volatile
    var cachedPeerId: String = "local-device"

    @Volatile
    var cachedDeviceName: String = "WiFiLink Device"

    @Volatile
    var cachedLocalStorageTreeUri: String? = null

    @Volatile
    private var cachedIdentity: DeviceCryptoIdentity? = null

    @Volatile
    private var hostManuallyPaused: Boolean = false

    private val _hostDiscoverable = MutableStateFlow(false)
    val hostDiscoverable: StateFlow<Boolean> = _hostDiscoverable.asStateFlow()

    private val _identityChangeWarning = MutableStateFlow<String?>(null)
    val identityChangeWarning: StateFlow<String?> = _identityChangeWarning.asStateFlow()

    private val manuallyDisconnectedPeerIds = Collections.synchronizedSet(mutableSetOf<String>())

    @Volatile
    private var lastAutoReconnectAttemptPeerId: String? = null

    @Volatile
    private var lastAutoReconnectAttemptMs: Long = 0L

    val nsdDiscoveryManager = NsdDiscoveryManager(appContext) { cachedPeerId }
    val client = WiFiLinkClient(
        cryptoManager = cryptoManager,
        trustedPeerRepository = trustedPeerRepository,
        connectionHistoryRecorder = connectionHistoryRepository,
    )
    val server = WiFiLinkServer(
        cryptoManager = cryptoManager,
        trustedPeerRepository = trustedPeerRepository,
        connectionHistoryRecorder = connectionHistoryRepository,
    )
    val activeStreamerController = ActiveStreamerController()
    val remoteAudioEngine = RemoteAudioEngine(appContext)
    val accessibilityScreenMirror = AccessibilityScreenMirror(
        onVideoFrame = { frame -> server.sendVideoFrame(frame) },
        onStreamStatus = { status -> server.notifyStreamStatus(status) },
    )
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hostLifecycleMutex = Mutex()

    private sealed interface AutoConnectTarget {
        data class Live(val peer: DiscoveredPeer) : AutoConnectTarget
        data class Saved(val entity: TrustedPeerEntity) : AutoConnectTarget
    }

    init {
        lanNetworkMonitor.start()
        nsdDiscoveryManager.configureTlsProber(
            cryptoManager = cryptoManager,
            deviceNameProvider = { cachedDeviceName },
            identityProvider = { ensureIdentity() },
        )
        appScope.launch {
            server.listeningPort.collect { port ->
                _hostDiscoverable.value = port != null
            }
        }
        appScope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                cachedLocalStorageTreeUri = prefs.localStorageTreeUri
                cachedDeviceName = prefs.deviceName
            }
        }
        // Start Host Mode in background whenever Wi-Fi/LAN is active (does NOT block on Camera/Mic/UI open)
        appScope.launch {
            tryAutoGrantAdminPermissions()
            permissionStatusMonitor.recheckPermissions()
            ensureIdentity()
            var previousWifi = lanNetworkMonitor.readiness.value.isWifiOrLanConnected
            combine(
                lanNetworkMonitor.readiness,
                preferencesRepository.preferencesFlow,
            ) { net, prefs ->
                net to prefs
            }.collect { (net, prefs) ->
                if (!previousWifi && net.isWifiOrLanConnected) {
                    hostManuallyPaused = false
                }
                previousWifi = net.isWifiOrLanConnected
                server.setAutoAcceptSameLan(prefs.autoConnectSameLan)
                if (hasBackgroundHostRequirements(net, prefs) && server.listeningPort.value == null) {
                    startBackgroundHost(prefs)
                }
            }
        }
        appScope.launch {
            AccessibilityBridge.isServiceEnabled.collect { enabled ->
                accessibilityScreenMirror.onAccessibilityServiceChanged(enabled)
            }
        }
        appScope.launch {
            HostForegroundService.isSharingScreen.collect { active ->
                accessibilityScreenMirror.onMediaProjectionStateChanged(active)
            }
        }
        // Keep Controller NSD discovery & background foreground service active for Advanced Accounts
        appScope.launch {
            authRepository.restorePersistedSession()
            combine(
                authRepository.currentUser,
                lanNetworkMonitor.readiness,
            ) { user, net ->
                user to net
            }.collect { (user, net) ->
                if (net.isWifiOrLanConnected && user?.canAccessRemoteControl == true) {
                    nsdDiscoveryManager.startDiscovery()
                    HostForegroundService.startListening(appContext)
                }
            }
        }
        // Background same-LAN & trusted-peer auto-connect without needing MainActivity open
        appScope.launch {
            combine(
                authRepository.currentUser,
                preferencesRepository.preferencesFlow,
                lanNetworkMonitor.readiness,
                nsdDiscoveryManager.peers,
                trustedPeerRepository.allPeers,
                client.state,
            ) { values ->
                val user = values[0] as com.example.core.model.AuthenticatedUser?
                val prefs = values[1] as AppPreferences
                val net = values[2] as NetworkReadiness
                @Suppress("UNCHECKED_CAST")
                val livePeers = values[3] as List<DiscoveredPeer>
                @Suppress("UNCHECKED_CAST")
                val stored = values[4] as List<TrustedPeerEntity>
                val conn = values[5] as ConnectionState

                if (user?.canAccessRemoteControl != true || !net.isWifiOrLanConnected) {
                    return@combine null
                }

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

                val trustedLive = livePeers.firstOrNull { peer ->
                    val saved = storedById[peer.peerId] ?: return@firstOrNull false
                    peer.peerId !in manuallyDisconnectedPeerIds &&
                        saved.fingerprint.equals(peer.fingerprint, ignoreCase = true) &&
                        trustedPeerRepository.evaluateTrustStatus(saved) == TrustStatus.TRUSTED_ACTIVE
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
                        trustedPeerRepository.evaluateTrustStatus(saved) == TrustStatus.TRUSTED_ACTIVE &&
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
        // Keep UsageStats active-app polling running even when UI is backgrounded
        appScope.launch {
            while (isActive) {
                delay(1_500L)
                if (server.connectedClients.value.isNotEmpty() || _hostDiscoverable.value) {
                    val hasUsageAccess = permissionStatusMonitor.summary.value
                        .stateFor(com.example.core.model.WiFiLinkPermissionKind.USAGE_STATS)?.isGranted == true
                    activeAppMonitor.pollUsageStatsIfPermitted(
                        hasUsageAccess = hasUsageAccess,
                        isAccessibilityEnabled = AccessibilityBridge.isServiceEnabled.value,
                    )
                }
            }
        }
        client.configureFileTransfer(
            downloadDestinationFactory = { fileName, mimeType ->
                DeviceManagementHelper.createTransferDestination(
                    context = appContext,
                    destinationDirPath = "",
                    fileName = fileName,
                    mimeType = mimeType,
                    treeUriString = cachedLocalStorageTreeUri,
                )
            },
            onLocalFileSaved = {},
        )
        client.setAudioListener(
            onFrame = { frame -> remoteAudioEngine.onRemoteAudioFrame(frame) },
            onStatus = { status -> remoteAudioEngine.onRemoteAudioStatus(status) },
        )
        activeAppMonitor.setOnActiveAppChangedListener { info ->
            server.sendActiveAppStatus(
                com.example.core.model.ControlMessage.ActiveAppStatus(
                    packageName = info.packageName,
                    appName = info.appName,
                    activityName = info.activityName,
                    appIconBase64 = info.appIconBase64,
                    controlSupport = info.controlSupport,
                    controlNote = info.controlNote,
                    detectedVia = info.detectedVia,
                    updatedAtMs = info.updatedAtMs,
                )
            )
        }
        AccessibilityBridge.setWindowChangeListener { pkg, cls, isProtected ->
            activeAppMonitor.refreshFromAccessibilityWindow(
                packageName = pkg,
                className = cls,
                isAccessibilityEnabled = AccessibilityBridge.isServiceEnabled.value,
                isPasswordOrProtected = isProtected,
            )
        }
        AccessibilityBridge.setScreenContentListener {
            accessibilityScreenMirror.notifyWindowUpdated()
        }
        server.configureCallbacks(
            isScreenSharingActive = {
                HostForegroundService.isSharingScreen.value || AccessibilityBridge.isServiceEnabled.value
            },
            isRemoteInputReady = { AccessibilityBridge.isServiceEnabled.value },
            batteryPercentProvider = { DeviceManagementHelper.readBatteryPercent(appContext) },
            activeAppProvider = { activeAppMonitor.currentWireStatus() },
            fileListProvider = { path ->
                DeviceManagementHelper.listFiles(appContext, path, cachedLocalStorageTreeUri)
            },
            fileActionHandler = { req ->
                DeviceManagementHelper.performFileAction(appContext, req, cachedLocalStorageTreeUri)
            },
            fileDownloadStreamProvider = { path ->
                DeviceManagementHelper.openEntryInputStream(appContext, path, cachedLocalStorageTreeUri)
            },
            fileUploadDestinationProvider = { dir, name, mime ->
                DeviceManagementHelper.createTransferDestination(
                    context = appContext,
                    destinationDirPath = dir,
                    fileName = name,
                    mimeType = mime,
                    treeUriString = cachedLocalStorageTreeUri,
                )
            },
            installedAppsProvider = {
                val hasUsage = permissionStatusMonitor.summary.value
                    .stateFor(com.example.core.model.WiFiLinkPermissionKind.USAGE_STATS)?.isGranted == true
                DeviceManagementHelper.listInstalledLauncherApps(appContext, hasUsage)
            },
            onLaunchApp = { pkg -> DeviceManagementHelper.launchApp(appContext, pkg) },
            onScreenTimePolicyReceived = { policy ->
                appScope.launch {
                    preferencesRepository.setScreenTimePolicy(
                        dailyLimitMinutes = policy.dailyLimitMinutes,
                        downtimeEnabled = policy.downtimeEnabled,
                        blockedPackages = policy.blockedPackages.toSet(),
                    )
                }
            },
            onInputCommand = { cmd ->
                if (cmd is com.example.core.model.ControlMessage.InputSystemAction) {
                    when (cmd.action) {
                        com.example.core.model.SystemActionType.WAKE_SCREEN -> {
                            com.example.host.wakeDeviceScreen(appContext)
                        }
                        com.example.core.model.SystemActionType.VOLUME_UP,
                        com.example.core.model.SystemActionType.VOLUME_DOWN,
                        com.example.core.model.SystemActionType.VOLUME_MUTE -> {
                            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                            val dir = when (cmd.action) {
                                com.example.core.model.SystemActionType.VOLUME_UP -> AudioManager.ADJUST_RAISE
                                com.example.core.model.SystemActionType.VOLUME_DOWN -> AudioManager.ADJUST_LOWER
                                else -> AudioManager.ADJUST_TOGGLE_MUTE
                            }
                            am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
                        }
                        else -> AccessibilityBridge.dispatchRemoteCommand(cmd)
                    }
                } else {
                    AccessibilityBridge.dispatchRemoteCommand(cmd)
                }
                accessibilityScreenMirror.notifyInputDispatched()
            },
            onStreamControl = { control ->
                activeStreamerController.handleStreamControl(control)
                accessibilityScreenMirror.onStreamControl(control)
                if (control.requestHighFpsCapture && !HostForegroundService.isSharingScreen.value) {
                    HostForegroundService.notifyHighFpsRequested(appContext)
                }
            },
            onClientSessionChanged = { connected ->
                accessibilityScreenMirror.setControllerConnected(connected)
            },
            onAudioControl = { control ->
                if (control.enabled) {
                    val hasPerm = ContextCompat.checkSelfPermission(
                        appContext,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!hasPerm) {
                        server.notifyAudioStatus(
                            com.example.core.model.ControlMessage.AudioStreamStatus(
                                active = false,
                                source = control.source,
                                message = "Grant Audio / Mic permission on the Host device to stream live audio.",
                            ),
                        )
                    } else {
                        HostForegroundService.startAudioStream(appContext, control.source)
                    }
                } else {
                    HostForegroundService.stopAudioStream(appContext)
                }
            },
            accountEmailProvider = { authRepository.currentUser.value?.email },
            accountMobileProvider = { authRepository.currentUser.value?.mobileNumber },
        )
    }

    fun tryAutoGrantAdminPermissions(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val dpm = appContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return false
        val isOwner = runCatching {
            dpm.isDeviceOwnerApp(appContext.packageName) || dpm.isProfileOwnerApp(appContext.packageName)
        }.getOrDefault(false)
        if (!isOwner) return false
        val admin = ComponentName(appContext, WiFiLinkDeviceAdminReceiver::class.java)
        val runtimePerms = buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        var anyGranted = false
        for (perm in runtimePerms) {
            val ok = runCatching {
                dpm.setPermissionGrantState(
                    admin,
                    appContext.packageName,
                    perm,
                    DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                )
            }.getOrDefault(false)
            if (ok) anyGranted = true
        }
        return anyGranted
    }

    fun hasBackgroundHostRequirements(net: NetworkReadiness, prefs: AppPreferences): Boolean {
        return net.isWifiOrLanConnected && prefs.autoStartHostOnAdvancedLogin && !hostManuallyPaused
    }

    fun clearIdentityChangeWarning() {
        _identityChangeWarning.value = null
    }

    fun clearManualDisconnects() {
        manuallyDisconnectedPeerIds.clear()
    }

    fun markPeerConnectedManually(peerId: String) {
        manuallyDisconnectedPeerIds.remove(peerId)
    }

    fun resetControllerReconnectStateForAccountSwitch() {
        manuallyDisconnectedPeerIds.clear()
        lastAutoReconnectAttemptPeerId = null
        lastAutoReconnectAttemptMs = 0L
    }

    fun connectToPeer(peer: DiscoveredPeer) {
        val current = authRepository.currentUser.value
        if (current?.canAccessRemoteControl != true) return
        manuallyDisconnectedPeerIds.remove(peer.peerId)
        appScope.launch {
            val id = ensureIdentity()
            val prefs = preferencesRepository.preferencesFlow.first()
            val plat = lanNetworkMonitor.detectLocalPlatform()
            client.connect(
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
                localAccountName = current.username,
                localAccountEmail = current.email,
                localAccountMobile = current.mobileNumber,
            )
        }
    }

    fun connectToTrustedPeer(entity: TrustedPeerEntity, discoveredFallback: DiscoveredPeer? = null) {
        val current = authRepository.currentUser.value
        if (current?.canAccessRemoteControl != true) return
        manuallyDisconnectedPeerIds.remove(entity.peerId)
        appScope.launch {
            val id = ensureIdentity()
            val prefs = preferencesRepository.preferencesFlow.first()
            val plat = lanNetworkMonitor.detectLocalPlatform()
            val liveMatch = discoveredFallback ?: nsdDiscoveryManager.peers.value.firstOrNull { it.peerId == entity.peerId }
            val targetHost = liveMatch?.host ?: entity.lastHost
            val targetPort = liveMatch?.port ?: entity.lastPort
            val peerPlat = runCatching { DevicePlatform.valueOf(entity.platform) }
                .getOrDefault(DevicePlatform.ANDROID_PHONE)
            client.connect(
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
                localAccountName = current.username,
                localAccountEmail = current.email,
                localAccountMobile = current.mobileNumber,
            )
        }
    }

    fun disconnectController() {
        val currentState = client.state.value
        if (currentState is ConnectionState.Connected) {
            manuallyDisconnectedPeerIds.add(currentState.metrics.peerId)
        } else if (currentState is ConnectionState.PairingRequired) {
            manuallyDisconnectedPeerIds.add(currentState.peerId)
        }
        remoteAudioEngine.resetRemoteSession()
        client.disconnect()
    }

    suspend fun ensureIdentity(): DeviceCryptoIdentity {
        cachedIdentity?.let { return it }
        val id = preferencesRepository.getOrCreateIdentity()
        cachedIdentity = id
        cachedPeerId = id.peerId
        return id
    }

    fun onBackgroundAccessibilityConnected() {
        appScope.launch {
            tryAutoGrantAdminPermissions()
            lanNetworkMonitor.refresh()
            permissionStatusMonitor.recheckPermissions()
            val prefs = preferencesRepository.preferencesFlow.first()
            HostForegroundService.startListening(appContext)
            if (hasBackgroundHostRequirements(lanNetworkMonitor.readiness.value, prefs)) {
                startBackgroundHost(prefs)
            }
        }
    }

    fun onBackgroundBootOrUpgrade() {
        appScope.launch {
            tryAutoGrantAdminPermissions()
            authRepository.restorePersistedSession()
            lanNetworkMonitor.refresh()
            permissionStatusMonitor.recheckPermissions()
            val prefs = preferencesRepository.preferencesFlow.first()
            HostForegroundService.startListening(appContext)
            if (hasBackgroundHostRequirements(lanNetworkMonitor.readiness.value, prefs)) {
                startBackgroundHost(prefs)
            }
            if (lanNetworkMonitor.readiness.value.isWifiOrLanConnected &&
                authRepository.currentUser.value?.canAccessRemoteControl == true
            ) {
                nsdDiscoveryManager.startDiscovery()
            }
        }
    }

    fun setHostDiscoverable(enable: Boolean, identity: DeviceCryptoIdentity? = null, prefsOverride: AppPreferences? = null) {
        if (enable) {
            hostManuallyPaused = false
            if (identity != null) {
                cachedIdentity = identity
                cachedPeerId = identity.peerId
            }
            appScope.launch {
                val prefs = prefsOverride ?: preferencesRepository.preferencesFlow.first()
                startBackgroundHost(prefs)
            }
        } else {
            setHostDiscoverableInternal(enable = false, manualPause = true)
        }
    }

    fun markHostStopped() {
        hostManuallyPaused = true
        _hostDiscoverable.value = false
    }

    private suspend fun startBackgroundHost(prefs: AppPreferences) {
        hostLifecycleMutex.withLock {
            HostForegroundService.startListening(appContext)
            val id = ensureIdentity()
            val plat = lanNetworkMonitor.detectLocalPlatform()
            server.setAutoAcceptSameLan(prefs.autoConnectSameLan)
            activeAppMonitor.onForegroundAppHint(
                packageName = appContext.packageName,
                activityName = "com.example.MainActivity",
                isAccessibilityEnabled = AccessibilityBridge.isServiceEnabled.value,
            )
            val boundPort = server.start(id, prefs.deviceName, plat)
            if (boundPort != null) {
                nsdDiscoveryManager.startAdvertising(
                    peerId = id.peerId,
                    deviceName = prefs.deviceName,
                    platform = plat,
                    port = boundPort,
                    fingerprint = id.fingerprint,
                )
                _hostDiscoverable.value = true
            }
        }
    }

    private fun setHostDiscoverableInternal(enable: Boolean, manualPause: Boolean) {
        if (!enable) {
            hostManuallyPaused = manualPause
            _hostDiscoverable.value = false
            nsdDiscoveryManager.stopAdvertising()
            if (HostForegroundService.isSharingScreen.value) {
                HostForegroundService.stopScreenProjection(appContext)
            }
            server.stop()
        }
    }
}

class WiFiLinkApplication : Application() {
    lateinit var container: WiFiLinkContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = WiFiLinkContainer(this)
    }
}
