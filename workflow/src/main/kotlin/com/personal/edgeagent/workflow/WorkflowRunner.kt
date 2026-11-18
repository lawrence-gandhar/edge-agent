package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.agent.ExecutionEngine
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.PlanResumer
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.recovery.ProcessIdentity
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowRunStore
import com.personal.edgeagent.execution.resource.PlanPriority
import com.personal.edgeagent.execution.resource.PlanPriorityElement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** What a run is started with: the plan to run, and (after a restart) the steps that already ended. */
class RunStart(val run: WorkflowRun, val plan: ExecutionPlan, val completed: Map<String, NodeResult> = emptyMap())

/**
 * Starts and watches workflow runs. It writes the run row, hands the compiled plan to the one engine, and records how
 * the run ended; the engine does the rest. A run is a coroutine in the application scope, so it outlives the screen
 * that started it (and a restart is dealt with by recovery, not here).
 */
class WorkflowRunner(
    private val engine: ExecutionEngine,
    private val resumer: PlanResumer,
    private val runs: WorkflowRunStore,
    private val owner: ProcessIdentity,
    private val time: TimeProvider,
    private val ids: IdGenerator,
    private val scope: CoroutineScope,
) {
    private val jobs = ConcurrentHashMap<String, Job>()

    /** Compiles and starts a run; the problem (as text) if the workflow cannot be compiled. */
    suspend fun start(definition: WorkflowDefinition, background: Boolean = false): AppResult<String> {
        val runId = ids.newId()
        val priority = if (background) PlanPriority.BACKGROUND else PlanPriority.USER_WORKFLOW
        return WorkflowCompiler.compile(definition, runId).andThenStart(definition, runId, priority)
    }

    /** Carries on a run after a restart; [reviewing] are the steps whose action may already have happened. */
    suspend fun resume(start: RunStart, reviewing: Set<String>) {
        val run = start.run.copy(status = WorkflowRunStatus.RUNNING, ownerProcess = owner.id(), message = null)
        runs.save(run)
        launch(run, PlanPriority.USER_WORKFLOW) {
            finishedWith(run, resumer.resume(start.plan, start.completed), reviewing)
        }
    }

    fun cancel(runId: String) {
        jobs[runId]?.cancel()
    }

    private suspend fun AppResult<ExecutionPlan>.andThenStart(
        definition: WorkflowDefinition,
        runId: String,
        priority: PlanPriority,
    ) =
        when (this) {
            is AppResult.Failure -> this
            is AppResult.Success -> {
                val run = newRun(definition, runId)
                runs.save(run)
                launch(run, priority) { finishedWith(run, engine.run(value), emptySet()) }
                AppResult.Success(runId)
            }
        }

    private fun newRun(definition: WorkflowDefinition, runId: String) = WorkflowRun(
        runId = runId,
        workflowId = definition.id,
        workflowName = definition.name,
        status = WorkflowRunStatus.RUNNING,
        startedAtMillis = time.now().toEpochMilli(),
        finishedAtMillis = null,
        message = null,
        definition = definition,
        ownerProcess = owner.id(),
    )

    private fun launch(run: WorkflowRun, priority: PlanPriority, body: suspend () -> Unit) {
        jobs[run.runId] = scope.launch(PlanPriorityElement(priority)) {
            try {
                body()
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { close(run, WorkflowRunStatus.CANCELLED, "Cancelled") }
                throw cancelled
            } finally {
                jobs.remove(run.runId)
            }
        }
    }

    private suspend fun finishedWith(run: WorkflowRun, result: PlanResult, reviewing: Set<String>) {
        val needsReview = reviewing.isNotEmpty() && result.status != PlanStatus.SUCCESS
        val status = if (needsReview) WorkflowRunStatus.NEEDS_REVIEW else statusOf(result.status)
        close(run, status, if (needsReview) reviewMessage(reviewing) else result.message)
    }

    private suspend fun close(run: WorkflowRun, status: WorkflowRunStatus, message: String?) {
        runs.save(run.copy(status = status, finishedAtMillis = time.now().toEpochMilli(), message = message))
    }

    private fun reviewMessage(reviewing: Set<String>) =
        "Step ${reviewing.sorted().joinToString()} may already have happened when the app stopped; check it before running again"

    private fun statusOf(status: PlanStatus): WorkflowRunStatus = when (status) {
        PlanStatus.SUCCESS -> WorkflowRunStatus.SUCCEEDED
        PlanStatus.PARTIAL_SUCCESS -> WorkflowRunStatus.PARTIAL
        PlanStatus.CANCELLED -> WorkflowRunStatus.CANCELLED
        PlanStatus.FAILED, PlanStatus.INVALID, PlanStatus.TIMED_OUT -> WorkflowRunStatus.FAILED
    }
}
