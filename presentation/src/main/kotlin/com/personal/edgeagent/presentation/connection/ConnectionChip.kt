package com.personal.edgeagent.presentation.connection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.inference.ConnectionHealth
import com.personal.edgeagent.domain.inference.ConnectionState
import com.personal.edgeagent.domain.inference.InferenceMode

const val LOCAL_CHIP_LABEL = "Local-only"
const val LOCAL_SEGMENT_LABEL = "On this phone"
const val REMOTE_SEGMENT_LABEL = "My server"
const val CONNECTION_SHEET_TITLE = "Where do the models run?"
const val CONSENT_TITLE = "Use your server?"
const val CONSENT_AGREE_LABEL = "I agree, use my server"
const val CONSENT_CANCEL_LABEL = "Not now"
const val RECHECK_LABEL = "Check again"

/** What the person is agreeing to before anything leaves the phone. Shown in full, with the real host. */
fun consentText(host: String): String =
    "While \"My server\" is on, your requests to the assistant, the results of tools it runs, and the sound of your " +
        "voice when you speak to it are sent to $host, which you set up and control. Nothing is sent to anyone else. " +
        "Sound is sent only while you are speaking to the app, and the app does not save it. Switch back to " +
        "\"On this phone\" at any time and nothing is sent. Pointing the app at a different address asks again."

/** The text on the chip: where the models run right now, so it is never a surprise. */
fun chipLabel(state: ConnectionState): String = when (state.mode) {
    InferenceMode.LOCAL -> LOCAL_CHIP_LABEL
    InferenceMode.REMOTE -> "Server: ${state.host} ${healthMark(state.health)}"
}

private fun healthMark(health: ConnectionHealth): String = when (health) {
    ConnectionHealth.CONNECTED -> "(connected)"
    ConnectionHealth.CHECKING -> "(checking)"
    ConnectionHealth.UNREACHABLE -> "(not reachable)"
    ConnectionHealth.UNKNOWN -> ""
}

@Composable
fun ConnectionChipRoute(viewModel: ConnectionViewModel = hiltViewModel()) {
    val state = viewModel.connection.collectAsStateWithLifecycle().value
    val extra = viewModel.extra.collectAsStateWithLifecycle().value
    ConnectionChip(
        state = state,
        extra = extra,
        onSelect = viewModel::select,
        onAgree = viewModel::agree,
        onDecline = viewModel::decline,
        onRecheck = viewModel::recheck,
    )
}

/** The always-visible indicator of the active connection. Tapping it opens the one-tap switch. */
@Composable
fun ConnectionChip(
    state: ConnectionState,
    extra: ConnectionUi,
    onSelect: (InferenceMode) -> Unit,
    onAgree: () -> Unit,
    onDecline: () -> Unit,
    onRecheck: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    AssistChip(
        onClick = { open = true },
        label = { Text(chipLabel(state)) },
        modifier = Modifier.semantics { contentDescription = "Connection: ${chipLabel(state)}" },
    )
    if (open) ConnectionSheet(state, extra, onSelect, onRecheck, onClose = { open = false })
    extra.askingConsentFor?.let { host -> ConsentDialog(host, onAgree, onDecline) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionSheet(
    state: ConnectionState,
    extra: ConnectionUi,
    onSelect: (InferenceMode) -> Unit,
    onRecheck: () -> Unit,
    onClose: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(CONNECTION_SHEET_TITLE, style = MaterialTheme.typography.titleMedium)
            ModeSwitch(state.mode, onSelect)
            Text(summary(state))
            extra.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.mode == InferenceMode.REMOTE) TextButton(onClick = onRecheck) { Text(RECHECK_LABEL) }
            TextButton(onClick = onClose) { Text("Close") }
        }
    }
}

@Composable
private fun ModeSwitch(selected: InferenceMode, onSelect: (InferenceMode) -> Unit) {
    val options = listOf(InferenceMode.LOCAL to LOCAL_SEGMENT_LABEL, InferenceMode.REMOTE to REMOTE_SEGMENT_LABEL)
    SingleChoiceSegmentedButtonRow {
        options.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = mode == selected,
                onClick = { onSelect(mode) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(label) }
        }
    }
}

internal fun summary(state: ConnectionState): String = when (state.mode) {
    InferenceMode.LOCAL -> "The language model, listening and speaking all run on this phone. Nothing is sent anywhere."
    InferenceMode.REMOTE -> buildString {
        append("The language model, listening and speaking all run on ${state.host}.")
        if (state.detail.isNotEmpty()) append(' ').append(state.detail)
    }
}

@Composable
private fun ConsentDialog(host: String, onAgree: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(CONSENT_TITLE) },
        text = { Text(consentText(host)) },
        confirmButton = { TextButton(onClick = onAgree) { Text(CONSENT_AGREE_LABEL) } },
        dismissButton = { TextButton(onClick = onDecline) { Text(CONSENT_CANCEL_LABEL) } },
    )
}
