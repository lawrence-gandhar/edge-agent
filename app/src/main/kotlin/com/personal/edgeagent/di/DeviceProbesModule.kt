package com.personal.edgeagent.di

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import com.personal.edgeagent.capability.PredicateProbe
import com.personal.edgeagent.core.platform.Sdk
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityProbe
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

private const val API_THERMAL_STATUS = 29
private const val MIN_MODEL_STORAGE_BYTES = 2L * 1024 * 1024 * 1024

/** Hardware, OS and storage capability probes. */
@Module
@InstallIn(SingletonComponent::class)
object DeviceProbesModule {
    @Provides @IntoSet
    fun flashlight(@ApplicationContext context: Context): CapabilityProbe =
        PredicateProbe(Capability.FLASHLIGHT, "No flash-capable camera") {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
        }

    @Provides @IntoSet
    fun cameraHardware(@ApplicationContext context: Context): CapabilityProbe =
        PredicateProbe(Capability.CAMERA_HARDWARE, "No camera hardware") {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        }

    @Provides @IntoSet
    fun thermalApi(): CapabilityProbe =
        PredicateProbe(Capability.THERMAL_API, "Thermal status needs Android 10 or newer") {
            Sdk.atLeast(API_THERMAL_STATUS)
        }

    @Provides @IntoSet
    fun network(@ApplicationContext context: Context): CapabilityProbe =
        PredicateProbe(Capability.NETWORK_AVAILABLE, "No active network") { hasActiveNetwork(context) }

    @Provides @IntoSet
    fun storage(@ApplicationContext context: Context): CapabilityProbe =
        PredicateProbe(Capability.STORAGE_FOR_MODELS, "Less than 2 GB free for models") {
            StatFs(context.filesDir.path).availableBytes >= MIN_MODEL_STORAGE_BYTES
        }
}

private fun hasActiveNetwork(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = manager?.getNetworkCapabilities(manager.activeNetwork)
    return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
