package com.personal.edgeagent.agents

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.textOrNull
import com.personal.edgeagent.domain.workflow.WorkflowPlanSource

/**
 * Runs a saved workflow by name as one step of a request. It hands the workflow's compiled plan to the engine as a
 * delegation, so the workflow's steps run on the same engine, under the same limits, security and recording as any
 * other step. It has no tools of its own and nothing here can skip a step's approval.
 */
class WorkflowAgent(kit: SpecialistKit, private val plans: WorkflowPlanSource) :
    Specialist(kit, AgentDescriptors.workflow) {
    override suspend fun execute(input: AgentInput, run: SpecialistRun): AgentOutcome {
        val name = input.params.textOrNull("workflow")
            ?: return AgentOutcome.Failure("Say which workflow to run", retryable = false)
        return when (val plan = plans.planFor(name, "${run.context.task.id}.workflow")) {
            is AppResult.Success -> AgentOutcome.Delegate(plan.value)
            is AppResult.Failure -> AgentOutcome.Failure(plan.error.message, retryable = false)
        }
    }
}
