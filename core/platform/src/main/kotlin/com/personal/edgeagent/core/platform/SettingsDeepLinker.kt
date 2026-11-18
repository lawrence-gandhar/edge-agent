package com.personal.edgeagent.core.platform

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.SettingsOpener
import com.personal.edgeagent.domain.SettingsTarget

private const val API_SETTINGS_PANELS = 29

/** The single place that builds Settings Intents. Users grant protected permissions there; we never do. */
class SettingsDeepLinker(
    private val launcher: IntentLauncher,
    private val appPackageName: String,
) : SettingsOpener {
    override fun open(target: SettingsTarget): AppResult<Unit> = launcher.launch(intentFor(target))

    fun intentFor(target: SettingsTarget): Intent = when (target) {
        SettingsTarget.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        SettingsTarget.NOTIFICATION_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        SettingsTarget.APP_NOTIFICATIONS ->
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, appPackageName)
        SettingsTarget.APP_DETAILS ->
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", appPackageName, null))
        SettingsTarget.WIFI -> wifiIntent()
        SettingsTarget.BLUETOOTH -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
    }

    // The Wi-Fi panel (a bottom sheet) exists from Android 10; older versions open the full Settings page.
    private fun wifiIntent(): Intent =
        if (Sdk.atLeast(API_SETTINGS_PANELS)) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }
}
