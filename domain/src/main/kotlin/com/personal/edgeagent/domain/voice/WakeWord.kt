package com.personal.edgeagent.domain.voice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Listens for the wake phrase, on the device. Cold: the microphone frames are only read while the flow is collected,
 * and cancelling the collector stops it. Each emission is one hit. Nothing heard before a hit is kept (ADR-045).
 */
fun interface WakeWordDetector {
    fun hits(audio: Flow<ShortArray>, format: PcmFormat): Flow<Unit>
}

/** Why the wake word is switched on but not listening right now. */
enum class WakePause {
    MICROPHONE_NOT_ALLOWED,
    MODEL_MISSING,

    /** Battery saver, low battery, heat or low memory (the resource budget says no). */
    RESOURCE_BUDGET,
    OUTSIDE_HOURS,

    /** Push to talk has the microphone: there is never a second one open. */
    MICROPHONE_BUSY,
}

/** What the wake word is doing, for the screens. Reasons only: never what was heard. */
sealed interface WakeWordStatus {
    data object Off : WakeWordStatus
    data object Listening : WakeWordStatus
    data class Paused(val reason: WakePause) : WakeWordStatus

    /** The detector could not start (the engine refused the model). It stays off until turned on again. */
    data object Failed : WakeWordStatus
}

/** The wake word's state as the screens and the service see it. Switching it on or off is a setting. */
interface WakeWordController {
    val status: StateFlow<WakeWordStatus>
}

/** The hours of the day (0 to 24, local time) in which the wake word listens; [ALL_DAY] is every hour. */
data class WakeWindow(val fromHour: Int = 0, val toHour: Int = HOURS_PER_DAY) {
    fun contains(hour: Int): Boolean = when {
        fromHour == toHour -> true
        fromHour < toHour -> hour in fromHour until toHour
        else -> hour >= fromHour || hour < toHour
    }

    companion object {
        const val HOURS_PER_DAY = 24
        val ALL_DAY = WakeWindow()
    }
}

/** Everything the decision to listen depends on, gathered from events (never polled). */
data class WakeConditions(
    val enabled: Boolean,
    val consented: Boolean,
    val microphoneAllowed: Boolean,
    val modelInstalled: Boolean,
    val budgetAllows: Boolean,
    val hour: Int,
    val window: WakeWindow,
    val microphoneBusy: Boolean,
)

sealed interface WakeDecision {
    /** Switched off, or never agreed to: no service, no microphone. */
    data object Off : WakeDecision
    data object Run : WakeDecision
    data class Pause(val reason: WakePause) : WakeDecision
}

/** The one place that decides whether the wake word listens. Pure: the same conditions always give the same answer. */
object WakePolicy {
    fun decide(c: WakeConditions): WakeDecision = when {
        !c.enabled || !c.consented -> WakeDecision.Off
        !c.microphoneAllowed -> WakeDecision.Pause(WakePause.MICROPHONE_NOT_ALLOWED)
        !c.modelInstalled -> WakeDecision.Pause(WakePause.MODEL_MISSING)
        !c.budgetAllows -> WakeDecision.Pause(WakePause.RESOURCE_BUDGET)
        !c.window.contains(c.hour) -> WakeDecision.Pause(WakePause.OUTSIDE_HOURS)
        c.microphoneBusy -> WakeDecision.Pause(WakePause.MICROPHONE_BUSY)
        else -> WakeDecision.Run
    }
}

/** One plain line for the screen and the notification: what the wake word is doing and why. */
fun WakeWordStatus.describe(): String = when (this) {
    WakeWordStatus.Off -> "Not listening"
    WakeWordStatus.Listening -> "Listening for the wake phrase"
    WakeWordStatus.Failed -> "Could not start. Turn it off and on again"
    is WakeWordStatus.Paused -> "Paused: " + when (reason) {
        WakePause.MICROPHONE_NOT_ALLOWED -> "the microphone is not allowed (see Permissions)"
        WakePause.MODEL_MISSING -> "no wake word model is imported"
        WakePause.RESOURCE_BUDGET -> "battery saver, low battery, heat or low memory"
        WakePause.OUTSIDE_HOURS -> "outside the hours you chose"
        WakePause.MICROPHONE_BUSY -> "you are speaking to the app"
    }
}
