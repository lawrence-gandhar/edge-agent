package com.personal.edgeagent.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

const val ACTION_POST_TEST_NOTIFICATION = "com.personal.edgeagent.debug.POST_TEST_NOTIFICATION"

/**
 * Debug-only: lets adb post the reply-capable test notification, e.g.
 * `adb shell am broadcast -a com.personal.edgeagent.debug.POST_TEST_NOTIFICATION --es title Alice --es text Hi`.
 */
class PostTestNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "Test sender"
        val text = intent.getStringExtra("text") ?: "Test message"
        TestNotificationPoster.post(context, intent.getIntExtra("id", DEFAULT_ID), title, text)
    }

    private companion object {
        const val DEFAULT_ID = 9_100
    }
}
