package com.personal.edgeagent.execution.resource

import com.personal.edgeagent.core.testing.FakeResourceBudgets
import com.personal.edgeagent.core.testing.FakeResourceMonitor
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceSnapshot
import com.personal.edgeagent.domain.resource.ThermalLevel
import com.personal.edgeagent.domain.resource.UserLimits
import com.personal.edgeagent.execution.engine.EngineFixture
import com.personal.edgeagent.execution.mock.MockPlans
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val BACKGROUND_HELD = ResourceBudget(4, 1, allowBackgroundWork = false, reason = "battery low")

@OptIn(ExperimentalCoroutinesApi::class)
class SchedulingTest {
    private fun TestScope.scheduler(budgets: FakeResourceBudgets) = AgentScheduler(budgets, backgroundScope)

    @Test
    fun theBudgetSetsHowManyPlansRunAtOnce() = runTest {
        val budgets = FakeResourceBudgets(ResourceBudget(2, 1))
        val scheduler = scheduler(budgets)
        val release = CompletableDeferred<Unit>()
        repeat(4) { launch { scheduler.run(PlanPriority.USER_WORKFLOW) { release.await() } } }
        runCurrent()
        assertEquals(2, scheduler.count.value)
        release.complete(Unit)
        runCurrent()
        assertEquals(0, scheduler.count.value)
    }

    @Test
    fun whatAPersonAskedForGoesBeforeWhatRunsByItself() = runTest {
        val scheduler = scheduler(FakeResourceBudgets(ResourceBudget(1, 1)))
        val release = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()
        launch { scheduler.run(PlanPriority.USER_WORKFLOW) { release.await() } }
        runCurrent()
        launch { scheduler.run(PlanPriority.BACKGROUND) { order += "background" } }
        launch { scheduler.run(PlanPriority.USER_WORKFLOW) { order += "workflow" } }
        launch { scheduler.run(PlanPriority.INTERACTIVE) { order += "interactive" } }
        runCurrent()
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("interactive", "workflow", "background"), order)
    }

    @Test
    fun backgroundPlansWaitWhileThePhoneCannotAffordThemAndGoWhenItCan() = runTest {
        val budgets = FakeResourceBudgets(BACKGROUND_HELD)
        val scheduler = scheduler(budgets)
        var background = false
        var interactive = false
        launch { scheduler.run(PlanPriority.BACKGROUND) { background = true } }
        launch { scheduler.run(PlanPriority.INTERACTIVE) { interactive = true } }
        runCurrent()
        assertTrue("what a person asked for still runs", interactive)
        assertTrue("scheduled work is put off", !background)
        assertEquals("a plan that is only waiting is not active work", 0, scheduler.count.value)

        budgets.set(FakeResourceBudgets.FULL)
        runCurrent()
        assertTrue(background)
    }

    @Test
    fun cancelAllStopsRunningAndWaitingPlansAndNothingElse() = runTest {
        val scheduler = scheduler(FakeResourceBudgets(ResourceBudget(1, 1)))
        var cancelled = 0
        val running = launch {
            try {
                scheduler.run(PlanPriority.INTERACTIVE) { CompletableDeferred<Unit>().await() }
            } catch (stopped: CancellationException) {
                cancelled++
                throw stopped
            }
        }
        val waiting = launch {
            try {
                scheduler.run(PlanPriority.INTERACTIVE) { error("must not run") }
            } catch (stopped: CancellationException) {
                cancelled++
                throw stopped
            }
        }
        val bystander = launch { CompletableDeferred<Unit>().await() }
        runCurrent()
        assertEquals(1, scheduler.count.value)

        scheduler.cancelAll()
        runCurrent()

        assertEquals(2, cancelled)
        assertEquals(0, scheduler.count.value)
        assertTrue(running.isCancelled && waiting.isCancelled)
        assertTrue("work that was not a plan is left alone", bystander.isActive)
        bystander.cancel()
    }

    @Test
    fun theEngineStaysTheOnlyExecutorAndPlansGoThroughTheScheduler() = runTest {
        val budgets = FakeResourceBudgets(ResourceBudget(4, 1))
        val fx = EngineFixture({ testScheduler.currentTime })
        val engine = ScheduledEngine(fx.engine, scheduler(budgets))
        val plan = MockPlans.parallel("a")
        val result = withContext(PlanPriorityElement(PlanPriority.USER_WORKFLOW)) { engine.run(plan) }
        assertEquals(PlanStatus.SUCCESS, result.status)
        assertEquals(3, fx.probe.maxObserved)
    }

    @Test
    fun theGovernorFollowsThePhoneAndThePersonsLimitsAsTheyChange() = runTest {
        val monitor = FakeResourceMonitor()
        val limits = MutableStateFlow(UserLimits(3, 1))
        val governor = ResourceGovernor(monitor, limits, backgroundScope)
        runCurrent()
        assertEquals(3, governor.budget.value.maxConcurrentAgents)

        monitor.set(ResourceSnapshot(thermal = ThermalLevel.SEVERE))
        runCurrent()
        assertEquals(1, governor.budget.value.maxConcurrentAgents)
        assertTrue(governor.budget.value.unloadModel)

        monitor.set(ResourceSnapshot())
        limits.value = UserLimits(2, 1)
        runCurrent()
        assertEquals(2, governor.budget.value.maxConcurrentAgents)
    }

    @Test
    fun aRunningPlanFollowsTheBudgetForNewNodesOnly() = runTest {
        val agents = MutableStateFlow(3)
        val fx = EngineFixture({ testScheduler.currentTime }, agentBudget = agents)
        val plan = MockPlans.parallel("a", delayMillis = 1_000)
        val run = launch { fx.engine.run(plan) }
        runCurrent()
        assertEquals("three nodes started together", 3, fx.probe.maxObserved)

        agents.value = 1
        advanceTimeBy(1_001)
        runCurrent()
        assertTrue(run.isCompleted)
        assertEquals("the running nodes were left alone: all three finished", 3, fx.probe.intervals.size)
    }

    @Test
    fun aSmallerBudgetAtTheStartLimitsTheNodesThatRunTogether() = runTest {
        val fx = EngineFixture({ testScheduler.currentTime }, agentBudget = MutableStateFlow(1))
        val result = fx.engine.run(MockPlans.parallel("a", delayMillis = 1_000))
        assertEquals(PlanStatus.SUCCESS, result.status)
        assertEquals(1, fx.probe.maxObserved)
        assertEquals(3_000L, testScheduler.currentTime)
    }

    @Test
    fun aBudgetThatRisesWhileNodesWaitLetsThemIn() = runTest {
        val agents = MutableStateFlow(1)
        val fx = EngineFixture({ testScheduler.currentTime }, agentBudget = agents)
        val run = launch { fx.engine.run(MockPlans.parallel("a", delayMillis = 1_000)) }
        runCurrent()
        assertEquals(1, fx.probe.maxObserved)
        agents.value = 3
        runCurrent()
        assertEquals(3, fx.probe.maxObserved)
        advanceTimeBy(1_100)
        runCurrent()
        assertTrue(run.isCompleted)
    }

    @Test
    fun emptyLimitsFlowIsNotNeededForThePolicyItself() = runTest {
        val governor = ResourceGovernor(FakeResourceMonitor(), flowOf(UserLimits()), backgroundScope)
        runCurrent()
        assertEquals(4, governor.budget.value.maxConcurrentAgents)
    }
}
