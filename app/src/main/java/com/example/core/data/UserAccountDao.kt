package com.example.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface UserAccountDao {
    @Query("SELECT * FROM user_accounts WHERE username = :username LIMIT 1")
    suspend fun getByUsername(username: String): UserAccountEntity?

    @Query("SELECT * FROM user_accounts ORDER BY createdAtMs ASC")
    fun observeAllAccounts(): Flow<List<UserAccountEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAccount(account: UserAccountEntity)

    @Query("DELETE FROM user_accounts WHERE username = :username")
    suspend fun deleteByUsername(username: String)

    @Query("SELECT COUNT(*) FROM user_accounts")
    suspend fun countAccounts(): Int
}
