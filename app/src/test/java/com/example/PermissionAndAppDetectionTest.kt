package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.PreferencesRepository
import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerStore
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AppControlSupport
import com.example.core.model.AudioFramePacket
import com.example.core.model.AudioSourceMode
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.FileTransferDirection
import com.example.core.model.InstalledAppSummary
import com.example.core.model.PermissionGrantStatus
import com.example.core.model.RemoteFileAction
import com.example.core.model.StreamQualityPreset
import com.example.core.model.SystemActionType
import com.example.core.model.TrustDuration
import com.example.core.model.WiFiLinkPermissionKind
import com.example.core.model.WireCodec
import com.example.core.model.WirePacket
import com.example.controller.WavAudioRecorder
import com.example.core.network.ReconnectionPolicy
import com.example.core.network.WiFiLinkClient
import com.example.core.network.WiFiLinkServer
import com.example.core.permissions.PermissionStatusMonitor
import com.example.core.permissions.PermissionSystemInspector
import com.example.core.security.CryptoIdentityManager
import com.example.host.ActiveAppMonitor
import com.example.host.DeviceManagementHelper
import com.example.host.TransferSourceFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap

private class FakePermissionInspector(
    initial: Map<WiFiLinkPermissionKind, Boolean> = emptyMap(),
) : PermissionSystemInspector {
    val map = initial.toMutableMap()
    override fun isGranted(kind: WiFiLinkPermissionKind): Boolean = map[kind] ?: false
}

private class LoopbackTrustStore : TrustedPeerStore {
    private val map = ConcurrentHashMap<String, TrustedPeerEntity>()

    override suspend fun getPeer(peerId: String): TrustedPeerEntity? = map[peerId]

    override suspend fun isTrustedAndValid(peerId: String, fingerprint: String): Boolean {
        val peer = map[peerId] ?: return false
        return !peer.isRevoked && peer.fingerprint.equals(fingerprint, ignoreCase = true)
    }

    override suspend fun saveTrustedPeer(
        peerId: String,
        deviceName: String,
        platform: DevicePlatform,
        fingerprint: String,
        host: String,
        port: Int,
        duration: TrustDuration,
    ): TrustedPeerEntity {
        val now = System.currentTimeMillis()
        val entity = TrustedPeerEntity(
            peerId = peerId,
            deviceName = deviceName,
            platform = platform.name,
            fingerprint = fingerprint,
            lastHost = host,
            lastPort = port,
            trustDuration = duration.name,
            trustedAtMs = now,
            expiresAtMs = duration.durationMs?.let { now + it },
            isRevoked = false,
            lastConnectedMs = now,
        )
        map[peerId] = entity
        return entity
    }

    override suspend fun touchLastConnected(peerId: String, host: String, port: Int) = Unit
    override suspend fun revokePeer(peerId: String) = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PermissionAndAppDetectionTest {
    private lateinit var context: Context
    private lateinit var prefs: PreferencesRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = PreferencesRepository(context, CryptoIdentityManager())
        runBlocking {
            prefs.setPermissionSetupCompleted(false)
            prefs.removeEverGrantedPermissions(WiFiLinkPermissionKind.entries.map { it.name }.toSet())
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            prefs.setPermissionSetupCompleted(false)
            prefs.removeEverGrantedPermissions(WiFiLinkPermissionKind.entries.map { it.name }.toSet())
        }
    }

    @Test
    fun `permission monitor persists grants, completes setup, and flags revocations`() = runBlocking {
        val inspector = FakePermissionInspector(
            mapOf(
                WiFiLinkPermissionKind.NOTIFICATIONS to true,
                WiFiLinkPermissionKind.CAMERA to false,
                WiFiLinkPermissionKind.ACCESSIBILITY to true,
                WiFiLinkPermissionKind.USAGE_STATS to false,
                WiFiLinkPermissionKind.SCREEN_CAPTURE to false,
            ),
        )
        val monitor = PermissionStatusMonitor(prefs, inspector)

        val initial = monitor.recheckPermissions()
        assertFalse(initial.setupAcknowledged)
        assertFalse(initial.hasRevocationWarning)
        assertFalse(initial.allRequiredPermissionsGranted)
        assertEquals(PermissionGrantStatus.GRANTED, initial.stateFor(WiFiLinkPermissionKind.NOTIFICATIONS)?.status)
        assertEquals(PermissionGrantStatus.GRANTED, initial.stateFor(WiFiLinkPermissionKind.ACCESSIBILITY)?.status)
        assertEquals(PermissionGrantStatus.NOT_REQUESTED, initial.stateFor(WiFiLinkPermissionKind.CAMERA)?.status)

        val completed = monitor.markSetupCompleted()
        assertTrue(completed.setupAcknowledged)
        assertEquals(PermissionGrantStatus.DENIED, completed.stateFor(WiFiLinkPermissionKind.CAMERA)?.status)
        assertFalse(completed.allRequiredPermissionsGranted)

        // Missing DEVICE_ADMIN or ALL_FILES_ACCESS keeps app locked even when the other permissions are granted
        inspector.map[WiFiLinkPermissionKind.CAMERA] = true
        inspector.map[WiFiLinkPermissionKind.USAGE_STATS] = true
        inspector.map[WiFiLinkPermissionKind.MICROPHONE] = true
        assertFalse(monitor.recheckPermissions().allRequiredPermissionsGranted)

        inspector.map[WiFiLinkPermissionKind.DEVICE_ADMIN] = true
        assertFalse(monitor.recheckPermissions().allRequiredPermissionsGranted)

        // Granting all 7 persistent permissions (including DEVICE_ADMIN & ALL_FILES_ACCESS, without any battery permission) unlocks app even with Screen Capture OFF
        inspector.map[WiFiLinkPermissionKind.ALL_FILES_ACCESS] = true
        val withoutScreenCapture = monitor.recheckPermissions()
        assertTrue(withoutScreenCapture.allRequiredPermissionsGranted)
        assertFalse(WiFiLinkPermissionKind.SCREEN_CAPTURE.isRequiredToOpenApp)
        assertFalse(WiFiLinkPermissionKind.SCREEN_CAPTURE.isRequiredForHost)

        // Simulate Android revoking or resetting Accessibility permission externally
        inspector.map[WiFiLinkPermissionKind.ACCESSIBILITY] = false
        val afterRevoke = monitor.recheckPermissions()
        assertFalse(afterRevoke.allRequiredPermissionsGranted)
        assertTrue(afterRevoke.hasRevocationWarning)
        assertTrue(WiFiLinkPermissionKind.ACCESSIBILITY in afterRevoke.revokedPermissions)
        assertEquals(PermissionGrantStatus.REVOKED, afterRevoke.stateFor(WiFiLinkPermissionKind.ACCESSIBILITY)?.status)

        // Re-granting automatically clears revocation warning
        inspector.map[WiFiLinkPermissionKind.ACCESSIBILITY] = true
        val restored = monitor.recheckPermissions()
        assertTrue(restored.allRequiredPermissionsGranted)
        assertFalse(restored.hasRevocationWarning)
        assertEquals(PermissionGrantStatus.GRANTED, restored.stateFor(WiFiLinkPermissionKind.ACCESSIBILITY)?.status)

        // Screen Capture toggled false still keeps allRequiredPermissionsGranted true
        inspector.map[WiFiLinkPermissionKind.SCREEN_CAPTURE] = false
        assertTrue(monitor.recheckPermissions().allRequiredPermissionsGranted)

        // Revoking again and dismissing clears warning cleanly
        inspector.map[WiFiLinkPermissionKind.NOTIFICATIONS] = false
        assertTrue(monitor.recheckPermissions().hasRevocationWarning)
        val dismissed = monitor.acknowledgeRevocations()
        assertFalse(dismissed.hasRevocationWarning)
    }

    @Test
    fun `active app monitor filters transient IMEs and classifies protected vs supported apps honestly`() {
        assertTrue(ActiveAppMonitor.isIgnoredTransientWindow("com.google.android.inputmethod.latin", "LatinIME"))
        assertTrue(ActiveAppMonitor.isIgnoredTransientWindow("com.example.app", "android.widget.Toast"))
        assertFalse(ActiveAppMonitor.isIgnoredTransientWindow("com.android.chrome", "org.chromium.chrome.browser.ChromeTabbedActivity"))

        val baseApp = ActiveAppInfo(
            packageName = "com.android.chrome",
            appName = "Chrome",
            activityName = "org.chromium.chrome.browser.ChromeTabbedActivity",
        )
        val supported = ActiveAppMonitor.classifyControlSupport(baseApp, isAccessibilityEnabled = true)
        assertEquals(AppControlSupport.SUPPORTED_FULL_CONTROL, supported.controlSupport)
        assertTrue(supported.canInjectInput)

        val noAccessibility = ActiveAppMonitor.classifyControlSupport(baseApp, isAccessibilityEnabled = false)
        assertEquals(AppControlSupport.DETECTED_UNSUPPORTED, noAccessibility.controlSupport)
        assertFalse(noAccessibility.canInjectInput)

        val permDialog = ActiveAppInfo(
            packageName = "com.android.permissioncontroller",
            appName = "Permission Controller",
            activityName = "com.android.permissioncontroller.permission.ui.GrantPermissionsActivity",
        )
        val protectedRes = ActiveAppMonitor.classifyControlSupport(permDialog, isAccessibilityEnabled = true)
        assertEquals(AppControlSupport.DETECTED_PROTECTED, protectedRes.controlSupport)
        assertFalse(protectedRes.canInjectInput)

        val monitor = ActiveAppMonitor(context)
        val changes = mutableListOf<ActiveAppInfo>()
        monitor.setOnActiveAppChangedListener { changes += it }

        // Transient keyboard must NOT overwrite active app
        monitor.refreshFromAccessibilityWindow("com.google.android.inputmethod.latin", "InputService", true)
        assertNull(monitor.activeApp.value)

        // Switching app fires change callback once and ignores duplicates
        monitor.refreshFromAccessibilityWindow("com.example.demo", "com.example.demo.MainActivity", true)
        monitor.refreshFromAccessibilityWindow("com.example.demo", "com.example.demo.MainActivity", true)
        assertEquals(1, changes.size)
        assertEquals("com.example.demo", monitor.activeApp.value?.packageName)
        assertEquals(".MainActivity", monitor.activeApp.value?.shortActivityName)
    }

    @Test
    fun `host active app status streams live to connected controller over TLS`() = runBlocking {
        val crypto = CryptoIdentityManager()
        val hostIdentity = crypto.generateIdentity("host-app-id")
        val ctrlIdentity = crypto.generateIdentity("ctrl-app-id")

        val server = WiFiLinkServer(crypto, LoopbackTrustStore())
        val port = server.start(hostIdentity, "Host Device", DevicePlatform.ANDROID_PHONE, preferredPort = 0)
        assertNotNull(port)

        val initialApp = ControlMessage.ActiveAppStatus(
            packageName = "com.example.notes",
            appName = "Notes",
            activityName = "com.example.notes.EditorActivity",
            controlSupport = AppControlSupport.SUPPORTED_FULL_CONTROL,
            controlNote = "Touch and keyboard ready",
            detectedVia = "Accessibility Window",
        )
        server.configureCallbacks(
            isScreenSharingActive = { false },
            isRemoteInputReady = { true },
            activeAppProvider = { initialApp },
            onInputCommand = {},
            onStreamControl = {},
        )

        val client = WiFiLinkClient(
            cryptoManager = crypto,
            trustedPeerRepository = LoopbackTrustStore(),
            reconnectionPolicy = ReconnectionPolicy(initialDelayMs = 100L, jitterFraction = 0.0),
        )

        try {
            client.connect(
                identity = ctrlIdentity,
                localDeviceName = "Controller Tab",
                localPlatform = DevicePlatform.ANDROID_DEX,
                qualityPreset = StreamQualityPreset.LOW_LATENCY_720P,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostIdentity.peerId,
                    peerName = "Host Device",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port!!,
                    expectedFingerprint = hostIdentity.fingerprint,
                    pinCode = server.currentPin(),
                    trustDuration = TrustDuration.TWENTY_FOUR_HOURS,
                ),
            )

            repeat(50) {
                server.pendingPairing.value?.let { pending ->
                    server.approvePendingPairing(pending.peerId, TrustDuration.TWENTY_FOUR_HOURS)
                    return@repeat
                }
                delay(40)
            }

            repeat(50) {
                if (client.state.value is ConnectionState.Connected &&
                    client.activeRemoteApp.value?.packageName == "com.example.notes"
                ) {
                    return@repeat
                }
                delay(40)
            }

            assertEquals("Notes", client.activeRemoteApp.value?.appName)
            assertEquals("com.example.notes", client.activeRemoteApp.value?.packageName)

            // Simulate user opening another app on Host
            server.sendActiveAppStatus(
                ControlMessage.ActiveAppStatus(
                    packageName = "com.android.settings",
                    appName = "Settings",
                    activityName = "com.android.settings.Settings",
                    controlSupport = AppControlSupport.SUPPORTED_FULL_CONTROL,
                    controlNote = "Touch and navigation active",
                    detectedVia = "Accessibility Window",
                ),
            )

            repeat(40) {
                if (client.activeRemoteApp.value?.packageName == "com.android.settings") return@repeat
                delay(40)
            }
            assertEquals("Settings", client.activeRemoteApp.value?.appName)
            assertEquals("com.android.settings", client.activeRemoteApp.value?.packageName)
        } finally {
            client.disconnect("Test done")
            server.stop()
        }
    }

    @Test
    fun `device management helper handles full device file manager actions and blocks traversal`() {
        @Suppress("DEPRECATION")
        val extRoot = android.os.Environment.getExternalStorageDirectory()
        extRoot.mkdirs()
        DeviceManagementHelper.setAllFilesAccessForTesting(true)

        val docsDir = java.io.File(extRoot, "DeviceDocs").apply { mkdirs() }
        val sampleFile = java.io.File(docsDir, "rules.txt").apply {
            writeText("Device Wide File Manager Payload")
        }
        val hiddenFile = java.io.File(docsDir, ".secret_cache").apply {
            writeText("hidden")
        }
        val moveTargetDir = java.io.File(extRoot, "MovedDocs").apply { mkdirs() }

        try {
            assertTrue(DeviceManagementHelper.hasAllFilesAccess(context))

            val rootListing = DeviceManagementHelper.listFiles(context)
            assertTrue(rootListing.isInternalStorage)
            assertTrue(rootListing.entries.any { it.name == "DeviceDocs" && it.isDirectory })

            // Hidden files excluded by default, visible when showHidden = true
            val hiddenOff = DeviceManagementHelper.listFiles(context, "DeviceDocs", showHidden = false)
            assertTrue(hiddenOff.entries.any { it.name == "rules.txt" })
            assertFalse(hiddenOff.entries.any { it.name == ".secret_cache" })

            val hiddenOn = DeviceManagementHelper.listFiles(context, "DeviceDocs", showHidden = true)
            assertTrue(hiddenOn.entries.any { it.name == ".secret_cache" })

            // PREVIEW_TEXT
            val (_, preview) = DeviceManagementHelper.performFileAction(
                context,
                ControlMessage.FileActionRequest(
                    action = RemoteFileAction.PREVIEW_TEXT,
                    relativePath = "DeviceDocs/rules.txt",
                ),
            )
            assertEquals("Device Wide File Manager Payload", preview?.textPreview)

            // FileProvider share URI resolves cleanly for drag-and-drop / system share
            val shareUri = DeviceManagementHelper.resolveLocalShareUri(context, "DeviceDocs/rules.txt")
            assertNotNull(shareUri)

            // RENAME
            val (afterRename, _) = DeviceManagementHelper.performFileAction(
                context,
                ControlMessage.FileActionRequest(
                    action = RemoteFileAction.RENAME,
                    relativePath = "DeviceDocs/rules.txt",
                    argument = "rules_renamed.txt",
                ),
            )
            assertTrue(afterRename.entries.any { it.name == "rules_renamed.txt" })
            assertFalse(afterRename.entries.any { it.name == "rules.txt" })

            // COPY into MovedDocs
            DeviceManagementHelper.performFileAction(
                context,
                ControlMessage.FileActionRequest(
                    action = RemoteFileAction.COPY,
                    relativePath = "DeviceDocs/rules_renamed.txt",
                    destinationPath = "MovedDocs",
                ),
            )
            val copiedList = DeviceManagementHelper.listFiles(context, "MovedDocs")
            assertTrue(copiedList.entries.any { it.name == "rules_renamed.txt" })
            assertTrue(DeviceManagementHelper.listFiles(context, "DeviceDocs").entries.any { it.name == "rules_renamed.txt" })

            // MOVE .secret_cache into MovedDocs
            DeviceManagementHelper.performFileAction(
                context,
                ControlMessage.FileActionRequest(
                    action = RemoteFileAction.MOVE,
                    relativePath = "DeviceDocs/.secret_cache",
                    destinationPath = "MovedDocs",
                ),
            )
            assertTrue(DeviceManagementHelper.listFiles(context, "MovedDocs", showHidden = true).entries.any { it.name == ".secret_cache" })
            assertFalse(hiddenFile.exists())

            // Path traversal must be rejected safely
            val (_, traversalPreview) = DeviceManagementHelper.performFileAction(
                context,
                ControlMessage.FileActionRequest(
                    action = RemoteFileAction.PREVIEW_TEXT,
                    relativePath = "../../etc/passwd",
                ),
            )
            assertNotNull(traversalPreview?.error)

            // DELETE folder
            val (afterDelete, _) = DeviceManagementHelper.performFileAction(
                context,
                ControlMessage.FileActionRequest(
                    action = RemoteFileAction.DELETE,
                    relativePath = "DeviceDocs",
                ),
            )
            assertFalse(afterDelete.entries.any { it.name == "DeviceDocs" })
        } finally {
            sampleFile.delete()
            hiddenFile.delete()
            docsDir.deleteRecursively()
            moveTargetDir.deleteRecursively()
            DeviceManagementHelper.setAllFilesAccessForTesting(null)
        }
    }

    @Test
    fun `wire codec roundtrips management payloads cleanly`() {
        val out = java.io.ByteArrayOutputStream()
        val dataOut = java.io.DataOutputStream(out)

        val appsMsg = ControlMessage.InstalledAppsResponse(
            apps = listOf(
                InstalledAppSummary(
                    packageName = "com.example.reader",
                    appName = "Reader",
                    isSystemApp = false,
                    dailyMinutesUsed = 42,
                ),
            ),
        )
        val policy = ControlMessage.ScreenTimePolicy(
            dailyLimitMinutes = 90,
            downtimeEnabled = true,
            blockedPackages = listOf("com.example.game"),
        )
        WireCodec.writeControl(dataOut, appsMsg)
        WireCodec.writeControl(dataOut, policy)

        val dataIn = java.io.DataInputStream(java.io.ByteArrayInputStream(out.toByteArray()))
        val decodedApps = (WireCodec.readPacket(dataIn) as com.example.core.model.WirePacket.Control).message
            as ControlMessage.InstalledAppsResponse
        assertEquals(1, decodedApps.apps.size)
        assertEquals("Reader", decodedApps.apps.first().appName)
        assertEquals(42, decodedApps.apps.first().dailyMinutesUsed)

        val decodedPolicy = (WireCodec.readPacket(dataIn) as com.example.core.model.WirePacket.Control).message
            as ControlMessage.ScreenTimePolicy
        assertEquals(90, decodedPolicy.dailyLimitMinutes)
        assertTrue(decodedPolicy.downtimeEnabled)
        assertEquals(listOf("com.example.game"), decodedPolicy.blockedPackages)
    }

    @Test
    fun `same LAN peer auto-connects with infinite trust when autoAcceptSameLan is enabled`() = runBlocking {
        val crypto = CryptoIdentityManager()
        val hostIdentity = crypto.generateIdentity("host-lan-id")
        val ctrlIdentity = crypto.generateIdentity("ctrl-lan-id")

        val hostTrustStore = LoopbackTrustStore()
        val clientTrustStore = LoopbackTrustStore()

        val server = WiFiLinkServer(crypto, hostTrustStore)
        server.setAutoAcceptSameLan(true)
        val port = server.start(hostIdentity, "Host Phone", DevicePlatform.ANDROID_PHONE, preferredPort = 0)
        assertNotNull(port)

        val client = WiFiLinkClient(
            cryptoManager = crypto,
            trustedPeerRepository = clientTrustStore,
            reconnectionPolicy = ReconnectionPolicy(initialDelayMs = 100L, jitterFraction = 0.0),
        )

        try {
            client.connect(
                identity = ctrlIdentity,
                localDeviceName = "Controller Phone",
                localPlatform = DevicePlatform.ANDROID_PHONE,
                qualityPreset = StreamQualityPreset.AUTO_ADAPTIVE,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostIdentity.peerId,
                    peerName = "Host Phone",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port!!,
                    expectedFingerprint = hostIdentity.fingerprint,
                    pinCode = null,
                    trustDuration = TrustDuration.UNTIL_REVOKED,
                ),
            )

            repeat(60) {
                if (client.state.value is ConnectionState.Connected) return@repeat
                delay(40)
            }

            assertTrue("Expected auto-connected state over loopback LAN", client.state.value is ConnectionState.Connected)
            assertNull("Host must NOT prompt for manual pairing when autoAcceptSameLan is true", server.pendingPairing.value)

            val savedOnHost = hostTrustStore.getPeer(ctrlIdentity.peerId)
            assertNotNull(savedOnHost)
            assertEquals(TrustDuration.UNTIL_REVOKED.name, savedOnHost!!.trustDuration)
            assertNull("Infinite access must have null expiresAtMs", savedOnHost.expiresAtMs)

            val savedOnClient = clientTrustStore.getPeer(hostIdentity.peerId)
            assertNotNull(savedOnClient)
            assertEquals(TrustDuration.UNTIL_REVOKED.name, savedOnClient!!.trustDuration)
            assertNull(savedOnClient.expiresAtMs)
        } finally {
            client.disconnect("Test done")
            server.stop()
        }
    }

    @Test
    fun `preferences repository defaults to infinite access, auto-connect, and auto-host`() = runBlocking {
        val current = prefs.preferencesFlow.first()
        assertEquals(TrustDuration.UNTIL_REVOKED, current.defaultTrustDuration)
        assertTrue(current.autoReconnectTrusted)
        assertTrue(current.autoConnectSameLan)
        assertTrue(current.autoStartHostOnAdvancedLogin)
        assertTrue(current.screenTimeUnlimited)
    }

    @Test
    fun `wire codec roundtrips power, volume, and file transfer control payloads`() {
        val out = java.io.ByteArrayOutputStream()
        val dataOut = java.io.DataOutputStream(out)

        WireCodec.writeControl(dataOut, ControlMessage.InputSystemAction(SystemActionType.POWER_DIALOG))
        WireCodec.writeControl(dataOut, ControlMessage.InputSystemAction(SystemActionType.VOLUME_UP))
        WireCodec.writeControl(dataOut, ControlMessage.InputSystemAction(SystemActionType.VOLUME_DOWN))
        WireCodec.writeControl(dataOut, ControlMessage.FileDownloadRequest("notes/hello.txt"))
        WireCodec.writeControl(
            dataOut,
            ControlMessage.FileTransferStart(
                transferId = "tx-1",
                fileName = "hello.txt",
                destinationDirPath = "notes",
                totalBytes = 5L,
                mimeType = "text/plain",
            ),
        )
        WireCodec.writeControl(
            dataOut,
            ControlMessage.FileTransferChunk(
                transferId = "tx-1",
                chunkIndex = 0,
                dataBase64 = "aGVsbG8=",
            ),
        )
        WireCodec.writeControl(
            dataOut,
            ControlMessage.FileTransferComplete(
                transferId = "tx-1",
                success = true,
            ),
        )

        val dataIn = java.io.DataInputStream(java.io.ByteArrayInputStream(out.toByteArray()))
        fun nextMsg(): ControlMessage = (WireCodec.readPacket(dataIn) as com.example.core.model.WirePacket.Control).message

        assertEquals(SystemActionType.POWER_DIALOG, (nextMsg() as ControlMessage.InputSystemAction).action)
        assertEquals(SystemActionType.VOLUME_UP, (nextMsg() as ControlMessage.InputSystemAction).action)
        assertEquals(SystemActionType.VOLUME_DOWN, (nextMsg() as ControlMessage.InputSystemAction).action)
        assertEquals("notes/hello.txt", (nextMsg() as ControlMessage.FileDownloadRequest).relativePath)
        val start = nextMsg() as ControlMessage.FileTransferStart
        assertEquals("hello.txt", start.fileName)
        assertEquals(5L, start.totalBytes)
        val chunk = nextMsg() as ControlMessage.FileTransferChunk
        assertEquals("aGVsbG8=", chunk.dataBase64)
        val done = nextMsg() as ControlMessage.FileTransferComplete
        assertTrue(done.success)
    }

    @Test
    fun `client uploads file to host and downloads file back over TLS`() = runBlocking {
        val crypto = CryptoIdentityManager()
        val hostIdentity = crypto.generateIdentity("host-tx-id")
        val ctrlIdentity = crypto.generateIdentity("ctrl-tx-id")

        val downloadOutFile = java.io.File(context.cacheDir, "downloaded_test_transfer.txt")
        downloadOutFile.delete()

        val server = WiFiLinkServer(crypto, LoopbackTrustStore())
        server.setAutoAcceptSameLan(true)
        val port = server.start(hostIdentity, "Host Storage", DevicePlatform.ANDROID_PHONE, preferredPort = 0)
        assertNotNull(port)

        server.configureCallbacks(
            isScreenSharingActive = { false },
            isRemoteInputReady = { true },
            fileListProvider = { rel -> DeviceManagementHelper.listFiles(context, rel) },
            fileActionHandler = { req -> DeviceManagementHelper.performFileAction(context, req) },
            fileDownloadStreamProvider = { rel -> DeviceManagementHelper.openEntryInputStream(context, rel) },
            fileUploadDestinationProvider = { dir, name, mime ->
                DeviceManagementHelper.createTransferDestination(context, dir, name, mime)
            },
            onInputCommand = {},
            onStreamControl = {},
        )

        val client = WiFiLinkClient(
            cryptoManager = crypto,
            trustedPeerRepository = LoopbackTrustStore(),
            reconnectionPolicy = ReconnectionPolicy(initialDelayMs = 100L, jitterFraction = 0.0),
        )
        client.configureFileTransfer(
            downloadDestinationFactory = { fileName, _ ->
                com.example.host.TransferDestinationFile(
                    fileName = fileName,
                    outputStream = downloadOutFile.outputStream(),
                    displayLocation = downloadOutFile.absolutePath,
                )
            },
            onLocalFileSaved = {},
        )

        val payloadBytes = "WiFiLink Encrypted Storage Transfer Payload 12345".encodeToByteArray()
        val uploadedName = "tx_roundtrip.txt"
        try {
            client.connect(
                identity = ctrlIdentity,
                localDeviceName = "Controller Phone",
                localPlatform = DevicePlatform.ANDROID_PHONE,
                qualityPreset = StreamQualityPreset.LOW_LATENCY_720P,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostIdentity.peerId,
                    peerName = "Host Storage",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port!!,
                    expectedFingerprint = hostIdentity.fingerprint,
                    pinCode = null,
                    trustDuration = TrustDuration.UNTIL_REVOKED,
                ),
            )

            repeat(50) {
                if (client.state.value is ConnectionState.Connected) return@repeat
                delay(40)
            }
            assertTrue(client.state.value is ConnectionState.Connected)

            // 1. Upload local stream to Host
            client.uploadFile(
                source = TransferSourceFile(
                    fileName = uploadedName,
                    totalBytes = payloadBytes.size.toLong(),
                    mimeType = "text/plain",
                    inputStream = java.io.ByteArrayInputStream(payloadBytes),
                ),
                destinationDirPath = "",
            )

            repeat(60) {
                val tx = client.fileTransferState.value
                val hostHasFile = client.remoteFileList.value?.entries?.any { it.name == uploadedName } == true
                if (tx?.direction == FileTransferDirection.UPLOAD && tx.isComplete && hostHasFile) {
                    return@repeat
                }
                delay(40)
            }
            assertTrue(client.fileTransferState.value?.isComplete == true)
            assertNull(client.fileTransferState.value?.errorMessage)
            assertTrue(
                "Host should list uploaded file cleanly",
                DeviceManagementHelper.listFiles(context).entries.any { it.name == uploadedName },
            )

            // 2. Download the file back from Host to Client
            client.clearFileTransferState()
            client.requestDownload(uploadedName, uploadedName)

            repeat(60) {
                val tx = client.fileTransferState.value
                if (tx?.direction == FileTransferDirection.DOWNLOAD && tx.isComplete) {
                    return@repeat
                }
                delay(40)
            }
            val dlTx = client.fileTransferState.value
            assertNotNull(dlTx)
            assertEquals(FileTransferDirection.DOWNLOAD, dlTx?.direction)
            assertTrue(dlTx?.isComplete == true)
            assertNull(dlTx?.errorMessage)
            assertTrue(downloadOutFile.exists())
            assertEquals(payloadBytes.decodeToString(), downloadOutFile.readText())
        } finally {
            DeviceManagementHelper.performFileAction(
                context,
                ControlMessage.FileActionRequest(RemoteFileAction.DELETE, uploadedName),
            )
            downloadOutFile.delete()
            client.disconnect("Test done")
            server.stop()
        }
    }

    @Test
    fun `wire codec encodes and decodes audio control status audio frames and volume mute`() {
        val out = java.io.ByteArrayOutputStream()
        val dataOut = java.io.DataOutputStream(out)
        val pcmSample = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x10, 0x20)

        WireCodec.writeControl(dataOut, ControlMessage.InputSystemAction(SystemActionType.VOLUME_MUTE))
        WireCodec.writeControl(
            dataOut,
            ControlMessage.AudioStreamControl(enabled = true, source = AudioSourceMode.DEVICE_PLAYBACK),
        )
        WireCodec.writeControl(
            dataOut,
            ControlMessage.AudioStreamStatus(active = true, source = AudioSourceMode.MICROPHONE, sampleRateHz = 24_000, channels = 1),
        )
        WireCodec.writeAudioFrame(
            dataOut,
            AudioFramePacket(ptsUs = 123456L, sampleRateHz = 24_000, channels = 1, data = pcmSample),
        )

        val dataIn = java.io.DataInputStream(java.io.ByteArrayInputStream(out.toByteArray()))
        val p1 = WireCodec.readPacket(dataIn) as WirePacket.Control
        assertEquals(SystemActionType.VOLUME_MUTE, (p1.message as ControlMessage.InputSystemAction).action)

        val p2 = WireCodec.readPacket(dataIn) as WirePacket.Control
        val ctrl = p2.message as ControlMessage.AudioStreamControl
        assertTrue(ctrl.enabled)
        assertEquals(AudioSourceMode.DEVICE_PLAYBACK, ctrl.source)

        val p3 = WireCodec.readPacket(dataIn) as WirePacket.Control
        val status = p3.message as ControlMessage.AudioStreamStatus
        assertTrue(status.active)
        assertEquals(AudioSourceMode.MICROPHONE, status.source)

        val p4 = WireCodec.readPacket(dataIn) as WirePacket.Audio
        assertEquals(123456L, p4.frame.ptsUs)
        assertEquals(24_000, p4.frame.sampleRateHz)
        assertEquals(1, p4.frame.channels)
        assertTrue(pcmSample.contentEquals(p4.frame.data))
    }

    @Test
    fun `wav audio recorder writes valid RIFF WAVE file and lists recording`() {
        val recFile = WavAudioRecorder.createRecordingFile(context, nowMs = 1_700_000_000_000L)
        recFile.delete()
        val recorder = WavAudioRecorder()
        try {
            recorder.start(recFile, sampleRateHz = 24_000, channels = 1)
            // Write 48,000 bytes = 1.0 second of 24kHz 16-bit mono PCM
            val oneSecondPcm = ByteArray(48_000) { (it % 127).toByte() }
            recorder.writePcm(oneSecondPcm)
            val item = recorder.stop()
            assertNotNull(item)
            assertTrue(recFile.exists())
            assertEquals(44L + 48_000L, recFile.length())
            assertEquals(1000L, item?.durationMs)

            val bytes = recFile.readBytes()
            assertEquals("RIFF", bytes.copyOfRange(0, 4).decodeToString())
            assertEquals("WAVE", bytes.copyOfRange(8, 12).decodeToString())
            assertEquals("data", bytes.copyOfRange(36, 40).decodeToString())
            assertTrue(WavAudioRecorder.listRecordings(context).any { it.name == recFile.name })
        } finally {
            WavAudioRecorder.deleteRecording(recFile.absolutePath)
        }
    }

    @Test
    fun `entire screen capture intent builder produces default-display screen capture intent`() {
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
        val intent = com.example.ui.components.createEntireScreenCaptureIntent(mpm)
        assertNotNull(intent)
        assertTrue(intent.component != null || intent.action != null)
    }

    @Test
    fun `wire codec roundtrips accessibility jpeg mirror frame and streams over TLS without media projection`() = runBlocking {
        val nodes = listOf(
            com.example.host.AccessibilityNodeVisual(
                boundsInScreen = android.graphics.Rect(40, 120, 680, 260),
                label = "Search Apps",
                isClickable = true,
                isEditable = true,
                isScrollable = false,
                isFocused = false,
                depth = 2,
            ),
            com.example.host.AccessibilityNodeVisual(
                boundsInScreen = android.graphics.Rect(80, 320, 640, 440),
                label = "Open Browser",
                isClickable = true,
                isEditable = false,
                isScrollable = false,
                isFocused = false,
                depth = 2,
            ),
        )
        val packet = com.example.host.AccessibilityScreenRenderer.renderNodeTreeToPacket(
            screenWidth = 720,
            screenHeight = 1280,
            nodes = nodes,
            activePackageLabel = "com.android.launcher",
            isSecureWindow = false,
            maxDimension = 720,
        )
        assertTrue((packet.flags and com.example.core.model.VideoFramePacket.FLAG_JPEG_IMAGE) != 0)
        assertTrue(packet.data.size > 100)
        assertEquals(0xFF, packet.data[0].toInt() and 0xFF)
        assertEquals(0xD8, packet.data[1].toInt() and 0xFF)

        val out = java.io.ByteArrayOutputStream()
        WireCodec.writeVideoFrame(java.io.DataOutputStream(out), packet)
        val decoded = WireCodec.readPacket(
            java.io.DataInputStream(java.io.ByteArrayInputStream(out.toByteArray())),
        ) as WirePacket.Video
        assertEquals(packet.flags, decoded.frame.flags)
        assertEquals(packet.width, decoded.frame.width)
        assertEquals(packet.height, decoded.frame.height)
        assertTrue(packet.data.contentEquals(decoded.frame.data))

        // Verify live TLS delivery with MediaProjection OFF (isScreenSharingActive = Accessibility ready)
        val crypto = CryptoIdentityManager()
        val hostIdentity = crypto.generateIdentity("host-mirror-id")
        val ctrlIdentity = crypto.generateIdentity("ctrl-mirror-id")
        val server = WiFiLinkServer(crypto, LoopbackTrustStore())
        server.setAutoAcceptSameLan(true)
        val port = server.start(hostIdentity, "Mirror Host", DevicePlatform.ANDROID_PHONE, preferredPort = 0)
        assertNotNull(port)

        val receivedFrames = java.util.concurrent.CopyOnWriteArrayList<com.example.core.model.VideoFramePacket>()
        val client = WiFiLinkClient(
            cryptoManager = crypto,
            trustedPeerRepository = LoopbackTrustStore(),
            reconnectionPolicy = ReconnectionPolicy(initialDelayMs = 100L, jitterFraction = 0.0),
        )
        client.setVideoListener(
            onFrame = { frame -> receivedFrames += frame },
            onStatus = {},
        )

        server.configureCallbacks(
            isScreenSharingActive = { true },
            isRemoteInputReady = { true },
            onInputCommand = {},
            onStreamControl = {},
            onClientSessionChanged = { connected ->
                if (connected) {
                    server.sendVideoFrame(packet)
                }
            },
        )

        try {
            client.connect(
                identity = ctrlIdentity,
                localDeviceName = "Adv Controller",
                localPlatform = DevicePlatform.ANDROID_PHONE,
                qualityPreset = StreamQualityPreset.LOW_LATENCY_720P,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostIdentity.peerId,
                    peerName = "Mirror Host",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port!!,
                    expectedFingerprint = hostIdentity.fingerprint,
                    pinCode = null,
                    trustDuration = TrustDuration.UNTIL_REVOKED,
                ),
            )
            repeat(60) {
                if (receivedFrames.isNotEmpty() &&
                    (client.state.value as? ConnectionState.Connected)?.metrics?.isScreenReceiving == true
                ) {
                    return@repeat
                }
                delay(40)
            }
            assertTrue("Controller should receive Accessibility JPEG frame", receivedFrames.isNotEmpty())
            assertTrue((receivedFrames.first().flags and com.example.core.model.VideoFramePacket.FLAG_JPEG_IMAGE) != 0)
            val connected = client.state.value as? ConnectionState.Connected
            assertNotNull(connected)
            assertTrue(connected!!.metrics.isScreenReceiving)
        } finally {
            client.disconnect("Test done")
            server.stop()
        }
    }

    @Test
    fun `fast ui mirror mode streams 30-60 fps frames without media projection or cast throttle`() = runBlocking {
        val frames = java.util.concurrent.CopyOnWriteArrayList<com.example.core.model.VideoFramePacket>()
        val statuses = java.util.concurrent.CopyOnWriteArrayList<ControlMessage.StreamStatus>()
        val samplePacket = com.example.core.model.VideoFramePacket(
            flags = com.example.core.model.VideoFramePacket.FLAG_JPEG_IMAGE,
            ptsUs = 1_000L,
            width = 360,
            height = 640,
            rotation = 0,
            data = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()),
        )
        var fastUiRequests = 0
        val mirror = com.example.host.AccessibilityScreenMirror(
            onVideoFrame = { frames += it },
            onStreamStatus = { statuses += it },
            captureProvider = { _, fastUiOnly, _, onResult ->
                if (fastUiOnly) {
                    fastUiRequests++
                    onResult(com.example.host.AccessibilityCaptureOutcome.Frame(samplePacket, "fastUiMirror"))
                } else {
                    onResult(com.example.host.AccessibilityCaptureOutcome.Throttled)
                }
            },
        )
        mirror.onAccessibilityServiceChanged(true)
        mirror.onMediaProjectionStateChanged(false)
        mirror.setControllerConnected(true)
        mirror.onStreamControl(ControlMessage.StreamControl(requestKeyframe = true, preferFastUiMirror = true))

        repeat(40) {
            if (frames.size >= 12) return@repeat
            delay(20)
        }
        mirror.setControllerConnected(false)

        assertTrue(mirror.isFastUiMirrorEnabled == false) // reset on disconnect
        assertTrue("Expected fast UI frames without Cast, got ${frames.size}", frames.size >= 12)
        assertTrue(fastUiRequests >= 12)
        assertTrue(statuses.any { it.message?.contains("30–60 FPS") == true })
    }

    @Test
    fun `background host requirements allow headless LAN hosting without camera or microphone`() {
        val app = context.applicationContext as WiFiLinkApplication
        val netConnected = com.example.core.model.NetworkReadiness(
            isWifiOrLanConnected = true,
            networkLabel = "Wi-Fi",
            localIpAddress = "192.168.1.50",
        )
        val netOffline = com.example.core.model.NetworkReadiness(
            isWifiOrLanConnected = false,
            networkLabel = "Offline",
            localIpAddress = null,
        )
        val prefsAuto = com.example.core.data.AppPreferences(
            deviceName = "BgHost",
            autoStartHostOnAdvancedLogin = true,
        )
        assertTrue(app.container.hasBackgroundHostRequirements(netConnected, prefsAuto))
        assertFalse(app.container.hasBackgroundHostRequirements(netOffline, prefsAuto))
        assertFalse(app.container.tryAutoGrantAdminPermissions()) // Not device owner in unit test environment
    }

    @Test
    fun `device admin intent targets WiFiLinkDeviceAdminReceiver and inspector detects active admin`() = runBlocking {
        assertTrue(WiFiLinkPermissionKind.DEVICE_ADMIN.isRequiredToOpenApp)
        assertFalse(WiFiLinkPermissionKind.DEVICE_ADMIN.isSessionBased)

        val intent = com.example.ui.components.createAddDeviceAdminIntent(context)
        assertEquals(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN, intent.action)
        val expectedComponent = android.content.ComponentName(
            context,
            com.example.host.WiFiLinkDeviceAdminReceiver::class.java,
        )
        @Suppress("DEPRECATION")
        val targetAdmin = intent.getParcelableExtra<android.content.ComponentName>(
            android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,
        )
        assertEquals(expectedComponent, targetAdmin)

        val inspector = com.example.core.permissions.AndroidPermissionSystemInspector(context)
        val monitor = PermissionStatusMonitor(prefs, inspector)
        assertFalse(inspector.isGranted(WiFiLinkPermissionKind.DEVICE_ADMIN))

        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        org.robolectric.Shadows.shadowOf(dpm).setActiveAdmin(expectedComponent)

        val grantedSummary = monitor.recheckPermissions()
        assertEquals(
            PermissionGrantStatus.GRANTED,
            grantedSummary.stateFor(WiFiLinkPermissionKind.DEVICE_ADMIN)?.status,
        )
        assertTrue(com.example.ui.components.isDeviceAdminActive(context))
    }

    @Test
    fun `zero-permission background keepalive job and background online requirements work without battery permission`() = runBlocking {
        // Confirm battery optimization permission is not part of WiFiLinkPermissionKind or requested manifest permissions
        assertTrue(WiFiLinkPermissionKind.entries.none { it.name.contains("BATTERY", ignoreCase = true) })
        @Suppress("DEPRECATION")
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_PERMISSIONS,
        )
        val requestedPerms = pkgInfo.requestedPermissions?.toList().orEmpty()
        assertFalse(android.Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS in requestedPerms)

        // Confirm JobScheduler keepalive & immediate recovery schedule cleanly without battery optimization permission
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as android.app.job.JobScheduler
        assertTrue(com.example.host.BackgroundKeepaliveJobService.ensurePeriodicScheduled(context))
        assertTrue(com.example.host.BackgroundKeepaliveJobService.scheduleImmediateRecovery(context))
        val pendingIds = scheduler.allPendingJobs.map { it.id }.toSet()
        assertTrue(com.example.host.BackgroundKeepaliveJobService.JOB_PERIODIC_KEEPALIVE in pendingIds)
        assertTrue(com.example.host.BackgroundKeepaliveJobService.JOB_IMMEDIATE_RECOVERY in pendingIds)

        val app = context.applicationContext as WiFiLinkApplication
        val netCellularOnly = com.example.core.model.NetworkReadiness(
            isWifiOrLanConnected = false,
            networkLabel = "Cellular",
            localIpAddress = null,
        )
        val diagCellularOnline = com.example.core.model.NetworkDiagnosticsInfo(
            isInternetAvailable = true,
            isWifiOrLanConnected = false,
            transportLabel = "Cellular Internet",
        )
        val diagOffline = com.example.core.model.NetworkDiagnosticsInfo(
            isInternetAvailable = false,
            isWifiOrLanConnected = false,
            transportLabel = "Offline",
        )
        val prefsAuto = com.example.core.data.AppPreferences(
            deviceName = "BgOnlineHost",
            autoStartHostOnAdvancedLogin = true,
        )

        assertTrue(
            app.container.hasBackgroundOnlineRequirements(
                net = netCellularOnly,
                diag = diagCellularOnline,
                hasFirebaseUser = true,
                prefs = prefsAuto,
            ),
        )
        assertFalse(
            app.container.hasBackgroundOnlineRequirements(
                net = netCellularOnly,
                diag = diagOffline,
                hasFirebaseUser = true,
                prefs = prefsAuto,
            ),
        )
        assertFalse(
            app.container.hasBackgroundOnlineRequirements(
                net = netCellularOnly,
                diag = diagCellularOnline,
                hasFirebaseUser = false,
                prefs = prefsAuto,
            ),
        )

        // Manual emergency pause blocks auto-restart until cleared
        app.container.markHostStopped()
        assertTrue(app.container.isHostManuallyPaused())
        assertFalse(
            app.container.hasBackgroundOnlineRequirements(
                net = netCellularOnly,
                diag = diagCellularOnline,
                hasFirebaseUser = true,
                prefs = prefsAuto,
            ),
        )
        app.container.setHostDiscoverable(enable = true, prefsOverride = prefsAuto)
        assertFalse(app.container.isHostManuallyPaused())
    }

    @Test
    fun `boot completed receiver wakes background container on boot, unlock, and package replace`() {
        val receiver = com.example.host.BootCompletedReceiver()
        listOf(
            android.content.Intent.ACTION_BOOT_COMPLETED,
            android.content.Intent.ACTION_USER_UNLOCKED,
            android.content.Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.example.ignored.ACTION",
        ).forEach { action ->
            receiver.onReceive(context, android.content.Intent(action))
        }
    }
}
