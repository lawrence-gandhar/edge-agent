package com.personal.edgeagent.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** One shared-state value. The value is ciphertext; the version is plain so compare-and-set runs in SQL. */
@Entity(tableName = "shared_state", primaryKeys = ["scope", "key"])
data class SharedStateEntity(
    val scope: String,
    val key: String,
    val encryptedValue: String,
    val version: Long,
    val updatedBy: String,
    val updatedAtMillis: Long,
)

@Entity(tableName = "tasks", indices = [Index("planId", "status")])
data class TaskEntity(
    @PrimaryKey val id: String,
    val planId: String,
    val parentId: String?,
    val agentId: String,
    val encryptedGoal: String,
    val status: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val ownerProcess: String? = null,
)

/** An artifact always belongs to a task and is removed with it. */
@Entity(
    tableName = "artifacts",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("taskId")],
)
data class ArtifactEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val name: String,
    val mimeType: String,
    val encryptedContent: String,
    val createdAtMillis: Long,
)

/** The autoincrement sequence is the total order every reader sees. Payloads hold identifiers only. */
@Entity(tableName = "event_log")
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val atMillis: Long,
    val type: String,
    val payload: String,
)
