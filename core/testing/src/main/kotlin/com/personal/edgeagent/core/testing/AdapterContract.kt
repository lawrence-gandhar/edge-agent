package com.personal.edgeagent.core.testing

import com.personal.edgeagent.ai.runtime.AgentRuntimeAdapter
import com.personal.edgeagent.ai.runtime.AgentTurn
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.LoopResult
import com.personal.edgeagent.ai.runtime.ModelTool
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A model that says what the test scripted and remembers every request it was asked. */
class ScriptedGenerator(vararg replies: String) : InferenceGenerator {
    private val queue = ArrayDeque(replies.toList())
    val requests = mutableListOf<InferenceRequest>()
    var override: InferenceResult? = null

    override suspend fun generate(request: InferenceRequest): InferenceResult {
        requests += request
        return override ?: InferenceResult.Text(queue.removeFirstOrNull() ?: "Done.", usage = null)
    }
}

private val FLASHLIGHT = ModelTool(
    "flashlight.toggle",
    "Turn the flashlight on or off",
    buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject { put("enabled", buildJsonObject { put("type", "boolean") }) })
        put("required", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("enabled"))))
    },
)

private const val ON_CALL = """{"tool_call": {"name": "flashlight.toggle", "arguments": {"enabled": true}}}"""

/**
 * What every agent runtime adapter must do the same way, whatever framework drives the turn. One suite, run against
 * the native loop, ADK and Koog, so "all adapters behave the same" is checked and not assumed.
 */
abstract class AdapterBasicsContract {
    abstract fun adapter(generator: InferenceGenerator): AgentRuntimeAdapter

    protected val calls = FakeToolInvoker()

    private fun turn(tools: List<ModelTool> = listOf(FLASHLIGHT)) =
        AgentTurn("req-1", "device", "You help.", "Turn the light on.", tools)

    protected fun run(generator: ScriptedGenerator, tools: List<ModelTool> = listOf(FLASHLIGHT)): LoopResult =
        runBlocking { adapter(generator).runTurn(turn(tools), calls) }

    @Test
    fun aPlainAnswerNeedsNoToolAndRunsNoTool() {
        val result = run(ScriptedGenerator("It is on."), tools = emptyList())
        assertEquals("It is on.", (result as LoopResult.Answer).text)
        assertTrue(calls.calls.isEmpty())
    }

    @Test
    fun aToolCallTheModelMakesReachesTheInvokerWithItsArgumentsAndTheAnswerFollows() {
        val generator = ScriptedGenerator(ON_CALL, "The flashlight is on.")
        val result = run(generator) as LoopResult.Answer
        assertEquals("The flashlight is on.", result.text)
        val call = calls.calls.single()
        assertEquals("flashlight.toggle", call.toolName)
        assertEquals(true, call.arguments["enabled"])
        assertEquals("flashlight.toggle", result.executed.single().name)
        assertEquals(2, generator.requests.size)
    }

    @Test
    fun theModelIsToldWhatTheToolsAreAndWhoIsAsking() {
        val generator = ScriptedGenerator("ok")
        run(generator)
        val ask = generator.requests.first()
        assertEquals("device", ask.agentId)
        assertTrue(ask.systemPrompt.contains("flashlight.toggle"))
        assertTrue(ask.messages.any { it.text.contains("Turn the light on.") })
    }

    @Test
    fun aRefusedCallIsReportedToTheModelAndNeverBecomesAnAction() {
        calls.handler = { ToolResult.Denied("not allowed") }
        val result = run(ScriptedGenerator(ON_CALL, "I could not do that.")) as LoopResult.Answer
        assertTrue(result.executed.single().outcome.startsWith("denied"))
    }

    @Test
    fun aFailedCallIsReportedToTheModelWithItsCode() {
        calls.handler = { ToolResult.Failure(ToolErrorCode.EXECUTION_FAILED, "no torch", retryable = false) }
        val result = run(ScriptedGenerator(ON_CALL, "It failed.")) as LoopResult.Answer
        assertTrue(result.executed.single().outcome.contains("EXECUTION_FAILED"))
    }

    @Test
    fun theSameRequestIdKeepsToolCallKeysUniqueAndStable() {
        run(ScriptedGenerator(ON_CALL, "ok"))
        assertEquals("req-1-call-0", calls.calls.single().idempotencyKey)
    }

    @Test
    fun resultsAreJsonObjectsOrPlainTextNeverNull() {
        val output: JsonObject = buildJsonObject { put("x", 1) }
        calls.handler = { ToolResult.Success(output) }
        val result = run(ScriptedGenerator(ON_CALL, "done")) as LoopResult.Answer
        assertTrue(result.executed.single().outcome.startsWith("success"))
    }
}

/** The rest of the contract: approval, unknown tools, repair and the two ways a model can fail to answer. */
abstract class AgentRuntimeAdapterContract : AdapterBasicsContract() {
    @Test
    fun aCallThatNeedsApprovalStopsTheTurnWithoutAnotherModelCall() {
        calls.handler = { ToolResult.AwaitingApproval(ApprovalId("a1")) }
        val generator = ScriptedGenerator(ON_CALL, "Should never be asked.")
        val result = run(generator) as LoopResult.AwaitingApproval
        assertEquals(ApprovalId("a1"), result.requestId)
        assertEquals("the model is not asked again while the person decides", 1, generator.requests.size)
        assertEquals(1, calls.calls.size)
        assertEquals("flashlight.toggle", result.executed.last().name)
        assertTrue(result.executed.last().idempotencyKey.isNotBlank())
    }

    @Test
    fun aToolTheModelWasNotOfferedIsNeverRun() {
        val unknown = """{"tool_call": {"name": "sms.draft", "arguments": {"message": "hi"}}}"""
        run(ScriptedGenerator(unknown, "ok", "ok"))
        assertTrue(calls.calls.isEmpty())
    }

    @Test
    fun noMoreCallsThanTheTurnAllowsAreEverExecutedWhateverTheModelAsksFor() {
        val generator = ScriptedGenerator(ON_CALL, ON_CALL, ON_CALL, "Done.")
        val turn = AgentTurn("req-1", "device", "You help.", "Light on.", listOf(FLASHLIGHT), maxToolCalls = 1)
        val result = runBlocking { adapter(generator).runTurn(turn, calls) }
        assertEquals("only one call reaches the pipeline", 1, calls.calls.size)
        assertEquals(1, result.executed.size)
        assertTrue(result.toString(), result is LoopResult.Stopped || result is LoopResult.Answer)
    }

    @Test
    fun anUnusableCallIsRepairedOnceAndThenRuns() {
        val broken = """{"tool_call": {"name": "flashlight.toggle", "arguments": """
        val result = run(ScriptedGenerator(broken, ON_CALL, "On.")) as LoopResult.Answer
        assertEquals("On.", result.text)
        assertEquals(1, calls.calls.size)
    }

    @Test
    fun noLocalModelIsReportedAsUnavailableNotAsAnAnswer() {
        val generator = ScriptedGenerator().apply { override = InferenceResult.Unavailable("No model loaded") }
        val result = run(generator) as LoopResult.Unavailable
        assertEquals("No model loaded", result.reason)
    }

    @Test
    fun aModelFailureIsReportedWithItsError() {
        val generator = ScriptedGenerator().apply { override = InferenceResult.Failed(AppError.Unknown("crash")) }
        val result = run(generator) as LoopResult.Failed
        assertEquals("crash", result.error.message)
    }
}
