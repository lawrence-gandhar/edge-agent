package com.personal.edgeagent.di

import android.content.Context
import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.SystemTimeProvider
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.UuidIdGenerator
import com.personal.edgeagent.core.database.EdgeAgentDatabase
import com.personal.edgeagent.core.database.LogDao
import com.personal.edgeagent.core.database.RoomLogHistory
import com.personal.edgeagent.core.database.RoomStructuredLogger
import com.personal.edgeagent.core.database.createDatabase
import com.personal.edgeagent.core.common.LogHistory
import com.personal.edgeagent.core.common.StructuredLogger
import com.personal.edgeagent.core.datastore.createSettingsRepository
import com.personal.edgeagent.domain.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import java.io.File
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

private const val SETTINGS_FILE = "datastore/settings.preferences_pb"

/** Process-wide primitives, persistence and settings. */
@Module
@InstallIn(SingletonComponent::class)
object CoreModule {
    @Provides
    @Singleton
    fun dispatchers(): DispatcherProvider = DefaultDispatcherProvider

    @Provides
    @Singleton
    fun timeProvider(): TimeProvider = SystemTimeProvider

    @Provides
    @Singleton
    fun idGenerator(): IdGenerator = UuidIdGenerator

    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(dispatchers: DispatcherProvider): CoroutineScope =
        CoroutineScope(SupervisorJob() + dispatchers.default)

    @Provides
    @Singleton
    fun settingsRepository(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ): SettingsRepository =
        createSettingsRepository(File(context.filesDir, SETTINGS_FILE), scope)

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): EdgeAgentDatabase = createDatabase(context)

    @Provides
    fun logDao(database: EdgeAgentDatabase): LogDao = database.logDao()

    @Provides
    @Singleton
    fun structuredLogger(dao: LogDao): StructuredLogger = RoomStructuredLogger(dao)

    @Provides
    @Singleton
    fun logHistory(dao: LogDao): LogHistory = RoomLogHistory(dao)
}
