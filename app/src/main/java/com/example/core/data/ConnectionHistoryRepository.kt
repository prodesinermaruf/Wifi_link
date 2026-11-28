package com.example.core.data

import kotlinx.coroutines.flow.Flow

interface ConnectionHistoryRecorder {
    suspend fun recordSession(
        peerId: String,
        peerName: String,
        platform: String,
        host: String,
        port: Int,
        sessionRole: String,
        startedAtMs: Long,
        endedAtMs: Long?,
        outcome: String,
    )
}

class ConnectionHistoryRepository(
    private val dao: ConnectionHistoryDao,
) : ConnectionHistoryRecorder {
    val history: Flow<List<ConnectionHistoryEntity>> = dao.observeHistory()

    override suspend fun recordSession(
        peerId: String,
        peerName: String,
        platform: String,
        host: String,
        port: Int,
        sessionRole: String,
        startedAtMs: Long,
        endedAtMs: Long?,
        outcome: String,
    ) {
        dao.insertEvent(
            ConnectionHistoryEntity(
                peerId = peerId,
                peerName = peerName,
                platform = platform,
                host = host,
                port = port,
                sessionRole = sessionRole,
                startedAtMs = startedAtMs,
                endedAtMs = endedAtMs,
                outcome = outcome,
            ),
        )
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}
