package com.personal.edgeagent.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Every state change is one conditional UPDATE, so two callers racing for the same row cannot both succeed: the
 * returned row count is 1 for the winner and 0 for everyone else.
 */
@Dao
interface ApprovalDao {
    @Insert
    suspend fun insert(entity: ApprovalEntity)

    @Query(
        "SELECT * FROM approvals WHERE taskId = :taskId AND agentId = :agentId AND argsDigest = :digest " +
            "AND status = 'PENDING' AND expiresAtMillis > :now LIMIT 1",
    )
    suspend fun findPending(taskId: String, agentId: String, digest: String, now: Long): ApprovalEntity?

    @Query(
        "UPDATE approvals SET status = :newStatus WHERE id = :id AND nonce = :nonce " +
            "AND status = 'PENDING' AND expiresAtMillis > :now",
    )
    suspend fun resolve(id: String, nonce: String, newStatus: String, now: Long): Int

    @Query(
        "UPDATE approvals SET status = 'CONSUMED' WHERE id = :id AND toolName = :toolName " +
            "AND argsDigest = :digest AND status = 'APPROVED' AND expiresAtMillis > :now",
    )
    suspend fun consume(id: String, toolName: String, digest: String, now: Long): Int

    @Query(
        "UPDATE approvals SET status = 'EXPIRED' " +
            "WHERE status IN ('PENDING', 'APPROVED') AND expiresAtMillis <= :now",
    )
    suspend fun expireDue(now: Long): Int

    @Query("UPDATE approvals SET status = 'EXPIRED' WHERE status IN ('PENDING', 'APPROVED')")
    suspend fun expireAllOpen(): Int

    @Query("SELECT * FROM approvals WHERE status IN (:statuses) ORDER BY createdAtMillis DESC, id DESC LIMIT :limit")
    fun observe(statuses: List<String>, limit: Int): Flow<List<ApprovalEntity>>

    @Query("SELECT status FROM approvals WHERE id = :id")
    fun observeStatus(id: String): Flow<String?>
}

/** No update and no delete: the audit log is append-only by construction. */
@Dao
interface AuditDao {
    @Insert
    suspend fun insert(entity: AuditEntity): Long

    @Query("SELECT * FROM audit_log ORDER BY timestampMillis DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AuditEntity>>

    @Query("SELECT COUNT(*) FROM audit_log")
    suspend fun count(): Int
}

@Dao
interface ToolJournalDao {
    /** Returns the new row id, or -1 if the key already exists (nothing is written). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun begin(entity: ToolJournalEntity): Long

    @Query(
        "UPDATE tool_journal SET status = :status, finishedAtMillis = :now, resultCode = :code " +
            "WHERE idempotencyKey = :key",
    )
    suspend fun finish(key: String, status: String, code: String, now: Long): Int

    @Query("DELETE FROM tool_journal WHERE idempotencyKey = :key AND status = 'STARTED'")
    suspend fun release(key: String): Int

    @Query("SELECT status FROM tool_journal WHERE idempotencyKey = :key")
    suspend fun statusOf(key: String): String?

    @Query(
        "SELECT toolName, status FROM tool_journal " +
            "WHERE substr(idempotencyKey, 1, length(:prefix)) = :prefix ORDER BY startedAtMillis",
    )
    suspend fun callsWithPrefix(prefix: String): List<JournalCallRow>
}

data class JournalCallRow(val toolName: String, val status: String)
