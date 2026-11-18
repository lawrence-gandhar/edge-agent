package com.personal.edgeagent.execution.mock

import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.domain.agent.ExecutionEngine
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.ScenarioId
import com.personal.edgeagent.domain.agent.ScenarioReport
import com.personal.edgeagent.domain.agent.ScenarioRunner
import com.personal.edgeagent.domain.state.StateAccessGrant
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.execution.state.SharedStateManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Runs scenario A to E through the real engine with the scripted agents and says whether each one did what it
 * should. One scenario at a time (the probe is shared), so a second tap waits for the first.
 */
class EngineScenarioRunner(
    private val engine: ExecutionEngine,
    private val probe: ConcurrencyProbe,
    private val state: SharedStateManager,
    private val ids: IdGenerator,
    private val clock: () -> Long,
) : ScenarioRunner {
    private val oneAtATime = Mutex()

    override suspend fun run(scenario: ScenarioId): ScenarioReport = oneAtATime.withLock {
        probe.reset()
        val plan = planFor(scenario, "demo-${scenario.name.lowercase()}-${ids.newId().take(ID_CHARS)}")
        val startedAt = clock()
        val result = engine.run(plan)
        val wall = clock() - startedAt
        ScenarioJudge(probe).judge(scenario, result, counterOf(scenario, plan), wall)
    }

    private fun planFor(scenario: ScenarioId, id: String): ExecutionPlan = when (scenario) {
        ScenarioId.PARALLEL -> MockPlans.parallel(id)
        ScenarioId.CHAIN -> MockPlans.chain(id)
        ScenarioId.HYBRID -> MockPlans.hybrid(id)
        ScenarioId.FAILURE_ISOLATION -> MockPlans.failureIsolation(id)
        ScenarioId.SHARED_STATE -> MockPlans.sharedState(id)
        ScenarioId.WATCH -> MockPlans.watch(id)
    }

    private suspend fun counterOf(scenario: ScenarioId, plan: ExecutionPlan): Long? {
        if (scenario != ScenarioId.SHARED_STATE) return null
        val reader = state.accessFor(StateAccessGrant(StateScope.Plan(plan.id), "demo"))
        val entry = (reader.read(MockPlans.COUNTER_KEY) as? com.personal.edgeagent.core.common.AppResult.Success)?.value
        return entry?.value?.jsonPrimitive?.longOrNull
    }

    private companion object {
        const val ID_CHARS = 8
    }
}
