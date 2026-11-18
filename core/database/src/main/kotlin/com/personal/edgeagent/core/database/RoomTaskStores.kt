package com.personal.edgeagent.core.database

import android.database.sqlite.SQLiteConstraintException
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.map
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.state.AgentArtifact
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.ArtifactStore
import com.personal.edgeagent.domain.state.DomainEvent
import com.personal.edgeagent.domain.state.DomainEventCodec
import com.personal.edgeagent.domain.state.EventStore
import com.personal.edgeagent.domain.state.StoredEvent
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.state.TaskStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import com.personal.edgeagent.core.common.AppJson

/** Tasks in Room. The goal is private text and is stored encrypted. */
class RoomTaskStore(private val dao: TaskDao, private val cipher: FieldCipher) : TaskStore {
    override suspend fun upsert(task: AgentTask): AppResult<Unit> =
        cipher.encrypt(task.goal, goalContext(task.id)).map { sealed ->
            dao.upsert(
                TaskEntity(
                    task.id, task.planId, task.parentId, task.agentId, sealed, task.status.name,
                    task.createdAtMillis, task.updatedAtMillis, task.ownerProcess,
                ),
            )
        }

    override suspend fun find(id: String): AppResult<AgentTask?> {
        val row = dao.find(id) ?: return AppResult.Success(null)
        return open(row).map { it }
    }

    override suspend fun byPlan(planId: String): AppResult<List<AgentTask>> = openAll(dao.byPlan(planId))

    override suspend fun byStatus(status: TaskStatus): AppResult<List<AgentTask>> =
        openAll(dao.byStatus(status.name))

    private fun openAll(rows: List<TaskEntity>): AppResult<List<AgentTask>> {
        val opened = rows.map(::open)
        val failure = opened.firstOrNull { it is AppResult.Failure }
        return failure as? AppResult.Failure ?: AppResult.Success(opened.map { (it as AppResult.Success).value })
    }

    override suspend fun countsByStatus(): Map<TaskStatus, Int> =
        dao.countsByStatus().associate { TaskStatus.valueOf(it.status) to it.count }

    override suspend fun delete(id: String) = dao.delete(id)

    private fun open(row: TaskEntity): AppResult<AgentTask> =
        cipher.decrypt(row.encryptedGoal, goalContext(row.id)).map {
            AgentTask(
                row.id, row.planId, row.parentId, row.agentId, it, TaskStatus.valueOf(row.status),
                row.createdAtMillis, row.updatedAtMillis, row.ownerProcess,
            )
        }

    private fun goalContext(taskId: String) = "tasks.goal:$taskId"
}

/** Artifacts in Room. The content is encrypted; an artifact whose task does not exist is refused. */
class RoomArtifactStore(private val dao: ArtifactDao, private val cipher: FieldCipher) : ArtifactStore {
    override suspend fun insert(artifact: AgentArtifact): AppResult<Unit> =
        cipher.encrypt(artifact.content, context(artifact.id)).andThen { sealed ->
            try {
                dao.insert(
                    ArtifactEntity(
                        artifact.id, artifact.taskId, artifact.name, artifact.mimeType, sealed,
                        artifact.createdAtMillis,
                    ),
                )
                AppResult.Success(Unit)
            } catch (_: SQLiteConstraintException) {
                failure(AppError.InvalidArgument("Unknown task ${artifact.taskId}, or the artifact id is already used"))
            }
        }

    override suspend fun byTask(taskId: String): AppResult<List<AgentArtifact>> {
        val opened = dao.byTask(taskId).map(::open)
        val failure = opened.firstOrNull { it is AppResult.Failure }
        return failure as? AppResult.Failure ?: AppResult.Success(opened.map { (it as AppResult.Success).value })
    }

    private fun open(row: ArtifactEntity): AppResult<AgentArtifact> =
        cipher.decrypt(row.encryptedContent, context(row.id)).map {
            AgentArtifact(row.id, row.taskId, row.name, row.mimeType, it, row.createdAtMillis)
        }

    private fun context(artifactId: String) = "artifacts.content:$artifactId"
}

/** The event log in Room. Payloads hold identifiers only (see [DomainEvent]), so they are stored as plain JSON. */
class RoomEventStore(private val dao: EventDao) : EventStore {
    override suspend fun append(event: DomainEvent, atMillis: Long): StoredEvent {
        val row = EventEntity(atMillis = atMillis, type = event.type, payload = event.payload().toString())
        val sequence = dao.insert(row)
        return StoredEvent(sequence, atMillis, event)
    }

    override suspend fun recent(limit: Int): List<StoredEvent> = dao.recent(limit).mapNotNull(::toStored)

    override fun observeRecent(limit: Int): Flow<List<StoredEvent>> =
        dao.observeRecent(limit).map { rows -> rows.mapNotNull(::toStored) }

    private fun toStored(row: EventEntity): StoredEvent? {
        val payload: JsonObject = AppJson.instance.parseToJsonElement(row.payload).jsonObject
        return DomainEventCodec.decode(row.type, payload)?.let { StoredEvent(row.sequence, row.atMillis, it) }
    }
}
