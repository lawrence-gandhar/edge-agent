package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.state.TaskStore
import com.personal.edgeagent.domain.workflow.ReviewItem
import com.personal.edgeagent.domain.workflow.StepState
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowRunStore
import com.personal.edgeagent.execution.engine.TaskStateMachine

private const val REVIEW_NOTE = "May already have happened; check it before running again"

/** What a person sees of a run after the fact: its steps, and the steps that wait for a decision. */
class RunReviews(private val tasks: TaskStore, private val runs: WorkflowRunStore) {
    suspend fun steps(runId: String): List<StepState> = planTasks(runId).map { it.toStep(runId) }

    suspend fun items(): List<ReviewItem> =
        tasks.byStatus(TaskStatus.NEEDS_REVIEW).getOrNull().orEmpty().map { ReviewItem(it.id, it.agentId, it.planId) }

    /** Closes a run that needed review, and the tasks that were waiting, as cancelled. Nothing is run again. */
    suspend fun dismissRun(runId: String) {
        val run = runs.find(runId)?.takeIf { it.status == WorkflowRunStatus.NEEDS_REVIEW } ?: return
        planTasks(runId).filter { it.status == TaskStatus.NEEDS_REVIEW }.forEach { close(it) }
        runs.save(run.copy(status = WorkflowRunStatus.CANCELLED, message = "Reviewed and closed"))
    }

    /** Closes one waiting step; the run it belongs to is closed too once no step of it still waits. */
    suspend fun dismissTask(taskId: String) {
        val task = tasks.find(taskId).getOrNull()?.takeIf { it.status == TaskStatus.NEEDS_REVIEW } ?: return
        close(task)
        if (planTasks(task.planId).none { it.status == TaskStatus.NEEDS_REVIEW }) dismissRun(task.planId)
    }

    private suspend fun planTasks(planId: String): List<AgentTask> = tasks.byPlan(planId).getOrNull().orEmpty()

    private suspend fun close(task: AgentTask) {
        TaskStateMachine.require(task.status, TaskStatus.CANCELLED)
        tasks.upsert(task.copy(status = TaskStatus.CANCELLED))
    }

    private fun AgentTask.toStep(runId: String) = StepState(
        stepId = id.removePrefix("$runId:"),
        agentId = agentId,
        status = status,
        note = if (status == TaskStatus.NEEDS_REVIEW) REVIEW_NOTE else null,
    )
}
