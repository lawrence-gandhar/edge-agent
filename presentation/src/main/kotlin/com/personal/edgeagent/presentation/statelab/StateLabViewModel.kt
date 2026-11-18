package com.personal.edgeagent.presentation.statelab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.state.LiveState
import com.personal.edgeagent.domain.state.LiveStateSource
import com.personal.edgeagent.domain.state.StateLab
import com.personal.edgeagent.domain.state.StateScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L
private const val LAB_PLAN = "state-lab"
private const val LAB_LAST_REPORT_KEY = "last-report"

/** What the person typed, kept as text so a typo becomes a readable message instead of a crash. */
data class StateLabInput(val writers: String = "10", val increments: String = "100")

data class StateLabUiState(
    val input: StateLabInput = StateLabInput(),
    val running: Boolean = false,
    val message: String? = null,
    /** The last run saved in the database, shown even after the app was killed and restarted. */
    val saved: SavedRun? = null,
    val persistedEntries: Int = 0,
)

data class SavedRun(
    val writers: Int,
    val incrementsEach: Int,
    val expected: Long,
    val actual: Long,
    val gaveUp: Int,
    val conflicts: Int,
    val durationMillis: Long,
    val consistent: Boolean,
)

@HiltViewModel
class StateLabViewModel @Inject constructor(
    private val lab: StateLab,
    source: LiveStateSource,
) : ViewModel() {
    private val local = MutableStateFlow(StateLabUiState())

    val state: StateFlow<StateLabUiState> = combine(local, source.live) { current, live ->
        current.copy(saved = savedRunOf(live), persistedEntries = live.entries.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), StateLabUiState())

    fun setWriters(text: String) = local.update { it.copy(input = it.input.copy(writers = text)) }

    fun setIncrements(text: String) = local.update { it.copy(input = it.input.copy(increments = text)) }

    fun run() {
        val input = local.value.input
        val writers = input.writers.trim().toIntOrNull()
        val increments = input.increments.trim().toIntOrNull()
        if (writers == null || increments == null) {
            local.update { it.copy(message = "Writers and increments must be whole numbers") }
            return
        }
        viewModelScope.launch {
            local.update { it.copy(running = true, message = null) }
            val result = lab.run(writers, increments)
            local.update { it.copy(running = false, message = (result as? AppResult.Failure)?.error?.message) }
        }
    }
}

/** Reads the saved report out of the live state; null until a run has been saved. */
fun savedRunOf(live: LiveState): SavedRun? {
    val entry = live.entry(StateScope.Plan(LAB_PLAN), LAB_LAST_REPORT_KEY) ?: return null
    val json: JsonObject = entry.value.jsonObject
    return SavedRun(
        writers = json.getValue("writers").jsonPrimitive.int,
        incrementsEach = json.getValue("incrementsEach").jsonPrimitive.int,
        expected = json.getValue("expected").jsonPrimitive.long,
        actual = json.getValue("actual").jsonPrimitive.long,
        gaveUp = json.getValue("gaveUp").jsonPrimitive.int,
        conflicts = json.getValue("conflicts").jsonPrimitive.int,
        durationMillis = json.getValue("durationMillis").jsonPrimitive.long,
        consistent = json.getValue("consistent").jsonPrimitive.boolean,
    )
}
