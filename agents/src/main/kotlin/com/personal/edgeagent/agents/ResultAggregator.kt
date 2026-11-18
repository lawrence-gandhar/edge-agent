package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.StepReport
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.agent.SupervisorStatus
import com.personal.edgeagent.domain.agent.textOrNull

/** Turns the engine's result into what the person reads. Pure: no I/O, so every rule is a plain unit test. */
class ResultAggregator {
    fun report(
        request: String,
        source: PlanSource,
        plan: ExecutionPlan,
        result: PlanResult,
        agents: List<AgentSetting>,
    ): SupervisorReport {
        val names = agents.associate { it.descriptor.id to it.descriptor.displayName }
        val steps = plan.nodes.map { node ->
            val outcome = result.nodes[node.nodeId]
            val name = names[node.agentId] ?: node.agentId
            StepReport(node.nodeId, name, outcome?.status ?: NodeStatus.PENDING, summaryOf(outcome))
        }
        return SupervisorReport(
            request = request,
            source = source,
            status = statusOf(result.status),
            answer = answerOf(steps, result),
            steps = steps,
            waitedForApproval = result.nodes.values.any { it.output?.textOrNull("approval") != null },
        )
    }

    private fun summaryOf(outcome: NodeResult?): String = when {
        outcome == null -> "Did not run"
        outcome.status == NodeStatus.SUCCEEDED -> outcome.output?.textOrNull("summary") ?: "Done"
        else -> outcome.message ?: outcome.status.name.lowercase().replace('_', ' ')
    }

    private fun answerOf(steps: List<StepReport>, result: PlanResult): String {
        if (steps.isEmpty()) return result.message.orEmpty()
        return steps.joinToString("\n") { step ->
            val mark = if (step.status == NodeStatus.SUCCEEDED) "✓" else "✗"
            "$mark ${step.agentName}: ${step.summary}"
        }
    }

    private fun statusOf(status: PlanStatus): SupervisorStatus = when (status) {
        PlanStatus.SUCCESS -> SupervisorStatus.COMPLETED
        PlanStatus.PARTIAL_SUCCESS -> SupervisorStatus.PARTIAL
        PlanStatus.FAILED, PlanStatus.TIMED_OUT -> SupervisorStatus.FAILED
        PlanStatus.INVALID -> SupervisorStatus.INVALID_PLAN
        PlanStatus.CANCELLED -> SupervisorStatus.CANCELLED
    }
}
