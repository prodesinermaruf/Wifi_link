package com.example.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SpeedTestDao {
    @Query("SELECT * FROM speed_test_results WHERE accountUsername = :username ORDER BY timestampMs DESC LIMIT 100")
    fun observeForUser(username: String): Flow<List<SpeedTestResultEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertResult(result: SpeedTestResultEntity)

    @Query("DELETE FROM speed_test_results WHERE accountUsername = :username")
    suspend fun clearForUser(username: String)
}
