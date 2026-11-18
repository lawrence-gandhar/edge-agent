package com.personal.edgeagent.core.platform

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.personal.edgeagent.domain.BatteryReader
import com.personal.edgeagent.domain.BatteryStatus

private const val PERCENT_SCALE = 100

/** Reads the sticky battery broadcast on demand, so no receiver or polling is needed. */
class AndroidBatteryReader(private val context: Context) : BatteryReader {
    override fun read(): BatteryStatus? {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        return batteryStatusFrom(
            level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
            status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1),
            health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN),
        )
    }
}

/** Pure conversion of raw battery extras; returns null when the platform reports no usable level. */
internal fun batteryStatusFrom(
    level: Int,
    scale: Int,
    status: Int,
    health: Int = BatteryManager.BATTERY_HEALTH_UNKNOWN,
): BatteryStatus? {
    if (level < 0 || scale <= 0) return null
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    return BatteryStatus(
        percent = level * PERCENT_SCALE / scale,
        charging = charging,
        health = batteryHealthLabel(health),
    )
}

private val HEALTH_LABELS = mapOf(
    BatteryManager.BATTERY_HEALTH_GOOD to "GOOD",
    BatteryManager.BATTERY_HEALTH_OVERHEAT to "OVERHEAT",
    BatteryManager.BATTERY_HEALTH_DEAD to "DEAD",
    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE to "OVER_VOLTAGE",
    BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE to "FAILURE",
    BatteryManager.BATTERY_HEALTH_COLD to "COLD",
)

/** Unknown health is reported as null ("where available"), not as a made-up value. */
internal fun batteryHealthLabel(health: Int): String? = HEALTH_LABELS[health]
