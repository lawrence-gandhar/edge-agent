package com.personal.edgeagent.tools

import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.ScenarioId
import com.personal.edgeagent.domain.state.TaskStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

private const val CANCEL_AFTER_MILLIS = 600L
private const val TIMEOUT_MILLIS = 1_500L
private const val GENEROUS_MILLIS = 5_000L

private fun newPlanId(prefix: String) = prefix + "-" + UUID.randomUUID().toString().take(8)

/**
 * Phase 5 on a real device: the real engine, real Room (tasks and events, encrypted goals), the real Keystore and
 * real time, driven by scripted agents only. Timings use generous tolerances; overlap is proven by the probe.
 */
class EngineDeviceTest {
    private val entry = tools()
    private val engine = entry.executionEngine()
    private val monitor = entry.executionMonitor()
    private val tasks = entry.taskStore()

    private fun scenario(id: ScenarioId) = runBlocking { entry.scenarioRunner().run(id) }

    @Test
    fun scenarioAParallelAgentsOverlapInRealTime() {
        val report = scenario(ScenarioId.PARALLEL)
        assertTrue(report.detail.joinToString("\n"), report.passed)
        assertTrue("took ${report.wallMillis} ms", report.wallMillis < GENEROUS_MILLIS)
    }

    @Test
    fun scenarioBChainPassesExactOutputs() = assertPasses(ScenarioId.CHAIN)

    @Test
    fun scenarioCHybridMergeWaitsForBothBranches() = assertPasses(ScenarioId.HYBRID)

    @Test
    fun scenarioDFailureIsolationSkipsOnlyTheDependents() = assertPasses(ScenarioId.FAILURE_ISOLATION)

    @Test
    fun scenarioEFiveWritersLoseNothingOnRealRoom() = assertPasses(ScenarioId.SHARED_STATE)

    @Test
    fun theWatchScenarioRunsToTheEnd() = assertPasses(ScenarioId.WATCH)

    @Test
    fun aRunIsPersistedAsTasksThatCanBeReadBackAfterwards() = runBlocking {
        val result = engine.run(com.personal.edgeagent.execution.mock.MockPlans.chain(newPlanId("persist")))
        assertEquals(PlanStatus.SUCCESS, result.status)
        val stored = tasks.byPlan(result.planId).getOrNull()!!
        assertEquals(3, stored.size)
        assertTrue(stored.all { it.status == TaskStatus.SUCCEEDED })
    }

    @Test
    fun cancellingARealRunStopsEveryStepAndPersistsTheCancellation() = runBlocking {
        val planId = newPlanId("cancel")
        val plan = ExecutionPlan(planId, listOf(PlanNode("h1", "hang"), PlanNode("h2", "hang"), after("h3", "h1")))
        val job = launch(Dispatchers.Default) { engine.run(plan) }
        delay(CANCEL_AFTER_MILLIS)
        job.cancelAndJoin()
        val view = monitor.current.value!!
        assertEquals(planId, view.planId)
        assertTrue(view.finished)
        assertEquals(PlanStatus.CANCELLED, view.status)
        assertTrue(view.nodes.all { it.status == NodeStatus.CANCELLED })
        assertTrue(tasks.byPlan(planId).getOrNull()!!.all { it.status == TaskStatus.CANCELLED })
    }

    @Test
    fun aHangingStepTimesOutInRealTimeAndItsDependentIsSkipped() = runBlocking {
        val plan = ExecutionPlan(
            newPlanId("timeout"),
            listOf(PlanNode("h", "hang", timeoutMillis = TIMEOUT_MILLIS), after("n", "h")),
        )
        val started = System.currentTimeMillis()
        val result = engine.run(plan)
        val took = System.currentTimeMillis() - started
        assertEquals(NodeStatus.TIMED_OUT, result.nodes.getValue("h").status)
        assertEquals(NodeStatus.SKIPPED, result.nodes.getValue("n").status)
        assertTrue("took $took ms", took in TIMEOUT_MILLIS until TIMEOUT_MILLIS + GENEROUS_MILLIS)
    }

    private fun after(id: String, dependency: String) =
        PlanNode(id, "fast", dependsOn = setOf(dependency), params = JsonObject(mapOf("text" to JsonPrimitive(id))))

    private fun assertPasses(id: ScenarioId) {
        val report = scenario(id)
        assertTrue(report.detail.joinToString("\n"), report.passed)
    }
}
