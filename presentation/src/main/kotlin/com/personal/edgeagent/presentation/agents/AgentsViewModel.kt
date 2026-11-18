package com.personal.edgeagent.presentation.agents

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.agent.AdapterInfo
import com.personal.edgeagent.domain.agent.AgentManagement
import com.personal.edgeagent.domain.agent.AgentSetting
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AgentsUiState(
    val agents: List<AgentSetting> = emptyList(),
    val adapters: List<AdapterInfo> = emptyList(),
)

private const val STOP_TIMEOUT_MILLIS = 5_000L

/**
 * The tool selection after one chip is tapped. Null means "everything the agent is allowed", which is what the
 * store keeps when nothing is narrowed, so adding a tool to an agent later reaches it automatically.
 */
fun nextToolSelection(setting: AgentSetting, tool: String): Set<String>? {
    val allowed = setting.descriptor.allowedTools
    val next = if (tool in setting.tools) setting.tools - tool else setting.tools + tool
    return next.takeIf { it != allowed }
}

/** What Agent Management shows and changes. Every rule about what a setting may be lives in [AgentManagement]. */
@HiltViewModel
class AgentsViewModel @Inject constructor(private val management: AgentManagement) : ViewModel() {
    val state: StateFlow<AgentsUiState> = management.agents
        .map { AgentsUiState(it, management.adapters) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AgentsUiState())

    fun setEnabled(agentId: String, enabled: Boolean) = launch { management.setEnabled(agentId, enabled) }

    fun savePrompt(agentId: String, prompt: String?) = launch { management.setPrompt(agentId, prompt) }

    fun toggleTool(setting: AgentSetting, tool: String) =
        launch { management.setTools(setting.descriptor.id, nextToolSelection(setting, tool)) }

    fun changeConcurrency(setting: AgentSetting, delta: Int) =
        launch { management.setConcurrency(setting.descriptor.id, setting.config.maxConcurrency + delta) }

    fun chooseAdapter(agentId: String, adapterId: String?) = launch { management.setAdapter(agentId, adapterId) }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
