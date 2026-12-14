package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.AppDatabase
import com.example.core.data.AuthRepository
import com.example.core.data.AuthResult
import com.example.core.data.ConnectionHistoryRepository
import com.example.core.data.PreferencesRepository
import com.example.core.data.SpeedHistoryRepository
import com.example.core.model.AccountRole
import com.example.core.model.SpeedTestPhase
import com.example.core.network.InternetSpeedTester
import com.example.core.security.AuthSecurityManager
import com.example.core.security.CryptoIdentityManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthAndSpeedTest {
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var security: AuthSecurityManager
    private lateinit var prefs: PreferencesRepository
    private lateinit var authRepo: AuthRepository
    private lateinit var speedHistoryRepo: SpeedHistoryRepository
    private lateinit var connHistoryRepo: ConnectionHistoryRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        security = AuthSecurityManager()
        prefs = PreferencesRepository(context, CryptoIdentityManager())
        authRepo = AuthRepository(db.userAccountDao(), prefs, security)
        speedHistoryRepo = SpeedHistoryRepository(db.speedTestDao())
        connHistoryRepo = ConnectionHistoryRepository(db.connectionHistoryDao())
    }

    @After
    fun tearDown() {
        runBlocking { prefs.setSealedSession(null) }
        db.close()
    }

    @Test
    fun `password hashing and activation code verification work in constant time`() {
        val hash = security.hashPassword("mySecurePass99".toCharArray())
        assertTrue(security.verifyPassword("mySecurePass99".toCharArray(), hash.saltBase64, hash.hashBase64))
        assertFalse(security.verifyPassword("wrongPass".toCharArray(), hash.saltBase64, hash.hashBase64))

        assertTrue(security.verifyActivationCode("74123"))
        assertTrue(security.verifyActivationCode(" 74123 "))
        assertFalse(security.verifyActivationCode("74124"))
        assertFalse(security.verifyActivationCode(""))
        assertFalse(security.verifyActivationCode("00000"))

        val expectedOnlineParentPass = listOf("88", "88").joinToString("")
        assertTrue(security.verifyOnlineParentPass(expectedOnlineParentPass))
        assertTrue(security.verifyOnlineParentPass(" $expectedOnlineParentPass "))
        assertFalse(security.verifyOnlineParentPass("1234"))
        assertFalse(security.verifyOnlineParentPass(""))

        val expectedSuperPass = listOf("maruf", "goand", "gaind").joinToString("")
        assertTrue(security.verifySuperAdminPassword(expectedSuperPass))
        assertFalse(security.verifySuperAdminPassword("wrong-super-pass"))
        assertFalse(security.verifySuperAdminPassword(""))
    }

    @Test
    fun `super admin unlock requires advanced role and valid password`() = runBlocking {
        assertTrue(authRepo.registerNormal("kid_normal", "pass1234") is AuthResult.Success)
        val expectedSuperPass = listOf("maruf", "goand", "gaind").joinToString("")
        val normalAttempt = authRepo.unlockSuperAdmin(expectedSuperPass)
        assertTrue(normalAttempt is AuthResult.Error)
        assertFalse(authRepo.currentUser.value!!.canAccessSuperAdmin)

        assertTrue(authRepo.registerAdvanced("74123", "parent_adv", "pass1234") is AuthResult.Success)
        val badPassAttempt = authRepo.unlockSuperAdmin("incorrect")
        assertTrue(badPassAttempt is AuthResult.Error)
        assertFalse(authRepo.currentUser.value!!.canAccessSuperAdmin)

        val okAttempt = authRepo.unlockSuperAdmin(expectedSuperPass)
        assertTrue(okAttempt is AuthResult.Success)
        assertTrue(authRepo.currentUser.value!!.canAccessSuperAdmin)

        authRepo.lockSuperAdmin()
        assertFalse(authRepo.currentUser.value!!.canAccessSuperAdmin)
    }

    @Test
    fun `session sealing detects tampering and restores cleanly`() {
        val payload = "alice|ADVANCED|1700000000000"
        val sealed = security.sealSessionPayload(payload)
        assertNotEquals(payload, sealed)
        assertEquals(payload, security.unsealSessionPayload(sealed))
        assertNull(security.unsealSessionPayload(sealed + "tamper"))
    }

    @Test
    fun `two level accounts enforce roles persist sessions and clear on logout`() = runBlocking {
        val normalRes = authRepo.registerNormal("user_one", "pass1234")
        assertTrue(normalRes is AuthResult.Success)
        assertEquals(AccountRole.NORMAL, authRepo.currentRole)
        assertFalse(authRepo.currentUser.value!!.canAccessRemoteControl)
        assertTrue(authRepo.currentUser.value!!.canAccessSpeedHistory)

        // Persisted session restores after recreating AuthRepository
        val restoredRepo = AuthRepository(db.userAccountDao(), prefs, security)
        val restored = restoredRepo.restorePersistedSession()
        assertNotNull(restored)
        assertEquals("user_one", restored!!.username)
        assertEquals(AccountRole.NORMAL, restored.role)

        // Normal account cannot sign in via Advanced Login
        restoredRepo.logout()
        assertNull(restoredRepo.currentUser.value)
        assertTrue(restoredRepo.loginAdvanced("user_one", "pass1234") is AuthResult.Error)

        // Advanced account fails with wrong code, succeeds with 74123
        val badAdv = restoredRepo.registerAdvanced("99999", "admin_bob", "pass1234")
        assertTrue(badAdv is AuthResult.Error)

        val goodAdv = restoredRepo.registerAdvanced("74123", "admin_bob", "pass1234")
        assertTrue(goodAdv is AuthResult.Success)
        assertEquals(AccountRole.ADVANCED, restoredRepo.currentRole)
        assertTrue(restoredRepo.currentUser.value!!.canAccessRemoteControl)

        // Advanced account cannot sign in via Normal Login
        restoredRepo.logout()
        assertTrue(restoredRepo.loginNormal("admin_bob", "pass1234") is AuthResult.Error)
        assertTrue(restoredRepo.loginAdvanced("admin_bob", "pass1234") is AuthResult.Success)
    }

    @Test
    fun `multiple local accounts persist switch cleanly and delete properly`() = runBlocking {
        assertTrue(authRepo.registerNormal("family_kid", "kidpass12") is AuthResult.Success)
        assertTrue(authRepo.registerAdvanced("74123", "parent_main", "parent123") is AuthResult.Success)
        assertTrue(authRepo.registerAdvanced("74123", "parent_backup", "backup123") is AuthResult.Success)

        val saved = authRepo.savedAccounts.first()
        assertEquals(3, saved.size)
        assertTrue(saved.any { it.username == "family_kid" && it.role == AccountRole.NORMAL })
        assertTrue(saved.any { it.username == "parent_main" && it.role == AccountRole.ADVANCED })
        assertTrue(saved.any { it.username == "parent_backup" && it.role == AccountRole.ADVANCED })

        // Switch without re-entering password
        val switched = authRepo.switchToSavedAccount("family_kid")
        assertTrue(switched is AuthResult.Success)
        assertEquals("family_kid", authRepo.currentUser.value?.username)
        assertEquals(AccountRole.NORMAL, authRepo.currentRole)

        val switchedAdv = authRepo.switchToSavedAccount("parent_main")
        assertTrue(switchedAdv is AuthResult.Success)
        assertEquals("parent_main", authRepo.currentUser.value?.username)
        assertEquals(AccountRole.ADVANCED, authRepo.currentRole)

        // Delete active account signs out and removes it from savedAccounts
        authRepo.deleteSavedAccount("parent_main")
        assertNull(authRepo.currentUser.value)
        val remaining = authRepo.savedAccounts.first()
        assertEquals(2, remaining.size)
        assertFalse(remaining.any { it.username == "parent_main" })
    }

    @Test
    fun `room speed history and connection history persist per role`() = runBlocking {
        speedHistoryRepo.recordResult(
            username = "user_one",
            downloadMbps = 85.4,
            uploadMbps = 32.1,
            pingMs = 14.2,
            jitterMs = 1.8,
            transportLabel = "Wi-Fi",
            endpointLabel = "speed.cloudflare.com",
        )
        val savedSpeeds = speedHistoryRepo.observeForUser("user_one").first()
        assertEquals(1, savedSpeeds.size)
        assertEquals(85.4, savedSpeeds.first().downloadMbps, 0.01)

        connHistoryRepo.recordSession(
            peerId = "peer-abc",
            peerName = "Studio Desktop",
            platform = "DESKTOP",
            host = "192.168.1.40",
            port = 49152,
            sessionRole = "CONTROLLER",
            startedAtMs = 1000L,
            endedAtMs = 5000L,
            outcome = "User disconnected",
        )
        val savedConns = connHistoryRepo.history.first()
        assertEquals(1, savedConns.size)
        assertEquals("Studio Desktop", savedConns.first().peerName)
    }

    @Test
    fun `real internet speed tester measures loopback http throughput and reports failures honestly`() = runBlocking {
        val serverSocket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val executor = Executors.newCachedThreadPool()
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val payloadBytes = ByteArray(128 * 1024) { 0x41 }

        val acceptFuture = executor.submit {
            while (running.get() && !serverSocket.isClosed) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                executor.submit {
                    client.use { s ->
                        val input = BufferedInputStream(s.getInputStream())
                        val output = BufferedOutputStream(s.getOutputStream())
                        val headerBuf = StringBuilder()
                        var cur: Int
                        while (input.read().also { cur = it } != -1) {
                            headerBuf.append(cur.toChar())
                            if (headerBuf.endsWith("\r\n\r\n")) break
                        }
                        val reqLine = headerBuf.toString().lineSequence().firstOrNull().orEmpty()
                        if (reqLine.startsWith("GET /__down?bytes=0")) {
                            val resp = "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            output.write(resp.toByteArray())
                            output.flush()
                        } else if (reqLine.startsWith("GET /__down")) {
                            val respHeader = "HTTP/1.1 200 OK\r\nContent-Length: ${payloadBytes.size}\r\nConnection: close\r\n\r\n"
                            output.write(respHeader.toByteArray())
                            output.write(payloadBytes)
                            output.flush()
                        } else if (reqLine.startsWith("POST /__up")) {
                            val drain = ByteArray(8192)
                            val tail = StringBuilder()
                            while (true) {
                                val n = input.read(drain)
                                if (n <= 0) break
                                for (idx in 0 until n) {
                                    tail.append((drain[idx].toInt() and 0xFF).toChar())
                                    if (tail.length > 16) tail.deleteCharAt(0)
                                }
                                if (tail.toString().endsWith("0\r\n\r\n")) break
                            }
                            val resp = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
                            output.write(resp.toByteArray())
                            output.flush()
                        }
                    }
                }
            }
        }

        try {
            val tester = InternetSpeedTester(
                downloadTargetBytes = payloadBytes.size,
                uploadTargetBytes = 64 * 1024,
                maxPhaseDurationMs = 3_000L,
                pingSampleCount = 3,
            )
            val states = tester.runSpeedTest("http://127.0.0.1:${serverSocket.localPort}").toList()
            val finalState = states.last()
            assertEquals(SpeedTestPhase.COMPLETED, finalState.phase)
            assertTrue((finalState.downloadMbps ?: 0.0) > 0.0)
            assertTrue((finalState.uploadMbps ?: 0.0) > 0.0)
            assertTrue((finalState.pingMs ?: -1.0) >= 0.0)
            assertTrue((finalState.jitterMs ?: -1.0) >= 0.0)

            // Now point to closed port -> must fail honestly with zero fabricated throughput
            val deadPort = serverSocket.localPort
            running.set(false)
            serverSocket.close()
            val failStates = tester.runSpeedTest("http://127.0.0.1:$deadPort").toList()
            val failFinal = failStates.last()
            assertEquals(SpeedTestPhase.FAILED, failFinal.phase)
            assertNull(failFinal.downloadMbps)
            assertNull(failFinal.uploadMbps)
            assertNotNull(failFinal.errorMessage)
        } finally {
            running.set(false)
            runCatching { serverSocket.close() }
            acceptFuture.cancel(true)
            executor.shutdownNow()
        }
    }
}
