package com.personal.edgeagent.presentation.approvals

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.security.ApprovalRequest
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.presentation.components.EmptyState
import com.personal.edgeagent.presentation.components.ListRow
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SecureScreen
import com.personal.edgeagent.presentation.components.SectionCard
import com.personal.edgeagent.presentation.components.StatusChip

const val APPROVE_LABEL = "Approve"
const val DENY_LABEL = "Deny"
const val CONFIRM_LABEL = "Yes, approve"
const val BACK_TO_REVIEW_LABEL = "Not yet"
const val ALWAYS_LABEL = "Always allow this"
const val FORGET_LABEL = "Remove"
const val TAB_PENDING = "Pending"
const val TAB_HISTORY = "History"
const val TAB_AUDIT = "Audit log"
const val TAB_ALWAYS = "Always allowed"
const val DETAILS_LABEL = "Show details"
const val HIDE_DETAILS_LABEL = "Hide details"
const val APPROVAL_LIST_TAG = "approval-list"

/** The decisions a person can make on a request. Only this screen is given them. */
data class ApprovalActions(
    val onApprove: (ApprovalRequest) -> Unit,
    val onDeny: (ApprovalRequest) -> Unit,
    val onApproveAlways: (ApprovalRequest) -> Unit = {},
    val onForget: (String) -> Unit = {},
)

@Composable
fun ApprovalsRoute(onBack: () -> Unit, viewModel: ApprovalViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    StepAsideWhenDecided(hasPending = state.pending.isNotEmpty())
    ApprovalsScreen(
        state, onBack,
        ApprovalActions(viewModel::approve, viewModel::deny, viewModel::approveAlways, viewModel::forget),
    )
}

@Composable
fun ApprovalsScreen(state: ApprovalsUiState, onBack: () -> Unit, actions: ApprovalActions) {
    SecureScreen()
    var tab by rememberSaveable { mutableStateOf(0) }
    ScreenScaffold(title = "Approval Centre", onBack = onBack) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                listOf(TAB_PENDING, TAB_HISTORY, TAB_AUDIT, TAB_ALWAYS).forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
                }
            }
            state.message?.let { Text(it, modifier = Modifier.padding(16.dp)) }
            when (tab) {
                0 -> PendingList(state, actions)
                1 -> HistoryList(state.history)
                2 -> AuditList(state.audit)
                else -> AlwaysList(state.remembered, actions.onForget)
            }
        }
    }
}

@Composable
private fun PendingList(state: ApprovalsUiState, actions: ApprovalActions) {
    if (state.pending.isEmpty()) {
        EmptyState("Nothing waiting", "Requests that need your approval will appear here.")
        return
    }
    LazyColumn(
        modifier = Modifier.testTag(APPROVAL_LIST_TAG).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(state.pending, key = { it.id.value }) { PendingCard(it, state.nowMillis, actions) }
    }
}

@Composable
private fun PendingCard(request: ApprovalRequest, nowMillis: Long, actions: ApprovalActions) {
    var showDetails by rememberSaveable(request.id.value) { mutableStateOf(false) }
    SectionCard(title = request.toolName, modifier = Modifier.testTag("approval-${request.id.value}")) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChip(request.risk.label())
            StatusChip("Agent: ${request.agentId}")
            StatusChip("Expires ${request.countdown(nowMillis)}")
        }
        Text(request.displaySummary)
        TextButton(onClick = { showDetails = !showDetails }) {
            Text(if (showDetails) HIDE_DETAILS_LABEL else DETAILS_LABEL)
        }
        if (showDetails) Text(request.argsJson, fontFamily = FontFamily.Monospace)
        DecisionButtons(request, actions)
    }
}

/** Deny is one tap; approving a high-risk request asks once more, showing exactly what will be allowed. */
@Composable
private fun DecisionButtons(request: ApprovalRequest, actions: ApprovalActions) {
    var confirming by rememberSaveable(request.id.value) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { actions.onDeny(request) }) { Text(DENY_LABEL) }
        Button(onClick = { if (request.needsConfirmation()) confirming = true else actions.onApprove(request) }) {
            Text(APPROVE_LABEL)
        }
    }
    if (confirming) {
        ConfirmDialog(
            request,
            onConfirm = { confirming = false; actions.onApprove(request) },
            onAlways = { confirming = false; actions.onApproveAlways(request) },
        ) { confirming = false }
    }
}

@Composable
private fun ConfirmDialog(
    request: ApprovalRequest,
    onConfirm: () -> Unit,
    onAlways: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Approve this ${request.risk.label().lowercase()}-risk action?") },
        text = { Text(request.displaySummary) },
        confirmButton = {
            Row {
                TextButton(onClick = onAlways) { Text(ALWAYS_LABEL) }
                TextButton(onClick = onConfirm) { Text(CONFIRM_LABEL) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(BACK_TO_REVIEW_LABEL) } },
    )
}

@Composable
private fun HistoryList(history: List<ApprovalRequest>) {
    if (history.isEmpty()) {
        EmptyState("No history yet", "Decided, used and expired requests are listed here.")
        return
    }
    LazyColumn(modifier = Modifier.padding(horizontal = 16.dp)) {
        items(history, key = { it.id.value }) {
            ListRow(
                title = "${it.toolName}  -  ${it.status.name.lowercase()}",
                supporting = "${it.risk.label()} risk, ${it.createdAt.clockText()}: ${it.displaySummary}",
            )
        }
    }
}

@Composable
private fun AuditList(audit: List<AuditEntry>) {
    if (audit.isEmpty()) {
        EmptyState("No audit entries", "Every tool call, allowed or refused, is recorded here.")
        return
    }
    LazyColumn(modifier = Modifier.padding(horizontal = 16.dp)) {
        items(audit, key = { it.id }) {
            ListRow(title = it.line(), supporting = "${it.risk?.label() ?: "-"} risk: ${it.detail}")
        }
    }
}

@Composable
private fun AlwaysList(remembered: List<String>, onForget: (String) -> Unit) {
    if (remembered.isEmpty()) {
        EmptyState("Nothing is always allowed", "Choose \"$ALWAYS_LABEL\" on a request to stop being asked about it.")
        return
    }
    LazyColumn(modifier = Modifier.padding(horizontal = 16.dp)) {
        items(remembered, key = { it }) { key ->
            ListRow(title = key.replace("|", " : "), supporting = "Runs without asking") {
                TextButton(onClick = { onForget(key) }) { Text(FORGET_LABEL) }
            }
        }
    }
}

/**
 * Once the last waiting request is decided, this app steps back so the app the agent was working in (the draft in
 * Messages) is in front again for the step that follows. Agents never operate this app's own screens.
 */
@Composable
private fun StepAsideWhenDecided(hasPending: Boolean) {
    val activity = LocalActivity.current
    var hadPending by remember { mutableStateOf(false) }
    LaunchedEffect(hasPending) {
        if (hasPending) hadPending = true else if (hadPending) activity?.moveTaskToBack(true)
    }
}
