package com.personal.edgeagent.voice

import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogStatus
import com.personal.edgeagent.core.common.StructuredLogger
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import com.personal.edgeagent.voice.runtime.LoadedVoice
import com.personal.edgeagent.voice.runtime.VoiceTelemetry
import com.personal.edgeagent.voice.sherpa.SherpaSpeechSynthesizer
import com.personal.edgeagent.voice.sherpa.SherpaTtsLayout
import kotlinx.coroutines.withContext
import java.io.File

/** A voice is small enough that two threads give faster than real-time speech on a phone and leave it responsive. */
private const val VOICE_THREADS = 2

/**
 * Loads the imported voice into the engine. Like the speech model, the bundle is verified against the hash taken at
 * import each time it is loaded, so a changed or missing file is refused with a reason instead of being run.
 */
class VoiceModelLoader(
    private val store: VoiceAssetStore,
    private val management: VoiceAssetManagement,
    private val dispatchers: DispatcherProvider,
    private val speedPercent: () -> Int,
) {
    suspend fun load(): LoadedVoice = withContext(dispatchers.io) {
        val asset = verifiedBundle(store, management, VoiceAssetKind.TTS, VoiceError.VOICE_MODEL_MISSING, "voice")
        val layout = SherpaTtsLayout.resolve(File(asset.path))
            ?: throw VoiceException(
                VoiceError.VOICE_MODEL_MISSING,
                "${asset.displayName} needs a model, tokens and an espeak-ng-data folder",
            )
        SherpaSpeechSynthesizer.load(layout, VOICE_THREADS, dispatchers.default, speedPercent)
    }
}

/** Voice timings as log rows: the stage and how long it took, tagged as voice. Never what was said (ADR-045). */
class LoggedVoiceTelemetry(
    private val logger: StructuredLogger,
    private val time: TimeProvider,
) : VoiceTelemetry {
    override suspend fun record(stage: String, millis: Long) {
        val entry = LogEntry(time.now(), LogStatus.INFO, message = "voice.$stage", durationMillis = millis)
        logger.log(entry)
    }
}
