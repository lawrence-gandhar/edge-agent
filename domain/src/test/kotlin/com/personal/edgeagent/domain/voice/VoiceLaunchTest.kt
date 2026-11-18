package com.personal.edgeagent.domain.voice

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceLaunchTest {
    @Test
    fun aRequestMadeBeforeAnyoneListensIsKeptAndDeliveredOnce() = runTest {
        val signal = ChannelVoiceLaunch()
        signal.request()
        signal.pending.first()
        val later = mutableListOf<Unit>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { signal.pending.collect { later += it } }
        assertTrue("the first request was used up and is not delivered again", later.isEmpty())
        job.cancel()
    }

    @Test
    fun askingTwiceBeforeItIsTakenIsTheSameAsAskingOnce() = runTest {
        val signal = ChannelVoiceLaunch()
        signal.request()
        signal.request()
        signal.request()
        val taken = mutableListOf<Unit>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { signal.pending.collect { taken += it } }
        assertEquals(1, taken.size)
        job.cancel()
    }

    @Test
    fun eachRequestMadeWhileSomeoneListensIsDelivered() = runTest {
        val signal = ChannelVoiceLaunch()
        val taken = mutableListOf<Unit>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { signal.pending.collect { taken += it } }
        signal.request()
        signal.request()
        assertEquals(2, taken.size)
        job.cancel()
    }

    @Test
    fun theMicrophoneIsOpenOnlyWhileListeningOrFinishingWhatWasHeard() {
        assertTrue(VoiceState.Listening().isCapturing)
        assertTrue(VoiceState.Transcribing("x").isCapturing)
        listOf(
            VoiceState.Idle, VoiceState.Thinking("x"), VoiceState.Speaking("x"), VoiceState.Error(VoiceError.NO_SPEECH),
        ).forEach { assertFalse("$it", it.isCapturing) }
    }
}
