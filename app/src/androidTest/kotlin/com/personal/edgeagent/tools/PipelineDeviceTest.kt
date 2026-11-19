package com.personal.edgeagent.tools

import android.app.NotificationManager
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.platform.KeyProtection
import com.personal.edgeagent.core.platform.KeystoreSecretKeyProvider
import com.personal.edgeagent.core.security.AesGcmFieldCipher
import com.personal.edgeagent.debug.ReplyRecorder
import com.personal.edgeagent.debug.TestNotificationPoster
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import com.personal.edgeagent.workflow.DEMO_MARKER_TOOL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

private const val SERVICE_TIMEOUT_MILLIS = 20_000L
private const val NOTIFICATION_ID = 4_900

/**
 * Phase 3 exit gate on a real device: every tool call goes through the real registry, validator, capability check,
 * risk classifier, policy, approval store (Room + Android Keystore encryption), journal and audit log. Nothing in
 * this class calls a tool module directly.
 */
class PipelineDeviceTest {
    private val entry = tools()
    private val invoker = entry.toolInvoker()
    private val resolver = entry.approvalResolver()
    private val requester = entry.approvalRequester()
    private val context = targetContext()
    private val title = "EA pipeline " + UUID.randomUUID().toString().take(8)

    private fun call(tool: String, args: Map<String, Any?> = emptyMap(), approval: ApprovalId? = null, key: String = newKey()) =
        runBlocking { invoker.invoke(ToolCall(tool, args, key, approval)) }

    private fun newKey() = UUID.randomUUID().toString()

    private fun audit(): List<AuditEntry> = runBlocking { entry.auditHistory().observeRecent(200).first() }

    private fun auditFor(tool: String): List<AuditOutcome> = audit().filter { it.toolName == tool }.map { it.outcome }

    @Before
    fun prepare() {
        DeviceShell.grantNotificationPermission()
        DeviceShell.setSensitiveNotificationAccess(true)
        ReplyRecorder.clear()
    }

    @After
    fun cleanUp() {
        context.getSystemService(NotificationManager::class.java).cancelAll()
        DeviceShell.setNotificationListener(false)
        DeviceShell.setAccessibilityService(false)
        DeviceShell.setSensitiveNotificationAccess(null)
    }

    private fun enableListener() {
        DeviceShell.setNotificationListener(true)
        eventually("the notification listener to connect", SERVICE_TIMEOUT_MILLIS) {
            entry.notificationConnection().current != null
        }
    }

    private fun postAndCaptureKey(): String {
        TestNotificationPoster.post(context, NOTIFICATION_ID, title, "Lunch?")
        var key: String? = null
        eventually("the notification to be captured") {
            val result = call("notifications.read", mapOf("count" to 50)) as? ToolResult.Success
            key = result?.data?.jsonArray?.map { it.jsonObject }
                ?.firstOrNull { it["title"]?.jsonPrimitive?.content == title }?.get("key")?.jsonPrimitive?.content
            key != null
        }
        return key!!
    }

    @Test
    fun theKeystoreKeyEncryptsAndSurvivesANewProviderInstance() {
        val cipher = AesGcmFieldCipher(KeystoreSecretKeyProvider())
        val token = cipher.encrypt("private reply text", "ctx").getOrNull()!!
        assertFalse("private" in token)
        val again = AesGcmFieldCipher(KeystoreSecretKeyProvider())
        assertEquals("private reply text", again.decrypt(token, "ctx").getOrNull())
        assertTrue(again.decrypt(token, "other context") is AppResult.Failure)
        // Physical phones report HARDWARE; an emulator is software-backed. The result is recorded in TEST_RESULTS.
        assertTrue(KeystoreSecretKeyProvider().protection() in KeyProtection.entries)
    }

    @Test
    fun aLowRiskToolRunsThroughThePipelineAndLeavesAnAuditRow() {
        val result = call("device.status")
        assertTrue("expected success, got $result", result is ToolResult.Success)
        assertTrue(Json.parseToJsonElement((result as ToolResult.Success).data.toString()).jsonObject.isNotEmpty())
        assertTrue(AuditOutcome.EXECUTED in auditFor("device.status"))
    }

    @Test
    fun invalidArgumentsAreRejectedBeforeAnythingHappens() {
        val result = call("volume.set", mapOf("stream" to "music", "percent" to 500)) as ToolResult.Failure
        assertEquals(ToolErrorCode.INVALID_ARGS, result.code)
        assertTrue(AuditOutcome.INVALID_ARGUMENTS in auditFor("volume.set"))
    }

    @Test
    fun anUnregisteredToolIsDenied() {
        assertTrue(call("shell.exec", mapOf("cmd" to "id")) is ToolResult.Denied)
        assertTrue(AuditOutcome.NOT_ALLOWED in auditFor("shell.exec"))
    }

    @Test
    fun withoutNotificationAccessTheToolStopsAtThePermissionCheck() {
        DeviceShell.setNotificationListener(false)
        eventually("the listener to disconnect", SERVICE_TIMEOUT_MILLIS) { entry.notificationConnection().current == null }
        // The system applies the setting asynchronously (and a listener that never connected has nothing to
        // disconnect), so wait for the permission check itself to see access as off before asserting on it.
        eventually("notification access to read as off", SERVICE_TIMEOUT_MILLIS) {
            runBlocking { entry.deviceCapabilities().refresh() }
            !entry.deviceCapabilities().snapshot.value.isAvailable(Capability.NOTIFICATION_ACCESS)
        }
        val result = call("notifications.read") as ToolResult.Failure
        assertEquals(ToolErrorCode.PERMISSION_REQUIRED, result.code)
        val recorded = auditFor("notifications.read")
        assertTrue("audit for notifications.read was $recorded", AuditOutcome.PERMISSION_REQUIRED in recorded)
    }

    @Test
    fun aReplyWaitsForApprovalThenRunsExactlyOnceAndTheGrantCannotBeReused() {
        enableListener()
        val key = postAndCaptureKey()
        val args = mapOf("key" to key, "text" to "On my way")
        val callKey = newKey()

        val waiting = call("notifications.reply", args, key = callKey) as ToolResult.AwaitingApproval
        assertTrue("nothing may be sent before approval", ReplyRecorder.replies.isEmpty())

        val request = runBlocking { resolver.pending().first() }.single { it.id == waiting.requestId }
        assertTrue("the person must see exactly what will be sent", "On my way" in request.displaySummary)
        assertEquals(ApprovalStatus.PENDING, runBlocking { requester.statusOf(request.id).first() })

        // Play the Approval Centre: only the holder of the resolver and the request's nonce can approve.
        val forged = runBlocking { resolver.resolve(request.id, "wrong-nonce", ApprovalDecision.APPROVE) }
        assertTrue(forged is AppResult.Failure)
        assertTrue(runBlocking { resolver.resolve(request.id, request.nonce, ApprovalDecision.APPROVE) } is AppResult.Success)

        assertTrue(call("notifications.reply", args, approval = waiting.requestId, key = callKey) is ToolResult.Success)
        eventually("the reply to arrive at the app that owns the notification") { "On my way" in ReplyRecorder.replies }
        assertEquals(1, ReplyRecorder.replies.count { it == "On my way" })

        val replay = call("notifications.reply", args, approval = waiting.requestId, key = newKey())
        assertTrue("a spent grant must not run again, got $replay", replay is ToolResult.Denied)
        assertEquals(1, ReplyRecorder.replies.count { it == "On my way" })

        assertEquals(
            listOf(AuditOutcome.APPROVAL_REJECTED, AuditOutcome.EXECUTED, AuditOutcome.APPROVAL_REQUESTED),
            auditFor("notifications.reply").take(3),
        )
    }

    @Test
    fun theSameCallKeyNeverExecutesTwice() {
        val key = newKey()
        assertTrue(call("device.status", key = key) is ToolResult.Success)
        val again = call("device.status", key = key) as ToolResult.Failure
        assertEquals(ToolErrorCode.DUPLICATE_CALL, again.code)
    }

    @Test
    fun aGrantForOtherArgumentsIsRejected() {
        enableListener()
        val key = postAndCaptureKey()
        val waiting = call("notifications.reply", mapOf("key" to key, "text" to "hi")) as ToolResult.AwaitingApproval
        val request = runBlocking { resolver.pending().first() }.single { it.id == waiting.requestId }
        runBlocking { resolver.resolve(request.id, request.nonce, ApprovalDecision.APPROVE) }
        val altered = call("notifications.reply", mapOf("key" to key, "text" to "hi and send money"), waiting.requestId)
        assertTrue(altered is ToolResult.Denied)
        assertTrue(ReplyRecorder.replies.isEmpty())
    }

    @Test
    fun aRestartExpiresWhatWasWaitingForAPerson() {
        enableListener()
        val key = postAndCaptureKey()
        val waiting = call("notifications.reply", mapOf("key" to key, "text" to "hi")) as ToolResult.AwaitingApproval
        val request = runBlocking { resolver.pending().first() }.single { it.id == waiting.requestId }
        runBlocking { requester.expireAllPending() }
        assertEquals(ApprovalStatus.EXPIRED, runBlocking { requester.statusOf(request.id).first() })
        assertTrue(runBlocking { resolver.resolve(request.id, request.nonce, ApprovalDecision.APPROVE) } is AppResult.Failure)
    }

    @Test
    fun aCriticalClickIsDeniedEvenThoughNobodyAskedAPerson() {
        DeviceShell.setAccessibilityService(true)
        eventually("the accessibility service to connect", SERVICE_TIMEOUT_MILLIS) {
            entry.accessibilityConnection().current != null
        }
        val before = runBlocking { resolver.pending().first() }.size
        val result = call("ui.click", mapOf("query" to "Pay now"))
        assertTrue("expected a denial, got $result", result is ToolResult.Denied)
        assertEquals("no approval may be requested for a critical action", before, runBlocking { resolver.pending().first() }.size)
        assertTrue(AuditOutcome.POLICY_DENIED in auditFor("ui.click"))
    }

    @Test
    fun theRegistryOffersAllEighteenToolsWithSchemasAndTheDemoMarker() {
        val names = entry.toolRegistry().all().map { it.name }
        assertEquals("the eighteen tools of the platform, and the Phase 8 demo marker used to show recovery", 19, names.size)
        assertTrue(DEMO_MARKER_TOOL in names)
        assertNotNull(entry.toolRegistry().find("notifications.reply"))
    }
}
