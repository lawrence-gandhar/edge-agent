package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.AccessibilityAutomation
import com.personal.edgeagent.domain.tools.GlobalAction
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.STANDARD_TOOL_TIMEOUT
import com.personal.edgeagent.tools.registry.ToolParam
import com.personal.edgeagent.tools.registry.ToolResultMapper
import com.personal.edgeagent.tools.registry.ToolSpec
import com.personal.edgeagent.tools.registry.ToolSummaryFormatter
import com.personal.edgeagent.tools.registry.ValidatedArgs

private const val MAX_QUERY = 200
private const val MAX_TEXT = 2_000
private val NEEDS_ACCESSIBILITY = setOf(Capability.ACCESSIBILITY)

/** `screen.read`: the visible UI of the foreground app as compact JSON. */
class ScreenReadTool(private val automation: AccessibilityAutomation) : AgentTool {
    override val name = "screen.read"
    override val description = "Read the visible UI of the app in the foreground as compact JSON."
    override val spec = ToolSpec(
        parameters = emptyList(),
        baseRisk = RiskLevel.LOW,
        requiredCapabilities = NEEDS_ACCESSIBILITY,
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.NONE,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromJsonText(automation.readScreen())
}

/**
 * `ui.click`: taps a control by its text, description or id. The risk starts at MEDIUM and rises when the label is
 * a sensitive word; the facade checks the label of the control it actually matched as well.
 */
class UiClickTool(private val automation: AccessibilityAutomation) : AgentTool {
    override val name = "ui.click"
    override val description = "Tap the control whose text, description or id matches the query."
    override val spec = ToolSpec(
        parameters = listOf(
            ToolParam.Text("query", "Text, description or id of the control", maxLength = MAX_QUERY, isTarget = true),
            ToolParam.Flag("first", "True to tap the first match when several controls match", required = false),
            ToolParam.Flag("wholeWord", "True to match the query only as a whole word", required = false),
            ToolParam.Text("avoid", "Skip controls with this text", required = false, maxLength = MAX_QUERY),
        ),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = NEEDS_ACCESSIBILITY,
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = false,
        sideEffect = SideEffect.LOCAL_UI,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(
            automation.click(
                arguments.string("query"),
                approved,
                arguments.booleanOrNull("first") == true,
                arguments.stringOrNull("avoid"),
                arguments.booleanOrNull("wholeWord") == true,
            ),
        )

    override fun summarize(arguments: ValidatedArgs): String =
        "Click ${ToolSummaryFormatter.quoted(arguments.string("query"))} in the app that is currently open"
}

/** `ui.input`: types text into the field matched by the query. */
class UiInputTool(private val automation: AccessibilityAutomation) : AgentTool {
    override val name = "ui.input"
    override val description = "Type text into the editable field matched by the query."
    override val spec = ToolSpec(
        parameters = listOf(
            ToolParam.Text("query", "Text, description or id of the field", maxLength = MAX_QUERY),
            ToolParam.Text("text", "The text to type", maxLength = MAX_TEXT),
        ),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = NEEDS_ACCESSIBILITY,
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = false,
        sideEffect = SideEffect.LOCAL_UI,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(automation.typeText(arguments.string("query"), arguments.string("text")))

    override fun summarize(arguments: ValidatedArgs): String =
        "Type ${ToolSummaryFormatter.quoted(arguments.string("text"))} into ${arguments.string("query")}"
}

/** `ui.global_action`: back, home, recents or scrolling. */
class UiGlobalActionTool(private val automation: AccessibilityAutomation) : AgentTool {
    override val name = "ui.global_action"
    override val description = "Press back, home or recents, or scroll the main list forward or backward."
    override val spec = ToolSpec(
        parameters = listOf(
            ToolParam.Choice("action", "Which action", GlobalAction.entries.map { it.name.lowercase() }),
        ),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = NEEDS_ACCESSIBILITY,
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = false,
        sideEffect = SideEffect.LOCAL_UI,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(automation.globalAction(arguments.string("action")))
}
