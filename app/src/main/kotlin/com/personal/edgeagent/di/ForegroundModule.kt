package com.personal.edgeagent.di

import android.content.Context
import com.personal.edgeagent.ai.runtime.ModelManager
import com.personal.edgeagent.background.AgentShutdown
import com.personal.edgeagent.background.BootRecoverySwitch
import com.personal.edgeagent.background.ForegroundCoordinator
import com.personal.edgeagent.background.ForegroundProgressSource
import com.personal.edgeagent.background.WorkManagerScheduling
import com.personal.edgeagent.background.WorkerDependencies
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.agent.ExecutionMonitor
import com.personal.edgeagent.domain.memory.MemoryManager
import com.personal.edgeagent.domain.recovery.Recovery
import com.personal.edgeagent.domain.resource.ActiveWork
import com.personal.edgeagent.domain.resource.BackgroundScheduling
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.voice.ChannelVoiceLaunch
import com.personal.edgeagent.domain.voice.VoiceLaunch
import com.personal.edgeagent.domain.voice.VoiceSessionController
import com.personal.edgeagent.domain.workflow.WorkflowManager
import com.personal.edgeagent.execution.resource.AgentScheduler
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import javax.inject.Singleton

/** Phase 9: what keeps agent work alive (the foreground service) and what the system runs later (workers). */
@Module
@InstallIn(SingletonComponent::class)
object ForegroundModule {
    @Provides
    @Singleton
    fun progress(active: ActiveWork, monitor: ExecutionMonitor): ForegroundProgressSource =
        ForegroundProgressSource(active, monitor)

    @Provides
    @Singleton
    fun shutdown(scheduler: AgentScheduler, models: ModelManager): AgentShutdown = AgentShutdown(scheduler, models)

    @Provides
    @Singleton
    fun foreground(
        @ApplicationContext context: Context,
        active: ActiveWork,
        voice: VoiceSessionController,
        settings: SettingsRepository,
        permissions: PermissionStatusSource,
        @ApplicationScope scope: CoroutineScope,
    ): ForegroundCoordinator = ForegroundCoordinator(
        context,
        active,
        voice,
        settings.settings.map { it.wakeWordEnabled && it.wakeWordConsented },
        { permissions.read()[AppPermission.RECORD_AUDIO] == PermissionStatus.GRANTED },
        scope,
    )

    @Provides
    @Singleton
    fun voiceLaunch(): VoiceLaunch = ChannelVoiceLaunch()

    @Provides
    @Singleton
    fun scheduling(@ApplicationContext context: Context): BackgroundScheduling = WorkManagerScheduling(context)

    @Provides
    @Singleton
    fun bootSwitch(@ApplicationContext context: Context): BootRecoverySwitch = BootRecoverySwitch(context)

    @Provides
    fun workerDependencies(
        recovery: Recovery,
        active: ActiveWork,
        memory: MemoryManager,
        workflows: WorkflowManager,
        budgets: ResourceBudgets,
        updates: com.personal.edgeagent.appupdate.UpdateAnnouncer,
    ): WorkerDependencies = WorkerDependencies(recovery, active, memory, workflows, budgets, updates)
}
