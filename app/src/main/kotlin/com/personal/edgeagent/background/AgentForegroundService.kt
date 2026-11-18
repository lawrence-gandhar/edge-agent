package com.personal.edgeagent.background

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.personal.edgeagent.MainActivity
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.di.ApplicationScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The prefix `ea_` keeps the app's own notifications out of the notification tools' view. */
const val BACKGROUND_CHANNEL_ID = "ea_background"
const val ACTION_STOP_AGENTS = "com.personal.edgeagent.action.STOP_AGENTS"
const val STOP_LABEL = "Stop"
private const val NOTIFICATION_ID = 4_002

/**
 * Keeps the app's process alive while agents work, and only then. It is started when the first plan begins and stops
 * itself when the last one ends. The notification shows the work and has a Stop action that cancels everything.
 * Type `specialUse` (Android 14 and later); older versions only need the plain foreground service permission.
 */
@AndroidEntryPoint
class AgentForegroundService : Service() {
    @Inject
    lateinit var source: ForegroundProgressSource

    @Inject
    lateinit var shutdown: AgentShutdown

    @Inject
    lateinit var dispatchers: DispatcherProvider

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    private lateinit var scope: CoroutineScope
    private var latest = ForegroundProgress(plans = 0, step = null, done = 0, total = 0)

    override fun onCreate() {
        super.onCreate()
        scope = CoroutineScope(SupervisorJob() + dispatchers.main)
        // Android requires this within seconds of the start request; here it happens even if stopped at once.
        enterForeground(latest)
        scope.launch {
            source.progress.collect { progress ->
                latest = progress
                if (progress.plans == 0) stopSelf() else notify(progress)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_AGENTS) stopEverything() else enterForeground(latest)
        return START_NOT_STICKY
    }

    /** Android 15: the system is ending the service's time. Same as the Stop action: cancel, give back, stop. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopEverything()

    override fun onDestroy() {
        // Plans belong to the app, not to the service: a service that ends because the work ended, or one that Android
        // ends without a timeout, must never cancel work that has started since. Only the Stop action and the system's
        // timeout cancel plans (both go through stopEverything).
        if (this::scope.isInitialized) scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopEverything() {
        applicationScope.launch {
            shutdown.shutdown()
            stopSelf()
        }
    }

    private fun enterForeground(progress: ForegroundProgress) {
        val notification = notification(progress)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notify(progress: ForegroundProgress) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(progress))
    }

    private fun notification(progress: ForegroundProgress): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(BACKGROUND_CHANNEL_ID, "Agents at work", NotificationManager.IMPORTANCE_LOW),
        )
        val builder = Notification.Builder(this, BACKGROUND_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("Agents are working")
            .setContentText(if (progress.plans == 0) "Starting" else progress.text)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, STOP_LABEL, stopIntent()).build())
        if (progress.total > 0) builder.setProgress(progress.total, progress.done, false)
        return builder.build()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this, 1, Intent(this, AgentForegroundService::class.java).setAction(ACTION_STOP_AGENTS),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
