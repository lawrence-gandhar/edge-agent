package com.personal.edgeagent.resource

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.personal.edgeagent.domain.resource.ResourceMonitor
import com.personal.edgeagent.domain.resource.ResourceSnapshot
import com.personal.edgeagent.domain.resource.ThermalLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

private const val BYTES_IN_MEGABYTE = 1_048_576L
private const val PERCENT = 100

/** Android's thermal status, as the app's own level. Below Android 10 there is no signal. */
internal fun thermalLevelOf(status: Int): ThermalLevel = when (status) {
    PowerManager.THERMAL_STATUS_LIGHT -> ThermalLevel.LIGHT
    PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.MODERATE
    PowerManager.THERMAL_STATUS_SEVERE -> ThermalLevel.SEVERE
    PowerManager.THERMAL_STATUS_CRITICAL, PowerManager.THERMAL_STATUS_EMERGENCY, PowerManager.THERMAL_STATUS_SHUTDOWN ->
        ThermalLevel.CRITICAL
    else -> ThermalLevel.NONE
}

/**
 * Reports how the phone is doing from the events Android sends: a battery change, battery saver switched, a thermal
 * status change, memory trimmed. Nothing is polled on a timer. The listeners are registered once for the life of the
 * process (they cost nothing while nothing changes) and the snapshot is always the latest of them.
 *
 * Memory has no "all clear" event, so "low memory" is read from the system whenever any event arrives, and a
 * trim-memory warning raises it until the next event shows the system is no longer short.
 */
class AndroidResourceMonitor(private val context: Context) : ResourceMonitor {
    private val power = context.getSystemService(PowerManager::class.java)
    private val activities = context.getSystemService(ActivityManager::class.java)
    private val state = MutableStateFlow(read())

    override val snapshot: StateFlow<ResourceSnapshot> = state

    init {
        registerBroadcasts()
        registerThermal()
        context.registerComponentCallbacks(Trim())
    }

    private fun read(trimmed: Boolean = false): ResourceSnapshot {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val memory = ActivityManager.MemoryInfo().also { activities.getMemoryInfo(it) }
        return ResourceSnapshot(
            thermal = currentThermal(),
            batteryPercent = battery?.let(::percentOf),
            charging = battery?.let(::isCharging) == true,
            powerSave = power.isPowerSaveMode,
            lowMemory = memory.lowMemory || trimmed,
            availableMemoryMegabytes = memory.availMem / BYTES_IN_MEGABYTE,
        )
    }

    private fun currentThermal(): ThermalLevel =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            thermalLevelOf(power.currentThermalStatus)
        } else {
            ThermalLevel.NONE
        }

    private fun percentOf(intent: Intent): Int? {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level < 0 || scale <= 0) null else level * PERCENT / scale
    }

    /** Whether the phone is connected to power: the "plugged" reading, which does not lag behind the status text. */
    private fun isCharging(intent: Intent): Boolean = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0

    private fun registerBroadcasts() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                state.value = read()
            }
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun registerThermal() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        power.addThermalStatusListener(ContextCompat.getMainExecutor(context)) { status ->
            state.update { it.copy(thermal = thermalLevelOf(status)) }
        }
    }

    private inner class Trim : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) state.update { it.copy(lowMemory = true) }
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Replaced by onTrimMemory", ReplaceWith("onTrimMemory"))
        override fun onLowMemory() {
            state.update { it.copy(lowMemory = true) }
        }
    }
}
