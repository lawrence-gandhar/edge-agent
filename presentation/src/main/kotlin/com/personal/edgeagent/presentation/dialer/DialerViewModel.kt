package com.personal.edgeagent.presentation.dialer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionManager
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.telecom.CallAssistant
import com.personal.edgeagent.domain.telecom.CallController
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallPlacer
import com.personal.edgeagent.domain.telecom.CallScript
import com.personal.edgeagent.domain.telecom.CallState
import com.personal.edgeagent.domain.telecom.DialerRole
import com.personal.edgeagent.domain.telecom.SayRequest
import com.personal.edgeagent.domain.telecom.ScriptStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L
private const val MAX_DIGITS = 32

data class DialerUi(
    val digits: String = "",
    val calls: List<CallInfo> = emptyList(),
    val scripts: List<CallScript> = emptyList(),
    val roleAvailable: Boolean = true,
    val roleHeld: Boolean = false,
    val canCall: Boolean = false,
    val message: String? = null,
)

/** Pure digit editing for the pad (unit-tested). */
fun pressKey(digits: String, key: Char): String = if (digits.length >= MAX_DIGITS) digits else digits + key

fun backspace(digits: String): String = digits.dropLast(1)

/** What the person can do to a call. Each result is handed to [report], which shows a failure in plain words. */
class CallCommands(
    private val controller: CallController,
    private val assistant: CallAssistant,
    private val scope: CoroutineScope,
    private val report: (AppResult<Unit>) -> Unit,
) {
    fun answer(id: String) = report(controller.answer(id))

    fun answerWithScript(id: String, script: CallScript) {
        report(controller.answer(id))
        scope.launch { report(assistant.assist(id, SayRequest(scriptName = script.name))) }
    }

    fun decline(id: String) = report(controller.reject(id))

    fun hangUp(id: String) {
        assistant.stop()
        report(controller.hangUp(id))
    }

    fun hold(id: String, on: Boolean) = report(controller.hold(id, on))

    fun mute(on: Boolean) = report(controller.setMuted(on))

    fun speaker(on: Boolean) = report(controller.setSpeaker(on))
}

@HiltViewModel
class DialerViewModel @Inject constructor(
    private val placer: CallPlacer,
    controller: CallController,
    private val role: DialerRole,
    assistant: CallAssistant,
    private val permissions: PermissionManager,
    scripts: ScriptStore,
) : ViewModel() {
    private val digits = MutableStateFlow("")
    private val roleHeld = MutableStateFlow(role.isHeld())
    private val message = MutableStateFlow<String?>(null)

    val commands = CallCommands(controller, assistant, viewModelScope, ::report)

    val ui: StateFlow<DialerUi> = combine(
        digits,
        controller.calls,
        scripts.scripts,
        combine(roleHeld, permissions.statuses, message) { held, statuses, note ->
            Triple(held, statuses[AppPermission.CALL_PHONE] == PermissionStatus.GRANTED, note)
        },
    ) { typed, calls, saved, (held, canCall, note) ->
        DialerUi(
            digits = typed,
            calls = calls.filter { it.state != CallState.DISCONNECTED },
            scripts = saved,
            roleAvailable = role.isAvailable(),
            roleHeld = held,
            canCall = canCall,
            message = note,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), DialerUi())

    fun refresh() {
        roleHeld.value = role.isHeld()
        permissions.refresh()
    }

    /** An outside `ACTION_DIAL` only fills the pad; it never places a call (ADR-056). */
    fun prefill(number: String) {
        digits.value = number.filter { it.isDigit() || it in "+*#" }.take(MAX_DIGITS)
    }

    fun press(key: Char) = digits.update { pressKey(it, key) }

    fun backspace() = digits.update { backspace(it) }

    fun call() {
        val number = digits.value
        if (number.isNotBlank()) report(placer.place(number))
    }

    fun requestRole() = report(role.request())

    private fun report(result: AppResult<Unit>) {
        message.value = result.fold(onSuccess = { null }, onFailure = { it.message })
    }
}
