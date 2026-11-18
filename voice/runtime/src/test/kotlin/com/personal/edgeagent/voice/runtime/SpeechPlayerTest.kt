package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.testing.FakeAudioSink
import com.personal.edgeagent.core.testing.FakeResourceBudgets
import com.personal.edgeagent.core.testing.FakeSpeechSynthesizer
import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechSynthesizer
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechPlayerTest {
    private val sink = FakeAudioSink()
    private val gate = PriorityGate(1)
    private val budgets = FakeResourceBudgets()
    private val timings = mutableListOf<String>()
    private var clock = 0L

    private fun TestScope.player(synth: SpeechSynthesizer): SpeechPlayer =
        SpeechPlayer(
            synth, sink, gate, VoiceResourceGuard(budgets, gate, { }, backgroundScope),
            VoiceTelemetry { stage, _ -> timings += stage }, { clock += 5; clock },
        )

    @Test
    fun anAnswerIsSpokenSentenceBySentenceAndTheSpeakerIsReleased() = runTest {
        val synth = FakeSpeechSynthesizer()
        player(synth).say("First sentence. Second sentence.")
        assertEquals(listOf("First sentence.", "Second sentence."), synth.spoken)
        assertEquals(2, sink.played.size)
        assertEquals(1, sink.finishCount)
        assertEquals(0, sink.stopCount)
        assertEquals("the gate is free again", 0, gate.holders)
    }

    @Test
    fun markupIsNotHandedToTheVoice() = runTest {
        val synth = FakeSpeechSynthesizer()
        player(synth).say("**Done** see https://example.com now.")
        assertEquals(listOf("Done see now."), synth.spoken)
    }

    @Test
    fun anEmptyAnswerSaysNothingAndTouchesNoSpeaker() = runTest {
        val synth = FakeSpeechSynthesizer()
        player(synth).say("```code```")
        assertTrue(synth.spoken.isEmpty())
        assertEquals(0, sink.finishCount)
        assertEquals(0, sink.stopCount)
    }

    @Test
    fun timingsAreReportedAsStagesOnly() = runTest {
        player(FakeSpeechSynthesizer()).say("Hello there.")
        assertEquals(listOf("tts.first_audio", "tts.total"), timings)
    }

    @Test
    fun cancellingStopsTheSpeakerAtOnceAndFreesTheGate() = runTest {
        val release = CompletableDeferred<Unit>()
        val slow = SpeechSynthesizer { _ ->
            flow {
                emit(PcmChunk(ShortArray(4), PcmFormat(22_050)))
                release.await()
            }
        }
        val job = backgroundScope.launch { player(slow).say("A long answer. And more.") }
        runCurrent()
        assertEquals(1, sink.played.size)
        job.cancel()
        runCurrent()
        assertEquals(1, sink.stopCount)
        assertEquals(0, sink.finishCount)
        assertEquals(0, gate.holders)
    }

    @Test
    fun aFailingVoiceStopsTheSpeakerAndTheErrorReachesTheCaller() = runTest {
        val missing = VoiceException(VoiceError.VOICE_MODEL_MISSING, "none")
        val broken = SpeechSynthesizer { _ -> flow<PcmChunk> { throw missing } }
        val failure = runCatching { player(broken).say("Hello there.") }.exceptionOrNull()
        assertEquals(VoiceError.VOICE_MODEL_MISSING, (failure as VoiceException).error)
        assertEquals(1, sink.stopCount)
        assertEquals(0, gate.holders)
        assertFalse("no total timing for a failure", timings.contains("tts.total"))
    }

    @Test
    fun aBudgetThatRefusesModelsMeansNoSpeech() = runTest {
        budgets.set(ResourceBudget(1, 1, allowModelLoad = false))
        val synth = FakeSpeechSynthesizer()
        val failure = runCatching { player(synth).say("Hello there.") }.exceptionOrNull()
        assertEquals(VoiceError.RESOURCE_LIMIT, (failure as VoiceException).error)
        assertTrue(synth.spoken.isEmpty())
    }
}
