package com.personal.edgeagent.ai

import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.InferenceGateway
import com.personal.edgeagent.ai.runtime.InferencePriority
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.ModelManager
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.domain.models.LoadedModelInfo
import com.personal.edgeagent.domain.models.ModelDescriptor
import com.personal.edgeagent.domain.models.ModelManagement
import com.personal.edgeagent.domain.models.ModelStore
import com.personal.edgeagent.domain.models.PromptAnswer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

private const val NANOS_PER_MILLI = 1_000_000L
private const val MILLIS_PER_SECOND = 1_000.0
private const val SCREEN_AGENT = "models-screen"
private const val TEST_SYSTEM_PROMPT = "You are a concise assistant running fully on this device."
private const val TEST_MAX_TOKENS = 256

/** The Models screen's one dependency: imports, loading, and test prompts, all through the shared runtime. */
class DefaultModelManagement(
    private val store: ModelStore,
    private val manager: ModelManager,
    private val gateway: InferenceGateway,
    private val importer: ModelFileImporter,
    private val dispatchers: DispatcherProvider,
    private val ids: IdGenerator,
) : ModelManagement {
    override val models: Flow<List<ModelDescriptor>> = store.observeAll()
    override val loaded: StateFlow<LoadedModelInfo?> = manager.loaded

    override suspend fun importFrom(sourceUri: String, displayName: String): AppResult<ModelDescriptor> =
        withContext(dispatchers.io) {
            importer.copyIn(sourceUri, displayName).also { remember(it) }
        }

    override suspend fun importFromAppFolder(): AppResult<List<ModelDescriptor>> = withContext(dispatchers.io) {
        val known = store.observeAll().first().map { it.path }.toSet()
        importer.scan(known).also { result -> result.getOrNull()?.forEach { store.upsert(it) } }
    }

    override suspend fun load(modelId: String): AppResult<LoadedModelInfo> = manager.load(modelId)

    override suspend fun unload() = manager.unload()

    override suspend fun delete(modelId: String) {
        val model = store.find(modelId) ?: return
        if (manager.loaded.value?.modelId == modelId) manager.unload()
        withContext(dispatchers.io) { File(model.path).delete() }
        store.delete(modelId)
    }

    override suspend fun ask(prompt: String): AppResult<PromptAnswer> {
        val request = InferenceRequest(
            ids.newId(), SCREEN_AGENT, InferencePriority.INTERACTIVE, TEST_SYSTEM_PROMPT,
            listOf(ChatTurn(ChatRole.USER, prompt)), maxOutputTokens = TEST_MAX_TOKENS,
        )
        val started = System.nanoTime()
        return when (val result = gateway.generate(request)) {
            is InferenceResult.Text -> AppResult.Success(answerOf(result, elapsedMillis(started)))
            is InferenceResult.Unavailable -> failure(AppError.Unavailable(result.reason))
            is InferenceResult.Failed -> failure(result.error)
        }
    }

    private suspend fun remember(result: AppResult<ModelDescriptor>) {
        result.getOrNull()?.let { store.upsert(it) }
    }

    private fun elapsedMillis(startedNanos: Long) = (System.nanoTime() - startedNanos) / NANOS_PER_MILLI

    private fun answerOf(result: InferenceResult.Text, millis: Long): PromptAnswer {
        val tokens = result.usage?.outputTokensEstimate
        val perSecond = tokens?.takeIf { millis > 0 }?.let { it / (millis / MILLIS_PER_SECOND) }
        return PromptAnswer(result.text, millis, perSecond)
    }
}
