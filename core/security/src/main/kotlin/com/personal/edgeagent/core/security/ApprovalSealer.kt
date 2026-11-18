package com.personal.edgeagent.core.security

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.core.common.map
import com.personal.edgeagent.domain.security.ApprovalDraft
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalRequest
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.StoredApproval
import java.time.Duration
import java.time.Instant

private const val UNREADABLE = "Unreadable (the encryption key changed)"

/** How long a request stays valid. Higher risk gets a shorter window. */
class ApprovalExpiryPolicy {
    fun expiresAt(risk: RiskLevel, now: Instant): Instant = now.plus(
        if (risk >= RiskLevel.HIGH) HIGH_RISK_WINDOW else DEFAULT_WINDOW,
    )

    private companion object {
        val HIGH_RISK_WINDOW: Duration = Duration.ofMinutes(2)
        val DEFAULT_WINDOW: Duration = Duration.ofMinutes(5)
    }
}

/**
 * Converts between the readable [ApprovalDraft]/[ApprovalRequest] and the encrypted [StoredApproval]. Each ciphertext
 * is bound to its row id, so values cannot be swapped between rows.
 */
class ApprovalSealer(
    private val cipher: FieldCipher,
    private val time: TimeProvider,
    private val ids: IdGenerator,
    private val expiry: ApprovalExpiryPolicy = ApprovalExpiryPolicy(),
) {
    fun seal(draft: ApprovalDraft, id: String): AppResult<StoredApproval> {
        val now = time.now()
        return cipher.encrypt(draft.displaySummary, summaryContext(id)).andThen { summary ->
            cipher.encrypt(draft.argsJson, argsContext(id)).map { args ->
                StoredApproval(
                    id = id,
                    taskId = draft.taskId,
                    agentId = draft.agentId,
                    toolName = draft.toolName,
                    argsDigest = draft.argsDigest,
                    encryptedSummary = summary,
                    encryptedArgs = args,
                    risk = draft.risk.name,
                    createdAtMillis = now.toEpochMilli(),
                    expiresAtMillis = expiry.expiresAt(draft.risk, now).toEpochMilli(),
                    status = ApprovalStatus.PENDING.name,
                    nonce = ids.newId(),
                )
            }
        }
    }

    fun open(row: StoredApproval): ApprovalRequest = ApprovalRequest(
        id = ApprovalId(row.id),
        taskId = row.taskId,
        agentId = row.agentId,
        toolName = row.toolName,
        argsDigest = row.argsDigest,
        displaySummary = readable(cipher.decrypt(row.encryptedSummary, summaryContext(row.id))),
        argsJson = readable(cipher.decrypt(row.encryptedArgs, argsContext(row.id))),
        risk = RiskLevel.valueOf(row.risk),
        createdAt = Instant.ofEpochMilli(row.createdAtMillis),
        expiresAt = Instant.ofEpochMilli(row.expiresAtMillis),
        status = ApprovalStatus.valueOf(row.status),
        nonce = row.nonce,
    )

    private fun readable(result: AppResult<String>): String =
        result.fold(onSuccess = { it }, onFailure = { UNREADABLE })

    private fun summaryContext(id: String) = "approval.summary:$id"

    private fun argsContext(id: String) = "approval.args:$id"
}
