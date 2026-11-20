package com.personal.edgeagent.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.domain.voice.AudioSink
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val BYTES_PER_SAMPLE = 2
private const val BUFFER_SECONDS = 2
private const val MILLIS_PER_SECOND = 1000L
private const val FINISH_SLACK_MILLIS = 400L

/**
 * The speaker: an [AudioTrack] fed as chunks arrive. It asks for audio focus before the first sound and lets other
 * audio duck while it talks; if focus is taken away (a call, another app) the speech stops and later chunks are
 * dropped, so the session ends cleanly instead of talking over the call. Nothing is written to disk (ADR-045).
 */
class AndroidAudioSink(context: Context, private val dispatchers: DispatcherProvider) : AudioSink {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val lock = Any()
    private var track: AudioTrack? = null
    private var focus: AudioFocusRequest? = null
    private var framesWritten = 0L
    private var interrupted = false

    override suspend fun play(chunk: PcmChunk) {
        val target = openFor(chunk) ?: return
        withContext(dispatchers.io) {
            val written = target.write(chunk.samples, 0, chunk.samples.size)
            if (written > 0) synchronized(lock) { framesWritten += written }
        }
    }

    /** Lets what was written finish playing (the track reports when its last frame has been heard), then lets go. */
    override suspend fun finish() {
        val target = synchronized(lock) { track }
        val frames = synchronized(lock) { framesWritten }
        if (target != null && frames > 0) {
            val done = CompletableDeferred<Unit>()
            target.setPlaybackPositionUpdateListener(PositionListener(done))
            target.setNotificationMarkerPosition(frames.toInt())
            target.stop()
            // The marker is the signal; the time still to play (plus a little) is the bound if a device never sends it.
            val remaining = (frames - target.playbackHeadPosition).coerceAtLeast(0)
            val allowed = remaining * MILLIS_PER_SECOND / target.sampleRate + FINISH_SLACK_MILLIS
            withTimeoutOrNull(allowed) { done.await() }
        }
        endOfSpeech()
    }

    override suspend fun stop() = withContext(dispatchers.io) {
        silence()
        endOfSpeech()
    }

    /** One answer is over (heard, cut off or failed): give everything back and be ready for the next answer. */
    private fun endOfSpeech() = synchronized(lock) {
        release()
        interrupted = false
    }

    private fun silence() = synchronized(lock) {
        track?.let { runCatching { it.pause() }; runCatching { it.flush() } }
    }

    private fun openFor(chunk: PcmChunk): AudioTrack? = synchronized(lock) {
        if (interrupted) return null
        track?.let { return it }
        if (!requestFocus()) return null
        buildTrack(chunk.format.sampleRateHz).also {
            track = it
            framesWritten = 0
            it.play()
        }
    }

    private fun buildTrack(rate: Int): AudioTrack {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes())
            .setAudioFormat(format)
            .setBufferSizeInBytes(rate * BYTES_PER_SAMPLE * BUFFER_SECONDS)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            throw VoiceException(VoiceError.AUDIO_UNAVAILABLE, "The speaker could not be opened")
        }
        return track
    }

    /** Other audio may duck while the voice talks. Refused focus (a call is active) means stay silent. */
    private fun requestFocus(): Boolean {
        // During a phone call Telecom owns focus and refuses everyone else; the assistant is meant to speak into the
        // call (speakerphone bridge, ADR-056), so it plays without asking.
        if (audio.mode == AudioManager.MODE_IN_CALL) return true
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes())
            .setOnAudioFocusChangeListener { change -> if (isLoss(change)) interrupt() }
            .build()
        focus = request
        interrupted = audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return !interrupted
    }

    /** Focus was taken away: stop at once and stay quiet for the rest of this answer. */
    private fun interrupt() = synchronized(lock) {
        interrupted = true
        silence()
        release()
    }

    private fun release() = synchronized(lock) {
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
        framesWritten = 0
    }
}

private fun attributes() = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ASSISTANT)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

private fun isLoss(change: Int) =
    change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT

private class PositionListener(
    private val done: CompletableDeferred<Unit>,
) : AudioTrack.OnPlaybackPositionUpdateListener {
    override fun onMarkerReached(track: AudioTrack) {
        done.complete(Unit)
    }

    override fun onPeriodicNotification(track: AudioTrack) = Unit
}
