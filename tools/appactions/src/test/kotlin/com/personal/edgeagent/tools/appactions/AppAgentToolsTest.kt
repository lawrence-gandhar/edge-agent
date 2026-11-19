package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeAppActions
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.ArgumentValidator
import com.personal.edgeagent.tools.registry.ValidatedArgs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppAgentToolsTest {
    private val apps = FakeAppActions()

    private fun args(tool: AgentTool, vararg pairs: Pair<String, Any?>): ValidatedArgs =
        ArgumentValidator().validate(tool.spec, mapOf(*pairs)).getOrNull()!!

    @Test
    fun openAppReportsThePackageThatWasLaunched() = runTest {
        val tool = AppOpenTool(apps)
        val result = tool.execute(args(tool, "name" to "Settings"), approved = false) as ToolResult.Success
        assertEquals("{\"package\":\"com.pkg\"}", result.data.toString())
        assertEquals(listOf("open:Settings"), apps.calls)
    }

    @Test
    fun smsDraftIsHighRiskCommunicationAndTheSummarySaysNothingIsSent() = runTest {
        val tool = SmsDraftTool(apps)
        assertEquals(RiskLevel.HIGH, tool.spec.baseRisk)
        assertEquals(SideEffect.COMMUNICATION, tool.spec.sideEffect)
        assertEquals(setOf(Capability.SMS_HANDLER), tool.spec.requiredCapabilities)
        val summary = tool.summarize(args(tool, "phoneNumber" to "+15551234", "message" to "On my way"))
        assertTrue("you press Send yourself" in summary && "On my way" in summary)
    }

    @Test
    fun smsDraftOpensTheComposerWithoutSending() = runTest {
        val tool = SmsDraftTool(apps)
        tool.execute(args(tool, "phoneNumber" to "+15551234", "message" to "Hi"), approved = true)
        assertEquals(listOf("sms:+15551234:Hi"), apps.calls)
    }

    @Test
    fun alarmValidatesTheTimeAndLabelIsOptional() = runTest {
        val tool = AlarmSetTool(apps)
        tool.execute(args(tool, "hour" to 7, "minute" to "30"), approved = false)
        tool.execute(args(tool, "hour" to 8, "minute" to 0, "label" to "Gym"), approved = false)
        assertEquals(listOf("alarm:7:30:", "alarm:8:0:Gym"), apps.calls)
        assertTrue(ArgumentValidator().validate(tool.spec, mapOf("hour" to 24, "minute" to 0)) is AppResult.Failure)
        assertTrue(ArgumentValidator().validate(tool.spec, mapOf("hour" to 1, "minute" to 60)) is AppResult.Failure)
    }

    @Test
    fun webSearchPassesApprovalThroughAndReportsAPolicyAsk() = runTest {
        val tool = WebSearchTool(apps)
        tool.execute(args(tool, "query" to "weather"), approved = true)
        assertEquals(listOf("search:weather:true"), apps.calls)
        apps.unitResult = AppResult.Failure(AppError.ApprovalRequired("policy asks"))
        val result = tool.execute(args(tool, "query" to "weather"), approved = false) as ToolResult.Failure
        assertEquals(ToolErrorCode.APPROVAL_REQUIRED, result.code)
    }

    @Test
    fun aBlockedSearchIsADenial() = runTest {
        apps.unitResult = AppResult.Failure(AppError.Blocked("network policy is disabled"))
        val tool = WebSearchTool(apps)
        assertTrue(tool.execute(args(tool, "query" to "x"), approved = true) is ToolResult.Denied)
    }

    @Test
    fun theCameraToolTakesNoArgumentsAndOpensTheCamera() = runTest {
        val tool = CameraOpenTool(apps)
        assertTrue(tool.spec.parameters.isEmpty())
        assertTrue(tool.execute(args(tool), approved = false) is ToolResult.Success)
        assertEquals(listOf("camera"), apps.calls)
    }

    @Test
    fun youtubeSearchHandsTheSongToTheApp() = runTest {
        val tool = YoutubeSearchTool(apps)
        tool.execute(args(tool, "query" to "shape of you"), approved = true)
        assertEquals(listOf("youtube:shape of you:true"), apps.calls)
    }

    @Test
    fun theModuleContributesAllSixTools() {
        val names = AppToolsModule.tools(apps).map { it.name }.toSet()
        val expected = setOf("app.open", "sms.draft", "alarm.set", "camera.open", "web.search", "youtube.search")
        assertEquals(expected, names)
    }
}
