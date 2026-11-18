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
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.voice.WakeWordStatus
import com.personal.edgeagent.domain.voice.describe
import com.personal.edgeagent.voice.WakeStatusBoard
import com.personal.edgeagent.voice.WakeWordAssembly
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

const val WAKE_CHANNEL_ID = "ea_wake_word"
const val ACTION_STOP_WAKE = "com.personal.edgeagent.action.STOP_WAKE"
private const val WAKE_NOTIFICATION_ID = 4_005

/**
 * The optional wake word (Phase 16). The microphone belongs to the runner this service creates and owns: while the
 * service is not running there is no runner and so no microphone, which is what makes "off means off" structural. It is
 * started by the [ForegroundCoordinator] only when the person has switched it on and agreed on the consent screen, with
 * the app on screen (Android 14). The ongoing notification says the microphone may be on and has Turn off. It ends when
 * the setting turns off; after a restart of the phone it does not come back until the person opens the app.
 */
@AndroidEntryPoint
class WakeWordForegroundService : Service() {
    @Inject
    lateinit var assembly: WakeWordAssembly

    @Inject
    lateinit var board: WakeStatusBoard

    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var dispatchers: DispatcherProvider

    private lateinit var scope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        scope = CoroutineScope(SupervisorJob() + dispatchers.main)
        enterForeground(WakeWordStatus.Off)
        val runner = assembly.start(scope)
        scope.launch {
            runner.status.collect {
                board.publish(it)
                enterForeground(it)
            }
        }
        scope.launch {
            settings.settings.map { it.wakeWordEnabled && it.wakeWordConsented }.distinctUntilChanged()
                .collect { if (!it) stopSelf() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_WAKE) {
            scope.launch { settings.update { it.copy(wakeWordEnabled = false, wakeWordConsented = false) } }
        }
        return START_NOT_STICKY
    }

    /** Android 15 (the microphone type has no timeout today, handled anyway): let go; the person can switch it on. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        board.publish(WakeWordStatus.Off)
        if (this::scope.isInitialized) scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun enterForeground(status: WakeWordStatus) {
        val notification = notification(status)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this, WAKE_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(WAKE_NOTIFICATION_ID, notification)
        }
    }

    private fun notification(status: WakeWordStatus): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(WAKE_CHANNEL_ID, "Wake word", NotificationManager.IMPORTANCE_LOW),
        )
        return Notification.Builder(this, WAKE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Wake word is on")
            .setContentText(status.describe() + ". Nothing is recorded or sent.")
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, TURN_OFF_LABEL, turnOffIntent()).build())
            .build()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun turnOffIntent(): PendingIntent = PendingIntent.getService(
        this, TURN_OFF_REQUEST, Intent(this, WakeWordForegroundService::class.java).setAction(ACTION_STOP_WAKE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

private const val TURN_OFF_LABEL = "Turn off"
private const val TURN_OFF_REQUEST = 3
