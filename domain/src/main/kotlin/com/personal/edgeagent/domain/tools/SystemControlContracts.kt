package com.personal.edgeagent.domain.tools

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.BatteryStatus

enum class VolumeStream {
    MUSIC, RING, ALARM, NOTIFICATION, SYSTEM;

    companion object {
        fun parse(name: String): VolumeStream? = entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
    }
}

/** Inclusive range of volume indices the device allows for a stream. */
data class VolumeRange(val min: Int, val max: Int)

interface VolumeControl {
    fun range(stream: VolumeStream): VolumeRange
    fun current(stream: VolumeStream): Int
    fun set(stream: VolumeStream, index: Int): AppResult<Unit>
}

interface TorchControl {
    fun set(enabled: Boolean): AppResult<Unit>
}

/** Screen brightness as a percentage. Needs the special "Modify system settings" permission. */
fun interface BrightnessControl {
    fun set(percent: Int): AppResult<Unit>
}

data class DeviceStatus(
    val battery: BatteryStatus?,
    val ringerMode: String,
    val volumePercent: Map<VolumeStream, Int>,
    val network: String,
    val wifiEnabled: Boolean?,
    val deviceModel: String,
    val androidVersion: String,
)

fun interface DeviceStatusSource {
    fun read(): DeviceStatus
}

interface SystemControl {
    /** JSON document of [DeviceStatus]. */
    suspend fun deviceStatus(): AppResult<String>
    suspend fun changeVolume(streamType: String, levelPercent: Int): AppResult<Unit>
    suspend fun setTorch(enable: Boolean): AppResult<Unit>
    suspend fun setBrightness(levelPercent: Int): AppResult<Unit>
    suspend fun openSettings(panelType: String): AppResult<Unit>
}
