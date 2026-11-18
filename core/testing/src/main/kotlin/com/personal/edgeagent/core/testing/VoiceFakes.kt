package com.personal.edgeagent.core.testing

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.voice.AudioSink
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechSynthesizer
import com.personal.edgeagent.domain.voice.SpeechToText
import com.personal.edgeagent.domain.voice.VoiceActivityDetector
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetDescriptor
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import com.personal.edgeagent.domain.voice.VoiceSessionController
import com.personal.edgeagent.domain.voice.WakeWordController
import com.personal.edgeagent.domain.voice.WakeWordStatus
import com.personal.edgeagent.domain.voice.VoiceState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlin.math.abs

private const val TTS_SAMPLE_RATE_HZ = 22_050

/** A microphone that plays back frames the test supplies. */
class FakeAudioSource(
    private val frames: List<ShortArray> = emptyList(),
    override val format: PcmFormat = PcmFormat.SPEECH_16K,
) : AudioSource {
    var opened = 0
        private set

    override fun frames(): Flow<ShortArray> = flow {
        opened++
        frames.forEach { emit(it) }
    }
}

/**
 * A microphone that stays open until the collector goes away, like the real one, and counts how often it was opened and
 * whether it is open now: the proof that "off" and "paused" mean no microphone at all.
 */
class FakeOpenMicrophone(
    private val frames: List<ShortArray> = emptyList(),
    override val format: PcmFormat = PcmFormat.SPEECH_16K,
) : AudioSource {
    var opened = 0
        private set
    var isOpen = false
        private set

    override fun frames(): Flow<ShortArray> = flow {
        opened++
        isOpen = true
        try {
            frames.forEach { emit(it) }
            awaitCancellation()
        } finally {
            isOpen = false
        }
    }
}

/** A recogniser that ignores the audio, drains it, and says what the test scripted. */
class FakeSpeechToText(private val script: List<SpeechEvent>) : SpeechToText {
    override fun transcribe(audio: Flow<ShortArray>, format: PcmFormat): Flow<SpeechEvent> = flow {
        audio.collect { }
        script.forEach { emit(it) }
    }
}

/** A synthesiser that returns one chunk per call and remembers what it was asked to say. */
class FakeSpeechSynthesizer(private val format: PcmFormat = PcmFormat(TTS_SAMPLE_RATE_HZ)) : SpeechSynthesizer {
    val spoken = mutableListOf<String>()

    override fun synthesize(text: String): Flow<PcmChunk> {
        spoken += text
        return listOf(PcmChunk(ShortArray(text.length), format)).asFlow()
    }
}

/** A speaker that records what it was given. */
class FakeAudioSink : AudioSink {
    val played = mutableListOf<PcmChunk>()
    var stopCount = 0
        private set
    var finishCount = 0
        private set

    override suspend fun play(chunk: PcmChunk) {
        played += chunk
    }

    override suspend fun finish() {
        finishCount++
    }

    override suspend fun stop() {
        stopCount++
    }
}

/** Says "speech" for frames the test makes loud: any sample whose absolute value reaches [threshold]. */
class FakeVoiceActivityDetector(private val threshold: Int = 1_000) : VoiceActivityDetector {
    var resets = 0
        private set

    override fun isSpeech(frame: ShortArray): Boolean = frame.any { abs(it.toInt()) >= threshold }

    override fun reset() {
        resets++
    }
}

/** A voice asset store held in memory, sorted like the real one. */
class InMemoryVoiceAssetStore(initial: List<VoiceAssetDescriptor> = emptyList()) : VoiceAssetStore {
    private val items = MutableStateFlow(initial)

    override fun observeAll(): Flow<List<VoiceAssetDescriptor>> =
        items.map { list -> list.sortedWith(compareBy({ it.kind }, { it.displayName })) }

    override suspend fun find(id: String): VoiceAssetDescriptor? = items.value.firstOrNull { it.id == id }

    override suspend fun upsert(asset: VoiceAssetDescriptor) {
        items.value = items.value.filter { it.id != asset.id } + asset
    }

    override suspend fun delete(id: String) {
        items.value = items.value.filter { it.id != id }
    }
}

fun fakeVoiceAsset(id: String = "v1", kind: VoiceAssetKind = VoiceAssetKind.STT) = VoiceAssetDescriptor(
    id = id,
    displayName = "Voice $id",
    kind = kind,
    language = "en",
    version = "1",
    licence = "Apache-2.0",
    path = "/voice-models/$id",
    sizeBytes = FAKE_VOICE_BYTES,
    sha256 = "0".repeat(SHA_HEX_LENGTH),
)

/** A voice-asset screen contract that records what it was asked and answers from a script. */
class FakeVoiceAssetManagement(
    private val store: InMemoryVoiceAssetStore = InMemoryVoiceAssetStore(),
    var check: VoiceAssetCheck = VoiceAssetCheck.Verified,
    var importError: AppError? = null,
) : VoiceAssetManagement {
    val imported = mutableListOf<Pair<String, VoiceAssetKind>>()
    val deleted = mutableListOf<String>()

    override val assets: Flow<List<VoiceAssetDescriptor>> = store.observeAll()

    override suspend fun importFrom(
        sourceUri: String,
        displayName: String,
        kind: VoiceAssetKind,
    ): AppResult<VoiceAssetDescriptor> {
        importError?.let { return AppResult.Failure(it) }
        imported += displayName to kind
        return AppResult.Success(fakeVoiceAsset(displayName.removeSuffix(".zip"), kind).also { store.upsert(it) })
    }

    override suspend fun importFromAppFolder(): AppResult<List<VoiceAssetDescriptor>> = AppResult.Success(emptyList())

    override suspend fun verify(assetId: String): VoiceAssetCheck = check

    override suspend fun delete(assetId: String) {
        deleted += assetId
        store.delete(assetId)
    }
}

/** A voice session the test drives by hand: it records start and cancel and says what the test tells it to. */
class FakeVoiceSessionController : VoiceSessionController {
    private val mutableState = MutableStateFlow<VoiceState>(VoiceState.Idle)
    private val finals = MutableSharedFlow<String>(extraBufferCapacity = 1)
    var starts = 0
        private set
    var cancels = 0
        private set
    val spoken = mutableListOf<String>()

    override val state: StateFlow<VoiceState> get() = mutableState
    override val transcripts: Flow<String> get() = finals

    override fun start() {
        starts++
        mutableState.value = VoiceState.Listening()
    }

    override fun speak(text: String) {
        spoken += text
    }

    override fun cancel() {
        cancels++
        mutableState.value = VoiceState.Idle
    }

    fun set(state: VoiceState) {
        mutableState.value = state
    }

    suspend fun say(text: String) = finals.emit(text)
}

/** A launch request the test makes by hand; it is the real one (a channel holding a single request). */
class FakeVoiceLaunch(
    private val real: com.personal.edgeagent.domain.voice.ChannelVoiceLaunch =
        com.personal.edgeagent.domain.voice.ChannelVoiceLaunch(),
) : com.personal.edgeagent.domain.voice.VoiceLaunch by real

private const val FAKE_VOICE_BYTES = 5_000_000L
private const val SHA_HEX_LENGTH = 64

/** A wake word whose status the test sets. */
class FakeWakeWordController(initial: WakeWordStatus = WakeWordStatus.Off) : WakeWordController {
    override val status = MutableStateFlow(initial)
}
