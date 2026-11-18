package com.personal.edgeagent.agents

import com.personal.edgeagent.ai.runtime.ExecutedCall
import com.personal.edgeagent.ai.runtime.toArguments
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.AgentRunContext
import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.decision
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.serialization.json.JsonElement
import java.util.concurrent.atomic.AtomicInteger

/** What a tool call came to, after any waiting for the person. */
sealed interface ToolOutcome {
    data class Done(val data: JsonElement, val approval: String?) : ToolOutcome

    /** The call did not happen; [message] says why in words fit for the screen. */
    data class Refused(val message: String, val retryable: Boolean) : ToolOutcome
}

/**
 * One agent run's access to tools. A call that needs approval waits here for the person's decision and then retries
 * the very same call with the approval; nothing in this class can grant an approval, only read its status.
 */
class SpecialistRun(
    val setting: AgentSetting,
    val invoker: ToolInvoker,
    val context: AgentRunContext,
    private val approvals: ApprovalRequester,
    /** Different for every attempt of a step, so a safe read repeated by a retry is a new call, not a duplicate. */
    private val runId: String,
) {
    private val sequence = AtomicInteger()

    suspend fun callTool(name: String, arguments: Map<String, Any?>): ToolOutcome {
        val key = "$runId-$name-${sequence.incrementAndGet()}"
        return settle(ToolCall(name, arguments, key))
    }

    /** Finishes a call a model proposed that was left waiting for approval. */
    suspend fun finish(call: ExecutedCall, requestId: ApprovalId): ToolOutcome {
        val repeat = ToolCall(call.name, call.arguments.toArguments(), call.idempotencyKey)
        return awaitDecision(repeat, requestId)
    }

    private suspend fun settle(call: ToolCall): ToolOutcome = when (val result = invoker.invoke(call)) {
        is ToolResult.Success -> ToolOutcome.Done(result.data, approval = null)
        is ToolResult.Failure -> ToolOutcome.Refused(result.message, result.retryable)
        is ToolResult.Denied -> ToolOutcome.Refused("Not allowed: ${result.reason}", retryable = false)
        is ToolResult.AwaitingApproval -> awaitDecision(call, result.requestId)
    }

    private suspend fun awaitDecision(call: ToolCall, id: ApprovalId): ToolOutcome =
        when (approvals.decision(id)) {
            ApprovalStatus.APPROVED -> approved(call.copy(approvalId = id))
            ApprovalStatus.DENIED -> ToolOutcome.Refused("The person declined ${call.toolName}", retryable = false)
            else -> ToolOutcome.Refused("The approval for ${call.toolName} ran out of time", retryable = false)
        }

    private suspend fun approved(call: ToolCall): ToolOutcome = when (val result = invoker.invoke(call)) {
        is ToolResult.Success -> ToolOutcome.Done(result.data, approval = "approved")
        is ToolResult.Failure -> ToolOutcome.Refused(result.message, result.retryable)
        is ToolResult.Denied -> ToolOutcome.Refused("Not allowed: ${result.reason}", retryable = false)
        is ToolResult.AwaitingApproval -> ToolOutcome.Refused("The approval was not accepted", retryable = false)
    }
}

internal fun ToolOutcome.Refused.asFailure(): AgentOutcome.Failure = AgentOutcome.Failure(message, retryable)
