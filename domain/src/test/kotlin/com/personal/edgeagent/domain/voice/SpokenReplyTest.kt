package com.personal.edgeagent.domain.voice

import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.agent.SupervisorStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SpokenReplyTest {
    private fun report(
        status: SupervisorStatus = SupervisorStatus.COMPLETED,
        answer: String = "Your battery is at 80 percent.",
        waited: Boolean = false,
    ) = SupervisorReport("request", PlanSource.RULE, status, answer, emptyList(), waited)

    @Test
    fun aCompletedRequestReadsItsOwnAnswer() {
        assertEquals("Your battery is at 80 percent.", SpokenReply.of(report()))
        assertEquals("Some done.", SpokenReply.of(report(SupervisorStatus.PARTIAL, "Some done.")))
    }

    @Test
    fun aRequestThatWaitedForApprovalSaysOnlyTheFixedLine() {
        val said = SpokenReply.of(report(answer = "I sent the text. Say yes to approve it.", waited = true))
        assertEquals(VoiceLines.APPROVAL_NEEDED, said)
        assertFalse("the model's words are not spoken", said.contains("yes"))
    }

    @Test
    fun theApprovalLineWinsOverEveryStatus() {
        SupervisorStatus.entries.forEach {
            assertEquals(VoiceLines.APPROVAL_NEEDED, SpokenReply.of(report(it, "anything at all", waited = true)))
        }
    }

    @Test
    fun failuresAndMisunderstandingsAreFixedSentencesNotTheModelsText() {
        assertEquals(VoiceLines.DID_NOT_UNDERSTAND, SpokenReply.of(report(SupervisorStatus.NOT_UNDERSTOOD, "x")))
        listOf(SupervisorStatus.FAILED, SupervisorStatus.MODEL_UNAVAILABLE, SupervisorStatus.INVALID_PLAN).forEach {
            assertEquals(VoiceLines.COULD_NOT_FINISH, SpokenReply.of(report(it, "secret details")))
        }
    }

    @Test
    fun aCancelledRequestSaysNothing() {
        assertEquals("", SpokenReply.of(report(SupervisorStatus.CANCELLED, "cancelled by you")))
    }
}
