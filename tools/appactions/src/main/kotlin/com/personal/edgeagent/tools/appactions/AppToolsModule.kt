package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.domain.tools.AppActions
import com.personal.edgeagent.tools.registry.AgentTool
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.ElementsIntoSet

/** Contributes this module's tools to the registry's `Set<AgentTool>`. */
@Module
@InstallIn(SingletonComponent::class)
object AppToolsModule {
    @Provides
    @ElementsIntoSet
    fun tools(apps: AppActions): Set<AgentTool> = setOf(
        AppOpenTool(apps),
        SmsDraftTool(apps),
        AlarmSetTool(apps),
        CameraOpenTool(apps),
        WebSearchTool(apps),
        YoutubeSearchTool(apps),
    )
}
