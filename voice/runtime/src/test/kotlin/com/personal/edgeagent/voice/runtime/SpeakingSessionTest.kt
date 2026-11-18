package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.testing.FakeAudioSink
import com.personal.edgeagent.core.testing.FakeAudioSource
import com.personal.edgeagent.core.testing.FakeResourceBudgets
import com.personal.edgeagent.core.testing.FakeSpeechToText
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechSynthesizer
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import com.personal.edgeagent.domain.voice.VoiceState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading an answer aloud through the session: states, cancel, barge-in, failures. */
@OptIn(ExperimentalCoroutinesApi::class)
class SpeakingSessionTest {
    private val gate = PriorityGate(1)
    private val said = mutableListOf<String>()

    private fun TestScope.session(speaker: ReplySpeaker): DictationSession {
        val guard = VoiceResourceGuard(FakeResourceBudgets(), gate, { }, backgroundScope)
        val heard = FakeSpeechToText(listOf(SpeechEvent.Final("hello")))
        return DictationSession(
            FakeAudioSource(listOf(ShortArray(160))), heard, { null }, guard, gate, VoiceLimits(), backgroundScope,
            speaker,
        )
    }

    @Test
    fun speakingMovesToSpeakingAndBackToIdleWhenDone() = runTest {
        val finish = CompletableDeferred<Unit>()
        val session = session { text -> said += text; finish.await() }
        session.speak("All done.")
        runCurrent()
        assertEquals(VoiceState.Speaking("All done."), session.state.value)
        finish.complete(Unit)
        runCurrent()
        assertEquals(VoiceState.Idle, session.state.value)
        assertEquals(listOf("All done."), said)
    }

    @Test
    fun cancelStopsTheSpeechAtOnce() = runTest {
        var stopped = false
        val session = session { _ ->
            try {
                CompletableDeferred<Unit>().await()
            } finally {
                stopped = true
            }
        }
        session.speak("A long answer.")
        runCurrent()
        session.cancel()
        runCurrent()
        assertEquals(VoiceState.Idle, session.state.value)
        assertTrue("the speaker was told to stop", stopped)
    }

    @Test
    fun startingToListenWhileSpeakingStopsTheSpeechFirst() = runTest {
        var stopped = false
        val session = session { _ ->
            try {
                CompletableDeferred<Unit>().await()
            } finally {
                stopped = true
            }
        }
        session.speak("Talking.")
        runCurrent()
        session.start()
        runCurrent()
        assertTrue(stopped)
        assertTrue(session.state.value !is VoiceState.Speaking)
    }

    @Test
    fun speakingIsIgnoredWhileListeningAndForBlankText() = runTest {
        val session = session { text -> said += text }
        session.speak("   ")
        runCurrent()
        assertEquals(VoiceState.Idle, session.state.value)
        session.start()
        session.speak("not now")
        runCurrent()
        assertTrue(said.isEmpty())
    }

    @Test
    fun aMissingVoiceIsReportedWithItsOwnReasonAndTheSessionRecovers() = runTest {
        val session = session { throw VoiceException(VoiceError.VOICE_MODEL_MISSING, "none") }
        session.speak("Hello.")
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.VOICE_MODEL_MISSING), session.state.value)
        session.speak("Again.")
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.VOICE_MODEL_MISSING), session.state.value)
    }

    @Test
    fun anUnexpectedSpeechFailureIsAnEngineFailure() = runTest {
        val session = session { error("boom") }
        session.speak("Hello.")
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.ENGINE_FAILURE), session.state.value)
    }

    @Test
    fun aVoiceThatNeverStartsDoesNotHoldTheGate() = runTest {
        val synth = SpeechSynthesizer { _ -> flow { emit(PcmChunk(ShortArray(2), PcmFormat(22_050))) } }
        val sink = FakeAudioSink()
        val guard = VoiceResourceGuard(FakeResourceBudgets(), gate, { }, backgroundScope)
        val session = session(SpeechPlayer(synth, sink, gate, guard))
        session.speak("Hello there.")
        runCurrent()
        assertEquals(VoiceState.Idle, session.state.value)
        assertEquals(0, gate.holders)
        assertEquals(1, sink.finishCount)
    }
}
