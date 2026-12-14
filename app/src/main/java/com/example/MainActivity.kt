package com.example

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.core.firebase.GoogleAuthHelper
import com.example.core.firebase.OnlineAccountTier
import com.example.core.model.AccountRole
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.WiFiLinkPermissionKind
import com.example.ui.WiFiLinkViewModel
import com.example.ui.components.IncomingPairingApprovalDialog
import com.example.ui.components.MandatoryPermissionGateScreen
import com.example.ui.screens.AccountAuthScreen
import com.example.ui.screens.HostScreen
import com.example.ui.screens.NetworkInfoScreen
import com.example.ui.screens.RemoteDashboardScreen
import com.example.ui.screens.RemoteViewerScreen
import com.example.ui.screens.SpeedDashboardScreen
import com.example.ui.screens.SpeedHistoryScreen
import com.example.ui.theme.LocalRemoteColors
import com.example.ui.theme.WiFiLinkTheme
import kotlinx.serialization.Serializable

@Serializable
sealed interface WiFiLinkRoute {
    @Serializable data object SpeedDashboard : WiFiLinkRoute
    @Serializable data object SpeedHistory : WiFiLinkRoute
    @Serializable data object NetworkInfo : WiFiLinkRoute
    @Serializable data object Account : WiFiLinkRoute
    @Serializable data object RemoteDashboard : WiFiLinkRoute
    @Serializable data object Host : WiFiLinkRoute
    @Serializable data class Viewer(val viewOnly: Boolean = false) : WiFiLinkRoute
}

private data class NavTabItem(
    val route: WiFiLinkRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

class MainActivity : ComponentActivity() {
    private val pending60FpsRequest = mutableStateOf(false)

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(com.example.host.HostForegroundService.EXTRA_REQUEST_60FPS_CAPTURE, false) == true) {
            pending60FpsRequest.value = true
        }
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val app = application
            val viewModel: WiFiLinkViewModel = viewModel(
                factory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        return WiFiLinkViewModel(app) as T
                    }
                },
            )
            val request60FpsNow by pending60FpsRequest
            WiFiLinkApp(
                viewModel = viewModel,
                widthSizeClass = windowSizeClass.widthSizeClass,
                request60FpsPrompt = request60FpsNow,
                onConsume60FpsPrompt = { pending60FpsRequest.value = false },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(com.example.host.HostForegroundService.EXTRA_REQUEST_60FPS_CAPTURE, false)) {
            pending60FpsRequest.value = true
        }
    }
}

@Composable
fun WiFiLinkApp(
    viewModel: WiFiLinkViewModel,
    widthSizeClass: WindowWidthSizeClass,
    request60FpsPrompt: Boolean = false,
    onConsume60FpsPrompt: () -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val uiScope = rememberCoroutineScope()
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val accountRole by viewModel.accountRole.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val permissionSummary by viewModel.permissionSummary.collectAsStateWithLifecycle()
    val incomingPairing by viewModel.incomingPairingRequest.collectAsStateWithLifecycle()

    val quick60FpsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            viewModel.onMediaProjectionResult(result.resultCode, result.data)
        }
    }

    LaunchedEffect(request60FpsPrompt, permissionSummary.allRequiredPermissionsGranted) {
        if (request60FpsPrompt && permissionSummary.allRequiredPermissionsGranted) {
            onConsume60FpsPrompt()
            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            if (mpm != null) {
                quick60FpsLauncher.launch(com.example.ui.components.createEntireScreenCaptureIntent(mpm))
            }
        }
    }

    val lastResumeCheckMs = remember { longArrayOf(0L) }

    LaunchedEffect(Unit) {
        lastResumeCheckMs[0] = System.currentTimeMillis()
        viewModel.recheckPermissions()
        if (viewModel.currentUser.value == null) {
            GoogleAuthHelper.attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                scope = uiScope,
                onAuthSuccess = { fbUser ->
                    viewModel.onFirebaseAutoSignInRestored(fbUser)
                },
                onUnauthenticated = {},
            )
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = System.currentTimeMillis()
                if (now - lastResumeCheckMs[0] >= 1_500L) {
                    lastResumeCheckMs[0] = now
                    viewModel.recheckPermissions()
                    com.example.host.HostForegroundService.startListening(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val isInViewer = currentDest?.hasRoute<WiFiLinkRoute.Viewer>() == true &&
        accountRole == AccountRole.ADVANCED
    val isExpanded = widthSizeClass != WindowWidthSizeClass.Compact

    LaunchedEffect(currentDest, accountRole) {
        val inRemoteOrHost = currentDest?.hasRoute<WiFiLinkRoute.RemoteDashboard>() == true ||
            currentDest?.hasRoute<WiFiLinkRoute.Host>() == true
        viewModel.setRemoteWorkspaceActive(accountRole == AccountRole.ADVANCED && inRemoteOrHost)
    }

    // Strict route guard if role drops (e.g., logout)
    LaunchedEffect(accountRole, currentDest) {
        val inRemoteOnly = currentDest?.hasRoute<WiFiLinkRoute.RemoteDashboard>() == true ||
            currentDest?.hasRoute<WiFiLinkRoute.Host>() == true ||
            currentDest?.hasRoute<WiFiLinkRoute.Viewer>() == true
        val inHistoryWhileLoggedOut = currentDest?.hasRoute<WiFiLinkRoute.SpeedHistory>() == true &&
            accountRole == AccountRole.LOGGED_OUT
        if ((inRemoteOnly && accountRole != AccountRole.ADVANCED) || inHistoryWhileLoggedOut) {
            navController.navigate(WiFiLinkRoute.SpeedDashboard) {
                popUpTo<WiFiLinkRoute.SpeedDashboard> { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    val tabs = remember(accountRole) {
        when (accountRole) {
        AccountRole.LOGGED_OUT -> listOf(
            NavTabItem(
                route = WiFiLinkRoute.SpeedDashboard,
                label = "Speed",
                selectedIcon = Icons.Filled.Speed,
                unselectedIcon = Icons.Outlined.Speed,
                testTag = "nav_speed",
            ),
            NavTabItem(
                route = WiFiLinkRoute.NetworkInfo,
                label = "Network",
                selectedIcon = Icons.Filled.Public,
                unselectedIcon = Icons.Outlined.Public,
                testTag = "nav_network",
            ),
            NavTabItem(
                route = WiFiLinkRoute.Account,
                label = "Account",
                selectedIcon = Icons.Filled.AccountCircle,
                unselectedIcon = Icons.Outlined.AccountCircle,
                testTag = "nav_account",
            ),
        )

        AccountRole.NORMAL -> listOf(
            NavTabItem(
                route = WiFiLinkRoute.SpeedDashboard,
                label = "Speed",
                selectedIcon = Icons.Filled.Speed,
                unselectedIcon = Icons.Outlined.Speed,
                testTag = "nav_speed",
            ),
            NavTabItem(
                route = WiFiLinkRoute.SpeedHistory,
                label = "History",
                selectedIcon = Icons.Filled.History,
                unselectedIcon = Icons.Outlined.History,
                testTag = "nav_history",
            ),
            NavTabItem(
                route = WiFiLinkRoute.NetworkInfo,
                label = "Network",
                selectedIcon = Icons.Filled.Public,
                unselectedIcon = Icons.Outlined.Public,
                testTag = "nav_network",
            ),
            NavTabItem(
                route = WiFiLinkRoute.Account,
                label = "Account",
                selectedIcon = Icons.Filled.AccountCircle,
                unselectedIcon = Icons.Outlined.AccountCircle,
                testTag = "nav_account",
            ),
        )

        AccountRole.ADVANCED -> listOf(
            NavTabItem(
                route = WiFiLinkRoute.SpeedDashboard,
                label = "Speed",
                selectedIcon = Icons.Filled.Speed,
                unselectedIcon = Icons.Outlined.Speed,
                testTag = "nav_speed",
            ),
            NavTabItem(
                route = WiFiLinkRoute.RemoteDashboard,
                label = "Remote",
                selectedIcon = Icons.Filled.Devices,
                unselectedIcon = Icons.Outlined.Devices,
                testTag = "nav_remote",
            ),
            NavTabItem(
                route = WiFiLinkRoute.Host,
                label = "Host",
                selectedIcon = Icons.Filled.Cast,
                unselectedIcon = Icons.Outlined.Cast,
                testTag = "nav_host",
            ),
            NavTabItem(
                route = WiFiLinkRoute.NetworkInfo,
                label = "Network",
                selectedIcon = Icons.Filled.Public,
                unselectedIcon = Icons.Outlined.Public,
                testTag = "nav_network",
            ),
            NavTabItem(
                route = WiFiLinkRoute.Account,
                label = "Account",
                selectedIcon = Icons.Filled.AccountCircle,
                unselectedIcon = Icons.Outlined.AccountCircle,
                testTag = "nav_account",
            ),
        )
    }
    }

    WiFiLinkTheme(themePreference = preferences.themePreference) {
        val remoteColors = LocalRemoteColors.current
        if (permissionSummary.lastRecheckedMs == 0L) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(remoteColors.navyDeep)
                    .testTag("permission_gate_loading"),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.layout.Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(color = remoteColors.cyanGlow)
                    Text(
                        text = "Checking all permissions…",
                        color = remoteColors.textPrimary,
                    )
                }
            }
        } else if (!permissionSummary.allRequiredPermissionsGranted) {
            MandatoryPermissionGateScreen(
                summary = permissionSummary,
                onRecheckPermissions = viewModel::recheckPermissions,
                onMediaProjectionResult = viewModel::onMediaProjectionResult,
            )
        } else {
            val isOnHostTab = currentDest?.hasRoute<WiFiLinkRoute.Host>() == true
            if (incomingPairing != null && !isOnHostTab) {
                IncomingPairingApprovalDialog(
                    request = incomingPairing!!,
                    defaultDuration = preferences.defaultTrustDuration,
                    onApprove = { duration -> viewModel.approveIncomingPairing(incomingPairing!!.peerId, duration) },
                    onDeny = { viewModel.denyIncomingPairing(incomingPairing!!.peerId) },
                )
            }
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = if (isInViewer) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
            bottomBar = {
                if (!isInViewer && !isExpanded) {
                    NavigationBar {
                        tabs.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo<WiFiLinkRoute.SpeedDashboard> { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (!isInViewer && isExpanded) {
                    NavigationRail {
                        tabs.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo<WiFiLinkRoute.SpeedDashboard> { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = WiFiLinkRoute.SpeedDashboard,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize(),
                ) {
                    composable<WiFiLinkRoute.SpeedDashboard> {
                        val networkDiagnostics by viewModel.networkDiagnostics.collectAsStateWithLifecycle()
                        val liveSpeedState by viewModel.liveSpeedState.collectAsStateWithLifecycle()
                        val speedHistory by viewModel.speedHistory.collectAsStateWithLifecycle()
                        SpeedDashboardScreen(
                            currentUser = currentUser,
                            diagnostics = networkDiagnostics,
                            speedState = liveSpeedState,
                            recentHistory = speedHistory,
                            permissionSummary = permissionSummary,
                            isExpandedWidth = widthSizeClass == WindowWidthSizeClass.Expanded,
                            onRunSpeedTest = viewModel::runSpeedTest,
                            onCancelSpeedTest = viewModel::cancelSpeedTest,
                            onOpenAccount = {
                                navController.navigate(WiFiLinkRoute.Account) {
                                    popUpTo<WiFiLinkRoute.SpeedDashboard> { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onOpenHistory = {
                                navController.navigate(WiFiLinkRoute.SpeedHistory) {
                                    launchSingleTop = true
                                }
                            },
                            onRecheckPermissions = viewModel::recheckPermissions,
                            onMarkSetupCompleted = viewModel::markPermissionSetupCompleted,
                            onDismissRevocations = viewModel::dismissPermissionRevocations,
                        )
                    }

                    composable<WiFiLinkRoute.SpeedHistory> {
                        val user = currentUser
                        if (user != null && user.canAccessSpeedHistory) {
                            val speedHistory by viewModel.speedHistory.collectAsStateWithLifecycle()
                            key(user.firebaseUid ?: user.username) {
                                SpeedHistoryScreen(
                                    username = user.username,
                                    history = speedHistory,
                                    onClearHistory = viewModel::clearSpeedHistory,
                                )
                            }
                        }
                    }

                    composable<WiFiLinkRoute.NetworkInfo> {
                        val networkDiagnostics by viewModel.networkDiagnostics.collectAsStateWithLifecycle()
                        NetworkInfoScreen(
                            diagnostics = networkDiagnostics,
                            speedTestBaseUrl = preferences.speedTestBaseUrl,
                            onRefreshNetwork = viewModel::refreshNetwork,
                            onSetSpeedTestBaseUrl = viewModel::setSpeedTestBaseUrl,
                        )
                    }

                    composable<WiFiLinkRoute.Account> {
                        val savedAccounts by viewModel.savedAccounts.collectAsStateWithLifecycle()
                        val authError by viewModel.authError.collectAsStateWithLifecycle()
                        val authNotice by viewModel.authNotice.collectAsStateWithLifecycle()
                        val authBusy by viewModel.authBusy.collectAsStateWithLifecycle()
                        val autofillMobileNumber by viewModel.autofillMobileNumber.collectAsStateWithLifecycle()
                        AccountAuthScreen(
                            currentUser = currentUser,
                            authError = authError,
                            authNotice = authNotice,
                            authBusy = authBusy,
                            isAndroidKeystoreActive = viewModel.isAndroidKeystoreActive,
                            themePreference = preferences.themePreference,
                            onSetTheme = viewModel::setThemePreference,
                            onClearFeedback = viewModel::clearAuthFeedback,
                            onLoginNormal = viewModel::loginNormal,
                            onRegisterNormal = viewModel::registerNormal,
                            onValidateActivationCode = viewModel::validateActivationCode,
                            onRegisterAdvanced = viewModel::registerAdvanced,
                            onLoginAdvanced = viewModel::loginAdvanced,
                            onLogout = { viewModel.logout(credentialManager) },
                            savedAccounts = savedAccounts,
                            onSwitchAccount = viewModel::switchSavedAccount,
                            onDeleteAccount = viewModel::deleteSavedAccount,
                            onGoogleNormalSignIn = {
                                viewModel.clearAuthFeedback()
                                viewModel.setAuthBusy(true)
                                GoogleAuthHelper.onGoogleSignInClicked(
                                    context = context,
                                    credentialManager = credentialManager,
                                    scope = uiScope,
                                    onAuthSuccess = { fbUser ->
                                        viewModel.onFirebaseGoogleSignedIn(
                                            user = fbUser,
                                            mobileNumberInput = "",
                                            requestedTier = OnlineAccountTier.NORMAL,
                                        )
                                    },
                                    onAuthError = { msg -> viewModel.onGoogleSignInError(msg) },
                                    onAuthCancelled = { viewModel.setAuthBusy(false) },
                                )
                            },
                            onGoogleAdvancedSignIn = { mobileNumber, password ->
                                if (viewModel.validateOnlineParentLoginInput(mobileNumber, password)) {
                                    viewModel.setAuthBusy(true)
                                    GoogleAuthHelper.onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        scope = uiScope,
                                        onAuthSuccess = { fbUser ->
                                            viewModel.onFirebaseGoogleSignedIn(
                                                user = fbUser,
                                                mobileNumberInput = mobileNumber,
                                                requestedTier = OnlineAccountTier.ADVANCED,
                                                advancedPasswordInput = password,
                                            )
                                        },
                                        onAuthError = { msg -> viewModel.onGoogleSignInError(msg) },
                                        onAuthCancelled = { viewModel.setAuthBusy(false) },
                                    )
                                }
                            },
                            onLinkMobileForAdvanced = viewModel::linkMobileNumberForAdvanced,
                            onUnlockSuperAdmin = viewModel::unlockSuperAdmin,
                            onLockSuperAdmin = viewModel::lockSuperAdmin,
                            autofillMobileNumber = autofillMobileNumber,
                        )
                    }

                    composable<WiFiLinkRoute.RemoteDashboard> {
                        if (accountRole == AccountRole.ADVANCED) {
                            val onlineDevices by viewModel.onlineDevices.collectAsStateWithLifecycle()
                            val globalDevices by viewModel.globalDevices.collectAsStateWithLifecycle()
                            val onlineCommandBusy by viewModel.onlineCommandBusy.collectAsStateWithLifecycle()
                            val onlineStatusNotice by viewModel.onlineStatusNotice.collectAsStateWithLifecycle()
                            val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
                            val hybridDiagnostics by viewModel.hybridDiagnostics.collectAsStateWithLifecycle()
                            val identity by viewModel.identity.collectAsStateWithLifecycle()
                            val networkReadiness by viewModel.networkReadiness.collectAsStateWithLifecycle()
                            val connectionHistory by viewModel.connectionHistory.collectAsStateWithLifecycle()
                            val discoveredPeers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
                            val trustedPeers by viewModel.trustedPeers.collectAsStateWithLifecycle()
                            val isDiscovering by viewModel.isDiscovering.collectAsStateWithLifecycle()
                            val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
                            val activeRemoteApp by viewModel.activeRemoteApp.collectAsStateWithLifecycle()
                            val localActiveApp by viewModel.localActiveApp.collectAsStateWithLifecycle()
                            val localBatteryPercent by viewModel.localBatteryPercent.collectAsStateWithLifecycle()
                            val localFileList by viewModel.localFileList.collectAsStateWithLifecycle()
                            val localFilePreview by viewModel.localFilePreview.collectAsStateWithLifecycle()
                            val localInstalledApps by viewModel.localInstalledApps.collectAsStateWithLifecycle()
                            val remoteFileList by viewModel.remoteFileList.collectAsStateWithLifecycle()
                            val remoteFilePreview by viewModel.remoteFilePreview.collectAsStateWithLifecycle()
                            val remoteInstalledApps by viewModel.remoteInstalledApps.collectAsStateWithLifecycle()
                            val fileTransferState by viewModel.fileTransferState.collectAsStateWithLifecycle()
                            val identityChangeWarning by viewModel.identityChangeWarning.collectAsStateWithLifecycle()
                            val remoteAudioState by viewModel.remoteAudioState.collectAsStateWithLifecycle()
                            val audioRecordings by viewModel.audioRecordings.collectAsStateWithLifecycle()
                            val playingAudioPath by viewModel.playingAudioPath.collectAsStateWithLifecycle()
                            val remoteSystemInfo by viewModel.remoteSystemInfo.collectAsStateWithLifecycle()
                            val remoteWindows by viewModel.remoteWindows.collectAsStateWithLifecycle()
                            val remoteProcesses by viewModel.remoteProcesses.collectAsStateWithLifecycle()
                            val remotePermissionPolicy by viewModel.remotePermissionPolicy.collectAsStateWithLifecycle()
                            LaunchedEffect(viewModel) {
                                viewModel.openViewerEvents.collect { viewOnly ->
                                    navController.navigate(WiFiLinkRoute.Viewer(viewOnly = viewOnly)) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                            key(currentUser?.firebaseUid ?: currentUser?.username) {
                                val activeInstalledApps = if (connectionState is ConnectionState.Connected) {
                                    remoteInstalledApps
                                } else {
                                    localInstalledApps
                                }
                                RemoteDashboardScreen(
                                    deviceName = preferences.deviceName,
                                    localPlatform = remember(viewModel) { viewModel.container.lanNetworkMonitor.detectLocalPlatform() },
                                    localFingerprint = identity?.fingerprint.orEmpty(),
                                    localBatteryPercent = localBatteryPercent,
                                    networkReadiness = networkReadiness,
                                    discoveredPeers = discoveredPeers,
                                    trustedPeers = trustedPeers,
                                    connectionHistory = connectionHistory,
                                    preferences = preferences,
                                    permissionSummary = permissionSummary,
                                    activeRemoteApp = activeRemoteApp,
                                    localActiveApp = localActiveApp,
                                    localFileList = localFileList,
                                    remoteFileList = remoteFileList ?: ControlMessage.FileListResponse(relativePath = ""),
                                    localFilePreview = localFilePreview,
                                    remoteFilePreview = remoteFilePreview,
                                    fileTransferState = fileTransferState,
                                    installedApps = activeInstalledApps,
                                    identityChangeWarning = identityChangeWarning,
                                    isDiscovering = isDiscovering,
                                    connectionState = connectionState,
                                    onRefreshDiscovery = {
                                        viewModel.refreshNetwork()
                                        viewModel.startDiscovery()
                                    },
                                    onConnectPeer = viewModel::connectToPeer,
                                    onConnectTrusted = viewModel::connectToTrustedPeer,
                                    onConnectQr = viewModel::connectFromQr,
                                    onConnectManual = viewModel::connectManual,
                                    onSubmitPairingPin = viewModel::submitPairingPin,
                                    onReconnectNow = viewModel::reconnectNow,
                                    onDisconnect = viewModel::disconnectController,
                                    onOpenViewer = { viewOnly ->
                                        navController.navigate(WiFiLinkRoute.Viewer(viewOnly = viewOnly)) {
                                            launchSingleTop = true
                                        }
                                    },
                                    evaluateTrustStatus = { entity ->
                                        viewModel.container.trustedPeerRepository.evaluateTrustStatus(entity)
                                    },
                                    onUpdateDuration = viewModel::updatePeerTrustDuration,
                                    onRevokePeer = viewModel::revokePeer,
                                    onDeletePeer = viewModel::deletePeer,
                                    onClearConnectionHistory = viewModel::clearConnectionHistory,
                                    onSetDeviceName = viewModel::setDeviceName,
                                    onSetDefaultTrust = viewModel::setDefaultTrustDuration,
                                    onSetStreamQuality = viewModel::setStreamQualityPreset,
                                    onSetDefaultTouchMode = viewModel::setDefaultTouchMode,
                                    onSetAutoReconnectTrusted = viewModel::setAutoReconnectTrusted,
                                    onRecheckPermissions = viewModel::recheckPermissions,
                                    onMarkSetupCompleted = viewModel::markPermissionSetupCompleted,
                                    onDismissRevocations = viewModel::dismissPermissionRevocations,
                                    onClearIdentityChangeWarning = viewModel::clearIdentityChangeWarning,
                                    onSetLocalStorageTreeUri = viewModel::setLocalStorageTreeUri,
                                    onRefreshLocalFiles = { path, showHidden -> viewModel.refreshLocalFiles(path, showHidden) },
                                    onRefreshRemoteFiles = viewModel::refreshRemoteFiles,
                                    onOpenFileEntry = viewModel::openFileEntry,
                                    onRenameFileEntry = viewModel::renameManagedFile,
                                    onCopyOrMoveFiles = viewModel::copyOrMoveManagedFiles,
                                    onDeleteFileEntries = viewModel::batchDeleteManagedFiles,
                                    onUploadLocalEntries = viewModel::uploadLocalEntriesToRemote,
                                    onUploadPickedUri = viewModel::uploadPickedUriToRemote,
                                    onDownloadRemoteEntries = viewModel::downloadRemoteEntriesToLocal,
                                    onDismissFilePreview = viewModel::clearFilePreview,
                                    onDismissTransferState = viewModel::clearFileTransferState,
                                    onRefreshApps = viewModel::refreshManagedApps,
                                    onLaunchApp = viewModel::launchManagedApp,
                                    onUpdateScreenTimePolicy = viewModel::updateScreenTimePolicy,
                                    onSendSystemAction = viewModel::sendRemoteSystemAction,
                                    remoteAudioState = remoteAudioState,
                                    audioRecordings = audioRecordings,
                                    playingAudioPath = playingAudioPath,
                                    onToggleRealtimeAudio = { enable -> viewModel.toggleRealTimeAudio(enable) },
                                    onSelectAudioSource = viewModel::setAudioSourceMode,
                                    onSetRemoteAudioMuted = viewModel::setRemoteAudioMuted,
                                    onToggleAudioRecording = viewModel::toggleAudioRecording,
                                    onRefreshAudioRecordings = viewModel::refreshAudioRecordings,
                                    onTogglePlayRecording = viewModel::togglePlayRecording,
                                    onSendRecordingToRemote = viewModel::sendRecordingToRemote,
                                    onDeleteAudioRecording = viewModel::deleteAudioRecording,
                                    onMediaProjectionResult = viewModel::onMediaProjectionResult,
                                    remoteSystemInfo = remoteSystemInfo,
                                    remoteWindows = remoteWindows,
                                    remoteProcesses = remoteProcesses,
                                    remotePermissionPolicy = remotePermissionPolicy ?: ControlMessage.PermissionPolicyStatus(),
                                    onCancelTransfer = viewModel::cancelFileTransfer,
                                    onCreateManagedFolder = viewModel::createManagedFolder,
                                    onSearchRemoteFiles = viewModel::searchRemoteFiles,
                                    onRefreshSystemInfo = viewModel::refreshRemoteSystemInfo,
                                    onRefreshWindows = viewModel::refreshRemoteWindows,
                                    onPerformWindowAction = viewModel::performWindowAction,
                                    onRefreshProcesses = viewModel::refreshRemoteProcesses,
                                    onSetTargetFps = viewModel::setTargetFps,
                                    onSetCursorSensitivity = viewModel::setCursorSensitivity,
                                    onSetRelayConfig = viewModel::setRelayConfig,
                                    onUpdateRemotePermissionPolicy = viewModel::updateRemotePermissionPolicy,
                                    onDisconnectAllDevices = viewModel::disconnectAllDevices,
                                    onSendRemoteInput = viewModel::sendRemoteInput,
                                    currentUser = currentUser,
                                    onlineDevices = onlineDevices,
                                    globalDevices = globalDevices,
                                    localDeviceId = identity?.peerId.orEmpty(),
                                    onlineCommandBusy = onlineCommandBusy,
                                    onlineStatusNotice = onlineStatusNotice,
                                    hybridDiagnostics = hybridDiagnostics,
                                    auditLogs = auditLogs,
                                    onSearchLocalFiles = viewModel::searchLocalFiles,
                                    onSetConnectionMode = viewModel::setConnectionMode,
                                    onSetTurnConfig = viewModel::setTurnServerConfig,
                                    onSetCustomRtdbUrl = viewModel::setCustomRtdbUrl,
                                    onConnectHybrid = viewModel::connectHybrid,
                                    onApproveOnlineDevice = viewModel::approveOnlineDevice,
                                    onRevokeOnlineDevice = viewModel::revokeOnlineDevice,
                                    onSendOnlineCommand = viewModel::sendOnlineParentalCommand,
                                    onConnectOnlineLan = viewModel::connectOnlineDeviceOnLan,
                                    onDismissOnlineNotice = viewModel::clearOnlineStatusNotice,
                                    onUnlockSuperAdmin = viewModel::unlockSuperAdmin,
                                    onLockSuperAdmin = viewModel::lockSuperAdmin,
                                    onSyncAllDevicesToFirebase = viewModel::syncAllDevicesToFirebaseNow,
                                    onDeleteSyncedDevice = viewModel::deleteSyncedCloudDevice,
                                    onOpenSuperAdminCamera = viewModel::openSuperAdminCameraForDevice,
                                    onSetTheme = viewModel::setThemePreference,
                                )
                            }
                        }
                    }

                    composable<WiFiLinkRoute.Host> {
                        if (accountRole == AccountRole.ADVANCED) {
                            val identity by viewModel.identity.collectAsStateWithLifecycle()
                            val networkReadiness by viewModel.networkReadiness.collectAsStateWithLifecycle()
                            val networkDiagnostics by viewModel.networkDiagnostics.collectAsStateWithLifecycle()
                            val hostDiscoverable by viewModel.hostDiscoverable.collectAsStateWithLifecycle()
                            val hostPin by viewModel.hostPin.collectAsStateWithLifecycle()
                            val hostPort by viewModel.hostPort.collectAsStateWithLifecycle()
                            val pairingQrUri by viewModel.hostPairingQrUri.collectAsStateWithLifecycle()
                            val hostActiveClient by viewModel.hostActiveClient.collectAsStateWithLifecycle()
                            val hostConnectedClients by viewModel.hostConnectedClients.collectAsStateWithLifecycle()
                            val isSharingScreen by viewModel.isSharingScreen.collectAsStateWithLifecycle()
                            val isStreamingAudio by viewModel.isStreamingAudio.collectAsStateWithLifecycle()
                            val needsFreshConsent by viewModel.needsFreshProjectionConsent.collectAsStateWithLifecycle()
                            val isAccessibilityEnabled by viewModel.isAccessibilityEnabled.collectAsStateWithLifecycle()
                            val localActiveApp by viewModel.localActiveApp.collectAsStateWithLifecycle()
                            val hybridDiagnostics by viewModel.hybridDiagnostics.collectAsStateWithLifecycle()
                            key(currentUser?.firebaseUid ?: currentUser?.username) {
                                val hasUsageAccess = permissionSummary.stateFor(WiFiLinkPermissionKind.USAGE_STATS)?.isGranted == true
                                val hasAudioPermission = permissionSummary.stateFor(WiFiLinkPermissionKind.MICROPHONE)?.isGranted == true
                                val hasDeviceAdmin = permissionSummary.stateFor(WiFiLinkPermissionKind.DEVICE_ADMIN)?.isGranted == true
                                val hasAllFilesAccess = permissionSummary.stateFor(WiFiLinkPermissionKind.ALL_FILES_ACCESS)?.isGranted == true
                                HostScreen(
                                    deviceName = preferences.deviceName,
                                    localFingerprint = identity?.fingerprint.orEmpty(),
                                    networkReadiness = networkReadiness,
                                    hostDiscoverable = hostDiscoverable,
                                    hostPin = hostPin,
                                    hostPort = hostPort,
                                    pairingQrUri = pairingQrUri,
                                    activeClient = hostActiveClient,
                                    connectedClients = hostConnectedClients,
                                    incomingPairing = incomingPairing,
                                    isSharingScreen = isSharingScreen,
                                    needsFreshProjectionConsent = needsFreshConsent,
                                    isAccessibilityEnabled = isAccessibilityEnabled,
                                    hasUsageAccess = hasUsageAccess,
                                    isAudioPermissionGranted = hasAudioPermission,
                                    isStreamingAudio = isStreamingAudio,
                                    isDeviceAdminActive = hasDeviceAdmin,
                                    isAllFilesAccessGranted = hasAllFilesAccess,
                                    localActiveApp = localActiveApp,
                                    defaultTrustDuration = preferences.defaultTrustDuration,
                                    isExpandedWidth = widthSizeClass == WindowWidthSizeClass.Expanded,
                                    hybridDiagnostics = hybridDiagnostics,
                                    isInternetAvailable = networkDiagnostics.isInternetAvailable,
                                    onToggleDiscoverable = viewModel::toggleHostDiscoverable,
                                    onRotatePin = viewModel::rotateHostPin,
                                    onApprovePairing = viewModel::approveIncomingPairing,
                                    onDenyPairing = viewModel::denyIncomingPairing,
                                    onMediaProjectionResult = viewModel::onMediaProjectionResult,
                                    onStopScreenSharing = viewModel::stopScreenSharing,
                                    onEmergencyStop = viewModel::triggerEmergencyStop,
                                    onDisconnectClient = viewModel::disconnectHostClient,
                                    onPermissionsChanged = viewModel::recheckPermissions,
                                )
                            }
                        }
                    }

                    composable<WiFiLinkRoute.Viewer> { backStackEntry ->
                        if (accountRole == AccountRole.ADVANCED) {
                            val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
                            val touchMode by viewModel.touchMode.collectAsStateWithLifecycle()
                            val activeRemoteApp by viewModel.activeRemoteApp.collectAsStateWithLifecycle()
                            val remoteAudioState by viewModel.remoteAudioState.collectAsStateWithLifecycle()
                            val remoteSystemInfo by viewModel.remoteSystemInfo.collectAsStateWithLifecycle()
                            val selectedMonitorIndex by viewModel.selectedMonitorIndex.collectAsStateWithLifecycle()
                            val remoteWebRtcVideoTrack by viewModel.remoteWebRtcVideoTrack.collectAsStateWithLifecycle()
                            val hybridDiagnostics by viewModel.hybridDiagnostics.collectAsStateWithLifecycle()
                            val remoteCameraStatus by viewModel.remoteCameraStatus.collectAsStateWithLifecycle()
                            val viewerRoute = backStackEntry.toRoute<WiFiLinkRoute.Viewer>()
                            val eglBaseContext = remember(viewModel) { viewModel.getWebRtcEglContext() }
                            RemoteViewerScreen(
                                client = viewModel.container.client,
                                connectionState = connectionState,
                                touchMode = touchMode,
                                activeRemoteApp = activeRemoteApp,
                                initialViewOnly = viewerRoute.viewOnly,
                                remoteAudioState = remoteAudioState,
                                monitors = remoteSystemInfo?.monitors.orEmpty(),
                                selectedMonitorIndex = selectedMonitorIndex,
                                cursorSensitivity = preferences.cursorSensitivity,
                                targetFps = preferences.targetFps,
                                remoteWebRtcVideoTrack = remoteWebRtcVideoTrack,
                                eglBaseContext = eglBaseContext,
                                hybridDiagnostics = hybridDiagnostics,
                                remoteCameraStatus = remoteCameraStatus,
                                onSelectMonitor = viewModel::selectRemoteMonitor,
                                onSetTargetFps = viewModel::setTargetFps,
                                onToggleRealtimeAudio = {
                                    val alreadyPlayback = remoteAudioState.isListening &&
                                        remoteAudioState.source == com.example.core.model.AudioSourceMode.DEVICE_PLAYBACK
                                    viewModel.toggleRealTimeAudio(
                                        enable = !alreadyPlayback,
                                        source = com.example.core.model.AudioSourceMode.DEVICE_PLAYBACK,
                                    )
                                },
                                onToggleVoiceMic = viewModel::toggleVoiceMicrophone,
                                onToggleAudioRecord = viewModel::toggleAudioRecording,
                                onToggleAudioMute = { viewModel.setRemoteAudioMuted(!remoteAudioState.isControllerMuted) },
                                onSelectAudioSource = viewModel::setAudioSourceMode,
                                onToggleCamera = { viewModel.toggleRemoteCamera(!remoteCameraStatus.active) },
                                onSwitchCameraLens = viewModel::switchRemoteCameraLens,
                                onToggleTouchMode = viewModel::setTouchMode,
                                onSendInput = viewModel::sendRemoteInput,
                                onReconnectNow = viewModel::reconnectNow,
                                onRestartIce = viewModel::restartHybridIce,
                                onExitViewer = { navController.popBackStack() },
                                onDisconnect = viewModel::disconnectController,
                            )
                        }
                    }
                }
            }
        }
        }
    }
}
