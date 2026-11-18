package com.personal.edgeagent.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.BatteryReader
import com.personal.edgeagent.domain.BatteryStatus
import com.personal.edgeagent.domain.CapabilitySnapshot
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.DeviceCapabilityManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CapabilityUi(val name: String, val available: Boolean, val detail: String)

data class DashboardUiState(
    val capabilities: List<CapabilityUi>,
    val battery: BatteryStatus?,
) {
    val availableCount: Int get() = capabilities.count { it.available }
    val localOnly: Boolean get() = true
}

private const val STOP_TIMEOUT_MILLIS = 5_000L

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val capabilityManager: DeviceCapabilityManager,
    private val batteryReader: BatteryReader,
) : ViewModel() {
    private val battery = MutableStateFlow(batteryReader.read())

    val state: StateFlow<DashboardUiState> = combine(capabilityManager.snapshot, battery, ::toDashboardState)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = toDashboardState(capabilityManager.snapshot.value, battery.value),
        )

    /** Re-reads capabilities and battery. Called on resume instead of polling. */
    fun refresh() {
        battery.value = batteryReader.read()
        viewModelScope.launch { capabilityManager.refresh() }
    }
}

/** Pure mapping so it can be unit-tested without Android. */
fun toDashboardState(snapshot: CapabilitySnapshot, battery: BatteryStatus?): DashboardUiState =
    DashboardUiState(
        capabilities = snapshot.states.entries
            .sortedBy { it.key.ordinal }
            .map { (capability, state) -> CapabilityUi(capability.displayName(), state.isAvailable(), state.detail()) },
        battery = battery,
    )

private fun CapabilityState.isAvailable(): Boolean = this == CapabilityState.Available

private fun CapabilityState.detail(): String = when (this) {
    CapabilityState.Available -> "Available"
    is CapabilityState.Unavailable -> reason
    is CapabilityState.NeedsUserAction -> "Needs setup in Settings"
}

private val ACRONYMS = setOf("sms", "api", "stt", "tts")

/** "SMS_HANDLER" -> "SMS handler"; only the first word is capitalised, acronyms are upper-cased. */
internal fun Enum<*>.displayName(): String {
    val words = name.lowercase().split('_').map { if (it in ACRONYMS) it.uppercase() else it }
    return words.joinToString(" ").replaceFirstChar { it.uppercase() }
}
