package com.example.core.network

import com.example.core.model.LiveSpeedState
import com.example.core.model.SpeedEndpointConfig
import com.example.core.model.SpeedTestPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlin.math.abs

/**
 * Real HTTP/HTTPS throughput and latency measurement engine.
 * Measures actual socket/HTTP round-trip ping, inter-packet jitter, download throughput,
 * and upload throughput over live network requests. Never fabricates or mocks measurements.
 */
class InternetSpeedTester(
    private val downloadTargetBytes: Int = DEFAULT_DOWNLOAD_BYTES,
    private val uploadTargetBytes: Int = DEFAULT_UPLOAD_BYTES,
    private val maxPhaseDurationMs: Long = DEFAULT_PHASE_TIMEOUT_MS,
    private val pingSampleCount: Int = DEFAULT_PING_SAMPLES,
) {
    fun runSpeedTest(
        baseUrl: String = SpeedEndpointConfig.DEFAULT_SPEED_TEST_BASE_URL,
    ): Flow<LiveSpeedState> = flow {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val hostLabel = runCatching { URI(cleanBase).host ?: cleanBase }.getOrDefault(cleanBase)

        emit(
            LiveSpeedState(
                phase = SpeedTestPhase.MEASURING_PING,
                progress = 0.05f,
                endpointLabel = hostLabel,
            ),
        )

        // 1. Ping & Jitter via sequential zero-byte HTTP GET probes
        val rttSamplesMs = mutableListOf<Double>()
        for (i in 0 until pingSampleCount) {
            currentCoroutineContext().ensureActive()
            val probeUrl = "$cleanBase/__down?bytes=0&probe=$i&t=${System.nanoTime()}"
            val sampleMs = measureSingleProbeMs(probeUrl)
            if (sampleMs != null) {
                rttSamplesMs.add(sampleMs)
            }
            val currentAvg = rttSamplesMs.takeIf { it.isNotEmpty() }?.average()
            val currentJitter = computeJitterMs(rttSamplesMs)
            emit(
                LiveSpeedState(
                    phase = SpeedTestPhase.MEASURING_PING,
                    progress = 0.05f + 0.15f * ((i + 1).toFloat() / pingSampleCount.toFloat()),
                    pingMs = currentAvg,
                    jitterMs = currentJitter,
                    endpointLabel = hostLabel,
                ),
            )
        }

        if (rttSamplesMs.isEmpty()) {
            emit(
                LiveSpeedState(
                    phase = SpeedTestPhase.FAILED,
                    progress = 0f,
                    endpointLabel = hostLabel,
                    errorMessage = "Unable to reach $hostLabel. Check your internet connection and try again.",
                ),
            )
            return@flow
        }

        val finalPingMs = rttSamplesMs.average()
        val finalJitterMs = computeJitterMs(rttSamplesMs) ?: 0.0

        // 2. Real Download Throughput
        emit(
            LiveSpeedState(
                phase = SpeedTestPhase.MEASURING_DOWNLOAD,
                progress = 0.22f,
                pingMs = finalPingMs,
                jitterMs = finalJitterMs,
                endpointLabel = hostLabel,
            ),
        )

        var lastDownloadMbps: Double? = null
        val downloadError = runDownloadMeasurement(
            url = "$cleanBase/__down?bytes=$downloadTargetBytes&t=${System.nanoTime()}",
            onProgress = { progressFraction, mbps ->
                lastDownloadMbps = mbps
                emit(
                    LiveSpeedState(
                        phase = SpeedTestPhase.MEASURING_DOWNLOAD,
                        progress = 0.22f + (0.38f * progressFraction),
                        pingMs = finalPingMs,
                        jitterMs = finalJitterMs,
                        downloadMbps = mbps,
                        endpointLabel = hostLabel,
                    ),
                )
            },
        )

        if (downloadError != null || lastDownloadMbps == null) {
            emit(
                LiveSpeedState(
                    phase = SpeedTestPhase.FAILED,
                    progress = 0f,
                    pingMs = finalPingMs,
                    jitterMs = finalJitterMs,
                    endpointLabel = hostLabel,
                    errorMessage = downloadError ?: "Download stream interrupted before measuring throughput.",
                ),
            )
            return@flow
        }

        val finalDownloadMbps = lastDownloadMbps!!

        // 3. Real Upload Throughput
        emit(
            LiveSpeedState(
                phase = SpeedTestPhase.MEASURING_UPLOAD,
                progress = 0.62f,
                pingMs = finalPingMs,
                jitterMs = finalJitterMs,
                downloadMbps = finalDownloadMbps,
                endpointLabel = hostLabel,
            ),
        )

        var lastUploadMbps: Double? = null
        val uploadError = runUploadMeasurement(
            url = "$cleanBase/__up?t=${System.nanoTime()}",
            onProgress = { progressFraction, mbps ->
                lastUploadMbps = mbps
                emit(
                    LiveSpeedState(
                        phase = SpeedTestPhase.MEASURING_UPLOAD,
                        progress = 0.62f + (0.36f * progressFraction),
                        pingMs = finalPingMs,
                        jitterMs = finalJitterMs,
                        downloadMbps = finalDownloadMbps,
                        uploadMbps = mbps,
                        endpointLabel = hostLabel,
                    ),
                )
            },
        )

        if (uploadError != null || lastUploadMbps == null) {
            emit(
                LiveSpeedState(
                    phase = SpeedTestPhase.FAILED,
                    progress = 0f,
                    pingMs = finalPingMs,
                    jitterMs = finalJitterMs,
                    downloadMbps = finalDownloadMbps,
                    endpointLabel = hostLabel,
                    errorMessage = uploadError ?: "Upload test failed before completion.",
                ),
            )
            return@flow
        }

        emit(
            LiveSpeedState(
                phase = SpeedTestPhase.COMPLETED,
                progress = 1f,
                pingMs = finalPingMs,
                jitterMs = finalJitterMs,
                downloadMbps = finalDownloadMbps,
                uploadMbps = lastUploadMbps,
                endpointLabel = hostLabel,
                lastMeasuredAtMs = System.currentTimeMillis(),
            ),
        )
    }.flowOn(Dispatchers.IO)

    private fun measureSingleProbeMs(urlString: String): Double? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            val startNs = System.nanoTime()
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 5_000
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = conn.responseCode
            conn.inputStream?.use { stream ->
                val buf = ByteArray(1024)
                while (stream.read(buf) != -1) {
                    // Drain tiny probe payload
                }
            }
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            if (code in 200..399) elapsedMs else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun runDownloadMeasurement(
        url: String,
        onProgress: suspend (fraction: Float, mbps: Double) -> Unit,
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 8_000
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return "Speed server returned HTTP $code during download test."
            }

            val buffer = ByteArray(32 * 1024)
            var totalBytes = 0L
            val startNs = System.nanoTime()
            var lastEmitNs = startNs

            BufferedInputStream(conn.inputStream, buffer.size).use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                    if (elapsedMs >= maxPhaseDurationMs) break

                    val read = input.read(buffer)
                    if (read == -1) break
                    totalBytes += read

                    val nowNs = System.nanoTime()
                    if (nowNs - lastEmitNs >= 150_000_000L && totalBytes > 0L) {
                        val elapsedSec = ((nowNs - startNs) / 1_000_000_000.0).coerceAtLeast(0.001)
                        val mbps = (totalBytes * 8.0) / elapsedSec / 1_000_000.0
                        val timeFrac = ((nowNs - startNs) / 1_000_000.0 / maxPhaseDurationMs).toFloat()
                        val sizeFrac = totalBytes.toFloat() / downloadTargetBytes.toFloat()
                        onProgress(maxOf(timeFrac, sizeFrac).coerceIn(0.02f, 1f), mbps)
                        lastEmitNs = nowNs
                    }
                }
            }

            if (totalBytes <= 0L) {
                return "No download data received from speed server."
            }
            val totalSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.001)
            val finalMbps = (totalBytes * 8.0) / totalSec / 1_000_000.0
            onProgress(1f, finalMbps)
            null
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Exception) {
            err.localizedMessage ?: "Download connection failed."
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun runUploadMeasurement(
        url: String,
        onProgress: suspend (fraction: Float, mbps: Double) -> Unit,
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5_000
                readTimeout = 8_000
                useCaches = false
                setChunkedStreamingMode(32 * 1024)
                setRequestProperty("Content-Type", "application/octet-stream")
                setRequestProperty("Cache-Control", "no-cache")
            }

            val chunk = ByteArray(32 * 1024) { idx -> ((idx * 31) and 0xFF).toByte() }
            var totalSent = 0L
            val startNs = System.nanoTime()
            var lastEmitNs = startNs

            BufferedOutputStream(conn.outputStream, chunk.size).use { output ->
                while (totalSent < uploadTargetBytes) {
                    currentCoroutineContext().ensureActive()
                    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                    if (elapsedMs >= maxPhaseDurationMs && totalSent >= MIN_UPLOAD_BYTES) break

                    val remaining = (uploadTargetBytes - totalSent).toInt()
                    val toWrite = minOf(chunk.size, remaining)
                    output.write(chunk, 0, toWrite)
                    totalSent += toWrite

                    val nowNs = System.nanoTime()
                    if (nowNs - lastEmitNs >= 150_000_000L && totalSent > 0L) {
                        val elapsedSec = ((nowNs - startNs) / 1_000_000_000.0).coerceAtLeast(0.001)
                        val mbps = (totalSent * 8.0) / elapsedSec / 1_000_000.0
                        val timeFrac = ((nowNs - startNs) / 1_000_000.0 / maxPhaseDurationMs).toFloat()
                        val sizeFrac = totalSent.toFloat() / uploadTargetBytes.toFloat()
                        onProgress(maxOf(timeFrac, sizeFrac).coerceIn(0.02f, 0.95f), mbps)
                        lastEmitNs = nowNs
                    }
                }
                output.flush()
            }

            val code = conn.responseCode
            conn.inputStream?.use { input ->
                val drain = ByteArray(1024)
                while (input.read(drain) != -1) {
                    // Drain response
                }
            }

            if (code !in 200..299) {
                return "Speed server returned HTTP $code during upload test."
            }
            if (totalSent <= 0L) {
                return "No upload data transmitted."
            }

            val totalSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.001)
            val finalMbps = (totalSent * 8.0) / totalSec / 1_000_000.0
            onProgress(1f, finalMbps)
            null
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Exception) {
            err.localizedMessage ?: "Upload connection failed."
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val DEFAULT_DOWNLOAD_BYTES = 10 * 1024 * 1024
        private const val DEFAULT_UPLOAD_BYTES = 2 * 1024 * 1024
        private const val MIN_UPLOAD_BYTES = 256 * 1024L
        private const val DEFAULT_PHASE_TIMEOUT_MS = 6_000L
        private const val DEFAULT_PING_SAMPLES = 6

        fun computeJitterMs(samples: List<Double>): Double? {
            if (samples.size < 2) return if (samples.size == 1) 0.0 else null
            var diffSum = 0.0
            for (i in 1 until samples.size) {
                diffSum += abs(samples[i] - samples[i - 1])
            }
            return diffSum / (samples.size - 1)
        }
    }
}
