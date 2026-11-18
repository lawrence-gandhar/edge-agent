package com.personal.edgeagent.presentation.enginedemo

import app.cash.turbine.test
import com.personal.edgeagent.core.testing.FakeExecutionMonitor
import com.personal.edgeagent.core.testing.FakeScenarioRunner
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.NodeView
import com.personal.edgeagent.domain.agent.PlanRunView
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.ScenarioId
import com.personal.edgeagent.presentation.monitor.MonitorViewModel
import com.personal.edgeagent.presentation.monitor.countsText
import com.personal.edgeagent.presentation.monitor.dependencyText
import com.personal.edgeagent.presentation.monitor.nodeStatusText
import com.personal.edgeagent.presentation.monitor.planStatusText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private fun view(
    id: String,
    status: NodeStatus,
    after: Set<String> = emptySet(),
    attempts: Int = 1,
    took: Long? = null,
) = NodeView("p:$id", null, id, "fast", 0, after, status, attempts, null, took)

class EngineDemoTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val runner = FakeScenarioRunner()

    @Test
    fun runningAScenarioShowsItsReportWhenItEnds() = runTest {
        val viewModel = EngineDemoViewModel(runner)
        viewModel.run(ScenarioId.CHAIN)
        val state = viewModel.state.value
        assertNull(state.running)
        assertTrue(state.reports.getValue(ScenarioId.CHAIN).passed)
        assertEquals(listOf(ScenarioId.CHAIN), runner.runs)
    }

    @Test
    fun aSecondTapWhileOneIsRunningIsIgnored() = runTest {
        runner.hold = CompletableDeferred()
        val viewModel = EngineDemoViewModel(runner)
        viewModel.run(ScenarioId.PARALLEL)
        viewModel.run(ScenarioId.HYBRID)
        assertEquals(ScenarioId.PARALLEL, viewModel.state.value.running)
        assertEquals(listOf(ScenarioId.PARALLEL), runner.runs)
        runner.hold!!.complete(Unit)
        assertNull(viewModel.state.value.running)
    }

    @Test
    fun cancellingStopsTheRunAndSaysSo() = runTest {
        runner.hold = CompletableDeferred()
        val viewModel = EngineDemoViewModel(runner)
        viewModel.run(ScenarioId.WATCH)
        viewModel.cancel()
        val state = viewModel.state.value
        assertNull(state.running)
        assertTrue(state.message!!.contains("cancelled"))
        assertTrue(state.reports.isEmpty())
    }

    @Test
    fun runLabelsAreTheScenarioLetter() {
        assertEquals("Run A", runLabel(ScenarioId.PARALLEL))
        assertEquals("Run W", runLabel(ScenarioId.WATCH))
    }

    @Test
    fun theMonitorViewModelFollowsTheEngine() = runTest {
        val monitor = FakeExecutionMonitor()
        val viewModel = MonitorViewModel(monitor)
        viewModel.run.test {
            assertNull(awaitItem())
            monitor.state.value = PlanRunView("p", false, null, listOf(view("a", NodeStatus.RUNNING)))
            assertEquals(NodeStatus.RUNNING, awaitItem()!!.nodes.single().status)
            monitor.state.value = PlanRunView("p", true, PlanStatus.SUCCESS, listOf(view("a", NodeStatus.SUCCEEDED)))
            assertEquals(PlanStatus.SUCCESS, awaitItem()!!.status)
        }
    }

    @Test
    fun monitorTextDescribesProgressAndOutcome() {
        val nodes = listOf(
            view("a", NodeStatus.SUCCEEDED, took = 1_200),
            view("b", NodeStatus.RUNNING, setOf("a")),
            view("c", NodeStatus.RUNNING, setOf("a")),
            view("d", NodeStatus.FAILED, setOf("b", "c"), attempts = 3),
        )
        assertEquals("4 steps: 2 RUNNING, 1 SUCCEEDED, 1 FAILED", countsText(nodes))
        assertEquals("SUCCEEDED, 1200 ms", nodeStatusText(nodes[0]))
        assertEquals("FAILED, 3 attempts", nodeStatusText(nodes[3]))
        assertEquals("after b, c", dependencyText(nodes[3]))
        assertNull(dependencyText(nodes[0]))
        assertEquals("Running", planStatusText(PlanRunView("p", false, null, nodes)))
        val finished = PlanRunView("p", true, PlanStatus.PARTIAL_SUCCESS, nodes)
        assertEquals("Finished: PARTIAL_SUCCESS", planStatusText(finished))
    }
}
