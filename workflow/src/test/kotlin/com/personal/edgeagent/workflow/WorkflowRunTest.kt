package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.agent.StepCondition
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowStep
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun TestScope.fixture() = WorkflowFixture(this, { testScheduler.currentTime })

private fun demo(id: String, after: Set<String> = emptySet(), delay: Long = 0, effect: Boolean = false) =
    WorkflowStep(id, DEMO_STEP_AGENT_ID, after, demoParams(id, delay, effect))

private fun flow(vararg steps: WorkflowStep, id: String = "wf") = WorkflowDefinition(id, "Flow $id", "test", 1,
    steps.toList())

private suspend fun WorkflowFixture.run(definition: WorkflowDefinition): String {
    service.save(definition)
    return (service.start(definition.id) as AppResult.Success).value
}

private suspend fun WorkflowFixture.statusOf(runId: String) = stores.runs.find(runId)?.status

private suspend fun WorkflowFixture.steps(runId: String) = service.steps(runId).associate { it.stepId to it.status }

class WorkflowRunTest {
    @Test
    fun aWorkflowRunsToTheEndOnTheEngineAndTheRunIsRecorded() = runTest {
        val fx = fixture()
        val runId = fx.run(flow(demo("a"), demo("b", setOf("a")), demo("c", setOf("b"))))
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.SUCCEEDED, fx.statusOf(runId))
        assertEquals(mapOf("a" to TaskStatus.SUCCEEDED, "b" to TaskStatus.SUCCEEDED, "c" to TaskStatus.SUCCEEDED),
            fx.steps(runId))
        val run = fx.stores.runs.find(runId)!!
        assertNotNull(run.finishedAtMillis)
        assertEquals("the run keeps its own copy of the workflow", "wf", run.definition.id)
    }

    @Test
    fun aStepWhoseConditionIsFalseIsSkippedWithEverythingThatWaitsForIt() = runTest {
        val fx = fixture()
        val never = StepCondition.OutputEquals("a", "label", "something else")
        val runId = fx.run(
            flow(
                demo("a"),
                WorkflowStep("b", DEMO_STEP_AGENT_ID, setOf("a"), demoParams("b"), condition = never),
                demo("c", setOf("b")),
                demo("d", setOf("a")),
            ),
        )
        advanceUntilIdle()
        val steps = fx.steps(runId)
        assertEquals(TaskStatus.SKIPPED, steps["b"])
        assertEquals(TaskStatus.SKIPPED, steps["c"])
        assertEquals(TaskStatus.SUCCEEDED, steps["d"])
        assertEquals(WorkflowRunStatus.PARTIAL, fx.statusOf(runId))
    }

    @Test
    fun aStepWhoseConditionIsTrueRuns() = runTest {
        val fx = fixture()
        val yes = StepCondition.OutputEquals("a", "label", "a")
        val runId = fx.run(flow(demo("a"), WorkflowStep("b", DEMO_STEP_AGENT_ID, setOf("a"), demoParams("b"),
            condition = yes)))
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.SUCCEEDED, fx.statusOf(runId))
    }

    @Test
    fun stepsThatDoNotWaitForEachOtherRunAtTheSameTime() = runTest {
        val fx = fixture()
        val runId = fx.run(flow(demo("x", delay = 10_000), demo("y", delay = 10_000), demo("z", setOf("x", "y"))))
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.SUCCEEDED, fx.statusOf(runId))
        assertTrue("two 10 s steps side by side take about 10 s, not 20: ${testScheduler.currentTime}",
            testScheduler.currentTime < 12_000)
    }

    @Test
    fun cancellingARunStopsItsRunningStepsAndClosesTheWaitingOnes() = runTest {
        val fx = fixture()
        val runId = fx.run(flow(demo("slow", delay = 50_000), demo("after", setOf("slow"))))
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(WorkflowRunStatus.RUNNING, fx.statusOf(runId))
        fx.service.cancel(runId)
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.CANCELLED, fx.statusOf(runId))
        assertEquals(mapOf("slow" to TaskStatus.CANCELLED, "after" to TaskStatus.CANCELLED), fx.steps(runId))
    }

    @Test
    fun anApprovalCheckpointBlocksTheStepUntilThePersonApproves() = runTest {
        val fx = fixture()
        val runId = fx.run(flow(demo("a"), WorkflowStep("send", DEMO_STEP_AGENT_ID, setOf("a"), demoParams("send", 0,
            true), approvalCheckpoint = true)))
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals("nothing has been sent while the person has not decided", 0, fx.toolCalls.size)
        assertEquals(WorkflowRunStatus.RUNNING, fx.statusOf(runId))
        assertEquals(TaskStatus.PENDING, fx.steps(runId)["send"])
        fx.approvals.set("req-1", ApprovalStatus.APPROVED)
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.SUCCEEDED, fx.statusOf(runId))
        assertEquals(1, fx.toolCalls.size)
    }

    @Test
    fun decliningACheckpointEndsTheRunWithoutRunningTheStep() = runTest {
        val fx = fixture()
        val runId = fx.run(flow(demo("a"), WorkflowStep("send", DEMO_STEP_AGENT_ID, setOf("a"), demoParams("send", 0,
            true), approvalCheckpoint = true)))
        advanceTimeBy(5_000)
        runCurrent()
        fx.approvals.set("req-1", ApprovalStatus.DENIED)
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.PARTIAL, fx.statusOf(runId))
        assertEquals(TaskStatus.SKIPPED, fx.steps(runId)["send"])
        assertEquals(TaskStatus.FAILED, fx.steps(runId)["send.approval"])
        assertEquals("the guarded step never ran", 0, fx.toolCalls.size)
    }

    @Test
    fun aCheckpointThatRunsOutOfTimeAlsoStopsTheStep() = runTest {
        val fx = fixture()
        val runId = fx.run(flow(WorkflowStep("send", DEMO_STEP_AGENT_ID, params = demoParams("send", 0, true),
            approvalCheckpoint = true)))
        runCurrent()
        fx.approvals.set("req-1", ApprovalStatus.EXPIRED)
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.FAILED, fx.statusOf(runId))
        assertEquals(0, fx.toolCalls.size)
    }

    @Test
    fun everyToolCallAStepMakesIsKeyedByItsTaskSoRecoveryCanFindIt() = runTest {
        val fx = fixture()
        val runId = fx.run(flow(demo("e", effect = true)))
        advanceUntilIdle()
        assertEquals("$runId:e|marker-e", fx.toolCalls.single().idempotencyKey)
        assertEquals(listOf(DEMO_MARKER_TOOL), fx.stores.journal.callsOf("$runId:e").map { it.toolName })
    }
}

class WorkflowServiceTest {
    @Test
    fun savingChecksTheWorkflowAsHardAsRunningItWould() = runTest {
        val fx = fixture()
        val unknownAgent = flow(WorkflowStep("a", "no.such.agent"))
        val saved = fx.service.save(unknownAgent)
        assertTrue(saved is AppResult.Failure)
        assertTrue((saved as AppResult.Failure).error.message.contains("unknown agent"))
        assertTrue(fx.service.save(flow(demo("a"), demo("b", setOf("zzz")))) is AppResult.Failure)
        assertEquals(null, fx.stores.repository.find("wf"))
    }

    @Test
    fun aChangedWorkflowGetsTheNextVersionAndAnUnchangedOneKeepsItsVersion() = runTest {
        val fx = fixture()
        val first = fx.service.save(flow(demo("a"))).getOrNull()!!
        assertEquals(1, first.version)
        assertEquals(1, fx.service.save(first).getOrNull()!!.version)
        assertEquals(2, fx.service.save(first.copy(name = "Renamed")).getOrNull()!!.version)
    }

    @Test
    fun aRunKeepsTheVersionItStartedWithEvenIfTheWorkflowIsEditedAfterwards() = runTest {
        val fx = fixture()
        val runId = fx.run(flow(demo("a", delay = 10_000)))
        runCurrent()
        fx.service.save(flow(demo("a"), demo("b", setOf("a"))).copy(name = "Edited"))
        advanceUntilIdle()
        val run = fx.stores.runs.find(runId)!!
        assertEquals(1, run.definition.steps.size)
        assertEquals(WorkflowRunStatus.SUCCEEDED, run.status)
    }

    @Test
    fun builtInWorkflowsCannotBeChangedOrDeletedButCanBeRunAndCopied() = runTest {
        val fx = fixture()
        fx.stores.repository.save(BuiltInWorkflows.recoveryDemo)
        assertTrue(fx.service.save(BuiltInWorkflows.recoveryDemo.copy(name = "Mine")) is AppResult.Failure)
        fx.service.delete(BuiltInWorkflows.RECOVERY_DEMO_ID)
        assertNotNull(fx.stores.repository.find(BuiltInWorkflows.RECOVERY_DEMO_ID))
        val copy = BuiltInWorkflows.recoveryDemo.copy(id = "copy", name = "My copy")
        assertTrue(fx.service.save(copy) is AppResult.Success)
        assertEquals(false, fx.stores.repository.find("copy")!!.builtIn)
        val runId = (fx.service.start(BuiltInWorkflows.RECOVERY_DEMO_ID) as AppResult.Success).value
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.SUCCEEDED, fx.statusOf(runId))
    }

    @Test
    fun startingAWorkflowThatIsGoneSaysSo() = runTest {
        val fx = fixture()
        val result = fx.service.start("nothing")
        assertTrue(result is AppResult.Failure)
    }

    @Test
    fun theWorkflowAgentFindsAWorkflowByNameOrId() = runTest {
        val fx = fixture()
        fx.service.save(flow(demo("a"), id = "one"))
        val plans = WorkflowPlans(fx.stores.repository)
        assertTrue(plans.planFor("Flow one", "p") is AppResult.Success)
        assertTrue(plans.planFor("FLOW ONE", "p") is AppResult.Success)
        assertTrue(plans.planFor("one", "p") is AppResult.Success)
        assertTrue(plans.planFor("two", "p") is AppResult.Failure)
    }
}
