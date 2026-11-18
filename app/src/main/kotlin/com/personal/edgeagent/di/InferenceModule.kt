package com.personal.edgeagent.di

import android.content.Context
import com.personal.edgeagent.ai.DefaultModelManagement
import com.personal.edgeagent.ai.DefaultModelReadiness
import com.personal.edgeagent.ai.ModelFileImporter
import com.personal.edgeagent.ai.gemini.GeminiNanoProvider
import com.personal.edgeagent.ai.litert.LiteRtLmProvider
import com.personal.edgeagent.ai.runtime.ContextWindowManager
import com.personal.edgeagent.ai.runtime.InferenceGateway
import com.personal.edgeagent.ai.runtime.InferenceRecorder
import com.personal.edgeagent.ai.runtime.InferenceScheduler
import com.personal.edgeagent.ai.runtime.LLMProvider
import com.personal.edgeagent.ai.runtime.ModelManager
import com.personal.edgeagent.ai.runtime.ModelResourceGuard
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.ai.runtime.ModelRouter
import com.personal.edgeagent.ai.runtime.ProviderId
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.remote.LiveSettings
import com.personal.edgeagent.remote.ModeReadiness
import com.personal.edgeagent.remote.ollama.OllamaLlmProvider
import com.personal.edgeagent.ai.runtime.PromptToolCallingCodec
import com.personal.edgeagent.ai.runtime.ToolCallLoop
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.StructuredLogger
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.database.EdgeAgentDatabase
import com.personal.edgeagent.core.database.ModelDao
import com.personal.edgeagent.core.database.RoomModelStore
import com.personal.edgeagent.domain.models.ModelManagement
import com.personal.edgeagent.domain.models.ModelReadiness
import com.personal.edgeagent.domain.models.ModelStore
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.tools.registry.ScopedToolInvoker
import com.personal.edgeagent.tools.registry.ToolAccess
import com.personal.edgeagent.tools.registry.ToolExecutor
import com.personal.edgeagent.tools.registry.ToolPrincipal
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import java.io.File
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ModelTools

/** What a model may propose before agents exist: one read-only tool, one reversible one and one that needs approval. */
private val MODEL_TOOL_NAMES = setOf("device.status", "flashlight.toggle", "ui.click")
private const val MODELS_FOLDER = "models"
private const val MODEL_CACHE_FOLDER = "litertlm"
private val LOCAL_PREFERENCE = listOf(ProviderId.LITERT_LM, ProviderId.GEMINI_NANO)
private val REMOTE_PREFERENCE = listOf(ProviderId.OLLAMA_REMOTE)

/** On-device inference: the providers, the one scheduler, the model manager and the gateway in front of them. */
@Module
@InstallIn(SingletonComponent::class)
object InferenceModule {
    @Provides
    fun modelDao(database: EdgeAgentDatabase): ModelDao = database.modelDao()

    @Provides
    @Singleton
    fun modelStore(dao: ModelDao): ModelStore = RoomModelStore(dao)

    @Provides
    @Singleton
    fun scheduler(): InferenceScheduler = InferenceScheduler()

    @Provides
    @Singleton
    fun liteRtProvider(@ApplicationContext context: Context, dispatchers: DispatcherProvider): LiteRtLmProvider =
        LiteRtLmProvider(File(context.cacheDir, MODEL_CACHE_FOLDER).apply { mkdirs() }.path, dispatchers)

    @Provides
    @Singleton
    fun geminiProvider(): GeminiNanoProvider = GeminiNanoProvider()

    @Provides
    @Singleton
    fun modelManager(
        lite: LiteRtLmProvider,
        nano: GeminiNanoProvider,
        remote: OllamaLlmProvider,
        store: ModelStore,
        scheduler: InferenceScheduler,
        budgets: ResourceBudgets,
        @ApplicationScope scope: CoroutineScope,
    ): ModelManager = ModelManager(
        listOf<LLMProvider>(lite, nano, remote), store, scheduler, scope,
        loadRefusal = ModelResourceGuard.refusalFrom(budgets),
    )

    /**
     * One mode at a time (ADR-050). On the phone: the imported, tool-capable model comes first and Gemini Nano is used
     * only when LiteRT-LM has nothing loaded. On the server: only the person's own Ollama, with no fallback.
     */
    @Provides
    @Singleton
    fun gateway(
        manager: ModelManager,
        scheduler: InferenceScheduler,
        logger: StructuredLogger,
        time: TimeProvider,
        live: LiveSettings,
    ): InferenceGateway = InferenceGateway(
        manager,
        ModelRouter { if (live.mode == InferenceMode.REMOTE) REMOTE_PREFERENCE else LOCAL_PREFERENCE },
        scheduler,
        ContextWindowManager(),
        InferenceRecorder(logger, time),
        time,
    )

    /** Least privilege: a model's proposals run as their own principal with its own short allow-list. */
    @Provides
    @Singleton
    @ModelTools
    fun modelToolInvoker(executor: ToolExecutor): ToolInvoker =
        ScopedToolInvoker(ToolPrincipal("model", "model-loop", ToolAccess.Only(MODEL_TOOL_NAMES)), executor)

    @Provides
    @Singleton
    fun toolCallLoop(gateway: InferenceGateway, @ModelTools invoker: ToolInvoker): ToolCallLoop =
        ToolCallLoop(gateway, PromptToolCallingCodec(), invoker)

    @Provides
    @Singleton
    fun modelReadiness(store: ModelStore, manager: ModelManager, live: LiveSettings): ModelReadiness =
        ModeReadiness(DefaultModelReadiness(store, manager)) { live.mode }

    @Provides
    @Singleton
    fun modelManagement(
        @ApplicationContext context: Context,
        store: ModelStore,
        manager: ModelManager,
        gateway: InferenceGateway,
        dispatchers: DispatcherProvider,
        ids: IdGenerator,
    ): ModelManagement = DefaultModelManagement(
        store, manager, gateway,
        ModelFileImporter(File(context.filesDir, MODELS_FOLDER), context.contentResolver, ids),
        dispatchers, ids,
    )
}
