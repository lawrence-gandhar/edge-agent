package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.domain.tools.AccessibilityAutomation
import com.personal.edgeagent.tools.registry.AgentTool
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.multibindings.ElementsIntoSet
import dagger.hilt.components.SingletonComponent

/** Contributes this module's tools to the registry's `Set<AgentTool>`. */
@Module
@InstallIn(SingletonComponent::class)
object AccessibilityToolsModule {
    @Provides
    @ElementsIntoSet
    fun tools(automation: AccessibilityAutomation): Set<AgentTool> = setOf(
        ScreenReadTool(automation),
        UiClickTool(automation),
        UiInputTool(automation),
        UiGlobalActionTool(automation),
    )
}
