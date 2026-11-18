package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.common.withTimeoutResult
import com.personal.edgeagent.domain.agent.ExecutionEngine
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.PlanResumer
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.PlanStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The one executor for every kind of plan: parallel, chained and hybrid are only different edges. This class
 * validates, applies the plan timeout and tells the monitor how it ended; [PlanRun] does the scheduling.
 */
class AgentExecutionEngine(
    private val parts: EngineParts,
    private val monitor: RunStateHolder,
) : ExecutionEngine, PlanResumer {
    override suspend fun run(plan: ExecutionPlan): PlanResult = runWith(plan, emptyMap())

    override suspend fun resume(plan: ExecutionPlan, completed: Map<String, NodeResult>): PlanResult =
        runWith(plan, completed)

    private suspend fun runWith(plan: ExecutionPlan, restored: Map<String, NodeResult>): PlanResult {
        parts.validator.problem(plan)?.let { return invalid(plan, it) }
        monitor.begin(plan.id)
        val gate = PriorityGate(allowedAgents(plan, parts.agentBudget?.value))
        val scope = RunScope(plan.id, plan.limits, gate)
        val run = PlanRun(plan, scope, parts, ::nested, restored)
        return try {
            val limit = plan.limits.planTimeoutMillis
            when (val timed = withTimeoutResult(limit) { watchingBudget(plan, gate) { run.playOut() } }) {
                is AppResult.Success -> timed.value.also { finish(plan, it.status) }
                is AppResult.Failure -> timedOut(plan, run)
            }
        } catch (cancelled: CancellationException) {
            finish(plan, PlanStatus.CANCELLED)
            throw cancelled
        }
    }

    /** While the plan runs, follows the budget: more or fewer new nodes may start, running ones are never touched. */
    private suspend fun <T> watchingBudget(plan: ExecutionPlan, gate: PriorityGate, block: suspend () -> T): T =
        coroutineScope {
            val watcher = parts.agentBudget?.let { budget ->
                launch { budget.collect { gate.resize(allowedAgents(plan, it)) } }
            }
            try {
                block()
            } finally {
                watcher?.cancel()
            }
        }

    private fun allowedAgents(plan: ExecutionPlan, budget: Int?) =
        minOf(plan.limits.maxConcurrentAgents, budget ?: Int.MAX_VALUE)

    private suspend fun timedOut(plan: ExecutionPlan, run: PlanRun): PlanResult {
        finish(plan, PlanStatus.TIMED_OUT)
        return PlanResult(plan.id, PlanStatus.TIMED_OUT, run.results, "The plan ran out of time")
    }

    private suspend fun nested(plan: ExecutionPlan, scope: RunScope): PlanResult {
        parts.validator.problem(plan)?.let { return invalid(plan, it) }
        return PlanRun(plan, scope, parts, ::nested).playOut()
    }

    private fun invalid(plan: ExecutionPlan, problem: String) =
        PlanResult(plan.id, PlanStatus.INVALID, emptyMap(), problem)

    /** Runs even when the caller was cancelled, so the monitor never shows a finished plan as still running. */
    private suspend fun finish(plan: ExecutionPlan, status: PlanStatus) =
        withContext(NonCancellable) { monitor.finish(plan.id, status) }
}
