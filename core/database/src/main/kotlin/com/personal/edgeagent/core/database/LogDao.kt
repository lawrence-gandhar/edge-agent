package com.personal.edgeagent.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LogDao {
    @Insert
    suspend fun insert(entity: LogEntryEntity): Long

    @Query("SELECT * FROM log_entries ORDER BY timestampMillis DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<LogEntryEntity>>

    @Query("DELETE FROM log_entries WHERE timestampMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM log_entries")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM log_entries")
    suspend fun count(): Int
}
