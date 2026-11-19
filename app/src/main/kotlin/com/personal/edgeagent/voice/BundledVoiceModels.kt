package com.personal.edgeagent.voice

import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import kotlinx.coroutines.flow.first
import java.io.File
import javax.inject.Inject

/** Where the app's own copies of the voice models are packed (`assets/voice-models`), and how they are addressed. */
const val BUNDLED_MODELS_FOLDER = "voice-models"
const val ASSET_SCHEME = "asset:"

/** The names of the model zips packed in the app. A function, so a test can say what is packed. */
fun interface BundledModelSource {
    fun names(): List<String>
}

/** The kind a bundled zip is for, from its file name (`stt-...`, `tts-...`, `kws-...`); null when it names none. */
internal fun kindOfBundledModel(fileName: String): VoiceAssetKind? =
    VoiceAssetKind.entries.firstOrNull { fileName.startsWith(it.name.lowercase() + "-", ignoreCase = true) }

/**
 * Puts the voice models that ship inside the app into the voice-models folder, so the person never imports them by
 * hand. It runs at every start and does nothing for a bundle that is already installed; one the person deleted comes
 * back at the next start. Nothing is downloaded.
 */
class BundledVoiceModels @Inject constructor(
    private val source: BundledModelSource,
    private val management: VoiceAssetManagement,
) {
    suspend fun install() {
        // A folder left by an interrupted run or placed by hand is adopted first, so it is not imported twice.
        management.importFromAppFolder()
        val installed = management.assets.first().map { File(it.path).name }.toSet()
        source.names().forEach { name ->
            val bundle = name.removeSuffix(".zip")
            val kind = kindOfBundledModel(name)
            if (kind != null && bundle !in installed) {
                management.importFrom("$ASSET_SCHEME$BUNDLED_MODELS_FOLDER/$name", name, kind)
            }
        }
    }
}
