package com.personal.edgeagent.domain.memory

/**
 * The execution tier: finished tasks, their stored outputs, the event log and finished workflow runs. Work that is
 * still pending, running or waiting for a decision is never listed or deleted here. The audit log is not part of it:
 * it is append-only by design (docs/SECURITY_MODEL.md).
 */
interface ExecutionHistory {
    suspend fun entries(limit: Int): List<MemoryEntry>
    suspend fun delete(id: String)
    suspend fun deleteAll()
    suspend fun deleteOlderThan(cutoffMillis: Long): Int
    suspend fun count(): Int
    suspend fun sizeBytes(): Long
}

/** Gives freed space back to the file system after everything was deleted. */
fun interface DatabaseCompactor {
    suspend fun compact()
}
