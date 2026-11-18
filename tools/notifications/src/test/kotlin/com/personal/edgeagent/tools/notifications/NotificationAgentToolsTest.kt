package com.personal.edgeagent.tools.notifications

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeNotificationTools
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

class NotificationAgentToolsTest {
    private val notifications = FakeNotificationTools()

    private fun args(tool: AgentTool, vararg pairs: Pair<String, Any?>): ValidatedArgs =
        ArgumentValidator().validate(tool.spec, mapOf(*pairs)).getOrNull()!!

    @Test
    fun readDefaultsToTenAndAcceptsAPackageFilter() = runTest {
        val tool = NotificationsReadTool(notifications)
        tool.execute(args(tool), approved = false)
        tool.execute(args(tool, "count" to 3, "packageFilter" to "com.chat"), approved = false)
        assertEquals(listOf("list:10:null", "list:3:com.chat"), notifications.calls)
        assertEquals(RiskLevel.LOW, tool.spec.baseRisk)
        assertEquals(setOf(Capability.NOTIFICATION_ACCESS), tool.spec.requiredCapabilities)
    }

    @Test
    fun readRejectsACountOutsideTheRange() {
        val tool = NotificationsReadTool(notifications)
        assertTrue(ArgumentValidator().validate(tool.spec, mapOf("count" to 0)) is AppResult.Failure)
        assertTrue(ArgumentValidator().validate(tool.spec, mapOf("count" to 51)) is AppResult.Failure)
    }

    @Test
    fun replyIsHighRiskAndOnlyApprovedWhenThePipelineSaysSo() = runTest {
        val tool = NotificationsReplyTool(notifications)
        assertEquals(RiskLevel.HIGH, tool.spec.baseRisk)
        tool.execute(args(tool, "key" to "k1", "text" to "On my way"), approved = true)
        tool.execute(args(tool, "key" to "k1", "text" to "On my way"), approved = false)
        assertEquals(listOf("reply:k1:On my way:true", "reply:k1:On my way:false"), notifications.calls)
    }

    @Test
    fun replyWithoutApprovalIsReportedAsNeedingIt() = runTest {
        notifications.unitResult = AppResult.Failure(AppError.ApprovalRequired("needs approval"))
        val tool = NotificationsReplyTool(notifications)
        val result = tool.execute(args(tool, "key" to "k", "text" to "x"), approved = false) as ToolResult.Failure
        assertEquals(ToolErrorCode.APPROVAL_REQUIRED, result.code)
    }

    @Test
    fun theReplySummaryShowsExactlyWhatWillBeSent() {
        val tool = NotificationsReplyTool(notifications)
        assertEquals(
            "Send the reply \"On my way\" to notification k1",
            tool.summarize(args(tool, "key" to "k1", "text" to "On my way")),
        )
    }

    @Test
    fun dismissRemovesOneNotification() = runTest {
        val tool = NotificationsDismissTool(notifications)
        tool.execute(args(tool, "key" to "k9"), approved = false)
        assertEquals(listOf("dismiss:k9"), notifications.calls)
    }

    @Test
    fun theModuleContributesAllThreeTools() {
        val names = NotificationToolsModule.tools(notifications).map { it.name }.toSet()
        assertEquals(setOf("notifications.read", "notifications.reply", "notifications.dismiss"), names)
    }
}
