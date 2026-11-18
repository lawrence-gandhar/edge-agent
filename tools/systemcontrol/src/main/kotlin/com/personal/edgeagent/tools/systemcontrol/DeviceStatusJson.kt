package com.personal.edgeagent.tools.systemcontrol

import com.personal.edgeagent.domain.BatteryStatus
import com.personal.edgeagent.domain.tools.DeviceStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Compact JSON for [DeviceStatus]; fields that the device cannot report are omitted rather than invented. */
internal object DeviceStatusJson {
    fun format(status: DeviceStatus): String = buildJsonObject {
        status.battery?.let { put("battery", batteryJson(it)) }
        put("ringerMode", status.ringerMode)
        put(
            "volumePercent",
            buildJsonObject { status.volumePercent.forEach { (stream, percent) -> put(stream.name, percent) } },
        )
        put("network", status.network)
        status.wifiEnabled?.let { put("wifiEnabled", it) }
        put("deviceModel", status.deviceModel)
        put("androidVersion", status.androidVersion)
    }.toString()

    private fun batteryJson(battery: BatteryStatus): JsonObject = buildJsonObject {
        put("percent", battery.percent)
        put("charging", battery.charging)
        battery.health?.let { put("health", it) }
    }
}
