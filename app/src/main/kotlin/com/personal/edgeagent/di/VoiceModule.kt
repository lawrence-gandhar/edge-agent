package com.personal.edgeagent.di

import android.content.Context
import android.net.Uri
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.database.EdgeAgentDatabase
import com.personal.edgeagent.core.database.RoomVoiceAssetStore
import com.personal.edgeagent.core.database.VoiceAssetDao
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityProbe
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import com.personal.edgeagent.voice.ASSET_SCHEME
import com.personal.edgeagent.voice.BUNDLED_MODELS_FOLDER
import com.personal.edgeagent.voice.BundledModelSource
import com.personal.edgeagent.voice.DefaultVoiceAssetManagement
import com.personal.edgeagent.voice.VoiceAssetImporter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.InputStream
import javax.inject.Singleton

private const val VOICE_MODELS_FOLDER = "voice-models"

/** Voice model assets: where bundles live, the store that remembers them, and the capabilities that say they exist. */
@Module
@InstallIn(SingletonComponent::class)
object VoiceModule {
    @Provides
    fun voiceAssetDao(database: EdgeAgentDatabase): VoiceAssetDao = database.voiceAssetDao()

    @Provides
    @Singleton
    fun voiceAssetStore(dao: VoiceAssetDao): VoiceAssetStore = RoomVoiceAssetStore(dao)

    @Provides
    @Singleton
    fun voiceAssetManagement(
        @ApplicationContext context: Context,
        store: VoiceAssetStore,
        dispatchers: DispatcherProvider,
        ids: IdGenerator,
    ): VoiceAssetManagement = DefaultVoiceAssetManagement(
        store,
        VoiceAssetImporter(
            File(context.filesDir, VOICE_MODELS_FOLDER),
            { uri -> openSource(context, uri) },
            ids,
        ),
        dispatchers,
    )

    @Provides
    fun bundledModelSource(@ApplicationContext context: Context): BundledModelSource =
        BundledModelSource { context.assets.list(BUNDLED_MODELS_FOLDER).orEmpty().toList() }

    @Provides @IntoSet
    fun sttInstalledProbe(store: VoiceAssetStore): CapabilityProbe =
        InstalledProbe(Capability.VOICE_STT_INSTALLED, VoiceAssetKind.STT, store)

    @Provides @IntoSet
    fun ttsInstalledProbe(store: VoiceAssetStore): CapabilityProbe =
        InstalledProbe(Capability.VOICE_TTS_INSTALLED, VoiceAssetKind.TTS, store)
}

/** A picked file is a content Uri; a model packed in the app is `asset:voice-models/<name>.zip`. */
private fun openSource(context: Context, uri: String): InputStream? =
    if (uri.startsWith(ASSET_SCHEME)) {
        context.assets.open(uri.removePrefix(ASSET_SCHEME))
    } else {
        context.contentResolver.openInputStream(Uri.parse(uri))
    }

/** Cheap on purpose (it runs before every request): it asks the store, not the files. Integrity is checked at load. */
private class InstalledProbe(
    override val capability: Capability,
    private val kind: VoiceAssetKind,
    private val store: VoiceAssetStore,
) : CapabilityProbe {
    override suspend fun probe(): CapabilityState =
        if (store.observeAll().first().any { it.kind == kind }) {
            CapabilityState.Available
        } else {
            CapabilityState.Unavailable("No ${kind.name} voice model imported yet")
        }
}
