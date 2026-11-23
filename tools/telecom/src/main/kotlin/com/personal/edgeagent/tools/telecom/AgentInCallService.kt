package com.personal.edgeagent.tools.telecom

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.personal.edgeagent.domain.telecom.ACTION_SHOW_CALL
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
        if (!isRinging(call)) showCallScreen()
    }

    @Suppress("DEPRECATION") // Call.getState() is replaced by Details.getState() only from API 31; minSdk is 26.
    private fun isRinging(call: Call) = call.state == Call.STATE_RINGING

    /** An outgoing call has no ringing notification, so the call screen is opened directly. */
    private fun showCallScreen() = startActivity(
        Intent(ACTION_SHOW_CALL).setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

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
