package com.personal.edgeagent.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A compare-and-set is one statement: it matches the version or changes nothing, so no transaction is needed. */
@Dao
interface SharedStateDao {
    @Query("SELECT * FROM shared_state WHERE scope = :scope AND `key` = :key")
    suspend fun find(scope: String, key: String): SharedStateEntity?

    /** Returns the new row id, or -1 if the key already exists (nothing is written). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entity: SharedStateEntity): Long

    @Query(
        "UPDATE shared_state SET encryptedValue = :value, version = version + 1, updatedBy = :by, " +
            "updatedAtMillis = :now WHERE scope = :scope AND `key` = :key AND version = :expected",
    )
    suspend fun updateIfVersion(scope: String, key: String, expected: Long, value: String, by: String, now: Long): Int

    @Query("SELECT * FROM shared_state")
    suspend fun all(): List<SharedStateEntity>

    /** Plan-scoped values belong to one run's history; global and workflow-scoped values are not history. */
    @Query("DELETE FROM shared_state WHERE scope LIKE 'plan:%' AND updatedAtMillis < :cutoff")
    suspend fun deletePlanScopedOlderThan(cutoff: Long): Int

    @Query("DELETE FROM shared_state WHERE scope LIKE 'plan:%'")
    suspend fun deleteAllPlanScoped(): Int
}

@Dao
interface TaskDao {
    @Upsert
    suspend fun upsert(entity: TaskEntity)

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun find(id: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE planId = :planId ORDER BY createdAtMillis, id")
    suspend fun byPlan(planId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE status = :status ORDER BY createdAtMillis, id")
    suspend fun byStatus(status: String): List<TaskEntity>

    @Query("SELECT status, COUNT(*) AS count FROM tasks GROUP BY status")
    suspend fun countsByStatus(): List<StatusCount>

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: String)

    /** Finished history only: work that is pending, running or waiting for a decision is never deleted here. */
    @Query("DELETE FROM tasks WHERE updatedAtMillis < :cutoff AND status NOT IN ($LIVE_STATUSES)")
    suspend fun deleteFinishedOlderThan(cutoff: Long): Int

    @Query("DELETE FROM tasks WHERE status NOT IN ($LIVE_STATUSES)")
    suspend fun deleteAllFinished(): Int

    @Query("SELECT * FROM tasks WHERE status NOT IN ($LIVE_STATUSES) ORDER BY updatedAtMillis DESC LIMIT :limit")
    suspend fun finished(limit: Int): List<TaskEntity>

    @Query("SELECT COUNT(*) FROM tasks WHERE status NOT IN ($LIVE_STATUSES)")
    suspend fun countFinished(): Int

    @Query("SELECT COALESCE(SUM(length(encryptedGoal)), 0) FROM tasks WHERE status NOT IN ($LIVE_STATUSES)")
    suspend fun sizeFinished(): Long
}

private const val LIVE_STATUSES = "'PENDING', 'RUNNING', 'INTERRUPTED', 'NEEDS_REVIEW'"

data class StatusCount(val status: String, val count: Int)

@Dao
interface ArtifactDao {
    @Insert
    suspend fun insert(entity: ArtifactEntity)

    @Query("SELECT * FROM artifacts WHERE taskId = :taskId ORDER BY createdAtMillis, id")
    suspend fun byTask(taskId: String): List<ArtifactEntity>
}

@Dao
interface EventDao {
    @Insert
    suspend fun insert(entity: EventEntity): Long

    @Query("SELECT * FROM event_log ORDER BY sequence DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<EventEntity>

    @Query("SELECT * FROM event_log ORDER BY sequence DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<EventEntity>>

    @Query("DELETE FROM event_log WHERE atMillis < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query("DELETE FROM event_log")
    suspend fun deleteAll(): Int
}
