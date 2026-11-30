package com.example

import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerStore
import com.example.core.model.ConnectionState
import com.example.core.model.DevicePlatform
import com.example.core.model.StreamQualityPreset
import com.example.core.model.TrustDuration
import com.example.core.network.ReconnectionPolicy
import com.example.core.network.WiFiLinkClient
import com.example.core.network.WiFiLinkServer
import com.example.core.security.CryptoIdentityManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

private class InMemoryTrustedPeerStore : TrustedPeerStore {
    private val map = ConcurrentHashMap<String, TrustedPeerEntity>()

    override suspend fun getPeer(peerId: String): TrustedPeerEntity? = map[peerId]

    override suspend fun isTrustedAndValid(peerId: String, fingerprint: String): Boolean {
        val peer = map[peerId] ?: return false
        if (peer.isRevoked) return false
        if (!peer.fingerprint.equals(fingerprint, ignoreCase = true)) return false
        val exp = peer.expiresAtMs
        return exp == null || System.currentTimeMillis() < exp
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

    override suspend fun touchLastConnected(peerId: String, host: String, port: Int) {
        map.computeIfPresent(peerId) { _, existing ->
            existing.copy(lastHost = host, lastPort = port, lastConnectedMs = System.currentTimeMillis())
        }
    }

    override suspend fun revokePeer(peerId: String) {
        map.computeIfPresent(peerId) { _, existing -> existing.copy(isRevoked = true) }
    }
}

class TlsLoopbackPairingTest {
    private val crypto = CryptoIdentityManager()

    @Test
    fun `end-to-end TLS loopback pairing and zero-prompt trusted reconnect`() = runBlocking {
        val hostIdentity = crypto.generateIdentity("host-id")
        val controllerIdentity = crypto.generateIdentity("ctrl-id")

        val hostTrustStore = InMemoryTrustedPeerStore()
        val controllerTrustStore = InMemoryTrustedPeerStore()

        val server = WiFiLinkServer(crypto, hostTrustStore)
        val port = server.start(hostIdentity, "Host Phone", DevicePlatform.ANDROID_PHONE, preferredPort = 0)
        assertNotNull(port)

        val client = WiFiLinkClient(
            cryptoManager = crypto,
            trustedPeerRepository = controllerTrustStore,
            reconnectionPolicy = ReconnectionPolicy(initialDelayMs = 100L, jitterFraction = 0.0),
        )

        try {
            val pin = server.currentPin()
            client.connect(
                identity = controllerIdentity,
                localDeviceName = "Controller DeX",
                localPlatform = DevicePlatform.ANDROID_DEX,
                qualityPreset = StreamQualityPreset.LOW_LATENCY_720P,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostIdentity.peerId,
                    peerName = "Host Phone",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port!!,
                    expectedFingerprint = hostIdentity.fingerprint,
                    pinCode = pin,
                    trustDuration = TrustDuration.TWENTY_FOUR_HOURS,
                ),
            )

            var approved = false
            repeat(60) {
                val pending = server.pendingPairing.value
                if (pending != null) {
                    assertTrue(pending.pinMatched)
                    server.approvePendingPairing(pending.peerId, TrustDuration.TWENTY_FOUR_HOURS)
                    approved = true
                    return@repeat
                }
                delay(50)
            }
            assertTrue(
                "Host should receive pairing request; clientState=${client.state.value}; serverError=${server.lastError.value}",
                approved,
            )

            repeat(40) {
                if (client.state.value is ConnectionState.Connected) return@repeat
                delay(50)
            }
            assertTrue(client.state.value is ConnectionState.Connected)

            // Disconnect and reconnect WITHOUT PIN — already trusted!
            client.disconnect("Testing trusted resume")
            delay(150)

            client.connect(
                identity = controllerIdentity,
                localDeviceName = "Controller DeX",
                localPlatform = DevicePlatform.ANDROID_DEX,
                qualityPreset = StreamQualityPreset.LOW_LATENCY_720P,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostIdentity.peerId,
                    peerName = "Host Phone",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port,
                    expectedFingerprint = hostIdentity.fingerprint,
                    pinCode = null,
                    trustDuration = TrustDuration.TWENTY_FOUR_HOURS,
                ),
            )

            repeat(40) {
                if (client.state.value is ConnectionState.Connected) return@repeat
                delay(50)
            }
            assertTrue(
                "Trusted device must reconnect without pairing prompt; state=${client.state.value}",
                client.state.value is ConnectionState.Connected,
            )
            assertNull(server.pendingPairing.value)
        } finally {
            client.disconnect("Test done")
            server.stop()
        }
    }

    @Test
    fun `host supports multiple concurrent controller accounts and individual disconnect`() = runBlocking {
        val hostIdentity = crypto.generateIdentity("host-multi")
        val ctrl1Identity = crypto.generateIdentity("ctrl-1")
        val ctrl2Identity = crypto.generateIdentity("ctrl-2")

        val hostTrustStore = InMemoryTrustedPeerStore()
        val ctrl1TrustStore = InMemoryTrustedPeerStore()
        val ctrl2TrustStore = InMemoryTrustedPeerStore()

        // Pre-trust both controllers on the Host
        hostTrustStore.saveTrustedPeer(
            peerId = ctrl1Identity.peerId,
            deviceName = "Controller One",
            platform = DevicePlatform.ANDROID_PHONE,
            fingerprint = ctrl1Identity.fingerprint,
            host = "127.0.0.1",
            port = 5001,
            duration = TrustDuration.UNTIL_REVOKED,
        )
        hostTrustStore.saveTrustedPeer(
            peerId = ctrl2Identity.peerId,
            deviceName = "Controller Two",
            platform = DevicePlatform.ANDROID_TABLET,
            fingerprint = ctrl2Identity.fingerprint,
            host = "127.0.0.1",
            port = 5002,
            duration = TrustDuration.UNTIL_REVOKED,
        )

        val server = WiFiLinkServer(crypto, hostTrustStore)
        val port = server.start(hostIdentity, "Host Phone", DevicePlatform.ANDROID_PHONE, preferredPort = 0)!!
        val client1 = WiFiLinkClient(crypto, ctrl1TrustStore)
        val client2 = WiFiLinkClient(crypto, ctrl2TrustStore)

        try {
            client1.connect(
                identity = ctrl1Identity,
                localDeviceName = "Parent Phone",
                localPlatform = DevicePlatform.ANDROID_PHONE,
                qualityPreset = StreamQualityPreset.LOW_LATENCY_720P,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostIdentity.peerId,
                    peerName = "Host Phone",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port,
                    expectedFingerprint = hostIdentity.fingerprint,
                    pinCode = null,
                    trustDuration = TrustDuration.UNTIL_REVOKED,
                ),
                localAccountName = "parent_alpha",
            )
            client2.connect(
                identity = ctrl2Identity,
                localDeviceName = "Parent Tablet",
                localPlatform = DevicePlatform.ANDROID_TABLET,
                qualityPreset = StreamQualityPreset.LOW_LATENCY_720P,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostIdentity.peerId,
                    peerName = "Host Phone",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port,
                    expectedFingerprint = hostIdentity.fingerprint,
                    pinCode = null,
                    trustDuration = TrustDuration.UNTIL_REVOKED,
                ),
                localAccountName = "parent_beta",
            )

            repeat(50) {
                if (client1.state.value is ConnectionState.Connected &&
                    client2.state.value is ConnectionState.Connected &&
                    server.connectedClients.value.size == 2
                ) {
                    return@repeat
                }
                delay(50)
            }

            assertTrue(client1.state.value is ConnectionState.Connected)
            assertTrue(client2.state.value is ConnectionState.Connected)
            val connected = server.connectedClients.value
            org.junit.Assert.assertEquals(2, connected.size)
            assertTrue(connected.any { it.controllerPeerId == ctrl1Identity.peerId && it.controllerAccountName == "parent_alpha" })
            assertTrue(connected.any { it.controllerPeerId == ctrl2Identity.peerId && it.controllerAccountName == "parent_beta" })

            // Disconnecting client1 must keep client2 connected
            server.disconnectClient(ctrl1Identity.peerId, "Removed ctrl1", revoked = false)
            repeat(30) {
                if (server.connectedClients.value.size == 1) return@repeat
                delay(50)
            }
            org.junit.Assert.assertEquals(1, server.connectedClients.value.size)
            org.junit.Assert.assertEquals(ctrl2Identity.peerId, server.connectedClients.value.first().controllerPeerId)
            assertTrue(client2.state.value is ConnectionState.Connected)
        } finally {
            client1.disconnect("Test done")
            client2.disconnect("Test done")
            server.stop()
        }
    }

    @Test
    fun `client fast switch between hosts does not close new socket`() = runBlocking {
        val hostAId = crypto.generateIdentity("host-a")
        val hostBId = crypto.generateIdentity("host-b")
        val ctrlId = crypto.generateIdentity("ctrl-switch")

        val trustA = InMemoryTrustedPeerStore().apply {
            saveTrustedPeer(ctrlId.peerId, "Ctrl", DevicePlatform.ANDROID_PHONE, ctrlId.fingerprint, "127.0.0.1", 0, TrustDuration.UNTIL_REVOKED)
        }
        val trustB = InMemoryTrustedPeerStore().apply {
            saveTrustedPeer(ctrlId.peerId, "Ctrl", DevicePlatform.ANDROID_PHONE, ctrlId.fingerprint, "127.0.0.1", 0, TrustDuration.UNTIL_REVOKED)
        }
        val ctrlTrust = InMemoryTrustedPeerStore()

        val serverA = WiFiLinkServer(crypto, trustA)
        val serverB = WiFiLinkServer(crypto, trustB)
        val portA = serverA.start(hostAId, "Host A", DevicePlatform.ANDROID_PHONE, preferredPort = 0)!!
        val portB = serverB.start(hostBId, "Host B", DevicePlatform.ANDROID_PHONE, preferredPort = 0)!!
        val client = WiFiLinkClient(crypto, ctrlTrust)

        try {
            client.connect(
                identity = ctrlId,
                localDeviceName = "Ctrl",
                localPlatform = DevicePlatform.ANDROID_PHONE,
                qualityPreset = StreamQualityPreset.LOW_LATENCY_720P,
                target = WiFiLinkClient.TargetSpec(hostAId.peerId, "Host A", DevicePlatform.ANDROID_PHONE, "127.0.0.1", portA, hostAId.fingerprint, null, TrustDuration.UNTIL_REVOKED),
                localAccountName = "acct1",
            )
            repeat(40) {
                if (client.state.value is ConnectionState.Connected) return@repeat
                delay(40)
            }
            assertTrue(client.state.value is ConnectionState.Connected)

            // Immediately switch to Host B while Host A reader coroutine tears down
            client.connect(
                identity = ctrlId,
                localDeviceName = "Ctrl",
                localPlatform = DevicePlatform.ANDROID_PHONE,
                qualityPreset = StreamQualityPreset.LOW_LATENCY_720P,
                target = WiFiLinkClient.TargetSpec(hostBId.peerId, "Host B", DevicePlatform.ANDROID_PHONE, "127.0.0.1", portB, hostBId.fingerprint, null, TrustDuration.UNTIL_REVOKED),
                localAccountName = "acct2",
            )
            repeat(50) {
                val st = client.state.value
                if (st is ConnectionState.Connected && st.metrics.peerId == hostBId.peerId) return@repeat
                delay(40)
            }
            delay(250) // Ensure old session finally block finished running
            val finalState = client.state.value
            assertTrue("Expected connected to Host B, got $finalState", finalState is ConnectionState.Connected)
            org.junit.Assert.assertEquals(hostBId.peerId, (finalState as ConnectionState.Connected).metrics.peerId)
        } finally {
            client.disconnect("Test done")
            serverA.stop()
            serverB.stop()
        }
    }

    @Test
    fun `annex b sps detector identifies embedded sps in keyframe`() {
        val keyframeWithSps = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, 0x1F, // 4-byte start code + SPS (nal_type=7)
            0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x3C, 0x80.toByte(), // 3-byte start code + PPS
            0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), // IDR slice
        )
        val nonSpsFrame = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x41, 0x9A.toByte(), 0x00)
        assertTrue(com.example.controller.MediaCodecVideoDecoder.containsAnnexBSps(keyframeWithSps))
        org.junit.Assert.assertFalse(com.example.controller.MediaCodecVideoDecoder.containsAnnexBSps(nonSpsFrame))
    }
}
