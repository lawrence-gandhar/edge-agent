package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.state.StateAccessGrant
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.execution.mock.MockPlans
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun TestScope.fixture() = EngineFixture({ testScheduler.currentTime })

/** The five mandatory scenarios of the Phase 5 exit gate, in virtual time with deterministic mock agents. */
class ScenarioTest {
    @Test
    fun aParallelAgentsRunAtTheSameTimeSoThreeOneSecondJobsTakeOneSecond() = runTest {
        val fx = fixture()
        val result = fx.engine.run(MockPlans.parallel("a"))
        assertEquals(PlanStatus.SUCCESS, result.status)
        assertEquals(1_000L, testScheduler.currentTime)
        val spans = fx.probe.intervals.values
        assertEquals(3, spans.size)
        assertTrue(spans.maxOf { it.startMillis } < spans.minOf { it.endMillis })
        assertEquals(3, fx.probe.maxObserved)
        assertEquals(3, result.nodes.values.count { it.output != null })
    }

    @Test
    fun bAChainPassesEachOutputOnExactlyAndNothingElse() = runTest {
        val fx = fixture()
        val result = fx.engine.run(MockPlans.chain("b"))
        assertEquals(PlanStatus.SUCCESS, result.status)
        assertEquals(MockPlans.CHAIN_RESULT, result.nodes.getValue("c").output!!.getValue("text").jsonPrimitive.content)
        val seenByB = fx.echoInput("b")
        assertEquals(setOf("a"), seenByB.upstream.keys)
        assertEquals(result.nodes.getValue("a").output, seenByB.upstream.getValue("a"))
        assertTrue(seenByB.upstream.getValue("a").keys == setOf("text"))
        assertEquals(1, fx.probe.maxObserved)
    }

    @Test
    fun cAHybridMergeStartsOnlyAfterBothBranchesFinish() = runTest {
        val fx = fixture()
        val result = fx.engine.run(MockPlans.hybrid("c"))
        assertEquals(PlanStatus.SUCCESS, result.status)
        val merged = result.nodes.getValue("m").output!!.getValue("text").jsonPrimitive.content
        assertEquals(MockPlans.HYBRID_RESULT, merged)
        val spans = fx.probe.intervals
        val branchesEnd = maxOf(spans.getValue("a2").endMillis, spans.getValue("b1").endMillis)
        assertTrue(spans.getValue("m").startMillis >= branchesEnd)
        assertTrue(spans.getValue("b1").startMillis < spans.getValue("a1").endMillis)
    }

    @Test
    fun dAFailureDoesNotStopItsSiblingsAndSkipsOnlyItsDependents() = runTest {
        val fx = fixture()
        val result = fx.engine.run(MockPlans.failureIsolation("d"))
        assertEquals(PlanStatus.PARTIAL_SUCCESS, result.status)
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("a").status)
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("b").status)
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("c").status)
        assertEquals(NodeStatus.SKIPPED, result.nodes.getValue("d").status)
        assertTrue(fx.probe.intervals.containsKey("b") && !fx.probe.intervals.containsKey("d"))
    }

    @Test
    fun eFiveWritersIncrementingOneKeyEndAtExactlyFiveHundred() = runTest {
        val fx = fixture()
        val result = fx.engine.run(MockPlans.sharedState("e"))
        assertEquals(PlanStatus.SUCCESS, result.status)
        val access = fx.state.accessFor(StateAccessGrant(StateScope.Plan("e"), "check"))
        val stored = access.read(MockPlans.COUNTER_KEY).getOrNull()!!
        assertEquals(500L, stored.value.jsonPrimitive.long)
        assertEquals(500L, stored.version)
    }
}
