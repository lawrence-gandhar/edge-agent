package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.core.security.ArgsDigester
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolResult

/**
 * The one place a tool is executed. It only sequences the stages (each is its own class) and audits the outcome:
 * [ToolGate] (allowed, valid, capable, risk, policy) -> [ApprovalGate] (human approval when policy asks) ->
 * [ToolRunner] (journal, timeout, execute). Every call, however it ends, leaves exactly one audit row.
 */
class ToolExecutor(
    private val gate: ToolGate,
    private val approvalGate: ApprovalGate,
    private val runner: ToolRunner,
    private val audit: AuditLogger,
) {
    suspend fun execute(principal: ToolPrincipal, call: ToolCall): ToolResult {
        val digest = ArgsDigester.digest(call.toolName, call.arguments)
        val verdict = decide(principal, call, digest)
        val trace = AuditTrace(
            taskId = principal.taskId,
            agentId = principal.agentId,
            toolName = call.toolName,
            argsDigest = digest,
            risk = verdict.risk,
            approvalId = verdict.approvalId,
        )
        audit.record(trace, verdict.outcome, verdict.detail)
        return verdict.result
    }

    private suspend fun decide(principal: ToolPrincipal, call: ToolCall, digest: String): Verdict.Stop =
        when (val gated = gate.check(principal, call)) {
            is Verdict.Stop -> gated
            is Verdict.Proceed -> afterGate(ApprovalContext(principal, call, digest, gated))
        }

    private suspend fun afterGate(context: ApprovalContext): Verdict.Stop {
        // A grant is spent whenever one is presented: a tool may discover at run time that its target needs approval
        // even though the policy allowed the call, and the approved retry then comes back with that grant.
        val usesGrant = context.proceed.needsApproval || context.call.approvalId != null
        val approval = if (usesGrant) approvalGate.check(context) else null
        return approval ?: runner.run(context, approved = usesGrant)
    }
}

/** A [ToolInvoker] bound to one caller. An agent only ever receives an invoker built from its own allowed tools. */
class ScopedToolInvoker(
    private val principal: ToolPrincipal,
    private val executor: ToolExecutor,
) : ToolInvoker {
    override suspend fun invoke(call: ToolCall): ToolResult =
        suspendRunCatching { executor.execute(principal, call) }.fold(
            onSuccess = { it },
            onFailure = { error -> unexpected(error) },
        )

    private fun unexpected(error: AppError): ToolResult =
        ToolResult.Failure(ToolErrorCode.EXECUTION_FAILED, error.message, retryable = false)
}
