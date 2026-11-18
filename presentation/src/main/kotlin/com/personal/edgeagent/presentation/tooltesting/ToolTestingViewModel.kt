package com.personal.edgeagent.presentation.tooltesting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.domain.SettingsOpener
import com.personal.edgeagent.domain.SettingsTarget
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.tools.ToolResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

const val SWITCH_APPS_DELAY_MILLIS = 5_000L

/** A call that the pipeline parked until a person decides. [status] follows the request live. */
data class WaitingForApproval(
    val command: ToolCommand,
    val key: String,
    val approvalId: ApprovalId,
    val status: ApprovalStatus? = ApprovalStatus.PENDING,
)

data class ToolTestingUiState(
    val output: String = "Run a test to see its result here.",
    val running: Boolean = false,
    val delayed: Boolean = false,
    val waiting: WaitingForApproval? = null,
)

@HiltViewModel
class ToolTestingViewModel @Inject constructor(
    private val runner: ToolCommandRunner,
    private val approvals: ApprovalRequester,
    private val settingsOpener: SettingsOpener,
    private val ids: IdGenerator,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ToolTestingUiState())
    val state: StateFlow<ToolTestingUiState> get() = mutableState
    private var statusJob: Job? = null

    fun setDelayed(delayed: Boolean) = mutableState.update { it.copy(delayed = delayed) }

    fun run(command: ToolCommand) = launch(command, key = ids.newId(), approvalId = null)

    /** Retries the parked call with its approval; the pipeline spends the approval and runs the tool once. */
    fun runApproved() {
        val waiting = mutableState.value.waiting ?: return
        launch(waiting.command, waiting.key, waiting.approvalId)
    }

    fun cancelWaiting() {
        statusJob?.cancel()
        mutableState.update { it.copy(waiting = null, output = "Cancelled. Nothing was done.") }
    }

    fun openSettings(target: SettingsTarget) {
        settingsOpener.open(target)
    }

    private fun launch(command: ToolCommand, key: String, approvalId: ApprovalId?) {
        viewModelScope.launch {
            statusJob?.cancel()
            mutableState.update { it.copy(running = true) }
            if (mutableState.value.delayed && command.actsOnOtherApps) delay(SWITCH_APPS_DELAY_MILLIS)
            val result = runner.run(command, key, approvalId)
            mutableState.update { it.afterRun(command, key, result) }
            (result as? ToolResult.AwaitingApproval)?.let { follow(it.requestId) }
        }
    }

    private fun follow(id: ApprovalId) {
        statusJob = viewModelScope.launch {
            approvals.statusOf(id).collect { status ->
                mutableState.update { it.copy(waiting = it.waiting?.copy(status = status)) }
            }
        }
    }
}

private fun ToolTestingUiState.afterRun(command: ToolCommand, key: String, result: ToolResult): ToolTestingUiState =
    copy(
        running = false,
        output = result.describe(),
        waiting = (result as? ToolResult.AwaitingApproval)?.let { WaitingForApproval(command, key, it.requestId) },
    )
