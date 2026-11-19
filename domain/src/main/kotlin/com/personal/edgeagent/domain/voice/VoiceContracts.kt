package com.personal.edgeagent.domain.voice

import kotlinx.coroutines.flow.Flow

/** The one audio format the voice layer uses end to end: 16-bit signed PCM. */
data class PcmFormat(val sampleRateHz: Int, val channels: Int = 1) {
    companion object {
        /** What speech engines expect from the microphone. */
        val SPEECH_16K = PcmFormat(sampleRateHz = 16_000)
    }
}

/** A short run of PCM samples (16-bit, one value per sample). */
class PcmChunk(val samples: ShortArray, val format: PcmFormat)

/**
 * The microphone. Cold: capture starts when the flow is collected and the device is released when collection ends or is
 * cancelled. Audio is only ever held in memory (ADR-045).
 */
interface AudioSource {
    val format: PcmFormat
    fun frames(): Flow<ShortArray>
}

/**
 * The speaker. [play] queues a chunk, [finish] returns once everything queued has been heard and the speaker is given
 * back, and [stop] cuts playback at once (and gives the speaker back) so a person can interrupt.
 */
interface AudioSink {
    suspend fun play(chunk: PcmChunk)
    suspend fun finish()
    suspend fun stop()
}

/** What a speech recogniser says while it listens. */
sealed interface SpeechEvent {
    /** The best guess so far; may change. */
    data class Partial(val text: String) : SpeechEvent

    /** The finished utterance; nothing follows it. */
    data class Final(val text: String) : SpeechEvent

    data class Failed(val error: VoiceError) : SpeechEvent
}

/** Speech to text, on the device. Cancelling the collector stops recognition. */
fun interface SpeechToText {
    fun transcribe(audio: Flow<ShortArray>, format: PcmFormat): Flow<SpeechEvent>

    /** Gets ready before listening starts (loads a model), so the wait is not counted as silence. Default: nothing. */
    suspend fun prepare() {}
}

/** Text to speech, on the device. Chunks arrive as they are produced so playback can start early. */
fun interface SpeechSynthesizer {
    fun synthesize(text: String): Flow<PcmChunk>
}

/** Says whether a frame holds speech, so listening can end after a pause. Stateful: call [reset] per session. */
interface VoiceActivityDetector {
    fun isSpeech(frame: ShortArray): Boolean
    fun reset()
}
