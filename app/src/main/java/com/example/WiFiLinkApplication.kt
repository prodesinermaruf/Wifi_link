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
import com.example.core.firebase.AuditLogEntry
import com.example.core.firebase.FirebaseClientProvider
import com.example.core.firebase.GlobalSuperAdminCommand
import com.example.core.firebase.OnlineAccountTier
import com.example.core.firebase.OnlineDeviceNode
import com.example.core.firebase.OnlineParentalRepository
import com.example.core.firebase.OnlinePresenceSnapshot
import com.example.core.firebase.ParentalAlertBus
import com.example.core.firebase.ParentalCommandAction
import com.example.core.firebase.ParentalNotificationHelper
import com.example.core.firebase.RealtimePresenceSync
import com.example.core.firebase.UserAccountProfile
import com.example.core.firebase.authStateFlow
import com.example.core.model.AccountRole
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AuthenticatedUser
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.HybridConnectionDiagnostics
import com.example.core.model.HybridConnectionQuality
import com.example.core.model.NetworkDiagnosticsInfo
import com.example.core.model.NetworkReadiness
import com.example.core.model.SystemActionType
import com.example.core.model.TrustStatus
import com.example.core.network.HybridConnectionManager
import com.example.core.network.InternetSpeedTester
import com.example.core.network.LanNetworkMonitor
import com.example.core.network.NsdDiscoveryManager
import com.example.core.network.WiFiLinkClient
import com.example.core.network.WiFiLinkServer
import com.example.core.webrtc.HybridWebRtcEngine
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
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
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

    private val _identity = MutableStateFlow<DeviceCryptoIdentity?>(null)
    val identity: StateFlow<DeviceCryptoIdentity?> = _identity.asStateFlow()

    @Volatile
    private var hostManuallyPaused: Boolean = false

    private val _hostDiscoverable = MutableStateFlow(false)
    val hostDiscoverable: StateFlow<Boolean> = _hostDiscoverable.asStateFlow()

    private val _identityChangeWarning = MutableStateFlow<String?>(null)
    val identityChangeWarning: StateFlow<String?> = _identityChangeWarning.asStateFlow()

    private val _localBatteryPercent = MutableStateFlow<Int?>(null)
    val localBatteryPercent: StateFlow<Int?> = _localBatteryPercent.asStateFlow()

    @Volatile
    var onSyncFilesBookmarkRequested: ((String) -> Unit)? = null

    private val manuallyDisconnectedPeerIds = Collections.synchronizedSet(mutableSetOf<String>())

    @Volatile
    private var lastAutoReconnectAttemptPeerId: String? = null

    @Volatile
    private var lastAutoReconnectAttemptMs: Long = 0L

    @Volatile
    private var lastBackgroundWakeMs: Long = 0L

    @Volatile
    private var cachedDailyScreenTimeMinutes: Int = 0

    @Volatile
    private var lastDailyScreenTimeReadMs: Long = 0L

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
    val parentalNotificationHelper = ParentalNotificationHelper(appContext)
    val realtimePresenceSync = RealtimePresenceSync(appContext)
    val hybridWebRtcEngine = HybridWebRtcEngine(
        context = appContext,
        repository = onlineParentalRepository,
        client = client,
        server = server,
    )
    val hybridConnectionManager = HybridConnectionManager(
        client = client,
        webRtcEngine = hybridWebRtcEngine,
        networkMonitor = lanNetworkMonitor,
        realtimePresenceSync = realtimePresenceSync,
    )
    val accessibilityScreenMirror = AccessibilityScreenMirror(
        onVideoFrame = { frame ->
            server.sendVideoFrame(frame)
            hybridWebRtcEngine.sendHostFallbackVideoFrame(frame)
        },
        onStreamStatus = { status -> server.notifyStreamStatus(status) },
    )
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hostLifecycleMutex = Mutex()

    val firebaseAuth: FirebaseAuth? = FirebaseClientProvider.getAuth(appContext)

    val firebaseUserFlow: StateFlow<FirebaseUser?> =
        (firebaseAuth?.authStateFlow() ?: flowOf(null))
            .stateIn(appScope, SharingStarted.Eagerly, firebaseAuth?.currentUser)

    val firebaseUserProfile: StateFlow<UserAccountProfile?> = firebaseUserFlow
        .flatMapLatest { fbUser ->
            if (fbUser == null) flowOf(null)
            else onlineParentalRepository.observeUserProfile(fbUser.uid)
        }
        .stateIn(appScope, SharingStarted.Eagerly, null)

    val onlineDevices: StateFlow<List<OnlineDeviceNode>> = firebaseUserFlow
        .flatMapLatest { fbUser ->
            if (fbUser == null) flowOf(emptyList())
            else onlineParentalRepository.observeOnlineDevices(fbUser.uid)
        }
        .stateIn(appScope, SharingStarted.Eagerly, emptyList())

    val globalDevices: StateFlow<List<OnlineDeviceNode>> = combine(
        firebaseUserFlow,
        authRepository.currentUser,
    ) { fbUser, user ->
        Triple(
            fbUser?.uid,
            user?.email ?: fbUser?.email,
            user?.canAccessSuperAdmin == true,
        )
    }.distinctUntilChanged().flatMapLatest { (uid, email, unlocked) ->
        if (uid == null) flowOf(emptyList())
        else onlineParentalRepository.observeGlobalDevices(
            isSuperAdminUnlocked = unlocked,
            requesterEmail = email,
            requesterUid = uid,
        )
    }.stateIn(appScope, SharingStarted.Eagerly, emptyList())

    val auditLogs: StateFlow<List<AuditLogEntry>> = firebaseUserFlow
        .flatMapLatest { fbUser ->
            if (fbUser == null) flowOf(emptyList())
            else onlineParentalRepository.observeAuditLogs(fbUser.uid)
        }
        .stateIn(appScope, SharingStarted.Eagerly, emptyList())

    private sealed interface AutoConnectTarget {
        data class Live(val peer: DiscoveredPeer) : AutoConnectTarget
        data class Saved(val entity: TrustedPeerEntity) : AutoConnectTarget
    }

    init {
        nsdDiscoveryManager.configureTlsProber(
            cryptoManager = cryptoManager,
            deviceNameProvider = { cachedDeviceName },
            identityProvider = { ensureIdentity() },
        )
        appScope.launch {
            lanNetworkMonitor.start()
            com.example.host.BackgroundKeepaliveJobService.ensurePeriodicScheduled(appContext)
        }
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
        // Start Host Mode in background whenever Wi-Fi/LAN or Online Mode is active (does NOT block on Camera/Mic/UI open)
        appScope.launch {
            tryAutoGrantAdminPermissions()
            permissionStatusMonitor.recheckPermissions()
            ensureIdentity()
            var previousWifi = lanNetworkMonitor.readiness.value.isWifiOrLanConnected
            combine(
                lanNetworkMonitor.readiness,
                lanNetworkMonitor.diagnostics,
                firebaseUserFlow,
                preferencesRepository.preferencesFlow,
            ) { net, diag, fbUser, prefs ->
                BackgroundReqTuple(
                    net = net,
                    isInternetAvailable = diag.isInternetAvailable,
                    hasFirebaseUser = fbUser != null,
                    prefs = prefs,
                )
            }.distinctUntilChanged().collect { tuple ->
                val net = tuple.net
                val prefs = tuple.prefs
                if (!previousWifi && net.isWifiOrLanConnected) {
                    hostManuallyPaused = false
                }
                previousWifi = net.isWifiOrLanConnected
                server.setAutoAcceptSameLan(prefs.autoConnectSameLan)
                hybridConnectionManager.setConnectionMode(prefs.connectionMode)
                if (hasBackgroundHostRequirements(net, prefs) && server.listeningPort.value == null) {
                    startBackgroundHost(prefs)
                } else if (
                    hasBackgroundOnlineRequirements(
                        net = net,
                        diag = lanNetworkMonitor.diagnostics.value,
                        hasFirebaseUser = tuple.hasFirebaseUser,
                        prefs = prefs,
                    )
                ) {
                    HostForegroundService.startListening(appContext)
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
        appScope.launch {
            HostForegroundService.isStreamingCamera.collect { active ->
                accessibilityScreenMirror.setCameraStreamingActive(active)
                hybridWebRtcEngine.onHostCameraStateChanged(active)
            }
        }
        appScope.launch {
            combine(
                server.connectedClients,
                hybridWebRtcEngine.hostSessionActive,
            ) { clients, webRtcActive ->
                clients.isNotEmpty() || webRtcActive
            }.distinctUntilChanged().collect { connected ->
                accessibilityScreenMirror.setControllerConnected(connected)
                if (connected) {
                    accessibilityScreenMirror.onStreamControl(
                        com.example.core.model.ControlMessage.StreamControl(requestKeyframe = true),
                    )
                }
            }
        }
        // Keep Controller NSD discovery & background foreground service active for Advanced Accounts
        appScope.launch {
            authRepository.restorePersistedSession()
            combine(
                authRepository.currentUser,
                lanNetworkMonitor.readiness,
                lanNetworkMonitor.diagnostics,
            ) { user, net, diag ->
                listOf(
                    user?.canAccessRemoteControl == true,
                    user?.isGoogleLinked == true,
                    net.isWifiOrLanConnected,
                    diag.isInternetAvailable,
                )
            }.distinctUntilChanged().collect { flags ->
                val canRemote = flags[0]
                val isGoogle = flags[1]
                val isWifi = flags[2]
                val hasInternet = flags[3]
                if (canRemote) {
                    if (isWifi) {
                        nsdDiscoveryManager.startDiscovery()
                        HostForegroundService.startListening(appContext)
                    } else if (hasInternet && isGoogle) {
                        HostForegroundService.startListening(appContext)
                    }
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
        // Keep UsageStats active-app polling & battery telemetry running cleanly without hammering Binder IPC when idle
        appScope.launch {
            _localBatteryPercent.value = DeviceManagementHelper.readBatteryPercent(appContext)
            var tick = 0
            while (isActive) {
                delay(3_000L)
                tick++
                if (tick % 10 == 0) {
                    _localBatteryPercent.value = DeviceManagementHelper.readBatteryPercent(appContext)
                }
                if (server.connectedClients.value.isNotEmpty() ||
                    hybridWebRtcEngine.hostSessionActive.value
                ) {
                    val hasUsageAccess = permissionStatusMonitor.summary.value
                        .stateFor(com.example.core.model.WiFiLinkPermissionKind.USAGE_STATS)?.isGranted == true
                    activeAppMonitor.pollUsageStatsIfPermitted(
                        hasUsageAccess = hasUsageAccess,
                        isAccessibilityEnabled = AccessibilityBridge.isServiceEnabled.value,
                    )
                }
            }
        }
        // Headless Online Auto-Claim: sync FirebaseUser + UserAccountProfile into AuthRepository without UI
        appScope.launch {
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
                        val superAdminActive = role == AccountRole.ADVANCED &&
                            (profile?.superAdminEnabled == true || authRepository.currentUser.value?.isSuperAdmin == true) &&
                            FirebaseClientProvider.isBootstrappedSuperAdminEmail(email)
                        authRepository.setGoogleSessionUser(
                            firebaseUid = fbUser.uid,
                            email = email,
                            displayName = displayName,
                            mobileNumber = phone,
                            role = role,
                            isSuperAdmin = superAdminActive,
                        )
                    }
                } else if (authRepository.currentUser.value?.isGoogleLinked == true) {
                    authRepository.logout()
                }
            }
        }
        // Headless RTDB presence, FCM token registration, and incoming WebRTC host signaling offer listener
        appScope.launch {
            combine(
                firebaseUserFlow,
                _identity,
                preferencesRepository.preferencesFlow,
                lanNetworkMonitor.diagnostics,
            ) { fbUser, id, prefs, diag ->
                val netType = when {
                    !diag.isInternetAvailable && !diag.isWifiOrLanConnected -> "OFFLINE"
                    diag.transportLabel.contains("Cellular", ignoreCase = true) -> "CELLULAR"
                    diag.transportLabel.contains("Ethernet", ignoreCase = true) -> "ETHERNET"
                    diag.transportLabel.contains("Wi-Fi", ignoreCase = true) -> "WIFI"
                    else -> "UNKNOWN"
                }
                Triple(
                    fbUser?.uid to id?.peerId,
                    Triple(prefs.deviceRole, prefs.customRtdbUrl, netType),
                    Triple(prefs.turnServerUrl, prefs.turnUsername, prefs.turnCredential),
                )
            }.distinctUntilChanged().collect { (uidPeer, roleRtdbNet, turnCfg) ->
                val uid = uidPeer.first
                val peerId = uidPeer.second
                val (role, rtdbUrl, netType) = roleRtdbNet
                val (turnUrl, turnUser, turnCred) = turnCfg
                if (!uid.isNullOrBlank() && !peerId.isNullOrBlank()) {
                    realtimePresenceSync.start(
                        userId = uid,
                        deviceId = peerId,
                        deviceRole = role.name,
                        networkType = netType,
                        customRtdbUrl = rtdbUrl,
                    )
                    val token = realtimePresenceSync.fetchFcmToken()
                    if (!token.isNullOrBlank()) {
                        onlineParentalRepository.updateFcmToken(peerId, token)
                    }
                    hybridWebRtcEngine.startHostOfferListener(
                        userId = uid,
                        localDeviceId = peerId,
                        turnUrl = turnUrl,
                        turnUsername = turnUser,
                        turnCredential = turnCred,
                        onRemoteControllerEvent = { event, details ->
                            parentalNotificationHelper.showAlert(
                                title = "WiFiLink Remote Access",
                                body = details,
                            )
                            appScope.launch {
                                onlineParentalRepository.appendAuditLog(
                                    eventType = event,
                                    actorDeviceId = peerId,
                                    transportMode = "ONLINE_WEBRTC",
                                    details = details,
                                )
                            }
                        },
                    )
                } else {
                    realtimePresenceSync.stop()
                    hybridWebRtcEngine.stopHostOfferListener()
                }
            }
        }
        appScope.launch {
            ParentalAlertBus.latestFcmToken.collect { token ->
                val peerId = _identity.value?.peerId
                if (!token.isNullOrBlank() && !peerId.isNullOrBlank() && firebaseAuth?.currentUser != null) {
                    onlineParentalRepository.updateFcmToken(peerId, token)
                }
            }
        }
        // Headless Cloud Firestore device presence publisher (discoverable online without MainActivity open)
        appScope.launch {
            combine(
                authRepository.currentUser,
                _identity,
                preferencesRepository.preferencesFlow,
                lanNetworkMonitor.readiness,
                server.listeningPort,
                _localBatteryPercent,
                activeAppMonitor.activeApp,
                lanNetworkMonitor.diagnostics,
                hybridConnectionManager.diagnostics,
            ) { values ->
                val user = values[0] as AuthenticatedUser?
                val id = values[1] as DeviceCryptoIdentity?
                val prefs = values[2] as AppPreferences
                val net = values[3] as NetworkReadiness
                val port = values[4] as Int?
                val battery = values[5] as Int?
                val app = values[6] as ActiveAppInfo?
                val netDiag = values[7] as NetworkDiagnosticsInfo
                val hybridDiag = values[8] as HybridConnectionDiagnostics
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
                    val netType = when {
                        !netDiag.isInternetAvailable && !netDiag.isWifiOrLanConnected -> "OFFLINE"
                        netDiag.transportLabel.contains("Cellular", ignoreCase = true) -> "CELLULAR"
                        netDiag.transportLabel.contains("Ethernet", ignoreCase = true) -> "ETHERNET"
                        netDiag.transportLabel.contains("Wi-Fi", ignoreCase = true) -> "WIFI"
                        else -> "UNKNOWN"
                    }
                    val nowMs = System.currentTimeMillis()
                    val dailyMinutes = if (lastDailyScreenTimeReadMs == 0L || nowMs - lastDailyScreenTimeReadMs >= 60_000L) {
                        DeviceManagementHelper.queryTotalDailyScreenTimeMinutes(appContext).also {
                            cachedDailyScreenTimeMinutes = it
                            lastDailyScreenTimeReadMs = nowMs
                        }
                    } else {
                        cachedDailyScreenTimeMinutes
                    }
                    val bucketedLatencyMs = hybridDiag.latencyMs.let { ms ->
                        if (ms > 0L) (((ms + 25L) / 50L) * 50L).toInt() else -1
                    }
                    OnlinePresenceSnapshot(
                        deviceId = id.peerId,
                        deviceName = prefs.deviceName,
                        deviceRole = prefs.deviceRole,
                        platform = lanNetworkMonitor.detectLocalPlatform(),
                        localIp = net.localIpAddress,
                        hostPort = port ?: 0,
                        fingerprint = id.fingerprint,
                        fcmToken = ParentalAlertBus.latestFcmToken.value,
                        networkType = netType,
                        connectionMode = prefs.connectionMode,
                        latencyMs = bucketedLatencyMs,
                        connectionQuality = if (hybridDiag.activeTransport != com.example.core.model.ActiveTransportKind.NONE) {
                            hybridDiag.quality
                        } else if (netDiag.isInternetAvailable || net.isWifiOrLanConnected) {
                            HybridConnectionQuality.GOOD
                        } else {
                            HybridConnectionQuality.OFFLINE
                        },
                        screenTimeTodayMinutes = dailyMinutes,
                        osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                        batteryPercent = battery,
                        activeAppName = app?.appName,
                        downtimeEnabled = prefs.screenTimeDowntimeEnabled,
                        dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                        screenLocked = false,
                        accountTier = tier,
                        mobileNumber = user.mobileNumber.orEmpty(),
                    )
                }
            }.distinctUntilChanged().debounce(1_500L).collect { snapshot ->
                if (snapshot != null && firebaseAuth?.currentUser != null) {
                    onlineParentalRepository.publishDevicePresence(snapshot, online = true)
                }
            }
        }
        // Headless Online Parental Command receiver (claims & executes remote commands without opening app)
        appScope.launch {
            combine(firebaseUserFlow, _identity) { fbUser, id -> fbUser to id }
                .flatMapLatest { (fbUser, id) ->
                    if (fbUser == null || id == null) {
                        flowOf(emptyList())
                    } else {
                        onlineParentalRepository.observePendingCommands(fbUser.uid, id.peerId)
                            .map { list -> list.map { cmd -> fbUser.uid to cmd } }
                    }
                }
                .collect { items ->
                    for ((uid, cmd) in items) {
                        val user = authRepository.currentUser.value
                        val sameEmail = user?.isGoogleLinked == true &&
                            FirebaseClientProvider.normalizeEmail(user.email) ==
                            FirebaseClientProvider.normalizeEmail(cmd.email)
                        val sameMobile = user?.role == AccountRole.ADVANCED &&
                            FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber) ==
                            FirebaseClientProvider.normalizeMobileNumber(cmd.mobileNumber) &&
                            FirebaseClientProvider.isValidMobileNumber(user.mobileNumber)

                        if (!sameEmail || !sameMobile) {
                            onlineParentalRepository.acknowledgeCommand(uid, cmd.id, completed = false)
                            continue
                        }

                        val prefs = preferencesRepository.preferencesFlow.first()
                        val localNode = onlineDevices.value.firstOrNull { it.deviceId == cmd.targetDeviceId }
                        if (localNode?.revoked == true && cmd.actionEnum() != ParentalCommandAction.APPROVE_PAIRING) {
                            onlineParentalRepository.acknowledgeCommand(uid, cmd.id, completed = false)
                            continue
                        }
                        when (cmd.actionEnum()) {
                            ParentalCommandAction.LOCK_DEVICE -> {
                                AccessibilityBridge.dispatchRemoteCommand(
                                    ControlMessage.InputSystemAction(SystemActionType.LOCK_SCREEN),
                                )
                                parentalNotificationHelper.showAlert(
                                    "Device Locked Remotely",
                                    "Locked by authorized Parent Controller (${cmd.payloadNote}).",
                                )
                            }
                            ParentalCommandAction.WAKE_SCREEN -> {
                                com.example.host.wakeDeviceScreen(appContext)
                            }
                            ParentalCommandAction.ENABLE_DOWNTIME -> {
                                preferencesRepository.setScreenTimePolicy(
                                    dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                                    downtimeEnabled = true,
                                    blockedPackages = prefs.screenTimeBlockedPackages,
                                )
                            }
                            ParentalCommandAction.DISABLE_DOWNTIME -> {
                                preferencesRepository.setScreenTimePolicy(
                                    dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                                    downtimeEnabled = false,
                                    blockedPackages = prefs.screenTimeBlockedPackages,
                                )
                            }
                            ParentalCommandAction.SYNC_POLICY -> {
                                preferencesRepository.setScreenTimePolicy(
                                    dailyLimitMinutes = cmd.dailyLimitMinutes,
                                    downtimeEnabled = prefs.screenTimeDowntimeEnabled,
                                    blockedPackages = prefs.screenTimeBlockedPackages,
                                )
                            }
                            ParentalCommandAction.APPROVE_PAIRING -> {
                                onlineParentalRepository.approveOrRevokeDevice(
                                    deviceId = cmd.targetDeviceId,
                                    approved = true,
                                    revoked = false,
                                )
                                parentalNotificationHelper.showAlert(
                                    "Pairing Approved",
                                    "This device is now approved for hybrid parental management.",
                                )
                            }
                            ParentalCommandAction.REVOKE_DEVICE -> {
                                onlineParentalRepository.approveOrRevokeDevice(
                                    deviceId = cmd.targetDeviceId,
                                    approved = false,
                                    revoked = true,
                                    incrementCredentialVersion = true,
                                )
                                hybridWebRtcEngine.stopHostSession("Device revoked by Parent")
                                server.disconnectActiveClient("Device revoked by Parent")
                                parentalNotificationHelper.showAlert(
                                    "Device Access Revoked",
                                    "Remote access credentials were revoked.",
                                )
                            }
                            ParentalCommandAction.START_REMOTE_SESSION -> {
                                setHostDiscoverable(enable = true, identity = _identity.value, prefsOverride = prefs)
                                parentalNotificationHelper.showAlert(
                                    "Remote Session Requested",
                                    "Parent Controller initiated a remote viewing session.",
                                )
                            }
                            ParentalCommandAction.STOP_REMOTE_SESSION -> {
                                hybridWebRtcEngine.stopHostSession("Stopped by Parent")
                                server.disconnectActiveClient("Stopped by Parent")
                            }
                            ParentalCommandAction.SYNC_FILES_BOOKMARK -> {
                                val targetPath = cmd.payloadNote.trim()
                                onSyncFilesBookmarkRequested?.invoke(targetPath)
                            }
                            ParentalCommandAction.START_CAMERA_BACK -> {
                                HostForegroundService.startCameraStream(appContext, useFrontCamera = false)
                            }
                            ParentalCommandAction.START_CAMERA_FRONT -> {
                                HostForegroundService.startCameraStream(appContext, useFrontCamera = true)
                            }
                            ParentalCommandAction.STOP_CAMERA -> {
                                HostForegroundService.stopCameraStream(appContext)
                            }
                            ParentalCommandAction.PING_ONLINE -> {
                                val id = _identity.value
                                if (id != null) {
                                    onlineParentalRepository.publishDevicePresence(
                                        OnlinePresenceSnapshot(
                                            deviceId = id.peerId,
                                            deviceName = prefs.deviceName,
                                            deviceRole = prefs.deviceRole,
                                            platform = lanNetworkMonitor.detectLocalPlatform(),
                                            localIp = lanNetworkMonitor.readiness.value.localIpAddress,
                                            hostPort = server.listeningPort.value ?: 0,
                                            fingerprint = id.fingerprint,
                                            fcmToken = ParentalAlertBus.latestFcmToken.value,
                                            connectionMode = prefs.connectionMode,
                                            screenTimeTodayMinutes = DeviceManagementHelper.queryTotalDailyScreenTimeMinutes(appContext),
                                            batteryPercent = _localBatteryPercent.value,
                                            activeAppName = activeAppMonitor.activeApp.value?.appName,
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
                        onlineParentalRepository.acknowledgeCommand(uid, cmd.id, completed = true)
                        onlineParentalRepository.appendAuditLog(
                            eventType = "CMD_${cmd.action}",
                            actorDeviceId = cmd.senderDeviceId,
                            targetDeviceId = cmd.targetDeviceId,
                            transportMode = "CLOUD_FIRESTORE",
                            details = "${cmd.actionEnum().label} executed (${cmd.payloadNote})",
                        )
                    }
                }
        }
        // Automatically mirror all LAN (online) and offline TrustedPeerEntity devices into Firebase
        appScope.launch {
            combine(
                firebaseUserFlow,
                authRepository.currentUser,
                nsdDiscoveryManager.peers,
                trustedPeerRepository.allPeers,
            ) { fbUser, user, livePeers, savedPeers ->
                if (fbUser == null || user?.isGoogleLinked != true) {
                    emptyList()
                } else {
                    val tier = if (user.role == AccountRole.ADVANCED &&
                        FirebaseClientProvider.isValidMobileNumber(user.mobileNumber)
                    ) {
                        OnlineAccountTier.ADVANCED
                    } else {
                        OnlineAccountTier.NORMAL
                    }
                    val mobile = FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber)
                    val liveById = livePeers.associateBy { it.peerId }
                    val savedById = savedPeers.associateBy { it.peerId }
                    val allIds = (liveById.keys + savedById.keys).distinct()
                    allIds.mapNotNull { peerId ->
                        val live = liveById[peerId]
                        val saved = savedById[peerId]
                        when {
                            live != null -> LanPeerSyncTuple(
                                peerId = live.peerId,
                                deviceName = live.deviceName,
                                platform = live.platform,
                                localIp = live.host,
                                hostPort = live.port,
                                fingerprint = live.fingerprint,
                                online = true,
                                revoked = saved?.isRevoked == true,
                                accountTier = tier,
                                mobileNumber = mobile,
                            )
                            saved != null -> LanPeerSyncTuple(
                                peerId = saved.peerId,
                                deviceName = saved.deviceName,
                                platform = runCatching { DevicePlatform.valueOf(saved.platform) }
                                    .getOrDefault(DevicePlatform.ANDROID_PHONE),
                                localIp = saved.lastHost,
                                hostPort = saved.lastPort,
                                fingerprint = saved.fingerprint,
                                online = false,
                                revoked = saved.isRevoked,
                                accountTier = tier,
                                mobileNumber = mobile,
                            )
                            else -> null
                        }
                    }.sortedBy { it.peerId }
                }
            }.distinctUntilChanged().collect { tuples ->
                for (item in tuples) {
                    onlineParentalRepository.syncLanPeerSnapshot(
                        peerId = item.peerId,
                        deviceName = item.deviceName,
                        platform = item.platform,
                        localIp = item.localIp,
                        hostPort = item.hostPort,
                        fingerprint = item.fingerprint,
                        online = item.online,
                        revoked = item.revoked,
                        accountTier = item.accountTier,
                        mobileNumber = item.mobileNumber,
                    )
                }
            }
        }
        // Headless Global Super Admin command receiver
        appScope.launch {
            combine(firebaseUserFlow, _identity) { fbUser, id -> fbUser to id }
                .flatMapLatest { (fbUser, id) ->
                    if (fbUser == null || id == null) {
                        flowOf(emptyList())
                    } else {
                        onlineParentalRepository.observePendingGlobalCommands(fbUser.uid, id.peerId)
                            .map { list -> list.map { cmd -> fbUser.uid to cmd } }
                    }
                }
                .collect { items ->
                    for ((uid, cmd) in items) {
                        if (!FirebaseClientProvider.isBootstrappedSuperAdminEmail(cmd.senderEmail) ||
                            cmd.targetUserId != uid
                        ) {
                            onlineParentalRepository.acknowledgeGlobalCommand(cmd.id, completed = false)
                            continue
                        }
                        val prefs = preferencesRepository.preferencesFlow.first()
                        val user = authRepository.currentUser.value
                        when (cmd.actionEnum()) {
                            ParentalCommandAction.LOCK_DEVICE -> {
                                AccessibilityBridge.dispatchRemoteCommand(
                                    ControlMessage.InputSystemAction(SystemActionType.LOCK_SCREEN),
                                )
                                parentalNotificationHelper.showAlert(
                                    "Super Admin Lock",
                                    "Locked remotely by Super Admin (${cmd.payloadNote}).",
                                )
                            }
                            ParentalCommandAction.WAKE_SCREEN -> com.example.host.wakeDeviceScreen(appContext)
                            ParentalCommandAction.ENABLE_DOWNTIME -> {
                                preferencesRepository.setScreenTimePolicy(
                                    dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                                    downtimeEnabled = true,
                                    blockedPackages = prefs.screenTimeBlockedPackages,
                                )
                            }
                            ParentalCommandAction.DISABLE_DOWNTIME -> {
                                preferencesRepository.setScreenTimePolicy(
                                    dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                                    downtimeEnabled = false,
                                    blockedPackages = prefs.screenTimeBlockedPackages,
                                )
                            }
                            ParentalCommandAction.SYNC_POLICY -> {
                                preferencesRepository.setScreenTimePolicy(
                                    dailyLimitMinutes = cmd.dailyLimitMinutes,
                                    downtimeEnabled = prefs.screenTimeDowntimeEnabled,
                                    blockedPackages = prefs.screenTimeBlockedPackages,
                                )
                            }
                            ParentalCommandAction.APPROVE_PAIRING -> {
                                onlineParentalRepository.approveOrRevokeDevice(
                                    deviceId = cmd.targetDeviceId,
                                    approved = true,
                                    revoked = false,
                                )
                            }
                            ParentalCommandAction.REVOKE_DEVICE -> {
                                onlineParentalRepository.approveOrRevokeDevice(
                                    deviceId = cmd.targetDeviceId,
                                    approved = false,
                                    revoked = true,
                                    incrementCredentialVersion = true,
                                )
                                hybridWebRtcEngine.stopHostSession("Revoked by Super Admin")
                                server.disconnectActiveClient("Revoked by Super Admin")
                            }
                            ParentalCommandAction.START_REMOTE_SESSION -> {
                                setHostDiscoverable(enable = true, identity = _identity.value, prefsOverride = prefs)
                            }
                            ParentalCommandAction.STOP_REMOTE_SESSION -> {
                                hybridWebRtcEngine.stopHostSession("Stopped by Super Admin")
                                server.disconnectActiveClient("Stopped by Super Admin")
                            }
                            ParentalCommandAction.SYNC_FILES_BOOKMARK -> {
                                onSyncFilesBookmarkRequested?.invoke(cmd.payloadNote.trim())
                            }
                            ParentalCommandAction.START_CAMERA_BACK -> {
                                HostForegroundService.startCameraStream(appContext, useFrontCamera = false)
                            }
                            ParentalCommandAction.START_CAMERA_FRONT -> {
                                HostForegroundService.startCameraStream(appContext, useFrontCamera = true)
                            }
                            ParentalCommandAction.STOP_CAMERA -> {
                                HostForegroundService.stopCameraStream(appContext)
                            }
                            ParentalCommandAction.PING_ONLINE -> {
                                val id = _identity.value
                                if (id != null && user != null) {
                                    val tier = if (user.role == AccountRole.ADVANCED &&
                                        FirebaseClientProvider.isValidMobileNumber(user.mobileNumber)
                                    ) {
                                        OnlineAccountTier.ADVANCED
                                    } else {
                                        OnlineAccountTier.NORMAL
                                    }
                                    onlineParentalRepository.publishDevicePresence(
                                        OnlinePresenceSnapshot(
                                            deviceId = id.peerId,
                                            deviceName = prefs.deviceName,
                                            deviceRole = prefs.deviceRole,
                                            platform = lanNetworkMonitor.detectLocalPlatform(),
                                            localIp = lanNetworkMonitor.readiness.value.localIpAddress,
                                            hostPort = server.listeningPort.value ?: 0,
                                            fingerprint = id.fingerprint,
                                            fcmToken = ParentalAlertBus.latestFcmToken.value,
                                            connectionMode = prefs.connectionMode,
                                            screenTimeTodayMinutes = DeviceManagementHelper.queryTotalDailyScreenTimeMinutes(appContext),
                                            batteryPercent = _localBatteryPercent.value,
                                            activeAppName = activeAppMonitor.activeApp.value?.appName,
                                            downtimeEnabled = prefs.screenTimeDowntimeEnabled,
                                            dailyLimitMinutes = prefs.screenTimeDailyLimitMinutes,
                                            screenLocked = false,
                                            accountTier = tier,
                                            mobileNumber = user.mobileNumber.orEmpty(),
                                        ),
                                        online = true,
                                    )
                                }
                            }
                        }
                        onlineParentalRepository.acknowledgeGlobalCommand(cmd.id, completed = true)
                        onlineParentalRepository.appendAuditLog(
                            eventType = "GLOBAL_${cmd.action}",
                            actorDeviceId = cmd.senderDeviceId,
                            targetDeviceId = cmd.targetDeviceId,
                            transportMode = "SUPER_ADMIN",
                            details = "Super Admin ${cmd.actionEnum().label} executed (${cmd.payloadNote})",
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
                accessibilityScreenMirror.setControllerConnected(
                    connected || hybridWebRtcEngine.hostSessionActive.value,
                )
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
            onCameraControl = { control ->
                if (control.enabled) {
                    val hasCam = ContextCompat.checkSelfPermission(
                        appContext,
                        Manifest.permission.CAMERA,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!hasCam) {
                        server.notifyCameraStatus(
                            com.example.core.model.ControlMessage.CameraStreamStatus(
                                active = false,
                                useFrontCamera = control.useFrontCamera,
                                message = "Grant Camera permission on the Host device to view live camera.",
                            ),
                        )
                    } else {
                        HostForegroundService.startCameraStream(appContext, control.useFrontCamera)
                    }
                } else {
                    HostForegroundService.stopCameraStream(appContext)
                }
            },
            accountEmailProvider = { authRepository.currentUser.value?.email },
            accountMobileProvider = { authRepository.currentUser.value?.mobileNumber },
            audioStatusProvider = { HostForegroundService.currentActiveAudioStatus() },
            cameraStatusProvider = { HostForegroundService.currentActiveCameraStatus() },
            isExternalSessionActive = { hybridWebRtcEngine.hostSessionActive.value },
            systemInfoProvider = {
                DeviceManagementHelper.buildAndroidSystemInfoResponse(
                    context = appContext,
                    deviceName = cachedDeviceName,
                    networkLabel = lanNetworkMonitor.diagnostics.value.transportLabel,
                    ipAddresses = listOfNotNull(lanNetworkMonitor.readiness.value.localIpAddress),
                    remoteInputReady = AccessibilityBridge.isServiceEnabled.value,
                    isScreenSharing = HostForegroundService.isSharingScreen.value || hybridWebRtcEngine.hostSessionActive.value,
                )
            },
            fileSearchHandler = { req ->
                DeviceManagementHelper.searchFiles(appContext, req, cachedLocalStorageTreeUri)
            },
        )
        server.setExternalBroadcastSinks(
            onAudioFrame = { frame -> hybridWebRtcEngine.sendHostAudioFrame(frame) },
            onControlBroadcast = { statusMsg -> hybridWebRtcEngine.sendHostControlBroadcast(statusMsg) },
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
        runCatching {
            dpm.setPermissionPolicy(admin, DevicePolicyManager.PERMISSION_POLICY_AUTO_GRANT)
        }
        val runtimePerms = buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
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

    fun isHostManuallyPaused(): Boolean = hostManuallyPaused

    fun hasBackgroundHostRequirements(net: NetworkReadiness, prefs: AppPreferences): Boolean {
        return net.isWifiOrLanConnected && prefs.autoStartHostOnAdvancedLogin && !hostManuallyPaused
    }

    fun hasBackgroundOnlineRequirements(
        net: NetworkReadiness,
        diag: NetworkDiagnosticsInfo,
        hasFirebaseUser: Boolean,
        prefs: AppPreferences,
    ): Boolean {
        return hasFirebaseUser &&
            prefs.autoStartHostOnAdvancedLogin &&
            !hostManuallyPaused &&
            (diag.isInternetAvailable || net.isWifiOrLanConnected)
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

    private data class BackgroundReqTuple(
        val net: NetworkReadiness,
        val isInternetAvailable: Boolean,
        val hasFirebaseUser: Boolean,
        val prefs: AppPreferences,
    )

    private data class LanPeerSyncTuple(
        val peerId: String,
        val deviceName: String,
        val platform: DevicePlatform,
        val localIp: String,
        val hostPort: Int,
        val fingerprint: String,
        val online: Boolean,
        val revoked: Boolean,
        val accountTier: OnlineAccountTier,
        val mobileNumber: String,
    )

    suspend fun syncAllPeersToFirebaseNow(): Int {
        val fbUser = firebaseAuth?.currentUser ?: return 0
        val user = authRepository.currentUser.value ?: return 0
        if (!user.isGoogleLinked) return 0
        val tier = if (user.role == AccountRole.ADVANCED &&
            FirebaseClientProvider.isValidMobileNumber(user.mobileNumber)
        ) {
            OnlineAccountTier.ADVANCED
        } else {
            OnlineAccountTier.NORMAL
        }
        val mobile = FirebaseClientProvider.normalizeMobileNumber(user.mobileNumber)
        val liveById = nsdDiscoveryManager.peers.value.associateBy { it.peerId }
        val savedById = trustedPeerRepository.allPeers.first().associateBy { it.peerId }
        val allIds = (liveById.keys + savedById.keys).distinct()
        var synced = 0
        for (peerId in allIds) {
            val live = liveById[peerId]
            val saved = savedById[peerId]
            val res = when {
                live != null -> onlineParentalRepository.syncLanPeerSnapshot(
                    peerId = live.peerId,
                    deviceName = live.deviceName,
                    platform = live.platform,
                    localIp = live.host,
                    hostPort = live.port,
                    fingerprint = live.fingerprint,
                    online = true,
                    revoked = saved?.isRevoked == true,
                    accountTier = tier,
                    mobileNumber = mobile,
                )
                saved != null -> onlineParentalRepository.syncLanPeerSnapshot(
                    peerId = saved.peerId,
                    deviceName = saved.deviceName,
                    platform = runCatching { DevicePlatform.valueOf(saved.platform) }
                        .getOrDefault(DevicePlatform.ANDROID_PHONE),
                    localIp = saved.lastHost,
                    hostPort = saved.lastPort,
                    fingerprint = saved.fingerprint,
                    online = false,
                    revoked = saved.isRevoked,
                    accountTier = tier,
                    mobileNumber = mobile,
                )
                else -> Result.success(Unit)
            }
            if (res.isSuccess) synced++
        }
        if (synced > 0) {
            onlineParentalRepository.appendAuditLog(
                eventType = "SYNC_ALL_PEERS",
                actorDeviceId = cachedPeerId,
                transportMode = "HYBRID",
                details = "Synced $synced LAN & offline devices to Firebase for ${fbUser.uid}",
            )
        }
        return synced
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
        hybridConnectionManager.disconnectHybrid("Disconnected by user")
    }

    suspend fun ensureIdentity(): DeviceCryptoIdentity {
        cachedIdentity?.let {
            if (_identity.value == null) _identity.value = it
            return it
        }
        val id = preferencesRepository.getOrCreateIdentity()
        cachedIdentity = id
        cachedPeerId = id.peerId
        _identity.value = id
        return id
    }

    fun onBackgroundAccessibilityConnected() {
        onBackgroundServiceWake(fromForegroundService = false)
    }

    fun onBackgroundBootOrUpgrade() {
        onBackgroundServiceWake(fromForegroundService = false)
    }

    fun onBackgroundServiceWake(fromForegroundService: Boolean = false) {
        val now = System.currentTimeMillis()
        if (now - lastBackgroundWakeMs < 3_000L) {
            return
        }
        lastBackgroundWakeMs = now
        com.example.host.BackgroundKeepaliveJobService.ensurePeriodicScheduled(appContext)
        appScope.launch {
            tryAutoGrantAdminPermissions()
            authRepository.restorePersistedSession()
            ensureIdentity()
            lanNetworkMonitor.refresh()
            permissionStatusMonitor.recheckPermissions()
            val prefs = preferencesRepository.preferencesFlow.first()
            val net = lanNetworkMonitor.readiness.value
            val diag = lanNetworkMonitor.diagnostics.value
            val hasFbUser = firebaseAuth?.currentUser != null
            if (!fromForegroundService &&
                (hasBackgroundHostRequirements(net, prefs) ||
                    hasBackgroundOnlineRequirements(net, diag, hasFbUser, prefs) ||
                    authRepository.currentUser.value?.canAccessRemoteControl == true)
            ) {
                HostForegroundService.startListening(appContext)
            }
            if (hasBackgroundHostRequirements(net, prefs)) {
                startBackgroundHost(prefs)
            }
            if (net.isWifiOrLanConnected && authRepository.currentUser.value?.canAccessRemoteControl == true) {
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
                _identity.value = identity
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
            hybridWebRtcEngine.stopHostSession("Host stopped")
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
