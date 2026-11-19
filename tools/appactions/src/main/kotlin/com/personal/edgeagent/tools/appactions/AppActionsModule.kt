package com.personal.edgeagent.tools.appactions

import android.content.Context
import com.personal.edgeagent.core.platform.IntentLauncher
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.tools.ActivityLauncher
import com.personal.edgeagent.domain.tools.AppActions
import com.personal.edgeagent.domain.tools.ContactLookup
import com.personal.edgeagent.domain.tools.LaunchableApps
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppActionsModule {
    @Provides
    @Singleton
    fun launchableApps(@ApplicationContext context: Context): LaunchableApps =
        AndroidLaunchableApps(context.packageManager)

    @Provides
    @Singleton
    fun activityLauncher(@ApplicationContext context: Context, launcher: IntentLauncher): ActivityLauncher =
        IntentActivityLauncher(IntentFactory(context.packageManager), launcher)

    @Provides
    @Singleton
    fun contactLookup(@ApplicationContext context: Context): ContactLookup = AndroidContactLookup(context)

    @Provides
    @Singleton
    fun appActions(
        apps: LaunchableApps,
        launcher: ActivityLauncher,
        settings: SettingsRepository,
        contacts: ContactLookup,
    ): AppActions = AppActionExecutor(apps, launcher, settings, contacts)
}
