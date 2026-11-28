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
}
