package com.personal.edgeagent.domain.telecom

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.StateFlow

/** Action the phone screen (`DialerActivity`) answers to; the call notification and the Dashboard both open it. */
const val ACTION_SHOW_CALL = "com.personal.edgeagent.action.SHOW_CALL"

enum class CallState { RINGING, DIALING, ACTIVE, HOLDING, DISCONNECTED }

/** One call as Telecom reports it. Android's `Call` objects never leave `:tools:telecom` (ADR-056). */
data class CallInfo(
    val id: String,
    val number: String,
    val state: CallState,
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val startedAtMillis: Long? = null,
)

/** Controls the calls the phone app handles. Never places a call; see [CallPlacer]. */
interface CallController {
    val calls: StateFlow<List<CallInfo>>

    fun answer(id: String): AppResult<Unit>
    fun reject(id: String): AppResult<Unit>
    fun hangUp(id: String): AppResult<Unit>
    fun hold(id: String, on: Boolean): AppResult<Unit>
    fun setMuted(on: Boolean): AppResult<Unit>
    fun setSpeaker(on: Boolean): AppResult<Unit>
}

/** Places an outgoing call. Callers must already have the person's tap or an approved `phone.call`. */
fun interface CallPlacer {
    fun place(number: String): AppResult<Unit>
}

/** Whether this app is the device's phone app, and the system dialog that makes it one. */
interface DialerRole {
    fun isAvailable(): Boolean
    fun isHeld(): Boolean

    /** Opens the system dialog; the answer is read again with [isHeld] when the app resumes. */
    fun request(): AppResult<Unit>
}
