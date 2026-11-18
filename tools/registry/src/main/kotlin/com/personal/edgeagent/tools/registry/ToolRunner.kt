package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.core.common.withTimeoutResult
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.security.JournalStatus
import com.personal.edgeagent.domain.security.ToolJournal
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult

/**
 * The last stage: records the call in the journal (so it runs at most once per idempotency key), runs the tool with
 * its timeout, and records how it ended. If the tool itself finds the action needs approval (for example the button
 * it matched turned out to say "Send"), the call is handed back to [ApprovalGate] instead of being executed.
 */
class ToolRunner(
    private val journal: ToolJournal,
    private val approvalGate: ApprovalGate,
    private val time: TimeProvider,
) {
    suspend fun run(context: ApprovalContext, approved: Boolean): Verdict.Stop {
        val started = journal.begin(
            context.call.idempotencyKey, context.call.toolName, context.digest, time.now().toEpochMilli(),
        )
        if (!started) return duplicate(context)
        val result = execute(context.proceed, approved)
        return if (needsApprovalNow(result, approved)) handBack(context) else finish(context, result)
    }

    private fun duplicate(context: ApprovalContext): Verdict.Stop {
        val message = "This call (key ${context.call.idempotencyKey}) was already executed; " +
            "use a new key to run it again"
        return Verdict.Stop(
            ToolResult.Failure(ToolErrorCode.DUPLICATE_CALL, message, retryable = false),
            AuditOutcome.DUPLICATE_CALL,
            "duplicate idempotency key",
            context.proceed.risk,
        )
    }

    private suspend fun handBack(context: ApprovalContext): Verdict.Stop {
        journal.release(context.call.idempotencyKey)
        return approvalGate.ask(context)
    }

    private suspend fun finish(context: ApprovalContext, result: ToolResult): Verdict.Stop {
        val finishedAt = time.now().toEpochMilli()
        journal.finish(context.call.idempotencyKey, journalStatusOf(result), describe(result), finishedAt)
        return Verdict.Stop(
            result, outcomeOf(result), describe(result), context.proceed.risk, context.call.approvalId?.value,
        )
    }

    private suspend fun execute(proceed: Verdict.Proceed, approved: Boolean): ToolResult {
        val timed = suspendRunCatching {
            withTimeoutResult(proceed.tool.spec.timeout.toMillis()) { proceed.tool.execute(proceed.args, approved) }
        }
        return timed.fold(
            onSuccess = { inner -> inner.fold(onSuccess = { it }, onFailure = ToolResultMapper::fromError) },
            onFailure = ToolResultMapper::fromError,
        )
    }

    private fun needsApprovalNow(result: ToolResult, approved: Boolean): Boolean =
        !approved && result is ToolResult.Failure && result.code == ToolErrorCode.APPROVAL_REQUIRED

    private fun journalStatusOf(result: ToolResult): JournalStatus =
        if (result is ToolResult.Success) JournalStatus.COMPLETED else JournalStatus.FAILED

    private fun outcomeOf(result: ToolResult): AuditOutcome = when (result) {
        is ToolResult.Success -> AuditOutcome.EXECUTED
        is ToolResult.Denied -> AuditOutcome.EXECUTION_REFUSED
        else -> AuditOutcome.EXECUTION_FAILED
    }

    /** A short code for the journal and audit rows; never the result data itself. */
    private fun describe(result: ToolResult): String = when (result) {
        is ToolResult.Success -> "ok"
        is ToolResult.Failure -> result.code.name
        is ToolResult.Denied -> "refused"
        is ToolResult.AwaitingApproval -> "awaiting approval"
    }
}
