package com.personal.edgeagent.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableSharedFlow

/** How an install that did not finish is told to the updater (a successful one replaces the app: no message). */
object InstallResultBus {
    val failures = MutableSharedFlow<String>(extraBufferCapacity = 1)
}

/** Receives Android's answer to an install: shows its confirmation screen, or reports why it stopped. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> confirm(context, intent)
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallResultBus.failures.tryEmit("The update was cancelled")
            else -> InstallResultBus.failures.tryEmit(
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android could not install the update",
            )
        }
    }

    private fun confirm(context: Context, intent: Intent) {
        val prompt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") // The typed overload only exists from Android 13; minSdk is 26.
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        prompt?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
    }
}
