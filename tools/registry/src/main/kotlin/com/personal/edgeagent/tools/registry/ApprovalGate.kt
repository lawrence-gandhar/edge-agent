package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.security.ArgsCanonicalizer
import com.personal.edgeagent.domain.security.ApprovalDraft
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.security.StandingApprovals
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult

/** What the gate needs to know about the call it is deciding on. */
data class ApprovalContext(
    val principal: ToolPrincipal,
    val call: ToolCall,
    val digest: String,
    val proceed: Verdict.Proceed,
)

/**
 * Turns "this call needs a human" into either a pending request or the spending of a grant the human already gave.
 * It can ask and consume, never approve ([ApprovalRequester] has no way to).
 */
class ApprovalGate(private val approvals: ApprovalRequester, private val standing: StandingApprovals) {
    /**
     * Null when a valid grant for exactly this call was spent, or the person already said "always allow" to this
     * kind of action (ADR-055); otherwise the verdict that ends the call.
     */
    suspend fun check(context: ApprovalContext): Verdict.Stop? {
        val grant = context.call.approvalId ?: return if (isStanding(context)) null else ask(context)
        val spent = approvals.consume(grant, context.call.toolName, context.digest)
        return if (spent is AppResult.Failure) rejected(context, grant, spent.error.message) else null
    }

    private suspend fun isStanding(context: ApprovalContext) =
        standing.covers(context.call.toolName, ArgsCanonicalizer.canonicalize(context.call.arguments))

    /** Creates (or finds) the pending request and tells the caller to wait. */
    suspend fun ask(context: ApprovalContext): Verdict.Stop {
        val draft = ApprovalDraft(
            taskId = context.principal.taskId,
            agentId = context.principal.agentId,
            toolName = context.call.toolName,
            argsDigest = context.digest,
            displaySummary = context.proceed.tool.summarize(context.proceed.args),
            argsJson = ArgsCanonicalizer.canonicalize(context.call.arguments),
            risk = context.proceed.risk,
        )
        return when (val requested = approvals.request(draft)) {
            is AppResult.Success -> waiting(context, requested.value)
            is AppResult.Failure -> Verdict.Stop(
                ToolResult.Failure(ToolErrorCode.EXECUTION_FAILED, requested.error.message, retryable = false),
                AuditOutcome.APPROVAL_REJECTED,
                "approval could not be stored",
                context.proceed.risk,
            )
        }
    }

    private fun waiting(context: ApprovalContext, id: ApprovalId) = Verdict.Stop(
        ToolResult.AwaitingApproval(id),
        AuditOutcome.APPROVAL_REQUESTED,
        "waiting for a person",
        context.proceed.risk,
        id.value,
    )

    private fun rejected(context: ApprovalContext, id: ApprovalId, reason: String) = Verdict.Stop(
        ToolResult.Denied(reason),
        AuditOutcome.APPROVAL_REJECTED,
        "grant not accepted",
        context.proceed.risk,
        id.value,
    )
}
