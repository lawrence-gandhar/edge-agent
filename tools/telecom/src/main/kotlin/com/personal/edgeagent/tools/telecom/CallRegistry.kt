package com.personal.edgeagent.tools.telecom

import android.annotation.SuppressLint
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.IdentityHashMap

/**
 * The one place Telecom's `Call` objects live. Android creates [AgentInCallService], so the registry is the process
 * wide meeting point between it and the injected [TelecomCallController]. Everything outside this module sees [CallInfo].
 */
// The service reference is set in onCreate and cleared in onDestroy of AgentInCallService, so nothing outlives it.
@SuppressLint("StaticFieldLeak")
object CallRegistry {
    private val ids = IdentityHashMap<Call, String>()
    private val live = LinkedHashMap<String, Call>()
    private var counter = 0
    private val state = MutableStateFlow<List<CallInfo>>(emptyList())

    @Volatile
    var service: InCallService? = null

    val calls: StateFlow<List<CallInfo>> get() = state

    @Synchronized
    fun add(call: Call) {
        val id = "call-${++counter}"
        ids[call] = id
        live[id] = call
        publish()
    }

    @Synchronized
    fun remove(call: Call) {
        ids.remove(call)?.let { live.remove(it) }
        publish()
    }

    @Synchronized
    fun find(id: String): Call? = live[id]

    @Synchronized
    fun publish() {
        state.value = live.map { (id, call) -> toInfo(id, call) }
    }

    private fun toInfo(id: String, call: Call): CallInfo {
        val audio = service?.callAudioState
        val callState = mapState(call)
        return CallInfo(
            id = id,
            number = call.details.handle?.schemeSpecificPart.orEmpty(),
            state = callState,
            muted = audio?.isMuted == true,
            speaker = audio?.route == CallAudioState.ROUTE_SPEAKER,
            startedAtMillis = call.details.connectTimeMillis.takeIf { it > 0 && callState == CallState.ACTIVE },
        )
    }

    @Suppress("DEPRECATION") // Call.getState() is replaced by Details.getState() only from API 31; minSdk is 26.
    private fun mapState(call: Call): CallState = when (call.state) {
        Call.STATE_RINGING -> CallState.RINGING
        Call.STATE_ACTIVE -> CallState.ACTIVE
        Call.STATE_HOLDING -> CallState.HOLDING
        Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> CallState.DISCONNECTED
        else -> CallState.DIALING
    }
}
