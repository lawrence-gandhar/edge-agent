package com.personal.edgeagent.tools

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.memory.ConversationTurn
import com.personal.edgeagent.domain.memory.MemoryIntent
import com.personal.edgeagent.domain.memory.MemoryTier
import com.personal.edgeagent.domain.memory.RetentionSettings
import com.personal.edgeagent.domain.recovery.RecoveryReport
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowStep
import com.personal.edgeagent.workflow.BuiltInWorkflows
import com.personal.edgeagent.workflow.DEMO_MARKER_TOOL
import com.personal.edgeagent.workflow.DEMO_STEP_AGENT_ID
import com.personal.edgeagent.workflow.demoParams
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

private const val RUN_TIMEOUT_MILLIS = 60_000L
private const val APPROVAL_WAIT_MILLIS = 30_000L
private const val RECENT_LIMIT = 1000

private fun demoStep(id: String, after: Set<String> = emptySet(), delay: Long = 0, effect: Boolean = false) =
    WorkflowStep(id, DEMO_STEP_AGENT_ID, after, demoParams(id, delay, effect))

/**
 * Phase 8 on the real Hilt graph: real Room (with the Keystore key), real engine, real security pipeline. Killing the
 * process is not possible from inside a test, so that is [RecoveryKillDeviceTest] driven by a script.
 */
class WorkflowsDeviceTest {
    private val entry = tools()
    private val manager = entry.workflowManager()
    private val runs = entry.workflowRunStore()
    private val created = mutableListOf<String>()

    private fun newId() = "wf-" + UUID.randomUUID().toString().take(8)

    private fun save(vararg steps: WorkflowStep, name: String = "Device test ${newId()}"): WorkflowDefinition {
        val definition = WorkflowDefinition(newId(), name, "device test", 1, steps.toList())
        created += definition.id
        return (runBlocking { manager.save(definition) } as AppResult.Success).value
    }

    private fun start(id: String): String = (runBlocking { manager.start(id) } as AppResult.Success).value

    private fun awaitRun(runId: String, timeout: Long = RUN_TIMEOUT_MILLIS): WorkflowRun {
        eventually("run $runId to finish", timeout) { runBlocking { runs.find(runId) }?.status?.isFinished == true }
        return runBlocking { runs.find(runId) }!!
    }

    private fun stepStatuses(runId: String) = runBlocking { manager.steps(runId) }.associate { it.stepId to it.status }

    private fun markerCalls() = runBlocking { entry.auditHistory().observeRecent(500).first() }
        .filter { it.toolName == DEMO_MARKER_TOOL && it.outcome == AuditOutcome.EXECUTED }

    @Before
    fun seedBuiltIns() = runBlocking {
        BuiltInWorkflows.all.forEach { if (entry.workflowRepository().find(it.id) == null) entry.workflowRepository().save(it) }
    }

    @After
    fun cleanUp() = runBlocking {
        created.forEach { manager.delete(it) }
        entry.memoryManager().deleteTier(MemoryTier.LONG_TERM)
    }

    @Test
    fun aWorkflowCanBeCreatedEditedAndDeletedAndBadOnesAreRefused() {
        val first = save(demoStep("a"))
        assertEquals(1, first.version)
        val edited = (runBlocking { manager.save(first.copy(name = "Edited ${first.id}")) } as AppResult.Success).value
        assertEquals(2, edited.version)
        assertTrue(runBlocking { manager.workflows.first() }.any { it.id == first.id && it.version == 2 })

        val unknownAgent = WorkflowDefinition(newId(), "Bad", "", 1, listOf(WorkflowStep("a", "no.such.agent")))
        val refused = runBlocking { manager.save(unknownAgent) }
        assertTrue((refused as AppResult.Failure).error.message.contains("unknown agent"))

        runBlocking { manager.delete(first.id) }
        assertFalse(runBlocking { manager.workflows.first() }.any { it.id == first.id })
        runBlocking { manager.delete(BuiltInWorkflows.MORNING_ID) }
        assertNotNull("a built-in workflow cannot be deleted", runBlocking { entry.workflowRepository().find(BuiltInWorkflows.MORNING_ID) })
    }

    @Test
    fun theMorningAssistantRunsItsDeviceStepForReal() {
        val runId = start(BuiltInWorkflows.MORNING_ID)
        val run = awaitRun(runId)
        val statuses = stepStatuses(runId)
        assertEquals(TaskStatus.SUCCEEDED, statuses["status"])
        assertTrue("the notification step ran too, whatever its outcome: $statuses", statuses.containsKey("notifications"))
        assertTrue(run.status == WorkflowRunStatus.SUCCEEDED || run.status == WorkflowRunStatus.PARTIAL)
        val audit = runBlocking { entry.auditHistory().observeRecent(300).first() }
        assertTrue(audit.any { it.toolName == "device.status" && it.agentId == "device" && it.outcome == AuditOutcome.EXECUTED })
    }

    @Test
    fun theRecoveryDemoRunsToTheEndAndItsMarkerActionHappensExactlyOnce() {
        val before = markerCalls().size
        val runId = start(BuiltInWorkflows.RECOVERY_DEMO_ID)
        val run = awaitRun(runId)
        assertEquals(WorkflowRunStatus.SUCCEEDED, run.status)
        assertEquals(setOf(TaskStatus.SUCCEEDED), stepStatuses(runId).values.toSet())
        assertEquals(before + 1, markerCalls().size)
    }

    @Test
    fun aCheckpointWaitsInTheApprovalCentreAndTheStepRunsOnlyAfterApproval() {
        val definition = save(demoStep("a"), WorkflowStep("go", DEMO_STEP_AGENT_ID, setOf("a"), demoParams("go", 0, true), approvalCheckpoint = true))
        val before = markerCalls().size
        val runId = start(definition.id)
        val request = waitForCheckpoint(runId)
        assertEquals(WorkflowRunStatus.RUNNING, runBlocking { runs.find(runId) }!!.status)
        assertEquals("nothing happened while the person had not decided", before, markerCalls().size)
        assertEquals(TaskStatus.PENDING, stepStatuses(runId)["go"])
        val resolved = runBlocking { entry.approvalResolver().resolve(request.id, request.nonce, ApprovalDecision.APPROVE) }
        assertTrue(resolved is AppResult.Success)
        assertEquals(WorkflowRunStatus.SUCCEEDED, awaitRun(runId).status)
        assertEquals(before + 1, markerCalls().size)
    }

    @Test
    fun decliningACheckpointSkipsTheStepAndNothingHappens() {
        val definition = save(demoStep("a"), WorkflowStep("go", DEMO_STEP_AGENT_ID, setOf("a"), demoParams("go", 0, true), approvalCheckpoint = true))
        val before = markerCalls().size
        val runId = start(definition.id)
        val request = waitForCheckpoint(runId)
        runBlocking { entry.approvalResolver().resolve(request.id, request.nonce, ApprovalDecision.DENY) }
        assertEquals(WorkflowRunStatus.PARTIAL, awaitRun(runId).status)
        assertEquals(TaskStatus.SKIPPED, stepStatuses(runId)["go"])
        assertEquals(before, markerCalls().size)
    }

    @Test
    fun cancellingARunStopsItAndClosesItsSteps() {
        val definition = save(demoStep("slow", delay = 40_000), demoStep("after", setOf("slow")))
        val runId = start(definition.id)
        eventually("the slow step to start", 10_000) { stepStatuses(runId)["slow"] == TaskStatus.RUNNING }
        runBlocking { manager.cancel(runId) }
        assertEquals(WorkflowRunStatus.CANCELLED, awaitRun(runId, 15_000).status)
        assertEquals(mapOf("slow" to TaskStatus.CANCELLED, "after" to TaskStatus.CANCELLED), stepStatuses(runId))
    }

    @Test
    fun theWorkflowAgentRunsASavedWorkflowInsideARequest() {
        val report = runBlocking { entry.agentSupervisor().handle("run Morning Assistant workflow") }
        assertTrue(report.toString(), report.steps.any { it.nodeId == "workflow" })
        val audit = runBlocking { entry.auditHistory().observeRecent(300).first() }
        assertTrue(audit.any { it.toolName == "device.status" && it.agentId == "device" })
    }

    @Test
    fun aTaskCutShortAfterAnActionThatCannotBeRepeatedIsHandedToThePersonAndASafeOneIsClosed() = runBlocking {
        val tasks = entry.taskStore()
        val plan = "recover-" + UUID.randomUUID().toString().take(6)
        val risky = "$plan:send"
        val safe = "$plan:read"
        listOf(risky, safe).forEach {
            tasks.upsert(AgentTask(it, plan, null, "notifications", "goal", TaskStatus.RUNNING, 1L, 1L, ownerProcess = "an-earlier-process"))
        }
        entry.toolJournal().begin("$risky|k1", "notifications.reply", "digest", 1L)
        entry.toolJournal().begin("$safe|k2", "device.status", "digest", 1L)
        val report = entry.recovery().recover()
        assertTrue(report.toString(), report.tasksNeedingReview >= 1 && report.tasksAbandoned >= 1)
        assertEquals(TaskStatus.NEEDS_REVIEW, tasks.find(risky).getOrNull()!!.status)
        assertEquals(TaskStatus.FAILED, tasks.find(safe).getOrNull()!!.status)
        assertTrue(manager.reviews().any { it.taskId == risky })
        manager.dismissReview(risky)
        assertEquals(TaskStatus.CANCELLED, tasks.find(risky).getOrNull()!!.status)
        assertEquals("a second pass has nothing left to do", RecoveryReport.NONE, entry.recovery().recover())
        tasks.delete(risky)
        tasks.delete(safe)
    }

    @Test
    fun memoryIsRememberedFoundEncryptedAndDeletedWithRealStorage() = runBlocking {
        val memory = entry.memoryManager()
        assertTrue(memory.remember("my sister is called Ana", setOf("family")) is AppResult.Success)
        assertTrue("an empty memory is refused", memory.remember("  ", emptySet()) is AppResult.Failure)
        val found = entry.memoryReader().byTag("family", 5)
        assertEquals("my sister is called Ana", found.single().content)
        assertEquals(MemoryIntent.USER_ASKED, found.single().intent)
        val summary = memory.summaries.first().first { it.tier == MemoryTier.LONG_TERM }
        assertTrue(summary.count >= 1 && summary.sizeBytes > 0)
        memory.entries(MemoryTier.LONG_TERM, 10).forEach { memory.deleteEntry(MemoryTier.LONG_TERM, it.id) }
        assertEquals(0, memory.summaries.first().first { it.tier == MemoryTier.LONG_TERM }.count)
    }

    @Test
    fun aRequestAndItsAnswerAreKeptAsConversationAndRetentionRemovesOnlyOldTurns() = runBlocking {
        val memory = entry.memoryManager()
        val store = entry.conversationStore()
        store.append(ConversationTurn("old-" + newId(), "ancient", "user", "very old", 1L))
        val before = store.count()
        val recentBefore = store.recent(entry.processIdentity().id(), RECENT_LIMIT).getOrNull()!!.size  // other tests' turns
        runBlocking { entry.agentSupervisor().handle("What is my battery status?") }
        assertEquals("the request and the answer were kept", before + 2, store.count())
        memory.setRetention(RetentionSettings(conversationDays = 1, longTermDays = null, executionDays = null))
        assertTrue("the old turn was removed", memory.applyRetention() >= 1)
        assertEquals("the two new turns stayed", recentBefore + 2,
            store.recent(entry.processIdentity().id(), RECENT_LIMIT).getOrNull()!!.size)
        memory.setRetention(RetentionSettings())
    }

    @Test
    fun deletingEverythingEmptiesEveryTierAndCompactsTheDatabase() = runBlocking {
        val memory = entry.memoryManager()
        entry.memoryWriter().write(com.personal.edgeagent.execution.memory.MemoryDraft("x", emptySet(), MemoryIntent.WORKFLOW_DECLARED))
        memory.deleteAll()
        assertEquals(listOf(0, 0, 0), memory.summaries.first().map { it.count })
        assertTrue(entry.memoryReader().recent(5).isEmpty())
        BuiltInWorkflows.all.forEach { entry.workflowRepository().save(it) }
    }

    private fun waitForCheckpoint(runId: String): com.personal.edgeagent.domain.security.ApprovalRequest {
        var found: com.personal.edgeagent.domain.security.ApprovalRequest? = null
        eventually("the checkpoint to wait in the Approval Centre", APPROVAL_WAIT_MILLIS) {
            found = runBlocking { entry.approvalResolver().pending().first() }
                .firstOrNull { it.toolName == "workflow.checkpoint" && it.taskId.startsWith("$runId:") }
            found != null
        }
        return found!!
    }
}
