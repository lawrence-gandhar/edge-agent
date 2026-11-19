package com.personal.edgeagent.core.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.PermissionStatusSource

internal const val API_POST_NOTIFICATIONS_RUNTIME = 33
private const val ENABLED_NOTIFICATION_LISTENERS = "enabled_notification_listeners"

/** Reads the real OS state of each [AppPermission]. */
class AndroidPermissionStatusSource(private val context: Context) : PermissionStatusSource {
    override fun read(): Map<AppPermission, PermissionStatus> =
        AppPermission.entries.associateWith { toStatus(isGranted(it)) }

    private fun isGranted(permission: AppPermission): Boolean = when (permission) {
        AppPermission.POST_NOTIFICATIONS -> notificationsAllowed()
        AppPermission.ACCESSIBILITY -> accessibilityEnabled()
        AppPermission.NOTIFICATION_ACCESS -> notificationListenerEnabled()
        AppPermission.RECORD_AUDIO -> microphoneAllowed()
        AppPermission.READ_CONTACTS -> contactsAllowed()
    }

    private fun contactsAllowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    private fun microphoneAllowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Read straight from the setting, like accessibility. `NotificationManagerCompat.getEnabledListenerPackages` keeps
     * its last answer when the setting becomes null, so on Android 8 it kept saying "enabled" after access was removed.
     */
    private fun notificationListenerEnabled(): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, ENABLED_NOTIFICATION_LISTENERS)
        return isServiceEnabled(enabled, context.packageName)
    }

    private fun notificationsAllowed(): Boolean =
        if (Sdk.atLeast(API_POST_NOTIFICATIONS_RUNTIME)) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

    private fun accessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return isServiceEnabled(enabled, context.packageName)
    }
}

private fun toStatus(granted: Boolean): PermissionStatus =
    if (granted) PermissionStatus.GRANTED else PermissionStatus.DENIED

/** Parses `enabled_accessibility_services` ("pkg/Service:pkg2/Service2"); pure so it is unit-testable. */
internal fun isServiceEnabled(enabledServices: String?, packageName: String): Boolean =
    enabledServices.orEmpty().split(':').any { it.startsWith("$packageName/") }
