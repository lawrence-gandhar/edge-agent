package com.personal.edgeagent.ai.adk

import com.google.adk.kt.models.LlmRequest
import com.google.adk.kt.models.LlmResponse
import com.google.adk.kt.models.Model
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.FunctionCall
import com.google.adk.kt.types.Part
import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.CodecResult
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.ai.runtime.InferencePriority
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.ModelTool
import com.personal.edgeagent.ai.runtime.PromptToolCallingCodec
import com.personal.edgeagent.ai.runtime.toArguments
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.atomic.AtomicReference

/** What the model could not do, kept so the adapter can report it in the same words the native loop would. */
internal sealed interface ModelProblem {
    data class Unavailable(val reason: String) : ModelProblem
    data class Failed(val result: InferenceResult.Failed) : ModelProblem
    data class Unusable(val reason: String) : ModelProblem
}

/** The fixed reply that ends an ADK run once a call is waiting for the person; no further model call is made. */
internal const val WAITING_REPLY = "Waiting for the person to approve."

/**
 * ADK's model interface over this app's one inference gateway. ADK decides how the turn is orchestrated (it runs the
 * agent loop and the tool calls); every model call still goes through the shared scheduler and model manager, so
 * there is one model in memory and the same limits apply whichever adapter runs. ADK's own LiteRT-LM model is not
 * used for that reason: it would load a second copy of the weights.
 */
internal class GatewayModel(
    private val generator: InferenceGenerator,
    private val codec: PromptToolCallingCodec,
    private val turn: GatewayTurn,
    private val waiting: () -> Boolean,
    val problem: AtomicReference<ModelProblem?> = AtomicReference(null),
) : Model {
    override val name: String = "edge-gateway"

    override fun generateContent(request: LlmRequest, stream: Boolean): Flow<LlmResponse> = flow {
        emit(if (waiting()) textResponse(WAITING_REPLY) else answer(request))
    }

    private suspend fun answer(request: LlmRequest): LlmResponse {
        val asked = turn.toRequest(request.contents.map(::toTurn), codec)
        return when (val result = generator.generate(asked)) {
            is InferenceResult.Text -> interpret(result.text, asked)
            is InferenceResult.Unavailable -> failWith(ModelProblem.Unavailable(result.reason))
            is InferenceResult.Failed -> failWith(ModelProblem.Failed(result))
        }
    }

    private suspend fun interpret(text: String, asked: InferenceRequest): LlmResponse =
        when (val parsed = codec.parse(text, turn.tools)) {
            is CodecResult.Reply -> textResponse(parsed.text)
            is CodecResult.Call -> callResponse(parsed.request.name, parsed.request.arguments)
            is CodecResult.Malformed -> repaired(text, parsed, asked)
        }

    /** One repair attempt, as in the native loop; a second unusable reply ends the turn. */
    private suspend fun repaired(text: String, bad: CodecResult.Malformed, asked: InferenceRequest): LlmResponse {
        val fix = ChatTurn(ChatRole.USER, codec.repairPrompt(bad.reason))
        val retry = asked.copy(messages = asked.messages + ChatTurn(ChatRole.MODEL, text) + fix)
        val again = (generator.generate(retry) as? InferenceResult.Text)?.text
            ?: return failWith(ModelProblem.Unusable(bad.reason))
        return when (val parsed = codec.parse(again, turn.tools)) {
            is CodecResult.Reply -> textResponse(parsed.text)
            is CodecResult.Call -> callResponse(parsed.request.name, parsed.request.arguments)
            is CodecResult.Malformed -> failWith(ModelProblem.Unusable(parsed.reason))
        }
    }

    private fun failWith(found: ModelProblem): LlmResponse {
        problem.set(found)
        return textResponse("")
    }

    private fun textResponse(text: String) = LlmResponse(Content("model", listOf(Part(text = text))))

    private fun callResponse(name: String, arguments: JsonObject): LlmResponse =
        FunctionCall(name = name, args = arguments.toArguments()).let { call ->
            LlmResponse(Content("model", listOf(Part(functionCall = call))))
        }

    /** ADK keeps the conversation as typed parts; the model only ever sees text, so each part becomes one turn. */
    private fun toTurn(content: Content): ChatTurn {
        val call = content.parts.firstNotNullOfOrNull { it.functionCall }
        val response = content.parts.firstNotNullOfOrNull { it.functionResponse }
        return when {
            call != null -> ChatTurn(ChatRole.MODEL, codecCall(call))
            response != null -> ChatTurn(ChatRole.TOOL, "Tool ${response.name} result: ${response.response}")
            content.role.equals("model", ignoreCase = true) -> ChatTurn(ChatRole.MODEL, content.text())
            else -> ChatTurn(ChatRole.USER, content.text())
        }
    }

    private fun codecCall(call: FunctionCall): String =
        """{"tool_call": {"name": "${call.name}", "arguments": ${call.args.toJsonObject()}}}"""
}

/** Everything one turn needs besides ADK's own request: who is asking, what the tools are, which prompt. */
internal data class GatewayTurn(
    val requestId: String,
    val agentId: String,
    val systemPrompt: String,
    val tools: List<ModelTool>,
    val priority: InferencePriority,
) {
    fun toRequest(messages: List<ChatTurn>, codec: PromptToolCallingCodec): InferenceRequest = InferenceRequest(
        requestId = requestId,
        agentId = agentId,
        priority = priority,
        systemPrompt = listOf(systemPrompt, codec.describe(tools)).filter { it.isNotBlank() }.joinToString("\n\n"),
        messages = messages,
        tools = tools,
    )
}
