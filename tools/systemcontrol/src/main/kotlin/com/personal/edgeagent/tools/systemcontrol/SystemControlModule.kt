package com.personal.edgeagent.tools.systemcontrol

import android.content.Context
import com.personal.edgeagent.core.platform.IntentLauncher
import com.personal.edgeagent.domain.BatteryReader
import com.personal.edgeagent.domain.SettingsOpener
import com.personal.edgeagent.domain.tools.BrightnessControl
import com.personal.edgeagent.domain.tools.DeviceStatusSource
import com.personal.edgeagent.domain.tools.SystemControl
import com.personal.edgeagent.domain.tools.TorchControl
import com.personal.edgeagent.domain.tools.VolumeControl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SystemControlModule {
    @Provides
    @Singleton
    fun volumeControl(@ApplicationContext context: Context): VolumeControl = AndroidVolumeControl(context)

    @Provides
    @Singleton
    fun torchControl(@ApplicationContext context: Context): TorchControl = AndroidTorchControl(context)

    @Provides
    @Singleton
    fun brightnessControl(@ApplicationContext context: Context, launcher: IntentLauncher): BrightnessControl =
        AndroidBrightnessControl(context, launcher)

    @Provides
    @Singleton
    fun deviceStatus(
        @ApplicationContext context: Context,
        battery: BatteryReader,
        volume: VolumeControl,
    ): DeviceStatusSource = AndroidDeviceStatusSource(context, battery, volume)

    @Provides
    @Singleton
    fun systemControl(
        status: DeviceStatusSource,
        volume: VolumeControl,
        torch: TorchControl,
        settings: SettingsOpener,
        brightness: BrightnessControl,
    ): SystemControl = SystemControlTools(status, volume, torch, settings, brightness)
}
