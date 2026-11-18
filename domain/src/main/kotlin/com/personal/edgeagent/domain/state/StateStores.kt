package com.personal.edgeagent.domain.state

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonElement

/**
 * Persistence for shared state. [compareAndSet] is one atomic step: it changes the entry only if its stored version is
 * still [expectedVersion] (0 means "must not exist"), and returns the winner's new entry or the current one on a
 * conflict. Values are encrypted by the implementation; callers always see plain JSON.
 */
interface SharedStateStore {
    suspend fun read(scope: StateScope, key: String): AppResult<StateEntry?>

    suspend fun compareAndSet(
        scope: StateScope,
        key: String,
        expectedVersion: Long,
        value: JsonElement,
        updatedBy: String,
        nowMillis: Long,
    ): AppResult<CasResult>

    suspend fun all(): AppResult<List<StateEntry>>
}

/** Task goals are private text, so the implementation encrypts them; a failure to encrypt stores nothing. */
interface TaskStore {
    suspend fun upsert(task: AgentTask): AppResult<Unit>
    suspend fun find(id: String): AppResult<AgentTask?>
    suspend fun byPlan(planId: String): AppResult<List<AgentTask>>
    suspend fun byStatus(status: TaskStatus): AppResult<List<AgentTask>>
    suspend fun countsByStatus(): Map<TaskStatus, Int>
    suspend fun delete(id: String)
}

interface ArtifactStore {
    /** Fails if the task does not exist: an artifact always belongs to a task. */
    suspend fun insert(artifact: AgentArtifact): AppResult<Unit>
    suspend fun byTask(taskId: String): AppResult<List<AgentArtifact>>
}

interface EventStore {
    /** Appends and returns the stored form with its sequence number. */
    suspend fun append(event: DomainEvent, atMillis: Long): StoredEvent
    suspend fun recent(limit: Int): List<StoredEvent>
    fun observeRecent(limit: Int): Flow<List<StoredEvent>>
}
