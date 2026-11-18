package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogStatus
import com.personal.edgeagent.core.common.StructuredLogger
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.security.AuditStore
import com.personal.edgeagent.domain.security.RiskLevel

/** Who did what, to the extent it can be said without keeping the data itself. */
data class AuditTrace(
    val taskId: String,
    val agentId: String,
    val toolName: String,
    val argsDigest: String,
    val risk: RiskLevel?,
    val approvalId: String?,
)

/** Writes one append-only audit row per tool call and mirrors it into the structured log. */
class AuditLogger(
    private val store: AuditStore,
    private val logger: StructuredLogger,
    private val time: TimeProvider,
) {
    suspend fun record(trace: AuditTrace, outcome: AuditOutcome, detail: String) {
        val now = time.now()
        store.append(
            AuditEntry(
                timestamp = now,
                taskId = trace.taskId,
                agentId = trace.agentId,
                toolName = trace.toolName,
                argsDigest = trace.argsDigest,
                risk = trace.risk,
                outcome = outcome,
                approvalId = trace.approvalId,
                detail = detail,
            ),
        )
        logger.log(
            LogEntry(
                timestamp = now,
                status = statusOf(outcome),
                message = "tool ${trace.toolName}: $outcome",
                taskId = trace.taskId,
                agentId = trace.agentId,
                toolName = trace.toolName,
                approvalStatus = trace.approvalId,
            ),
        )
    }

    private fun statusOf(outcome: AuditOutcome): LogStatus = when (outcome) {
        AuditOutcome.EXECUTED -> LogStatus.SUCCEEDED
        AuditOutcome.EXECUTION_FAILED -> LogStatus.FAILED
        AuditOutcome.APPROVAL_REQUESTED -> LogStatus.INFO
        else -> LogStatus.DENIED
    }
}
