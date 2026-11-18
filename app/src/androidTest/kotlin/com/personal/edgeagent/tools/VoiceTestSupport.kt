package com.personal.edgeagent.tools

import androidx.test.platform.app.InstrumentationRegistry
import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.VoiceAssetDescriptor
import com.personal.edgeagent.domain.voice.VoiceAssetStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val FRAME_SAMPLES = 1_600
private const val WAV_HEADER_SEARCH_LIMIT = 512

/** A voice asset store held in memory, for tests that exercise the real files and the real engine. */
class MemoryVoiceAssetStore : VoiceAssetStore {
    private val items = MutableStateFlow<List<VoiceAssetDescriptor>>(emptyList())

    override fun observeAll(): Flow<List<VoiceAssetDescriptor>> = items

    override suspend fun find(id: String) = items.value.firstOrNull { it.id == id }

    override suspend fun upsert(asset: VoiceAssetDescriptor) {
        items.value = items.value.filter { it.id != asset.id } + asset
    }

    override suspend fun delete(id: String) {
        items.value = items.value.filter { it.id != id }
    }
}

/** A recording of speech (16 kHz, 16-bit, mono WAV) played as 100 ms frames, the way the microphone would deliver it. */
class WavAudioSource(wav: ByteArray, leadingSilenceSeconds: Double = 0.0) : AudioSource {
    private val samples: ShortArray =
        ShortArray((leadingSilenceSeconds * PcmFormat.SPEECH_16K.sampleRateHz).toInt()) + pcmOf(wav)

    override val format: PcmFormat = PcmFormat.SPEECH_16K

    val seconds: Double get() = samples.size.toDouble() / format.sampleRateHz

    override fun frames(): Flow<ShortArray> = flow {
        samples.toList().chunked(FRAME_SAMPLES).forEach { emit(it.toShortArray()) }
    }

    private fun pcmOf(wav: ByteArray): ShortArray {
        val buffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        val dataAt = (12 until minOf(wav.size - 8, WAV_HEADER_SEARCH_LIMIT)).firstOrNull { at ->
            wav[at] == 'd'.code.toByte() && wav[at + 1] == 'a'.code.toByte() &&
                wav[at + 2] == 't'.code.toByte() && wav[at + 3] == 'a'.code.toByte()
        } ?: error("not a WAV file")
        val length = buffer.getInt(dataAt + 4).coerceAtMost(wav.size - dataAt - 8)
        return ShortArray(length / 2) { buffer.getShort(dataAt + 8 + it * 2) }
    }
}

/** Silence, forever, one frame at a time: a microphone nobody is speaking into. Records when it was let go. */
class EndlessSilence(private val onStopped: () -> Unit) : AudioSource {
    override val format: PcmFormat = PcmFormat.SPEECH_16K

    override fun frames(): Flow<ShortArray> = flow {
        try {
            while (true) {
                emit(ShortArray(FRAME_SAMPLES))
                kotlinx.coroutines.delay(FRAME_DELAY_MILLIS)
            }
        } finally {
            onStopped()
        }
    }

    private companion object {
        const val FRAME_DELAY_MILLIS = 20L
    }
}

/** A file from the test app's assets (the speech recordings), which live in the test package, not the app. */
fun readAsset(name: String): ByteArray =
    InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }

/** Word error rate: word-level edit distance over the number of words in the reference, case ignored. */
fun wordErrorRate(reference: String, heard: String): Double {
    val ref = reference.lowercase().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val hyp = heard.lowercase().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    var previous = IntArray(hyp.size + 1) { it }
    for (i in 1..ref.size) {
        val current = IntArray(hyp.size + 1).also { it[0] = i }
        for (j in 1..hyp.size) {
            val substitute = previous[j - 1] + if (ref[i - 1] == hyp[j - 1]) 0 else 1
            current[j] = minOf(substitute, previous[j] + 1, current[j - 1] + 1)
        }
        previous = current
    }
    return previous[hyp.size].toDouble() / ref.size
}
