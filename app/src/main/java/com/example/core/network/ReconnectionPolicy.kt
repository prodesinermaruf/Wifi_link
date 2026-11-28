package com.example.core.network

import kotlin.math.min
import kotlin.random.Random

class ReconnectionPolicy(
    private val initialDelayMs: Long = 1_000L,
    private val maxDelayMs: Long = 30_000L,
    private val multiplier: Double = 2.0,
    private val maxAttempts: Int = 8,
    private val jitterFraction: Double = 0.15,
    private val random: Random = Random.Default,
) {
    fun shouldRetry(attempt: Int): Boolean = attempt in 1..maxAttempts

    fun delayForAttemptMs(attempt: Int): Long {
        if (attempt <= 1) return initialDelayMs
        var delay = initialDelayMs.toDouble()
        repeat(attempt - 1) {
            delay = min(maxDelayMs.toDouble(), delay * multiplier)
        }
        val capped = delay.toLong().coerceAtMost(maxDelayMs)
        if (jitterFraction <= 0.0) return capped
        val jitterRange = (capped * jitterFraction).toLong().coerceAtLeast(1L)
        val delta = random.nextLong(-jitterRange, jitterRange + 1)
        return (capped + delta).coerceIn(initialDelayMs, maxDelayMs)
    }
}

class SessionSingleFlightGuard {
    private var activeTargetKey: String? = null

    @Synchronized
    fun tryAcquire(targetKey: String): Boolean {
        if (activeTargetKey != null) return false
        activeTargetKey = targetKey
        return true
    }

    @Synchronized
    fun currentTarget(): String? = activeTargetKey

    @Synchronized
    fun release(targetKey: String? = null) {
        if (targetKey == null || activeTargetKey == targetKey) {
            activeTargetKey = null
        }
    }
}
