package com.personal.edgeagent.domain.workflow

import com.personal.edgeagent.domain.agent.StepCondition
import kotlinx.serialization.json.JsonObject

/** One step of a workflow. [approvalCheckpoint] makes the person approve before the step runs. */
data class WorkflowStep(
    val stepId: String,
    val agentId: String,
    val dependsOn: Set<String> = emptySet(),
    val params: JsonObject = JsonObject(emptyMap()),
    val condition: StepCondition? = null,
    val approvalCheckpoint: Boolean = false,
    val timeoutMillis: Long = DEFAULT_STEP_TIMEOUT_MILLIS,
    val attempts: Int = 1,
) {
    companion object {
        const val DEFAULT_STEP_TIMEOUT_MILLIS = 60_000L
    }
}

/** A reusable template. A saved change gets the next [version]; a run keeps a copy of the version it started with. */
data class WorkflowDefinition(
    val id: String,
    val name: String,
    val description: String,
    val version: Int,
    val steps: List<WorkflowStep>,
    val builtIn: Boolean = false,
)

enum class WorkflowRunStatus {
    RUNNING,
    SUCCEEDED,
    PARTIAL,
    FAILED,
    CANCELLED,
    INTERRUPTED,
    NEEDS_REVIEW,
    ;

    val isFinished: Boolean get() = this != RUNNING && this != INTERRUPTED
}

/** One run of a workflow. Its id is also the id of the plan the engine runs, so tasks and runs line up. */
data class WorkflowRun(
    val runId: String,
    val workflowId: String,
    val workflowName: String,
    val status: WorkflowRunStatus,
    val startedAtMillis: Long,
    val finishedAtMillis: Long?,
    val message: String?,
    val definition: WorkflowDefinition,
    val ownerProcess: String,
)
