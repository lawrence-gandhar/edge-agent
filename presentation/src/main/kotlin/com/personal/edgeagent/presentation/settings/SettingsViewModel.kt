package com.personal.edgeagent.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.voice.WakeWordController
import com.personal.edgeagent.domain.voice.WakeWordStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    wakeWord: WakeWordController,
) : ViewModel() {
    val wakeStatus: StateFlow<WakeWordStatus> = wakeWord.status

    val settings: StateFlow<AppSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = AppSettings(),
    )

    fun setNetworkPolicy(policy: NetworkPolicy) {
        viewModelScope.launch { repository.update { it.copy(networkPolicy = policy) } }
    }

    fun setSpeakReplies(enabled: Boolean) {
        viewModelScope.launch { repository.update { it.copy(speakReplies = enabled) } }
    }

    fun setRunSpokenRequests(enabled: Boolean) {
        viewModelScope.launch { repository.update { it.copy(runSpokenRequests = enabled) } }
    }

    fun setSpeechSpeed(percent: Int) {
        viewModelScope.launch {
            repository.update { it.copy(speechSpeedPercent = percent.coerceIn(AppSettings.SPEED_RANGE)) }
        }
    }

    /** Only the consent screen calls this: switching on and agreeing are one act. */
    fun turnWakeWordOn() {
        viewModelScope.launch { repository.update { it.copy(wakeWordEnabled = true, wakeWordConsented = true) } }
    }

    fun turnWakeWordOff() {
        viewModelScope.launch { repository.update { it.copy(wakeWordEnabled = false, wakeWordConsented = false) } }
    }

    fun setWakeHours(from: Int, to: Int) {
        val hours = 0..AppSettings.HOURS_PER_DAY
        viewModelScope.launch {
            repository.update { it.copy(wakeWordFromHour = from.coerceIn(hours), wakeWordToHour = to.coerceIn(hours)) }
        }
    }

    fun setRecoverOnBoot(enabled: Boolean) {
        viewModelScope.launch { repository.update { it.copy(recoverOnBoot = enabled) } }
    }
}
