package com.personal.edgeagent.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A human-approval request. The summary and arguments are ciphertext (see FieldCipher); the digest is not. */
@Entity(
    tableName = "approvals",
    indices = [Index("status"), Index("taskId", "agentId", "argsDigest")],
)
data class ApprovalEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val agentId: String,
    val toolName: String,
    val argsDigest: String,
    val encryptedSummary: String,
    val encryptedArgs: String,
    val risk: String,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val status: String,
    val nonce: String,
)

/** Append-only record of every tool call outcome. Holds digests, never arguments or results. */
@Entity(tableName = "audit_log", indices = [Index("timestampMillis")])
data class AuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val taskId: String,
    val agentId: String,
    val toolName: String,
    val argsDigest: String,
    val risk: String?,
    val outcome: String,
    val approvalId: String?,
    val detail: String,
)

/** One row per idempotency key: the key can be started only once. */
@Entity(tableName = "tool_journal")
data class ToolJournalEntity(
    @PrimaryKey val idempotencyKey: String,
    val toolName: String,
    val argsDigest: String,
    val status: String,
    val startedAtMillis: Long,
    val finishedAtMillis: Long?,
    val resultCode: String?,
)
