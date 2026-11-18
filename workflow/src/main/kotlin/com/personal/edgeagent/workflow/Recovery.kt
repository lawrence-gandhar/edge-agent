package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.AppJson
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.recovery.ProcessIdentity
import com.personal.edgeagent.domain.recovery.Recovery
import kotlinx.coroutines.sync.withLock
import com.personal.edgeagent.domain.recovery.RecoveryAction
import com.personal.edgeagent.domain.recovery.RecoveryReport
import com.personal.edgeagent.domain.recovery.TaskRecoveryInput
import com.personal.edgeagent.domain.security.ToolJournal
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.ArtifactStore
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.state.TaskStore
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowRunStore
import com.personal.edgeagent.execution.engine.NodeRecorder
import com.personal.edgeagent.execution.engine.TaskStateMachine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * The pure decision table (docs/TASK_RECOVERY.md section 3). A task that was running when the process died is run
 * again only if nothing it did can have an effect twice. Any call to a tool that is not safe to repeat, whether it
 * finished, failed or was cut off, sends the task to the person: after a restart nobody can tell whether the effect
 * happened, and a new attempt would use a new key, so the journal could no longer refuse the duplicate.
 */
object RecoveryClassifier {
    fun classify(input: TaskRecoveryInput, effects: ToolEffects): RecoveryAction =
        if (input.calls.any { !effects.isIdempotent(it.toolName) }) {
            RecoveryAction.NEEDS_REVIEW
        } else {
            RecoveryAction.RERUN
        }
}

/** Tasks the database says are RUNNING but that were written by an earlier run of the app. */
class InterruptedTaskFinder(private val tasks: TaskStore, private val owner: ProcessIdentity) {
    suspend fun find(): List<AgentTask> =
        tasks.byStatus(TaskStatus.RUNNING).getOrNull().orEmpty().filter { it.ownerProcess != owner.id() }
}

/** Looks at the journal of one task and applies the decision table. */
class RecoveryDecider(private val journal: ToolJournal, private val effects: ToolEffects) {
    suspend fun decide(task: AgentTask): RecoveryAction =
        RecoveryClassifier.classify(TaskRecoveryInput(task.id, journal.callsOf(task.id)), effects)
}

/** Moves a task out of RUNNING the legal way: through INTERRUPTED, each step checked and written. */
class TaskMover(private val tasks: TaskStore, private val owner: ProcessIdentity) {
    suspend fun move(task: AgentTask, target: TaskStatus) {
        TaskStateMachine.require(TaskStatus.RUNNING, TaskStatus.INTERRUPTED)
        TaskStateMachine.require(TaskStatus.INTERRUPTED, target)
        tasks.upsert(task.copy(status = TaskStatus.INTERRUPTED, ownerProcess = owner.id()))
        tasks.upsert(task.copy(status = target, ownerProcess = owner.id()))
    }
}

/** What a restarted run is made of: which steps are final, which are with the person, or why it cannot go on. */
class ResumePlan(val completed: Map<String, NodeResult>, val reviewing: Set<String>, val problem: String?)

/** Rebuilds what a stopped workflow run had finished, from its task rows and the outputs stored with them. */
class ResumeBuilder(private val artifacts: ArtifactStore) {
    suspend fun build(runId: String, tasks: List<AgentTask>): ResumePlan {
        val completed = mutableMapOf<String, NodeResult>()
        for (task in tasks) {
            val nodeId = task.id.removePrefix("$runId:")
            val result = resultOf(task, nodeId) ?: continue
            val lost = result.status == NodeStatus.SUCCEEDED && result.output == null
            if (lost) return ResumePlan(emptyMap(), emptySet(), MISSING)
            completed[nodeId] = result
        }
        val reviewing = tasks.filter { it.status == TaskStatus.NEEDS_REVIEW }
            .map { it.id.removePrefix("$runId:") }.toSet()
        return ResumePlan(completed, reviewing, null)
    }

    /** The result a step already has, or null when it has to run (again). */
    private suspend fun resultOf(task: AgentTask, nodeId: String): NodeResult? = when (task.status) {
        TaskStatus.PENDING, TaskStatus.RUNNING, TaskStatus.INTERRUPTED -> null
        TaskStatus.NEEDS_REVIEW -> NodeResult(nodeId, NodeStatus.FAILED, message = REVIEW_MESSAGE)
        TaskStatus.SUCCEEDED -> NodeResult(nodeId, NodeStatus.SUCCEEDED, outputOf(task))
        else -> NodeResult(nodeId, task.status.toNodeStatus())
    }

    private suspend fun outputOf(task: AgentTask): JsonObject? {
        val stored = artifacts.byTask(task.id).getOrNull().orEmpty().firstOrNull { it.name == NodeRecorder.OUTPUT_NAME }
        return stored?.let { runCatching { AppJson.instance.parseToJsonElement(it.content).jsonObject }.getOrNull() }
    }

    private fun TaskStatus.toNodeStatus(): NodeStatus = when (this) {
        TaskStatus.FAILED -> NodeStatus.FAILED
        TaskStatus.SKIPPED -> NodeStatus.SKIPPED
        TaskStatus.TIMED_OUT -> NodeStatus.TIMED_OUT
        else -> NodeStatus.CANCELLED
    }

    private companion object {
        const val REVIEW_MESSAGE = "May already have happened; needs review"
        const val MISSING = "A finished step's output is missing"
    }
}

/** Picks a stopped workflow run up where it stopped. */
class RunResumer(
    private val tasks: TaskStore,
    private val runs: WorkflowRunStore,
    private val runner: WorkflowRunner,
    private val decider: RecoveryDecider,
    private val mover: TaskMover,
    private val builder: ResumeBuilder,
) {
    suspend fun resume(run: WorkflowRun): RecoveryReport {
        val running = planTasks(run.runId).filter { it.status == TaskStatus.RUNNING }
        val moved = running.map { task -> decider.decide(task).also { mover.move(task, it.target()) } }
        val plan = builder.build(run.runId, planTasks(run.runId))
        val compiled = WorkflowCompiler.compile(run.definition, run.runId).getOrNull()
        if (compiled == null || plan.problem != null) {
            runs.save(run.copy(status = WorkflowRunStatus.FAILED, message = plan.problem ?: "Could not be rebuilt"))
            return RecoveryReport.NONE
        }
        runner.resume(RunStart(run, compiled, plan.completed), plan.reviewing)
        return RecoveryReport(
            0, 1, moved.count { it == RecoveryAction.RERUN }, moved.count { it == RecoveryAction.NEEDS_REVIEW }, 0,
        )
    }

    private suspend fun planTasks(planId: String): List<AgentTask> = tasks.byPlan(planId).getOrNull().orEmpty()
}

private fun RecoveryAction.target(): TaskStatus =
    if (this == RecoveryAction.RERUN) TaskStatus.PENDING else TaskStatus.NEEDS_REVIEW

/** Requests that were not workflow runs cannot be rebuilt: they are closed, or handed to the person. */
class OrphanCloser(
    private val tasks: TaskStore,
    private val decider: RecoveryDecider,
    private val mover: TaskMover,
) {
    suspend fun close(orphans: List<AgentTask>): RecoveryReport {
        val review = orphans.count { closeOne(it) == RecoveryAction.NEEDS_REVIEW }
        orphans.map { it.planId }.toSet().forEach { cancelWaiting(it) }
        return RecoveryReport(0, 0, 0, review, orphans.size - review)
    }

    private suspend fun closeOne(task: AgentTask): RecoveryAction {
        val action = decider.decide(task)
        mover.move(task, if (action == RecoveryAction.NEEDS_REVIEW) TaskStatus.NEEDS_REVIEW else TaskStatus.FAILED)
        return action
    }

    private suspend fun cancelWaiting(planId: String) {
        tasks.byPlan(planId).getOrNull().orEmpty().filter { it.status == TaskStatus.PENDING }.forEach {
            TaskStateMachine.require(it.status, TaskStatus.CANCELLED)
            tasks.upsert(it.copy(status = TaskStatus.CANCELLED))
        }
    }
}

/**
 * Runs once when the app starts, after approvals that were waiting have been expired (their arguments may be stale).
 * Workflow runs are picked up where they stopped; a request that was running without a stored workflow is closed.
 */
class RecoveryCoordinator(
    private val finder: InterruptedTaskFinder,
    private val runs: WorkflowRunStore,
    private val resumer: RunResumer,
    private val closer: OrphanCloser,
    private val owner: ProcessIdentity,
) : Recovery {
    override suspend fun recover(): RecoveryReport {
        val interrupted = finder.find()
        val stopped = runs.byStatus(WorkflowRunStatus.RUNNING).filter { it.ownerProcess != owner.id() }
        val resumed = stopped.map { resumer.resume(it) }
        val orphans = interrupted.filter { task -> stopped.none { it.runId == task.planId } }
        val all = resumed + closer.close(orphans)
        return RecoveryReport(
            tasksFound = interrupted.size,
            resumedRuns = all.sumOf { it.resumedRuns },
            tasksRerun = all.sumOf { it.tasksRerun },
            tasksNeedingReview = all.sumOf { it.tasksNeedingReview },
            tasksAbandoned = all.sumOf { it.tasksAbandoned },
        )
    }
}

/**
 * Lets one recovery run at a time. The application starts recovery when the process starts and a worker may ask for it
 * at the same moment (after a restart of the phone); the second waits for the first and then finds nothing left to do.
 */
class SerialRecovery(private val delegate: Recovery) : Recovery {
    private val lock = kotlinx.coroutines.sync.Mutex()

    override suspend fun recover(): RecoveryReport = lock.withLock { delegate.recover() }
}

/** Puts the recovery pieces together; the app and the tests build it the same way. */
@Suppress("LongParameterList")
fun recoveryCoordinator(
    tasks: TaskStore,
    artifacts: ArtifactStore,
    journal: ToolJournal,
    runs: WorkflowRunStore,
    runner: WorkflowRunner,
    effects: ToolEffects,
    owner: ProcessIdentity,
): Recovery {
    val decider = RecoveryDecider(journal, effects)
    val mover = TaskMover(tasks, owner)
    val resumer = RunResumer(tasks, runs, runner, decider, mover, ResumeBuilder(artifacts))
    val closer = OrphanCloser(tasks, decider, mover)
    return SerialRecovery(RecoveryCoordinator(InterruptedTaskFinder(tasks, owner), runs, resumer, closer, owner))
}
