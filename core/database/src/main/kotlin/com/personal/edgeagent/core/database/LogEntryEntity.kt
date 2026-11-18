package com.personal.edgeagent.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogStatus
import java.time.Instant

@Entity(tableName = "log_entries", indices = [Index("timestampMillis")])
data class LogEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val status: String,
    val message: String,
    val taskId: String?,
    val agentId: String?,
    val parentTaskId: String?,
    val toolName: String?,
    val durationMillis: Long?,
    val error: String?,
    val modelName: String?,
    val tokenUsage: Int?,
    val approvalStatus: String?,
)

fun LogEntry.toEntity(): LogEntryEntity = LogEntryEntity(
    timestampMillis = timestamp.toEpochMilli(),
    status = status.name,
    message = message,
    taskId = taskId,
    agentId = agentId,
    parentTaskId = parentTaskId,
    toolName = toolName,
    durationMillis = durationMillis,
    error = error,
    modelName = modelName,
    tokenUsage = tokenUsage,
    approvalStatus = approvalStatus,
)

fun LogEntryEntity.toDomain(): LogEntry = LogEntry(
    timestamp = Instant.ofEpochMilli(timestampMillis),
    status = LogStatus.entries.firstOrNull { it.name == status } ?: LogStatus.INFO,
    message = message,
    taskId = taskId,
    agentId = agentId,
    parentTaskId = parentTaskId,
    toolName = toolName,
    durationMillis = durationMillis,
    error = error,
    modelName = modelName,
    tokenUsage = tokenUsage,
    approvalStatus = approvalStatus,
)
