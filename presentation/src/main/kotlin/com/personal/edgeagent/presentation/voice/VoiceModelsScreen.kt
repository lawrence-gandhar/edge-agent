package com.personal.edgeagent.presentation.voice

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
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
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetDescriptor
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

const val VOICE_NONE_IMPORTED_TEXT = "No voice models imported yet"
const val VOICE_IMPORT_FOLDER_LABEL = "Import from the voice-models folder"
private const val BYTES_PER_MB = 1024L * 1024L
private const val SHORT_HASH = 16
private val IMPORTABLE_KINDS = listOf(VoiceAssetKind.STT, VoiceAssetKind.TTS, VoiceAssetKind.VAD, VoiceAssetKind.KWS)

/** The callbacks the screen needs; the route fills them from the view model. */
data class VoiceModelsActions(
    val onPick: (uri: String, name: String, kind: VoiceAssetKind) -> Unit,
    val onImportFolder: () -> Unit,
    val onVerify: (VoiceAssetDescriptor) -> Unit,
    val onDelete: (VoiceAssetDescriptor) -> Unit,
)

@Composable
fun VoiceModelsRoute(onBack: () -> Unit, viewModel: VoiceModelsViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val actions = VoiceModelsActions(
        viewModel::importPicked, viewModel::importFromAppFolder, viewModel::verify, viewModel::delete,
    )
    VoiceModelsScreen(state, onBack, actions)
}

@Composable
fun VoiceModelsScreen(state: VoiceModelsUiState, onBack: () -> Unit, actions: VoiceModelsActions) {
    ScreenScaffold(title = "Voice Models", onBack = onBack) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ImportCard(state, actions)
            if (state.assets.isEmpty()) Text(VOICE_NONE_IMPORTED_TEXT)
            state.assets.forEach { AssetCard(it, state, actions) }
        }
    }
}

@Composable
private fun ImportCard(state: VoiceModelsUiState, actions: VoiceModelsActions) {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf(VoiceAssetKind.STT.name) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { actions.onPick(it.toString(), displayNameOf(context, it), VoiceAssetKind.valueOf(pending)) }
    }
    SectionCard(title = "Import (nothing is downloaded)") {
        Text(
            "Speech models are .zip bundles you choose. They are used when the models run on this phone; " +
                "with My server on, sound goes to your server instead.",
        )
        state.busy?.let { Text("$it...") }
        state.message?.let { Text(it) }
        IMPORTABLE_KINDS.forEach { kind ->
            Button(
                onClick = {
                    pending = kind.name
                    picker.launch(arrayOf("*/*"))
                },
                enabled = state.busy == null,
            ) { Text(importLabel(kind)) }
        }
        OutlinedButton(onClick = actions.onImportFolder, enabled = state.busy == null) {
            Text(VOICE_IMPORT_FOLDER_LABEL)
        }
    }
}

@Composable
private fun AssetCard(asset: VoiceAssetDescriptor, state: VoiceModelsUiState, actions: VoiceModelsActions) {
    val idle = state.busy == null
    SectionCard(title = asset.displayName) {
        Text("${kindLabel(asset.kind)}, ${asset.language}, version ${asset.version}")
        Text("${asset.sizeBytes / BYTES_PER_MB} MB, licence ${asset.licence}")
        Text("SHA-256 ${asset.sha256.take(SHORT_HASH)}...")
        state.checks[asset.id]?.let { Text(verifyMessage(asset, it)) }
        OutlinedButton(onClick = { actions.onVerify(asset) }, enabled = idle) { Text(verifyLabel(asset)) }
        OutlinedButton(onClick = { actions.onDelete(asset) }, enabled = idle) { Text(deleteLabel(asset)) }
    }
}

fun importLabel(kind: VoiceAssetKind): String = "Import a ${kindLabel(kind)} model"

fun verifyLabel(asset: VoiceAssetDescriptor): String = "Verify ${asset.displayName}"

fun deleteLabel(asset: VoiceAssetDescriptor): String = "Delete ${asset.displayName}"

fun kindLabel(kind: VoiceAssetKind): String = when (kind) {
    VoiceAssetKind.STT -> "speech-to-text"
    VoiceAssetKind.TTS -> "text-to-speech"
    VoiceAssetKind.VAD -> "voice activity"
    VoiceAssetKind.KWS -> "wake word"
}

/** True when the last check of an asset found it unchanged. */
fun VoiceModelsUiState.isVerified(assetId: String): Boolean = checks[assetId] == VoiceAssetCheck.Verified

/** The file name the person picked, from the provider that owns the document. */
private fun displayNameOf(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
    } ?: uri.lastPathSegment.orEmpty()
