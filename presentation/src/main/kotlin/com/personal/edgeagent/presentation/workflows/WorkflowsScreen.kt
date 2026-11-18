package com.personal.edgeagent.presentation.workflows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.workflow.ReviewItem
import com.personal.edgeagent.domain.workflow.StepState
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.presentation.components.EmptyState
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard
import com.personal.edgeagent.presentation.components.StatusChip

const val WORKFLOWS_TITLE = "Workflow Manager"
const val WORKFLOWS_NEW_LABEL = "New workflow"
const val WORKFLOWS_RUN_LABEL = "Run"
const val WORKFLOWS_EDIT_LABEL = "Edit"
const val WORKFLOWS_COPY_LABEL = "Duplicate"
const val WORKFLOWS_DELETE_LABEL = "Delete"
const val WORKFLOWS_CANCEL_LABEL = "Cancel run"
const val WORKFLOWS_DETAILS_LABEL = "Show steps"
const val WORKFLOWS_HIDE_LABEL = "Hide steps"
const val WORKFLOWS_CLOSE_LABEL = "Close it"
const val WORKFLOWS_REVIEW_TITLE = "Needs your review"
const val WORKFLOWS_RUNS_TITLE = "Recent runs"
const val WORKFLOWS_EMPTY_TITLE = "No workflows yet"

/** What the screen can do; the route fills it from the view model. */
data class WorkflowsActions(
    val onRun: (String) -> Unit,
    val onCancel: (String) -> Unit,
    val onDismiss: (String) -> Unit,
    val onDismissReview: (String) -> Unit,
    val onDelete: (String) -> Unit,
    val onToggleRun: (String) -> Unit,
    val onNew: () -> Unit,
    val onEdit: (WorkflowDefinition) -> Unit,
    val onDuplicate: (WorkflowDefinition) -> Unit,
    val editor: EditorActions,
)

@Composable
fun WorkflowsRoute(onBack: () -> Unit, viewModel: WorkflowsViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val actions = WorkflowsActions(
        viewModel::run, viewModel::cancel, viewModel::dismiss, viewModel::dismissReview, viewModel::delete,
        viewModel.editing::toggleRun, viewModel.editing::newWorkflow, viewModel.editing::edit,
        viewModel.editing::duplicate,
        EditorActions(viewModel.editing::change, viewModel::save, viewModel.editing::close),
    )
    WorkflowsScreen(state, onBack, actions)
}

@Composable
fun WorkflowsScreen(state: WorkflowsUiState, onBack: () -> Unit, actions: WorkflowsActions) {
    ScreenScaffold(title = WORKFLOWS_TITLE, onBack = onBack) { padding ->
        val editor = state.editor
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (editor != null) {
                WorkflowEditor(editor, state.agents, actions.editor)
            } else {
                Overview(state, actions)
            }
        }
    }
}

@Composable
private fun Overview(state: WorkflowsUiState, actions: WorkflowsActions) {
    if (state.reviews.isNotEmpty()) ReviewCard(state.reviews, actions)
    Button(onClick = actions.onNew) { Text(WORKFLOWS_NEW_LABEL) }
    if (state.workflows.isEmpty()) {
        EmptyState(WORKFLOWS_EMPTY_TITLE, "Create one, or wait while the built-in ones are set up.")
    }
    state.workflows.forEach { WorkflowCard(it, actions) }
    if (state.runs.isNotEmpty()) {
        Text(WORKFLOWS_RUNS_TITLE, style = MaterialTheme.typography.titleMedium)
        state.runs.forEach { RunCard(it, state, actions) }
    }
}

@Composable
private fun ReviewCard(reviews: List<ReviewItem>, actions: WorkflowsActions) {
    SectionCard(title = WORKFLOWS_REVIEW_TITLE) {
        Text(
            "The app stopped after these actions may already have happened. Nothing runs them again unless you do.",
            style = MaterialTheme.typography.bodySmall,
        )
        reviews.forEach { item ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("${item.agentId} (${item.taskId})", modifier = Modifier.weight(1f))
                TextButton(onClick = { actions.onDismissReview(item.taskId) }) { Text(WORKFLOWS_CLOSE_LABEL) }
            }
        }
    }
}

@Composable
private fun WorkflowCard(definition: WorkflowDefinition, actions: WorkflowsActions) {
    SectionCard(title = definition.name) {
        Text(definition.description, style = MaterialTheme.typography.bodySmall)
        val kind = if (definition.builtIn) "Built in" else "Version ${definition.version}"
        Text("${definition.steps.size} steps - $kind", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { actions.onRun(definition.id) }) { Text(WORKFLOWS_RUN_LABEL) }
            if (definition.builtIn) {
                OutlinedButton(onClick = { actions.onDuplicate(definition) }) { Text(WORKFLOWS_COPY_LABEL) }
            } else {
                OutlinedButton(onClick = { actions.onEdit(definition) }) { Text(WORKFLOWS_EDIT_LABEL) }
                TextButton(onClick = { actions.onDelete(definition.id) }) { Text(WORKFLOWS_DELETE_LABEL) }
            }
        }
    }
}

@Composable
private fun RunCard(run: WorkflowRun, state: WorkflowsUiState, actions: WorkflowsActions) {
    val open = state.expandedRun == run.runId
    SectionCard(title = run.workflowName) {
        StatusChip(run.status.label())
        run.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        RunButtons(run, open, actions)
        if (open) state.steps.forEach { StepLine(it) }
    }
}

@Composable
private fun RunButtons(run: WorkflowRun, open: Boolean, actions: WorkflowsActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { actions.onToggleRun(run.runId) }) {
            Text(if (open) WORKFLOWS_HIDE_LABEL else WORKFLOWS_DETAILS_LABEL)
        }
        when (run.status) {
            WorkflowRunStatus.RUNNING ->
                TextButton(onClick = { actions.onCancel(run.runId) }) { Text(WORKFLOWS_CANCEL_LABEL) }
            WorkflowRunStatus.NEEDS_REVIEW ->
                TextButton(onClick = { actions.onDismiss(run.runId) }) { Text(WORKFLOWS_CLOSE_LABEL) }
            else -> Unit
        }
    }
}

@Composable
private fun StepLine(step: StepState) {
    Column {
        val status = step.status.name.lowercase().replace('_', ' ')
        Text("${step.stepId}: $status", style = MaterialTheme.typography.bodyMedium)
        step.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** The words for a run's status, so the screen and its tests agree. */
fun WorkflowRunStatus.label(): String = when (this) {
    WorkflowRunStatus.RUNNING -> "Running"
    WorkflowRunStatus.SUCCEEDED -> "Finished"
    WorkflowRunStatus.PARTIAL -> "Finished, some steps did not run"
    WorkflowRunStatus.FAILED -> "Failed"
    WorkflowRunStatus.CANCELLED -> "Cancelled"
    WorkflowRunStatus.INTERRUPTED -> "Interrupted"
    WorkflowRunStatus.NEEDS_REVIEW -> "Needs your review"
}
