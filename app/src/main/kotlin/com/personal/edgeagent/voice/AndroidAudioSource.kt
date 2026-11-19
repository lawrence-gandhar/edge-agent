package com.personal.edgeagent.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val FRAMES_PER_SECOND = 10
private const val BUFFER_FRAMES = 4
private const val BYTES_PER_SAMPLE = 2

/**
 * The microphone, as 100 ms frames of 16 kHz mono PCM. Capture starts when the flow is collected and the device is
 * released the moment collection ends or is cancelled, so the microphone is never open outside a listening session or
 * the wake word.
 * Audio is only ever handed on in memory (ADR-045). The permission is checked by whoever starts a session.
 */
class AndroidAudioSource(private val dispatchers: DispatcherProvider) : AudioSource {
    override val format: PcmFormat = PcmFormat.SPEECH_16K

    /**
     * One microphone at a time: the wake word and push to talk share this source, and a second recorder opened while
     * the first is still being released fails on older Android. A collector that arrives first waits its turn, so the
     * hand-over between the wake word and a session needs no coordination between them.
     */
    private val microphone = Mutex()

    @SuppressLint("MissingPermission")
    override fun frames(): Flow<ShortArray> = flow {
        microphone.withLock {
            val rate = format.sampleRateHz
            val frameSamples = rate / FRAMES_PER_SECOND
            val record = openRecorder(rate, frameSamples)
            try {
                record.startRecording()
                while (currentCoroutineContext().isActive) emit(readFrame(record, frameSamples))
            } finally {
                runCatching { record.stop() }
                record.release()
            }
        }
    }.flowOn(dispatchers.io)

    @SuppressLint("MissingPermission")
    private fun openRecorder(rate: Int, frameSamples: Int): AudioRecord {
        val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bytes = maxOf(minimum, frameSamples * BYTES_PER_SAMPLE * BUFFER_FRAMES)
        // MIC, not VOICE_RECOGNITION: on a realme (Unisoc) phone the latter arrives with almost nothing above 1 kHz
        // and the speech model hears no words; the plain microphone decodes the same sentence correctly.
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, bytes,
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw VoiceException(VoiceError.AUDIO_UNAVAILABLE, "The microphone could not be opened")
        }
        return record
    }

    /** Reads until the frame is full; a negative result means the device went away (for example, revoked). */
    private fun readFrame(record: AudioRecord, frameSamples: Int): ShortArray {
        val frame = ShortArray(frameSamples)
        var filled = 0
        while (filled < frameSamples) {
            val read = record.read(frame, filled, frameSamples - filled)
            if (read < 0) throw VoiceException(VoiceError.AUDIO_UNAVAILABLE, "The microphone stopped (code $read)")
            filled += read
        }
        return frame
    }
}
