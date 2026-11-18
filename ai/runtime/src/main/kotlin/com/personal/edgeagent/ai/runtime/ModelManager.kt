package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.map
import com.personal.edgeagent.domain.models.LoadedModelInfo
import com.personal.edgeagent.domain.models.ModelDescriptor
import com.personal.edgeagent.domain.models.ModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Owns which model is in memory. Only one model is ever loaded: loading another unloads the first. Loading and
 * unloading wait for any running inference through the [scheduler], so a model is never pulled from under a reply.
 * After [idleTimeoutMillis] without use the model is unloaded to give its memory back.
 */
class ModelManager(
    providers: List<LLMProvider>,
    private val store: ModelStore,
    private val scheduler: InferenceScheduler,
    private val scope: CoroutineScope,
    private val idleTimeoutMillis: Long = DEFAULT_IDLE_MILLIS,
    /** Why a model must not be loaded right now (a hot phone, little memory), or null when it may. */
    private val loadRefusal: () -> String? = { null },
) {
    private val providersById = providers.associateBy { it.id }
    private val lock = Mutex()
    private val state = MutableStateFlow<LoadedModelInfo?>(null)
    private var loadedProvider: LLMProvider? = null
    private var idleJob: Job? = null

    val loaded: StateFlow<LoadedModelInfo?> = state

    suspend fun states(): List<ProviderState> = providersById.values.map { ProviderState(it.id, it.probe()) }

    fun provider(id: ProviderId): LLMProvider? = providersById[id]

    suspend fun load(modelId: String): AppResult<LoadedModelInfo> {
        loadRefusal()?.let { return failure(AppError.Unavailable(it)) }
        return scheduler.runExclusive { lock.withLock { loadLocked(modelId) } }
    }

    suspend fun unload() {
        scheduler.runExclusive { lock.withLock { unloadLocked() } }
    }

    /** Called after every inference: restarts the idle countdown. */
    fun markUsed() {
        idleJob?.cancel()
        if (state.value == null) return
        idleJob = scope.launch {
            delay(idleTimeoutMillis)
            unload()
        }
    }

    private suspend fun loadLocked(modelId: String): AppResult<LoadedModelInfo> {
        val model = store.find(modelId)
        val provider = model?.let { providersById[ProviderId(it.providerId)] }
        return if (model == null || provider == null) {
            failure(AppError.Unavailable("Model $modelId is unknown or has no provider"))
        } else {
            unloadLocked()
            provider.load(model).map { millis -> infoOf(model, millis) }.also { remember(it, provider) }
        }
    }

    private fun infoOf(model: ModelDescriptor, millis: Long) = LoadedModelInfo(model.id, model.displayName, millis)

    private fun remember(result: AppResult<LoadedModelInfo>, provider: LLMProvider) {
        if (result !is AppResult.Success) return
        loadedProvider = provider
        state.value = result.value
        markUsed()
    }

    private suspend fun unloadLocked() {
        idleJob?.cancel()
        loadedProvider?.unload()
        loadedProvider = null
        state.value = null
    }

    private companion object {
        const val DEFAULT_IDLE_MILLIS = 5 * 60 * 1_000L
    }
}
