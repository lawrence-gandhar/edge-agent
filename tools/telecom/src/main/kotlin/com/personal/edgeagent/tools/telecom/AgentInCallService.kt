package com.personal.edgeagent.tools.telecom

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.personal.edgeagent.domain.telecom.CallState

/** The phone app's in-call service (ADR-056): reports every call to [CallRegistry] and rings for incoming ones. */
class AgentInCallService : InCallService() {
    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) = onChanged()
        override fun onDetailsChanged(call: Call, details: Call.Details) = onChanged()
    }
    private val notifier by lazy { IncomingCallNotifier(this) }

    override fun onCreate() {
        super.onCreate()
        CallRegistry.service = this
    }

    override fun onDestroy() {
        CallRegistry.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        call.registerCallback(callback)
        CallRegistry.add(call)
        onChanged()
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        CallRegistry.remove(call)
        onChanged()
    }

    @Deprecated("Replaced by onCallEndpointChanged from API 34; still delivered on every version.")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) = onChanged()

    private fun onChanged() {
        CallRegistry.publish()
        notifier.refresh(CallRegistry.calls.value.filter { it.state != CallState.DISCONNECTED })
    }
}
