package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.domain.voice.PcmFormat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val LOUD_SAMPLE = 20_000
private const val FRAME = 8

@OptIn(ExperimentalCoroutinesApi::class)
class StreamingWakeWordDetectorTest {
    private class FakeKeywordStream : KeywordStream {
        var closed = false
        var received = 0
        private var loud = false

        override fun accept(samples: FloatArray, sampleRateHz: Int) {
            received += samples.size
            loud = samples.any { it > 0.1f }
        }

        override fun isReady() = false
        override fun decode() = Unit
        override fun heard() = loud.also { loud = false }
        override fun close() {
            closed = true
        }
    }

    private class FakeKeywordEngine(private val stream: FakeKeywordStream) : KeywordEngine {
        override fun createStream() = stream
        override fun close() = Unit
    }

    private fun TestScope.detector(stream: FakeKeywordStream) = StreamingWakeWordDetector(
        IdleResource({ FakeKeywordEngine(stream) }, { it.close() }, 1_000, backgroundScope),
        StandardTestDispatcher(testScheduler),
    )

    @Test
    fun everyLoudFrameIsAHitAndQuietOnesAreNot() = runTest {
        val stream = FakeKeywordStream()
        val loud = ShortArray(FRAME) { LOUD_SAMPLE.toShort() }
        val frames = flowOf(ShortArray(FRAME), loud, ShortArray(FRAME), loud)
        val hits = detector(stream).hits(frames, PcmFormat.SPEECH_16K).toList()
        assertEquals(2, hits.size)
        assertEquals(4 * FRAME, stream.received)
        assertTrue("the stream is released when the audio ends", stream.closed)
    }
}
