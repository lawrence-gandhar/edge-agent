package com.personal.edgeagent.ai.gemini

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.Generation
import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.LLMProvider
import com.personal.edgeagent.ai.runtime.ModelCapabilities
import com.personal.edgeagent.ai.runtime.ProviderAvailability
import com.personal.edgeagent.ai.runtime.ProviderId
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.domain.models.ModelDescriptor

private const val NANO_CONTEXT_TOKENS = 4_000
private const val NANO_RAM_MB = 0

/**
 * Gemini Nano through the ML Kit GenAI Prompt API (AICore). Whether it works is decided only by asking the device:
 * on an emulator or a phone without AICore the probe reports Unavailable and the router moves on to LiteRT-LM.
 * Native tool calling needs the Nano 4 preview and is not enabled here; tool use goes through the prompt codec like
 * every other provider, which keeps one tool-calling path to test. This provider has not been run on a physical
 * device with Nano, so that stays listed as pending validation.
 */
class GeminiNanoProvider(private val client: Lazy<GenerativeModel> = lazy { Generation.getClient() }) : LLMProvider {
    override val id: ProviderId = ProviderId.GEMINI_NANO

    override suspend fun probe(): ProviderAvailability =
        when (val status = suspendRunCatching { client.value.checkStatus() }) {
            is AppResult.Failure -> ProviderAvailability.Unavailable("AICore is not usable: ${status.error.message}")
            is AppResult.Success -> availabilityOf(status.value)
        }

    private fun availabilityOf(status: Int): ProviderAvailability = when (status) {
        FeatureStatus.AVAILABLE ->
            ProviderAvailability.Available(ModelCapabilities(NANO_CONTEXT_TOKENS, false, true, NANO_RAM_MB))
        FeatureStatus.DOWNLOADABLE -> ProviderAvailability.Unavailable("Gemini Nano is not downloaded on this device")
        FeatureStatus.DOWNLOADING -> ProviderAvailability.Unavailable("Gemini Nano is still downloading")
        else -> ProviderAvailability.Unavailable("Gemini Nano is not supported on this device")
    }

    /** Nano has no model file the app manages, so there is nothing to load; the call only reports readiness. */
    override suspend fun load(model: ModelDescriptor): AppResult<Long> = AppResult.Success(0L)

    override suspend fun unload() = Unit

    override suspend fun generate(request: InferenceRequest): InferenceResult =
        when (val result = suspendRunCatching { client.value.generateContent(promptOf(request)) }) {
            is AppResult.Failure -> InferenceResult.Failed(result.error)
            is AppResult.Success -> InferenceResult.Text(result.value.candidates.firstOrNull()?.text.orEmpty(), null)
        }

    /** The Prompt API takes one text prompt, so the system prompt and the turns are laid out as a transcript. */
    private fun promptOf(request: InferenceRequest): String {
        val transcript = request.messages.joinToString("\n") { "${labelOf(it.role)}: ${it.text}" }
        return listOf(request.systemPrompt, transcript, "Assistant:").filter { it.isNotBlank() }.joinToString("\n\n")
    }

    private fun labelOf(role: ChatRole) = when (role) {
        ChatRole.USER -> "User"
        ChatRole.MODEL -> "Assistant"
        ChatRole.TOOL -> "Tool result"
    }
}
