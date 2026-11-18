package com.personal.edgeagent.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceReducerTest {
    private fun reduce(state: VoiceState, vararg events: VoiceEvent): VoiceState =
        events.fold(state) { current, event -> VoiceReducer.reduce(current, event) }

    @Test
    fun aFullRoundTripEndsIdle() {
        val end = reduce(
            VoiceState.Idle,
            VoiceEvent.StartRequested,
            VoiceEvent.PartialHeard("open"),
            VoiceEvent.SpeechEnded,
            VoiceEvent.FinalHeard(" open settings "),
            VoiceEvent.Answered("Done"),
            VoiceEvent.SpeakingFinished,
        )
        assertEquals(VoiceState.Idle, end)
    }

    @Test
    fun startingListensWithNoText() {
        assertEquals(VoiceState.Listening(), reduce(VoiceState.Idle, VoiceEvent.StartRequested))
    }

    @Test
    fun partialsUpdateTheTextWhileListeningAndTranscribing() {
        assertEquals(VoiceState.Listening("a"), reduce(VoiceState.Listening(), VoiceEvent.PartialHeard("a")))
        assertEquals(VoiceState.Transcribing("b"), reduce(VoiceState.Transcribing("a"), VoiceEvent.PartialHeard("b")))
    }

    @Test
    fun endOfSpeechKeepsTheLastPartial() {
        assertEquals(VoiceState.Transcribing("hi"), reduce(VoiceState.Listening("hi"), VoiceEvent.SpeechEnded))
    }

    @Test
    fun theFinalTextIsTrimmedAndMovesToThinking() {
        assertEquals(VoiceState.Thinking("hi"), reduce(VoiceState.Listening(), VoiceEvent.FinalHeard("  hi ")))
        assertEquals(VoiceState.Thinking("hi"), reduce(VoiceState.Transcribing(), VoiceEvent.FinalHeard("hi")))
    }

    @Test
    fun aBlankFinalTextIsNoSpeech() {
        assertEquals(
            VoiceState.Error(VoiceError.NO_SPEECH),
            reduce(VoiceState.Listening(), VoiceEvent.FinalHeard("  ")),
        )
    }

    @Test
    fun aBlankAnswerHasNothingToSpeak() {
        assertEquals(VoiceState.Idle, reduce(VoiceState.Thinking("x"), VoiceEvent.Answered(" ")))
    }

    @Test
    fun cancelReturnsToIdleFromEveryState() {
        listOf(
            VoiceState.Idle, VoiceState.Listening("a"), VoiceState.Transcribing("a"), VoiceState.Thinking("a"),
            VoiceState.Speaking("a"), VoiceState.Error(VoiceError.TIMEOUT),
        ).forEach { assertEquals(VoiceState.Idle, reduce(it, VoiceEvent.CancelRequested)) }
    }

    @Test
    fun aFailureMovesAnyActiveStateToError() {
        val failure = VoiceEvent.Failed(VoiceError.ENGINE_FAILURE)
        listOf(
            VoiceState.Listening(), VoiceState.Transcribing(), VoiceState.Thinking("a"), VoiceState.Speaking("a"),
        ).forEach { assertEquals(VoiceState.Error(VoiceError.ENGINE_FAILURE), reduce(it, failure)) }
    }

    @Test
    fun aFailureWhileIdleChangesNothing() {
        assertEquals(VoiceState.Idle, reduce(VoiceState.Idle, VoiceEvent.Failed(VoiceError.ENGINE_FAILURE)))
    }

    @Test
    fun anErrorCanBeLeftByStartingAgain() {
        assertEquals(VoiceState.Listening(), reduce(VoiceState.Error(VoiceError.TIMEOUT), VoiceEvent.StartRequested))
    }

    @Test
    fun eventsThatMakeNoSenseInAStateLeaveItUnchanged() {
        val cases = mapOf<VoiceState, List<VoiceEvent>>(
            VoiceState.Idle to listOf(VoiceEvent.SpeechEnded, VoiceEvent.FinalHeard("x"), VoiceEvent.Answered("x")),
            VoiceState.Listening("a") to listOf(VoiceEvent.StartRequested, VoiceEvent.Answered("x")),
            VoiceState.Transcribing("a") to listOf(VoiceEvent.StartRequested, VoiceEvent.SpeechEnded),
            VoiceState.Thinking("a") to listOf(VoiceEvent.StartRequested, VoiceEvent.PartialHeard("x")),
            VoiceState.Speaking("a") to listOf(VoiceEvent.StartRequested, VoiceEvent.FinalHeard("x")),
        )
        cases.forEach { (state, events) -> events.forEach { assertEquals("$state $it", state, reduce(state, it)) } }
    }

    @Test
    fun speakingAnAnswerFromRestGoesToSpeakingAndBackToIdle() {
        assertEquals(
            VoiceState.Speaking("Done"),
            reduce(VoiceState.Idle, VoiceEvent.SpeakRequested("Done")),
        )
        assertEquals(
            VoiceState.Idle,
            reduce(VoiceState.Idle, VoiceEvent.SpeakRequested("Done"), VoiceEvent.SpeakingFinished),
        )
        assertEquals(
            VoiceState.Speaking("Done"),
            reduce(VoiceState.Error(VoiceError.TIMEOUT), VoiceEvent.SpeakRequested("Done")),
        )
    }

    @Test
    fun blankTextIsNeverSpokenAndListeningIsNotInterruptedByIt() {
        assertEquals(VoiceState.Idle, reduce(VoiceState.Idle, VoiceEvent.SpeakRequested("  ")))
        assertEquals(VoiceState.Listening("a"), reduce(VoiceState.Listening("a"), VoiceEvent.SpeakRequested("Done")))
        assertEquals(VoiceState.Thinking("x"), reduce(VoiceState.Thinking("x"), VoiceEvent.SpeakRequested("Done")))
    }

    @Test
    fun cancelAndFailureEndSpeaking() {
        assertEquals(VoiceState.Idle, reduce(VoiceState.Speaking("x"), VoiceEvent.CancelRequested))
        assertEquals(
            VoiceState.Error(VoiceError.VOICE_MODEL_MISSING),
            reduce(VoiceState.Speaking("x"), VoiceEvent.Failed(VoiceError.VOICE_MODEL_MISSING)),
        )
    }
}
