package com.personal.edgeagent.tools

import android.Manifest
import android.os.Debug
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.common.UuidIdGenerator
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import com.personal.edgeagent.domain.voice.VoiceState
import com.personal.edgeagent.voice.DefaultVoiceAssetManagement
import com.personal.edgeagent.voice.SpeechModelLoader
import com.personal.edgeagent.voice.SpeechPreconditions
import com.personal.edgeagent.voice.VoiceAssetImporter
import com.personal.edgeagent.voice.runtime.DictationSession
import com.personal.edgeagent.voice.runtime.IdleResource
import com.personal.edgeagent.voice.runtime.StreamingRecognizer
import com.personal.edgeagent.voice.runtime.StreamingSpeechToText
import com.personal.edgeagent.voice.runtime.VoiceLimits
import com.personal.edgeagent.voice.runtime.VoiceResourceGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

private const val STT_FOLDER = "stt-en-zipformer-20M"
private const val FIRST_WAV = "voice/after-nightfall.wav"
private const val SECOND_WAV = "voice/god-as-a-direct-consequence.wav"
private const val FIRST_TEXT = "AFTER EARLY NIGHTFALL THE YELLOW LAMPS WOULD LIGHT UP HERE AND THERE THE SQUALID QUARTER OF THE BROTHELS"
private const val SECOND_TEXT = "GOD AS A DIRECT CONSEQUENCE OF THE SIN WHICH MAN THUS PUNISHED HAD GIVEN HER A LOVELY CHILD " +
    "WHOSE PLACE WAS ON THAT SAME DISHONOURED BOSOM TO CONNECT HER PARENT FOR EVER WITH THE RACE AND DESCENT OF " +
    "MORTALS AND TO BE FINALLY A BLESSED SOUL IN HEAVEN"
private const val MAX_WORD_ERROR_RATE = 0.2
private const val MAX_CANCEL_MILLIS = 100L
private const val FRAMES_TO_READ = 5
private const val BYTES_PER_MB = 1024L * 1024L
private const val MIN_MODEL_MEGABYTES = 20L
private const val FRAME_SAMPLES = 1_600
private const val WAIT_MILLIS = 120_000L
private val AUDIO_EXTENSIONS = setOf("wav", "pcm", "raw", "3gp", "m4a", "aac", "ogg", "opus", "mp3", "flac", "amr")

/**
 * Speech to text with the real engine and the real model (the one pushed with scripts/push-voice-model.ps1), fed with
 * recordings instead of a microphone: the emulator's microphone is not speech. Without the model these tests are skipped
 * and the acceptance script fails (a missing model is never a pass).
 */
class SpeechDeviceTest {
    private val context = targetContext()
    private val voiceRoot = File(context.filesDir, "voice-models")
    private val store = MemoryVoiceAssetStore()
    private val importer = VoiceAssetImporter(voiceRoot, { null }, UuidIdGenerator)
    private val management = DefaultVoiceAssetManagement(store, importer, DefaultDispatcherProvider)
    private val limits = VoiceLimits()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val filesBefore = audioFiles()

    @Before
    fun requireTheModel() {
        assumeTrue("The speech model is not on the device (scripts/push-voice-model.ps1)", File(voiceRoot, STT_FOLDER).isDirectory)
        runBlocking { management.importFromAppFolder() }
    }

    @After
    fun cleanUp() {
        scope.cancel()
    }

    private fun resource() = IdleResource<StreamingRecognizer>(
        { SpeechModelLoader(store, management, limits, DefaultDispatcherProvider).load() }, { it.close() }, WAIT_MILLIS, scope,
    )

    private fun speech(resource: IdleResource<StreamingRecognizer>) = StreamingSpeechToText(resource, Dispatchers.Default)

    private fun audioFiles(): Set<String> = listOfNotNull(context.filesDir, context.cacheDir, context.getExternalFilesDir(null))
        .flatMap { it.walkTopDown().filter { f -> f.isFile && f.extension.lowercase() in AUDIO_EXTENSIONS }.map { f -> f.path } }
        .toSet()

    private suspend fun transcribe(speech: StreamingSpeechToText, wav: String, lead: Double = 0.0): Pair<String, Double> {
        val source = WavAudioSource(readAsset(wav), lead)
        val started = System.nanoTime()
        val events = speech.transcribe(source.frames(), source.format).toList()
        val elapsed = (System.nanoTime() - started) / 1e9
        val final = events.filterIsInstance<SpeechEvent.Final>().lastOrNull()?.text.orEmpty()
        println("SPEECH $wav: ${source.seconds}s of audio in ${"%.2f".format(elapsed)}s, ${events.size} events: $final")
        return final to elapsed / source.seconds
    }

    @Test
    fun theImportedModelVerifiesAndTwoRecordingsAreTranscribedAccurately() = runBlocking {
        val asset = store.observeAll().first().single { it.kind == VoiceAssetKind.STT }
        assertEquals(com.personal.edgeagent.domain.voice.VoiceAssetCheck.Verified, management.verify(asset.id))
        val speech = speech(resource())
        listOf(FIRST_WAV to FIRST_TEXT, SECOND_WAV to SECOND_TEXT).forEach { (wav, expected) ->
            val (heard, realTimeFactor) = transcribe(speech, wav)
            val wer = wordErrorRate(expected, heard)
            println("SPEECH $wav: word error rate ${"%.3f".format(wer)}, real-time factor ${"%.2f".format(realTimeFactor)}")
            assertTrue("$wav: heard \"$heard\" (word error rate $wer)", wer <= MAX_WORD_ERROR_RATE)
        }
    }

    @Test
    fun theModelsMemoryComesBackWhenItIsUnloaded() = runBlocking {
        fun nativeMegabytes(): Long {
            System.gc()
            return Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB
        }
        val resource = resource()
        val before = nativeMegabytes()
        resource.use { transcribe(speech(resource), FIRST_WAV) }
        val loaded = nativeMegabytes()
        resource.unload()
        val after = nativeMegabytes()
        println("SPEECH memory (native heap): $before MB before, $loaded MB with the model loaded, $after MB after unload")
        assertTrue("the model costs memory while loaded ($before -> $loaded MB)", loaded - before >= MIN_MODEL_MEGABYTES)
        assertTrue("memory came back ($loaded -> $after MB)", loaded - after >= (loaded - before) / 2)
    }

    @Test
    fun speechIsRecognisedWhetherItStartsAtOnceOrAfterAShortPause() = runBlocking {
        val speech = speech(resource())
        listOf(0.0, 0.25, 0.5, 1.0).forEach { lead ->
            val heard = transcribe(speech, FIRST_WAV, lead).first
            val wer = wordErrorRate(FIRST_TEXT, heard)
            assertTrue("lead-in $lead s: heard \"$heard\" (word error rate $wer)", wer <= MAX_WORD_ERROR_RATE)
        }
    }

    @Test
    fun aWholeSessionTurnsARecordingIntoATranscriptAndLeavesNoAudioBehind() = runBlocking {
        val granted = PermissionStatusSource { mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.GRANTED) }
        val budgets = object : ResourceBudgets {
            override val budget = MutableStateFlow(ResourceBudget(maxConcurrentAgents = 4, maxConcurrentInference = 1))
        }
        val gate = PriorityGate(1)
        val resource = resource()
        val session = DictationSession(
            WavAudioSource(readAsset(FIRST_WAV)), speech(resource), SpeechPreconditions(granted, store),
            VoiceResourceGuard(budgets, gate, { resource.unload() }, scope), gate, limits, scope,
        )
        val heard = CompletableList()
        scope.launch { session.transcripts.collect { heard.add(it) } }
        kotlinx.coroutines.delay(200)
        session.start()
        withTimeout(WAIT_MILLIS) { while (heard.isEmpty()) kotlinx.coroutines.delay(50) }
        assertTrue(wordErrorRate(FIRST_TEXT, heard.first()) <= MAX_WORD_ERROR_RATE)
        withTimeout(WAIT_MILLIS) { session.state.first { it == VoiceState.Idle } }
        assertEquals("no audio file was written anywhere", filesBefore, audioFiles())
        resource.unload()
        assertTrue(!resource.isLoaded)
    }

    @Test
    fun cancelReleasesTheMicrophoneWithinAHundredMilliseconds() = runBlocking {
        val granted = PermissionStatusSource { mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.GRANTED) }
        val budgets = object : ResourceBudgets {
            override val budget = MutableStateFlow(ResourceBudget(maxConcurrentAgents = 4, maxConcurrentInference = 1))
        }
        val gate = PriorityGate(1)
        val resource = resource()
        var stoppedAt = 0L
        val session = DictationSession(
            EndlessSilence { stoppedAt = System.nanoTime() }, speech(resource), SpeechPreconditions(granted, store),
            VoiceResourceGuard(budgets, gate, { resource.unload() }, scope), gate, limits, scope,
        )
        session.start()
        withTimeout(WAIT_MILLIS) { session.state.first { it is VoiceState.Listening } }
        kotlinx.coroutines.delay(1_000)
        val cancelledAt = System.nanoTime()
        session.cancel()
        withTimeout(WAIT_MILLIS) { while (stoppedAt == 0L) kotlinx.coroutines.delay(5) }
        val millis = (stoppedAt - cancelledAt) / 1_000_000
        println("SPEECH cancel released the audio in $millis ms")
        assertTrue("took $millis ms", millis <= MAX_CANCEL_MILLIS)
        assertEquals(VoiceState.Idle, session.state.value)
        withTimeout(WAIT_MILLIS) { while (gate.holders > 0) kotlinx.coroutines.delay(5) }
    }

    @Test
    fun aChangedModelFileIsRefusedAtLoadWithAClearReason() = runBlocking {
        val copy = File(voiceRoot, "tampered-copy").apply { deleteRecursively() }
        File(voiceRoot, STT_FOLDER).copyRecursively(copy)
        try {
            val asset = (importer.scan(emptySet()) as AppResult.Success).value.single { it.displayName == "tampered-copy" }
            val tamperedStore = MemoryVoiceAssetStore().also { it.upsert(asset) }
            val tamperedManagement = DefaultVoiceAssetManagement(tamperedStore, importer, DefaultDispatcherProvider)
            File(copy, "encoder-epoch-99-avg-1.int8.onnx").appendBytes(byteArrayOf(1))
            val loader = SpeechModelLoader(tamperedStore, tamperedManagement, limits, DefaultDispatcherProvider)
            try {
                loader.load()
                fail("a changed model must not load")
            } catch (refused: VoiceException) {
                assertEquals(VoiceError.MODEL_MISSING, refused.error)
            }
        } finally {
            copy.deleteRecursively()
        }
    }

    @Test
    fun theMicrophoneItselfDeliversFramesWhenAllowed() = runBlocking {
        DeviceShell.run("pm grant ${context.packageName} ${Manifest.permission.RECORD_AUDIO}")
        val frames = com.personal.edgeagent.voice.AndroidAudioSource(DefaultDispatcherProvider).frames()
        val got = withTimeout(WAIT_MILLIS) { frames.take(FRAMES_TO_READ).toList() }
        assertEquals(FRAMES_TO_READ, got.size)
        assertTrue("a frame is 100 ms of 16 kHz audio", got.all { it.size == FRAME_SAMPLES })
    }
}

private class CompletableList {
    private val items = java.util.concurrent.CopyOnWriteArrayList<String>()
    fun add(text: String) = items.add(text)
    fun isEmpty() = items.isEmpty()
    fun first() = items.first()
}
