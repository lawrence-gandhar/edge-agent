package com.personal.edgeagent.presentation.connection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.inference.ConnectionState
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.inference.InferenceModeController
import com.personal.edgeagent.domain.inference.SwitchResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the connection chip's sheet needs beyond the connection itself. */
data class ConnectionUi(
    /** The host the person is being asked to agree to send data to, or null. */
    val askingConsentFor: String? = null,
    /** Why a switch was refused, or null. */
    val message: String? = null,
)

@HiltViewModel
class ConnectionViewModel @Inject constructor(private val controller: InferenceModeController) : ViewModel() {
    val connection: StateFlow<ConnectionState> = controller.state
    private val ui = MutableStateFlow(ConnectionUi())
    val extra: StateFlow<ConnectionUi> = ui

    fun select(mode: InferenceMode) {
        viewModelScope.launch { handle(controller.switchTo(mode)) }
    }

    /** The person agreed in the consent dialog: remember it for these addresses and finish the switch. */
    fun agree() {
        viewModelScope.launch {
            controller.grantConsent()
            ui.value = ConnectionUi()
            handle(controller.switchTo(InferenceMode.REMOTE))
        }
    }

    fun decline() {
        ui.value = ConnectionUi()
    }

    fun recheck() {
        viewModelScope.launch { controller.check() }
    }

    private fun handle(result: SwitchResult) {
        ui.value = when (result) {
            SwitchResult.Switched -> ConnectionUi()
            is SwitchResult.NeedsConsent -> ConnectionUi(askingConsentFor = result.host)
            is SwitchResult.Refused -> ConnectionUi(message = result.reason)
        }
    }
}
