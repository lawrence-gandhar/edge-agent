package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.models.ModelDescriptor
import kotlinx.serialization.json.JsonObject
import java.time.Duration

/** Names a provider. A value class so tests can add fakes without touching an enum. */
@JvmInline
value class ProviderId(val value: String) {
    companion object {
        val LITERT_LM = ProviderId("litert-lm")
        val GEMINI_NANO = ProviderId("gemini-nano")

        /** The person's own server (ADR-050). Used only in Server mode, never as a fallback. */
        val OLLAMA_REMOTE = ProviderId("ollama-remote")
    }
}

data class ModelCapabilities(
    val contextWindowTokens: Int,
    val supportsNativeToolCalling: Boolean,
    val supportsStreaming: Boolean,
    val approxRamMb: Int,
)

/** What a provider can do right now. Nothing here is assumed from the API level; it is always probed. */
sealed interface ProviderAvailability {
    data class Available(val capabilities: ModelCapabilities) : ProviderAvailability

    /** The runtime works but there is no model file for it yet. */
    data class NeedsModel(val reason: String) : ProviderAvailability
    data class Unavailable(val reason: String) : ProviderAvailability
}

enum class ChatRole { USER, MODEL, TOOL }

data class ChatTurn(val role: ChatRole, val text: String)

/** A tool described for a model. Built from the registry's own spec, so the model sees what validation enforces. */
data class ModelTool(val name: String, val description: String, val schema: JsonObject)

data class ToolCallRequest(val name: String, val arguments: JsonObject)

enum class InferencePriority { INTERACTIVE, BACKGROUND }

data class InferenceRequest(
    val requestId: String,
    val agentId: String,
    val priority: InferencePriority,
    val systemPrompt: String,
    val messages: List<ChatTurn>,
    val tools: List<ModelTool> = emptyList(),
    val maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
    val timeout: Duration = DEFAULT_TIMEOUT,
) {
    companion object {
        const val DEFAULT_MAX_OUTPUT_TOKENS = 512
        val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(120)
    }
}

data class TokenUsage(val promptTokensEstimate: Int, val outputTokensEstimate: Int)

sealed interface InferenceResult {
    data class Text(val text: String, val usage: TokenUsage?) : InferenceResult
    data class Unavailable(val reason: String) : InferenceResult
    data class Failed(val error: AppError) : InferenceResult
}

/**
 * One on-device inference backend. Text in, text out: tool calls are recognised from the text by
 * [PromptToolCallingCodec], so every provider behaves the same and only the model's replies differ.
 */
interface LLMProvider {
    val id: ProviderId
    suspend fun probe(): ProviderAvailability
    /** Loads the model and returns how long it took in milliseconds. */
    suspend fun load(model: ModelDescriptor): AppResult<Long>
    suspend fun unload()
    suspend fun generate(request: InferenceRequest): InferenceResult
}
