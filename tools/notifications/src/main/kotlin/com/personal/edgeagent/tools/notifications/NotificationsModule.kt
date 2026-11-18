package com.personal.edgeagent.tools.notifications

import android.content.Context
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.platform.AppLabelResolver
import com.personal.edgeagent.domain.tools.NotificationActions
import com.personal.edgeagent.domain.tools.NotificationSource
import com.personal.edgeagent.domain.tools.NotificationTools
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NotificationsModule {
    @Provides
    @Singleton
    fun connection(): ConnectedService<NotificationActions> = ConnectedService()

    @Provides
    @Singleton
    fun buffer(): NotificationBuffer = NotificationBuffer()

    @Provides
    fun source(buffer: NotificationBuffer): NotificationSource = buffer

    @Provides
    @Singleton
    fun extractor(@ApplicationContext context: Context): NotificationExtractor =
        NotificationExtractor(AppLabelResolver(context.packageManager), context.packageName)

    @Provides
    fun replier(@ApplicationContext context: Context): NotificationReplier = NotificationReplier(context)

    @Provides
    @Singleton
    fun tools(source: NotificationSource, connection: ConnectedService<NotificationActions>): NotificationTools =
        AgentNotificationTools(source, connection)
}
