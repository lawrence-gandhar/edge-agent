package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.state.TaskStore
import com.personal.edgeagent.domain.workflow.ReviewItem
import com.personal.edgeagent.domain.workflow.StepState
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowManager
import com.personal.edgeagent.domain.workflow.WorkflowRepository
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowRunStore
import com.personal.edgeagent.execution.engine.DagValidator
import kotlinx.coroutines.flow.Flow

private const val RUN_HISTORY_LIMIT = 30

/**
 * What the screens and the Workflow agent use. Saving checks a workflow as hard as running it would (a plan that
 * compiles and passes the engine's validator), so a stored workflow can always be started.
 */
class WorkflowService(
    private val repository: WorkflowRepository,
    private val runStore: WorkflowRunStore,
    private val runner: WorkflowRunner,
    private val validator: DagValidator,
    private val reviews: RunReviews,
) : WorkflowManager {
    override val workflows: Flow<List<WorkflowDefinition>> get() = repository.observe()

    override val runs: Flow<List<WorkflowRun>> get() = runStore.observe(RUN_HISTORY_LIMIT)

    override suspend fun save(definition: WorkflowDefinition): AppResult<WorkflowDefinition> {
        if (repository.find(definition.id)?.builtIn == true) {
            return failure(AppError.InvalidArgument("A built-in workflow cannot be changed; duplicate it first"))
        }
        val candidate = definition.copy(builtIn = false)
        val problem = problemWith(candidate)
        return if (problem != null) failure(AppError.InvalidArgument(problem)) else repository.save(candidate)
    }

    override suspend fun delete(id: String) {
        if (repository.find(id)?.builtIn != true) repository.delete(id)
    }

    override suspend fun start(workflowId: String, background: Boolean): AppResult<String> {
        val definition = repository.find(workflowId)
            ?: return failure(AppError.InvalidArgument("That workflow no longer exists"))
        val problem = problemWith(definition)
        return if (problem != null) failure(AppError.InvalidArgument(problem)) else runner.start(definition, background)
    }

    override suspend fun cancel(runId: String) = runner.cancel(runId)

    override suspend fun dismiss(runId: String) = reviews.dismissRun(runId)

    override suspend fun steps(runId: String): List<StepState> = reviews.steps(runId)

    override suspend fun reviews(): List<ReviewItem> = reviews.items()

    override suspend fun dismissReview(taskId: String) = reviews.dismissTask(taskId)

    private fun problemWith(definition: WorkflowDefinition): String? {
        val compiled = WorkflowCompiler.compile(definition, "check")
        return when (compiled) {
            is AppResult.Failure -> compiled.error.message
            is AppResult.Success -> validator.problem(compiled.value)
        }
    }
}
