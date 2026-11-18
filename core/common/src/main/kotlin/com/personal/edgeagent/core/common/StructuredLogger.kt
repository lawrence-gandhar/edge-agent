package com.personal.edgeagent.core.common

import kotlinx.coroutines.flow.Flow
import java.time.Instant

enum class LogStatus { STARTED, SUCCEEDED, FAILED, DENIED, CANCELLED, INFO }

/**
 * One structured log record (spec section 18). Free-text payloads such as notification bodies must never be
 * placed in [message] or [error]; use the Redactor first.
 */
data class LogEntry(
    val timestamp: Instant,
    val status: LogStatus,
    val message: String,
    val taskId: String? = null,
    val agentId: String? = null,
    val parentTaskId: String? = null,
    val toolName: String? = null,
    val durationMillis: Long? = null,
    val error: String? = null,
    val modelName: String? = null,
    val tokenUsage: Int? = null,
    val approvalStatus: String? = null,
)

/** Write side of structured logging. The Room-backed implementation lives in :core:database. */
interface StructuredLogger {
    suspend fun log(entry: LogEntry)
}

/** Read side of structured logging: the Logs screen watches this, newest first. */
fun interface LogHistory {
    fun observeRecent(limit: Int): Flow<List<LogEntry>>
}
