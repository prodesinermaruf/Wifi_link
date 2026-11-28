package com.example.core.data

import kotlinx.coroutines.flow.Flow

class SpeedHistoryRepository(
    private val speedTestDao: SpeedTestDao,
) {
    fun observeForUser(username: String): Flow<List<SpeedTestResultEntity>> {
        return speedTestDao.observeForUser(username)
    }

    suspend fun recordResult(
        username: String,
        downloadMbps: Double,
        uploadMbps: Double,
        pingMs: Double,
        jitterMs: Double,
        transportLabel: String,
        endpointLabel: String,
    ) {
        if (username.isBlank()) return
        speedTestDao.insertResult(
            SpeedTestResultEntity(
                accountUsername = username,
                timestampMs = System.currentTimeMillis(),
                downloadMbps = downloadMbps,
                uploadMbps = uploadMbps,
                pingMs = pingMs,
                jitterMs = jitterMs,
                transportLabel = transportLabel,
                endpointLabel = endpointLabel,
            ),
        )
    }

    suspend fun clearForUser(username: String) {
        if (username.isBlank()) return
        speedTestDao.clearForUser(username)
    }
}
