package com.personal.edgeagent.presentation.tooltesting

import com.personal.edgeagent.core.testing.FakeApprovalRequester
import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.core.testing.FakeSettingsOpener
import com.personal.edgeagent.core.testing.FakeToolInvoker
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.SettingsTarget
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ToolTestingTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val invoker = FakeToolInvoker()
    private val approvals = FakeApprovalRequester()
    private val settings = FakeSettingsOpener()

    private fun viewModel() =
        ToolTestingViewModel(ToolCommandRunner(invoker), approvals, settings, FakeIdGenerator("call"))

    private fun requestOf(command: ToolCommand) = command.toRequest().let { it.toolName to it.arguments }

    @Test
    fun everyCommandMapsToItsRegisteredToolAndArguments() {
        assertEquals("screen.read" to emptyMap<String, Any?>(), requestOf(ToolCommand.ReadScreen))
        assertEquals("ui.click" to mapOf("query" to "a"), requestOf(ToolCommand.Click("a")))
        assertEquals("ui.input" to mapOf("query" to "a", "text" to "b"), requestOf(ToolCommand.TypeText("a", "b")))
        assertEquals("ui.global_action" to mapOf("action" to "BACK"), requestOf(ToolCommand.Global("BACK")))
        assertEquals("app.open" to mapOf("name" to "Settings"), requestOf(ToolCommand.OpenApp("Settings")))
        assertEquals(
            "sms.draft" to mapOf("phoneNumber" to "+1555", "message" to "hi"),
            requestOf(ToolCommand.DraftSms("+1555", "hi")),
        )
        assertEquals("web.search" to mapOf("query" to "q"), requestOf(ToolCommand.WebSearch("q")))
        assertEquals(
            "notifications.reply" to mapOf("key" to "k", "text" to "r"),
            requestOf(ToolCommand.ReplyNotification("k", "r")),
        )
        assertEquals("notifications.dismiss" to mapOf("key" to "k"), requestOf(ToolCommand.DismissNotification("k")))
        assertEquals("device.status" to emptyMap<String, Any?>(), requestOf(ToolCommand.DeviceStatus))
        assertEquals(
            "volume.set" to mapOf("stream" to "MUSIC", "percent" to "40"),
            requestOf(ToolCommand.SetVolume("MUSIC", "40")),
        )
        assertEquals("flashlight.toggle" to mapOf("enabled" to true), requestOf(ToolCommand.Flashlight(true)))
        assertEquals("settings.open" to mapOf("panel" to "WIFI"), requestOf(ToolCommand.OpenPanel("WIFI")))
    }

    @Test
    fun typedNumbersAreForwardedAsTextSoThePipelineValidatorReportsThem() {
        assertEquals(
            "alarm.set" to mapOf("hour" to "seven", "minute" to "30", "label" to "x"),
            requestOf(ToolCommand.SetAlarm("seven", "30", "x")),
        )
        assertEquals(
            "alarm.set" to mapOf("hour" to "7", "minute" to "0"),
            requestOf(ToolCommand.SetAlarm("7", "0", " ")),
        )
    }

    @Test
    fun blankOptionalFieldsAreLeftOutSoTheToolDefaultsApply() {
        assertEquals(
            "notifications.read" to emptyMap<String, Any?>(),
            requestOf(ToolCommand.ReadNotifications("", " ")),
        )
        assertEquals(
            "notifications.read" to mapOf("count" to "5", "packageFilter" to "com.chat"),
            requestOf(ToolCommand.ReadNotifications("5", "com.chat")),
        )
    }

    @Test
    fun successFailureAndDenialAreShownDifferently() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        invoker.handler = { ToolResult.Success(JsonPrimitive("fine")) }
        viewModel.run(ToolCommand.DeviceStatus)
        assertEquals("\"fine\"", viewModel.state.value.output)

        invoker.handler = { ToolResult.Failure(ToolErrorCode.PERMISSION_REQUIRED, "Accessibility is off", false) }
        viewModel.run(ToolCommand.Global("BACK"))
        assertEquals("Error (PERMISSION_REQUIRED): Accessibility is off", viewModel.state.value.output)

        invoker.handler = { ToolResult.Denied("Critical actions are never automated") }
        viewModel.run(ToolCommand.Click("Pay"))
        assertEquals("Denied: Critical actions are never automated", viewModel.state.value.output)
        assertEquals(false, viewModel.state.value.running)
        assertNull(viewModel.state.value.waiting)
    }

    @Test
    fun everyTapUsesAFreshIdempotencyKey() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        viewModel.run(ToolCommand.DeviceStatus)
        viewModel.run(ToolCommand.DeviceStatus)
        assertEquals(listOf("call-1", "call-2"), invoker.calls.map { it.idempotencyKey })
    }

    @Test
    fun aCallThatNeedsApprovalParksAndFollowsTheRequestStatus() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        invoker.handler = { ToolResult.AwaitingApproval(ApprovalId("req-1")) }
        viewModel.run(ToolCommand.ReplyNotification("k", "hi"))
        assertEquals(ToolCommand.ReplyNotification("k", "hi"), viewModel.state.value.waiting?.command)
        assertEquals("Waiting for your approval in the Approval Centre.", viewModel.state.value.output)

        approvals.set("req-1", ApprovalStatus.APPROVED)
        assertEquals(ApprovalStatus.APPROVED, viewModel.state.value.waiting?.status)
    }

    @Test
    fun runningTheApprovedActionRetriesWithTheSameKeyAndTheApprovalOnce() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        invoker.handler = { call ->
            if (call.approvalId == null) {
                ToolResult.AwaitingApproval(ApprovalId("req-1"))
            } else {
                ToolResult.Success(JsonPrimitive("sent"))
            }
        }
        viewModel.run(ToolCommand.ReplyNotification("k", "hi"))
        approvals.set("req-1", ApprovalStatus.APPROVED)

        viewModel.runApproved()

        val (first, retry) = invoker.calls
        assertEquals(first.idempotencyKey, retry.idempotencyKey)
        assertEquals(ApprovalId("req-1"), retry.approvalId)
        assertNull(viewModel.state.value.waiting)
        assertEquals("\"sent\"", viewModel.state.value.output)
    }

    @Test
    fun runApprovedDoesNothingWhenNothingIsWaiting() = runTest(mainRule.dispatcher) {
        viewModel().runApproved()
        assertTrue(invoker.calls.isEmpty())
    }

    @Test
    fun cancellingForgetsTheParkedCallAndNeverRunsIt() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        invoker.handler = { ToolResult.AwaitingApproval(ApprovalId("req-1")) }
        viewModel.run(ToolCommand.Click("Send"))
        viewModel.cancelWaiting()
        approvals.set("req-1", ApprovalStatus.APPROVED)
        assertNull(viewModel.state.value.waiting)
        assertEquals(1, invoker.calls.size)
    }

    @Test
    fun delayAppliesOnlyToCommandsThatActOnOtherApps() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        viewModel.setDelayed(true)
        viewModel.run(ToolCommand.DeviceStatus)
        assertEquals(listOf("device.status"), invoker.calls.map { it.toolName })
        viewModel.run(ToolCommand.ReadScreen)
        assertEquals(1, invoker.calls.size)
        advanceTimeBy(SWITCH_APPS_DELAY_MILLIS + 1)
        assertEquals(listOf("device.status", "screen.read"), invoker.calls.map { it.toolName })
    }

    @Test
    fun openSettingsDelegatesToTheOpener() {
        viewModel().openSettings(SettingsTarget.NOTIFICATION_ACCESS)
        assertEquals(listOf(SettingsTarget.NOTIFICATION_ACCESS), settings.opened)
    }
}
