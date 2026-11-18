package com.personal.edgeagent.core.platform

import android.content.pm.PackageManager

private const val API_APPLICATION_INFO_FLAGS = 33

/** Package name to human app name. Falls back to the package name when the app is not visible to us. */
class AppLabelResolver(private val packageManager: PackageManager) {
    fun label(packageName: String): String =
        try {
            packageManager.getApplicationLabel(applicationInfo(packageName)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }

    private fun applicationInfo(packageName: String) =
        if (Sdk.atLeast(API_APPLICATION_INFO_FLAGS)) {
            packageManager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(packageName, 0)
        }
}
