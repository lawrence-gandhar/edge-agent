package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.AppActions
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.STANDARD_TOOL_TIMEOUT
import com.personal.edgeagent.tools.registry.ToolParam
import com.personal.edgeagent.tools.registry.ToolResultMapper
import com.personal.edgeagent.tools.registry.ToolSpec
import com.personal.edgeagent.tools.registry.ToolSummaryFormatter
import com.personal.edgeagent.tools.registry.ValidatedArgs

private const val MAX_NAME = 100
private const val MAX_PHONE = 32
private const val MAX_MESSAGE = 1_000
private const val MAX_QUERY = 500
private const val MAX_HOUR = 23
private const val MAX_MINUTE = 59

/** `app.open`: launches an installed app by name or package. */
class AppOpenTool(private val apps: AppActions) : AgentTool {
    override val name = "app.open"
    override val description = "Open an installed app by its name or package."
    override val spec = ToolSpec(
        parameters = listOf(ToolParam.Text("name", "App name or package", maxLength = MAX_NAME)),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = emptySet(),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.EXTERNAL_APP,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromValue(apps.launchApp(arguments.string("name")), "package")
}

/** `sms.draft`: opens the messaging composer pre-filled. Nothing is sent; the person presses Send themselves. */
class SmsDraftTool(private val apps: AppActions) : AgentTool {
    override val name = "sms.draft"
    override val description = "Open the messaging app with a draft message. The message is never sent automatically."
    override val spec = ToolSpec(
        parameters = listOf(
            ToolParam.Text("phoneNumber", "Recipient phone number or contact name", maxLength = MAX_PHONE),
            ToolParam.Text("message", "Message text", maxLength = MAX_MESSAGE),
        ),
        baseRisk = RiskLevel.HIGH,
        requiredCapabilities = setOf(Capability.SMS_HANDLER),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = false,
        sideEffect = SideEffect.COMMUNICATION,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(apps.draftMessage(arguments.string("phoneNumber"), arguments.string("message")))

    override fun summarize(arguments: ValidatedArgs): String =
        "Open a message to ${arguments.string("phoneNumber")} with the text " +
            "${ToolSummaryFormatter.quoted(arguments.string("message"))} (you press Send yourself)"
}

/** `alarm.set`: creates an alarm in the Clock app. */
class AlarmSetTool(private val apps: AppActions) : AgentTool {
    override val name = "alarm.set"
    override val description = "Create an alarm at the given time."
    override val spec = ToolSpec(
        parameters = listOf(
            ToolParam.Whole("hour", "Hour, 0-23", min = 0, max = MAX_HOUR),
            ToolParam.Whole("minute", "Minute, 0-59", min = 0, max = MAX_MINUTE),
            ToolParam.Text("label", "Alarm label", required = false, maxLength = MAX_NAME),
        ),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = setOf(Capability.SET_ALARM_HANDLER),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = false,
        sideEffect = SideEffect.EXTERNAL_APP,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(
            apps.createAlarm(arguments.int("hour"), arguments.int("minute"), arguments.stringOrNull("label").orEmpty()),
        )
}

/** `camera.open`: opens the camera for a still photo. The person taps the shutter; the camera app saves the photo. */
class CameraOpenTool(private val apps: AppActions) : AgentTool {
    override val name = "camera.open"
    override val description = "Open the camera so the person can take a picture."
    override val spec = ToolSpec(
        parameters = emptyList(),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = emptySet(),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.EXTERNAL_APP,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(apps.openCamera())
}

/** `youtube.search`: asks YouTube Music to play a song (its official play-from-search request). */
class YoutubeSearchTool(private val apps: AppActions) : AgentTool {
    override val name = "youtube.search"
    override val description = "Open YouTube Music on a song so it can be played."
    override val spec = ToolSpec(
        parameters = listOf(ToolParam.Text("query", "Song or video to search for", maxLength = MAX_QUERY)),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = emptySet(),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.EXTERNAL_APP,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(apps.searchYoutube(arguments.string("query"), approved))

    override fun summarize(arguments: ValidatedArgs): String =
        "Open YouTube Music on ${ToolSummaryFormatter.quoted(arguments.string("query"))}"
}

/** `web.search`: hands a query to the browser, subject to the person's network policy. */
class WebSearchTool(private val apps: AppActions) : AgentTool {
    override val name = "web.search"
    override val description = "Search the web in the browser. Allowed only if the network policy permits it."
    override val spec = ToolSpec(
        parameters = listOf(ToolParam.Text("query", "What to search for", maxLength = MAX_QUERY)),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = setOf(Capability.WEB_SEARCH_HANDLER),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.EXTERNAL_APP,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(apps.search(arguments.string("query"), approved))

    override fun summarize(arguments: ValidatedArgs): String =
        "Hand the search ${ToolSummaryFormatter.quoted(arguments.string("query"))} to your browser"
}
