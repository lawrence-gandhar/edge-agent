package com.personal.edgeagent.ai.litert

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.LLMProvider
import com.personal.edgeagent.ai.runtime.ModelCapabilities
import com.personal.edgeagent.ai.runtime.ProviderAvailability
import com.personal.edgeagent.ai.runtime.ProviderId
import com.personal.edgeagent.ai.runtime.TokenUsage
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.domain.models.ModelDescriptor
import kotlinx.coroutines.flow.fold
import kotlinx.coroutines.withContext

/** The context window the engine is configured with. Larger windows cost memory for the attention cache. */
const val LITERT_CONTEXT_TOKENS = 4_096
private const val APPROX_RAM_MB = 3_000
private const val CHARS_PER_TOKEN = 3.5
private const val NANOS_PER_MILLI = 1_000_000L

/**
 * Runs a `.litertlm` model (Gemma and friends) with the LiteRT-LM engine on the CPU backend. A conversation is
 * created per request from the request's own turns, so the provider holds no chat state: the same request always
 * starts from the same place, which is what the tool loop and the tests rely on.
 *
 * The CPU backend is used because it is the one that runs everywhere, including the emulator; GPU and NPU backends
 * need a physical device to validate and are a later, separate choice.
 */
class LiteRtLmProvider(
    private val cacheDir: String,
    private val dispatchers: DispatcherProvider,
) : LLMProvider {
    override val id: ProviderId = ProviderId.LITERT_LM

    @Volatile
    private var engine: Engine? = null

    override suspend fun probe(): ProviderAvailability =
        if (engine == null) {
            ProviderAvailability.NeedsModel("No LiteRT-LM model is loaded")
        } else {
            ProviderAvailability.Available(
                ModelCapabilities(LITERT_CONTEXT_TOKENS, false, true, APPROX_RAM_MB),
            )
        }

    override suspend fun load(model: ModelDescriptor): AppResult<Long> = withContext(dispatchers.io) {
        val started = System.nanoTime()
        when (val result = suspendRunCatching { startEngine(model) }) {
            is AppResult.Success -> AppResult.Success((System.nanoTime() - started) / NANOS_PER_MILLI)
            is AppResult.Failure -> AppResult.Failure(unloadable(model, result.error))
        }
    }

    private fun startEngine(model: ModelDescriptor) {
        val config = EngineConfig(
            modelPath = model.path,
            backend = Backend.CPU(),
            maxNumTokens = LITERT_CONTEXT_TOKENS,
            cacheDir = cacheDir,
        )
        val created = Engine(config)
        runCatching { created.initialize() }.onFailure { created.close() }.getOrThrow()
        engine = created
    }

    override suspend fun unload() {
        withContext(dispatchers.io) {
            engine?.close()
            engine = null
        }
    }

    override suspend fun generate(request: InferenceRequest): InferenceResult {
        val loaded = engine ?: return InferenceResult.Unavailable("No LiteRT-LM model is loaded")
        return withContext(dispatchers.io) {
            when (val result = suspendRunCatching { answer(loaded, request) }) {
                is AppResult.Success -> InferenceResult.Text(result.value, usageOf(request, result.value))
                is AppResult.Failure -> InferenceResult.Failed(result.error)
            }
        }
    }

    private suspend fun answer(loaded: Engine, request: InferenceRequest): String {
        val turns = alternating(request.messages)
        val conversation = loaded.createConversation(configOf(request, turns.dropLast(1)))
        try {
            return collect(conversation, turns.last().text)
        } finally {
            conversation.cancelProcess()
            conversation.close()
        }
    }

    private fun unloadable(model: ModelDescriptor, cause: AppError) =
        AppError.Unavailable("Could not load ${model.displayName}: ${cause.message}")

    private fun configOf(request: InferenceRequest, history: List<ChatTurn>) = ConversationConfig(
        systemInstruction = Contents.of(request.systemPrompt),
        initialMessages = history.map(::messageOf),
    )

    private suspend fun collect(conversation: Conversation, text: String): String =
        conversation.sendMessageAsync(text)
            .fold(StringBuilder()) { all, part -> all.append(part.toString()) }
            .toString()

    private fun usageOf(request: InferenceRequest, text: String) = TokenUsage(
        Math.ceil((request.systemPrompt.length + request.messages.sumOf { it.text.length }) / CHARS_PER_TOKEN).toInt(),
        Math.ceil(text.length / CHARS_PER_TOKEN).toInt(),
    )
}

private fun messageOf(turn: ChatTurn): Message =
    if (turn.role == ChatRole.MODEL) Message.model(turn.text) else Message.user(turn.text)

/**
 * Gemma's chat template needs user and model turns to alternate. The tool loop produces user, model, tool-result
 * (a user turn), so neighbours of the same kind are merged and tool results are sent as user turns.
 */
internal fun alternating(turns: List<ChatTurn>): List<ChatTurn> {
    val merged = mutableListOf<ChatTurn>()
    turns.forEach { turn ->
        val role = if (turn.role == ChatRole.MODEL) ChatRole.MODEL else ChatRole.USER
        val last = merged.lastOrNull()
        if (last != null && last.role == role) {
            merged[merged.lastIndex] = last.copy(text = last.text + "\n\n" + turn.text)
        } else {
            merged += ChatTurn(role, turn.text)
        }
    }
    return merged
}
