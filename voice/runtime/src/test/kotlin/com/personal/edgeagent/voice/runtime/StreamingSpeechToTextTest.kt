package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A scripted engine: after each frame it reports the next text, and an endpoint when the script says so. */
private class ScriptedStream(private val texts: List<String>, private val endpointAt: Int?) : RecognitionStream {
    var frames = 0
    var finished = false
    var closed = false
    var pending = 0
    var floats = emptyList<Float>()
    val silences = mutableListOf<Int>()
    val silenceAfterFrames = mutableListOf<Int>()

    /** Silence is counted apart from speech, so the script follows the audio frames only. */
    override fun accept(samples: FloatArray, sampleRateHz: Int) {
        pending = 1
        if (samples.all { it == 0f }) {
            silences += samples.size
            silenceAfterFrames += frames
            return
        }
        frames++
        floats = samples.toList()
    }

    override fun isReady() = pending > 0

    override fun decode() {
        pending--
    }

    override fun text() =
        if (finished) texts.lastOrNull().orEmpty() else texts.getOrElse(frames - 1) { texts.lastOrNull().orEmpty() }

    override fun isEndpoint() = endpointAt == frames

    override fun finish() {
        finished = true
    }

    override fun close() {
        closed = true
    }
}

private class ScriptedRecognizer(val stream: ScriptedStream) : StreamingRecognizer {
    var closed = false
    override fun createStream(): RecognitionStream = stream
    override fun close() {
        closed = true
    }
}

class StreamingSpeechToTextTest {
    private val format = PcmFormat.SPEECH_16K

    private fun frames(count: Int) = flow { repeat(count) { emit(ShortArray(4) { 16384 }) } }

    private fun TestScope.speech(recognizer: ScriptedRecognizer) = StreamingSpeechToText(
        IdleResource({ recognizer }, { it.close() }, 10_000, backgroundScope),
        UnconfinedTestDispatcher(testScheduler),
    )

    @Test
    fun partialsFollowTheTextAndTheEndpointGivesTheFinalAndStopsReadingAudio() = runTest {
        val stream = ScriptedStream(listOf("", "open", "open the", "open the settings", "x"), endpointAt = 4)
        var consumed = 0
        val audio = flow { repeat(10) { consumed++; emit(ShortArray(4) { 100 }) } }
        val events = speech(ScriptedRecognizer(stream)).transcribe(audio, format).toList()
        assertEquals(
            listOf(
                SpeechEvent.Partial("open"), SpeechEvent.Partial("open the"), SpeechEvent.Final("open the settings"),
            ),
            events,
        )
        assertTrue("it stopped asking for audio after the endpoint", consumed < 10)
        assertTrue(stream.closed)
    }

    @Test
    fun anUnchangedTextIsNotRepeated() = runTest {
        val stream = ScriptedStream(listOf("hi", "hi", "hi"), endpointAt = null)
        val events = speech(ScriptedRecognizer(stream)).transcribe(frames(3), format).toList()
        assertEquals(listOf(SpeechEvent.Partial("hi"), SpeechEvent.Final("hi")), events)
    }

    @Test
    fun ifTheAudioEndsFirstWhatWasHeardIsTheResultAndTheEngineIsToldItIsOver() = runTest {
        val stream = ScriptedStream(listOf("good", "good morning"), endpointAt = null)
        val events = speech(ScriptedRecognizer(stream)).transcribe(frames(2), format).toList()
        assertEquals(SpeechEvent.Final("good morning"), events.last())
        assertTrue(stream.finished)
    }

    @Test
    fun halfASecondOfSilenceGoesInFirstAndHalfASecondGoesInAtTheEnd() = runTest {
        val stream = ScriptedStream(listOf("hi"), endpointAt = null)
        speech(ScriptedRecognizer(stream)).transcribe(frames(1), format).toList()
        assertEquals(listOf(8_000, 8_000), stream.silences)
        assertEquals("lead-in before the first frame, tail after the last", listOf(0, 1), stream.silenceAfterFrames)
    }

    @Test
    fun silenceGivesNoEventsAtAll() = runTest {
        val stream = ScriptedStream(listOf("", "", ""), endpointAt = null)
        assertTrue(speech(ScriptedRecognizer(stream)).transcribe(frames(3), format).toList().isEmpty())
    }

    @Test
    fun samplesAreScaledToMinusOneToOne() = runTest {
        val stream = ScriptedStream(listOf("a"), endpointAt = null)
        speech(ScriptedRecognizer(stream)).transcribe(frames(1), format).toList()
        assertEquals(listOf(0.5f, 0.5f, 0.5f, 0.5f), stream.floats)
    }

    @Test
    fun theStreamIsClosedAndTheModelKeptForTheIdleTimeEvenWhenTheAudioFails() = runTest {
        val stream = ScriptedStream(listOf("a"), endpointAt = null)
        val recognizer = ScriptedRecognizer(stream)
        val broken = flow<ShortArray> { error("microphone gone") }
        assertTrue(runCatching { speech(recognizer).transcribe(broken, format).toList() }.isFailure)
        assertTrue(stream.closed)
        assertTrue("the model is not closed by a failed session", !recognizer.closed)
    }
}
