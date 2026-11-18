package com.personal.edgeagent.core.testing

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.recovery.ProcessIdentity
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRepository
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowRunStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** A named run of the app. A test makes a second one to play "the app started again". */
class FakeProcessIdentity(private val name: String) : ProcessIdentity {
    override fun id(): String = name
}

/** Workflows in memory with the same versioning rule as the Room repository. */
class InMemoryWorkflowRepository : WorkflowRepository {
    private val items = MutableStateFlow<Map<String, WorkflowDefinition>>(emptyMap())

    override fun observe(): Flow<List<WorkflowDefinition>> = items.map { it.values.sortedBy { w -> w.name } }

    override suspend fun find(id: String): WorkflowDefinition? = items.value[id]

    override suspend fun save(definition: WorkflowDefinition): AppResult<WorkflowDefinition> {
        val previous = items.value[definition.id]
        val next = if (previous == null || previous == definition) definition else definition.copy(
            version = previous.version + 1,
        )
        items.value += next.id to next
        return AppResult.Success(next)
    }

    override suspend fun delete(id: String) {
        items.value -= id
    }
}

class InMemoryWorkflowRunStore : WorkflowRunStore {
    private val items = MutableStateFlow<Map<String, WorkflowRun>>(emptyMap())

    override fun observe(limit: Int): Flow<List<WorkflowRun>> =
        items.map { it.values.sortedByDescending { run -> run.startedAtMillis }.take(limit) }

    override suspend fun find(runId: String): WorkflowRun? = items.value[runId]

    override suspend fun byStatus(status: WorkflowRunStatus): List<WorkflowRun> =
        items.value.values.filter { it.status == status }

    override suspend fun save(run: WorkflowRun) {
        items.value += run.runId to run
    }

    override suspend fun delete(runId: String) {
        items.value -= runId
    }
}

/** Records what a screen asked of the workflow manager and answers from lists the test sets up. */
class FakeWorkflowManager(initial: List<WorkflowDefinition> = emptyList()) :
    com.personal.edgeagent.domain.workflow.WorkflowManager {
    private val stored = MutableStateFlow(initial)
    private val history = MutableStateFlow<List<WorkflowRun>>(emptyList())
    val calls = mutableListOf<String>()
    var reviewItems: List<com.personal.edgeagent.domain.workflow.ReviewItem> = emptyList()
    var stepStates: List<com.personal.edgeagent.domain.workflow.StepState> = emptyList()
    var saveProblem: String? = null

    override val workflows: Flow<List<WorkflowDefinition>> get() = stored
    override val runs: Flow<List<WorkflowRun>> get() = history

    fun showRuns(runs: List<WorkflowRun>) {
        history.value = runs
    }

    override suspend fun save(definition: WorkflowDefinition): AppResult<WorkflowDefinition> {
        calls += "save ${definition.name}"
        val problem = saveProblem
        if (problem != null) return com.personal.edgeagent.core.common.failure(
            com.personal.edgeagent.core.common.AppError.InvalidArgument(problem),
        )
        stored.value = stored.value.filter { it.id != definition.id } + definition
        return AppResult.Success(definition)
    }

    override suspend fun delete(id: String) {
        calls += "delete $id"
        stored.value = stored.value.filter { it.id != id }
    }

    override suspend fun start(workflowId: String, background: Boolean): AppResult<String> {
        calls += if (background) "start $workflowId in the background" else "start $workflowId"
        return AppResult.Success("run-1")
    }

    override suspend fun cancel(runId: String) {
        calls += "cancel $runId"
    }

    override suspend fun dismiss(runId: String) {
        calls += "dismiss $runId"
    }

    override suspend fun steps(runId: String) = stepStates

    override suspend fun reviews() = reviewItems

    override suspend fun dismissReview(taskId: String) {
        calls += "dismissReview $taskId"
    }
}
