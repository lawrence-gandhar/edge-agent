package com.personal.edgeagent.domain.security

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * The only approval API an agent-facing component may hold: it can ask and can check, never decide.
 * (Konsist: [ApprovalResolver] is referenced only from presentation.approvals.)
 */
interface ApprovalRequester {
    /** Creates a pending request, or returns the id of an identical one that is still pending. */
    suspend fun request(draft: ApprovalDraft): AppResult<ApprovalId>

    fun statusOf(id: ApprovalId): Flow<ApprovalStatus?>

    /**
     * Spends an approved request exactly once. Fails if it is missing, not approved, expired, already spent, or was
     * granted for a different tool or different arguments.
     */
    suspend fun consume(id: ApprovalId, toolName: String, argsDigest: String): AppResult<Unit>

    /** After a process restart nothing waiting for a human may stay valid. */
    suspend fun expireAllPending()
}

/** Waits until the person (or the clock) has decided a request; the one place that waiting is written. */
suspend fun ApprovalRequester.decision(id: ApprovalId): ApprovalStatus =
    statusOf(id).filterNotNull().first { it != ApprovalStatus.PENDING }

/** Held only by the Approval Centre. */
interface ApprovalResolver {
    fun pending(): Flow<List<ApprovalRequest>>
    fun history(): Flow<List<ApprovalRequest>>
    suspend fun resolve(id: ApprovalId, nonce: String, decision: ApprovalDecision): AppResult<Unit>

    /** Marks requests whose time ran out as expired, so the list stops showing them as actionable. */
    suspend fun sweepExpired()
}

/** Tells the user a request is waiting (a heads-up notification that deep-links to the Approval Centre). */
fun interface ApprovalAnnouncer {
    fun announce(toolName: String, risk: RiskLevel)
}

/** An approval as it is persisted: the summary and arguments are ciphertext. */
data class StoredApproval(
    val id: String,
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

/**
 * Persistence for approvals. The three state changes are atomic compare-and-set operations so that two callers can
 * never both win: each returns true only for the caller that changed the row.
 */
interface ApprovalStore {
    suspend fun insert(approval: StoredApproval)
    suspend fun findPending(taskId: String, agentId: String, argsDigest: String, nowMillis: Long): StoredApproval?
    suspend fun resolve(id: String, nonce: String, newStatus: ApprovalStatus, nowMillis: Long): Boolean
    suspend fun consume(id: String, toolName: String, argsDigest: String, nowMillis: Long): Boolean
    suspend fun expireDue(nowMillis: Long): Int
    suspend fun expireAllPending(): Int
    fun observe(statuses: Set<ApprovalStatus>, limit: Int): Flow<List<StoredApproval>>
    fun observeStatus(id: String): Flow<ApprovalStatus?>
}
