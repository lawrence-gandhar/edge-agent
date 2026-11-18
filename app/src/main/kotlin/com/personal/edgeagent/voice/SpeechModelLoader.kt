package com.personal.edgeagent.voice

import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetDescriptor
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import com.personal.edgeagent.voice.runtime.StreamingRecognizer
import com.personal.edgeagent.voice.runtime.VoiceLimits
import com.personal.edgeagent.voice.runtime.VoicePreconditions
import com.personal.edgeagent.voice.sherpa.SherpaModelLayout
import com.personal.edgeagent.voice.sherpa.SherpaStreamingRecognizer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/** Two threads is enough for a streaming model and leaves the phone responsive while it listens. */
private const val ENGINE_THREADS = 2

/** Listening may start only with the microphone allowed and a speech model imported. Cheap: nothing is hashed here. */
class SpeechPreconditions(
    private val permissions: PermissionStatusSource,
    private val store: VoiceAssetStore,
) : VoicePreconditions {
    override suspend fun check(): VoiceError? = when {
        permissions.read()[AppPermission.RECORD_AUDIO] != PermissionStatus.GRANTED -> VoiceError.PERMISSION_DENIED
        installedAsset(store, VoiceAssetKind.STT) == null -> VoiceError.MODEL_MISSING
        else -> null
    }
}

/**
 * Loads the imported speech-to-text model into the engine. The bundle is verified against the hash taken at import
 * every time it is loaded (not on every session: a loaded model stays until it has been idle), so a changed or
 * missing file is refused with a clear reason instead of being run.
 */
class SpeechModelLoader(
    private val store: VoiceAssetStore,
    private val management: VoiceAssetManagement,
    private val limits: VoiceLimits,
    private val dispatchers: DispatcherProvider,
) {
    suspend fun load(): StreamingRecognizer = withContext(dispatchers.io) {
        val asset = verifiedBundle(store, management, VoiceAssetKind.STT, VoiceError.MODEL_MISSING, "speech model")
        val layout = SherpaModelLayout.resolve(File(asset.path))
            ?: throw VoiceException(
                VoiceError.MODEL_MISSING,
                "${asset.displayName} needs encoder, decoder, joiner and tokens files",
            )
        SherpaStreamingRecognizer.load(layout, limits, ENGINE_THREADS)
    }
}

/**
 * The imported bundle of [kind], checked against the hash taken at import. A missing, changed or removed bundle is a
 * [VoiceException] with [error], so the session says why instead of running something that was tampered with.
 */
internal suspend fun verifiedBundle(
    store: VoiceAssetStore,
    management: VoiceAssetManagement,
    kind: VoiceAssetKind,
    error: VoiceError,
    what: String,
): VoiceAssetDescriptor {
    val asset = installedAsset(store, kind) ?: throw VoiceException(error, "No $what is imported")
    if (management.verify(asset.id) != VoiceAssetCheck.Verified) {
        throw VoiceException(error, "${asset.displayName} changed since it was imported or is gone; import it again")
    }
    return asset
}

internal suspend fun installedAsset(store: VoiceAssetStore, kind: VoiceAssetKind): VoiceAssetDescriptor? =
    store.observeAll().first().firstOrNull { it.kind == kind }
