package com.personal.edgeagent.core.testing

import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.LLMProvider
import com.personal.edgeagent.ai.runtime.ModelCapabilities
import com.personal.edgeagent.ai.runtime.ProviderAvailability
import com.personal.edgeagent.ai.runtime.ProviderId
import com.personal.edgeagent.ai.runtime.TokenUsage
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.models.LoadedModelInfo
import com.personal.edgeagent.domain.models.ModelDescriptor
import com.personal.edgeagent.domain.models.ModelManagement
import com.personal.edgeagent.domain.models.ModelStore
import com.personal.edgeagent.domain.models.PromptAnswer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

val FAKE_CAPABILITIES = ModelCapabilities(
    contextWindowTokens = 4_096,
    supportsNativeToolCalling = false,
    supportsStreaming = false,
    approxRamMb = 100,
)

/**
 * A provider that answers from a script, in the style of the Phase 5 scripted agents. Every call is recorded, so a
 * test can assert what the model was asked, how often, and in what order models were loaded and unloaded.
 */
class FakeLlmProvider(
    override val id: ProviderId = ProviderId("fake"),
    var availability: ProviderAvailability = ProviderAvailability.Available(FAKE_CAPABILITIES),
    private val script: MutableList<InferenceResult> = mutableListOf(),
    var answerDelayMillis: Long = NO_DELAY,
) : LLMProvider {
    val requests = mutableListOf<InferenceRequest>()
    val events = mutableListOf<String>()
    var loadFails = false

    fun reply(text: String) = apply { script += InferenceResult.Text(text, null) }

    fun replyWithUsage(text: String, usage: TokenUsage) = apply { script += InferenceResult.Text(text, usage) }

    fun failWith(error: AppError) = apply { script += InferenceResult.Failed(error) }

    override suspend fun probe(): ProviderAvailability = availability

    override suspend fun load(model: ModelDescriptor): AppResult<Long> {
        events += "load ${model.id}"
        return if (loadFails) AppResult.Failure(AppError.Unavailable("cannot load")) else AppResult.Success(LOAD_MILLIS)
    }

    override suspend fun unload() {
        events += "unload"
    }

    override suspend fun generate(request: InferenceRequest): InferenceResult {
        requests += request
        if (answerDelayMillis > NO_DELAY) delay(answerDelayMillis)
        return if (script.isEmpty()) InferenceResult.Text("ok", null) else script.removeAt(0)
    }

    private companion object {
        const val LOAD_MILLIS = 5L
        const val NO_DELAY = 0L
    }
}

class FakeModelStore(initial: List<ModelDescriptor> = emptyList()) : ModelStore {
    private val items = MutableStateFlow(initial)

    override fun observeAll(): Flow<List<ModelDescriptor>> = items.map { it.sortedBy(ModelDescriptor::displayName) }

    override suspend fun find(id: String): ModelDescriptor? = items.value.firstOrNull { it.id == id }

    override suspend fun upsert(model: ModelDescriptor) {
        items.value = items.value.filter { it.id != model.id } + model
    }

    override suspend fun delete(id: String) {
        items.value = items.value.filter { it.id != id }
    }
}

fun fakeModel(id: String = "m1", provider: String = "fake") =
    ModelDescriptor(id, "Model $id", "/models/$id.litertlm", FAKE_MODEL_BYTES, "0".repeat(SHA_LENGTH), provider)

private const val SHA_LENGTH = 64
private const val FAKE_MODEL_BYTES = 1_000L
private const val FAKE_LOAD_MILLIS = 7L
private const val FAKE_ANSWER_MILLIS = 10L
private const val FAKE_TOKENS_PER_SECOND = 5.0

/** Stands in for the model screen's dependency: records what was asked and answers from simple settings. */
class FakeModelManagement(initial: List<ModelDescriptor> = emptyList()) : ModelManagement {
    private val items = MutableStateFlow(initial)
    private val current = MutableStateFlow<LoadedModelInfo?>(null)
    val prompts = mutableListOf<String>()
    var answer: AppResult<PromptAnswer> =
        AppResult.Success(PromptAnswer("hello", FAKE_ANSWER_MILLIS, FAKE_TOKENS_PER_SECOND))
    var gate: CompletableDeferred<Unit>? = null

    override val models: Flow<List<ModelDescriptor>> = items
    override val loaded: StateFlow<LoadedModelInfo?> = current

    override suspend fun importFrom(sourceUri: String, displayName: String): AppResult<ModelDescriptor> {
        val model = fakeModel(displayName.substringBeforeLast('.'))
        items.value += model
        return AppResult.Success(model)
    }

    override suspend fun importFromAppFolder(): AppResult<List<ModelDescriptor>> = AppResult.Success(emptyList())

    override suspend fun load(modelId: String): AppResult<LoadedModelInfo> {
        gate?.await()
        val model = items.value.first { it.id == modelId }
        val info = LoadedModelInfo(model.id, model.displayName, FAKE_LOAD_MILLIS)
        current.value = info
        return AppResult.Success(info)
    }

    override suspend fun unload() {
        current.value = null
    }

    override suspend fun delete(modelId: String) {
        items.value = items.value.filter { it.id != modelId }
    }

    override suspend fun ask(prompt: String): AppResult<PromptAnswer> {
        prompts += prompt
        gate?.await()
        return answer
    }
}
