package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentCatalog
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.workflow.WorkflowPlanSource
import com.personal.edgeagent.domain.workflow.WorkflowRepository
import kotlinx.coroutines.flow.first

/** Looks a saved workflow up by id or by name and compiles it. It cannot start anything, so agents may hold it. */
class WorkflowPlans(private val repository: WorkflowRepository) : WorkflowPlanSource {
    override suspend fun planFor(nameOrId: String, planId: String): AppResult<ExecutionPlan> {
        val all = repository.observe().first()
        val found = all.firstOrNull { it.id == nameOrId } ?: all.firstOrNull { it.name.equals(nameOrId, true) }
            ?: return failure(AppError.InvalidArgument("No saved workflow is called '$nameOrId'"))
        return WorkflowCompiler.compile(found, planId)
    }
}

/** The agents the workflow module itself provides: the approval checkpoint and the recovery demo step. */
class WorkflowAgents(approvals: ApprovalRequester) : AgentCatalog {
    private val agents: Map<String, Agent> =
        listOf<Agent>(ApprovalCheckpointAgent(approvals), DemoStepAgent()).associateBy { it.id }

    override fun find(agentId: String): Agent? = agents[agentId]
}
