package com.personal.edgeagent.presentation.dashboard

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceState
import com.personal.edgeagent.presentation.components.SectionCard

const val COMMAND_TITLE = "Ask your agents"
const val COMMAND_LABEL = "What should I do?"
const val COMMAND_RUN_LABEL = "Run"
const val COMMAND_STOP_LABEL = "Stop"
const val COMMAND_WORKING_TEXT = "Working. If a step needs your approval, open the Approval Centre."
const val COMMAND_OPEN_APPROVALS_LABEL = "Open the Approval Centre"
const val COMMAND_STOPPED_TEXT = "Stopped. Nothing further was done."
const val COMMAND_SPEAK_LABEL = "Speak"
const val COMMAND_STOP_LISTENING_LABEL = "Stop listening"
const val COMMAND_LISTENING_TEXT = "Listening..."
const val COMMAND_STOP_SPEAKING_LABEL = "Stop speaking"
const val COMMAND_SPEAKING_TEXT = "Speaking..."
const val COMMAND_FINISHING_TEXT = "Finishing..."
const val COMMAND_MIC_DENIED_TEXT = "The microphone is off. Turn it on under Permissions to speak a request."
const val COMMAND_APPROVED_TEXT = "A step waited for your approval and you gave it."

@Composable
fun CommandBarRoute(onOpenApprovals: () -> Unit, viewModel: CommandViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onMicPermissionResult()
    }
    LaunchedEffect(state.askMicPermission) {
        if (state.askMicPermission) launcher.launch(Manifest.permission.RECORD_AUDIO)
    }
    CommandBar(state, viewModel::onTextChange, viewModel::run, viewModel::stop, onOpenApprovals, viewModel::onSpeak)
}

@Composable
fun CommandBar(
    state: CommandUiState,
    onText: (String) -> Unit,
    onRun: () -> Unit,
    onStop: () -> Unit,
    onOpenApprovals: () -> Unit,
    onSpeak: () -> Unit = {},
) {
    SectionCard(title = COMMAND_TITLE) {
        OutlinedTextField(
            value = state.text,
            onValueChange = onText,
            label = { Text(COMMAND_LABEL) },
            enabled = !state.running,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onRun, enabled = !state.running && state.text.isNotBlank()) { Text(COMMAND_RUN_LABEL) }
            OutlinedButton(onClick = onSpeak, enabled = !state.running) { Text(speakLabel(state.voice)) }
            if (state.running) OutlinedButton(onClick = onStop) { Text(COMMAND_STOP_LABEL) }
        }
        VoiceStatus(state)
        if (state.running) Working(onOpenApprovals)
        if (state.stopped) Text(COMMAND_STOPPED_TEXT)
        state.report?.let { Result(it) }
    }
}

@Composable
private fun VoiceStatus(state: CommandUiState) {
    voiceStatusText(state)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun Working(onOpenApprovals: () -> Unit) {
    Text(COMMAND_WORKING_TEXT, style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = onOpenApprovals) { Text(COMMAND_OPEN_APPROVALS_LABEL) }
}

@Composable
private fun Result(report: SupervisorReport) {
    Text(sourceLabel(report.source), style = MaterialTheme.typography.labelMedium)
    Text(report.answer)
    if (report.waitedForApproval) Text(COMMAND_APPROVED_TEXT, style = MaterialTheme.typography.bodySmall)
}

internal fun sourceLabel(source: PlanSource): String = when (source) {
    PlanSource.RULE -> "Planned with fixed rules"
    PlanSource.MODEL -> "Planned by the local model"
    PlanSource.NONE -> "Not run"
}

internal fun speakLabel(voice: VoiceState): String = when (voice) {
    is VoiceState.Listening, is VoiceState.Transcribing -> COMMAND_STOP_LISTENING_LABEL
    is VoiceState.Speaking -> COMMAND_STOP_SPEAKING_LABEL
    else -> COMMAND_SPEAK_LABEL
}

/** One line about the microphone: what is being heard, why it stopped, or null when there is nothing to say. */
internal fun voiceStatusText(state: CommandUiState): String? = when (val voice = state.voice) {
    is VoiceState.Listening -> voice.partial.ifBlank { COMMAND_LISTENING_TEXT }
    is VoiceState.Transcribing -> voice.text.ifBlank { COMMAND_FINISHING_TEXT }
    is VoiceState.Speaking -> COMMAND_SPEAKING_TEXT
    is VoiceState.Error -> voiceErrorText(voice.error)
    else -> if (state.micDenied) COMMAND_MIC_DENIED_TEXT else null
}

internal fun voiceErrorText(error: VoiceError): String = when (error) {
    VoiceError.NO_SPEECH -> "I did not hear anything. Try again."
    VoiceError.PERMISSION_DENIED -> COMMAND_MIC_DENIED_TEXT
    VoiceError.MODEL_MISSING -> "No speech model is ready. Import one under Voice Models."
    VoiceError.ENGINE_FAILURE -> "Speech recognition failed. Try again."
    VoiceError.RESOURCE_LIMIT -> "The phone is too hot or short of memory to listen right now."
    VoiceError.TIMEOUT -> "That took too long. Try a shorter request."
    VoiceError.AUDIO_UNAVAILABLE -> "The microphone or speaker is not available. Another app may be using it."
    VoiceError.VOICE_MODEL_MISSING -> "No voice is ready to read answers. Import one under Voice Models."
}
