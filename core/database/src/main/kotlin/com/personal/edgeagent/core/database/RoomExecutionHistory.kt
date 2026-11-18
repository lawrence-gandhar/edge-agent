package com.personal.edgeagent.core.database

import com.personal.edgeagent.domain.memory.ExecutionHistory
import com.personal.edgeagent.domain.memory.MemoryEntry
import com.personal.edgeagent.domain.memory.MemoryTier

/**
 * History kept for recovery, and the structured log the Logs screen reads: both age out and are deleted
 * together with this tier. Deleting a task removes its stored outputs with it (the artifact
 * rows cascade), so nothing is left behind.
 */
class RoomExecutionHistory(
    private val tasks: TaskDao,
    private val events: EventDao,
    private val runs: WorkflowRunDao,
    private val sharedState: SharedStateDao,
    private val logs: LogDao,
) : ExecutionHistory {
    override suspend fun entries(limit: Int): List<MemoryEntry> = tasks.finished(limit).map {
        val label = "${it.agentId} - ${it.status}"
        MemoryEntry(it.id, MemoryTier.EXECUTION, label, it.updatedAtMillis, it.encryptedGoal.length)
    }

    override suspend fun delete(id: String) = tasks.delete(id)

    override suspend fun deleteAll() {
        tasks.deleteAllFinished()
        runs.deleteAllFinished()
        events.deleteAll()
        sharedState.deleteAllPlanScoped()
        logs.deleteAll()
    }

    override suspend fun deleteOlderThan(cutoffMillis: Long): Int =
        tasks.deleteFinishedOlderThan(cutoffMillis) + runs.deleteFinishedOlderThan(cutoffMillis) +
            events.deleteOlderThan(cutoffMillis) + sharedState.deletePlanScopedOlderThan(cutoffMillis) +
            logs.deleteOlderThan(cutoffMillis)

    override suspend fun count(): Int = tasks.countFinished()

    override suspend fun sizeBytes(): Long = tasks.sizeFinished()
}

/** Rewrites the database file without the space freed by deletions, so removed text is not left lying in it. */
class RoomDatabaseCompactor(
    private val database: EdgeAgentDatabase,
    private val dispatchers: com.personal.edgeagent.core.common.DispatcherProvider,
) : com.personal.edgeagent.domain.memory.DatabaseCompactor {
    override suspend fun compact() {
        kotlinx.coroutines.withContext(dispatchers.io) { database.openHelper.writableDatabase.execSQL("VACUUM") }
    }
}
