package com.personal.edgeagent.presentation.statelab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

const val LAB_WRITERS_LABEL = "Simulated agents (writers)"
const val LAB_INCREMENTS_LABEL = "Increments per agent"
const val LAB_RUN_LABEL = "Run simulation"
const val LAB_RUNNING_TEXT = "Running..."
const val LAB_NO_RUN_TEXT = "No run saved yet."

/** The callbacks the screen needs; the route fills them from the view model. */
data class StateLabActions(
    val onWriters: (String) -> Unit,
    val onIncrements: (String) -> Unit,
    val onRun: () -> Unit,
)

@Composable
fun StateLabRoute(onBack: () -> Unit, viewModel: StateLabViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    StateLabScreen(state, onBack, StateLabActions(viewModel::setWriters, viewModel::setIncrements, viewModel::run))
}

@Composable
fun StateLabScreen(state: StateLabUiState, onBack: () -> Unit, actions: StateLabActions) {
    ScreenScaffold(title = "State Lab", onBack = onBack) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard(title = "Simulated agents increment one shared counter") {
                LabField(LAB_WRITERS_LABEL, state.input.writers, actions.onWriters)
                LabField(LAB_INCREMENTS_LABEL, state.input.increments, actions.onIncrements)
                Button(onClick = actions.onRun, enabled = !state.running) {
                    Text(if (state.running) LAB_RUNNING_TEXT else LAB_RUN_LABEL)
                }
                state.message?.let { Text(it) }
            }
            SavedRunCard(state)
        }
    }
}

@Composable
private fun SavedRunCard(state: StateLabUiState) {
    SectionCard(title = "Saved in the database") {
        val saved = state.saved
        if (saved == null) {
            Text(LAB_NO_RUN_TEXT)
        } else {
            Text("${saved.writers} agents x ${saved.incrementsEach} increments")
            Text("Expected ${saved.expected}, stored ${saved.actual}")
            Text(if (saved.consistent) "Result: consistent, no update lost" else "Result: INCONSISTENT")
            Text("Gave up: ${saved.gaveUp}, lost races retried: ${saved.conflicts}, took ${saved.durationMillis} ms")
        }
        Text("Persisted entries: ${state.persistedEntries}")
    }
}

@Composable
private fun LabField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
}
