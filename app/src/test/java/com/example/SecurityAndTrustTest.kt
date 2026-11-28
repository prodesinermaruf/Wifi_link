package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.AppDatabase
import com.example.core.data.TrustedPeerRepository
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.PairingQrPayload
import com.example.core.model.TrustDuration
import com.example.core.model.TrustStatus
import com.example.core.model.VideoFramePacket
import com.example.core.model.WireCodec
import com.example.core.model.WirePacket
import com.example.core.security.AuthSecurityManager
import com.example.core.security.CryptoIdentityManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityAndTrustTest {
    private lateinit var db: AppDatabase
    private val fakeClock = AtomicLong(1_700_000_000_000L)
    private lateinit var repository: TrustedPeerRepository
    private val crypto = CryptoIdentityManager()

    @Before
    fun setup() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = TrustedPeerRepository(
            dao = db.trustedPeerDao(),
            clockMs = { fakeClock.get() },
        )
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `pairing QR payload roundtrip validates fields and rejects malformed URIs`() {
        val original = PairingQrPayload(
            peerId = "peer-abc-123",
            deviceName = "Galaxy S25 DeX",
            platform = DevicePlatform.ANDROID_DEX,
            host = "192.168.1.55",
            port = 49152,
            fingerprint = "AA:BB:CC:DD",
            pin = "482910",
        )
        val uri = original.toUriString()
        val decoded = PairingQrPayload.parse(uri)
        assertNotNull(decoded)
        assertEquals(original, decoded)

        assertNull(PairingQrPayload.parse("https://example.com/bad"))
        assertNull(PairingQrPayload.parse("wifilink://pair?id=1&host=10.0.0.1&port=49152&fp=AA&pin=12"))
    }

    @Test
    fun `ECDSA identity generation, restoration, signing and constant-time PIN checks`() {
        val id = crypto.generateIdentity("device-1")
        val nonce = crypto.generateNonceBase64()
        val signature = crypto.signNonce(id.keyPair.private, nonce)
        assertTrue(crypto.verifySignature(id.certificate, nonce, signature))
        assertFalse(crypto.verifySignature(id.certificate, "tampered-nonce", signature))

        val restored = crypto.restoreIdentity(
            peerId = id.peerId,
            privateKeyBase64 = crypto.encodePrivateKey(id),
            publicKeyBase64 = crypto.encodePublicKey(id),
            certificateBase64 = crypto.encodeCertificate(id),
        )
        assertNotNull(restored)
        assertEquals(id.fingerprint, restored?.fingerprint)

        assertTrue(crypto.constantTimePinEquals("123456", "123456"))
        assertFalse(crypto.constantTimePinEquals("123456", "123457"))
        assertFalse(crypto.constantTimePinEquals("123456", null))
    }

    @Test
    fun `trust expiration supports 1h, 24h, 7d, until revoked, and instant revocation`() = runBlocking {
        repository.saveTrustedPeer(
            peerId = "peer-1h",
            deviceName = "Pixel 9",
            platform = DevicePlatform.ANDROID_PHONE,
            fingerprint = "11:22:33",
            host = "192.168.1.10",
            port = 49152,
            duration = TrustDuration.ONE_HOUR,
        )
        assertTrue(repository.isTrustedAndValid("peer-1h", "11:22:33"))
        assertFalse(repository.isTrustedAndValid("peer-1h", "FF:FF:FF"))

        fakeClock.addAndGet(59L * 60_000L)
        assertTrue(repository.isTrustedAndValid("peer-1h", "11:22:33"))

        fakeClock.addAndGet(2L * 60_000L)
        assertFalse(repository.isTrustedAndValid("peer-1h", "11:22:33"))
        assertEquals(TrustStatus.TRUST_EXPIRED, repository.evaluateTrustStatus(repository.getPeer("peer-1h")))

        repository.saveTrustedPeer(
            peerId = "peer-perm",
            deviceName = "Desktop Workstation",
            platform = DevicePlatform.DESKTOP,
            fingerprint = "AA:BB:CC",
            host = "192.168.1.20",
            port = 49152,
            duration = TrustDuration.UNTIL_REVOKED,
        )
        fakeClock.addAndGet(30L * 24L * 60L * 60_000L)
        assertTrue(repository.isTrustedAndValid("peer-perm", "AA:BB:CC"))

        repository.revokePeer("peer-perm")
        assertFalse(repository.isTrustedAndValid("peer-perm", "AA:BB:CC"))
        assertEquals(TrustStatus.REVOKED, repository.evaluateTrustStatus(repository.getPeer("peer-perm")))
    }

    @Test
    fun `wire codec encodes and decodes control and video packets cleanly`() {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        val tap = ControlMessage.InputTap(xNorm = 0.25f, yNorm = 0.75f, button = 1, longPress = true)
        val frame = VideoFramePacket(
            flags = 1,
            ptsUs = 123456L,
            width = 1280,
            height = 720,
            rotation = 90,
            data = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x42),
        )
        WireCodec.writeControl(out, tap)
        WireCodec.writeVideoFrame(out, frame)

        val input = DataInputStream(ByteArrayInputStream(baos.toByteArray()))
        val p1 = WireCodec.readPacket(input) as WirePacket.Control
        val p2 = WireCodec.readPacket(input) as WirePacket.Video

        assertEquals(tap, p1.message)
        assertEquals(frame.width, p2.frame.width)
        assertEquals(frame.height, p2.frame.height)
        assertArrayEquals(frame.data, p2.frame.data)
    }

    @Test
    fun `trusted peer sealed identity blob detects database fingerprint tampering`() = runBlocking {
        val securedRepo = TrustedPeerRepository(
            dao = db.trustedPeerDao(),
            authSecurityManager = AuthSecurityManager(),
            clockMs = { fakeClock.get() },
        )
        val saved = securedRepo.saveTrustedPeer(
            peerId = "peer-sealed",
            deviceName = "Workstation",
            platform = DevicePlatform.DESKTOP,
            fingerprint = "AA:11:BB:22",
            host = "192.168.1.77",
            port = 49152,
            duration = TrustDuration.SEVEN_DAYS,
        )
        assertTrue(saved.sealedIdentityBlob.isNotBlank())
        assertTrue(securedRepo.isTrustedAndValid("peer-sealed", "AA:11:BB:22"))

        // Tamper stored entity directly in Room without resealing blob
        db.trustedPeerDao().upsertPeer(saved.copy(fingerprint = "DE:AD:BE:EF"))
        val tampered = securedRepo.getPeer("peer-sealed")
        assertFalse(securedRepo.isTrustedAndValid("peer-sealed", "DE:AD:BE:EF"))
        assertEquals(TrustStatus.REVOKED, securedRepo.evaluateTrustStatus(tampered))
    }
}
