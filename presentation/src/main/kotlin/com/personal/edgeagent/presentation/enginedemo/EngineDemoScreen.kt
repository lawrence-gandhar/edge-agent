package com.personal.edgeagent.presentation.enginedemo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.agent.ScenarioId
import com.personal.edgeagent.domain.agent.ScenarioReport
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

const val DEMO_CANCEL_LABEL = "Cancel the running scenario"
const val DEMO_MONITOR_LABEL = "Open Execution Monitor"
const val DEMO_NOT_RUN_TEXT = "Not run yet"

/** The callbacks the screen needs; the route fills them from the view model. */
data class EngineDemoActions(
    val onRun: (ScenarioId) -> Unit,
    val onCancel: () -> Unit,
    val onOpenMonitor: () -> Unit,
)

@Composable
fun EngineDemoRoute(onBack: () -> Unit, onOpenMonitor: () -> Unit, viewModel: EngineDemoViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    EngineDemoScreen(state, onBack, EngineDemoActions(viewModel::run, viewModel::cancel, onOpenMonitor))
}

@Composable
fun EngineDemoScreen(state: EngineDemoUiState, onBack: () -> Unit, actions: EngineDemoActions) {
    ScreenScaffold(title = "Engine Demo", onBack = onBack) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Controls(state, actions)
            ScenarioId.entries.forEach { ScenarioCard(it, state, actions.onRun) }
        }
    }
}

@Composable
private fun Controls(state: EngineDemoUiState, actions: EngineDemoActions) {
    SectionCard(title = "Scripted agents, no model") {
        Text(state.running?.let { "Running ${it.label}" } ?: "Pick a scenario. Each runs through the real engine.")
        state.message?.let { Text(it) }
        OutlinedButton(onClick = actions.onOpenMonitor) { Text(DEMO_MONITOR_LABEL) }
        if (state.running != null) OutlinedButton(onClick = actions.onCancel) { Text(DEMO_CANCEL_LABEL) }
    }
}

@Composable
private fun ScenarioCard(scenario: ScenarioId, state: EngineDemoUiState, onRun: (ScenarioId) -> Unit) {
    SectionCard(title = scenario.label) {
        Button(onClick = { onRun(scenario) }, enabled = state.running == null) { Text(runLabel(scenario)) }
        val report = state.reports[scenario]
        if (report == null) Text(DEMO_NOT_RUN_TEXT) else ReportLines(report)
    }
}

@Composable
private fun ReportLines(report: ScenarioReport) {
    Text((if (report.passed) "PASSED: " else "FAILED: ") + report.summary + " in ${report.wallMillis} ms")
    report.detail.forEach { Text(it) }
}

/** The button label for a scenario, e.g. "Run A". */
fun runLabel(scenario: ScenarioId): String = "Run " + scenario.label.substringBefore(' ')
