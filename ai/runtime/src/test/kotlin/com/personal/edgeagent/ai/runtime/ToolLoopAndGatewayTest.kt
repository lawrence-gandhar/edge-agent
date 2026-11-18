package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.testing.FakeLlmProvider
import com.personal.edgeagent.core.testing.FakeModelStore
import com.personal.edgeagent.core.testing.FakeToolInvoker
import com.personal.edgeagent.core.testing.fakeModel
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

private val FLASH = ModelTool("setFlashlight", "Turns the torch on or off", buildJsonObject { put("type", "object") })
private const val FLASH_CALL = """{"tool_call": {"name": "setFlashlight", "arguments": {"on": true, "level": 3}}}"""

@OptIn(ExperimentalCoroutinesApi::class)
class ToolLoopAndGatewayTest {
    private val codec = PromptToolCallingCodec()
    private val invoker = FakeToolInvoker()
    private val provider = FakeLlmProvider()

    private fun request(timeoutSeconds: Long = 120) = InferenceRequest(
        "req", "agent", InferencePriority.INTERACTIVE, "Be brief.",
        listOf(ChatTurn(ChatRole.USER, "turn the torch on")), listOf(FLASH),
        timeout = Duration.ofSeconds(timeoutSeconds),
    )

    private suspend fun TestScope.gateway(): InferenceGateway {
        val scheduler = InferenceScheduler()
        val manager = ModelManager(listOf(provider), FakeModelStore(listOf(fakeModel())), scheduler, backgroundScope)
        manager.load("m1")
        return InferenceGateway(manager, ModelRouter(listOf(provider.id)), scheduler, ContextWindowManager())
    }

    private fun loop(generator: InferenceGenerator) = ToolCallLoop(generator, codec, invoker)

    // ---- codec

    @Test
    fun plainTextIsAReply() {
        assertEquals(CodecResult.Reply("Done."), codec.parse(" Done. ", listOf(FLASH)))
    }

    @Test
    fun aToolCallInAFencedBlockIsParsed() {
        val parsed = codec.parse("```json\n$FLASH_CALL\n```", listOf(FLASH)) as CodecResult.Call
        assertEquals("setFlashlight", parsed.request.name)
        assertEquals(JsonPrimitive(true), parsed.request.arguments["on"])
    }

    @Test
    fun brokenJsonUnknownToolsAndBadArgumentsAreMalformed() {
        listOf(
            """{"tool_call": {"name": "setFlashlight", "arguments": {"on": tru""",
            """{"tool_call": {"name": "launchMissiles", "arguments": {}}}""",
            """{"tool_call": {"arguments": {}}}""",
            """{"tool_call": {"name": "setFlashlight", "arguments": "on"}}""",
            """{"tool_call": "setFlashlight"}""",
        ).forEach { assertTrue(it, codec.parse(it, listOf(FLASH)) is CodecResult.Malformed) }
    }

    @Test
    fun theToolListIsDescribedInThePrompt() {
        val text = codec.describe(listOf(FLASH))
        assertTrue("setFlashlight" in text && "tool_call" in text)
        assertEquals("", codec.describe(emptyList()))
    }

    // ---- loop

    @Test
    fun aToolCallRunsThroughTheInvokerAndTheModelSeesTheResult() = runTest {
        provider.reply(FLASH_CALL).reply("The torch is on.")
        val result = loop(gateway()).run(request()) as LoopResult.Answer
        assertEquals("The torch is on.", result.text)
        assertEquals(1, invoker.calls.size)
        assertEquals("setFlashlight", invoker.calls.single().toolName)
        assertEquals(mapOf("on" to true, "level" to 3L), invoker.calls.single().arguments)
        assertTrue(provider.requests.last().messages.last().text.startsWith("Tool setFlashlight result: success"))
        assertEquals(ChatRole.TOOL, provider.requests.last().messages.last().role)
    }

    @Test
    fun theToolInstructionsAreAddedToTheSystemPrompt() = runTest {
        provider.reply("hello")
        loop(gateway()).run(request())
        assertTrue(provider.requests.single().systemPrompt.startsWith("Be brief."))
        assertTrue("setFlashlight" in provider.requests.single().systemPrompt)
    }

    @Test
    fun aCallThatNeedsApprovalStopsTheLoopAndNothingIsRepeated() = runTest {
        invoker.handler = { ToolResult.AwaitingApproval(ApprovalId("ap-1")) }
        provider.reply(FLASH_CALL).reply("should never be asked")
        val result = loop(gateway()).run(request()) as LoopResult.AwaitingApproval
        assertEquals("ap-1", result.requestId.value)
        assertEquals(1, provider.requests.size)
        assertEquals(1, invoker.calls.size)
    }

    @Test
    fun aDeniedOrFailedCallIsReportedToTheModelWhichCanStillAnswer() = runTest {
        invoker.handler = { ToolResult.Denied("blocked by policy") }
        provider.reply(FLASH_CALL).reply("I could not do that.")
        val result = loop(gateway()).run(request()) as LoopResult.Answer
        assertEquals("I could not do that.", result.text)
        assertTrue("denied: blocked by policy" in provider.requests.last().messages.last().text)
        assertEquals(1, result.executed.size)
    }

    @Test
    fun aFailedToolIsReportedWithItsCode() = runTest {
        invoker.handler = { ToolResult.Failure(ToolErrorCode.INVALID_ARGS, "level too high", false) }
        provider.reply(FLASH_CALL).reply("Sorry.")
        loop(gateway()).run(request())
        assertTrue("INVALID_ARGS" in provider.requests.last().messages.last().text)
    }

    @Test
    fun malformedJsonGetsOneRepairAttemptThenSucceeds() = runTest {
        provider.reply("""{"tool_call": {"name": "setFlashlight", "arguments": {""").reply(FLASH_CALL).reply("Done.")
        val result = loop(gateway()).run(request()) as LoopResult.Answer
        assertEquals("Done.", result.text)
        assertEquals(1, invoker.calls.size)
        assertTrue("could not be used" in provider.requests[1].messages.last().text)
    }

    @Test
    fun aSecondMalformedReplyEndsTheLoopWithoutRunningAnything() = runTest {
        provider.reply("""{"tool_call": {""").reply("""{"tool_call": {""")
        val result = loop(gateway()).run(request())
        assertTrue(result is LoopResult.Stopped)
        assertEquals(0, invoker.calls.size)
        assertEquals(2, provider.requests.size)
    }

    @Test
    fun aModelThatNeverStopsCallingToolsIsCutOffAtTheRoundLimit() = runTest {
        repeat(10) { provider.reply(FLASH_CALL) }
        val result = ToolCallLoop(gateway(), codec, invoker, maxToolRounds = 2).run(request())
        assertTrue(result is LoopResult.Stopped)
        assertEquals(3, invoker.calls.size)
    }

    @Test
    fun aHighRiskProposalGoesThroughTheSameInvokerAsEverythingElse() = runTest {
        provider.reply(FLASH_CALL).reply("ok")
        loop(gateway()).run(request())
        assertEquals("req-call-0", invoker.calls.single().idempotencyKey)
    }

    // ---- gateway

    @Test
    fun withNoModelLoadedTheAnswerIsUnavailableWithTheReason() = runTest {
        provider.availability = ProviderAvailability.NeedsModel("no model loaded")
        val result = gateway().generate(request())
        assertEquals(InferenceResult.Unavailable("fake: no model loaded"), result)
        assertEquals(0, provider.requests.size)
    }

    @Test
    fun aSlowModelTimesOutAndTheCallerGetsAFailure() = runTest {
        provider.answerDelayMillis = 10_000
        val result = gateway().generate(request(timeoutSeconds = 1)) as InferenceResult.Failed
        assertEquals(AppError.Timeout(1_000), result.error)
    }

    @Test
    fun aRequestThatCanNeverFitIsRefusedBeforeReachingTheProvider() = runTest {
        val huge = request().copy(systemPrompt = "s".repeat(40_000))
        assertTrue(gateway().generate(huge) is InferenceResult.Failed)
        assertEquals(0, provider.requests.size)
    }
}
