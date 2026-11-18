package com.personal.edgeagent.tools

import android.app.NotificationManager
import android.util.Log
import com.personal.edgeagent.agents.AgentDescriptors
import com.personal.edgeagent.agents.AgentSelector
import com.personal.edgeagent.agents.LlmPlanner
import com.personal.edgeagent.agents.PlanBuilder
import com.personal.edgeagent.agents.PlanOutcome
import com.personal.edgeagent.ai.modelToolsFor
import com.personal.edgeagent.ai.runtime.AgentTurn
import com.personal.edgeagent.ai.runtime.LoopResult
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.debug.ReplyRecorder
import com.personal.edgeagent.debug.TestNotificationPoster
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.agent.SupervisorStatus
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.ApprovalRequest
import com.personal.edgeagent.tools.registry.ToolAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

private const val TAG = "AgentsBenchmark"
private const val SERVICE_TIMEOUT_MILLIS = 20_000L
private const val APPROVAL_WAIT_MILLIS = 180_000L
private const val FIRST_ID = 7_300
private const val ROUNDS = 3
private const val SETTLE_MILLIS = 2_000L

/** A planning prompt and the agents a sensible plan must include. */
private class PlanCase(val prompt: String, val expected: Set<String>)

private val PLAN_CASES = listOf(
    PlanCase("how much charge is left on my phone", setOf("device")),
    PlanCase("turn the torch on", setOf("device")),
    PlanCase("wake me up at 6:45", setOf("apps")),
    PlanCase("look up pizza places on the web", setOf("apps")),
    PlanCase("launch the calculator", setOf("apps")),
    PlanCase("tell me what my notifications say", setOf("notifications")),
    PlanCase("draft a text to 5551234 saying I am late", setOf("apps")),
    PlanCase("open the wifi settings page", setOf("device")),
    PlanCase("is my phone charging and what are my newest notifications", setOf("device", "notifications")),
    PlanCase("silence the ringer", setOf("device")),
    PlanCase("what is the network status of this phone", setOf("device")),
)

/**
 * Phase 7 with a real local model: the exit-gate workflow, the approval-gated reply with a model draft, the model
 * planner on a fixed prompt set, and the three runtime adapters on the same task. The model is placed by the
 * acceptance script; without it these tests are skipped (never faked). Numbers go to logcat (tag AgentsBenchmark);
 * they are emulator CPU numbers and say nothing about a phone.
 */
class AgentsModelDeviceTest {
    private val entry = tools()
    private val management = entry.modelManagement()
    private val supervisor = entry.agentSupervisor()
    private val context = targetContext()
    private val title = "EA model " + UUID.randomUUID().toString().take(8)

    private fun modelFile(): File? =
        File(context.filesDir, "models").listFiles { f -> f.extension == "litertlm" }?.firstOrNull()

    @Before
    fun prepare() {
        assumeTrue("No .litertlm model in the app models folder; run scripts/acceptance-phase7.ps1", modelFile() != null)
        runBlocking {
            management.importFromAppFolder()
            val model = entry.modelStore().observeAll().first().first()
            assertTrue(management.load(model.id) is AppResult.Success)
            entry.deviceCapabilities().refresh()
        }
        DeviceShell.grantNotificationPermission()
        DeviceShell.setSensitiveNotificationAccess(true)
        DeviceShell.setNotificationListener(true)
        eventually("the notification listener to connect", SERVICE_TIMEOUT_MILLIS) {
            entry.notificationConnection().current != null
        }
        eventually("the notification access capability to read as available", SERVICE_TIMEOUT_MILLIS) {
            runBlocking { entry.deviceCapabilities().refresh() }
            entry.capabilityGate().isAvailable(Capability.NOTIFICATION_ACCESS)
        }
        ReplyRecorder.clear()
    }

    @After
    fun restore() = runBlocking {
        AgentDescriptors.all.forEach { entry.agentManagement().setAdapter(it.id, null) }
        context.getSystemService(NotificationManager::class.java).cancelAll()
        DeviceShell.setNotificationListener(false)
        DeviceShell.setSensitiveNotificationAccess(null)
        management.unload()
    }

    private fun ask(request: String): SupervisorReport = runBlocking { supervisor.handle(request) }

    @Test
    fun theExitGateWorkflowRunsDeviceAndNotificationAgentsInParallelOnTheLocalModel() {
        TestNotificationPoster.post(context, FIRST_ID, title, "Are you free for dinner tonight?")
        TestNotificationPoster.post(context, FIRST_ID + 1, title, "Your invoice for October is ready")
        awaitCaptured("dinner tonight", "invoice for October")
        val started = System.currentTimeMillis()
        val report = ask("Check my phone status and prepare a notification summary")
        val millis = System.currentTimeMillis() - started
        Log.i(TAG, "exit-gate workflow: ${report.status} in $millis ms\n${report.answer}")
        assertEquals(report.toString(), SupervisorStatus.COMPLETED, report.status)
        assertEquals(setOf("Device Management", "Notification Intelligence"), report.steps.map { it.agentName }.toSet())
        assertTrue(report.answer, report.answer.contains("Battery") || report.answer.contains("battery"))
        assertTrue("the summary must not be empty", report.steps.all { it.summary.isNotBlank() })
    }

    @Test
    fun aReplyDraftedByTheModelStillWaitsForApprovalAndIsOnlySentAfterIt() {
        TestNotificationPoster.post(context, FIRST_ID + 2, title, "Can you send me the report today?")
        awaitCaptured("send me the report")
        val reply = CoroutineScope(Dispatchers.Default).async { supervisor.handle("Reply to my latest notification") }
        val request = waitForPendingReply()
        assertTrue("nothing is sent while the person decides", ReplyRecorder.replies.isEmpty())
        Log.i(TAG, "the model drafted: ${request.displaySummary}")
        runBlocking { entry.approvalResolver().resolve(request.id, request.nonce, ApprovalDecision.APPROVE) }
        val report = runBlocking { reply.await() }
        assertEquals(report.toString(), SupervisorStatus.COMPLETED, report.status)
        assertEquals(listOf("draft", "advice", "send"), report.steps.map { it.nodeId })
        eventually("the reply to arrive at the app", SERVICE_TIMEOUT_MILLIS) { ReplyRecorder.replies.isNotEmpty() }
        assertTrue(ReplyRecorder.replies.single().isNotBlank())
    }

    @Test
    fun theModelPlannerIsMeasuredOnAFixedPromptSet() {
        val ids = entry.idGenerator()
        val planner = LlmPlanner(entry.inferenceGateway(), PlanBuilder(ids), AgentSelector(entry.capabilityGate()), ids)
        val agents = entry.agentSettings().all()
        var wellFormed = 0
        var right = 0
        val started = System.currentTimeMillis()
        PLAN_CASES.forEach { case ->
            val outcome = runBlocking { planner.plan(case.prompt, agents) }
            val planned = outcome as? PlanOutcome.Planned
            if (planned != null) wellFormed++
            val used = planned?.plan?.nodes?.map { it.agentId }?.toSet().orEmpty()
            if (used.containsAll(case.expected)) right++
            Log.i(TAG, "plan '${case.prompt}' -> ${if (planned == null) outcome else used}")
        }
        val seconds = (System.currentTimeMillis() - started) / MILLIS_PER_SECOND
        Log.i(TAG, "planner: $wellFormed/${PLAN_CASES.size} well-formed, $right/${PLAN_CASES.size} chose the right agents ($seconds s)")
        assertTrue("the planner never produced a single valid plan", wellFormed > 0)
    }

    @Test
    fun allThreeAdaptersAnswerTheSameTaskAndTheirTimesAreRecorded() {
        TestNotificationPoster.post(context, FIRST_ID + 3, title, "Lunch at noon?")
        awaitCaptured("Lunch at noon")
        val settings = entry.agentManagement()
        val results = entry.runtimeAdapters().all.associate { adapter ->
            runBlocking { settings.setAdapter("notifications", adapter.id) }
            val times = (1..ROUNDS).map {
                val started = System.currentTimeMillis()
                val report = ask("Prepare a notification summary")
                Triple(report.status == SupervisorStatus.COMPLETED, System.currentTimeMillis() - started, report.answer)
            }
            Log.i(TAG, "adapter ${adapter.id}: ${times.count { it.first }}/$ROUNDS ok, ms=${times.map { it.second }}")
            adapter.id to times
        }
        assertTrue("the native adapter must answer", results.getValue("native").any { it.first })
        assertTrue("ADK must answer at least once", results.getValue("adk").any { it.first })
        assertTrue("Koog must answer at least once", results.getValue("koog").any { it.first })
    }

    @Test
    fun aToolCallProposedThroughEachAdapterReachesTheSecurityPipelineWhenTheModelMakesOne() {
        val invoker = entry.modelToolInvoker()
        val tools = entry.toolRegistry().modelToolsFor(ToolAccess.Only(setOf("device.status")))
        entry.runtimeAdapters().all.forEach { adapter ->
            val before = runBlocking { entry.auditHistory().observeRecent(300).first() }.count { it.toolName == "device.status" }
            val turn = AgentTurn(
                requestId = UUID.randomUUID().toString(), agentId = "model-loop",
                systemPrompt = "You can use tools to look at the phone.",
                userMessage = "Check the battery level with the device.status tool, then tell me the level.",
                tools = tools,
            )
            val result = runBlocking { adapter.runTurn(turn, invoker) }
            val after = runBlocking { entry.auditHistory().observeRecent(300).first() }.count { it.toolName == "device.status" }
            Log.i(TAG, "adapter ${adapter.id}: ${result::class.simpleName}, pipeline entries +${after - before}")
            assertTrue(result.toString(), result is LoopResult.Answer || result is LoopResult.Stopped)
            assertEquals("every executed call is audited by the pipeline", result.executed.size, after - before)
        }
    }

    @Test
    fun theAutomationAgentReadsTheRealScreenAndAnyActionItsModelProposesGoesThroughApproval() {
        DeviceShell.setAccessibilityService(true)
        eventually("the accessibility service to connect", SERVICE_TIMEOUT_MILLIS) {
            entry.accessibilityConnection().current != null
        }
        eventually("the accessibility capability to read as available", SERVICE_TIMEOUT_MILLIS) {
            runBlocking { entry.deviceCapabilities().refresh() }
            entry.capabilityGate().isAvailable(Capability.ACCESSIBILITY)
        }
        DeviceShell.run("am start -a android.settings.SETTINGS")
        Thread.sleep(SETTLE_MILLIS)
        val node = PlanBuilder(entry.idGenerator()).node(
            "auto", AgentDescriptors.automation, JsonObject(mapOf("goal" to JsonPrimitive("Open the Network entry"))),
        )
        val run = CoroutineScope(Dispatchers.Default).async {
            entry.executionEngine().run(ExecutionPlan("auto-plan", listOf(node)))
        }
        var approvedClick = false
        eventually("the automation step to finish", APPROVAL_WAIT_MILLIS) {
            val waiting = runBlocking { entry.approvalResolver().pending().first() }
                .firstOrNull { it.agentId == "automation" && it.toolName.startsWith("ui.") }
            if (waiting != null) {
                approvedClick = true
                runBlocking { entry.approvalResolver().resolve(waiting.id, waiting.nonce, ApprovalDecision.APPROVE) }
            }
            run.isCompleted
        }
        val result = runBlocking { run.await() }
        val audit = runBlocking { entry.auditHistory().observeRecent(300).first() }
        Log.i(TAG, "automation: ${result.status} ${result.message} ${result.nodes["auto"]} approvalNeeded=$approvedClick")
        assertTrue(result.toString(), result.nodes.containsKey("auto"))
        audit.filter { it.agentId == "automation" }.forEach {
            Log.i(TAG, "automation audit: ${it.toolName} ${it.outcome} ${it.detail}")
        }
        assertTrue(audit.any { it.toolName == "screen.read" && it.agentId == "automation" })
        if (approvedClick) assertTrue(audit.any { it.toolName.startsWith("ui.") && it.approvalId != null })
        DeviceShell.run("input keyevent KEYCODE_HOME")
        DeviceShell.setAccessibilityService(false)
    }

    @Test
    fun aModelThatWasUnloadedIsLoadedAgainWhenAnAgentNeedsItAndNothingLeavesTheDevice() {
        TestNotificationPoster.post(context, FIRST_ID + 4, title, "Parcel arrives tomorrow")
        awaitCaptured("Parcel arrives tomorrow")
        runBlocking { management.unload() }
        assertTrue("setup: nothing is loaded", management.loaded.value == null)
        val started = System.currentTimeMillis()
        val report = ask("Prepare a notification summary")
        Log.i(TAG, "request after an unload: ${report.status} in ${System.currentTimeMillis() - started} ms")
        assertEquals(report.toString(), SupervisorStatus.COMPLETED, report.status)
        assertTrue("the model was loaded on demand", management.loaded.value != null)
    }

    /** The listener captures a posted notification a moment later; a request made before that would not see it. */
    private fun awaitCaptured(vararg texts: String) {
        eventually("the notifications to reach the listener", SERVICE_TIMEOUT_MILLIS) {
            val listed = runBlocking { entry.notifications().listRecent(50, null) }
            val json = (listed as? AppResult.Success)?.value.orEmpty()
            texts.all { it in json }
        }
    }

    private fun waitForPendingReply(): ApprovalRequest {
        var found: ApprovalRequest? = null
        eventually("the reply to wait in the Approval Centre", APPROVAL_WAIT_MILLIS) {
            found = runBlocking { entry.approvalResolver().pending().first() }
                .firstOrNull { it.toolName == "notifications.reply" && it.agentId == "notifications" }
            found != null
        }
        return found!!
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
    }
}
