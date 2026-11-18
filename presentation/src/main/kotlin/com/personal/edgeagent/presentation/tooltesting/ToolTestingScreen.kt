package com.personal.edgeagent.presentation.tooltesting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.SettingsTarget
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

const val TOOL_RUN_APPROVED_LABEL = "Run approved action"
const val TOOL_OPEN_APPROVALS_LABEL = "Open Approval Centre"
const val TOOL_CANCEL_LABEL = "Cancel"
const val TOOL_LIST_TAG = "tool-list"
private val OUTPUT_MAX_HEIGHT = 220.dp
const val TOOL_DELAY_LABEL = "Run accessibility commands after 5 s (switch apps first)"

/** What the person can do about a call that is waiting for approval. */
data class WaitingActions(val onOpenApprovals: () -> Unit, val onRunApproved: () -> Unit, val onCancel: () -> Unit)

@Composable
fun ToolTestingRoute(
    onBack: () -> Unit,
    onOpenApprovals: () -> Unit,
    viewModel: ToolTestingViewModel = hiltViewModel(),
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    ToolTestingScreen(
        state = state,
        onBack = onBack,
        onRun = viewModel::run,
        onDelayed = viewModel::setDelayed,
        actions = WaitingActions(
            onOpenApprovals = onOpenApprovals,
            onRunApproved = viewModel::runApproved,
            onCancel = viewModel::cancelWaiting,
        ),
        onOpenSettings = viewModel::openSettings,
    )
}

@Composable
fun ToolTestingScreen(
    state: ToolTestingUiState,
    onBack: () -> Unit,
    onRun: (ToolCommand) -> Unit,
    onDelayed: (Boolean) -> Unit,
    actions: WaitingActions,
    onOpenSettings: (SettingsTarget) -> Unit,
) {
    ScreenScaffold(title = "Tool Testing", onBack = onBack) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Pinned above the controls so a result is always visible next to the button that produced it.
            OutputCard(state)
            state.waiting?.let { WaitingCard(it, actions) }
            DelayRow(state.delayed, onDelayed)
            LazyColumn(
                modifier = Modifier.weight(1f).testTag(TOOL_LIST_TAG),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { AccessibilityCard(onRun) { onOpenSettings(SettingsTarget.ACCESSIBILITY) } }
                item { AppActionsCard(onRun) }
                item { NotificationsCard(onRun) { onOpenSettings(SettingsTarget.NOTIFICATION_ACCESS) } }
                item { SystemCard(onRun) }
            }
        }
    }
}

@Composable
private fun OutputCard(state: ToolTestingUiState) {
    SectionCard(title = if (state.running) "Running..." else "Result") {
        Text(
            text = state.output,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.heightIn(max = OUTPUT_MAX_HEIGHT).verticalScroll(rememberScrollState()),
        )
    }
}

@Composable
private fun DelayRow(delayed: Boolean, onDelayed: (Boolean) -> Unit) {
    // The whole row is the control, so tapping the label toggles it as well as the switch itself.
    Row(
        modifier = Modifier.toggleable(value = delayed, role = Role.Switch, onValueChange = onDelayed),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Switch(checked = delayed, onCheckedChange = null)
        Text(TOOL_DELAY_LABEL)
    }
}

private fun ApprovalStatus?.explain(): String = when (this) {
    ApprovalStatus.PENDING -> "Waiting for you to decide in the Approval Centre."
    ApprovalStatus.APPROVED -> "Approved. Press \"$TOOL_RUN_APPROVED_LABEL\" to carry it out once."
    ApprovalStatus.DENIED -> "You denied this request. Nothing was done."
    ApprovalStatus.EXPIRED -> "The request expired. Run the test again."
    ApprovalStatus.CONSUMED -> "This approval was already used."
    null -> "The request is no longer known."
}

@Composable
private fun WaitingCard(waiting: WaitingForApproval, actions: WaitingActions) {
    SectionCard(title = "Needs your approval") {
        Text(waiting.status.explain())
        // Stacked, not in a row: three labelled buttons do not fit side by side on a phone, and the last one
        // (Cancel) was clipped off screen and untappable (found by the Compose test on the emulator).
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = actions.onOpenApprovals, modifier = Modifier.fillMaxWidth()) {
                Text(TOOL_OPEN_APPROVALS_LABEL)
            }
            Button(
                onClick = actions.onRunApproved,
                enabled = waiting.status == ApprovalStatus.APPROVED,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(TOOL_RUN_APPROVED_LABEL) }
            TextButton(onClick = actions.onCancel, modifier = Modifier.fillMaxWidth()) { Text(TOOL_CANCEL_LABEL) }
        }
    }
}
