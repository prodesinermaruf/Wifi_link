package com.example

import com.example.core.network.ReconnectionPolicy
import com.example.core.network.SessionSingleFlightGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectionAndGuardTest {

    @Test
    fun `exponential backoff scales smoothly and caps at maxDelayMs`() {
        val policy = ReconnectionPolicy(
            initialDelayMs = 1_000L,
            maxDelayMs = 16_000L,
            multiplier = 2.0,
            maxAttempts = 6,
            jitterFraction = 0.0,
        )

        assertEquals(1_000L, policy.delayForAttemptMs(1))
        assertEquals(2_000L, policy.delayForAttemptMs(2))
        assertEquals(4_000L, policy.delayForAttemptMs(3))
        assertEquals(8_000L, policy.delayForAttemptMs(4))
        assertEquals(16_000L, policy.delayForAttemptMs(5))
        assertEquals(16_000L, policy.delayForAttemptMs(6))
    }

    @Test
    fun `retry policy stops cleanly after maxAttempts`() {
        val policy = ReconnectionPolicy(maxAttempts = 4)
        assertFalse(policy.shouldRetry(0))
        assertTrue(policy.shouldRetry(1))
        assertTrue(policy.shouldRetry(4))
        assertFalse(policy.shouldRetry(5))
    }

    @Test
    fun `single flight guard prevents duplicate simultaneous connections`() {
        val guard = SessionSingleFlightGuard()

        assertTrue(guard.tryAcquire("192.168.1.25:49152"))
        assertFalse(guard.tryAcquire("192.168.1.25:49152"))
        assertFalse(guard.tryAcquire("192.168.1.99:49152"))
        assertEquals("192.168.1.25:49152", guard.currentTarget())

        // Releasing a mismatched key must not drop the active target
        guard.release("192.168.1.99:49152")
        assertEquals("192.168.1.25:49152", guard.currentTarget())

        guard.release("192.168.1.25:49152")
        assertNull(guard.currentTarget())
        assertTrue(guard.tryAcquire("192.168.1.99:49152"))
    }
}
