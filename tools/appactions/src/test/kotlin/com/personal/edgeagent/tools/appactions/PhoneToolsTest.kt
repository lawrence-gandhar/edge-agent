package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeCallAssistant
import com.personal.edgeagent.core.testing.FakeCallController
import com.personal.edgeagent.core.testing.FakeCallPlacer
import com.personal.edgeagent.core.testing.FakeContactLookup
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallState
import com.personal.edgeagent.domain.telecom.SayRequest
import com.personal.edgeagent.domain.tools.ContactNumber
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.ArgumentValidator
import com.personal.edgeagent.tools.registry.ValidatedArgs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneToolsTest {
    private val placer = FakeCallPlacer()
    private val contacts = FakeContactLookup()
    private val assistant = FakeCallAssistant()
    private val ringing = CallInfo("c1", "5551234", CallState.RINGING)
    private val active = CallInfo("c2", "5559876", CallState.ACTIVE)

    private fun args(tool: AgentTool, vararg pairs: Pair<String, Any?>): ValidatedArgs =
        ArgumentValidator().validate(tool.spec, mapOf(*pairs)).getOrNull()!!

    private suspend fun run(tool: AgentTool, vararg pairs: Pair<String, Any?>) =
        tool.execute(args(tool, *pairs), approved = true)

    @Test
    fun callingIsHighRiskSoItAlwaysNeedsApprovalAndTheSummaryNamesTheNumber() {
        val tool = PhoneCallTool(placer, contacts, assistant)
        assertEquals(RiskLevel.HIGH, tool.spec.baseRisk)
        val summary = tool.summarize(args(tool, "number" to "9876543210", "say" to "I am busy"))
        assertTrue("9876543210" in summary && "I am busy" in summary)
    }

    @Test
    fun callPlacesTheCallToANumberAsGiven() = runTest {
        val result = run(PhoneCallTool(placer, contacts, assistant), "number" to "98765 43210")
        assertTrue(result is ToolResult.Success)
        assertEquals(listOf("98765 43210"), placer.placed)
        assertTrue("nothing to say, so the assistant is not involved", assistant.requests.isEmpty())
    }

    @Test
    fun callResolvesAContactNameAndArmsTheAssistantBeforeDialling() = runTest {
        contacts.result = AppResult.Success(listOf(ContactNumber("Ankur", "5550001")))
        run(PhoneCallTool(placer, contacts, assistant), "number" to "Ankur", "script" to "Busy")
        assertEquals(listOf("5550001"), placer.placed)
        assertEquals(listOf<Pair<String?, SayRequest>>(null to SayRequest(scriptName = "Busy")), assistant.requests)
    }

    @Test
    fun aMissingScriptStopsTheCallBeforeAnythingIsDialled() = runTest {
        assistant.result = AppResult.Failure(AppError.InvalidArgument("There is no script named Nope"))
        val result = run(PhoneCallTool(placer, contacts, assistant), "number" to "5550001", "script" to "Nope")
        assertTrue(result is ToolResult.Failure)
        assertTrue(placer.placed.isEmpty())
    }

    @Test
    fun aRefusedCallCancelsTheWaitingAssistant() = runTest {
        placer.result = AppResult.Failure(AppError.PermissionRequired("Allow Phone calls"))
        val result = run(PhoneCallTool(placer, contacts, assistant), "number" to "5550001", "say" to "Hi")
        assertTrue(result is ToolResult.Failure)
        assertEquals(1, assistant.stopped)
    }

    @Test
    fun anUnknownContactIsRefusedAndNothingIsDialled() = runTest {
        val result = run(PhoneCallTool(placer, contacts, assistant), "number" to "Nobody")
        assertTrue(result is ToolResult.Failure)
        assertTrue(placer.placed.isEmpty())
    }

    @Test
    fun answerAnswersTheRingingCallAndSaysTheScriptOnIt() = runTest {
        val controller = FakeCallController(listOf(ringing))
        run(PhoneAnswerTool(controller, assistant), "script" to "Busy")
        assertEquals(listOf("answer:c1"), controller.log)
        assertEquals(listOf<Pair<String?, SayRequest>>("c1" to SayRequest(scriptName = "Busy")), assistant.requests)
    }

    @Test
    fun answerWithNothingToSayJustAnswers() = runTest {
        val controller = FakeCallController(listOf(ringing))
        assertTrue(run(PhoneAnswerTool(controller, assistant)) is ToolResult.Success)
        assertTrue(assistant.requests.isEmpty())
    }

    @Test
    fun answerWhenNothingRingsFailsPlainly() = runTest {
        val controller = FakeCallController(listOf(active))
        assertTrue(run(PhoneAnswerTool(controller, assistant)) is ToolResult.Failure)
        assertTrue(controller.log.isEmpty())
    }

    @Test
    fun endDeclinesARingingCallElseHangsUpTheActiveOne() = runTest {
        val ringingOnly = FakeCallController(listOf(ringing))
        run(PhoneEndTool(ringingOnly, assistant))
        assertEquals(listOf("reject:c1"), ringingOnly.log)
        val inCall = FakeCallController(listOf(active))
        run(PhoneEndTool(inCall, assistant))
        assertEquals(listOf("hangUp:c2"), inCall.log)
        assertTrue(run(PhoneEndTool(FakeCallController(), assistant)) is ToolResult.Failure)
    }

    @Test
    fun readingAScriptNeedsACallInProgressAndDoesNotHangUpAfterwards() = runTest {
        val ringingOnly = PhoneScriptReadTool(FakeCallController(listOf(ringing)), assistant)
        assertTrue(run(ringingOnly, "script" to "Busy") is ToolResult.Failure)
        run(PhoneScriptReadTool(FakeCallController(listOf(active)), assistant), "script" to "Busy")
        assertEquals(SayRequest(scriptName = "Busy", endCallAfter = false), assistant.requests.single().second)
    }
}
