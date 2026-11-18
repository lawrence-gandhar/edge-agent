package com.personal.edgeagent.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.workflow.WorkflowCodec
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRepository
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowRunStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A saved workflow. The steps may hold private text, so the whole definition is stored encrypted. */
@Entity(tableName = "workflows")
data class WorkflowEntity(
    @PrimaryKey val id: String,
    val name: String,
    val version: Int,
    val builtIn: Boolean,
    val encryptedDefinition: String,
    val updatedAtMillis: Long,
)

/** One run. It keeps its own encrypted copy of the definition, so editing a workflow never changes a past run. */
@Entity(tableName = "workflow_runs", indices = [Index("status")])
data class WorkflowRunEntity(
    @PrimaryKey val runId: String,
    val workflowId: String,
    val workflowName: String,
    val status: String,
    val ownerProcess: String,
    val startedAtMillis: Long,
    val finishedAtMillis: Long?,
    val message: String?,
    val encryptedDefinition: String,
)

@Dao
interface WorkflowDao {
    @Query("SELECT * FROM workflows ORDER BY builtIn DESC, name")
    fun observeAll(): Flow<List<WorkflowEntity>>

    @Query("SELECT * FROM workflows WHERE id = :id")
    suspend fun find(id: String): WorkflowEntity?

    @Upsert
    suspend fun upsert(entity: WorkflowEntity)

    @Query("DELETE FROM workflows WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface WorkflowRunDao {
    @Query("SELECT * FROM workflow_runs ORDER BY startedAtMillis DESC LIMIT :limit")
    fun observe(limit: Int): Flow<List<WorkflowRunEntity>>

    @Query("SELECT * FROM workflow_runs WHERE runId = :runId")
    suspend fun find(runId: String): WorkflowRunEntity?

    @Query("SELECT * FROM workflow_runs WHERE status = :status")
    suspend fun byStatus(status: String): List<WorkflowRunEntity>

    @Upsert
    suspend fun upsert(entity: WorkflowRunEntity)

    @Query("DELETE FROM workflow_runs WHERE runId = :runId")
    suspend fun delete(runId: String)

    @Query(
        "DELETE FROM workflow_runs WHERE status NOT IN ('RUNNING', 'INTERRUPTED', 'NEEDS_REVIEW') " +
            "AND startedAtMillis < :cutoff",
    )
    suspend fun deleteFinishedOlderThan(cutoff: Long): Int

    @Query("DELETE FROM workflow_runs WHERE status NOT IN ('RUNNING', 'INTERRUPTED', 'NEEDS_REVIEW')")
    suspend fun deleteAllFinished(): Int
}

private fun definitionContext(id: String) = "workflows.definition:$id"

private fun runContext(runId: String) = "workflow_runs.definition:$runId"

/** Workflows in Room. A stored copy that cannot be read (for example after the key was lost) is left out of lists. */
class RoomWorkflowRepository(
    private val dao: WorkflowDao,
    private val cipher: FieldCipher,
    private val time: TimeProvider,
) : WorkflowRepository {
    override fun observe(): Flow<List<WorkflowDefinition>> =
        dao.observeAll().map { rows -> rows.mapNotNull { open(it) } }

    override suspend fun find(id: String): WorkflowDefinition? = dao.find(id)?.let { open(it) }

    override suspend fun save(definition: WorkflowDefinition): AppResult<WorkflowDefinition> {
        val previous = find(definition.id)
        val next = if (previous == null || previous == definition) definition else definition.copy(
            version = previous.version + 1,
        )
        return cipher.encrypt(WorkflowCodec.encode(next), definitionContext(next.id)).andThen { sealed ->
            val now = time.now().toEpochMilli()
            dao.upsert(WorkflowEntity(next.id, next.name, next.version, next.builtIn, sealed, now))
            AppResult.Success(next)
        }
    }

    override suspend fun delete(id: String) = dao.delete(id)

    private fun open(row: WorkflowEntity): WorkflowDefinition? =
        (cipher.decrypt(row.encryptedDefinition, definitionContext(row.id)).andThen { WorkflowCodec.decode(it) }
            as? AppResult.Success)?.value
}

class RoomWorkflowRunStore(private val dao: WorkflowRunDao, private val cipher: FieldCipher) : WorkflowRunStore {
    override fun observe(limit: Int): Flow<List<WorkflowRun>> =
        dao.observe(limit).map { rows -> rows.mapNotNull { open(it) } }

    override suspend fun find(runId: String): WorkflowRun? = dao.find(runId)?.let { open(it) }

    override suspend fun byStatus(status: WorkflowRunStatus): List<WorkflowRun> =
        dao.byStatus(status.name).mapNotNull { open(it) }

    override suspend fun save(run: WorkflowRun) {
        val sealed = cipher.encrypt(WorkflowCodec.encode(run.definition), runContext(run.runId))
        if (sealed is AppResult.Success) dao.upsert(run.toEntity(sealed.value))
    }

    override suspend fun delete(runId: String) = dao.delete(runId)

    private fun open(row: WorkflowRunEntity): WorkflowRun? {
        val opened = cipher.decrypt(row.encryptedDefinition, runContext(row.runId)).andThen { WorkflowCodec.decode(it) }
        val definition = (opened as? AppResult.Success)?.value ?: return null
        return WorkflowRun(
            row.runId, row.workflowId, row.workflowName, WorkflowRunStatus.valueOf(row.status),
            row.startedAtMillis, row.finishedAtMillis, row.message, definition, row.ownerProcess,
        )
    }

    private fun WorkflowRun.toEntity(sealed: String) = WorkflowRunEntity(
        runId, workflowId, workflowName, status.name, ownerProcess, startedAtMillis, finishedAtMillis, message, sealed,
    )
}
