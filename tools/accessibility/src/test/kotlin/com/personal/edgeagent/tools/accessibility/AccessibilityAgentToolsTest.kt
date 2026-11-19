package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeAccessibilityAutomation
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.ArgumentValidator
import com.personal.edgeagent.tools.registry.ValidatedArgs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityAgentToolsTest {
    private val automation = FakeAccessibilityAutomation()

    private fun args(tool: AgentTool, vararg pairs: Pair<String, Any?>): ValidatedArgs =
        ArgumentValidator().validate(tool.spec, mapOf(*pairs)).getOrNull()!!

    @Test
    fun screenReadReturnsTheScreenAsParsedJson() = runTest {
        val tool = ScreenReadTool(automation)
        val result = tool.execute(args(tool), approved = false) as ToolResult.Success
        assertEquals("{\"pkg\":\"x\"}", result.data.toString())
        assertEquals(RiskLevel.LOW, tool.spec.baseRisk)
        assertEquals(setOf(Capability.ACCESSIBILITY), tool.spec.requiredCapabilities)
    }

    @Test
    fun clickPassesTheFirstFlagThrough() = runTest {
        val tool = UiClickTool(automation)
        tool.execute(args(tool, "query" to "Send", "first" to true), approved = false)
        assertEquals(listOf("click:Send:false:first"), automation.calls)
    }

    @Test
    fun clickPassesTheApprovalFlagThroughUnchanged() = runTest {
        val tool = UiClickTool(automation)
        tool.execute(args(tool, "query" to "Settings"), approved = false)
        tool.execute(args(tool, "query" to "Send"), approved = true)
        assertEquals(listOf("click:Settings:false", "click:Send:true"), automation.calls)
    }

    @Test
    fun aClickThatNeedsApprovalIsReportedSoThePipelineCanAsk() = runTest {
        automation.unitResult = AppResult.Failure(AppError.ApprovalRequired("target says Send"))
        val tool = UiClickTool(automation)
        val result = tool.execute(args(tool, "query" to "Continue"), approved = false) as ToolResult.Failure
        assertEquals(ToolErrorCode.APPROVAL_REQUIRED, result.code)
    }

    @Test
    fun aBlockedClickIsADenial() = runTest {
        automation.unitResult = AppResult.Failure(AppError.Blocked("critical"))
        val tool = UiClickTool(automation)
        assertTrue(tool.execute(args(tool, "query" to "Pay"), approved = true) is ToolResult.Denied)
    }

    @Test
    fun clickDeclaresItsQueryAsATargetAndDescribesItself() {
        val tool = UiClickTool(automation)
        assertTrue((tool.spec.parameters.first() as com.personal.edgeagent.tools.registry.ToolParam.Text).isTarget)
        assertEquals(
            "Click \"Send\" in the app that is currently open",
            tool.summarize(args(tool, "query" to "Send")),
        )
    }

    @Test
    fun inputTypesTheTextIntoTheMatchedField() = runTest {
        val tool = UiInputTool(automation)
        val result = tool.execute(args(tool, "query" to "Search", "text" to "wifi"), approved = false)
        assertTrue(result is ToolResult.Success)
        assertEquals(listOf("type:Search:wifi"), automation.calls)
    }

    @Test
    fun globalActionAcceptsTheDocumentedNamesAndRejectsOthers() = runTest {
        val tool = UiGlobalActionTool(automation)
        tool.execute(args(tool, "action" to "SCROLL_FORWARD"), approved = false)
        assertEquals(listOf("global:scroll_forward"), automation.calls)
        assertTrue(ArgumentValidator().validate(tool.spec, mapOf("action" to "format_disk")) is AppResult.Failure)
    }

    @Test
    fun theModuleContributesAllFourTools() {
        val names = AccessibilityToolsModule.tools(automation).map { it.name }.toSet()
        assertEquals(setOf("screen.read", "ui.click", "ui.input", "ui.global_action"), names)
    }
}
