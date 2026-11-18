package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.agent.ExecutionLimits
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.state.StateAccessGrant
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.execution.mock.MockPlans
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RUNS = 50
private const val LIMIT = 4
private const val NODES = 32
private const val STEP_MILLIS = 100L

private fun fast(vararg after: String, id: String) = PlanNode(
    id, "fast", dependsOn = after.toSet(),
    params = JsonObject(mapOf("delayMillis" to JsonPrimitive(STEP_MILLIS))),
)

/** 8 roots, 16 middle nodes that each need two roots, 8 final nodes that each need two middle ones: 32 in all. */
private fun layeredPlan(id: String): ExecutionPlan {
    val roots = (0 until 8).map { fast(id = "r$it") }
    val middle = (0 until 16).map { fast("r${it % 8}", "r${(it + 1) % 8}", id = "m$it") }
    val last = (0 until 8).map { fast("m${it * 2}", "m${it * 2 + 1}", id = "f$it") }
    return ExecutionPlan(id, roots + middle + last, ExecutionLimits(maxConcurrentAgents = LIMIT, maxNodes = NODES))
}

private fun TestScope.fixture() = EngineFixture({ testScheduler.currentTime })

/**
 * The hardening phase's concurrency stress (docs/phases/PHASE_10_HARDENING.md step 7): the largest plan the engine
 * accepts, run 50 times, and many plans at once. Virtual time makes every run deterministic, so a failure here is a
 * real defect and never a flake.
 */
class StressTest {
    @Test
    fun aThirtyTwoNodePlanRunFiftyTimesAlwaysFinishesInOrderWithinTheLimit() = runTest {
        repeat(RUNS) { run ->
            val fx = fixture()
            val plan = layeredPlan("big-$run")
            val result = fx.engine.run(plan)
            assertEquals("run $run", PlanStatus.SUCCESS, result.status)
            assertEquals(NODES, result.nodes.values.count { it.status == NodeStatus.SUCCEEDED })
            assertTrue("run $run never exceeds $LIMIT at once", fx.probe.maxObserved <= LIMIT)
            plan.nodes.forEach { node ->
                val start = fx.probe.intervals.getValue(node.nodeId).startMillis
                node.dependsOn.forEach { dep ->
                    val end = fx.probe.intervals.getValue(dep).endMillis
                    assertTrue("$dep ends before ${node.nodeId} starts", end <= start)
                }
            }
        }
    }

    @Test
    fun theLimitIsReachedSoTheStressActuallyRunsInParallel() = runTest {
        val fx = fixture()
        fx.engine.run(layeredPlan("busy"))
        assertEquals(LIMIT, fx.probe.maxObserved)
    }

    @Test
    fun eightPlansAtOnceOnOneEngineAllFinishAndStayIsolated() = runTest {
        val fx = fixture()
        val results = (1..8).map { n -> async { fx.engine.run(MockPlans.chain("chain-$n")) } }.awaitAll()
        assertTrue(results.all { it.status == PlanStatus.SUCCESS })
        results.forEach {
            assertEquals(MockPlans.CHAIN_RESULT, it.nodes.getValue("c").output!!.getValue("text").jsonPrimitive.content)
        }
    }

    @Test
    fun fiveWritersEndAtFiveHundredEveryTimeInFiftyRuns() = runTest {
        repeat(RUNS) { run ->
            val fx = fixture()
            val id = "counter-$run"
            assertEquals(PlanStatus.SUCCESS, fx.engine.run(MockPlans.sharedState(id)).status)
            val access = fx.state.accessFor(StateAccessGrant(StateScope.Plan(id), "check"))
            val stored = access.read(MockPlans.COUNTER_KEY).getOrNull()!!
            assertEquals("run $run", 500L, stored.value.jsonPrimitive.long)
        }
    }

    @Test
    fun aFailureInTheMiddleOfALargePlanSkipsOnlyWhatDependsOnIt() = runTest {
        val fx = fixture()
        val base = layeredPlan("broken")
        val broken = base.copy(
            nodes = base.nodes.map {
                if (it.nodeId == "m0") it.copy(agentId = "fail", params = JsonObject(emptyMap())) else it
            },
        )
        val result = fx.engine.run(broken)
        assertEquals(PlanStatus.PARTIAL_SUCCESS, result.status)
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("m0").status)
        assertEquals(NodeStatus.SKIPPED, result.nodes.getValue("f0").status)
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("f7").status)
    }
}
