package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.testing.FakeAudioSource
import com.personal.edgeagent.core.testing.FakeResourceBudgets
import com.personal.edgeagent.core.testing.FakeSpeechToText
import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechToText
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import com.personal.edgeagent.domain.voice.VoiceState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DictationSessionTest {
    private val frame = ShortArray(160) { 100 }
    private val budgets = FakeResourceBudgets()
    private val gate = PriorityGate(1)
    private val limits = VoiceLimits(
        maxUtteranceMillis = 10_000, endOfSpeechSilenceMillis = 1_000, noSpeechTimeoutMillis = 3_000,
    )
    private var preconditions: VoicePreconditions = VoicePreconditions { null }
    private val heard = mutableListOf<String>()

    private fun TestScope.session(
        speech: SpeechToText,
        source: FakeAudioSource = FakeAudioSource(listOf(frame, frame)),
    ): DictationSession {
        val guard = VoiceResourceGuard(budgets, gate, { }, backgroundScope)
        return DictationSession(source, speech, preconditions, guard, gate, limits, backgroundScope)
            .also { session -> backgroundScope.launch { session.transcripts.collect { heard += it } } }
    }

    private suspend fun cancelledWhenStopped(onStop: () -> Unit) {
        try {
            awaitCancellation()
        } finally {
            onStop()
        }
    }

    @Test
    fun aSpokenRequestEndsWithItsFinalTextAndBackAtIdle() = runTest {
        val session = session(FakeSpeechToText(listOf(SpeechEvent.Partial("open"), SpeechEvent.Final("open settings"))))
        runCurrent()
        session.start()
        runCurrent()
        assertEquals(listOf("open settings"), heard)
        assertEquals(VoiceState.Idle, session.state.value)
    }

    @Test
    fun partialsAreShownWhileListening() = runTest {
        val release = CompletableDeferred<Unit>()
        val speech = SpeechToText { _, _ ->
            flow {
                emit(SpeechEvent.Partial("open the"))
                release.await()
                emit(SpeechEvent.Final("open the door"))
            }
        }
        val session = session(speech)
        runCurrent()
        session.start()
        runCurrent()
        assertEquals(VoiceState.Listening("open the"), session.state.value)
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("open the door"), heard)
    }

    @Test
    fun noWordsInTimeIsNoSpeechAndTheMicrophoneIsReleased() = runTest {
        var cancelled = false
        val speech = SpeechToText { _, _ -> flow { cancelledWhenStopped { cancelled = true } } }
        val session = session(speech)
        runCurrent()
        session.start()
        advanceTimeBy(2_999)
        assertTrue(session.state.value is VoiceState.Listening)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.NO_SPEECH), session.state.value)
        assertTrue("the recogniser was stopped", cancelled)
        assertEquals("the gate is free again", 0, gate.holders)
    }

    @Test
    fun aSlowModelLoadIsNotCountedAsSilence() = runTest {
        val speech = object : SpeechToText {
            override suspend fun prepare() = delay(20_000)
            override fun transcribe(audio: Flow<ShortArray>, format: PcmFormat) =
                flowOf<SpeechEvent>(SpeechEvent.Final("open settings"))
        }
        val session = session(speech)
        runCurrent()
        session.start()
        advanceTimeBy(19_000)
        assertTrue("still getting ready, not an error", session.state.value !is VoiceState.Error)
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(listOf("open settings"), heard)
    }

    @Test
    fun speechThatNeverEndsStopsAtTheLongestUtterance() = runTest {
        val speech = SpeechToText { _, _ -> flow { emit(SpeechEvent.Partial("blah")); awaitCancellation() } }
        val session = session(speech)
        runCurrent()
        session.start()
        advanceTimeBy(10_001)
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.TIMEOUT), session.state.value)
        assertEquals(0, gate.holders)
    }

    @Test
    fun ifTheAudioEndsAfterPartialsThatTextIsTheResult() = runTest {
        val session = session(FakeSpeechToText(listOf(SpeechEvent.Partial("almost done"))))
        runCurrent()
        session.start()
        runCurrent()
        assertEquals(listOf("almost done"), heard)
        assertEquals(VoiceState.Idle, session.state.value)
    }

    @Test
    fun aBlankFinalTextIsNoSpeech() = runTest {
        val session = session(FakeSpeechToText(listOf(SpeechEvent.Final("   "))))
        runCurrent()
        session.start()
        runCurrent()
        assertTrue(heard.isEmpty())
        assertEquals(VoiceState.Error(VoiceError.NO_SPEECH), session.state.value)
    }

    @Test
    fun theEnginesOwnFailureIsReported() = runTest {
        val session = session(FakeSpeechToText(listOf(SpeechEvent.Failed(VoiceError.RESOURCE_LIMIT))))
        runCurrent()
        session.start()
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.RESOURCE_LIMIT), session.state.value)
    }

    @Test
    fun anExceptionFromTheEngineIsAnEngineFailureAndAVoiceExceptionKeepsItsReason() = runTest {
        val broken = SpeechToText { _, _ -> flow { error("native crash") } }
        val session = session(broken)
        runCurrent()
        session.start()
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.ENGINE_FAILURE), session.state.value)

        val noModel = SpeechToText { _, _ -> flow { throw VoiceException(VoiceError.MODEL_MISSING, "gone") } }
        val second = session(noModel)
        runCurrent()
        second.start()
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.MODEL_MISSING), second.state.value)
    }

    @Test
    fun aRefusedPreconditionNeverOpensTheMicrophone() = runTest {
        preconditions = VoicePreconditions { VoiceError.PERMISSION_DENIED }
        val source = FakeAudioSource(listOf(frame))
        val session = session(FakeSpeechToText(listOf(SpeechEvent.Final("x"))), source)
        runCurrent()
        session.start()
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.PERMISSION_DENIED), session.state.value)
        assertEquals(0, source.opened)
    }

    @Test
    fun aPhoneThatCannotSpareTheResourcesRefusesToListen() = runTest {
        budgets.set(ResourceBudget(1, 0, allowModelLoad = false, unloadModel = true))
        val source = FakeAudioSource(listOf(frame))
        val session = session(FakeSpeechToText(listOf(SpeechEvent.Final("x"))), source)
        runCurrent()
        session.start()
        runCurrent()
        assertEquals(VoiceState.Error(VoiceError.RESOURCE_LIMIT), session.state.value)
        assertEquals(0, source.opened)
    }

    @Test
    fun cancelStopsListeningAtOnceAndReleasesTheGate() = runTest {
        var cancelled = false
        val speech = SpeechToText { _, _ -> flow { cancelledWhenStopped { cancelled = true } } }
        val session = session(speech)
        runCurrent()
        session.start()
        runCurrent()
        assertEquals(1, gate.holders)
        session.cancel()
        runCurrent()
        assertEquals(VoiceState.Idle, session.state.value)
        assertTrue(cancelled)
        assertEquals(0, gate.holders)
        assertTrue(heard.isEmpty())
    }

    @Test
    fun aSecondStartWhileListeningIsIgnoredAndAnErrorCanBeLeftByStartingAgain() = runTest {
        var runs = 0
        val speech = SpeechToText { _, _ -> flow { runs++; awaitCancellation() } }
        val session = session(speech)
        runCurrent()
        session.start()
        runCurrent()
        session.start()
        runCurrent()
        assertEquals(1, runs)

        advanceTimeBy(3_100)
        runCurrent()
        assertTrue(session.state.value is VoiceState.Error)
        session.start()
        runCurrent()
        assertEquals(2, runs)
        assertFalse(session.state.value is VoiceState.Error)
    }
}
