package com.personal.edgeagent.presentation.enginedemo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.agent.ScenarioId
import com.personal.edgeagent.domain.agent.ScenarioReport
import com.personal.edgeagent.domain.agent.ScenarioRunner
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class EngineDemoUiState(
    val running: ScenarioId? = null,
    val reports: Map<ScenarioId, ScenarioReport> = emptyMap(),
    val message: String? = null,
)

@HiltViewModel
class EngineDemoViewModel @Inject constructor(private val runner: ScenarioRunner) : ViewModel() {
    private val mutable = MutableStateFlow(EngineDemoUiState())
    private var job: Job? = null

    val state: StateFlow<EngineDemoUiState> get() = mutable

    fun run(scenario: ScenarioId) {
        if (mutable.value.running != null) return
        mutable.update { it.copy(running = scenario, message = null) }
        job = viewModelScope.launch {
            try {
                val report = runner.run(scenario)
                mutable.update { it.copy(running = null, reports = it.reports + (scenario to report)) }
            } catch (cancelled: CancellationException) {
                mutable.update { it.copy(running = null, message = "${scenario.label}: cancelled") }
                throw cancelled
            }
        }
    }

    /** Stops the scenario that is running; the engine cancels every step and the monitor shows them as cancelled. */
    fun cancel() {
        job?.cancel()
    }
}
