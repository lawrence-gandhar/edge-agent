package com.personal.edgeagent.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.EntryPointAccessors

const val ACTION_SPEAK = "com.personal.edgeagent.debug.SPEAK"

/**
 * Debug-only: has the app's real voice session read a sentence aloud, through the real voice model, speaker and log,
 * e.g. `adb shell am broadcast -a com.personal.edgeagent.debug.SPEAK --es text "Hello there."`. It is how the
 * acceptance script exercises spoken replies on an emulator, whose microphone cannot say a request.
 */
class SpeakReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: return
        EntryPointAccessors.fromApplication(context.applicationContext, ToolsEntryPoint::class.java)
            .voiceSession()
            .speak(text)
    }
}
