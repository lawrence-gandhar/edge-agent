package com.personal.edgeagent.ai.koog

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.Prompt
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.ResponseMetaInfo
import ai.koog.utils.time.KoogClock
import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.CodecResult
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.ai.runtime.InferencePriority
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.ModelTool
import com.personal.edgeagent.ai.runtime.PromptToolCallingCodec
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.atomic.AtomicReference

/** What the model could not do, kept so the adapter reports it in the same words as the native loop. */
internal sealed interface ClientProblem {
    data class Unavailable(val reason: String) : ClientProblem
    data class Failed(val result: InferenceResult.Failed) : ClientProblem
    data class Unusable(val reason: String) : ClientProblem
}

internal const val KOOG_WAITING_REPLY = "Waiting for the person to approve."

internal val EDGE_PROVIDER = LLMProvider("edge-gateway", "Edge gateway")

/** Who is asking and with what; the Koog request itself carries only messages. */
internal data class KoogTurn(
    val requestId: String,
    val agentId: String,
    val systemPrompt: String,
    val tools: List<ModelTool>,
    val priority: InferencePriority,
)

/**
 * Koog's client interface over this app's one inference gateway. Koog decides how the turn runs (its agent loop and
 * tool execution); every model call still goes through the shared scheduler and model manager, so one model is in
 * memory and the same limits apply whichever adapter runs. Koog's own LiteRT client is not used: it would load a
 * second copy of the weights and pins an older LiteRT-LM than this app.
 */
internal class GatewayClient(
    private val generator: InferenceGenerator,
    private val codec: PromptToolCallingCodec,
    private val turn: KoogTurn,
    private val waiting: () -> Boolean,
    val problem: AtomicReference<ClientProblem?> = AtomicReference(null),
) : LLMClient() {
    override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant =
        if (waiting()) KoogMessages.reply(KOOG_WAITING_REPLY) else ask(prompt)

    override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult =
        throw UnsupportedOperationException("Moderation is not available on this device")

    override fun llmProvider(): LLMProvider = EDGE_PROVIDER

    override fun close() = Unit

    private suspend fun ask(prompt: Prompt): Message.Assistant {
        val request = InferenceRequest(
            requestId = turn.requestId,
            agentId = turn.agentId,
            priority = turn.priority,
            systemPrompt = listOf(turn.systemPrompt, codec.describe(turn.tools)).filter { it.isNotBlank() }
                .joinToString("\n\n"),
            messages = prompt.messages.flatMap(KoogMessages::turnsOf),
            tools = turn.tools,
        )
        return when (val result = generator.generate(request)) {
            is InferenceResult.Text -> interpret(result.text, request)
            is InferenceResult.Unavailable -> fail(ClientProblem.Unavailable(result.reason))
            is InferenceResult.Failed -> fail(ClientProblem.Failed(result))
        }
    }

    private suspend fun interpret(text: String, request: InferenceRequest): Message.Assistant =
        when (val parsed = codec.parse(text, turn.tools)) {
            is CodecResult.Reply -> KoogMessages.reply(parsed.text)
            is CodecResult.Call -> KoogMessages.call(parsed.request.name, parsed.request.arguments)
            is CodecResult.Malformed -> repaired(text, parsed, request)
        }

    /** One repair attempt, as in the native loop; a second unusable reply ends the turn. */
    private suspend fun repaired(
        text: String,
        bad: CodecResult.Malformed,
        request: InferenceRequest,
    ): Message.Assistant {
        val fix = ChatTurn(ChatRole.USER, codec.repairPrompt(bad.reason))
        val retry = request.copy(messages = request.messages + ChatTurn(ChatRole.MODEL, text) + fix)
        val again = (generator.generate(retry) as? InferenceResult.Text)?.text
            ?: return fail(ClientProblem.Unusable(bad.reason))
        return when (val parsed = codec.parse(again, turn.tools)) {
            is CodecResult.Reply -> KoogMessages.reply(parsed.text)
            is CodecResult.Call -> KoogMessages.call(parsed.request.name, parsed.request.arguments)
            is CodecResult.Malformed -> fail(ClientProblem.Unusable(parsed.reason))
        }
    }

    private fun fail(found: ClientProblem): Message.Assistant {
        problem.set(found)
        return KoogMessages.reply("")
    }
}
