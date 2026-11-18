package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LazySpeechSynthesizerTest {
    private class Voice : LoadedVoice {
        var closed = false

        override fun synthesize(text: String): Flow<PcmChunk> =
            listOf(PcmChunk(ShortArray(text.length), PcmFormat(22_050))).asFlow()

        override fun close() {
            closed = true
        }
    }

    private var loads = 0
    private val voices = mutableListOf<Voice>()

    private fun TestScope.resource(failWith: VoiceException? = null) = IdleResource<LoadedVoice>(
        load = {
            failWith?.let { throw it }
            loads++
            Voice().also { voices += it }
        },
        close = { it.close() },
        idleMillis = 1_000,
        scope = backgroundScope,
    )

    @Test
    fun theVoiceLoadsOnFirstUseIsSharedAndGivenBackWhenIdle() = runTest {
        val lazy = LazySpeechSynthesizer(resource())
        assertEquals(0, loads)
        assertEquals(5, lazy.synthesize("hello").toList().single().samples.size)
        assertEquals(3, lazy.synthesize("abc").toList().single().samples.size)
        assertEquals("one load served both", 1, loads)
        advanceTimeBy(1_001)
        runCurrent()
        assertTrue("given back after the idle time", voices.single().closed)
    }

    @Test
    fun aMissingVoiceSurfacesWhenCollectedWithItsReason() = runTest {
        val lazy = LazySpeechSynthesizer(resource(VoiceException(VoiceError.VOICE_MODEL_MISSING, "none")))
        val flow = lazy.synthesize("hello")
        val failure = runCatching { flow.toList() }.exceptionOrNull()
        assertEquals(VoiceError.VOICE_MODEL_MISSING, (failure as VoiceException).error)
        assertFalse(loads > 0)
    }
}
