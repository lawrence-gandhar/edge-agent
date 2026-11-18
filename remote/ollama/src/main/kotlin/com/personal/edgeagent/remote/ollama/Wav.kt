package com.personal.edgeagent.remote.ollama

import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads and writes 16-bit PCM WAV, the one container the speech server is asked for. In memory only (ADR-045). */
internal object Wav {
    private const val HEADER_BYTES = 44
    private const val FMT_CHUNK_MIN = 16
    private const val PCM_FORMAT = 1
    private const val BITS = 16
    private const val BYTES_PER_SAMPLE = 2
    private const val CHUNK_HEADER = 8
    private const val RIFF_SIZE_OFFSET = 4
    private const val TAG_BYTES = 4
    private const val FMT_CHANNELS_AT = 2
    private const val FMT_RATE_AT = 4
    private const val FMT_BITS_AT = 14

    fun encode(samples: ShortArray, format: PcmFormat): ByteArray {
        val dataBytes = samples.size * BYTES_PER_SAMPLE
        val buffer = ByteBuffer.allocate(HEADER_BYTES + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(HEADER_BYTES + dataBytes - CHUNK_HEADER)
        buffer.put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray()).putInt(FMT_CHUNK_MIN).putShort(PCM_FORMAT.toShort())
        buffer.putShort(format.channels.toShort()).putInt(format.sampleRateHz)
        buffer.putInt(format.sampleRateHz * format.channels * BYTES_PER_SAMPLE)
        buffer.putShort((format.channels * BYTES_PER_SAMPLE).toShort()).putShort(BITS.toShort())
        buffer.put("data".toByteArray()).putInt(dataBytes)
        samples.forEach { buffer.putShort(it) }
        return buffer.array()
    }

    /** Null when the bytes are not 16-bit PCM WAV. A data chunk that claims more than is there is read to the end. */
    fun decode(bytes: ByteArray): PcmChunk? =
        if (isWav(bytes)) readChunks(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN), bytes.size) else null

    private fun isWav(bytes: ByteArray): Boolean =
        bytes.size >= HEADER_BYTES && tagIs(bytes, 0, "RIFF") && tagIs(bytes, CHUNK_HEADER, "WAVE")

    private fun readChunks(buffer: ByteBuffer, size: Int): PcmChunk? {
        var format: PcmFormat? = null
        var found: PcmChunk? = null
        var offset = RIFF_SIZE_OFFSET + CHUNK_HEADER
        while (found == null && offset + CHUNK_HEADER <= size) {
            val claimed = buffer.getInt(offset + RIFF_SIZE_OFFSET)
            val body = offset + CHUNK_HEADER
            when (tagAt(buffer, offset)) {
                "fmt " -> format = formatOf(buffer, body)
                "data" -> found = format?.let { chunkOf(buffer, body, claimed, it) }
            }
            offset = if (claimed < 0) size else body + claimed + (claimed and 1)
        }
        return found
    }

    private fun tagAt(buffer: ByteBuffer, at: Int): String =
        String(ByteArray(TAG_BYTES) { buffer.get(at + it) }, Charsets.US_ASCII)

    private fun formatOf(buffer: ByteBuffer, at: Int): PcmFormat? {
        val isPcm16 = buffer.getShort(at).toInt() == PCM_FORMAT && buffer.getShort(at + FMT_BITS_AT).toInt() == BITS
        val channels = buffer.getShort(at + FMT_CHANNELS_AT).toInt()
        return if (isPcm16) PcmFormat(buffer.getInt(at + FMT_RATE_AT), channels) else null
    }

    private fun chunkOf(buffer: ByteBuffer, at: Int, claimed: Int, format: PcmFormat): PcmChunk {
        val available = buffer.limit() - at
        val length = if (claimed < 0 || claimed > available) available else claimed
        val samples = ShortArray(length / BYTES_PER_SAMPLE) { buffer.getShort(at + it * BYTES_PER_SAMPLE) }
        return PcmChunk(samples, format)
    }

    private fun tagIs(bytes: ByteArray, at: Int, tag: String): Boolean =
        bytes.size >= at + tag.length && tag.indices.all { bytes[at + it] == tag[it].code.toByte() }
}
