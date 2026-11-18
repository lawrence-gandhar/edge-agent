package com.personal.edgeagent.voice

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.personal.edgeagent.MainActivity
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.PermissionStatusSource
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.domain.voice.VoiceAssetManagement
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import com.personal.edgeagent.domain.voice.VoiceSessionController
import com.personal.edgeagent.domain.voice.WakeConditions
import com.personal.edgeagent.domain.voice.WakeWindow
import com.personal.edgeagent.domain.voice.WakeWordController
import com.personal.edgeagent.domain.voice.WakeWordDetector
import com.personal.edgeagent.domain.voice.WakeWordStatus
import com.personal.edgeagent.domain.voice.isCapturing
import com.personal.edgeagent.voice.runtime.KeywordEngine
import com.personal.edgeagent.voice.runtime.WakeWordRunner
import com.personal.edgeagent.voice.sherpa.SherpaKeywordEngine
import com.personal.edgeagent.voice.sherpa.SherpaKeywordLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean

/** One thread is enough for the tiny always-on model and keeps the battery cost low. */
private const val WAKE_THREADS = 1

/** Loads the imported wake word model, verified against its import hash like every other voice model. */
class WakeWordModelLoader(
    private val store: VoiceAssetStore,
    private val management: VoiceAssetManagement,
    private val dispatchers: DispatcherProvider,
) {
    suspend fun load(): KeywordEngine = withContext(dispatchers.io) {
        val asset = verifiedBundle(store, management, VoiceAssetKind.KWS, VoiceError.MODEL_MISSING, "wake word model")
        val layout = SherpaKeywordLayout.resolve(File(asset.path))
            ?: throw VoiceException(
                VoiceError.MODEL_MISSING,
                "${asset.displayName} needs encoder, decoder, joiner, tokens and keywords files",
            )
        SherpaKeywordEngine.load(layout, WAKE_THREADS)
    }
}

/** Whether the app has a screen showing: a wake word hit opens the app only if it may (Android 14 and 15). */
class AppVisibility {
    private val visible = AtomicBoolean(false)

    val isVisible: Boolean get() = visible.get()

    fun set(value: Boolean) = visible.set(value)
}

/** The hour of the day (local), emitted when it changes. The system's time tick is an event, not a polling loop. */
fun interface HourSource {
    fun hours(): Flow<Int>
}

class AndroidHourSource(private val context: Context) : HourSource {
    override fun hours(): Flow<Int> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                trySend(currentHour())
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        }
        context.registerReceiver(receiver, filter)
        trySend(currentHour())
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    private fun currentHour(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
}

/** Everything the wake word decision depends on, as one stream built from events (settings, budget, store, voice). */
class WakeConditionsSource(
    private val settings: SettingsRepository,
    private val budgets: ResourceBudgets,
    private val store: VoiceAssetStore,
    private val permissions: PermissionStatusSource,
    private val voice: VoiceSessionController,
    private val hours: HourSource,
) {
    fun conditions(): Flow<WakeConditions> = combine(
        settings.settings.map { it to (permissions.read()[AppPermission.RECORD_AUDIO] == PermissionStatus.GRANTED) },
        budgets.budget.map { it.allowBackgroundWork && it.allowModelLoad }.distinctUntilChanged(),
        store.observeAll().map { assets -> assets.any { it.kind == VoiceAssetKind.KWS } }.distinctUntilChanged(),
        voice.state.map { it.isCapturing }.distinctUntilChanged(),
        hours.hours(),
    ) { (app, allowed), budgetAllows, model, busy, hour -> conditionsOf(app, allowed, budgetAllows, model, busy, hour) }

    private fun conditionsOf(
        app: AppSettings,
        allowed: Boolean,
        budgetAllows: Boolean,
        model: Boolean,
        busy: Boolean,
        hour: Int,
    ) = WakeConditions(
        enabled = app.wakeWordEnabled,
        consented = app.wakeWordConsented,
        microphoneAllowed = allowed,
        modelInstalled = model,
        budgetAllows = budgetAllows,
        hour = hour,
        window = WakeWindow(app.wakeWordFromHour, app.wakeWordToHour),
        microphoneBusy = busy,
    )
}

/** The wake word's status for the screens. The service writes it; it reads Off when the service is not running. */
class WakeStatusBoard : WakeWordController {
    private val current = MutableStateFlow<WakeWordStatus>(WakeWordStatus.Off)
    override val status: StateFlow<WakeWordStatus> = current

    fun publish(status: WakeWordStatus) {
        current.value = status
    }
}

const val WAKE_HIT_CHANNEL_ID = "ea_wake_hit"
private const val WAKE_HIT_NOTIFICATION_ID = 4_004

/**
 * What a hit does. With the app on screen it opens the Dashboard listening (the path the tile uses). With the app away
 * it posts one notification, "Heard you - tap to speak", because Android only lets the person's own tap open the app
 * and its microphone then (ADR-048): the wake word never answers from the background.
 */
class WakeHitHandler(private val context: Context, private val visibility: AppVisibility) {
    fun onHit() {
        val open = Intent(context, MainActivity::class.java).setAction(ACTION_VOICE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (visibility.isVisible) context.startActivity(open) else notify(open)
    }

    private fun notify(open: Intent) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(WAKE_HIT_CHANNEL_ID, "Wake word", NotificationManager.IMPORTANCE_HIGH),
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val tap = PendingIntent.getActivity(context, 1, open, flags)
        manager.notify(
            WAKE_HIT_NOTIFICATION_ID,
            android.app.Notification.Builder(context, WAKE_HIT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Heard you")
                .setContentText("Tap to speak.")
                .setContentIntent(tap)
                .setAutoCancel(true)
                .setTimeoutAfter(HIT_NOTIFICATION_TIMEOUT_MILLIS)
                .build(),
        )
    }
}

private const val HIT_NOTIFICATION_TIMEOUT_MILLIS = 30_000L

/** The wake word's parts, put together when its service starts (the microphone exists only while that service runs). */
class WakeWordAssembly(
    private val source: AudioSource,
    private val detector: WakeWordDetector,
    private val conditions: WakeConditionsSource,
    private val hit: WakeHitHandler,
) {
    fun start(scope: CoroutineScope): WakeWordRunner =
        WakeWordRunner(source, detector, conditions.conditions(), hit::onHit, scope)
}
