package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.recovery.RecoveryAction
import com.personal.edgeagent.domain.recovery.RecoveryReport
import com.personal.edgeagent.domain.recovery.TaskRecoveryInput
import com.personal.edgeagent.domain.security.JournalCall
import com.personal.edgeagent.domain.security.JournalStatus
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val safe = ToolEffects { it == "read.thing" }

private fun calls(vararg pairs: Pair<String, JournalStatus>) =
    TaskRecoveryInput("t", pairs.map { JournalCall(it.first, it.second) })

class RecoveryClassifierTest {
    private fun decide(input: TaskRecoveryInput) = RecoveryClassifier.classify(input, safe)

    @Test
    fun theWholeDecisionTable() {
        assertEquals("no calls", RecoveryAction.RERUN, decide(calls()))
        assertEquals("safe call finished", RecoveryAction.RERUN, decide(calls("read.thing" to JournalStatus.COMPLETED)))
        assertEquals("safe call cut off", RecoveryAction.RERUN, decide(calls("read.thing" to JournalStatus.STARTED)))
        assertEquals("safe call failed", RecoveryAction.RERUN, decide(calls("read.thing" to JournalStatus.FAILED)))
        assertEquals("unsafe call cut off", RecoveryAction.NEEDS_REVIEW,
            decide(calls("send.it" to JournalStatus.STARTED)))
        assertEquals("unsafe call finished", RecoveryAction.NEEDS_REVIEW,
            decide(calls("send.it" to JournalStatus.COMPLETED)))
        assertEquals("unsafe call failed", RecoveryAction.NEEDS_REVIEW,
            decide(calls("send.it" to JournalStatus.FAILED)))
        val mixed = calls("read.thing" to JournalStatus.COMPLETED, "send.it" to JournalStatus.STARTED)
        assertEquals("one unsafe call among safe ones", RecoveryAction.NEEDS_REVIEW, decide(mixed))
        assertEquals("a tool nobody knows counts as unsafe", RecoveryAction.NEEDS_REVIEW,
            decide(calls("mystery" to JournalStatus.STARTED)))
    }
}

/** The app that "died": its own clock, never advanced again, writing into the stores the next start will find. */
private class DeadProcess(val stores: Stores, name: String = "process-1") {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(StandardTestDispatcher(scheduler) + Job())
    val fixture = WorkflowFixture(scope, { scheduler.currentTime }, stores, name)

    /** Lets the old process run for [millis] of its own time and then simply stops, writing nothing more. */
    fun runFor(millis: Long) {
        scheduler.advanceTimeBy(millis)
        scheduler.runCurrent()
    }
}

private fun TestScope.restarted(stores: Stores, name: String = "process-2") =
    WorkflowFixture(this, { testScheduler.currentTime }, stores, name)

private suspend fun Stores.counter(runId: String, label: String): Long? =
    ((shared.read(StateScope.Plan(runId),
        "runs.$label") as AppResult.Success).value?.value as? JsonPrimitive)?.content?.toLong()

private suspend fun Stores.status(taskId: String) = tasks.find(taskId).getOrNull()?.status

class WorkflowRecoveryTest {
    private suspend fun startDemo(dead: DeadProcess): String {
        dead.fixture.service.save(BuiltInWorkflows.recoveryDemo.copy(builtIn = false))
        return (dead.fixture.service.start(BuiltInWorkflows.RECOVERY_DEMO_ID) as AppResult.Success).value
    }

    @Test
    fun aWorkflowThatWasStoppedMidRunIsResumedWithoutRepeatingAnythingThatMustNotRepeat() = runTest {
        val stores = Stores()
        val dead = DeadProcess(stores)
        val runId = startDemo(dead)
        dead.runFor(5_000)
        assertEquals("the first step finished", TaskStatus.SUCCEEDED, stores.status("$runId:prepare"))
        assertEquals(TaskStatus.RUNNING, stores.status("$runId:wait"))
        assertEquals(TaskStatus.RUNNING, stores.status("$runId:effect"))
        assertEquals(1, dead.fixture.toolCalls.size)

        val next = restarted(stores)
        val report = next.recovery.recover()
        assertEquals(RecoveryReport(tasksFound = 2, resumedRuns = 1, tasksRerun = 1, tasksNeedingReview = 1,
            tasksAbandoned = 0), report)
        advanceUntilIdle()

        assertEquals("the step that finished before the stop was not run again", 1L, stores.counter(runId, "prepare"))
        assertEquals("the safe step ran again", 2L, stores.counter(runId, "wait"))
        assertEquals("the step with the recorded action was not run again", 1L, stores.counter(runId, "effect"))
        assertEquals("no second marker action happened", 0, next.toolCalls.size)
        assertEquals(TaskStatus.SUCCEEDED, stores.status("$runId:wait"))
        assertEquals(TaskStatus.NEEDS_REVIEW, stores.status("$runId:effect"))
        assertEquals("the step after both could not run", TaskStatus.SKIPPED, stores.status("$runId:finish"))
        val run = stores.runs.find(runId)!!
        assertEquals(WorkflowRunStatus.NEEDS_REVIEW, run.status)
        assertEquals("process-2", run.ownerProcess)
        assertTrue(run.message.orEmpty().contains("effect"))
    }

    @Test
    fun aRunStoppedAgainWhileItWasBeingRecoveredIsRecoveredAgainAndNeverRepeatsTheAction() = runTest {
        val stores = Stores()
        val first = DeadProcess(stores)
        val runId = startDemo(first)
        first.runFor(5_000)

        val second = DeadProcess(stores, "process-2")
        second.fixture.recovery.recover()
        second.runFor(5_000)
        assertEquals("the second process owns the run now", "process-2", stores.runs.find(runId)!!.ownerProcess)
        assertEquals("and the safe step is running again", TaskStatus.RUNNING, stores.status("$runId:wait"))

        val third = restarted(stores, "process-3")
        val report = third.recovery.recover()
        advanceUntilIdle()

        assertEquals("only the safe step was waiting to be run again", 1, report.tasksRerun)
        assertEquals(1L, stores.counter(runId, "prepare"))
        assertEquals("the safe step ran once for each start", 3L, stores.counter(runId, "wait"))
        assertEquals("the action's step was never run again", 1L, stores.counter(runId, "effect"))
        assertEquals(0, second.fixture.toolCalls.size + third.toolCalls.size)
        assertEquals(WorkflowRunStatus.NEEDS_REVIEW, stores.runs.find(runId)!!.status)
        assertEquals(TaskStatus.NEEDS_REVIEW, stores.status("$runId:effect"))
    }

    @Test
    fun aRunThatWasBetweenStepsWhenTheAppStoppedCarriesOnFromTheNextStep() = runTest {
        val stores = Stores()
        val dead = DeadProcess(stores)
        dead.fixture.service.save(
            com.personal.edgeagent.domain.workflow.WorkflowDefinition(
                "w", "Chain", "", 1,
                listOf(
                    com.personal.edgeagent.domain.workflow.WorkflowStep("a", DEMO_STEP_AGENT_ID,
                        params = demoParams("a", 100)),
                    com.personal.edgeagent.domain.workflow.WorkflowStep("b", DEMO_STEP_AGENT_ID, setOf("a"),
                        demoParams("b", 100)),
                ),
            ),
        )
        val runId = (dead.fixture.service.start("w") as AppResult.Success).value
        dead.runFor(150)
        assertEquals(TaskStatus.SUCCEEDED, stores.status("$runId:a"))
        assertEquals(TaskStatus.RUNNING, stores.status("$runId:b"))

        val report = restarted(stores).recovery.recover()
        advanceUntilIdle()
        assertEquals(1, report.tasksRerun)
        assertEquals(1L, stores.counter(runId, "a"))
        assertEquals(2L, stores.counter(runId, "b"))
        assertEquals(WorkflowRunStatus.SUCCEEDED, stores.runs.find(runId)!!.status)
    }

    @Test
    fun aFinishedStepWhoseStoredOutputIsGoneStopsTheRunInsteadOfGuessing() = runTest {
        val stores = Stores()
        val dead = DeadProcess(stores)
        val runId = startDemo(dead)
        dead.runFor(5_000)
        stores.artifacts.clear()
        restarted(stores).recovery.recover()
        advanceUntilIdle()
        val run = stores.runs.find(runId)!!
        assertEquals(WorkflowRunStatus.FAILED, run.status)
        assertTrue(run.message.orEmpty().contains("output"))
    }

    @Test
    fun aRunThatIsStillOwnedByThisProcessIsLeftAlone() = runTest {
        val stores = Stores()
        val live = restarted(stores)
        live.service.save(BuiltInWorkflows.recoveryDemo.copy(builtIn = false))
        val runId = (live.service.start(BuiltInWorkflows.RECOVERY_DEMO_ID) as AppResult.Success).value
        testScheduler.runCurrent()
        val report = live.recovery.recover()
        assertEquals(RecoveryReport.NONE, report)
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.SUCCEEDED, stores.runs.find(runId)!!.status)
    }

    @Test
    fun recoveringTwiceDoesNotStartTheRunTwice() = runTest {
        val stores = Stores()
        val dead = DeadProcess(stores)
        val runId = startDemo(dead)
        dead.runFor(5_000)
        val next = restarted(stores)
        next.recovery.recover()
        val second = next.recovery.recover()
        advanceUntilIdle()
        assertEquals("the second pass found nothing to do", 0, second.resumedRuns)
        assertEquals(2L, stores.counter(runId, "wait"))
    }
}

class OrphanRecoveryTest {
    private suspend fun seed(stores: Stores, id: String, status: TaskStatus, plan: String = "plan-x") {
        stores.tasks.upsert(AgentTask(id, plan, null, "agent", "goal", status, 1L, 1L, ownerProcess = "process-1"))
    }

    @Test
    fun aRequestThatWasRunningWithoutAStoredWorkflowIsClosedNotRunAgain() = runTest {
        val stores = Stores()
        seed(stores, "plan-x:read", TaskStatus.RUNNING)
        seed(stores, "plan-x:send", TaskStatus.RUNNING)
        seed(stores, "plan-x:later", TaskStatus.PENDING)
        seed(stores, "plan-x:done", TaskStatus.SUCCEEDED)
        stores.journal.leaveStarted("plan-x:send", "k1", "notifications.reply")
        stores.journal.leaveStarted("plan-x:read", "k2", "read.thing")

        val report = restarted(stores).recovery.recover()

        assertEquals(RecoveryReport(tasksFound = 2, resumedRuns = 0, tasksRerun = 0, tasksNeedingReview = 1,
            tasksAbandoned = 1), report)
        assertEquals("a safe read is closed, not run again", TaskStatus.FAILED, stores.status("plan-x:read"))
        assertEquals("a cut-off send is the person's to decide", TaskStatus.NEEDS_REVIEW, stores.status("plan-x:send"))
        assertEquals("work that never started is cancelled", TaskStatus.CANCELLED, stores.status("plan-x:later"))
        assertEquals("history is untouched", TaskStatus.SUCCEEDED, stores.status("plan-x:done"))
    }

    @Test
    fun theTasksWaitingForReviewAreListedAndDismissingOneClosesItForGood() = runTest {
        val stores = Stores()
        seed(stores, "plan-x:send", TaskStatus.RUNNING)
        stores.journal.leaveStarted("plan-x:send", "k1", "notifications.reply")
        val next = restarted(stores)
        next.recovery.recover()
        val reviews = next.service.reviews()
        assertEquals(listOf("plan-x:send"), reviews.map { it.taskId })
        next.service.dismissReview("plan-x:send")
        assertEquals(TaskStatus.CANCELLED, stores.status("plan-x:send"))
        assertTrue(next.service.reviews().isEmpty())
        next.service.dismissReview("plan-x:unknown")
    }

    @Test
    fun dismissingARunThatNeededReviewClosesTheRunAndItsTasks() = runTest {
        val stores = Stores()
        val dead = DeadProcess(stores)
        dead.fixture.service.save(BuiltInWorkflows.recoveryDemo.copy(builtIn = false))
        val runId = (dead.fixture.service.start(BuiltInWorkflows.RECOVERY_DEMO_ID) as AppResult.Success).value
        dead.runFor(5_000)
        val next = restarted(stores)
        next.recovery.recover()
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.NEEDS_REVIEW, stores.runs.find(runId)!!.status)
        assertEquals(listOf("$runId:effect"), next.service.reviews().map { it.taskId })
        next.service.dismiss(runId)
        assertEquals(WorkflowRunStatus.CANCELLED, stores.runs.find(runId)!!.status)
        assertEquals(TaskStatus.CANCELLED, stores.status("$runId:effect"))
        assertNotNull(stores.runs.find(runId)!!.finishedAtMillis)
        assertNull("nothing is left to review", next.service.reviews().firstOrNull())
    }

    @Test
    fun closingTheLastWaitingStepOfARunClosesTheRunToo() = runTest {
        val stores = Stores()
        val dead = DeadProcess(stores)
        dead.fixture.service.save(BuiltInWorkflows.recoveryDemo.copy(builtIn = false))
        val runId = (dead.fixture.service.start(BuiltInWorkflows.RECOVERY_DEMO_ID) as AppResult.Success).value
        dead.runFor(5_000)
        val next = restarted(stores)
        next.recovery.recover()
        advanceUntilIdle()
        assertEquals(WorkflowRunStatus.NEEDS_REVIEW, stores.runs.find(runId)!!.status)

        next.service.dismissReview("$runId:effect")

        assertEquals(TaskStatus.CANCELLED, stores.status("$runId:effect"))
        assertEquals("no step waits, so the run is not labelled as waiting", WorkflowRunStatus.CANCELLED,
            stores.runs.find(runId)!!.status)
    }
}
