package com.personal.edgeagent.domain.voice

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.Flow

/** What a voice model bundle is for. */
enum class VoiceAssetKind { STT, TTS, VAD, KWS }

/**
 * A voice model bundle the person imported. [path] is its folder; [sha256] is one hash over every file in it
 * (`Sha256.ofDirectory`), taken at import and compared again whenever the bundle is verified or loaded.
 */
data class VoiceAssetDescriptor(
    val id: String,
    val displayName: String,
    val kind: VoiceAssetKind,
    val language: String,
    val version: String,
    val licence: String,
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
)

/** Remembers which voice bundles are imported. Only metadata lives in the database; the files do not. */
interface VoiceAssetStore {
    fun observeAll(): Flow<List<VoiceAssetDescriptor>>
    suspend fun find(id: String): VoiceAssetDescriptor?
    suspend fun upsert(asset: VoiceAssetDescriptor)
    suspend fun delete(id: String)
}

/** What a check of an imported bundle found. */
sealed interface VoiceAssetCheck {
    data object Verified : VoiceAssetCheck
    data object Changed : VoiceAssetCheck
    data object Missing : VoiceAssetCheck
}

/** Everything the Voice Models screen can do. The screen sees only this, never a file or an engine. */
interface VoiceAssetManagement {
    val assets: Flow<List<VoiceAssetDescriptor>>

    /** Imports a `.zip` bundle the person picked (a content Uri) as a model of [kind]. */
    suspend fun importFrom(
        sourceUri: String,
        displayName: String,
        kind: VoiceAssetKind,
    ): AppResult<VoiceAssetDescriptor>

    /** Imports bundle folders placed in the app's voice-models folder (the route used with `adb push`). */
    suspend fun importFromAppFolder(): AppResult<List<VoiceAssetDescriptor>>

    /** Re-hashes the bundle and compares it with the hash taken at import. */
    suspend fun verify(assetId: String): VoiceAssetCheck
    suspend fun delete(assetId: String)
}
