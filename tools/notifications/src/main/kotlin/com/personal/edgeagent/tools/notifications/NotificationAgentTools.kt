package com.personal.edgeagent.tools.notifications

import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.NotificationTools
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.STANDARD_TOOL_TIMEOUT
import com.personal.edgeagent.tools.registry.ToolParam
import com.personal.edgeagent.tools.registry.ToolResultMapper
import com.personal.edgeagent.tools.registry.ToolSpec
import com.personal.edgeagent.tools.registry.ToolSummaryFormatter
import com.personal.edgeagent.tools.registry.ValidatedArgs
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.ElementsIntoSet

private const val MAX_KEY = 500
private const val MAX_PACKAGE = 200
private const val MAX_REPLY = 1_000
private const val MAX_COUNT = 50
private const val DEFAULT_COUNT = 10
private val NEEDS_LISTENER = setOf(Capability.NOTIFICATION_ACCESS)

/** `notifications.read`: the most recent notifications held in memory, newest first. */
class NotificationsReadTool(private val notifications: NotificationTools) : AgentTool {
    override val name = "notifications.read"
    override val description = "List recent notifications (newest first), optionally for one app package."
    override val spec = ToolSpec(
        parameters = listOf(
            ToolParam.Whole("count", "How many, 1-$MAX_COUNT (default $DEFAULT_COUNT)", 1, MAX_COUNT, required = false),
            ToolParam.Text("packageFilter", "Only this app package", required = false, maxLength = MAX_PACKAGE),
        ),
        baseRisk = RiskLevel.LOW,
        requiredCapabilities = NEEDS_LISTENER,
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.NONE,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult {
        val count = arguments.intOrNull("count") ?: DEFAULT_COUNT
        return ToolResultMapper.fromJsonText(notifications.listRecent(count, arguments.stringOrNull("packageFilter")))
    }
}

/** `notifications.reply`: sends an inline reply through the notification's own reply action. Always needs approval. */
class NotificationsReplyTool(private val notifications: NotificationTools) : AgentTool {
    override val name = "notifications.reply"
    override val description = "Send a reply to a notification that supports inline replies."
    override val spec = ToolSpec(
        parameters = listOf(
            ToolParam.Text("key", "The notification key from notifications.read", maxLength = MAX_KEY),
            ToolParam.Text("text", "The reply text", maxLength = MAX_REPLY),
        ),
        baseRisk = RiskLevel.HIGH,
        requiredCapabilities = NEEDS_LISTENER,
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = false,
        sideEffect = SideEffect.COMMUNICATION,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(notifications.reply(arguments.string("key"), arguments.string("text"), approved))

    override fun summarize(arguments: ValidatedArgs): String =
        "Send the reply ${ToolSummaryFormatter.quoted(arguments.string("text"))} to notification ${arguments.string("key")}"
}

/** `notifications.dismiss`: removes one notification. */
class NotificationsDismissTool(private val notifications: NotificationTools) : AgentTool {
    override val name = "notifications.dismiss"
    override val description = "Dismiss one notification."
    override val spec = ToolSpec(
        parameters = listOf(ToolParam.Text("key", "The notification key from notifications.read", maxLength = MAX_KEY)),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = NEEDS_LISTENER,
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.LOCAL_UI,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(notifications.dismiss(arguments.string("key")))
}

/** Contributes this module's tools to the registry's `Set<AgentTool>`. */
@Module
@InstallIn(SingletonComponent::class)
object NotificationToolsModule {
    @Provides
    @ElementsIntoSet
    fun tools(notifications: NotificationTools): Set<AgentTool> = setOf(
        NotificationsReadTool(notifications),
        NotificationsReplyTool(notifications),
        NotificationsDismissTool(notifications),
    )
}
