package com.example.core.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_accounts")
data class UserAccountEntity(
    @PrimaryKey
    val username: String,
    val role: String,
    val passwordSaltB64: String,
    val passwordHashB64: String,
    val createdAtMs: Long,
)
