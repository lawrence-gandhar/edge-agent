package com.personal.edgeagent.presentation.tooltesting

/**
 * Every manual test the Tool Testing screen can run. Numeric inputs stay as raw text and are validated by the
 * runner, so a typo produces a readable error instead of a crash.
 */
sealed interface ToolCommand {
    /** True for commands that act on whatever app is in front, so the screen offers a delay to switch apps first. */
    val actsOnOtherApps: Boolean get() = false

    data object ReadScreen : ToolCommand {
        override val actsOnOtherApps: Boolean get() = true
    }

    data class Click(val query: String) : ToolCommand {
        override val actsOnOtherApps: Boolean get() = true
    }

    data class TypeText(val query: String, val text: String) : ToolCommand {
        override val actsOnOtherApps: Boolean get() = true
    }

    data class Global(val action: String) : ToolCommand {
        override val actsOnOtherApps: Boolean get() = true
    }

    data class OpenApp(val name: String) : ToolCommand
    data class DraftSms(val phone: String, val message: String) : ToolCommand
    data class SetAlarm(val hour: String, val minute: String, val label: String) : ToolCommand
    data class WebSearch(val query: String) : ToolCommand
    data class ReadNotifications(val count: String, val packageFilter: String) : ToolCommand
    data class ReplyNotification(val key: String, val text: String) : ToolCommand
    data class DismissNotification(val key: String) : ToolCommand
    data object DeviceStatus : ToolCommand
    data class SetVolume(val stream: String, val percent: String) : ToolCommand
    data class Flashlight(val on: Boolean) : ToolCommand
    data class OpenPanel(val panel: String) : ToolCommand
}

/** One tool call as the security pipeline sees it: a registered tool name and its raw arguments. */
data class ToolRequest(val toolName: String, val arguments: Map<String, Any?>)

/**
 * Maps screen input to a tool call. Numbers stay as the typed text: the pipeline's single argument validator
 * accepts "7" for a whole number and rejects "seven" with a readable message, so nothing is parsed here.
 */
fun ToolCommand.toRequest(): ToolRequest = when (this) {
    ToolCommand.ReadScreen -> ToolRequest("screen.read", emptyMap())
    is ToolCommand.Click -> ToolRequest("ui.click", mapOf("query" to query))
    is ToolCommand.TypeText -> ToolRequest("ui.input", mapOf("query" to query, "text" to text))
    is ToolCommand.Global -> ToolRequest("ui.global_action", mapOf("action" to action))
    else -> appRequest()
}

private fun ToolCommand.appRequest(): ToolRequest = when (this) {
    is ToolCommand.OpenApp -> ToolRequest("app.open", mapOf("name" to name))
    is ToolCommand.DraftSms -> ToolRequest("sms.draft", mapOf("phoneNumber" to phone, "message" to message))
    is ToolCommand.SetAlarm ->
        ToolRequest("alarm.set", withoutBlank(mapOf("hour" to hour, "minute" to minute, "label" to label)))
    is ToolCommand.WebSearch -> ToolRequest("web.search", mapOf("query" to query))
    is ToolCommand.ReadNotifications ->
        ToolRequest("notifications.read", withoutBlank(mapOf("count" to count, "packageFilter" to packageFilter)))
    is ToolCommand.ReplyNotification -> ToolRequest("notifications.reply", mapOf("key" to key, "text" to text))
    is ToolCommand.DismissNotification -> ToolRequest("notifications.dismiss", mapOf("key" to key))
    else -> systemRequest()
}

private fun ToolCommand.systemRequest(): ToolRequest = when (this) {
    ToolCommand.DeviceStatus -> ToolRequest("device.status", emptyMap())
    is ToolCommand.SetVolume -> ToolRequest("volume.set", mapOf("stream" to stream, "percent" to percent))
    is ToolCommand.Flashlight -> ToolRequest("flashlight.toggle", mapOf("enabled" to on))
    is ToolCommand.OpenPanel -> ToolRequest("settings.open", mapOf("panel" to panel))
    else -> error("Unmapped command $this")
}

/** Optional text fields that were left empty are left out, so the tool's own default applies. */
private fun withoutBlank(arguments: Map<String, String>): Map<String, Any?> =
    arguments.filterValues { it.isNotBlank() }
