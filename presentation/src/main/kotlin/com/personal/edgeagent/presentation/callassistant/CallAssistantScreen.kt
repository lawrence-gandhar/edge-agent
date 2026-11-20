package com.personal.edgeagent.presentation.callassistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.telecom.ACTION_SHOW_CALL
import com.personal.edgeagent.domain.telecom.CallScript
import com.personal.edgeagent.domain.telecom.CallTranscript
import com.personal.edgeagent.presentation.components.ListRow
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard
import kotlinx.coroutines.launch

const val KEEP_TRANSCRIPTS_LABEL = "Keep the words of calls the assistant handles"
private const val EXPORT_FILE = "call-transcripts.jsonl"
private val GAP = Arrangement.spacedBy(8.dp)

@Composable
fun CallAssistantRoute(onBack: () -> Unit, viewModel: CallAssistantViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> if (uri != null) scope.launch { writeExport(context, uri, viewModel.exportText()) } }
    ScreenScaffold(title = "Call assistant", onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OpenPhoneCard(context)
            ScriptsCard(ui.scripts, viewModel)
            TranscriptsCard(ui.keepTranscripts, ui.transcripts, viewModel, onExport = { export.launch(EXPORT_FILE) })
        }
    }
}

private fun writeExport(context: Context, uri: Uri, text: String) {
    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
}

@Composable
private fun OpenPhoneCard(context: Context) {
    SectionCard(title = "Phone") {
        Text("Open the phone app to dial, or to set this app as your phone app.")
        Button(
            onClick = { context.startActivity(Intent(ACTION_SHOW_CALL).setPackage(context.packageName)) },
            modifier = Modifier.testTag("open-phone"),
        ) { Text("Open phone") }
    }
}

@Composable
private fun ScriptsCard(scripts: List<CallScript>, viewModel: CallAssistantViewModel) {
    var editing by remember { mutableStateOf<CallScript?>(null) }
    var adding by remember { mutableStateOf(false) }
    val close = { editing = null; adding = false }
    SectionCard(title = "Scripts") {
        Text(
            "What the assistant says when it answers or calls for you. " +
                "Say a script's name in a request, for example \"answer and say Busy\".",
        )
        scripts.forEach { script ->
            ListRow(title = script.name, supporting = script.text, onClick = { editing = script })
        }
        OutlinedButton(onClick = { adding = true }, modifier = Modifier.testTag("add-script")) { Text("Add script") }
    }
    if (adding || editing != null) {
        val current = editing
        ScriptEditor(
            existing = current,
            onSave = { name, text -> viewModel.saveScript(current, name, text); close() },
            onDelete = current?.let { { viewModel.deleteScript(it.id); close() } },
            onCancel = close,
        )
    }
}

@Composable
private fun ScriptEditor(
    existing: CallScript?,
    onSave: (String, String) -> Unit,
    onDelete: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var text by remember(existing) { mutableStateOf(existing?.text.orEmpty()) }
    SectionCard(title = if (existing == null) "New script" else "Edit script") {
        OutlinedTextField(
            name, { name = it }, label = { Text("Name") },
            modifier = Modifier.fillMaxWidth().testTag("script-name"),
        )
        OutlinedTextField(
            text, { text = it }, label = { Text("What to say") },
            modifier = Modifier.fillMaxWidth().testTag("script-text"),
        )
        Row(horizontalArrangement = GAP) {
            Button(onClick = { onSave(name, text) }, modifier = Modifier.testTag("save-script")) { Text("Save") }
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
            onDelete?.let {
                OutlinedButton(onClick = it, modifier = Modifier.testTag("delete-script")) { Text("Delete") }
            }
        }
    }
}

@Composable
private fun TranscriptsCard(
    keep: Boolean,
    transcripts: List<CallTranscript>,
    viewModel: CallAssistantViewModel,
    onExport: () -> Unit,
) {
    SectionCard(title = "Call transcripts") {
        Text(
            "Off by default. When on, the assistant says it is an assistant and that the call may be transcribed, " +
                "and the words of the call are kept as text on this phone, encrypted. Sound is never kept. " +
                "Check the rules about recording calls where you and the other person are.",
        )
        KeepSwitch(keep, onChange = viewModel::setKeepTranscripts)
        transcripts.forEach { TranscriptRow(it, onDelete = { viewModel.deleteTranscript(it.id) }) }
        if (transcripts.isEmpty()) Text("No transcripts kept.")
        Row(horizontalArrangement = GAP) {
            OutlinedButton(
                onClick = onExport,
                enabled = transcripts.isNotEmpty(),
                modifier = Modifier.testTag("export-transcripts"),
            ) { Text("Export") }
            OutlinedButton(
                onClick = viewModel::deleteAllTranscripts,
                enabled = transcripts.isNotEmpty(),
                modifier = Modifier.testTag("delete-all-transcripts"),
            ) { Text("Delete all") }
        }
    }
}

@Composable
private fun KeepSwitch(keep: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.toggleable(value = keep, role = Role.Switch, onValueChange = onChange).testTag("keep-transcripts"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(KEEP_TRANSCRIPTS_LABEL, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = keep, onCheckedChange = null)
    }
}

@Composable
private fun TranscriptRow(transcript: CallTranscript, onDelete: () -> Unit) {
    val words = transcript.turns.joinToString("\n") { "${it.speaker.name.lowercase()}: ${it.text}" }
    ListRow(
        title = transcript.number.ifBlank { "Unknown number" },
        supporting = words,
        trailing = { OutlinedButton(onClick = onDelete) { Text("Delete") } },
    )
}
