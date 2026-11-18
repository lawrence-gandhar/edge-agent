package com.personal.edgeagent.di

import android.content.Context
import com.personal.edgeagent.core.platform.AndroidBatteryReader
import com.personal.edgeagent.core.platform.AndroidIntentLauncher
import com.personal.edgeagent.core.platform.AndroidPermissionStatusSource
import com.personal.edgeagent.core.platform.DefaultPermissionManager
import com.personal.edgeagent.core.platform.IntentLauncher
import com.personal.edgeagent.core.platform.SettingsDeepLinker
import com.personal.edgeagent.domain.BatteryReader
import com.personal.edgeagent.domain.PermissionManager
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.SettingsOpener
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Android-bound implementations of the domain interfaces. */
@Module
@InstallIn(SingletonComponent::class)
object PlatformModule {
    @Provides
    @Singleton
    fun intentLauncher(@ApplicationContext context: Context): IntentLauncher = AndroidIntentLauncher(context)

    @Provides
    @Singleton
    fun settingsOpener(@ApplicationContext context: Context, launcher: IntentLauncher): SettingsOpener =
        SettingsDeepLinker(launcher, context.packageName)

    @Provides
    @Singleton
    fun permissionStatusSource(@ApplicationContext context: Context): PermissionStatusSource =
        AndroidPermissionStatusSource(context)

    @Provides
    @Singleton
    fun permissionManager(source: PermissionStatusSource): PermissionManager = DefaultPermissionManager(source)

    @Provides
    @Singleton
    fun batteryReader(@ApplicationContext context: Context): BatteryReader = AndroidBatteryReader(context)
}
