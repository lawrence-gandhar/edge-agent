package com.personal.edgeagent.debug

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlin.math.abs

private const val TAG = "CallAudioProbe"
private const val RATE = 16_000
private const val FRAMES = 8_000
private const val QUIET = 50

/** Phase 21A (debug only): can an ordinary app read call audio? Logs one line per source. Never in release. */
class CallAudioProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SOURCES.forEach { (name, source) -> Log.i(TAG, "$name: ${tryRead(source)}") }
    }

    @SuppressLint("MissingPermission") // RECORD_AUDIO is granted in the app; a refusal is the result being measured.
    private fun tryRead(source: Int): String = try {
        val rec = AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, FRAMES * 4)
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            "NOT_INITIALIZED"
        } else {
            val buf = ShortArray(FRAMES)
            rec.startRecording()
            val n = rec.read(buf, 0, FRAMES)
            rec.stop()
            rec.release()
            "read=$n peak=${buf.take(n.coerceAtLeast(0)).maxOfOrNull { abs(it.toInt()) } ?: 0} " +
                if ((buf.maxOfOrNull { abs(it.toInt()) } ?: 0) > QUIET) "AUDIO" else "SILENT"
        }
    } catch (e: Exception) {
        "REFUSED ${e.javaClass.simpleName}: ${e.message}"
    }

    private companion object {
        val SOURCES = listOf(
            "VOICE_DOWNLINK" to MediaRecorder.AudioSource.VOICE_DOWNLINK,
            "VOICE_UPLINK" to MediaRecorder.AudioSource.VOICE_UPLINK,
            "VOICE_CALL" to MediaRecorder.AudioSource.VOICE_CALL,
            "VOICE_COMMUNICATION" to MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            "MIC" to MediaRecorder.AudioSource.MIC,
        )
    }
}
