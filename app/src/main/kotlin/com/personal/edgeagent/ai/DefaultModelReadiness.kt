package com.personal.edgeagent.ai

import com.personal.edgeagent.ai.runtime.ModelManager
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.models.ModelDescriptor
import com.personal.edgeagent.domain.models.ModelReadiness
import com.personal.edgeagent.domain.models.ModelStore
import kotlinx.coroutines.flow.first

/**
 * Loads the first imported model when nothing is loaded. With no imported model it reports ready, because the only
 * other local option (Gemini Nano) needs no loading; if that is unavailable too the request is refused elsewhere.
 */
class DefaultModelReadiness(
    private val store: ModelStore,
    private val manager: ModelManager,
) : ModelReadiness {
    override suspend fun ensureReady(): String? {
        val model = store.observeAll().first().firstOrNull()
        return if (manager.loaded.value != null || model == null) null else load(model)
    }

    private suspend fun load(model: ModelDescriptor): String? = when (val loaded = manager.load(model.id)) {
        is AppResult.Success -> null
        is AppResult.Failure -> "Could not load ${model.displayName}: ${loaded.error.message}"
    }
}
