package com.personal.edgeagent.domain.models

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** A model file the person imported. [sha256] is computed at import so it can be compared with the published one. */
data class ModelDescriptor(
    val id: String,
    val displayName: String,
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
    val providerId: String,
)

/** Remembers which model files are imported. Only the files' metadata lives in the database; the weights do not. */
interface ModelStore {
    fun observeAll(): Flow<List<ModelDescriptor>>
    suspend fun find(id: String): ModelDescriptor?
    suspend fun upsert(model: ModelDescriptor)
    suspend fun delete(id: String)
}

data class LoadedModelInfo(val modelId: String, val displayName: String, val loadMillis: Long)

/** What one test prompt cost, so the Models screen can show real numbers. */
data class PromptAnswer(val text: String, val totalMillis: Long, val approxTokensPerSecond: Double?)

/**
 * Makes sure a local model is ready before an agent asks one something: loads an imported model when none is loaded
 * (a model unloads itself after a few idle minutes). Returns null when ready, or the reason it cannot be.
 */
fun interface ModelReadiness {
    suspend fun ensureReady(): String?
}

/** Everything the Models screen can do. The screen sees only this, never a provider. */
interface ModelManagement {
    val models: Flow<List<ModelDescriptor>>
    val loaded: StateFlow<LoadedModelInfo?>

    /** Imports a model the person picked (a content Uri). The file is copied into private storage and hashed. */
    suspend fun importFrom(sourceUri: String, displayName: String): AppResult<ModelDescriptor>

    /** Imports model files placed in the app's models folder (the route used with `adb push`). */
    suspend fun importFromAppFolder(): AppResult<List<ModelDescriptor>>
    suspend fun load(modelId: String): AppResult<LoadedModelInfo>
    suspend fun unload()
    suspend fun delete(modelId: String)

    /** Runs one prompt through the scheduler, exactly as an agent's request would run. */
    suspend fun ask(prompt: String): AppResult<PromptAnswer>
}
