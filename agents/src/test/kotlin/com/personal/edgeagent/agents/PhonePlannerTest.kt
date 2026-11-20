package com.personal.edgeagent.agents

import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.textOrNull
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private suspend fun plan(request: String): List<PlanNode> =
    (RuleBasedPlanner(PlanBuilder(FakeIdGenerator("p"))).plan(request, emptyList()) as? PlanOutcome.Planned)
        ?.plan?.nodes.orEmpty()

private fun PlanNode.arg(name: String) = params.textOrNull(name)

class PhonePlannerTest {
    @Test
    fun callANumberIsOneAppStepThatMayWaitForApproval() = runTest {
        val node = plan("call 9876543210").single()
        assertEquals("apps", node.agentId)
        assertEquals("call", node.arg("action"))
        assertEquals("9876543210", node.arg("number"))
        assertEquals(FailurePolicy.PERSON_WAIT_MILLIS, node.timeoutMillis)
    }

    @Test
    fun callANameAndSayImBusyUsesTheBusyScript() = runTest {
        val node = plan("call Ankur and say I am busy").single()
        assertEquals("Ankur", node.arg("number"))
        assertEquals("Busy", node.arg("script"))
        assertNull(node.arg("say"))
    }

    @Test
    fun saidWordsThatAreNotATwoKnownPhrasesAreSaidAsTheyAre() = runTest {
        val node = plan("phone Saurabh and tell them the parcel is at the gate").single()
        assertEquals("Saurabh", node.arg("number"))
        assertEquals("the parcel is at the gate", node.arg("say"))
    }

    @Test
    fun answerAndSayIWillCallYouLaterUsesThatScript() = runTest {
        val node = plan("answer the call and say I will call you later").single()
        assertEquals("answer", node.arg("action"))
        assertEquals("Call you later", node.arg("script"))
    }

    @Test
    fun plainAnswerHasNothingToSay() = runTest {
        val node = plan("pick up the phone").single()
        assertEquals("answer", node.arg("action"))
        assertNull(node.arg("script"))
        assertNull(node.arg("say"))
    }

    @Test
    fun hangUpAndDeclineAreTheEndStep() = runTest {
        listOf("hang up", "end the call", "decline the call").forEach {
            assertEquals(it, "hangup", plan(it).single().arg("action"))
        }
    }

    @Test
    fun readTheBusyScriptNamesTheScript() = runTest {
        val node = plan("read the Busy script").single()
        assertEquals("script", node.arg("action"))
        assertEquals("Busy", node.arg("script"))
    }

    @Test
    fun aPhoneStatusRequestIsStillOnlyTheStatusStep() = runTest {
        val nodes = plan("what is my phone status")
        assertEquals(listOf("device"), nodes.map { it.agentId })
        assertTrue(plan("call status").none { it.arg("action") == "call" })
    }
}
