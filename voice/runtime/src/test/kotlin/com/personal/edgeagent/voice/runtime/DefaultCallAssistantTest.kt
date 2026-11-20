package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.testing.FakeAudioSource
import com.personal.edgeagent.core.testing.FakeCallController
import com.personal.edgeagent.core.testing.FakeScriptStore
import com.personal.edgeagent.core.testing.FakeTranscriptStore
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallScript
import com.personal.edgeagent.domain.telecom.CallState
import com.personal.edgeagent.domain.telecom.SayRequest
import com.personal.edgeagent.domain.telecom.TurnSpeaker
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechToText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Says one scripted sentence per listening turn, then hears nothing (so the reply window runs out). */
private class SentencesSpeech(private val events: MutableList<String>, vararg sentences: String) : SpeechToText {
    private val queue = ArrayDeque(sentences.toList())

    override fun transcribe(audio: Flow<ShortArray>, format: PcmFormat): Flow<SpeechEvent> = flow {
        events += "listen"
        audio.collect { }
        val next = queue.removeFirstOrNull() ?: awaitCancellation()
        emit(SpeechEvent.Partial(next.take(1)))
        emit(SpeechEvent.Final(next))
    }
}

private class Fixture(scope: TestScope, keep: Boolean, vararg heard: String, speak: suspend (String) -> Unit = {}) {
    val events = mutableListOf<String>()
    val spoken = mutableListOf<String>()
    val controller = FakeCallController(listOf(CallInfo("c1", "5551234", CallState.ACTIVE)))
    val scripts = FakeScriptStore(listOf(CallScript("busy", "Busy", "I am busy.")))
    val transcripts = FakeTranscriptStore()
    val microphone = FakeAudioSource()
    val assistant = DefaultCallAssistant(
        controller, scripts, transcripts, microphone,
        SentencesSpeech(events, *heard),
        ReplySpeaker { text -> events += "say"; spoken += text; speak(text) },
        keepTranscripts = { keep },
        // Not backgroundScope: advanceUntilIdle does not run background work, and these tests wait for it.
        scope = CoroutineScope(StandardTestDispatcher(scope.testScheduler)),
        clock = { scope.testScheduler.currentTime },
    )
}

class DefaultCallAssistantTest {
    @Test
    fun anAnsweredCallHearsTheScriptTurnsTheSpeakerOnAndIsThenHungUp() = runTest {
        val fx = Fixture(this, keep = false)
        assertTrue(fx.assistant.assist("c1", SayRequest(scriptName = "Busy")) is AppResult.Success)
        advanceUntilIdle()
        assertEquals(listOf("I am busy."), fx.spoken)
        assertEquals(listOf("speaker:true", "hangUp:c1"), fx.controller.log)
        assertEquals("transcripts off: nothing is kept", emptyList<Any>(), fx.transcripts.transcripts.first())
        assertEquals("transcripts off: the microphone is never opened", 0, fx.microphone.opened)
    }

    @Test
    fun freeWordsThatAreAScriptNameReadThatScript() = runTest {
        val fx = Fixture(this, keep = false)
        fx.assistant.assist("c1", SayRequest(text = "busy"))
        advanceUntilIdle()
        assertEquals(listOf("I am busy."), fx.spoken)
    }

    @Test
    fun otherWordsAreSaidAsGiven() = runTest {
        val fx = Fixture(this, keep = false)
        fx.assistant.assist("c1", SayRequest(text = "The parcel is at the gate."))
        advanceUntilIdle()
        assertEquals(listOf("The parcel is at the gate."), fx.spoken)
    }

    @Test
    fun anUnknownScriptIsRefusedAtOnceAndNothingIsSaid() = runTest {
        val fx = Fixture(this, keep = false)
        assertTrue(fx.assistant.assist("c1", SayRequest(scriptName = "Nope")) is AppResult.Failure)
        assertTrue(fx.assistant.assist("c1", SayRequest()) is AppResult.Failure)
        advanceUntilIdle()
        assertTrue(fx.spoken.isEmpty() && fx.controller.log.isEmpty())
    }

    @Test
    fun withTranscriptsOnTheNoticeComesFirstAndTheOtherPersonsWordsAreKeptAsText() = runTest {
        val fx = Fixture(this, keep = true, "who is this")
        fx.assistant.assist("c1", SayRequest(scriptName = "Busy"))
        advanceUntilIdle()
        assertEquals(listOf(CALL_NOTICE, "I am busy."), fx.spoken)
        val saved = fx.transcripts.transcripts.first().single()
        assertEquals("5551234", saved.number)
        assertEquals(
            listOf(TurnSpeaker.ASSISTANT, TurnSpeaker.ASSISTANT, TurnSpeaker.OTHER),
            saved.turns.map { it.speaker },
        )
        assertEquals("who is this", saved.turns.last().text)
        assertTrue("hung up after the reply window", "hangUp:c1" in fx.controller.log)
    }

    @Test
    fun itNeverListensWhileItSpeaks() = runTest {
        val fx = Fixture(this, keep = true, "ok")
        fx.assistant.assist("c1", SayRequest(scriptName = "Busy"))
        advanceUntilIdle()
        val firstListen = fx.events.indexOf("listen")
        assertTrue("every sentence is said before the first listen", fx.events.take(firstListen).all { it == "say" })
        assertEquals(2, fx.events.take(firstListen).size)
    }

    @Test
    fun aScriptReadMidCallDoesNotHangUp() = runTest {
        val fx = Fixture(this, keep = false)
        fx.assistant.assist("c1", SayRequest(scriptName = "Busy", endCallAfter = false))
        advanceUntilIdle()
        assertFalse(fx.controller.log.any { it.startsWith("hangUp") })
    }

    @Test
    fun anOutgoingRequestWaitsForTheCallToConnect() = runTest {
        val fx = Fixture(this, keep = false)
        fx.controller.setCalls(listOf(CallInfo("c1", "5551234", CallState.DIALING)))
        fx.assistant.assist(null, SayRequest(scriptName = "Busy"))
        runCurrent()
        assertTrue("nothing is said while it is still ringing", fx.spoken.isEmpty())
        fx.controller.setCalls(listOf(CallInfo("c1", "5551234", CallState.ACTIVE)))
        advanceUntilIdle()
        assertEquals(listOf("I am busy."), fx.spoken)
    }

    @Test
    fun stopCutsTheSpeechAndDoesNotHangUp() = runTest {
        val fx = Fixture(this, keep = false, speak = { awaitCancellation() })
        fx.assistant.assist("c1", SayRequest(scriptName = "Busy"))
        runCurrent()
        fx.assistant.stop()
        advanceUntilIdle()
        assertFalse(fx.controller.log.any { it.startsWith("hangUp") })
    }

    @Test
    fun aVoiceThatFailsLeavesTheCallToThePersonAndDoesNotEndTheProcess() = runTest {
        val fx = Fixture(this, keep = false, speak = { error("no voice installed") })
        fx.assistant.assist("c1", SayRequest(scriptName = "Busy"))
        advanceUntilIdle()
        assertEquals(listOf("speaker:true", "speaker:false"), fx.controller.log)
    }
}
