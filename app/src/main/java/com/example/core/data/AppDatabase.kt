package com.example.core.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrustedPeerEntity::class,
        UserAccountEntity::class,
        SpeedTestResultEntity::class,
        ConnectionHistoryEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trustedPeerDao(): TrustedPeerDao
    abstract fun userAccountDao(): UserAccountDao
    abstract fun speedTestDao(): SpeedTestDao
    abstract fun connectionHistoryDao(): ConnectionHistoryDao
}
