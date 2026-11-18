package com.personal.edgeagent.di

import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.database.ConversationDao
import com.personal.edgeagent.core.database.EdgeAgentDatabase
import com.personal.edgeagent.core.database.EventDao
import com.personal.edgeagent.core.database.MemoryItemDao
import com.personal.edgeagent.core.database.LogDao
import com.personal.edgeagent.core.database.RoomConversationStore
import com.personal.edgeagent.core.database.RoomDatabaseCompactor
import com.personal.edgeagent.core.database.RoomExecutionHistory
import com.personal.edgeagent.core.database.RoomMemoryItemStore
import com.personal.edgeagent.core.database.RoomWorkflowRepository
import com.personal.edgeagent.core.database.RoomWorkflowRunStore
import com.personal.edgeagent.core.database.SharedStateDao
import com.personal.edgeagent.core.database.TaskDao
import com.personal.edgeagent.core.database.WorkflowDao
import com.personal.edgeagent.core.database.WorkflowRunDao
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.agent.AgentCatalog
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ExecutionEngine
import com.personal.edgeagent.domain.agent.PlanResumer
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.memory.ConversationStore
import com.personal.edgeagent.domain.memory.DatabaseCompactor
import com.personal.edgeagent.domain.memory.ExecutionHistory
import com.personal.edgeagent.domain.memory.MemoryItemStore
import com.personal.edgeagent.domain.memory.MemoryManager
import com.personal.edgeagent.domain.memory.RetentionSettingsStore
import com.personal.edgeagent.domain.recovery.ProcessIdentity
import com.personal.edgeagent.domain.recovery.Recovery
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.security.ToolJournal
import com.personal.edgeagent.domain.state.ArtifactStore
import com.personal.edgeagent.domain.state.TaskStore
import com.personal.edgeagent.domain.workflow.WorkflowManager
import com.personal.edgeagent.domain.workflow.WorkflowPlanSource
import com.personal.edgeagent.domain.workflow.WorkflowRepository
import com.personal.edgeagent.domain.workflow.WorkflowRunStore
import com.personal.edgeagent.execution.engine.DagValidator
import com.personal.edgeagent.execution.memory.ConversationRecorder
import com.personal.edgeagent.execution.memory.MemoryReader
import com.personal.edgeagent.execution.memory.MemoryService
import com.personal.edgeagent.execution.memory.MemoryWriter
import com.personal.edgeagent.execution.memory.SettingsRetentionStore
import com.personal.edgeagent.workflow.RunReviews
import com.personal.edgeagent.workflow.WorkflowAgents
import com.personal.edgeagent.workflow.WorkflowPlans
import com.personal.edgeagent.workflow.WorkflowRunner
import com.personal.edgeagent.workflow.WorkflowService
import com.personal.edgeagent.workflow.recoveryCoordinator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import java.util.UUID
import javax.inject.Singleton

/** The Room DAOs added in Phase 8. */
@Module
@InstallIn(SingletonComponent::class)
object WorkflowDaoModule {
    @Provides
    fun workflowDao(database: EdgeAgentDatabase): WorkflowDao = database.workflowDao()

    @Provides
    fun workflowRunDao(database: EdgeAgentDatabase): WorkflowRunDao = database.workflowRunDao()

    @Provides
    fun memoryItemDao(database: EdgeAgentDatabase): MemoryItemDao = database.memoryItemDao()

    @Provides
    fun conversationDao(database: EdgeAgentDatabase): ConversationDao = database.conversationDao()
}

/** Workflows, their runs and recovery after the app was stopped (Phase 8). */
@Module
@InstallIn(SingletonComponent::class)
object WorkflowModule {
    /** Names this run of the app. A fresh value every start, so a task written by an earlier run is recognised. */
    @Provides
    @Singleton
    fun processIdentity(): ProcessIdentity = UUID.randomUUID().toString().let { id -> ProcessIdentity { id } }

    @Provides
    @Singleton
    fun repository(dao: WorkflowDao, cipher: FieldCipher, time: TimeProvider): WorkflowRepository =
        RoomWorkflowRepository(dao, cipher, time)

    @Provides
    @Singleton
    fun runStore(dao: WorkflowRunDao, cipher: FieldCipher): WorkflowRunStore = RoomWorkflowRunStore(dao, cipher)

    @Provides
    @Singleton
    fun workflowAgents(approvals: ApprovalRequester): WorkflowAgents = WorkflowAgents(approvals)

    @Provides
    @Singleton
    fun plans(repository: WorkflowRepository): WorkflowPlans = WorkflowPlans(repository)

    @Provides
    fun planSource(plans: WorkflowPlans): WorkflowPlanSource = plans

    @Provides
    @Singleton
    fun resumer(engine: ExecutionEngine): PlanResumer = engine as PlanResumer

    @Provides
    @Singleton
    @Suppress("LongParameterList")
    fun runner(
        engine: ExecutionEngine,
        resumer: PlanResumer,
        runs: WorkflowRunStore,
        owner: ProcessIdentity,
        time: TimeProvider,
        ids: IdGenerator,
        @ApplicationScope scope: CoroutineScope,
    ): WorkflowRunner = WorkflowRunner(engine, resumer, runs, owner, time, ids, scope)

    @Provides
    @Singleton
    fun service(
        repository: WorkflowRepository,
        runs: WorkflowRunStore,
        runner: WorkflowRunner,
        catalog: AgentCatalog,
        gate: CapabilityGate,
        tasks: TaskStore,
    ): WorkflowService =
        WorkflowService(repository, runs, runner, DagValidator(catalog, gate), RunReviews(tasks, runs))

    @Provides
    fun manager(service: WorkflowService): WorkflowManager = service

    @Provides
    @Singleton
    @Suppress("LongParameterList")
    fun recovery(
        tasks: TaskStore,
        artifacts: ArtifactStore,
        journal: ToolJournal,
        runs: WorkflowRunStore,
        runner: WorkflowRunner,
        effects: ToolEffects,
        owner: ProcessIdentity,
    ): Recovery = recoveryCoordinator(tasks, artifacts, journal, runs, runner, effects, owner)
}

/** The memory tiers, retention and the manager behind the Shared Memory screen (Phase 8). */
@Module
@InstallIn(SingletonComponent::class)
object MemoryModule {
    @Provides
    @Singleton
    fun items(dao: MemoryItemDao, cipher: FieldCipher): MemoryItemStore = RoomMemoryItemStore(dao, cipher)

    @Provides
    @Singleton
    fun conversation(dao: ConversationDao, cipher: FieldCipher): ConversationStore =
        RoomConversationStore(dao, cipher)

    @Provides
    @Singleton
    fun history(
        tasks: TaskDao,
        events: EventDao,
        runs: WorkflowRunDao,
        state: SharedStateDao,
        logs: LogDao,
    ): ExecutionHistory = RoomExecutionHistory(tasks, events, runs, state, logs)

    @Provides
    @Singleton
    fun compactor(database: EdgeAgentDatabase, dispatchers: DispatcherProvider): DatabaseCompactor =
        RoomDatabaseCompactor(database, dispatchers)

    @Provides
    @Singleton
    fun retention(settings: SettingsRepository): RetentionSettingsStore = SettingsRetentionStore(settings)

    @Provides
    @Singleton
    fun writer(items: MemoryItemStore, ids: IdGenerator, time: TimeProvider): MemoryWriter =
        MemoryWriter(items, ids, time)

    @Provides
    fun reader(items: MemoryItemStore): MemoryReader = MemoryReader(items)

    /** One conversation session per run of the app. */
    @Provides
    @Singleton
    fun recorder(
        store: ConversationStore,
        ids: IdGenerator,
        time: TimeProvider,
        owner: ProcessIdentity,
    ): ConversationRecorder = ConversationRecorder(store, ids, time, owner.id())

    @Provides
    @Singleton
    @Suppress("LongParameterList")
    fun service(
        items: MemoryItemStore,
        conversation: ConversationStore,
        history: ExecutionHistory,
        writer: MemoryWriter,
        retention: RetentionSettingsStore,
        compactor: DatabaseCompactor,
        time: TimeProvider,
    ): MemoryService = MemoryService(items, conversation, history, writer, retention, compactor, time)

    @Provides
    fun manager(service: MemoryService): MemoryManager = service
}
