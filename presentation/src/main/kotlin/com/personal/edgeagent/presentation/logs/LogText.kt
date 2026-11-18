package com.personal.edgeagent.presentation.logs

import com.personal.edgeagent.core.common.LogEntry
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, HH:mm:ss", Locale.ENGLISH)

/** One log row as the person reads it. Pure, so the wording is unit tested. */
data class LogLine(val title: String, val details: String)

object LogText {
    fun of(entry: LogEntry, zone: ZoneId = ZoneId.systemDefault()): LogLine {
        val parts = listOfNotNull(
            CLOCK.format(entry.timestamp.atZone(zone)),
            entry.agentId?.let { "agent $it" },
            entry.toolName?.let { "tool $it" },
            entry.taskId?.let { "task $it" },
            entry.modelName?.let { "model $it" },
            entry.tokenUsage?.let { "about $it tokens" },
            entry.durationMillis?.let { "$it ms" },
            entry.approvalStatus?.let { "approval $it" },
            entry.error?.let { "error: $it" },
        )
        return LogLine(titleOf(entry), parts.joinToString(" · "))
    }

    private fun titleOf(entry: LogEntry): String =
        "${entry.status.name.lowercase().replaceFirstChar { it.uppercase() }}: ${entry.message}"

    fun count(shown: Int, total: Int, filtered: Boolean): String =
        if (filtered) "Showing $shown of $total entries" else "$total entries"
}
