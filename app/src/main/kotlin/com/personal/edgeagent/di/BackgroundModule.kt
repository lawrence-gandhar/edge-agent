package com.personal.edgeagent.di

import android.content.Context
import com.personal.edgeagent.ai.runtime.InferenceScheduler
import com.personal.edgeagent.ai.runtime.ModelManager
import com.personal.edgeagent.ai.runtime.ModelResourceGuard
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.resource.ActiveWork
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.resource.ResourceMonitor
import com.personal.edgeagent.domain.resource.ResourceStatusSource
import com.personal.edgeagent.domain.resource.UserLimits
import com.personal.edgeagent.execution.resource.AgentScheduler
import com.personal.edgeagent.execution.resource.ResourceGovernor
import com.personal.edgeagent.execution.resource.ResourceStatusFlow
import com.personal.edgeagent.resource.AndroidResourceMonitor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import javax.inject.Singleton

/** Phase 9: the phone's condition, the budget it allows, and who runs when. */
@Module
@InstallIn(SingletonComponent::class)
object BackgroundModule {
    @Provides
    @Singleton
    fun monitor(@ApplicationContext context: Context): ResourceMonitor = AndroidResourceMonitor(context)

    @Provides
    @Singleton
    fun budgets(
        monitor: ResourceMonitor,
        settings: SettingsRepository,
        @ApplicationScope scope: CoroutineScope,
    ): ResourceBudgets =
        ResourceGovernor(
            monitor,
            settings.settings.map { UserLimits(it.maxConcurrentAgents, it.maxConcurrentInference) },
            scope,
        )

    @Provides
    @Singleton
    fun status(
        monitor: ResourceMonitor,
        budgets: ResourceBudgets,
        @ApplicationScope scope: CoroutineScope,
    ): ResourceStatusSource =
        ResourceStatusFlow(monitor, budgets, scope)

    @Provides
    @Singleton
    fun scheduler(budgets: ResourceBudgets, @ApplicationScope scope: CoroutineScope): AgentScheduler =
        AgentScheduler(budgets, scope)

    @Provides
    fun activeWork(scheduler: AgentScheduler): ActiveWork = scheduler

    @Provides
    @Singleton
    fun modelGuard(
        budgets: ResourceBudgets,
        manager: ModelManager,
        scheduler: InferenceScheduler,
        @ApplicationScope scope: CoroutineScope,
    ): ModelResourceGuard = ModelResourceGuard(budgets, manager, scheduler, scope)
}
