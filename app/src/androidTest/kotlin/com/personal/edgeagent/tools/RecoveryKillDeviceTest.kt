package com.personal.edgeagent.tools

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.security.JournalStatus
import com.personal.edgeagent.domain.state.StateAccessGrant
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.workflow.BuiltInWorkflows
import com.personal.edgeagent.workflow.DEMO_MARKER_TOOL
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

private const val TAG = "RecoveryKill"
private const val FINISH_TIMEOUT_MILLIS = 90_000L

/**
 * The exit gate of Phase 8: a workflow survives the death of the application process. It is two test methods run by
 * `scripts/acceptance-phase8.ps1` with the process killed between them, so each phase is a separate process:
 *
 * - `start` (or the person tapping Run on the Workflow Manager): begin the Recovery Demo while two of its steps
 *   are still running;
 * - the process dies (the script sends SIGKILL, or the instrumentation ending does it);
 * - `verify`: the new process has already run recovery at start-up; check the outcome of the newest demo run.
 *
 * When run on its own (no `phase` argument) both methods are skipped, so a normal test run is not affected.
 */
class RecoveryKillDeviceTest {
    private val entry = tools()
    private val phase: String? = InstrumentationRegistry.getArguments().getString("phase")
    private val marker = File(targetContext().filesDir, "recovery-run-id.txt")

    private fun tasks(runId: String) = runBlocking { entry.workflowManager().steps(runId) }.associate { it.stepId to it.status }

    private fun counter(runId: String, label: String): Long? = runBlocking {
        val access = entry.sharedStateManager().accessFor(StateAccessGrant(StateScope.Plan(runId), "verify"))
        ((access.read("runs.$label") as AppResult.Success).value?.value as? JsonPrimitive)?.content?.toLong()
    }

    @Test
    fun start() {
        assumeTrue(phase == "start")
        runBlocking {
            if (entry.workflowRepository().find(BuiltInWorkflows.RECOVERY_DEMO_ID) == null) {
                entry.workflowRepository().save(BuiltInWorkflows.recoveryDemo)
            }
        }
        val runId = (runBlocking { entry.workflowManager().start(BuiltInWorkflows.RECOVERY_DEMO_ID) } as AppResult.Success).value
        eventually("the demo to be mid-run", 20_000) {
            val now = tasks(runId)
            now["prepare"] == TaskStatus.SUCCEEDED && now["wait"] == TaskStatus.RUNNING && now["effect"] == TaskStatus.RUNNING
        }
        marker.writeText(runId)
        Log.i(TAG, "STARTED run=$runId process=${entry.processIdentity().id()} steps=${tasks(runId)}")
    }

    @Test
    fun verify() {
        assumeTrue(phase == "verify")
        checkOutcome(newestDemoRunId(), requireCurrentOwner = true)
    }

    /**
     * After the background path: recovery was done by a worker in a process nobody opened a screen for. This test runs
     * in the app process the system has by then, so the owner of the run is not required to be this very process.
     */
    @Test
    fun verifyBackground() {
        assumeTrue(phase == "verify-background")
        checkOutcome(newestDemoRunId(), requireCurrentOwner = false)
    }

    private fun checkOutcome(runId: String, requireCurrentOwner: Boolean) {
        val before = entry.processIdentity().id()
        eventually("the recovered run to finish", FINISH_TIMEOUT_MILLIS) {
            runBlocking { entry.workflowRunStore().find(runId) }?.status?.isFinished == true
        }
        val run = runBlocking { entry.workflowRunStore().find(runId) }!!
        val steps = tasks(runId)
        Log.i(TAG, "VERIFIED run=$runId status=${run.status} owner=${run.ownerProcess} now=$before steps=$steps")

        if (requireCurrentOwner) assertEquals("the new process owns the run", before, run.ownerProcess)
        assertTrue("the run was taken over by a process other than the one that was killed", run.ownerProcess.isNotEmpty())
        assertEquals(WorkflowRunStatus.NEEDS_REVIEW, run.status)
        assertEquals(TaskStatus.SUCCEEDED, steps["prepare"])
        assertEquals(TaskStatus.SUCCEEDED, steps["wait"])
        assertEquals(TaskStatus.NEEDS_REVIEW, steps["effect"])
        assertEquals(TaskStatus.SKIPPED, steps["finish"])

        assertEquals("the finished step was not run again", 1L, counter(runId, "prepare"))
        assertEquals("the safe step was run again", 2L, counter(runId, "wait"))
        assertEquals("the step with the recorded action was not run again", 1L, counter(runId, "effect"))

        val audit = runBlocking { entry.auditHistory().observeRecent(500).first() }
        val markers = audit.filter { it.toolName == DEMO_MARKER_TOOL && it.taskId == "$runId:effect" }
        assertEquals("the marker action was executed exactly once", 1, markers.count { it.outcome == AuditOutcome.EXECUTED })
        assertFalse("no second attempt was even tried", markers.any { it.outcome == AuditOutcome.DUPLICATE_CALL })
        val journal = runBlocking { entry.toolJournal().callsOf("$runId:effect") }
        assertEquals(listOf(JournalStatus.COMPLETED), journal.map { it.status })

        assertTrue(runBlocking { entry.workflowManager().reviews() }.any { it.taskId == "$runId:effect" })
        assertNotNull(run.message)
        marker.delete()
    }

    /** The run `start` made, or, when the person started it on the screen, the newest Recovery Demo run. */
    private fun newestDemoRunId(): String {
        val newest = runBlocking { entry.workflowRunStore().observe(10).first() }
            .filter { it.workflowId == BuiltInWorkflows.RECOVERY_DEMO_ID }.maxByOrNull { it.startedAtMillis }
        return checkNotNull(newest) { "No Recovery Demo run found" }.runId
    }
}
