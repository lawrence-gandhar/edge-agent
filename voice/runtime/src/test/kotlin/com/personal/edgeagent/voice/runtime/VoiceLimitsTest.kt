package com.personal.edgeagent.voice.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceLimitsTest {
    @Test
    fun defaultsArePositive() {
        assertEquals(30_000, VoiceLimits().maxUtteranceMillis)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aZeroLimitIsRefused() {
        VoiceLimits(endOfSpeechSilenceMillis = 0)
    }
}
