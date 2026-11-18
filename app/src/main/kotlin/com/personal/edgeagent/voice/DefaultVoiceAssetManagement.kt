package com.personal.edgeagent.voice

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.Sha256
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetDescriptor
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/** The Voice Models screen's one dependency: import, verify and delete bundles. */
class DefaultVoiceAssetManagement(
    private val store: VoiceAssetStore,
    private val importer: VoiceAssetImporter,
    private val dispatchers: DispatcherProvider,
) : VoiceAssetManagement {
    override val assets: Flow<List<VoiceAssetDescriptor>> = store.observeAll()

    override suspend fun importFrom(
        sourceUri: String,
        displayName: String,
        kind: VoiceAssetKind,
    ): AppResult<VoiceAssetDescriptor> = withContext(dispatchers.io) {
        importer.copyIn(sourceUri, displayName, kind).also { result -> result.getOrNull()?.let { store.upsert(it) } }
    }

    override suspend fun importFromAppFolder(): AppResult<List<VoiceAssetDescriptor>> = withContext(dispatchers.io) {
        val known = store.observeAll().first().map { it.path }.toSet()
        importer.scan(known).also { result -> result.getOrNull()?.forEach { store.upsert(it) } }
    }

    override suspend fun verify(assetId: String): VoiceAssetCheck = withContext(dispatchers.io) {
        val asset = store.find(assetId)
        val dir = asset?.let { File(it.path) }
        when {
            asset == null || dir == null || !dir.isDirectory -> VoiceAssetCheck.Missing
            Sha256.ofDirectory(dir) == asset.sha256 -> VoiceAssetCheck.Verified
            else -> VoiceAssetCheck.Changed
        }
    }

    override suspend fun delete(assetId: String) {
        val asset = store.find(assetId) ?: return
        withContext(dispatchers.io) { File(asset.path).deleteRecursively() }
        store.delete(assetId)
    }
}
