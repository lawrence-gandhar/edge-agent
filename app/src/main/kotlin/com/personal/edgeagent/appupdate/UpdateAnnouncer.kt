package com.personal.edgeagent.appupdate

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.personal.edgeagent.MainActivity
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.update.AppUpdater
import com.personal.edgeagent.domain.update.UpdateOffer
import com.personal.edgeagent.domain.update.UpdateState
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** The `ea_` prefix keeps the app's own notifications out of the notification tools' view. */
const val UPDATE_CHANNEL_ID = "ea_updates"
const val EXTRA_CHECK_UPDATE = "check_update"
private const val NOTIFICATION_ID = 4_101
private const val UPDATE_WORK = "update-check"

/** Posts "Version X is available" and opens the app asking about it. Returns false when Android would drop it. */
class UpdateNotifier(private val context: Context) {
    fun post(offer: UpdateOffer): Boolean {
        if (!mayNotify()) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(UPDATE_CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val notification = Notification.Builder(context, UPDATE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Version ${offer.versionName} is available")
            .setContentText("Open Edge Agent to update. Your settings are kept.")
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        return true
    }

    private fun mayNotify(): Boolean = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    private fun openApp(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_CHECK_UPDATE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getActivity(context, 1, intent, flags)
    }
}

/** Decides, from the saved choices only, whether to look for an update and whether to tell the person. */
class UpdateAnnouncer(
    private val updater: AppUpdater,
    private val settings: SettingsRepository,
    private val notifier: UpdateNotifier,
) {
    /** The daily background check: look, and post one notification per new, unskipped release. */
    suspend fun runDaily() {
        val config = settings.settings.first().update
        if (!config.checkDaily || !config.isConsented) return
        val result = updater.check()
        if (result is UpdateState.Available && config.shouldAnnounce(result.offer) && notifier.post(result.offer)) {
            settings.update { it.copy(update = it.update.copy(notifiedVersionCode = result.offer.versionCode)) }
        }
    }

    /**
     * The check made when the app opens: always after a tap on the notification, otherwise only when the daily check
     * is on. A skipped release is not offered again unless the person asked for it.
     */
    suspend fun runOnOpen(fromNotification: Boolean) {
        val config = settings.settings.first().update
        if (!fromNotification && !(config.checkDaily && config.isConsented)) return
        val result = updater.check()
        val skipped = result is UpdateState.Available && result.offer.versionCode <= config.skippedVersionCode
        if (skipped && !fromNotification) updater.dismiss()
    }
}

/** Runs [UpdateAnnouncer.runDaily] once a day on Wi-Fi; a failed check is simply tried again tomorrow. */
class UpdateCheckWorker(
    context: Context,
    params: WorkerParameters,
    private val announcer: UpdateAnnouncer,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        announcer.runDaily()
        return Result.success()
    }
}

/** Turns the daily check on or off with the person's choice. Off means no work is scheduled at all. */
class UpdateScheduling(private val context: Context) {
    fun apply(enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(UPDATE_WORK)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()
        work.enqueueUniquePeriodicWork(UPDATE_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
