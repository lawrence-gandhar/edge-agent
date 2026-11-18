package com.personal.edgeagent.tools.registry

private const val MAX_VALUE_LENGTH = 80

/** Builds the readable one-line description shown when a person is asked to approve a call. */
object ToolSummaryFormatter {
    /** Fallback used when a tool does not describe itself: `tool.name(key = "value", ...)`. */
    fun generic(toolName: String, arguments: ValidatedArgs): String =
        arguments.toMap().entries.joinToString(prefix = "$toolName(", postfix = ")") { (key, value) ->
            "$key = ${shorten(value)}"
        }

    /** Quotes text and cuts long values so an approval prompt stays readable. */
    fun quoted(value: String): String = "\"${shorten(value)}\""

    private fun shorten(value: Any?): String {
        val text = value.toString()
        return if (text.length > MAX_VALUE_LENGTH) text.take(MAX_VALUE_LENGTH) + "..." else text
    }
}
