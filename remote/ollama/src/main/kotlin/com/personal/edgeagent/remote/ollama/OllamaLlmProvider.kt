package com.personal.edgeagent.remote.ollama

import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.LLMProvider
import com.personal.edgeagent.ai.runtime.ModelCapabilities
import com.personal.edgeagent.ai.runtime.ProviderAvailability
import com.personal.edgeagent.ai.runtime.ProviderId
import com.personal.edgeagent.ai.runtime.TokenUsage
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import com.personal.edgeagent.domain.models.ModelDescriptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant

/**
 * The language model on the person's own Ollama server. Text in, text out like every provider (tool calls are read
 * from the text by the shared codec). It answers only while Server mode is on: with no [config] it reports
 * Unavailable without touching the network. There is nothing to load on the phone, so [load] and [unload] do nothing.
 */
class OllamaLlmProvider(
    private val http: RemoteHttp,
    private val config: RemoteConfigSource,
    private val time: TimeProvider,
) : LLMProvider {
    override val id: ProviderId = ProviderId.OLLAMA_REMOTE
    private var cached: Probe? = null

    override suspend fun probe(): ProviderAvailability {
        val settings = config.current() ?: return ProviderAvailability.Unavailable(SERVER_OFF)
        val recent = cached?.takeIf { it.fresh(settings, time.now()) }
        return recent?.result
            ?: fetchAvailability(settings).also { cached = Probe(settings.baseUrl to settings.model, time.now(), it) }
    }

    override suspend fun load(model: ModelDescriptor): AppResult<Long> = AppResult.Success(0L)

    override suspend fun unload() = Unit

    override suspend fun generate(request: InferenceRequest): InferenceResult {
        val settings = config.current() ?: return InferenceResult.Unavailable(SERVER_OFF)
        val body = chatBody(settings.model, request).toString().toRequestBody(JSON_TYPE)
        return when (val reply = http.post(join(settings.baseUrl, CHAT_PATH), settings.token, body)) {
            is AppResult.Failure -> InferenceResult.Failed(reply.error)
            is AppResult.Success -> parseChat(reply.value)
        }
    }

    private suspend fun fetchAvailability(settings: RemoteInferenceSettings): ProviderAvailability =
        when (val reply = http.get(join(settings.baseUrl, TAGS_PATH), settings.token)) {
            is AppResult.Failure -> ProviderAvailability.Unavailable(reply.error.message)
            is AppResult.Success -> availabilityFor(settings.model, installedModels(reply.value))
        }

    private fun availabilityFor(wanted: String, installed: Set<String>): ProviderAvailability =
        if (hasModel(installed, wanted)) {
            ProviderAvailability.Available(ModelCapabilities(CONTEXT_TOKENS, false, false, 0))
        } else {
            ProviderAvailability.NeedsModel("The server has no model \"$wanted\". Pull it with: ollama pull $wanted")
        }

    private fun parseChat(bytes: ByteArray): InferenceResult = try {
        val root = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        val text = root["message"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
        if (text == null) malformed() else InferenceResult.Text(text, usageOf(root))
    } catch (_: IllegalArgumentException) {
        malformed()
    }

    private fun malformed(): InferenceResult =
        InferenceResult.Failed(AppError.Unavailable("The server's answer was not an Ollama chat reply"))

    private fun usageOf(root: JsonObject): TokenUsage? {
        val prompt = root["prompt_eval_count"]?.jsonPrimitive?.intOrNull
        val output = root["eval_count"]?.jsonPrimitive?.intOrNull
        return if (prompt == null || output == null) null else TokenUsage(prompt, output)
    }

    private class Probe(val key: Pair<String, String>, val at: Instant, val result: ProviderAvailability) {
        fun fresh(settings: RemoteInferenceSettings, now: Instant): Boolean =
            key == (settings.baseUrl to settings.model) && now.toEpochMilli() - at.toEpochMilli() < PROBE_TTL_MILLIS
    }

    companion object {
        const val SERVER_OFF = "Server mode is off"
        private const val CHAT_PATH = "/api/chat"
        private const val TAGS_PATH = "/api/tags"
        private const val CONTEXT_TOKENS = 8_192
        private const val PROBE_TTL_MILLIS = 10_000L
        private val JSON_TYPE = "application/json".toMediaType()
    }
}

/** Ollama lists "gemma3:4b" and treats "gemma3" as "gemma3:latest"; accept both spellings. */
internal fun hasModel(installed: Set<String>, wanted: String): Boolean {
    val name = wanted.trim()
    return name in installed || (":" !in name && "$name:latest" in installed)
}

internal fun installedModels(bytes: ByteArray): Set<String> = try {
    val root = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
    val models: JsonArray = root["models"]?.jsonArray ?: JsonArray(emptyList())
    models.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.toSet()
} catch (_: IllegalArgumentException) {
    emptySet()
}

internal fun chatBody(model: String, request: InferenceRequest): JsonObject = buildJsonObject {
    put("model", model)
    put("stream", false)
    put("messages", buildJsonArray {
        if (request.systemPrompt.isNotBlank()) add(message("system", request.systemPrompt))
        request.messages.forEach { add(message(roleName(it.role), it.text)) }
    })
    put("options", buildJsonObject { put("num_predict", request.maxOutputTokens) })
}

private fun message(role: String, text: String): JsonObject = buildJsonObject {
    put("role", JsonPrimitive(role))
    put("content", JsonPrimitive(text))
}

/** A tool's result is plain text the model reads, exactly as on the device, so it travels as a user turn. */
private fun roleName(role: ChatRole): String = when (role) {
    ChatRole.MODEL -> "assistant"
    ChatRole.USER, ChatRole.TOOL -> "user"
}
