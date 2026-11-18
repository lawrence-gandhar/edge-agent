package com.personal.edgeagent.domain.security

import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** The terminal result of one tool call; every call produces exactly one audit row. */
enum class AuditOutcome {
    NOT_ALLOWED,
    INVALID_ARGUMENTS,
    PERMISSION_REQUIRED,
    POLICY_DENIED,
    APPROVAL_REQUESTED,
    APPROVAL_REJECTED,
    DUPLICATE_CALL,
    EXECUTED,
    EXECUTION_FAILED,
    EXECUTION_REFUSED,
}

/** Never contains arguments or results, only their digest: the audit log must not become a second copy of the data. */
data class AuditEntry(
    val timestamp: Instant,
    val taskId: String,
    val agentId: String,
    val toolName: String,
    val argsDigest: String,
    val risk: RiskLevel?,
    val outcome: AuditOutcome,
    val approvalId: String?,
    val detail: String,
    val id: Long = 0,
)

/** Append-only by construction: there is no update or delete. */
fun interface AuditStore {
    suspend fun append(entry: AuditEntry)
}

fun interface AuditHistory {
    fun observeRecent(limit: Int): Flow<List<AuditEntry>>
}

enum class JournalStatus { STARTED, COMPLETED, FAILED }

/** Records that a call with this idempotency key started, so the same call is never executed twice. */
interface ToolJournal {
    /** True if this caller now owns the key; false if the key was already used. */
    suspend fun begin(key: String, toolName: String, argsDigest: String, nowMillis: Long): Boolean
    suspend fun finish(key: String, status: JournalStatus, resultCode: String, nowMillis: Long)

    /** Forgets a key whose call turned out to need approval first, so the approved retry can use it. */
    suspend fun release(key: String)
    suspend fun statusOf(key: String): JournalStatus?

    /** The calls made by one task: keys written by the engine start with "<taskId>|". Used only by recovery. */
    suspend fun callsOf(taskId: String): List<JournalCall>
}

/** One journal row as recovery sees it: which tool, and how far the call got. */
data class JournalCall(val toolName: String, val status: JournalStatus)
