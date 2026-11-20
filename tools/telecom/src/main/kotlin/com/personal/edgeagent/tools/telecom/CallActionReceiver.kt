package com.personal.edgeagent.tools.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Answer and Decline buttons of the incoming-call notification. Only this app can send them (not exported). */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_CALL_ID) ?: return
        val controller = TelecomCallController()
        when (intent.action) {
            ACTION_ANSWER -> controller.answer(id)
            ACTION_DECLINE -> controller.reject(id)
        }
    }

    companion object {
        const val ACTION_ANSWER = "com.personal.edgeagent.action.CALL_ANSWER"
        const val ACTION_DECLINE = "com.personal.edgeagent.action.CALL_DECLINE"
        const val EXTRA_CALL_ID = "callId"
    }
}
