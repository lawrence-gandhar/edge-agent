package com.personal.edgeagent.voice

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.personal.edgeagent.MainActivity

/** The intent action every hands-free entry point uses to ask the app to open and start listening. */
const val ACTION_VOICE = "com.personal.edgeagent.action.VOICE"

/** The intent actions that mean "start listening": the tile's own, the headset button, and an assistant gesture. */
val VOICE_ACTIONS = setOf(ACTION_VOICE, Intent.ACTION_VOICE_COMMAND, Intent.ACTION_ASSIST)

/**
 * The Quick Settings tile "Ask by voice". Tapping it opens the app on the Dashboard, listening: the microphone is only
 * ever opened by the visible app (Android 14 refuses a microphone service created from the background, and the app
 * itself must be on screen to get audio focus). On a locked phone with a screen lock the person unlocks first, so the
 * lock screen is never bypassed and nothing is shown over it.
 */
class VoiceTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked && isSecure) unlockAndRun { openApp() } else openApp()
    }

    // Below Android 14 only the Intent overload exists (the PendingIntent one is API 34 and later).
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).setAction(ACTION_VOICE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            startActivityAndCollapse(pending)
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
