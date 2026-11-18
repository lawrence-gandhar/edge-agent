package com.personal.edgeagent.presentation.approvals

import com.personal.edgeagent.domain.security.ApprovalRequest
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.domain.security.RiskLevel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val SECONDS_PER_MINUTE = 60
private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

/** "1:42" while there is time left, "expired" afterwards. */
fun countdownText(expiresAtMillis: Long, nowMillis: Long): String {
    val seconds = (expiresAtMillis - nowMillis) / 1_000
    return if (seconds <= 0) "expired" else "%d:%02d".format(seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)
}

fun ApprovalRequest.countdown(nowMillis: Long): String = countdownText(expiresAt.toEpochMilli(), nowMillis)

fun RiskLevel.label(): String = name.lowercase().replaceFirstChar { it.uppercase() }

/** Only requests at or above HIGH need a deliberate second tap. */
fun ApprovalRequest.needsConfirmation(): Boolean = risk >= RiskLevel.HIGH

fun Instant.clockText(): String = TIME_FORMAT.format(this)

fun AuditEntry.line(): String = "${timestamp.clockText()}  $toolName  ${outcome.name.lowercase().replace('_', ' ')}"
