package com.personal.edgeagent.presentation.resources

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.resource.ResourceStatus
import com.personal.edgeagent.domain.resource.ResourceStatusSource
import com.personal.edgeagent.domain.resource.ThermalLevel
import com.personal.edgeagent.presentation.components.SectionCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

const val RESOURCES_TITLE = "Phone resources"
private const val STOP_TIMEOUT_MILLIS = 5_000L
private const val MEGABYTES_IN_GIGABYTE = 1_024

/** What the card says, line by line, so the words are tested without a screen. */
data class ResourceLines(val lines: List<String>, val reason: String?)

object ResourceText {
    fun of(status: ResourceStatus): ResourceLines {
        val snapshot = status.snapshot
        val budget = status.budget
        val lines = listOf(
            "Heat: ${thermalWord(snapshot.thermal)}",
            "Battery: ${batteryWord(snapshot.batteryPercent, snapshot.charging)}",
            "Battery saver: ${if (snapshot.powerSave) "on" else "off"}",
            "Memory: ${memoryWord(snapshot.availableMemoryMegabytes, snapshot.lowMemory)}",
            "Allowed at once: ${budget.maxConcurrentAgents.limit()} agents, " +
                "${budget.maxConcurrentInference} model request" + if (budget.maxConcurrentInference == 1) "" else "s",
            "Scheduled work: ${if (budget.allowBackgroundWork) "runs" else "waits"}",
            "Model: ${if (budget.allowModelLoad) "may be loaded" else "not loaded for now"}",
        )
        return ResourceLines(lines, budget.reason)
    }

    private fun Int.limit() = if (this == Int.MAX_VALUE) "any number of" else toString()

    private fun thermalWord(level: ThermalLevel) = when (level) {
        ThermalLevel.NONE -> "normal"
        ThermalLevel.LIGHT -> "slightly warm"
        ThermalLevel.MODERATE -> "warm"
        ThermalLevel.SEVERE -> "hot"
        ThermalLevel.CRITICAL -> "very hot"
    }

    private fun batteryWord(percent: Int?, charging: Boolean) = when {
        percent == null -> "unknown"
        charging -> "$percent% (charging)"
        else -> "$percent%"
    }

    private fun memoryWord(available: Long?, low: Boolean) = when {
        low -> "low"
        available == null -> "fine"
        available >= MEGABYTES_IN_GIGABYTE -> "${available / MEGABYTES_IN_GIGABYTE} GB free"
        else -> "$available MB free"
    }
}

@HiltViewModel
class ResourceViewModel @Inject constructor(source: ResourceStatusSource) : ViewModel() {
    val lines: StateFlow<ResourceLines> = source.status.map(ResourceText::of).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = ResourceText.of(source.status.value),
    )
}

@Composable
fun ResourceCardRoute(viewModel: ResourceViewModel = hiltViewModel()) {
    ResourceCard(viewModel.lines.collectAsStateWithLifecycle().value)
}

@Composable
fun ResourceCard(state: ResourceLines) {
    SectionCard(title = RESOURCES_TITLE) {
        Column {
            state.lines.forEach { Text(it) }
            state.reason?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
