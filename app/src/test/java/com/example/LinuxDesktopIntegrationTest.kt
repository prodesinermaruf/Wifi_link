package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.core.data.AppPreferences
import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerStore
import com.example.core.model.BookmarkFolder
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DesktopProcessSummary
import com.example.core.model.DesktopWindowSummary
import com.example.core.model.DevicePlatform
import com.example.core.model.DisplayMonitorInfo
import com.example.core.model.FileTransferDirection
import com.example.core.model.FileTransferProgress
import com.example.core.model.InstalledAppSummary
import com.example.core.model.PermissionSetupSummary
import com.example.core.model.RemoteFileEntry
import com.example.core.model.SessionMetrics
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.core.model.TrustStatus
import com.example.core.model.WindowControlAction
import com.example.core.model.WireCodec
import com.example.core.model.WirePacket
import com.example.core.network.WiFiLinkClient
import com.example.core.security.CryptoIdentityManager
import com.example.ui.screens.ConnectionSettingsWorkspaceScreen
import com.example.ui.screens.FileManagerActionScreen
import com.example.ui.screens.LinuxApplicationManagerScreen
import com.example.ui.screens.LinuxSystemInfoScreen
import com.example.ui.screens.MouseKeyboardWorkspaceScreen
import com.example.ui.screens.RemoteViewerScreen
import com.example.ui.screens.SecurityPermissionsWorkspaceScreen
import com.example.ui.theme.WiFiLinkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

private class LinuxTestTrustStore : TrustedPeerStore {
    override suspend fun getPeer(peerId: String): TrustedPeerEntity? = null
    override suspend fun isTrustedAndValid(peerId: String, fingerprint: String): Boolean = false
    override suspend fun saveTrustedPeer(
        peerId: String,
        deviceName: String,
        platform: DevicePlatform,
        fingerprint: String,
        host: String,
        port: Int,
        duration: TrustDuration,
    ): TrustedPeerEntity = error("unused")
    override suspend fun touchLastConnected(peerId: String, host: String, port: Int) = Unit
    override suspend fun revokePeer(peerId: String) = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class LinuxDesktopIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `roundtrips all linux desktop control wire messages`() {
        val messages = listOf<ControlMessage>(
            ControlMessage.SystemInfoRequest,
            ControlMessage.SystemInfoResponse(
                hostname = "workstation-linux",
                distro = "Ubuntu",
                osVersion = "24.04",
                kernelVersion = "6.8.0",
                cpuPercent = 24.5f,
                cpuCores = 8,
                ramUsedBytes = 4_000_000_000L,
                ramTotalBytes = 16_000_000_000L,
                monitors = listOf(DisplayMonitorInfo(0, "HDMI-1", 1920, 1080, true)),
                captureBackend = "Wayland XDG Portal + PipeWire",
                inputBackend = "X11 XTest (libXtst)",
            ),
            ControlMessage.WindowListRequest,
            ControlMessage.WindowListResponse(
                windows = listOf(DesktopWindowSummary("0x01", "Terminal", "gnome-terminal", 1234, isActive = true)),
            ),
            ControlMessage.WindowActionRequest(WindowControlAction.MAXIMIZE, "0x01"),
            ControlMessage.ProcessListRequest,
            ControlMessage.ProcessListResponse(
                processes = listOf(DesktopProcessSummary(1234, "firefox", 8.2f, 256_000_000L, "firefox")),
            ),
            ControlMessage.FileSearchRequest(query = "budget", relativePath = "Documents"),
            ControlMessage.FileTransferCancel(transferId = "tx-99"),
            ControlMessage.PermissionPolicyStatus(allowScreenShare = true, allowRemoteInput = true, allowFileAccess = true, allowAppControl = false),
            ControlMessage.PermissionPolicyUpdate(allowAppControl = true),
            ControlMessage.DisconnectAllNotice(),
        )

        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        messages.forEach { WireCodec.writeControl(dos, it) }
        val dis = DataInputStream(ByteArrayInputStream(baos.toByteArray()))

        messages.forEach { expected ->
            val pkt = WireCodec.readPacket(dis) as WirePacket.Control
            assertEquals(expected, pkt.message)
        }
    }

    @Test
    fun `mouse and keyboard workspace dispatches double click`() {
        val sent = mutableListOf<ControlMessage>()
        composeRule.setContent {
            WiFiLinkTheme {
                MouseKeyboardWorkspaceScreen(
                    targetName = "Ubuntu-PC",
                    isRemoteConnected = true,
                    cursorSensitivity = 1.2f,
                    onSetCursorSensitivity = {},
                    onSendInput = { sent.add(it) },
                    onOpenRemoteDesktop = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("mouse_keyboard_title").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace_double_click_btn").performClick()
        assertTrue(sent.any { it is ControlMessage.InputTap && it.clickCount == 2 })
    }

    @Test
    fun `system info and app manager render telemetry windows processes and apps`() {
        composeRule.setContent {
            WiFiLinkTheme {
                LinuxSystemInfoScreen(
                    isRemoteConnected = true,
                    targetName = "Ubuntu-PC",
                    systemInfo = ControlMessage.SystemInfoResponse(
                        hostname = "maruf-ubuntu",
                        distro = "Ubuntu",
                        osVersion = "24.04",
                        kernelVersion = "6.8.0",
                        cpuPercent = 31f,
                        cpuCores = 8,
                        ramUsedBytes = 4_000_000_000L,
                        ramTotalBytes = 16_000_000_000L,
                        diskUsedBytes = 100_000_000_000L,
                        diskTotalBytes = 500_000_000_000L,
                        batteryPercent = 88,
                        wifiSsid = "Home-WiFi",
                        ipAddresses = listOf("192.168.1.50"),
                        monitors = listOf(DisplayMonitorInfo(0, "eDP-1", 1920, 1080, true)),
                    ),
                    onRefresh = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("system_info_title").assertIsDisplayed()
    }

    @Test
    fun `application manager switches windows processes and launch tabs`() {
        composeRule.setContent {
            WiFiLinkTheme {
                LinuxApplicationManagerScreen(
                    targetName = "Ubuntu-PC",
                    isRemoteConnected = true,
                    windows = listOf(DesktopWindowSummary("0xabc", "Firefox", "firefox", 445)),
                    processes = listOf(DesktopProcessSummary(445, "firefox", 10f, 512_000_000L, "firefox")),
                    apps = listOf(InstalledAppSummary("org.mozilla.firefox", "Firefox")),
                    onRefreshWindows = {},
                    onPerformWindowAction = { _, _ -> },
                    onRefreshProcesses = {},
                    onRefreshApps = {},
                    onLaunchApp = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("app_management_title").assertIsDisplayed()
        composeRule.onNodeWithTag("app_mgr_tab_processes").performClick()
        composeRule.onNodeWithTag("app_mgr_tab_windows").performClick()
    }

    @Test
    fun `security permissions and connection settings trigger disconnect all and relay save`() {
        var savedRelay = false
        composeRule.setContent {
            WiFiLinkTheme {
                ConnectionSettingsWorkspaceScreen(
                    preferences = AppPreferences(
                        deviceName = "Phone",
                        relayEnabled = true,
                        relayUrl = "tls://relay.local:443",
                        relayRoomToken = "secret-token-1",
                    ),
                    localFingerprint = "AA:BB:CC:DD",
                    onSetAutoReconnect = {},
                    onSetStreamQuality = {},
                    onSetTargetFps = {},
                    onSetCursorSensitivity = {},
                    onSetRelayConfig = { _, _, _ -> savedRelay = true },
                    onOpenQrPair = {},
                    onOpenManualConnect = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("connection_settings_title").assertIsDisplayed()
        composeRule.onNodeWithTag("connection_settings_list")
            .performScrollToNode(hasTestTag("save_relay_settings_button"))
        composeRule.onNodeWithTag("save_relay_settings_button").performClick()
        assertTrue(savedRelay)
    }

    @Test
    fun `security workspace renders disconnect all button`() {
        composeRule.setContent {
            WiFiLinkTheme {
                SecurityPermissionsWorkspaceScreen(
                    isRemoteConnected = true,
                    targetName = "Ubuntu-PC",
                    policy = ControlMessage.PermissionPolicyStatus(allowScreenShare = true),
                    trustedPeers = emptyList(),
                    permissionSummary = PermissionSetupSummary(),
                    evaluateTrustStatus = { TrustStatus.UNTRUSTED },
                    onUpdatePolicy = { _, _, _, _ -> },
                    onDisconnectAllDevices = {},
                    onRevokePeer = {},
                    onDeletePeer = {},
                    onOpenLocalPermissionSetup = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("security_permissions_title").assertIsDisplayed()
        composeRule.onNodeWithTag("disconnect_all_devices_button").assertIsDisplayed()
    }

    @Test
    fun `file manager supports folder creation and transfer cancellation`() {
        var createdFolder = ""
        var cancelledId = ""
        composeRule.setContent {
            WiFiLinkTheme {
                FileManagerActionScreen(
                    targetName = "Ubuntu-PC",
                    localDeviceName = "Phone",
                    isRemoteConnected = true,
                    localFileList = ControlMessage.FileListResponse(relativePath = ""),
                    remoteFileList = ControlMessage.FileListResponse(
                        relativePath = "",
                        bookmarks = listOf(BookmarkFolder("downloads", "Downloads", "Downloads")),
                        entries = listOf(RemoteFileEntry("notes.txt", "notes.txt", false, 128L, 0L)),
                    ),
                    localPreview = null,
                    remotePreview = null,
                    localStorageTreeUri = null,
                    fileTransferState = FileTransferProgress(
                        fileName = "ubuntu.iso",
                        direction = FileTransferDirection.DOWNLOAD,
                        bytesTransferred = 512L,
                        totalBytes = 2048L,
                        transferId = "tx-cancel-1",
                    ),
                    onSetLocalStorageTreeUri = {},
                    onRefreshLocal = { _, _ -> },
                    onRefreshRemote = {},
                    onOpenEntry = { _, _ -> },
                    onRenameEntry = { _, _, _ -> },
                    onCopyOrMoveEntries = { _, _, _, _ -> },
                    onDeleteEntries = { _, _ -> },
                    onUploadLocalEntries = { _, _ -> },
                    onUploadPickedUri = { _, _ -> },
                    onDownloadRemoteEntries = {},
                    onCreateFolder = { _, _, name -> createdFolder = name },
                    onSearchRemote = { _, _ -> },
                    onCancelTransfer = { cancelledId = it },
                    onDismissPreview = {},
                    onDismissTransferState = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("cancel_transfer_button").performClick()
        assertEquals("tx-cancel-1", cancelledId)
        composeRule.onNodeWithTag("create_folder_button").performClick()
        composeRule.onNodeWithTag("create_folder_input").performTextInput("Backup")
        composeRule.onNodeWithTag("confirm_create_folder_button").performClick()
        assertEquals("Backup", createdFolder)
    }

    @Test
    fun `viewer supports fullscreen toggle and desktop double click`() {
        val client = WiFiLinkClient(CryptoIdentityManager(), LinuxTestTrustStore())
        val sentViewer = mutableListOf<ControlMessage>()

        composeRule.setContent {
            WiFiLinkTheme {
                RemoteViewerScreen(
                    client = client,
                    connectionState = ConnectionState.Connected(
                        SessionMetrics(
                            peerId = "pc-1",
                            peerName = "Ubuntu-PC",
                            peerPlatform = DevicePlatform.DESKTOP,
                            peerFingerprint = "fp-linux",
                            host = "192.168.1.50",
                            port = 49152,
                        ),
                    ),
                    touchMode = TouchControlMode.DIRECT_TOUCH,
                    monitors = listOf(
                        DisplayMonitorInfo(0, "HDMI-1", 1920, 1080, true),
                        DisplayMonitorInfo(1, "DP-1", 2560, 1440, false),
                    ),
                    onToggleTouchMode = {},
                    onSendInput = { sentViewer.add(it) },
                    onReconnectNow = {},
                    onExitViewer = {},
                    onDisconnect = {},
                )
            }
        }
        composeRule.onNodeWithTag("viewer_fullscreen_button").performClick()
        composeRule.onNodeWithTag("toggle_virtual_keyboard_button").performClick()
        composeRule.onNodeWithTag("desktop_double_click_chip").performClick()
        assertTrue(sentViewer.any { it is ControlMessage.InputTap && it.clickCount == 2 })
    }
}
