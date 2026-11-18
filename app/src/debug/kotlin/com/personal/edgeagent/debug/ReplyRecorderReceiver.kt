package com.personal.edgeagent.debug

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Debug-only receiver for the test notification's reply action. */
class ReplyRecorderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reply = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY_KEY)
        if (reply != null) {
            ReplyRecorder.replies += reply.toString()
            Log.i("EA/TestReply", "reply received: $reply") // debug test data only
        }
    }
}
