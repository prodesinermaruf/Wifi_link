package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.AppPreferences
import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerStore
import com.example.core.firebase.OnlineAccountTier
import com.example.core.firebase.OnlineDeviceNode
import com.example.core.firebase.OnlineParentalRepository
import com.example.core.firebase.RealtimePresenceSync
import com.example.core.model.ConnectionMode
import com.example.core.model.DevicePlatform
import com.example.core.model.ParentalDeviceRole
import com.example.core.model.TrustDuration
import com.example.core.network.HybridConnectionManager
import com.example.core.network.LanNetworkMonitor
import com.example.core.network.LanReachabilityChecker
import com.example.core.network.ReconnectionPolicy
import com.example.core.network.WiFiLinkClient
import com.example.core.network.WiFiLinkServer
import com.example.core.security.CryptoIdentityManager
import com.example.core.webrtc.HybridWebRtcEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap

private class HybridTestPeerStore : TrustedPeerStore {
    private val map = ConcurrentHashMap<String, TrustedPeerEntity>()
    override suspend fun getPeer(peerId: String): TrustedPeerEntity? = map[peerId]
    override suspend fun isTrustedAndValid(peerId: String, fingerprint: String): Boolean = false
    override suspend fun saveTrustedPeer(
        peerId: String,
        deviceName: String,
        platform: DevicePlatform,
        fingerprint: String,
        host: String,
        port: Int,
        duration: TrustDuration,
    ): TrustedPeerEntity {
        val entity = TrustedPeerEntity(
            peerId = peerId,
            deviceName = deviceName,
            platform = platform.name,
            fingerprint = fingerprint,
            lastHost = host,
            lastPort = port,
            trustDuration = duration.name,
            trustedAtMs = 1L,
            expiresAtMs = null,
            isRevoked = false,
            lastConnectedMs = 1L,
        )
        map[peerId] = entity
        return entity
    }
    override suspend fun touchLastConnected(peerId: String, host: String, port: Int) {}
    override suspend fun revokePeer(peerId: String) {}
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HybridConnectionManagerTest {
    private lateinit var context: Context
    private val crypto = CryptoIdentityManager()
    private lateinit var peerStore: HybridTestPeerStore
    private lateinit var client: WiFiLinkClient
    private lateinit var server: WiFiLinkServer
    private lateinit var repo: OnlineParentalRepository
    private lateinit var webRtcEngine: HybridWebRtcEngine
    private lateinit var networkMonitor: LanNetworkMonitor
    private lateinit var rtdbSync: RealtimePresenceSync

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        peerStore = HybridTestPeerStore()
        client = WiFiLinkClient(
            cryptoManager = crypto,
            trustedPeerRepository = peerStore,
            reconnectionPolicy = ReconnectionPolicy(initialDelayMs = 50L, jitterFraction = 0.0),
        )
        server = WiFiLinkServer(crypto, peerStore)
        repo = OnlineParentalRepository(db = null, auth = null)
        webRtcEngine = HybridWebRtcEngine(
            context = context,
            repository = repo,
            client = client,
            server = server,
        )
        networkMonitor = LanNetworkMonitor(context)
        rtdbSync = RealtimePresenceSync(context)
    }

    @After
    fun tearDown() {
        client.disconnect("test cleanup", clearTarget = true)
        server.stop()
        rtdbSync.stop()
    }

    @Test
    fun `revoked and unapproved devices are rejected before attempting connection`() = runBlocking {
        val manager = HybridConnectionManager(
            client = client,
            webRtcEngine = webRtcEngine,
            networkMonitor = networkMonitor,
            realtimePresenceSync = rtdbSync,
            lanChecker = LanReachabilityChecker { _, _, _ -> true },
        )
        val identity = crypto.generateIdentity("parent-1")

        val revokedMessages = mutableListOf<String>()
        manager.connectHybrid(
            node = OnlineDeviceNode(
                userId = "uid-1",
                deviceId = "child-1",
                deviceName = "Child Phone",
                deviceRole = ParentalDeviceRole.CHILD.name,
                pairingApproved = true,
                revoked = true,
                localIp = "192.168.1.50",
                hostPort = 49152,
                accountTier = OnlineAccountTier.ADVANCED.name,
            ),
            userId = "uid-1",
            identity = identity,
            localDeviceName = "Parent Phone",
            localPlatform = DevicePlatform.ANDROID_PHONE,
            preferences = AppPreferences(deviceName = "Parent Phone", connectionMode = ConnectionMode.AUTO),
            accountDisplayName = "Parent",
            accountEmail = "parent@gmail.com",
            accountMobile = "+15551234567",
            onStatusMessage = { revokedMessages += it },
        )
        assertTrue(revokedMessages.any { it.contains("revoked", ignoreCase = true) })

        val pendingMessages = mutableListOf<String>()
        manager.connectHybrid(
            node = OnlineDeviceNode(
                userId = "uid-1",
                deviceId = "child-2",
                deviceName = "New Child Tablet",
                deviceRole = ParentalDeviceRole.CHILD.name,
                pairingApproved = false,
                revoked = false,
                localIp = "192.168.1.51",
                hostPort = 49152,
                accountTier = OnlineAccountTier.ADVANCED.name,
            ),
            userId = "uid-1",
            identity = identity,
            localDeviceName = "Parent Phone",
            localPlatform = DevicePlatform.ANDROID_PHONE,
            preferences = AppPreferences(deviceName = "Parent Phone", connectionMode = ConnectionMode.AUTO),
            accountDisplayName = "Parent",
            accountEmail = "parent@gmail.com",
            accountMobile = "+15551234567",
            onStatusMessage = { pendingMessages += it },
        )
        assertTrue(pendingMessages.any { it.contains("awaiting pairing approval", ignoreCase = true) })
        assertFalse(webRtcEngine.controllerSessionActive.value)
    }

    @Test
    fun `lan only mode reports unreachable without triggering online fallback`() = runBlocking {
        var lanProbeCalled = false
        val manager = HybridConnectionManager(
            client = client,
            webRtcEngine = webRtcEngine,
            networkMonitor = networkMonitor,
            realtimePresenceSync = rtdbSync,
            lanChecker = LanReachabilityChecker { _, _, _ ->
                lanProbeCalled = true
                false
            },
        )
        val identity = crypto.generateIdentity("parent-2")
        val statuses = mutableListOf<String>()

        manager.connectHybrid(
            node = OnlineDeviceNode(
                userId = "uid-1",
                deviceId = "child-3",
                deviceName = "Child Phone",
                deviceRole = ParentalDeviceRole.CHILD.name,
                pairingApproved = true,
                revoked = false,
                localIp = "192.168.1.60",
                hostPort = 49152,
                accountTier = OnlineAccountTier.ADVANCED.name,
            ),
            userId = "uid-1",
            identity = identity,
            localDeviceName = "Parent",
            localPlatform = DevicePlatform.ANDROID_PHONE,
            preferences = AppPreferences(deviceName = "Parent", connectionMode = ConnectionMode.LAN_ONLY),
            accountDisplayName = "Parent",
            accountEmail = "parent@gmail.com",
            accountMobile = "+15551234567",
            modeOverride = ConnectionMode.LAN_ONLY,
            onStatusMessage = { statuses += it },
        )

        assertEquals(ConnectionMode.LAN_ONLY, manager.selectedMode.value)
        assertTrue(statuses.any { it.contains("LAN Only mode", ignoreCase = true) })
        assertFalse(webRtcEngine.controllerSessionActive.value)
        // Either Wi-Fi wasn't up in Robolectric sandbox or TCP probe ran & returned false
        if (networkMonitor.readiness.value.isWifiOrLanConnected) {
            assertTrue(lanProbeCalled)
        }
    }

    @Test
    fun `connection mode selector updates selectedMode stateflow`() = runBlocking {
        val manager = HybridConnectionManager(
            client = client,
            webRtcEngine = webRtcEngine,
            networkMonitor = networkMonitor,
            realtimePresenceSync = rtdbSync,
        )
        manager.setConnectionMode(ConnectionMode.ONLINE_ONLY)
        assertEquals(ConnectionMode.ONLINE_ONLY, manager.selectedMode.value)
        manager.setConnectionMode(ConnectionMode.AUTO)
        assertEquals(ConnectionMode.AUTO, manager.selectedMode.value)
    }
}
