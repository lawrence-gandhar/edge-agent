package com.personal.edgeagent.tools.systemcontrol

import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import com.personal.edgeagent.domain.BatteryReader
import com.personal.edgeagent.domain.tools.DeviceStatus
import com.personal.edgeagent.domain.tools.DeviceStatusSource
import com.personal.edgeagent.domain.tools.VolumeControl
import com.personal.edgeagent.domain.tools.VolumeStream

/** Collects the live device status (battery, ringer, volumes, network, Wi-Fi, model, Android version). */
class AndroidDeviceStatusSource(
    context: Context,
    private val battery: BatteryReader,
    private val volume: VolumeControl,
) : DeviceStatusSource {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    override fun read(): DeviceStatus = DeviceStatus(
        battery = battery.read(),
        ringerMode = ringerLabel(audio.ringerMode),
        volumePercent = VolumeStream.entries.associateWith { percentOf(it) },
        network = networkLabel(),
        wifiEnabled = wifi?.isWifiEnabled,
        deviceModel = Build.MODEL,
        androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
    )

    private fun percentOf(stream: VolumeStream): Int =
        VolumeMapper.toPercent(volume.current(stream), volume.range(stream))

    private fun networkLabel(): String {
        val capabilities = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        return networkLabelFor(
            hasWifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
            hasCellular = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true,
            hasEthernet = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true,
        )
    }
}

/** Pure mapping from transports to a label; "NONE" means no active network. */
internal fun networkLabelFor(hasWifi: Boolean, hasCellular: Boolean, hasEthernet: Boolean): String = when {
    hasWifi -> "WIFI"
    hasEthernet -> "ETHERNET"
    hasCellular -> "CELLULAR"
    else -> "NONE"
}

internal fun ringerLabel(mode: Int): String = when (mode) {
    AudioManager.RINGER_MODE_SILENT -> "SILENT"
    AudioManager.RINGER_MODE_VIBRATE -> "VIBRATE"
    else -> "NORMAL"
}
