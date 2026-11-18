package com.personal.edgeagent.presentation.workflows

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.domain.agent.AgentManagement
import com.personal.edgeagent.domain.workflow.ReviewItem
import com.personal.edgeagent.domain.workflow.StepState
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowManager
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** An agent the editor offers for a step. */
data class AgentChoice(val id: String, val name: String)

/** What the person is doing on the screen besides reading: editing a draft, looking at a run, a message. */
data class Local(
    val editor: WorkflowDraft? = null,
    val expandedRun: String? = null,
    val message: String? = null,
)

data class WorkflowsUiState(
    val workflows: List<WorkflowDefinition> = emptyList(),
    val runs: List<WorkflowRun> = emptyList(),
    val reviews: List<ReviewItem> = emptyList(),
    val agents: List<AgentChoice> = emptyList(),
    val editor: WorkflowDraft? = null,
    val expandedRun: String? = null,
    val steps: List<StepState> = emptyList(),
    val message: String? = null,
)

/** The edits the person makes on screen (the form and which run is open); nothing here touches storage. */
class WorkflowEditing internal constructor(private val local: MutableStateFlow<Local>) {
    fun toggleRun(runId: String) = local.update { it.copy(expandedRun = if (it.expandedRun == runId) null else runId) }

    fun newWorkflow() = local.update { it.copy(editor = WorkflowDraft(), message = null) }

    fun edit(definition: WorkflowDefinition) =
        local.update { it.copy(editor = WorkflowDrafts.of(definition), message = null) }

    /** A built-in workflow cannot change, so the copy gets its own id and starts a new life at version 1. */
    fun duplicate(definition: WorkflowDefinition) = local.update {
        val copy = WorkflowDrafts.of(definition).copy(id = null, name = "${definition.name} (copy)", version = 1)
        it.copy(editor = copy, message = null)
    }

    fun change(draft: WorkflowDraft) = local.update { it.copy(editor = draft) }

    fun close() = local.update { it.copy(editor = null) }
}

private const val STOP_TIMEOUT_MILLIS = 5_000L
private const val REFRESH_MILLIS = 1_000L

/** What the Workflow Manager shows and does; every rule about a workflow lives in [WorkflowManager]. */
@HiltViewModel
class WorkflowsViewModel @Inject constructor(
    private val manager: WorkflowManager,
    agents: AgentManagement,
    private val ids: IdGenerator,
) : ViewModel() {
    private val local = MutableStateFlow(Local())
    val editing = WorkflowEditing(local)
    private val agentChoices = agents.agents.map { all ->
        all.map { AgentChoice(it.descriptor.id, it.descriptor.displayName) }
    }

    /** Runs and their steps change while the screen is open, so it looks again every second while one is running. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val beats: Flow<Int> = manager.runs.flatMapLatest { runs ->
        if (runs.any { it.status == WorkflowRunStatus.RUNNING }) ticker() else flowOf(0)
    }

    val state: StateFlow<WorkflowsUiState> =
        combine(manager.workflows, manager.runs, agentChoices, local, beats) { workflows, runs, choices, mine, _ ->
            WorkflowsUiState(
                workflows = workflows, runs = runs, agents = choices, editor = mine.editor,
                expandedRun = mine.expandedRun, message = mine.message,
            )
        }.map(::withDetails)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), WorkflowsUiState())

    private suspend fun withDetails(base: WorkflowsUiState): WorkflowsUiState = base.copy(
        reviews = manager.reviews(),
        steps = base.expandedRun?.let { manager.steps(it) }.orEmpty(),
    )

    fun run(workflowId: String) = launch {
        when (val started = manager.start(workflowId)) {
            is AppResult.Success -> say("Started")
            is AppResult.Failure -> say(started.error.message)
        }
    }

    fun cancel(runId: String) = launch { manager.cancel(runId) }

    fun dismiss(runId: String) = launch { manager.dismiss(runId) }

    fun dismissReview(taskId: String) = launch { manager.dismissReview(taskId) }

    fun delete(workflowId: String) = launch { manager.delete(workflowId) }

    fun save() = launch {
        val draft = local.value.editor ?: return@launch
        val built = WorkflowDrafts.toDefinition(draft) { ids.newId() }
        val definition = built.getOrElse { return@launch say(it.message.orEmpty()) }
        when (val saved = manager.save(definition)) {
            is AppResult.Success -> local.update { it.copy(editor = null, message = "Saved") }
            is AppResult.Failure -> say(saved.error.message)
        }
    }

    private fun say(text: String) = local.update { it.copy(message = text) }

    private fun ticker(): Flow<Int> = flow {
        var beat = 0
        while (true) {
            emit(beat++)
            delay(REFRESH_MILLIS)
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
