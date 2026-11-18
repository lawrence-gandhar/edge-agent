package com.personal.edgeagent.presentation.logs

import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogStatus
import java.time.Duration
import java.time.Instant

/** How far back the Logs screen looks. */
enum class LogWindow(val label: String, val span: Duration?) {
    ALL("All time", null),
    HOUR("Last hour", Duration.ofHours(1)),
    DAY("Last day", Duration.ofDays(1)),
}

/** What the person typed or chose; blank text means "any". Matching ignores case and is a plain substring. */
data class LogFilter(
    val status: LogStatus? = null,
    val agent: String = "",
    val tool: String = "",
    val task: String = "",
    val window: LogWindow = LogWindow.ALL,
) {
    val isActive: Boolean get() = this != LogFilter()

    fun matches(entry: LogEntry, now: Instant): Boolean =
        (status == null || entry.status == status) &&
            contains(entry.agentId, agent) && contains(entry.toolName, tool) && contains(entry.taskId, task) &&
            inWindow(entry, now)

    fun apply(entries: List<LogEntry>, now: Instant): List<LogEntry> = entries.filter { matches(it, now) }

    private fun inWindow(entry: LogEntry, now: Instant): Boolean =
        window.span?.let { !entry.timestamp.isBefore(now.minus(it)) } ?: true

    private fun contains(value: String?, wanted: String): Boolean =
        wanted.isBlank() || value?.contains(wanted.trim(), ignoreCase = true) == true
}
