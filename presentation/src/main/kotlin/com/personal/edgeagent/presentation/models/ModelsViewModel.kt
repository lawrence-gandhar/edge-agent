package com.personal.edgeagent.presentation.models

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.models.LoadedModelInfo
import com.personal.edgeagent.domain.models.ModelDescriptor
import com.personal.edgeagent.domain.models.ModelManagement
import com.personal.edgeagent.domain.models.PromptAnswer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the screen shows. While [busy] is set the other buttons are disabled. */
data class ModelsUiState(
    val models: List<ModelDescriptor> = emptyList(),
    val loaded: LoadedModelInfo? = null,
    val busy: String? = null,
    val message: String? = null,
    val answer: PromptAnswer? = null,
)

@HiltViewModel
class ModelsViewModel @Inject constructor(private val management: ModelManagement) : ViewModel() {
    private val transient = MutableStateFlow(ModelsUiState())

    val state: StateFlow<ModelsUiState> =
        combine(management.models, management.loaded, transient) { models, loaded, own ->
            own.copy(models = models, loaded = loaded)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ModelsUiState())

    fun importPicked(uri: String, displayName: String) = work("Importing $displayName (hashing as it copies)") {
        management.importFrom(uri, displayName).fold({ "Imported ${it.displayName}" }, { it.message })
    }

    fun importFromAppFolder() = work("Looking in the models folder") {
        management.importFromAppFolder().fold({ "Imported ${it.size} new model file(s)" }, { it.message })
    }

    fun load(model: ModelDescriptor) = work("Loading ${model.displayName}") {
        management.load(model.id).fold({ "Loaded ${it.displayName} in ${it.loadMillis} ms" }, { it.message })
    }

    fun unload() = work("Unloading") {
        management.unload()
        "Model unloaded"
    }

    fun delete(model: ModelDescriptor) = work("Deleting ${model.displayName}") {
        management.delete(model.id)
        "Deleted ${model.displayName}"
    }

    fun ask(prompt: String) {
        if (transient.value.busy != null || prompt.isBlank()) return
        transient.update { it.copy(busy = "Asking the model", message = null, answer = null) }
        viewModelScope.launch {
            val result = management.ask(prompt)
            val failure = result.fold({ null }, { it.message })
            transient.update { it.copy(busy = null, answer = result.getOrNull(), message = failure) }
        }
    }

    private fun work(label: String, block: suspend () -> String) {
        if (transient.value.busy != null) return
        transient.update { it.copy(busy = label, message = null) }
        viewModelScope.launch {
            val message = block()
            transient.update { it.copy(busy = null, message = message) }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
