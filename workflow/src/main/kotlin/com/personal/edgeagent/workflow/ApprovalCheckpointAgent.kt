package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.security.ArgsDigester
import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.AgentRunContext
import com.personal.edgeagent.domain.agent.text
import com.personal.edgeagent.domain.security.ApprovalDraft
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.decision
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Stops a workflow until the person has decided whether the next step may run. It asks through the same approval
 * requester every tool uses and can only read the answer: only the Approval Centre can give one. Declining, or letting
 * the request run out, fails this step, so the guarded step and everything after it is skipped.
 */
class ApprovalCheckpointAgent(private val approvals: ApprovalRequester) : Agent {
    override val id: String = CHECKPOINT_AGENT_ID

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome {
        val draft = draftFor(input.params, context.task.id)
        val requested = approvals.request(draft)
        val requestId = (requested as? AppResult.Success)?.value
            ?: return AgentOutcome.Failure("Could not ask for approval", retryable = false)
        return answer(requestId, draft)
    }

    private suspend fun answer(requestId: ApprovalId, draft: ApprovalDraft): AgentOutcome =
        when (approvals.decision(requestId)) {
            ApprovalStatus.APPROVED -> spend(requestId, draft)
            ApprovalStatus.DENIED -> AgentOutcome.Failure("The person declined to continue", retryable = false)
            else -> AgentOutcome.Failure("The approval ran out of time", retryable = false)
        }

    private suspend fun spend(requestId: ApprovalId, draft: ApprovalDraft): AgentOutcome =
        when (approvals.consume(requestId, draft.toolName, draft.argsDigest)) {
            is AppResult.Success -> AgentOutcome.Success(JsonObject(mapOf("approved" to JsonPrimitive(true))))
            is AppResult.Failure -> AgentOutcome.Failure("The approval could not be used", retryable = false)
        }

    private fun draftFor(params: JsonObject, taskId: String): ApprovalDraft {
        val workflow = params.text("workflow", "workflow")
        val step = params.text("step", "step")
        val agent = params.text("agent", "agent")
        val arguments = mapOf("workflow" to workflow, "step" to step, "agent" to agent)
        return ApprovalDraft(
            taskId = taskId,
            agentId = CHECKPOINT_AGENT_ID,
            toolName = TOOL_NAME,
            argsDigest = ArgsDigester.digest(TOOL_NAME, arguments),
            displaySummary = "Workflow '$workflow' wants to run its step '$step' ($agent)",
            argsJson = params.toString(),
            risk = RiskLevel.MEDIUM,
        )
    }

    private companion object {
        const val TOOL_NAME = "workflow.checkpoint"
    }
}
