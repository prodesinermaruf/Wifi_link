package com.example

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import androidx.core.content.ContextCompat
import androidx.room.Room
import com.example.controller.RemoteAudioEngine
import com.example.core.data.AppDatabase
import com.example.core.data.AuthRepository
import com.example.core.data.ConnectionHistoryRepository
import com.example.core.data.PreferencesRepository
import com.example.core.data.SpeedHistoryRepository
import com.example.core.data.TrustedPeerRepository
import com.example.core.network.InternetSpeedTester
import com.example.core.network.LanNetworkMonitor
import com.example.core.network.NsdDiscoveryManager
import com.example.core.network.WiFiLinkClient
import com.example.core.network.WiFiLinkServer
import com.example.core.permissions.AndroidPermissionSystemInspector
import com.example.core.permissions.PermissionStatusMonitor
import com.example.core.security.AuthSecurityManager
import com.example.core.security.CryptoIdentityManager
import com.example.host.AccessibilityBridge
import com.example.host.AccessibilityScreenMirror
import com.example.host.ActiveAppMonitor
import com.example.host.ActiveStreamerController
import com.example.host.DeviceManagementHelper
import com.example.host.HostForegroundService
import com.example.core.data.AppPreferences
import com.example.core.security.DeviceCryptoIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

    val lanNetworkMonitor = LanNetworkMonitor(appContext)
    val internetSpeedTester = InternetSpeedTester()
    val activeAppMonitor = ActiveAppMonitor(appContext)

    @Volatile
    var cachedPeerId: String = "local-device"

    @Volatile
    var cachedLocalStorageTreeUri: String? = null

    @Volatile
    private var cachedIdentity: DeviceCryptoIdentity? = null

    @Volatile
    private var hostManuallyPaused: Boolean = false

    private val _hostDiscoverable = MutableStateFlow(false)
    val hostDiscoverable: StateFlow<Boolean> = _hostDiscoverable.asStateFlow()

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

    init {
        lanNetworkMonitor.start()
        appScope.launch {
            server.listeningPort.collect { port ->
                _hostDiscoverable.value = port != null
            }
        }
        appScope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                cachedLocalStorageTreeUri = prefs.localStorageTreeUri
            }
        }
        appScope.launch {
            permissionStatusMonitor.recheckPermissions()
            ensureIdentity()
            var previousWifi = lanNetworkMonitor.readiness.value.isWifiOrLanConnected
            combine(
                permissionStatusMonitor.summary,
                lanNetworkMonitor.readiness,
                preferencesRepository.preferencesFlow,
            ) { perms, net, prefs ->
                Triple(perms, net, prefs)
            }.collect { (perms, net, prefs) ->
                if (!perms.allRequiredPermissionsGranted) {
                    if (_hostDiscoverable.value || server.listeningPort.value != null) {
                        setHostDiscoverableInternal(enable = false, manualPause = false)
                    }
                    previousWifi = net.isWifiOrLanConnected
                    return@collect
                }
                if (!previousWifi && net.isWifiOrLanConnected) {
                    hostManuallyPaused = false
                }
                previousWifi = net.isWifiOrLanConnected
                server.setAutoAcceptSameLan(prefs.autoConnectSameLan)
                if (net.isWifiOrLanConnected &&
                    prefs.autoStartHostOnAdvancedLogin &&
                    !hostManuallyPaused &&
                    server.listeningPort.value == null
                ) {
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
        )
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
            lanNetworkMonitor.refresh()
            val perms = permissionStatusMonitor.recheckPermissions()
            val prefs = preferencesRepository.preferencesFlow.first()
            if (perms.allRequiredPermissionsGranted &&
                lanNetworkMonitor.readiness.value.isWifiOrLanConnected &&
                prefs.autoStartHostOnAdvancedLogin &&
                !hostManuallyPaused
            ) {
                startBackgroundHost(prefs)
            }
        }
    }

    fun setHostDiscoverable(enable: Boolean, identity: DeviceCryptoIdentity? = null, prefsOverride: AppPreferences? = null) {
        if (enable) {
            hostManuallyPaused = false
            val perms = permissionStatusMonitor.summary.value
            if (!perms.allRequiredPermissionsGranted) return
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
            if (!permissionStatusMonitor.summary.value.allRequiredPermissionsGranted) return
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
