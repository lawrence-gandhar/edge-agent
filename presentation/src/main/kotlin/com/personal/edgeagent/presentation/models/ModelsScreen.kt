package com.personal.edgeagent.presentation.models

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.models.ModelDescriptor
import com.personal.edgeagent.domain.models.PromptAnswer
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

const val MODELS_NO_MODEL_TEXT = "No model loaded"
const val MODELS_NONE_IMPORTED_TEXT = "No models imported yet"
const val MODELS_IMPORT_PICK_LABEL = "Import a model file"
const val MODELS_IMPORT_FOLDER_LABEL = "Import from the models folder"
const val MODELS_UNLOAD_LABEL = "Unload the model"
const val MODELS_ASK_LABEL = "Ask the model"
const val MODELS_PROMPT_LABEL = "Your prompt"
private const val BYTES_PER_MB = 1024L * 1024L
private const val SHORT_HASH = 16

/** The callbacks the screen needs; the route fills them from the view model. */
data class ModelsActions(
    val onPick: (uri: String, name: String) -> Unit,
    val onImportFolder: () -> Unit,
    val onLoad: (ModelDescriptor) -> Unit,
    val onUnload: () -> Unit,
    val onDelete: (ModelDescriptor) -> Unit,
    val onAsk: (String) -> Unit,
)

@Composable
fun ModelsRoute(onBack: () -> Unit, viewModel: ModelsViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val actions = ModelsActions(
        viewModel::importPicked, viewModel::importFromAppFolder, viewModel::load, viewModel::unload,
        viewModel::delete, viewModel::ask,
    )
    ModelsScreen(state, onBack, actions)
}

@Composable
fun ModelsScreen(state: ModelsUiState, onBack: () -> Unit, actions: ModelsActions) {
    ScreenScaffold(title = "Model Management", onBack = onBack) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RuntimeCard(state, actions)
            if (state.models.isEmpty()) Text(MODELS_NONE_IMPORTED_TEXT)
            state.models.forEach { ModelCard(it, state, actions) }
            PromptCard(state, actions.onAsk)
        }
    }
}

@Composable
private fun RuntimeCard(state: ModelsUiState, actions: ModelsActions) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { actions.onPick(it.toString(), displayNameOf(context, it)) }
    }
    SectionCard(title = "On-device runtime") {
        Text(state.loaded?.let { "Loaded: ${it.displayName} (${it.loadMillis} ms to load)" } ?: MODELS_NO_MODEL_TEXT)
        state.busy?.let { Text("$it...") }
        state.message?.let { Text(it) }
        val idle = state.busy == null
        Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = idle) { Text(MODELS_IMPORT_PICK_LABEL) }
        OutlinedButton(onClick = actions.onImportFolder, enabled = idle) { Text(MODELS_IMPORT_FOLDER_LABEL) }
        if (state.loaded != null) {
            OutlinedButton(onClick = actions.onUnload, enabled = idle) { Text(MODELS_UNLOAD_LABEL) }
        }
    }
}

@Composable
private fun ModelCard(model: ModelDescriptor, state: ModelsUiState, actions: ModelsActions) {
    val idle = state.busy == null
    SectionCard(title = model.displayName) {
        Text("${model.sizeBytes / BYTES_PER_MB} MB, ${model.providerId}")
        Text("SHA-256 ${model.sha256.take(SHORT_HASH)}...")
        val isLoaded = state.loaded?.modelId == model.id
        Button(onClick = { actions.onLoad(model) }, enabled = idle && !isLoaded) {
            Text(if (isLoaded) "Loaded" else loadLabel(model))
        }
        OutlinedButton(onClick = { actions.onDelete(model) }, enabled = idle) { Text(deleteLabel(model)) }
    }
}

@Composable
private fun PromptCard(state: ModelsUiState, onAsk: (String) -> Unit) {
    var prompt by rememberSaveable { mutableStateOf("") }
    SectionCard(title = "Test prompt") {
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            label = { Text(MODELS_PROMPT_LABEL) },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { onAsk(prompt) }, enabled = state.busy == null && prompt.isNotBlank()) {
            Text(MODELS_ASK_LABEL)
        }
        state.answer?.let { AnswerLines(it) }
    }
}

@Composable
private fun AnswerLines(answer: PromptAnswer) {
    Text(answer.text)
    val speed = answer.approxTokensPerSecond?.let { ", about ${"%.1f".format(it)} tokens/s (estimate)" }.orEmpty()
    Text("Answered in ${answer.totalMillis} ms$speed")
}

fun loadLabel(model: ModelDescriptor): String = "Load ${model.displayName}"

fun deleteLabel(model: ModelDescriptor): String = "Delete ${model.displayName}"

/** The file name the person picked, from the provider that owns the document. */
private fun displayNameOf(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
    } ?: uri.lastPathSegment.orEmpty()
