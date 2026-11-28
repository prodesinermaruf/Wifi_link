package com.example.core.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "connection_history")
data class ConnectionHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val peerId: String,
    val peerName: String,
    val platform: String,
    val host: String,
    val port: Int,
    val sessionRole: String,
    val startedAtMs: Long,
    val endedAtMs: Long?,
    val outcome: String,
)
