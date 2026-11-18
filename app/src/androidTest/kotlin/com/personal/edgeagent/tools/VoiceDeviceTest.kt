package com.personal.edgeagent.tools

import android.os.Debug
import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.common.UuidIdGenerator
import com.personal.edgeagent.domain.agent.SupervisorStatus
import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.voice.AudioSink
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpokenReply
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceState
import com.personal.edgeagent.voice.DefaultVoiceAssetManagement
import com.personal.edgeagent.voice.SpeechModelLoader
import com.personal.edgeagent.voice.VoiceAssetImporter
import com.personal.edgeagent.voice.VoiceModelLoader
import com.personal.edgeagent.voice.runtime.DictationSession
import com.personal.edgeagent.voice.runtime.IdleResource
import com.personal.edgeagent.voice.runtime.LazySpeechSynthesizer
import com.personal.edgeagent.voice.runtime.LoadedVoice
import com.personal.edgeagent.voice.runtime.SpeechPlayer
import com.personal.edgeagent.voice.runtime.StreamingRecognizer
import com.personal.edgeagent.voice.runtime.StreamingSpeechToText
import com.personal.edgeagent.voice.runtime.VoiceLimits
import com.personal.edgeagent.voice.runtime.VoiceResourceGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.sqrt

private const val STT_FOLDER = "stt-en-zipformer-20M"
private const val TTS_FOLDER = "tts-en-ljspeech"
private const val SENTENCE = "Please plug in the charger because the battery is low."
private const val LONG_ANSWER =
    "This is a long answer that goes on for quite a while. It has many sentences so that cancelling it halfway " +
        "matters. The voice should stop as soon as it is told to stop. Nothing more should be made after that."
private const val WAIT_MILLIS = 120_000L
private const val SPEECH_RATE = 16_000
private const val BYTES_PER_MB = 1024L * 1024L
private const val MIN_VOICE_MEGABYTES = 10L
private const val MAX_LOOP_ERROR_RATE = 0.4
private const val MAX_CANCEL_MILLIS = 500L
private const val MIN_RMS = 300.0
private const val MAX_FIRST_CHUNK_MILLIS = 15_000L

/**
 * Text to speech with the real engine and the real voice (pushed with scripts/push-voice-model.ps1 as `tts-en-ljspeech`),
 * and the whole spoken round trip: a spoken request through the real speech model and the real supervisor, with the
 * answer synthesised and captured by a test speaker (the emulator's speaker is not a test oracle). Without the voice
 * these tests are skipped and the acceptance script fails: a missing model is never a pass.
 */
class VoiceDeviceTest {
    private val context = targetContext()
    private val voiceRoot = File(context.filesDir, "voice-models")
    private val store = MemoryVoiceAssetStore()
    private val importer = VoiceAssetImporter(voiceRoot, { null }, UuidIdGenerator)
    private val management = DefaultVoiceAssetManagement(store, importer, DefaultDispatcherProvider)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gate = PriorityGate(1)
    private val budgets = object : ResourceBudgets {
        override val budget: StateFlow<ResourceBudget> = MutableStateFlow(ResourceBudget(4, 1))
    }

    private class CapturingSink : AudioSink {
        val chunks = mutableListOf<PcmChunk>()
        var finished = 0
        var stopped = 0
        var stoppedAtNanos = 0L

        override suspend fun play(chunk: PcmChunk) {
            chunks += chunk
        }

        override suspend fun finish() {
            finished++
        }

        override suspend fun stop() {
            stopped++
            stoppedAtNanos = System.nanoTime()
        }

        fun samples(): ShortArray = chunks.flatMap { it.samples.toList() }.toShortArray()
        fun rate(): Int = chunks.first().format.sampleRateHz
        fun seconds(): Double = samples().size.toDouble() / rate()
    }

    @Before
    fun requireTheVoice() {
        assumeTrue("The voice is not on the device (scripts/push-voice-model.ps1)", File(voiceRoot, TTS_FOLDER).isDirectory)
        runBlocking { management.importFromAppFolder() }
    }

    @After
    fun cleanUp() {
        scope.cancel()
    }

    private fun voice() = IdleResource<LoadedVoice>(
        { VoiceModelLoader(store, management, DefaultDispatcherProvider) { 100 }.load() }, { it.close() }, WAIT_MILLIS, scope,
    )

    private fun player(voice: IdleResource<LoadedVoice>, sink: AudioSink): SpeechPlayer {
        val guard = VoiceResourceGuard(budgets, gate, { }, scope)
        return SpeechPlayer(LazySpeechSynthesizer(voice), sink, gate, guard)
    }

    private fun speechModel() = IdleResource<StreamingRecognizer>(
        { SpeechModelLoader(store, management, VoiceLimits(), DefaultDispatcherProvider).load() }, { it.close() }, WAIT_MILLIS, scope,
    )

    private fun rms(samples: ShortArray): Double = sqrt(samples.sumOf { it.toDouble() * it } / samples.size)

    /** 22.05 kHz to the 16 kHz the speech model takes, by linear interpolation: good enough for a loop-back check. */
    private fun resample(samples: ShortArray, from: Int): ShortArray {
        val out = ShortArray((samples.size.toLong() * SPEECH_RATE / from).toInt())
        for (i in out.indices) {
            val position = i.toDouble() * from / SPEECH_RATE
            val low = position.toInt().coerceAtMost(samples.size - 1)
            val high = (low + 1).coerceAtMost(samples.size - 1)
            val fraction = position - low
            out[i] = (samples[low] * (1 - fraction) + samples[high] * fraction).toInt().toShort()
        }
        return out
    }

    private fun sourceOf(samples: ShortArray) = object : com.personal.edgeagent.domain.voice.AudioSource {
        override val format = com.personal.edgeagent.domain.voice.PcmFormat.SPEECH_16K
        override fun frames() = flow { samples.toList().chunked(FRAME).forEach { emit(it.toShortArray()) } }
    }

    private suspend fun spokenBy(text: String): ShortArray {
        val sink = CapturingSink()
        player(voice(), sink).say(text)
        return resample(sink.samples(), sink.rate())
    }

    @Test
    fun theImportedVoiceVerifiesAndASentenceBecomesRealSpeech() = runBlocking {
        val asset = store.observeAll().first().single { it.kind == VoiceAssetKind.TTS }
        assertEquals(VoiceAssetCheck.Verified, management.verify(asset.id))
        val sink = CapturingSink()
        val started = System.nanoTime()
        player(voice(), sink).say(SENTENCE)
        val elapsed = (System.nanoTime() - started) / 1e9
        val seconds = sink.seconds()
        println("VOICE \"$SENTENCE\": ${"%.2f".format(seconds)}s of audio at ${sink.rate()} Hz in ${"%.2f".format(elapsed)}s")
        assertEquals("the voice's own rate", 22_050, sink.rate())
        assertTrue("a sentence lasts a second or more, not $seconds s", seconds in 1.0..8.0)
        assertTrue("the audio is not silence (rms ${rms(sink.samples())})", rms(sink.samples()) > MIN_RMS)
        assertTrue("the speaker is told the speech is over", sink.finished == 1 && sink.stopped == 0)
        assertEquals(0, gate.holders)
    }

    @Test
    fun theSpeechCanBeUnderstoodByTheSpeechModel() = runBlocking {
        assumeTrue("The speech model is not on the device", File(voiceRoot, STT_FOLDER).isDirectory)
        // The voice adds a little randomness (see L122): the best of three tellings must be understood.
        val best = (1..3).minOf {
            val heard = StreamingSpeechToText(speechModel(), Dispatchers.Default)
                .transcribe(sourceOf(spokenBy(SENTENCE)).frames(), com.personal.edgeagent.domain.voice.PcmFormat.SPEECH_16K)
                .toList().filterIsInstance<SpeechEvent.Final>().lastOrNull()?.text.orEmpty()
            wordErrorRate(SENTENCE.uppercase().trimEnd('.'), heard).also { wer ->
                println("VOICE loop-back: \"$heard\" (word error rate ${"%.2f".format(wer)})")
            }
        }
        assertTrue("best word error rate $best", best <= MAX_LOOP_ERROR_RATE)
    }

    @Test
    fun cancellingStopsTheVoiceQuicklyAndFreesEverything() = runBlocking {
        val sink = CapturingSink()
        val job = scope.launch { player(voice(), sink).say(LONG_ANSWER) }
        withTimeout(MAX_FIRST_CHUNK_MILLIS) { while (sink.chunks.isEmpty()) kotlinx.coroutines.yield() }
        val before = System.nanoTime()
        job.cancel()
        job.join()
        val millis = (sink.stoppedAtNanos - before) / 1_000_000
        println("VOICE the speaker was cut $millis ms after cancel; the engine finished its sentence by ${(System.nanoTime() - before) / 1_000_000} ms")
        assertEquals(1, sink.stopped)
        assertTrue("the speaker was cut $millis ms after cancel", millis in 0..MAX_CANCEL_MILLIS)
        assertEquals(0, gate.holders)
    }

    @Test
    fun theVoicesMemoryComesBackWhenItIsUnloaded() = runBlocking {
        fun nativeMegabytes(): Long {
            System.gc()
            return Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB
        }
        val resource = voice()
        val before = nativeMegabytes()
        player(resource, CapturingSink()).say("Hello there.")
        val loaded = nativeMegabytes()
        resource.unload()
        val after = nativeMegabytes()
        println("VOICE memory (native heap): $before MB before, $loaded MB loaded, $after MB after unload")
        assertTrue("the voice costs memory while loaded ($before -> $loaded MB)", loaded - before >= MIN_VOICE_MEGABYTES)
        assertTrue("memory came back ($loaded -> $after MB)", loaded - after >= (loaded - before) / 2)
    }

    @Test
    fun aSpokenRequestGoesThroughTheRealSupervisorAndTheAnswerIsSpokenBack() = runBlocking {
        assumeTrue("The speech model is not on the device", File(voiceRoot, STT_FOLDER).isDirectory)
        val supervisor = tools().agentSupervisor()
        val sink = CapturingSink()
        val voice = voice()
        val guard = VoiceResourceGuard(budgets, gate, { }, scope)
        // The voice adds a little randomness, so the same sentence is not always heard the same way by the speech model
        // (see L122); the request is spoken again, at most four times, until the planner can take it.
        var lastSession: DictationSession? = null
        var lastReport: com.personal.edgeagent.domain.agent.SupervisorReport? = null
        for (attempt in 1..MAX_ATTEMPTS) {
            val current = DictationSession(
                sourceOf(spokenBy("Please tell me, what is my battery status?")),
                StreamingSpeechToText(speechModel(), Dispatchers.Default),
                { null }, guard, gate, VoiceLimits(), scope, player(voice, sink),
            )
            val transcript = CompletableTranscript()
            scope.launch { current.transcripts.collect { transcript.value.complete(it) } }
            kotlinx.coroutines.delay(SETTLE_MILLIS)
            current.start()
            val request = withTimeout(WAIT_MILLIS) { transcript.value.await() }
            println("VOICE round trip attempt $attempt: heard \"$request\"")
            lastSession = current
            val handled = supervisor.handle(request)
            lastReport = handled
            if (handled.status == SupervisorStatus.COMPLETED) break
        }
        val report = checkNotNull(lastReport)
        println("VOICE round trip: status ${report.status}, answer \"${report.answer.take(60)}\"")
        val session = checkNotNull(lastSession)
        session.speak(SpokenReply.of(report))
        withTimeout(WAIT_MILLIS) { session.state.first { it is VoiceState.Speaking } }
        withTimeout(WAIT_MILLIS) { session.state.first { it == VoiceState.Idle } }
        assertEquals("the request was understood well enough to run", SupervisorStatus.COMPLETED, report.status)
        assertTrue("it was the battery question: ${report.answer}", report.answer.contains("Battery"))
        assertTrue("the answer was spoken (${sink.seconds()} s)", sink.chunks.isNotEmpty() && rms(sink.samples()) > MIN_RMS)
        assertEquals(1, sink.finished)
        assertEquals(0, gate.holders)
    }

    private class CompletableTranscript {
        val value = kotlinx.coroutines.CompletableDeferred<String>()
    }

    private companion object {
        const val FRAME = 1_600
        const val SETTLE_MILLIS = 200L
        const val MAX_ATTEMPTS = 4
    }
}
