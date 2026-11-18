package com.personal.edgeagent.tools

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowStep
import com.personal.edgeagent.workflow.DEMO_STEP_AGENT_ID
import com.personal.edgeagent.workflow.demoParams
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

private const val TAG = "StopAction"
private const val LONG_STEP_MILLIS = 150_000L
private const val STOP_TIMEOUT_MILLIS = 120_000L

/**
 * A long workflow that stays running until somebody taps Stop in the notification. It is run by
 * `scripts/acceptance-phase9.ps1` while the script presses the real button, and checks what that did. With no `phase`
 * argument it is skipped.
 */
class StopActionDeviceTest {
    private val entry = tools()
    private val phase: String? = InstrumentationRegistry.getArguments().getString("phase")

    @Test
    fun holdUntilStopped() {
        assumeTrue(phase == "hold")
        val step = WorkflowStep("long", DEMO_STEP_AGENT_ID, emptySet(), demoParams("long", LONG_STEP_MILLIS, false))
        val definition = WorkflowDefinition("long-demo", "Long demo", "runs until stopped", 1, listOf(step))
        runBlocking { entry.workflowManager().save(definition) }
        val runId = (runBlocking { entry.workflowManager().start(definition.id) } as AppResult.Success).value
        Log.i(TAG, "STARTED run=$runId")

        eventually("the run to be stopped from the notification", STOP_TIMEOUT_MILLIS) {
            runBlocking { entry.workflowRunStore().find(runId) }?.status?.isFinished == true
        }
        val run = runBlocking { entry.workflowRunStore().find(runId) }!!
        val steps = runBlocking { entry.workflowManager().steps(runId) }.associate { it.stepId to it.status }
        Log.i(TAG, "STOPPED status=${run.status} steps=$steps active=${entry.agentScheduler().count.value}")

        assertEquals(WorkflowRunStatus.CANCELLED, run.status)
        assertEquals(TaskStatus.CANCELLED, steps["long"])
        eventually("no plan left running", 10_000) { entry.agentScheduler().count.value == 0 }
        runBlocking { entry.workflowManager().delete(definition.id) }
    }
}
