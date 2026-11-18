package com.personal.edgeagent.remote.ollama

import kotlin.math.sqrt

/**
 * Decides when an utterance has ended, from loudness alone. The on-device engine endpoints for itself; a server
 * transcribes a finished recording, so the phone has to say when to stop listening. The quiet level is learnt from
 * the first moments, then speech must rise well above it, and a pause after speech ends the utterance.
 */
internal class EnergyEndpointer(private val sampleRateHz: Int) {
    private var elapsedMillis = 0L
    private var noiseSum = 0.0
    private var noiseFrames = 0
    /** True once anything louder than the quiet level has been heard. */
    var heardSpeech = false
        private set
    private var silenceMillis = 0L
    private var speechMillis = 0L

    /** True when the frame completes an utterance: enough speech was heard and then a long enough pause. */
    fun feed(frame: ShortArray): Boolean {
        val millis = frame.size * MILLIS_PER_SECOND / sampleRateHz
        val level = rms(frame)
        if (elapsedMillis < CALIBRATION_MILLIS) learnNoise(level)
        elapsedMillis += millis
        val loud = level > threshold()
        if (loud) hear(millis) else if (heardSpeech) silenceMillis += millis
        return heardSpeech && speechMillis >= MIN_SPEECH_MILLIS && silenceMillis >= END_SILENCE_MILLIS
    }

    private fun hear(millis: Long) {
        heardSpeech = true
        silenceMillis = 0
        speechMillis += millis
    }

    private fun learnNoise(level: Double) {
        noiseSum += level
        noiseFrames++
    }

    private fun threshold(): Double {
        val floor = if (noiseFrames == 0) 0.0 else noiseSum / noiseFrames
        // Capped, so speech that starts at once is not mistaken for the room being loud.
        return (floor * NOISE_FACTOR).coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)
    }

    private fun rms(frame: ShortArray): Double {
        if (frame.isEmpty()) return 0.0
        var sum = 0.0
        frame.forEach { sum += it.toDouble() * it }
        return sqrt(sum / frame.size)
    }

    companion object {
        private const val MILLIS_PER_SECOND = 1_000L
        private const val CALIBRATION_MILLIS = 300L
        private const val MIN_THRESHOLD = 500.0
        private const val MAX_THRESHOLD = 1_500.0
        private const val NOISE_FACTOR = 3.0
        private const val MIN_SPEECH_MILLIS = 200L
        private const val END_SILENCE_MILLIS = 900L
    }
}
