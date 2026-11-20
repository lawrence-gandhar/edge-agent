package com.personal.edgeagent.domain.telecom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranscriptJsonTest {
    private val transcript = CallTranscript(
        id = "call-1",
        number = "+91 98765 43210",
        startedAtMillis = 1_700_000_000_000,
        turns = listOf(
            TranscriptTurn(TurnSpeaker.ASSISTANT, "I am busy, \"call later\".\nThanks", 1),
            TranscriptTurn(TurnSpeaker.OTHER, "ok", 2),
        ),
    )

    @Test
    fun aTranscriptSurvivesEncodingAndDecoding() {
        assertEquals(transcript, TranscriptJson.decode(TranscriptJson.encode(transcript)))
    }

    @Test
    fun theExportIsOneLinePerCallEvenWhenTheWordsHaveNewlines() {
        val export = TranscriptJson.exportJsonl(listOf(transcript, transcript.copy(id = "call-2")))
        assertEquals(2, export.lines().size)
        assertEquals("call-2", TranscriptJson.decode(export.lines().last())?.id)
    }

    @Test
    fun textThatIsNotATranscriptDecodesToNullInsteadOfThrowing() {
        assertNull(TranscriptJson.decode("not json"))
        assertNull(TranscriptJson.decode("{\"call\":\"x\"}"))
    }
}
