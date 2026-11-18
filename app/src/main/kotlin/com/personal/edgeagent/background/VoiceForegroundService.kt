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
import com.personal.edgeagent.domain.voice.VoiceSessionController
import com.personal.edgeagent.domain.voice.isCapturing
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The prefix `ea_` keeps the app's own notifications out of the notification tools' view. */
const val VOICE_CHANNEL_ID = "ea_voice"
const val ACTION_STOP_VOICE = "com.personal.edgeagent.action.STOP_VOICE"
private const val VOICE_NOTIFICATION_ID = 4_003

/**
 * Lets the microphone stay open if the person leaves the app while it is listening, and only then: it is started by
 * the [ForegroundCoordinator] when a session starts listening (the app is on screen, which Android 14 requires for a
 * microphone service) and ends itself the moment the session stops capturing. The notification says the microphone is
 * on and has a Stop action. Nothing is kept anywhere: if the process dies, the service, the notification and the
 * session all go with it.
 */
@AndroidEntryPoint
class VoiceForegroundService : Service() {
    @Inject
    lateinit var voice: VoiceSessionController

    @Inject
    lateinit var dispatchers: DispatcherProvider

    private lateinit var scope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        scope = CoroutineScope(SupervisorJob() + dispatchers.main)
        enterForeground()
        scope.launch { voice.state.collect { if (!it.isCapturing) stopSelf() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_VOICE) voice.cancel() else enterForeground()
        return START_NOT_STICKY
    }

    /** Android 15 (not used by the microphone type today, handled anyway): end the session and let go. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        voice.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        if (this::scope.isInitialized) scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun enterForeground() {
        val notification = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this, VOICE_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(VOICE_NOTIFICATION_ID, notification)
        }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(VOICE_CHANNEL_ID, "Voice listening", NotificationManager.IMPORTANCE_LOW),
        )
        return Notification.Builder(this, VOICE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Listening")
            .setContentText("The microphone is on. Nothing is recorded or sent.")
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, STOP_LABEL, stopIntent()).build())
            .build()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this, 2, Intent(this, VoiceForegroundService::class.java).setAction(ACTION_STOP_VOICE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
