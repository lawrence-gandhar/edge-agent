package com.personal.edgeagent.di

import com.personal.edgeagent.capability.DefaultDeviceCapabilityManager
import com.personal.edgeagent.capability.PermissionProbe
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityProbe
import com.personal.edgeagent.domain.DeviceCapabilityManager
import com.personal.edgeagent.domain.PermissionStatusSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/**
 * Capability manager and permission-backed probes. Hardware and handler probes live in sibling modules
 * ([DeviceProbesModule], [HandlerProbesModule]); every probe is an @IntoSet provider, so adding a capability
 * never edits an existing probe.
 */
@Module
@InstallIn(SingletonComponent::class)
object CapabilityModule {
    @Provides
    @Singleton
    fun capabilityManager(
        probes: @JvmSuppressWildcards Set<CapabilityProbe>,
        time: TimeProvider,
        dispatchers: DispatcherProvider,
    ): DeviceCapabilityManager = DefaultDeviceCapabilityManager(probes, time, dispatchers)

    @Provides @IntoSet
    fun notificationsPermission(source: PermissionStatusSource): CapabilityProbe =
        PermissionProbe(Capability.POST_NOTIFICATIONS, AppPermission.POST_NOTIFICATIONS, source)

    @Provides @IntoSet
    fun accessibilityPermission(source: PermissionStatusSource): CapabilityProbe =
        PermissionProbe(Capability.ACCESSIBILITY, AppPermission.ACCESSIBILITY, source)

    @Provides @IntoSet
    fun notificationAccessPermission(source: PermissionStatusSource): CapabilityProbe =
        PermissionProbe(Capability.NOTIFICATION_ACCESS, AppPermission.NOTIFICATION_ACCESS, source)

    @Provides @IntoSet
    fun microphonePermission(source: PermissionStatusSource): CapabilityProbe =
        PermissionProbe(Capability.MICROPHONE, AppPermission.RECORD_AUDIO, source)
}
