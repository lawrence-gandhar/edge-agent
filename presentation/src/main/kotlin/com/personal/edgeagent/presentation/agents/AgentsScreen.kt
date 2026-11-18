package com.personal.edgeagent.presentation.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.agent.AdapterInfo
import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

const val AGENTS_TITLE = "Agent Management"
const val AGENTS_SAVE_PROMPT_LABEL = "Save prompt"
const val AGENTS_RESET_PROMPT_LABEL = "Use the default prompt"
const val AGENTS_PROMPT_LABEL = "Prompt"
const val AGENTS_TOOLS_LABEL = "Tools this agent may use"
const val AGENTS_NO_TOOLS_TEXT = "This agent uses no tools."
const val AGENTS_ADAPTER_LABEL = "Runs with"
const val AGENTS_DEFAULT_ADAPTER_LABEL = "Default"

/** The callbacks the screen needs; the route fills them from the view model. */
data class AgentsActions(
    val onEnabled: (String, Boolean) -> Unit,
    val onSavePrompt: (String, String?) -> Unit,
    val onToggleTool: (AgentSetting, String) -> Unit,
    val onConcurrency: (AgentSetting, Int) -> Unit,
    val onAdapter: (String, String?) -> Unit,
)

@Composable
fun AgentsRoute(onBack: () -> Unit, viewModel: AgentsViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val actions = AgentsActions(
        viewModel::setEnabled, viewModel::savePrompt, viewModel::toggleTool, viewModel::changeConcurrency,
        viewModel::chooseAdapter,
    )
    AgentsScreen(state, onBack, actions)
}

@Composable
fun AgentsScreen(state: AgentsUiState, onBack: () -> Unit, actions: AgentsActions) {
    ScreenScaffold(title = AGENTS_TITLE, onBack = onBack) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.agents.forEach { AgentCard(it, state.adapters, actions) }
        }
    }
}

@Composable
private fun AgentCard(setting: AgentSetting, adapters: List<AdapterInfo>, actions: AgentsActions) {
    val descriptor = setting.descriptor
    SectionCard(title = descriptor.displayName) {
        // The rest of the text lists the parameters the planner uses; that is for the model, not for the person.
        Text(descriptor.purpose.substringBefore(PARAMS_MARKER), style = MaterialTheme.typography.bodySmall)
        SwitchRow(
            label = "${descriptor.displayName} is on",
            checked = setting.config.enabled,
            onChange = { actions.onEnabled(descriptor.id, it) },
        )
        if (setting.config.enabled) {
            ToolChips(setting, actions)
            ConcurrencyRow(setting, actions)
            if (descriptor.usesInference) {
                PromptEditor(setting, actions)
                AdapterChoice(setting, adapters, actions)
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ToolChips(setting: AgentSetting, actions: AgentsActions) {
    val allowed = setting.descriptor.allowedTools.sorted()
    if (allowed.isEmpty()) return Text(AGENTS_NO_TOOLS_TEXT, style = MaterialTheme.typography.bodySmall)
    Text(AGENTS_TOOLS_LABEL, style = MaterialTheme.typography.labelLarge)
    allowed.chunked(CHIPS_PER_ROW).forEach { rowTools ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rowTools.forEach { tool ->
                FilterChip(
                    selected = tool in setting.tools,
                    onClick = { actions.onToggleTool(setting, tool) },
                    label = { Text(tool) },
                )
            }
        }
    }
}

@Composable
private fun ConcurrencyRow(setting: AgentSetting, actions: AgentsActions) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("At most ${setting.config.maxConcurrency} at a time", modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { actions.onConcurrency(setting, -1) }) { Text("Fewer") }
        OutlinedButton(onClick = { actions.onConcurrency(setting, 1) }) { Text("More") }
    }
}

@Composable
private fun PromptEditor(setting: AgentSetting, actions: AgentsActions) {
    val id = setting.descriptor.id
    var text by rememberSaveable(id, setting.config.promptOverride) { mutableStateOf(setting.prompt) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(AGENTS_PROMPT_LABEL) },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { actions.onSavePrompt(id, text) }) { Text(AGENTS_SAVE_PROMPT_LABEL) }
        TextButton(onClick = { actions.onSavePrompt(id, null) }) { Text(AGENTS_RESET_PROMPT_LABEL) }
    }
}

@Composable
private fun AdapterChoice(setting: AgentSetting, adapters: List<AdapterInfo>, actions: AgentsActions) {
    val id = setting.descriptor.id
    Text(AGENTS_ADAPTER_LABEL, style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = setting.config.adapterId == null,
            onClick = { actions.onAdapter(id, null) },
            label = { Text(AGENTS_DEFAULT_ADAPTER_LABEL) },
        )
        adapters.forEach { adapter ->
            FilterChip(
                selected = setting.config.adapterId == adapter.id,
                onClick = { actions.onAdapter(id, adapter.id) },
                enabled = adapter.usable,
                label = { Text(adapter.label) },
            )
        }
    }
    adapters.filter { !it.usable }.forEach {
        Text("${it.label}: ${it.note}", style = MaterialTheme.typography.bodySmall)
    }
}

private const val CHIPS_PER_ROW = 2
private const val PARAMS_MARKER = " Params:"
