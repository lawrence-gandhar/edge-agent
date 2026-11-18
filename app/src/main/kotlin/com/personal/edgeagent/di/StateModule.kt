package com.personal.edgeagent.di

import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.database.ArtifactDao
import com.personal.edgeagent.core.database.EdgeAgentDatabase
import com.personal.edgeagent.core.database.EventDao
import com.personal.edgeagent.core.database.RoomArtifactStore
import com.personal.edgeagent.core.database.RoomEventStore
import com.personal.edgeagent.core.database.RoomSharedStateStore
import com.personal.edgeagent.core.database.RoomTaskStore
import com.personal.edgeagent.core.database.SharedStateDao
import com.personal.edgeagent.core.database.TaskDao
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.state.ArtifactStore
import com.personal.edgeagent.domain.state.EventStore
import com.personal.edgeagent.domain.state.LiveStateSource
import com.personal.edgeagent.domain.state.SharedStateStore
import com.personal.edgeagent.domain.state.StateLab
import com.personal.edgeagent.domain.state.TaskStore
import com.personal.edgeagent.execution.state.CasUpdater
import com.personal.edgeagent.execution.state.EventPublisher
import com.personal.edgeagent.execution.state.LiveStateHolder
import com.personal.edgeagent.execution.state.SharedStateManager
import com.personal.edgeagent.execution.state.StateLabSimulation
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

private const val LAB_CAS_ATTEMPTS = 1_000

/** The state tables' DAOs. */
@Module
@InstallIn(SingletonComponent::class)
object StateDaoModule {
    @Provides
    fun sharedStateDao(database: EdgeAgentDatabase): SharedStateDao = database.sharedStateDao()

    @Provides
    fun taskDao(database: EdgeAgentDatabase): TaskDao = database.taskDao()

    @Provides
    fun artifactDao(database: EdgeAgentDatabase): ArtifactDao = database.artifactDao()

    @Provides
    fun eventDao(database: EdgeAgentDatabase): EventDao = database.eventDao()
}

/** Shared state: the stores, the one retry loop, the event stream, the live view and the manager that ties them. */
@Module
@InstallIn(SingletonComponent::class)
object StateModule {
    @Provides
    @Singleton
    fun sharedStateStore(dao: SharedStateDao, cipher: FieldCipher): SharedStateStore = RoomSharedStateStore(dao, cipher)

    @Provides
    @Singleton
    fun taskStore(dao: TaskDao, cipher: FieldCipher): TaskStore = RoomTaskStore(dao, cipher)

    @Provides
    fun artifactStore(dao: ArtifactDao, cipher: FieldCipher): ArtifactStore = RoomArtifactStore(dao, cipher)

    @Provides
    @Singleton
    fun eventStore(dao: EventDao): EventStore = RoomEventStore(dao)

    @Provides
    @Singleton
    fun casUpdater(store: SharedStateStore): CasUpdater = CasUpdater(store)

    @Provides
    @Singleton
    fun eventPublisher(store: EventStore, time: TimeProvider): EventPublisher = EventPublisher(store, time)

    @Provides
    @Singleton
    fun liveStateHolder(store: SharedStateStore, tasks: TaskStore): LiveStateHolder = LiveStateHolder(store, tasks)

    @Provides
    fun liveStateSource(holder: LiveStateHolder): LiveStateSource = holder

    @Provides
    @Singleton
    fun sharedStateManager(
        store: SharedStateStore,
        updater: CasUpdater,
        events: EventPublisher,
        live: LiveStateHolder,
        time: TimeProvider,
    ): SharedStateManager = SharedStateManager(store, updater, events, live, time)

    /** The lab deliberately overloads one key, so it gets its own, much more patient, retry loop and manager. */
    @Provides
    fun stateLab(
        store: SharedStateStore,
        events: EventPublisher,
        live: LiveStateHolder,
        dispatchers: DispatcherProvider,
        time: TimeProvider,
        ids: IdGenerator,
    ): StateLab {
        val updater = CasUpdater(store, LAB_CAS_ATTEMPTS)
        val manager = SharedStateManager(store, updater, events, live, time)
        return StateLabSimulation(manager, updater, dispatchers, time, ids)
    }
}
