package com.personal.edgeagent.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.inference.ConnectionReport
import com.personal.edgeagent.domain.inference.InferenceModeController
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import com.personal.edgeagent.domain.inference.withRecent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

@HiltViewModel
class RemoteInferenceViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val controller: InferenceModeController,
) : ViewModel() {
    val remote: StateFlow<RemoteInferenceSettings> = repository.settings.map { it.remote }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = RemoteInferenceSettings(),
    )
    val report = MutableStateFlow<ConnectionReport?>(null)
    val testing = MutableStateFlow(false)

    /** Saves the addresses (trimmed; the agreement is kept but only counts for the same addresses), then tests them. */
    fun saveAndTest(edited: RemoteInferenceSettings) {
        viewModelScope.launch {
            testing.value = true
            repository.update { it.copy(remote = clean(edited).copy(consentedTo = it.remote.consentedTo)) }
            report.value = controller.test()
            testing.value = false
            controller.check()
        }
    }

    private fun clean(value: RemoteInferenceSettings) = value.copy(
        baseUrl = value.baseUrl.trim(),
        speechBaseUrl = value.speechBaseUrl.trim(),
        recentAddresses = value.recentAddresses.withRecent(value.baseUrl, value.speechBaseUrl),
        model = value.model.trim(),
        sttModel = value.sttModel.trim(),
        ttsModel = value.ttsModel.trim(),
        ttsVoice = value.ttsVoice.trim(),
        token = value.token.trim(),
    )
}
