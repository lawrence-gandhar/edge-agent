package com.personal.edgeagent.tools.appactions

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.platform.IntentLauncher
import com.personal.edgeagent.core.platform.Sdk
import com.personal.edgeagent.domain.tools.ActivityLauncher
import com.personal.edgeagent.domain.tools.LaunchRequest
import com.personal.edgeagent.domain.tools.LaunchableApp
import com.personal.edgeagent.domain.tools.LaunchableApps

private const val API_RESOLVE_INFO_FLAGS = 33

/**
 * Installed apps that have a launcher entry. Visibility follows the `<queries>` declared in the app manifest
 * (the library cannot declare it for the app), so QUERY_ALL_PACKAGES is never needed.
 */
@SuppressLint("QueryPermissionsNeeded")
class AndroidLaunchableApps(private val packageManager: PackageManager) : LaunchableApps {
    override fun list(): List<LaunchableApp> =
        queryLauncherActivities()
            .map {
                LaunchableApp(
                    label = it.loadLabel(packageManager).toString(),
                    packageName = it.activityInfo.packageName,
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }

    private fun launcherIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    private fun queryLauncherActivities() = launcherIntent().let { intent ->
        if (Sdk.atLeast(API_RESOLVE_INFO_FLAGS)) {
            packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, 0)
        }
    }
}

/** Turns a [LaunchRequest] into an Intent and starts it through the shared [IntentLauncher]. */
class IntentActivityLauncher(
    private val factory: IntentFactory,
    private val launcher: IntentLauncher,
) : ActivityLauncher {
    override fun launch(request: LaunchRequest): AppResult<Unit> {
        val intent = factory.create(request)
            ?: return failure(AppError.Unavailable("Nothing to launch for $request (no launcher activity)"))
        return launcher.launch(intent)
    }
}
