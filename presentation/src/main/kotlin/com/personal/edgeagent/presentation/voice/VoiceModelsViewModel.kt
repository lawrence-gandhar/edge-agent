package com.personal.edgeagent.presentation.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetDescriptor
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the screen shows. While [busy] is set the buttons are disabled; [checks] holds each bundle's last check. */
data class VoiceModelsUiState(
    val assets: List<VoiceAssetDescriptor> = emptyList(),
    val checks: Map<String, VoiceAssetCheck> = emptyMap(),
    val busy: String? = null,
    val message: String? = null,
)

@HiltViewModel
class VoiceModelsViewModel @Inject constructor(private val management: VoiceAssetManagement) : ViewModel() {
    private val transient = MutableStateFlow(VoiceModelsUiState())

    val state: StateFlow<VoiceModelsUiState> = combine(management.assets, transient) { assets, own ->
        own.copy(assets = assets)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), VoiceModelsUiState())

    fun importPicked(uri: String, displayName: String, kind: VoiceAssetKind) =
        work("Importing $displayName (unpacking and hashing)") {
            management.importFrom(uri, displayName, kind).fold({ "Imported ${it.displayName}" }, { it.message })
        }

    fun importFromAppFolder() = work("Looking in the voice-models folder") {
        management.importFromAppFolder().fold({ "Imported ${it.size} new voice model(s)" }, { it.message })
    }

    fun verify(asset: VoiceAssetDescriptor) = work("Verifying ${asset.displayName}") {
        val check = management.verify(asset.id)
        transient.update { it.copy(checks = it.checks + (asset.id to check)) }
        verifyMessage(asset, check)
    }

    fun delete(asset: VoiceAssetDescriptor) = work("Deleting ${asset.displayName}") {
        management.delete(asset.id)
        transient.update { it.copy(checks = it.checks - asset.id) }
        "Deleted ${asset.displayName}"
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

fun verifyMessage(asset: VoiceAssetDescriptor, check: VoiceAssetCheck): String = when (check) {
    VoiceAssetCheck.Verified -> "${asset.displayName} is intact"
    VoiceAssetCheck.Changed -> "${asset.displayName} has changed since it was imported"
    VoiceAssetCheck.Missing -> "${asset.displayName} is missing from the phone"
}
