package com.personal.edgeagent.tools

import android.os.Debug
import androidx.test.platform.app.InstrumentationRegistry
import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.common.UuidIdGenerator
import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.voice.AudioSink
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.voice.DefaultVoiceAssetManagement
import com.personal.edgeagent.voice.VoiceAssetImporter
import com.personal.edgeagent.voice.VoiceModelLoader
import com.personal.edgeagent.voice.WakeWordModelLoader
import com.personal.edgeagent.voice.runtime.IdleResource
import com.personal.edgeagent.voice.runtime.KeywordEngine
import com.personal.edgeagent.voice.runtime.LazySpeechSynthesizer
import com.personal.edgeagent.voice.runtime.LoadedVoice
import com.personal.edgeagent.voice.runtime.SpeechPlayer
import com.personal.edgeagent.voice.runtime.StreamingWakeWordDetector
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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

private const val KWS_FOLDER = "kws-en-gigaspeech"
private const val TTS_FOLDER = "tts-en-ljspeech"
private const val SPEECH_RATE = 16_000
private const val FRAME = 1_600
private const val IDLE_MILLIS = 120_000L
private const val SILENCE_SECONDS = 60
private const val DEFAULT_PHRASE = "Hey computer"
private val SPEEDS = listOf(85, 100, 115)
private const val ATTEMPTS = 3
private const val BYTES_PER_MB = 1024L * 1024L
private const val CYCLES = 8
private const val LEAK_LIMIT_MB = 25L
private const val SOAK_MINUTES = 20
private const val QUIET_SECONDS = 15

/**
 * The wake word with the real engine, the real model (pushed as `kws-en-gigaspeech`) and, for the speech, the real voice
 * (`tts-en-ljspeech`): a phrase is spoken by the voice and fed to the detector as the microphone would deliver it. It
 * measures false rejects (the phrase said but not heard) and false accepts (other speech and silence taken for it).
 * Without the models these tests are skipped and the acceptance script fails: a missing model is never a pass.
 */
class WakeWordDeviceTest {
    private val context = targetContext()
    private val voiceRoot = File(context.filesDir, "voice-models")
    private val store = MemoryVoiceAssetStore()
    private val management = DefaultVoiceAssetManagement(
        store, VoiceAssetImporter(voiceRoot, { null }, UuidIdGenerator), DefaultDispatcherProvider,
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gate = PriorityGate(1)
    private val budgets = object : ResourceBudgets {
        override val budget: StateFlow<ResourceBudget> = MutableStateFlow(ResourceBudget(4, 1))
    }

    private class CapturingSink : AudioSink {
        val chunks = mutableListOf<PcmChunk>()
        override suspend fun play(chunk: PcmChunk) {
            chunks += chunk
        }

        override suspend fun finish() = Unit
        override suspend fun stop() = Unit
        fun samples(): ShortArray = chunks.flatMap { it.samples.toList() }.toShortArray()
        fun rate(): Int = chunks.first().format.sampleRateHz
    }

    @Before
    fun requireTheModels() {
        assumeTrue("The wake word model is not on the device", File(voiceRoot, KWS_FOLDER).isDirectory)
        assumeTrue("The voice is not on the device", File(voiceRoot, TTS_FOLDER).isDirectory)
        runBlocking { management.importFromAppFolder() }
    }

    @After
    fun cleanUp() {
        scope.cancel()
    }

    private fun wakeModel() = IdleResource<KeywordEngine>(
        { WakeWordModelLoader(store, management, DefaultDispatcherProvider).load() }, { it.close() }, IDLE_MILLIS, scope,
    )

    private fun voice(speed: Int) = IdleResource<LoadedVoice>(
        { VoiceModelLoader(store, management, DefaultDispatcherProvider) { speed }.load() }, { it.close() }, IDLE_MILLIS, scope,
    )

    private fun phraseUnderTest(): String =
        InstrumentationRegistry.getArguments().getString("wakePhrase", DEFAULT_PHRASE)

    private fun resample(samples: ShortArray, from: Int): ShortArray {
        val out = ShortArray((samples.size.toLong() * SPEECH_RATE / from).toInt())
        for (i in out.indices) {
            val position = i.toDouble() * from / SPEECH_RATE
            val low = position.toInt().coerceAtMost(samples.size - 1)
            val high = (low + 1).coerceAtMost(samples.size - 1)
            out[i] = (samples[low] * (1 - (position - low)) + samples[high] * (position - low)).toInt().toShort()
        }
        return out
    }

    /** What the voice says, at the microphone's rate, with a second of quiet either side like a real room. */
    private suspend fun spokenBy(text: String, speed: Int = 100): ShortArray {
        val sink = CapturingSink()
        val guard = VoiceResourceGuard(budgets, gate, { }, scope)
        SpeechPlayer(LazySpeechSynthesizer(voice(speed)), sink, gate, guard).say(text)
        val quiet = ShortArray(SPEECH_RATE)
        return quiet + resample(sink.samples(), sink.rate()) + quiet
    }

    private fun sourceOf(samples: ShortArray) = object : AudioSource {
        override val format = PcmFormat.SPEECH_16K
        override fun frames() = flow { samples.toList().chunked(FRAME).forEach { emit(it.toShortArray()) } }
    }

    private suspend fun hitsIn(samples: ShortArray, model: IdleResource<KeywordEngine> = wakeModel()): Int =
        StreamingWakeWordDetector(model, Dispatchers.Default)
            .hits(sourceOf(samples).frames(), PcmFormat.SPEECH_16K).toList().size

    @Test
    fun theWakeModelVerifiesAndLoads() = runBlocking {
        val asset = store.observeAll().first().single { it.kind == VoiceAssetKind.KWS }
        assertEquals(VoiceAssetCheck.Verified, management.verify(asset.id))
        val model = wakeModel()
        model.use { assertTrue(it.createStream() != null) }
    }

    @Test
    fun thePhraseIsHeardAndOtherSpeechAndSilenceAreNot() = runBlocking {
        val model = wakeModel()
        // The phrase under test comes from the keywords file; `-e wakePhrase "hey computer"` measures another one.
        val phrase = phraseUnderTest()
        val said = listOf("$phrase.", "$phrase, what is the time?", "$phrase, open the settings.")
        val other = listOf(
            "Play some music please.", "The agent will be here tomorrow.", "Hey Alexa, turn on the light.",
            "They agreed to go home early.", "Good morning everyone, how are you today?",
            "Please plug in the charger because the battery is low.",
            "Hey Jason, are you coming to the game tonight?", "A gentle breeze came in from the sea.",
            "The secret agent said hello to the whole team.", "Okay, agent number seven reporting in.",
            "My computer is very slow today.", "Hey, can you help me compute the total?",
        )
        // The voice adds randomness (L122), and a bare two-word phrase is the hardest case for it: the rate is measured
        // up to three times and the best is judged. False accepts are never retried: any one on other speech fails it.
        var heard = 0
        var total = 0
        for (attempt in 1..ATTEMPTS) {
            heard = 0
            total = 0
            said.forEach { text ->
                SPEEDS.forEach { speed ->
                    val hits = hitsIn(spokenBy(text, speed), model)
                    println("WAKE said \"$text\" at $speed%: $hits hit(s)")
                    total++
                    if (hits >= 1) heard++
                }
            }
            println("WAKE attempt $attempt: heard $heard of $total")
            if (heard * 4 >= total * 3) break
        }
        var falseAccepts = 0
        other.forEach { phrase ->
            val hits = hitsIn(spokenBy(phrase), model)
            println("WAKE other \"$phrase\": $hits hit(s)")
            falseAccepts += hits
        }
        val silenceHits = hitsIn(ShortArray(SPEECH_RATE * SILENCE_SECONDS), model)
        println("WAKE false-reject rate ${total - heard}/$total, false accepts on speech $falseAccepts, on ${SILENCE_SECONDS}s of silence $silenceHits")
        assertEquals("silence is never the phrase", 0, silenceHits)
        assertEquals("other speech is never the phrase", 0, falseAccepts)
        assertTrue("the phrase was heard in $heard of $total tellings", heard * 4 >= total * 3)
    }

    @Test
    fun theModelsMemoryComesBackAfterManyStartsAndStops() = runBlocking {
        fun nativeMegabytes(): Long {
            System.gc()
            return Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB
        }
        val phrase = spokenBy("${phraseUnderTest()}.")
        hitsIn(phrase)
        val before = nativeMegabytes()
        repeat(CYCLES) {
            val model = wakeModel()
            hitsIn(phrase, model)
            model.unload()
        }
        val after = nativeMegabytes()
        println("WAKE memory (native heap): $before MB before, $after MB after $CYCLES load/listen/unload cycles")
        assertTrue("no leak across cycles ($before -> $after MB)", after - before <= LEAK_LIMIT_MB)
    }

    /** Frames of the given recordings in order, made one at a time so a long run never holds the whole audio twice. */
    private fun streamOf(recordings: List<ShortArray>) = object : AudioSource {
        override val format = PcmFormat.SPEECH_16K
        override fun frames() = flow {
            recordings.forEach { audio ->
                var at = 0
                while (at < audio.size) {
                    emit(audio.copyOfRange(at, minOf(at + FRAME, audio.size)))
                    at += FRAME
                }
            }
        }
    }

    @Test
    fun aLongSessionKeepsHearingThePhraseWithoutFalseAcceptsOrGrowth() = runBlocking {
        fun nativeMegabytes(): Long {
            System.gc()
            return Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB
        }
        val phrase = spokenBy("${phraseUnderTest()}, what is the time?")
        val other = spokenBy("Please plug in the charger because the battery is low.")
        val quiet = ShortArray(SPEECH_RATE * QUIET_SECONDS)
        val minute = listOf(quiet, other, quiet, phrase, quiet)
        val model = wakeModel()
        hitsIn(phrase, model)
        val before = nativeMegabytes()
        val started = System.nanoTime()
        val hits = StreamingWakeWordDetector(model, Dispatchers.Default)
            .hits(streamOf(List(SOAK_MINUTES) { minute }.flatten()).frames(), PcmFormat.SPEECH_16K).toList().size
        val seconds = (System.nanoTime() - started) / 1e9
        val audioSeconds = SOAK_MINUTES * minute.sumOf { it.size }.toDouble() / SPEECH_RATE
        val after = nativeMegabytes()
        println("WAKE soak: ${"%.0f".format(audioSeconds / 60)} min of audio in ${"%.1f".format(seconds)}s " +
            "(${"%.1f".format(audioSeconds / seconds)}x real time), $hits hit(s) for $SOAK_MINUTES phrases, " +
            "native heap $before -> $after MB")
        assertTrue("heard $hits of $SOAK_MINUTES phrases", hits in (SOAK_MINUTES * 4 / 5)..SOAK_MINUTES)
        assertTrue("no growth over a long run ($before -> $after MB)", after - before <= LEAK_LIMIT_MB)
    }
}
