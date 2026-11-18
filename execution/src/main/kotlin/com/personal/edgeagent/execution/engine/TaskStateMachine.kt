package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.domain.state.TaskStatus

/**
 * The one table of legal task transitions (docs/TASK_RECOVERY.md section 2). Every status write goes through
 * [require], so a bug that would skip a step of a task's life is caught where it happens instead of showing up as
 * wrong history later. Writing the status a task already has is allowed (the message or attempt count may change).
 */
object TaskStateMachine {
    private val terminal = emptySet<TaskStatus>()

    private val next: Map<TaskStatus, Set<TaskStatus>> = mapOf(
        TaskStatus.PENDING to setOf(
            TaskStatus.RUNNING, TaskStatus.SKIPPED, TaskStatus.CANCELLED, TaskStatus.FAILED, TaskStatus.TIMED_OUT,
        ),
        TaskStatus.RUNNING to setOf(
            TaskStatus.SUCCEEDED, TaskStatus.FAILED, TaskStatus.CANCELLED, TaskStatus.TIMED_OUT,
            TaskStatus.INTERRUPTED,
        ),
        TaskStatus.INTERRUPTED to setOf(TaskStatus.PENDING, TaskStatus.NEEDS_REVIEW, TaskStatus.FAILED),
        TaskStatus.NEEDS_REVIEW to setOf(TaskStatus.PENDING, TaskStatus.CANCELLED),
        TaskStatus.SUCCEEDED to terminal,
        TaskStatus.FAILED to terminal,
        TaskStatus.CANCELLED to terminal,
        TaskStatus.SKIPPED to terminal,
        TaskStatus.TIMED_OUT to terminal,
    )

    fun canMove(from: TaskStatus, to: TaskStatus): Boolean = from == to || to in next.getValue(from)

    fun require(from: TaskStatus, to: TaskStatus) {
        check(canMove(from, to)) { "A task cannot go from $from to $to" }
    }
}
