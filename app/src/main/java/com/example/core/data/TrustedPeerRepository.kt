package com.example.core.data

import com.example.core.model.DevicePlatform
import com.example.core.model.TrustDuration
import com.example.core.model.TrustStatus
import com.example.core.security.AuthSecurityManager
import kotlinx.coroutines.flow.Flow

interface TrustedPeerStore {
    suspend fun getPeer(peerId: String): TrustedPeerEntity?
    suspend fun isTrustedAndValid(peerId: String, fingerprint: String): Boolean
    suspend fun saveTrustedPeer(
        peerId: String,
        deviceName: String,
        platform: DevicePlatform,
        fingerprint: String,
        host: String,
        port: Int,
        duration: TrustDuration,
    ): TrustedPeerEntity
    suspend fun touchLastConnected(peerId: String, host: String, port: Int)
    suspend fun revokePeer(peerId: String)
}

class TrustedPeerRepository(
    private val dao: TrustedPeerDao,
    private val authSecurityManager: AuthSecurityManager? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : TrustedPeerStore {
    val allPeers: Flow<List<TrustedPeerEntity>> = dao.observeAllPeers()

    override suspend fun getPeer(peerId: String): TrustedPeerEntity? = dao.getPeerById(peerId)

    suspend fun getByFingerprint(fingerprint: String): TrustedPeerEntity? =
        dao.getPeerByFingerprint(fingerprint)

    fun evaluateTrustStatus(peer: TrustedPeerEntity?, nowMs: Long = clockMs()): TrustStatus {
        if (peer == null) return TrustStatus.UNTRUSTED
        if (peer.isRevoked) return TrustStatus.REVOKED
        if (!verifySealedIdentityBlob(peer)) return TrustStatus.REVOKED
        val expiresAt = peer.expiresAtMs
        if (expiresAt != null && nowMs >= expiresAt) return TrustStatus.TRUST_EXPIRED
        return TrustStatus.TRUSTED_ACTIVE
    }

    override suspend fun isTrustedAndValid(peerId: String, fingerprint: String): Boolean {
        val peer = dao.getPeerById(peerId) ?: return false
        if (!peer.fingerprint.equals(fingerprint, ignoreCase = true)) return false
        return evaluateTrustStatus(peer) == TrustStatus.TRUSTED_ACTIVE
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
        val now = clockMs()
        val expiresAt = duration.durationMs?.let { now + it }
        val payload = buildIdentityPayload(peerId, fingerprint, platform.name, now)
        val sealedBlob = authSecurityManager?.sealEncryptedBlob(payload).orEmpty()
        val entity = TrustedPeerEntity(
            peerId = peerId,
            deviceName = deviceName,
            platform = platform.name,
            fingerprint = fingerprint,
            lastHost = host,
            lastPort = port,
            trustDuration = duration.name,
            trustedAtMs = now,
            expiresAtMs = expiresAt,
            isRevoked = false,
            lastConnectedMs = now,
            sealedIdentityBlob = sealedBlob,
        )
        dao.upsertPeer(entity)
        return entity
    }

    suspend fun updateTrustDuration(peerId: String, duration: TrustDuration) {
        val now = clockMs()
        val expiresAt = duration.durationMs?.let { now + it }
        dao.updateTrustExpiration(peerId, duration.name, expiresAt)
    }

    override suspend fun touchLastConnected(peerId: String, host: String, port: Int) {
        dao.touchLastConnected(peerId, host, port, clockMs())
    }

    override suspend fun revokePeer(peerId: String) {
        dao.revokePeer(peerId)
    }

    suspend fun deletePeer(peerId: String) {
        dao.deletePeer(peerId)
    }

    private fun buildIdentityPayload(
        peerId: String,
        fingerprint: String,
        platform: String,
        trustedAtMs: Long,
    ): String = "$peerId|${fingerprint.uppercase()}|$platform|$trustedAtMs"

    private fun verifySealedIdentityBlob(peer: TrustedPeerEntity): Boolean {
        val manager = authSecurityManager ?: return true
        if (peer.sealedIdentityBlob.isBlank()) return true
        val plain = manager.unsealEncryptedBlob(peer.sealedIdentityBlob) ?: return false
        val expected = buildIdentityPayload(peer.peerId, peer.fingerprint, peer.platform, peer.trustedAtMs)
        return plain == expected
    }
}
