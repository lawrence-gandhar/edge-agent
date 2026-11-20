package com.personal.edgeagent.tools.telecom

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.telecom.CallController
import com.personal.edgeagent.domain.telecom.CallInfo
import kotlinx.coroutines.flow.StateFlow

/** [CallController] over the live Telecom calls held by [CallRegistry]. */
class TelecomCallController : CallController {
    override val calls: StateFlow<List<CallInfo>> get() = CallRegistry.calls

    override fun answer(id: String) = withCall(id) { it.answer(VideoProfile.STATE_AUDIO_ONLY) }
    override fun reject(id: String) = withCall(id) { it.reject(false, null) }
    override fun hangUp(id: String) = withCall(id) { it.disconnect() }
    override fun hold(id: String, on: Boolean) = withCall(id) { if (on) it.hold() else it.unhold() }

    override fun setMuted(on: Boolean) = withService { it.setMuted(on) }

    @Suppress("DEPRECATION") // setAudioRoute is deprecated from API 34 but still works on every version we support.
    override fun setSpeaker(on: Boolean) = withService {
        it.setAudioRoute(if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE)
    }

    private fun withCall(id: String, action: (Call) -> Unit): AppResult<Unit> {
        val call = CallRegistry.find(id) ?: return failure(AppError.Unavailable("That call is no longer active"))
        action(call)
        return AppResult.Success(Unit)
    }

    private fun withService(action: (InCallService) -> Unit): AppResult<Unit> {
        val service = CallRegistry.service ?: return failure(AppError.Unavailable("No call is in progress"))
        action(service)
        CallRegistry.publish()
        return AppResult.Success(Unit)
    }
}
