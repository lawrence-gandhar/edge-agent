package com.personal.edgeagent.presentation.logs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.core.common.LogStatus
import com.personal.edgeagent.presentation.components.EmptyState
import com.personal.edgeagent.presentation.components.ListRow
import com.personal.edgeagent.presentation.components.ScreenScaffold

const val LOGS_TITLE = "Logs and Observability"
const val LOGS_AGENT_LABEL = "Agent contains"
const val LOGS_TOOL_LABEL = "Tool contains"
const val LOGS_TASK_LABEL = "Task contains"
const val LOGS_ANY_STATUS_LABEL = "Any status"
const val LOGS_CLEAR_LABEL = "Clear filters"
const val LOGS_EMPTY_TITLE = "No log entries"
const val LOGS_EMPTY_MESSAGE = "Nothing matches. Entries appear as agents, tools and models run."

/** What the screen can change; the route fills it from the view model. */
data class LogsActions(
    val onStatus: (LogStatus?) -> Unit,
    val onAgent: (String) -> Unit,
    val onTool: (String) -> Unit,
    val onTask: (String) -> Unit,
    val onWindow: (LogWindow) -> Unit,
    val onClear: () -> Unit,
)

@Composable
fun LogsRoute(onBack: () -> Unit, viewModel: LogsViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val actions = LogsActions(
        viewModel::status, viewModel::agent, viewModel::tool, viewModel::task, viewModel::window,
        viewModel::clearFilters,
    )
    LogsScreen(state, onBack, actions)
}

@Composable
fun LogsScreen(state: LogsUiState, onBack: () -> Unit, actions: LogsActions) {
    ScreenScaffold(title = LOGS_TITLE, onBack = onBack) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Filters(state.filter, actions) }
            item { Text(LogText.count(state.entries.size, state.total, state.filter.isActive)) }
            if (state.entries.isEmpty()) item { EmptyState(LOGS_EMPTY_TITLE, LOGS_EMPTY_MESSAGE) }
            items(state.entries) { entry ->
                val line = LogText.of(entry)
                ListRow(line.title, line.details)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(filter: LogFilter, actions: LogsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(filter.status == null, { actions.onStatus(null) }, { Text(LOGS_ANY_STATUS_LABEL) })
            LogStatus.entries.forEach { status ->
                FilterChip(filter.status == status, { actions.onStatus(status) }, { Text(status.name.lowercase()) })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LogWindow.entries.forEach { window ->
                FilterChip(filter.window == window, { actions.onWindow(window) }, { Text(window.label) })
            }
        }
        FilterField(LOGS_AGENT_LABEL, filter.agent, actions.onAgent)
        FilterField(LOGS_TOOL_LABEL, filter.tool, actions.onTool)
        FilterField(LOGS_TASK_LABEL, filter.task, actions.onTask)
        if (filter.isActive) TextButton(onClick = actions.onClear) { Text(LOGS_CLEAR_LABEL) }
    }
}

@Composable
private fun FilterField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
