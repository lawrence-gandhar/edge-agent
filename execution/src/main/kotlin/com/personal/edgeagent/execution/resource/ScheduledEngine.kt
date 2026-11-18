package com.personal.edgeagent.execution.resource

import com.personal.edgeagent.domain.agent.ExecutionEngine
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.PlanResumer
import kotlin.coroutines.coroutineContext

/**
 * The engine as everyone else sees it: every plan goes through the [AgentScheduler] first. It adds no other
 * behaviour, so the engine stays the only place plans are executed.
 */
class ScheduledEngine<E>(
    private val engine: E,
    private val scheduler: AgentScheduler,
) : ExecutionEngine, PlanResumer where E : ExecutionEngine, E : PlanResumer {
    override suspend fun run(plan: ExecutionPlan): PlanResult = scheduler.run(priority()) { engine.run(plan) }

    override suspend fun resume(plan: ExecutionPlan, completed: Map<String, NodeResult>): PlanResult =
        scheduler.run(priority()) { engine.resume(plan, completed) }

    private suspend fun priority() = coroutineContext[PlanPriorityElement]?.priority ?: PlanPriority.INTERACTIVE
}
