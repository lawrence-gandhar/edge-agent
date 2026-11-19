package com.personal.edgeagent.presentation.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.inference.ConnectionReport
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import com.personal.edgeagent.domain.inference.addressWarning
import com.personal.edgeagent.domain.inference.hostOf
import com.personal.edgeagent.presentation.components.SectionCard

const val REMOTE_CARD_TITLE = "My server (optional)"
const val SAVE_AND_TEST_LABEL = "Save and test connection"
private const val ADDRESS_HINT = "Examples: http://192.168.1.20:11434 on your network, " +
    "https://your-name.ngrok-free.app, " +
    "or http://10.0.2.2:11434 from the Android emulator. The speech server address is optional."

@Composable
fun RemoteInferenceCardRoute(viewModel: RemoteInferenceViewModel = hiltViewModel()) {
    RemoteInferenceCard(
        saved = viewModel.remote.collectAsStateWithLifecycle().value,
        report = viewModel.report.collectAsStateWithLifecycle().value,
        testing = viewModel.testing.collectAsStateWithLifecycle().value,
        onSaveAndTest = viewModel::saveAndTest,
    )
}

/**
 * The addresses of the person's own servers. Saving never turns Server mode on: that is the connection chip's switch,
 * which also asks for agreement. The test sends no prompt and no audio, only asks which models the servers have.
 */
@Composable
fun RemoteInferenceCard(
    saved: RemoteInferenceSettings,
    report: ConnectionReport?,
    testing: Boolean,
    onSaveAndTest: (RemoteInferenceSettings) -> Unit,
) {
    // Plain remember on purpose: the draft holds the access token, which must not be written into saved state,
    // and a settings object is not saveable anyway. An unsaved edit is lost on rotation; a saved one is not.
    var draft by remember(saved) { mutableStateOf(saved) }
    SectionCard(title = REMOTE_CARD_TITLE) {
        Text(
            "Run the models on your own Ollama and speech server instead of this phone. Off by default; " +
                "switch it on with the chip at the top of the Dashboard.",
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Ollama address", draft.baseUrl, addressWarning(draft.baseUrl)) {
                draft = draft.copy(baseUrl = it)
            }
            RecentAddresses(draft.recentAddresses) { draft = draft.copy(baseUrl = it) }
            Field("Language model", draft.model) { draft = draft.copy(model = it) }
            Field("Speech server address (optional)", draft.speechBaseUrl, speechWarning(draft.speechBaseUrl)) {
                draft = draft.copy(speechBaseUrl = it)
            }
            RecentAddresses(draft.recentAddresses) { draft = draft.copy(speechBaseUrl = it) }
            Field("Speech-to-text model", draft.sttModel) { draft = draft.copy(sttModel = it) }
            Field("Text-to-speech model", draft.ttsModel) { draft = draft.copy(ttsModel = it) }
            Field("Voice", draft.ttsVoice) { draft = draft.copy(ttsVoice = it) }
            Field("Access token (optional)", draft.token, secret = true) { draft = draft.copy(token = it) }
        }
        Text(ADDRESS_HINT, style = MaterialTheme.typography.bodySmall)
        Button(onClick = { onSaveAndTest(draft) }, enabled = !testing) {
            Text(if (testing) "Testing..." else SAVE_AND_TEST_LABEL)
        }
        report?.let { ReportText(it) }
    }
}

/** One-tap choices from the addresses saved before; typing a new address in the field above still works. */
@Composable
internal fun RecentAddresses(recent: List<String>, onPick: (String) -> Unit) {
    if (recent.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        recent.forEach { AssistChip(onClick = { onPick(it) }, label = { Text(hostOf(it)) }) }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    warning: String? = null,
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = warning != null,
        supportingText = warning?.let { { Text(it) } },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ReportText(report: ConnectionReport) {
    Text(report.languageProblem?.let { "Language server: $it" } ?: "Language server: ready")
    Text(report.speechProblem?.let { "Speech server: $it" } ?: "Speech server: ready")
}

/** The speech address may be left empty; only a filled one is checked. */
private fun speechWarning(url: String): String? = if (url.isBlank()) null else addressWarning(url)
