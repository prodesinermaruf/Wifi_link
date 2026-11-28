package com.example.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TrustedPeerDao {
    @Query("SELECT * FROM trusted_peers ORDER BY lastConnectedMs DESC")
    fun observeAllPeers(): Flow<List<TrustedPeerEntity>>

    @Query("SELECT * FROM trusted_peers WHERE peerId = :peerId LIMIT 1")
    suspend fun getPeerById(peerId: String): TrustedPeerEntity?

    @Query("SELECT * FROM trusted_peers WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getPeerByFingerprint(fingerprint: String): TrustedPeerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPeer(peer: TrustedPeerEntity)

    @Query("UPDATE trusted_peers SET isRevoked = 1 WHERE peerId = :peerId")
    suspend fun revokePeer(peerId: String)

    @Query("UPDATE trusted_peers SET trustDuration = :duration, expiresAtMs = :expiresAtMs, isRevoked = 0 WHERE peerId = :peerId")
    suspend fun updateTrustExpiration(peerId: String, duration: String, expiresAtMs: Long?)

    @Query("UPDATE trusted_peers SET lastHost = :host, lastPort = :port, lastConnectedMs = :connectedAtMs WHERE peerId = :peerId")
    suspend fun touchLastConnected(peerId: String, host: String, port: Int, connectedAtMs: Long)

    @Query("DELETE FROM trusted_peers WHERE peerId = :peerId")
    suspend fun deletePeer(peerId: String)
}
