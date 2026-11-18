package com.personal.edgeagent.domain.tools

import com.personal.edgeagent.domain.security.ApprovalId
import kotlinx.serialization.json.JsonElement

/**
 * One request to run a tool. [idempotencyKey] identifies the call: the same key is never executed twice.
 * [approvalId] is set when retrying a call that was waiting for approval.
 */
data class ToolCall(
    val toolName: String,
    val arguments: Map<String, Any?>,
    val idempotencyKey: String,
    val approvalId: ApprovalId? = null,
)

enum class ToolErrorCode {
    INVALID_ARGS,
    PERMISSION_REQUIRED,
    CAPABILITY_UNAVAILABLE,
    APPROVAL_REQUIRED,
    DUPLICATE_CALL,
    TIMEOUT,
    EXECUTION_FAILED,
}

sealed interface ToolResult {
    data class Success(val data: JsonElement) : ToolResult
    data class Failure(val code: ToolErrorCode, val message: String, val retryable: Boolean) : ToolResult
    data class Denied(val reason: String) : ToolResult
    data class AwaitingApproval(val requestId: ApprovalId) : ToolResult
}

/**
 * The only way to run a tool. Every call goes through the security pipeline; there is no other entry point
 * (the tool facades themselves are not callable from the UI or from agents, which Konsist enforces).
 */
fun interface ToolInvoker {
    suspend fun invoke(call: ToolCall): ToolResult
}
