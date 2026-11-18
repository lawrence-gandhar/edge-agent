package com.personal.edgeagent.presentation.tooltesting

import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolResult
import javax.inject.Inject

/**
 * Sends one [ToolCommand] to the security pipeline. This screen has no other way to reach a tool: it holds only the
 * [ToolInvoker], so a click or reply cannot skip validation, policy or approval.
 */
class ToolCommandRunner @Inject constructor(private val invoker: ToolInvoker) {
    /** [approvalId] is set when retrying a call that a person has since approved in the Approval Centre. */
    suspend fun run(command: ToolCommand, key: String, approvalId: ApprovalId? = null): ToolResult {
        val request = command.toRequest()
        return invoker.invoke(ToolCall(request.toolName, request.arguments, key, approvalId))
    }
}

/** What the Result card shows for each way a call can end. */
fun ToolResult.describe(): String = when (this) {
    is ToolResult.Success -> data.toString()
    is ToolResult.Failure -> "Error ($code): $message"
    is ToolResult.Denied -> "Denied: $reason"
    is ToolResult.AwaitingApproval -> "Waiting for your approval in the Approval Centre."
}
