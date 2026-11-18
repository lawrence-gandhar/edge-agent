package com.personal.edgeagent.tools

import android.app.NotificationManager
import com.personal.edgeagent.agents.AgentDescriptors
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.debug.ReplyRecorder
import com.personal.edgeagent.debug.TestNotificationPoster
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.agent.SupervisorStatus
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.AuditOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

private const val SERVICE_TIMEOUT_MILLIS = 20_000L
private const val APPROVAL_WAIT_MILLIS = 30_000L
private const val NOTIFICATION_ID = 7_100

/**
 * Phase 7 without a model: the supervisor, the six agents, their settings and the approval wait, all on the real
 * Hilt graph, the real engine and the real security pipeline. Anything that needs a model is in
 * [AgentsModelDeviceTest].
 */
class AgentsDeviceTest {
    private val entry = tools()
    private val supervisor = entry.agentSupervisor()
    private val management = entry.agentManagement()
    private val context = targetContext()
    private val title = "EA agent " + UUID.randomUUID().toString().take(8)

    private fun ask(request: String): SupervisorReport = runBlocking { supervisor.handle(request) }

    private fun audit() = runBlocking { entry.auditHistory().observeRecent(300).first() }

    @Before
    fun cleanSettings() = runBlocking {
        AgentDescriptors.all.forEach {
            management.setEnabled(it.id, it.enabledByDefault)
            management.setTools(it.id, null)
            management.setConcurrency(it.id, 1)
            management.setAdapter(it.id, null)
            management.setPrompt(it.id, null)
        }
    }

    @After
    fun restore() {
        cleanSettings()
        context.getSystemService(NotificationManager::class.java).cancelAll()
        DeviceShell.setNotificationListener(false)
        DeviceShell.setSensitiveNotificationAccess(null)
    }

    @Test
    fun aPhoneStatusRequestIsPlannedByRulesAndRunsThroughTheDeviceAgentUnderItsOwnPrincipal() {
        val report = ask("What is my battery status?")
        assertEquals(SupervisorStatus.COMPLETED, report.status)
        assertTrue(report.answer, report.answer.contains("Battery"))
        val entryFor = audit().first { it.toolName == "device.status" && it.agentId == "device" }
        assertEquals(AuditOutcome.EXECUTED, entryFor.outcome)
        assertFalse("the engine's own principal made no call", audit().any { it.agentId == "engine-mock" })
    }

    @Test
    fun aToolOutsideAnAgentsNarrowedGrantIsDeniedByTheRealPipelineAndAudited() {
        runBlocking { management.setTools("device", setOf("device.status")) }
        val report = ask("turn on the flashlight")
        assertEquals(SupervisorStatus.FAILED, report.status)
        assertEquals(NodeStatus.FAILED, report.steps.single().status)
        val denied = audit().first { it.toolName == "flashlight.toggle" && it.agentId == "device" }
        assertEquals(AuditOutcome.NOT_ALLOWED, denied.outcome)
    }

    @Test
    fun aSwitchedOffAgentIsNeverStartedAndTheRequestSaysWhy() {
        runBlocking { management.setEnabled("device", false) }
        val report = ask("What is my battery status?")
        assertEquals(SupervisorStatus.INVALID_PLAN, report.status)
        assertTrue(report.answer, report.answer.contains("switched off"))
    }

    @Test
    fun settingsAreWrittenToTheDatabaseAndReadBackExactly() = runBlocking {
        management.setPrompt("notifications", "Be brief.")
        management.setTools("apps", setOf("app.open"))
        management.setConcurrency("device", 3)
        val saved = entry.agentConfigStore().observeAll().first().associateBy { it.agentId }
        assertEquals("Be brief.", saved.getValue("notifications").promptOverride)
        assertEquals(setOf("app.open"), saved.getValue("apps").toolNames)
        assertEquals(3, saved.getValue("device").maxConcurrency)
    }

    @Test
    fun aRequestNoTemplateKnowsIsNotUnderstoodOrReportsNoModelAndNeverReachesACloud() {
        val imported = runBlocking { entry.modelStore().observeAll().first() }
        assumeTrue("A model is imported, so the model would plan this", imported.isEmpty())
        val report = ask("compose a haiku about the sea")
        assertTrue(
            report.toString(),
            report.status == SupervisorStatus.MODEL_UNAVAILABLE || report.status == SupervisorStatus.NOT_UNDERSTOOD,
        )
        assertTrue(audit().none { it.timestamp.isAfter(java.time.Instant.now()) })
    }

    @Test
    fun aReplyWaitsForTheApprovalCentreAndIsSentOnlyAfterThePersonApproves() {
        enableNotificationAccess()
        ReplyRecorder.clear()
        TestNotificationPoster.post(context, NOTIFICATION_ID, title, "Are you free tonight?")
        awaitCaptured("Are you free tonight?")
        val reply = CoroutineScope(Dispatchers.Default).async {
            supervisor.handle("Reply to my latest notification saying \"On my way\"")
        }
        val request = waitForPendingReply(reply)
        assertTrue("nothing was sent while waiting", ReplyRecorder.replies.isEmpty())
        assertTrue(request.argsJson.contains("On my way"))
        val resolver = entry.approvalResolver()
        assertTrue(runBlocking { resolver.resolve(request.id, request.nonce, ApprovalDecision.APPROVE) } is AppResult.Success)

        val report = runBlocking { reply.await() }
        assertEquals(report.toString(), SupervisorStatus.COMPLETED, report.status)
        assertTrue(report.waitedForApproval)
        eventually("the reply to arrive at the app", SERVICE_TIMEOUT_MILLIS) { ReplyRecorder.replies.isNotEmpty() }
        assertEquals(listOf("On my way"), ReplyRecorder.replies.toList())
    }

    @Test
    fun aDeclinedReplyIsNeverSent() {
        enableNotificationAccess()
        ReplyRecorder.clear()
        TestNotificationPoster.post(context, NOTIFICATION_ID + 1, title, "Dinner?")
        awaitCaptured("Dinner?")
        val reply = CoroutineScope(Dispatchers.Default).async {
            supervisor.handle("Reply to my latest notification saying \"No thanks\"")
        }
        val request = waitForPendingReply(reply)
        runBlocking { entry.approvalResolver().resolve(request.id, request.nonce, ApprovalDecision.DENY) }
        val report = runBlocking { reply.await() }
        assertEquals(SupervisorStatus.PARTIAL, report.status)
        Thread.sleep(SETTLE_MILLIS)
        assertTrue("a declined reply must not arrive", ReplyRecorder.replies.isEmpty())
    }

    /** The listener captures a posted notification a moment later; a request made before that would not see it. */
    private fun awaitCaptured(vararg texts: String) {
        eventually("the notifications to reach the listener", SERVICE_TIMEOUT_MILLIS) {
            val listed = runBlocking { entry.notifications().listRecent(50, null) }
            val json = (listed as? AppResult.Success)?.value.orEmpty()
            texts.all { it in json }
        }
    }

    private fun enableNotificationAccess() {
        DeviceShell.grantNotificationPermission()
        DeviceShell.setSensitiveNotificationAccess(true)
        DeviceShell.setNotificationListener(true)
        eventually("the notification listener to connect", SERVICE_TIMEOUT_MILLIS) {
            entry.notificationConnection().current != null
        }
        awaitNotificationAccess()
    }

    /** The system applies a listener change a moment after it is made; a request before that sees the old state. */
    private fun awaitNotificationAccess() {
        eventually("the notification access capability to read as available", SERVICE_TIMEOUT_MILLIS) {
            runBlocking { entry.deviceCapabilities().refresh() }
            entry.capabilityGate().isAvailable(com.personal.edgeagent.domain.Capability.NOTIFICATION_ACCESS)
        }
    }

    private fun waitForPendingReply(

        run: kotlinx.coroutines.Deferred<SupervisorReport>,
    ): com.personal.edgeagent.domain.security.ApprovalRequest {
        var found: com.personal.edgeagent.domain.security.ApprovalRequest? = null
        eventually("the reply to wait in the Approval Centre", APPROVAL_WAIT_MILLIS) {
            if (run.isCompleted) fail("The request ended without asking for approval: ${runBlocking { run.await() }}")
            found = runBlocking { entry.approvalResolver().pending().first() }
                .firstOrNull { it.toolName == "notifications.reply" && it.agentId == "notifications" }
            found != null
        }
        return found!!
    }

    private companion object {
        const val SETTLE_MILLIS = 2_000L
    }
}
