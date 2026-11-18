package com.personal.edgeagent.core.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure

/** Launches an Intent and reports failure as a value. Shared by every module that opens other apps/Settings. */
interface IntentLauncher {
    fun launch(intent: Intent): AppResult<Unit>
}

class AndroidIntentLauncher(private val context: Context) : IntentLauncher {
    override fun launch(intent: Intent): AppResult<Unit> {
        val launchable = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchable)
            AppResult.Success(Unit)
        } catch (_: ActivityNotFoundException) {
            failure(AppError.Unavailable("No app can handle ${intent.action}"))
        }
    }
}
