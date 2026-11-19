package com.personal.edgeagent.presentation.privacy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.inference.hostOf
import com.personal.edgeagent.domain.memory.MemoryManager
import com.personal.edgeagent.domain.models.ModelStore
import com.personal.edgeagent.domain.privacy.PrivacyInspector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

/** The Privacy Dashboard: reads facts, changes nothing (the network policy is changed in Settings). */
@HiltViewModel
class PrivacyViewModel @Inject constructor(
    inspector: PrivacyInspector,
    settings: SettingsRepository,
    memory: MemoryManager,
    models: ModelStore,
) : ViewModel() {
    private val facts = flow { emit(inspector.inspect()) }

    val report: StateFlow<PrivacyReport?> = combine(
        facts, settings.settings, memory.summaries, memory.retention, models.observeAll(),
    ) { facts, current, tiers, retention, imported ->
        val modelBytes = imported.sumOf { it.sizeBytes }
        val inputs = PrivacyInputs(
            facts, current.networkPolicy, tiers, retention, modelBytes,
            wakeWordOn = current.wakeWordEnabled && current.wakeWordConsented,
            serverHost = current.takeIf { it.inferenceMode == InferenceMode.REMOTE && it.remote.isConsented }
                ?.let { hostOf(it.remote.baseUrl) },
            updateHost = current.update.takeIf { it.isConsented }?.host,
        )
        PrivacyText.report(inputs)
    }.map<PrivacyReport, PrivacyReport?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)
}
