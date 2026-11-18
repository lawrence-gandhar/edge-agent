package com.personal.edgeagent.tools.accessibility

import android.content.Context
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.domain.tools.AccessibilityAutomation
import com.personal.edgeagent.domain.tools.AccessibilityGateway
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AccessibilityModule {
    @Provides
    @Singleton
    fun connection(): ConnectedService<AccessibilityGateway> = ConnectedService()

    @Provides
    @Singleton
    fun automation(
        connection: ConnectedService<AccessibilityGateway>,
        @ApplicationContext context: Context,
    ): AccessibilityAutomation = AccessibilityAutomationTools(connection, context.packageName)
}
