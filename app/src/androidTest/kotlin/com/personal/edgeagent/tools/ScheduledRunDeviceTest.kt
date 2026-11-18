package com.personal.edgeagent.tools

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.personal.edgeagent.background.workflowWorkName
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowStep
import com.personal.edgeagent.workflow.DEMO_STEP_AGENT_ID
import com.personal.edgeagent.workflow.demoParams
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

private const val TAG = "ScheduledRun"
private const val SCHEDULED_ID = "scheduled-demo"
private const val FINISH_TIMEOUT_MILLIS = 120_000L

/**
 * Scheduled work with nobody at the screen. Two methods run by `scripts/acceptance-phase9.ps1`:
 * `schedule` stores a workflow and asks the system to run it in 40 seconds; the script then lets the app register the
 * job, kills the process the way the system does, and waits for the scheduler to start the app on its own;
 * `verify` then checks the workflow ran to the end.
 * With no `phase` argument both are skipped, so a normal test run is not affected.
 */
class ScheduledRunDeviceTest {
    private val entry = tools()
    private val phase: String? = InstrumentationRegistry.getArguments().getString("phase")

    @Test
    fun schedule() {
        assumeTrue(phase == "schedule")
        val steps = listOf("one", "two", "three").map { WorkflowStep(it, DEMO_STEP_AGENT_ID, emptySet(), demoParams(it, 3_000, false)) }
        val definition = WorkflowDefinition(SCHEDULED_ID, "Scheduled demo", "runs by itself", 1, steps)
        val saved = runBlocking { entry.workflowManager().save(definition) }
        assertTrue(saved is AppResult.Success)
        entry.backgroundScheduling().scheduleWorkflow(SCHEDULED_ID, delayMillis = 40_000)
        // The request is stored asynchronously; ending the test now could lose it.
        val work = WorkManager.getInstance(targetContext())
        eventually("the request to be stored") {
            work.getWorkInfosForUniqueWork(workflowWorkName(SCHEDULED_ID)).get().any { it.state == WorkInfo.State.ENQUEUED }
        }
        Log.i(TAG, "SCHEDULED in process ${entry.processIdentity().id()}")
    }

    @Test
    fun verify() {
        assumeTrue(phase == "verify")
        val store = entry.workflowRunStore()
        eventually("the scheduled run to appear and finish", FINISH_TIMEOUT_MILLIS) {
            runBlocking { store.observe(20).first() }.any { it.workflowId == SCHEDULED_ID && it.status.isFinished }
        }
        val run = runBlocking { store.observe(20).first() }.first { it.workflowId == SCHEDULED_ID }
        Log.i(TAG, "VERIFIED status=${run.status} owner=${run.ownerProcess} now=${entry.processIdentity().id()}")
        assertEquals(WorkflowRunStatus.SUCCEEDED, run.status)
        val steps = runBlocking { entry.workflowManager().steps(run.runId) }
        assertEquals(3, steps.size)
        assertTrue(steps.all { it.status.name == "SUCCEEDED" })
    }
}
