package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.AppDatabase
import com.example.core.data.AuthRepository
import com.example.core.data.PreferencesRepository
import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerStore
import com.example.core.firebase.FirebaseClientProvider
import com.example.core.firebase.OnlineAccountTier
import com.example.core.firebase.OnlineParentalRepository
import com.example.core.firebase.OnlinePresenceSnapshot
import com.example.core.firebase.ParentalCommandAction
import com.example.core.model.AccountRole
import com.example.core.model.ConnectionState
import com.example.core.model.DevicePlatform
import com.example.core.model.ParentalDeviceRole
import com.example.core.model.StreamQualityPreset
import com.example.core.model.TrustDuration
import com.example.core.network.ReconnectionPolicy
import com.example.core.network.WiFiLinkClient
import com.example.core.network.WiFiLinkServer
import com.example.core.security.AuthSecurityManager
import com.example.core.security.CryptoIdentityManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap

private class TestInMemoryPeerStore : TrustedPeerStore {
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirebaseParentalAuthTest {
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: PreferencesRepository
    private lateinit var authRepo: AuthRepository
    private val crypto = CryptoIdentityManager()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = PreferencesRepository(context, crypto)
        authRepo = AuthRepository(db.userAccountDao(), prefs, AuthSecurityManager())
    }

    @After
    fun tearDown() {
        runBlocking { authRepo.logout() }
        db.close()
    }

    @Test
    fun `google normal vs mobile advanced normalization and role gating`() = runBlocking {
        assertEquals("parent@gmail.com", FirebaseClientProvider.normalizeEmail("  Parent@Gmail.COM "))
        assertEquals("+15551234567", FirebaseClientProvider.normalizeMobileNumber("+1 (555) 123-4567"))
        assertTrue(FirebaseClientProvider.isValidMobileNumber("+15551234567"))
        assertFalse(FirebaseClientProvider.isValidMobileNumber("12345"))
        assertFalse(FirebaseClientProvider.isValidMobileNumber(""))

        val normalUser = authRepo.setGoogleSessionUser(
            firebaseUid = "uid-1",
            email = " Parent@Gmail.COM ",
            displayName = "Parent",
            mobileNumber = null,
            role = AccountRole.NORMAL,
        )
        assertEquals(AccountRole.NORMAL, normalUser.role)
        assertFalse(normalUser.canAccessRemoteControl)
        assertTrue(normalUser.canAccessSpeedHistory)
        assertEquals("parent@gmail.com", normalUser.email)

        val advUser = authRepo.setGoogleSessionUser(
            firebaseUid = "uid-1",
            email = "parent@gmail.com",
            displayName = "Parent",
            mobileNumber = "+1 (555) 123-4567",
            role = AccountRole.ADVANCED,
            isSuperAdmin = true,
        )
        assertEquals(AccountRole.ADVANCED, advUser.role)
        assertTrue(advUser.canAccessRemoteControl)
        assertTrue(advUser.canAccessSuperAdmin)
        assertEquals("+15551234567", advUser.mobileNumber)

        val downgraded = authRepo.setGoogleSessionUser(
            firebaseUid = "uid-1",
            email = "parent@gmail.com",
            displayName = "Parent",
            mobileNumber = null,
            role = AccountRole.NORMAL,
            isSuperAdmin = true,
        )
        assertFalse(downgraded.canAccessSuperAdmin)
    }

    @Test
    fun `online repository fails gracefully when firestore or user is unavailable`() = runBlocking {
        assertTrue(authRepo.verifyOnlineParentPass(listOf("88", "88").joinToString("")))
        assertFalse(authRepo.verifyOnlineParentPass("9999"))

        val repo = OnlineParentalRepository(db = null, auth = null)
        val profileRes = repo.upsertUserProfile(OnlineAccountTier.ADVANCED, "+15551234567", advancedPasswordInput = listOf("88", "88").joinToString(""))
        assertTrue(profileRes.isFailure)

        val presenceRes = repo.publishDevicePresence(
            OnlinePresenceSnapshot(
                deviceId = "dev-1",
                deviceName = "Pixel",
                deviceRole = ParentalDeviceRole.CHILD,
                platform = DevicePlatform.ANDROID_PHONE,
                localIp = "192.168.1.10",
                hostPort = 49152,
                fingerprint = "abc",
                batteryPercent = 90,
                activeAppName = "WiFiLink",
                downtimeEnabled = false,
                dailyLimitMinutes = 60,
                screenLocked = false,
                accountTier = OnlineAccountTier.ADVANCED,
                mobileNumber = "+15551234567",
            ),
        )
        assertTrue(presenceRes.isFailure)

        val cmdRes = repo.sendParentalCommand(
            mobileNumber = "+15551234567",
            senderDeviceId = "dev-1",
            targetDeviceId = "dev-2",
            action = ParentalCommandAction.LOCK_DEVICE,
        )
        assertTrue(cmdRes.isFailure)
        val globalCmdRes = repo.sendGlobalSuperAdminCommand(
            targetUserId = "uid-2",
            targetDeviceId = "dev-2",
            senderDeviceId = "dev-1",
            action = ParentalCommandAction.LOCK_DEVICE,
        )
        assertTrue(globalCmdRes.isFailure)
        assertTrue(repo.observeOnlineDevices("uid-1").first().isEmpty())
        assertTrue(repo.observeGlobalDevices(true, "marufgoandgain@gmail.com", "uid-1").first().isEmpty())
    }

    @Test
    fun `lan tls session allows matching google email and mobile and rejects mismatches`() = runBlocking {
        val hostId = crypto.generateIdentity("host-peer")
        val ctrlId = crypto.generateIdentity("ctrl-peer")
        val server = WiFiLinkServer(crypto, TestInMemoryPeerStore()).apply {
            setAutoAcceptSameLan(true)
            configureCallbacks(
                isScreenSharingActive = { false },
                isRemoteInputReady = { true },
                onInputCommand = {},
                onStreamControl = {},
                accountEmailProvider = { "family.admin@gmail.com" },
                accountMobileProvider = { "+15559876543" },
            )
        }
        val port = server.start(hostId, "Parent Host", DevicePlatform.ANDROID_PHONE, preferredPort = 0)
        assertNotNull(port)

        val client = WiFiLinkClient(
            cryptoManager = crypto,
            trustedPeerRepository = TestInMemoryPeerStore(),
            reconnectionPolicy = ReconnectionPolicy(initialDelayMs = 50L, jitterFraction = 0.0),
        )
        try {
            // 1. Different Google email must be rejected cleanly
            client.connect(
                identity = ctrlId,
                localDeviceName = "Stranger Phone",
                localPlatform = DevicePlatform.ANDROID_PHONE,
                qualityPreset = StreamQualityPreset.AUTO_ADAPTIVE,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostId.peerId,
                    peerName = "Parent Host",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port!!,
                    expectedFingerprint = hostId.fingerprint,
                    pinCode = null,
                    trustDuration = TrustDuration.UNTIL_REVOKED,
                ),
                localAccountEmail = "other.user@gmail.com",
                localAccountMobile = "+15559876543",
            )
            val errState = withTimeout(5_000L) {
                while (client.state.value !is ConnectionState.Error) {
                    delay(25L)
                }
                client.state.value as ConnectionState.Error
            }
            assertTrue(errState.message.contains("mismatch", ignoreCase = true))
            client.disconnect("reset", clearTarget = true)

            // 2. Same Google email but mismatched mobile number must be rejected cleanly
            client.connect(
                identity = ctrlId,
                localDeviceName = "Wrong Number Phone",
                localPlatform = DevicePlatform.ANDROID_PHONE,
                qualityPreset = StreamQualityPreset.AUTO_ADAPTIVE,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostId.peerId,
                    peerName = "Parent Host",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port,
                    expectedFingerprint = hostId.fingerprint,
                    pinCode = null,
                    trustDuration = TrustDuration.UNTIL_REVOKED,
                ),
                localAccountEmail = "family.admin@gmail.com",
                localAccountMobile = "+15550001111",
            )
            val phoneErrState = withTimeout(5_000L) {
                while (client.state.value !is ConnectionState.Error) {
                    delay(25L)
                }
                client.state.value as ConnectionState.Error
            }
            assertTrue(phoneErrState.message.contains("mismatch", ignoreCase = true))
            client.disconnect("reset", clearTarget = true)

            // 3. Exact same Google email and mobile number connects successfully
            client.connect(
                identity = ctrlId,
                localDeviceName = "Parent Controller",
                localPlatform = DevicePlatform.ANDROID_PHONE,
                qualityPreset = StreamQualityPreset.AUTO_ADAPTIVE,
                target = WiFiLinkClient.TargetSpec(
                    peerId = hostId.peerId,
                    peerName = "Parent Host",
                    platform = DevicePlatform.ANDROID_PHONE,
                    host = "127.0.0.1",
                    port = port,
                    expectedFingerprint = hostId.fingerprint,
                    pinCode = null,
                    trustDuration = TrustDuration.UNTIL_REVOKED,
                ),
                localAccountEmail = "FAMILY.ADMIN@gmail.com",
                localAccountMobile = "+1 555-987-6543",
            )
            val connected = withTimeout(5_000L) {
                while (client.state.value !is ConnectionState.Connected) {
                    delay(25L)
                }
                client.state.value as ConnectionState.Connected
            }
            assertEquals("Parent Host", connected.metrics.peerName)
        } finally {
            client.disconnect("Test complete")
            server.stop()
        }
    }
}
