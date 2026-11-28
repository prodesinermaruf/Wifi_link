package com.example.core.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.core.model.DevicePlatform
import com.example.core.model.TrustDuration

@Entity(tableName = "trusted_peers")
data class TrustedPeerEntity(
    @PrimaryKey val peerId: String,
    val deviceName: String,
    val platform: String = DevicePlatform.ANDROID_PHONE.name,
    val fingerprint: String,
    val lastHost: String,
    val lastPort: Int,
    val trustDuration: String = TrustDuration.TWENTY_FOUR_HOURS.name,
    val trustedAtMs: Long,
    val expiresAtMs: Long?,
    val isRevoked: Boolean = false,
    val lastConnectedMs: Long = trustedAtMs,
    val sealedIdentityBlob: String = "",
)
