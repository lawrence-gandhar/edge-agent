package com.personal.edgeagent.background

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.personal.edgeagent.appupdate.UpdateAnnouncer
import com.personal.edgeagent.appupdate.UpdateCheckWorker
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.memory.MemoryManager
import com.personal.edgeagent.domain.recovery.Recovery
import com.personal.edgeagent.domain.resource.ActiveWork
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.workflow.WorkflowManager
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "BackgroundWork"

/** Stays under the 10 minutes the system gives one piece of work. */
private const val WORK_LIMIT_MILLIS = 9 * 60 * 1_000L
private const val START_WAIT_MILLIS = 15_000L
private const val QUIET_WAIT_MILLIS = 3_000L
const val KEY_WORKFLOW_ID = "workflowId"
const val KEY_OUTCOME = "outcome"

/** What a worker needs, looked up when it is created (after the app's graph exists), never before. */
class WorkerDependencies(
    val recovery: Recovery,
    val active: ActiveWork,
    val memory: MemoryManager,
    val workflows: WorkflowManager,
    val budgets: ResourceBudgets,
    val updates: UpdateAnnouncer,
)

/**
 * Finishes work a dead process left behind, without the screen. The recovery itself is the one from Phase 8; this
 * only keeps the process alive (the system holds it for as long as a worker runs) until the runs it resumed end.
 */
class RecoveryWorker(
    context: Context,
    params: WorkerParameters,
    private val recovery: Recovery,
    private val active: ActiveWork,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val report = recovery.recover()
        Log.i(TAG, "RecoveryWorker found ${report.tasksFound}, resumed ${report.resumedRuns} runs, " +
            "re-ran ${report.tasksRerun}, left ${report.tasksNeedingReview} for review")
        val resumed = report.resumedRuns + report.tasksRerun > 0
        // The app's own start-up recovery may have got there first, so work can already be starting even when this
        // call found nothing; either way the process is kept alive until it ends.
        if (workStarts(if (resumed) START_WAIT_MILLIS else QUIET_WAIT_MILLIS)) settle()
        val outcome = "resumed=${report.resumedRuns} review=${report.tasksNeedingReview}"
        return Result.success(workDataOf(KEY_OUTCOME to outcome))
    }

    private suspend fun workStarts(waitMillis: Long): Boolean =
        withTimeoutOrNull(waitMillis) { active.count.first { it > 0 } } != null

    private suspend fun settle() {
        withTimeoutOrNull(WORK_LIMIT_MILLIS) { active.count.first { it == 0 } }
        Log.i(TAG, "RecoveryWorker: the resumed work has ended")
    }
}

/** Runs one stored workflow as background work: it waits when the phone cannot afford it and yields to the person. */
class ScheduledWorkflowWorker(
    context: Context,
    params: WorkerParameters,
    private val workflows: WorkflowManager,
    private val budgets: ResourceBudgets,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_WORKFLOW_ID)
        return when {
            id == null -> Result.failure()
            !budgets.budget.value.allowBackgroundWork -> {
                val why = budgets.budget.value.reason
                Log.i(TAG, "ScheduledWorkflowWorker: the phone cannot afford scheduled work now ($why)")
                Result.retry()
            }
            else -> runWorkflow(id)
        }
    }

    private suspend fun runWorkflow(id: String): Result {
        val runId = (workflows.start(id, background = true) as? AppResult.Success)?.value ?: return Result.failure()
        val status = finished(runId)
        Log.i(TAG, "ScheduledWorkflowWorker: run $runId of $id ended as $status")
        return when (status) {
            WorkflowRunStatus.SUCCEEDED, WorkflowRunStatus.PARTIAL -> Result.success()
            null -> Result.retry()
            else -> Result.failure()
        }
    }

    /** The status the run ended with, or null if it did not end in time; a stopped worker stops its run. */
    private suspend fun finished(runId: String): WorkflowRunStatus? = try {
        withTimeoutOrNull(WORK_LIMIT_MILLIS) {
            workflows.runs.map { runs -> runs.firstOrNull { it.runId == runId }?.status }
                .first { it?.isFinished == true }
        }
    } catch (stopped: CancellationException) {
        workflows.cancel(runId)
        throw stopped
    }
}

/** Applies the retention policy: old conversation turns and history are removed, long-term memory is kept. */
class RetentionWorker(
    context: Context,
    params: WorkerParameters,
    private val memory: MemoryManager,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val removed = memory.applyRetention()
        Log.i(TAG, "RetentionWorker removed $removed items")
        return Result.success()
    }
}

/** Builds the workers with their dependencies; [dependencies] is read only when a worker is actually needed. */
class AgentWorkerFactory(private val dependencies: () -> WorkerDependencies) : WorkerFactory() {
    override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
        when (workerClassName) {
            RecoveryWorker::class.java.name ->
                dependencies().let { RecoveryWorker(appContext, workerParameters, it.recovery, it.active) }
            ScheduledWorkflowWorker::class.java.name ->
                dependencies().let { ScheduledWorkflowWorker(appContext, workerParameters, it.workflows, it.budgets) }
            RetentionWorker::class.java.name ->
                dependencies().let { RetentionWorker(appContext, workerParameters, it.memory) }
            UpdateCheckWorker::class.java.name ->
                dependencies().let { UpdateCheckWorker(appContext, workerParameters, it.updates) }
            else -> null
        }
}
