package com.personal.edgeagent.core.platform

/** Removes private free text (notification bodies, typed input, messages) before it reaches logs. */
object Redactor {
    fun redact(text: String?): String =
        if (text.isNullOrEmpty()) "" else "[redacted:${text.length} chars]"
}
