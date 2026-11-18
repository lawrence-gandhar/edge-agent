package com.personal.edgeagent.domain.workflow

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.state.TaskStatus
import kotlinx.coroutines.flow.Flow

interface WorkflowRepository {
    fun observe(): Flow<List<WorkflowDefinition>>
    suspend fun find(id: String): WorkflowDefinition?

    /** Stores the definition; a changed one gets the next version. */
    suspend fun save(definition: WorkflowDefinition): AppResult<WorkflowDefinition>
    suspend fun delete(id: String)
}

interface WorkflowRunStore {
    fun observe(limit: Int): Flow<List<WorkflowRun>>
    suspend fun find(runId: String): WorkflowRun?
    suspend fun byStatus(status: WorkflowRunStatus): List<WorkflowRun>
    suspend fun save(run: WorkflowRun)
    suspend fun delete(runId: String)
}

/** Gives a plan for a saved workflow, by id or by name; this is how the Workflow agent runs one inside a request. */
interface WorkflowPlanSource {
    suspend fun planFor(nameOrId: String, planId: String): AppResult<ExecutionPlan>
}

/** A task whose action may already have happened: only the person can decide about it. */
data class ReviewItem(val taskId: String, val agentId: String, val planId: String)

/** What one step of a run looks like in the run's history. */
data class StepState(val stepId: String, val agentId: String, val status: TaskStatus, val note: String?)

/** What the Workflow Manager screen uses. */
interface WorkflowManager {
    val workflows: Flow<List<WorkflowDefinition>>
    val runs: Flow<List<WorkflowRun>>

    /** Checks the workflow (known agents, no cycle, conditions on dependencies) and stores it. */
    suspend fun save(definition: WorkflowDefinition): AppResult<WorkflowDefinition>
    suspend fun delete(id: String)

    /**
     * Starts a run in the background and returns its id at once. A run that [background] (started by a schedule, not
     * by a person) waits when the phone cannot afford it and goes after what a person asked for.
     */
    suspend fun start(workflowId: String, background: Boolean = false): AppResult<String>
    suspend fun cancel(runId: String)

    /** The person looked at a run that needed review: it is closed as cancelled and nothing is run again. */
    suspend fun dismiss(runId: String)
    suspend fun steps(runId: String): List<StepState>

    /** Tasks (of workflows or of a request) that were cut short by a restart after an action that may have happened. */
    suspend fun reviews(): List<ReviewItem>

    /** The person looked at a task that needed review: it is closed as cancelled and nothing is run again. */
    suspend fun dismissReview(taskId: String)
}
