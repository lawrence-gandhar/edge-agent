package com.personal.edgeagent.di

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import com.personal.edgeagent.appupdate.UpdateAnnouncer
import com.personal.edgeagent.appupdate.UpdateNotifier
import com.personal.edgeagent.appupdate.UpdateScheduling
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.update.AppUpdater
import com.personal.edgeagent.update.DefaultAppUpdater
import com.personal.edgeagent.update.InstalledVersion
import com.personal.edgeagent.update.PackageArchiveInspector
import com.personal.edgeagent.update.PackageInstallerGateway
import com.personal.edgeagent.update.UpdateHttp
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import java.io.File
import javax.inject.Singleton

/**
 * Updates from the person's own server (ADR-051). Nothing here connects until the person has saved an address and
 * agreed to its host; the on-device app works the same without it.
 */
@Module
@InstallIn(SingletonComponent::class)
object UpdateModule {
    @Provides
    @Singleton
    fun appUpdater(
        @ApplicationContext context: Context,
        settings: SettingsRepository,
        dispatchers: DispatcherProvider,
        @ApplicationScope scope: CoroutineScope,
    ): AppUpdater {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val installed = InstalledVersion(PackageInfoCompat.getLongVersionCode(info), info.versionName.orEmpty())
        val cache = File(context.cacheDir, "updates").also { dir -> dir.listFiles()?.forEach { it.delete() } }
        return DefaultAppUpdater(
            settings, UpdateHttp(io = dispatchers.io), installed, cache,
            PackageArchiveInspector(context), PackageInstallerGateway(context, dispatchers.io), scope,
        )
    }

    @Provides
    @Singleton
    fun updateNotifier(@ApplicationContext context: Context): UpdateNotifier = UpdateNotifier(context)

    @Provides
    @Singleton
    fun updateAnnouncer(updater: AppUpdater, settings: SettingsRepository, notifier: UpdateNotifier): UpdateAnnouncer =
        UpdateAnnouncer(updater, settings, notifier)

    @Provides
    @Singleton
    fun updateScheduling(@ApplicationContext context: Context): UpdateScheduling = UpdateScheduling(context)
}
