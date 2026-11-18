package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.testing.FakeOpenMicrophone
import com.personal.edgeagent.domain.voice.WakeConditions
import com.personal.edgeagent.domain.voice.WakePause
import com.personal.edgeagent.domain.voice.WakeWindow
import com.personal.edgeagent.domain.voice.WakeWordDetector
import com.personal.edgeagent.domain.voice.WakeWordStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val LOUD = 5_000
private const val QUIET_LIMIT = 1_000

@OptIn(ExperimentalCoroutinesApi::class)
class WakeWordRunnerTest {
    private val on = WakeConditions(
        enabled = true, consented = true, microphoneAllowed = true, modelInstalled = true, budgetAllows = true,
        hour = 12, window = WakeWindow.ALL_DAY, microphoneBusy = false,
    )
    private val conditions = MutableStateFlow(on.copy(enabled = false))
    private var hits = 0

    /** Says "heard" for every loud frame and forgets the audio at once. */
    private val detector = WakeWordDetector { audio, _ ->
        flow { audio.collect { frame -> if (frame.any { it > QUIET_LIMIT }) emit(Unit) } }
    }

    private fun TestScope.runner(mic: FakeOpenMicrophone, wake: WakeWordDetector = detector) =
        WakeWordRunner(mic, wake, conditions, { hits++ }, backgroundScope).also { runCurrent() }

    @Test
    fun switchedOffMeansNoMicrophoneIsEverOpened() = runTest {
        val mic = FakeOpenMicrophone()
        val runner = runner(mic)
        assertEquals(WakeWordStatus.Off, runner.status.value)
        assertEquals(0, mic.opened)
        conditions.value = on.copy(consented = false)
        runCurrent()
        assertEquals("no consent is the same as off", 0, mic.opened)
    }

    @Test
    fun listeningOpensTheMicrophoneAndAHitIsReportedOnce() = runTest {
        val mic = FakeOpenMicrophone(listOf(ShortArray(4), ShortArray(4) { LOUD.toShort() }, ShortArray(4)))
        conditions.value = on
        val runner = runner(mic)
        assertEquals(WakeWordStatus.Listening, runner.status.value)
        assertTrue(mic.isOpen)
        assertEquals(1, hits)
    }

    @Test
    fun turningItOffClosesTheMicrophone() = runTest {
        val mic = FakeOpenMicrophone()
        conditions.value = on
        val runner = runner(mic)
        assertTrue(mic.isOpen)
        conditions.value = on.copy(enabled = false)
        runCurrent()
        assertFalse("off means no microphone", mic.isOpen)
        assertEquals(WakeWordStatus.Off, runner.status.value)
    }

    @Test
    fun pushToTalkTakesTheMicrophoneAndItComesBackAfterwards() = runTest {
        val mic = FakeOpenMicrophone()
        conditions.value = on
        val runner = runner(mic)
        conditions.value = on.copy(microphoneBusy = true)
        runCurrent()
        assertFalse(mic.isOpen)
        assertEquals(WakeWordStatus.Paused(WakePause.MICROPHONE_BUSY), runner.status.value)
        conditions.value = on
        runCurrent()
        assertTrue(mic.isOpen)
        assertEquals(2, mic.opened)
    }

    @Test
    fun theBudgetThePhoneAndTheHoursPauseItWithTheirOwnReason() = runTest {
        val mic = FakeOpenMicrophone()
        conditions.value = on
        val runner = runner(mic)
        listOf(
            on.copy(budgetAllows = false) to WakePause.RESOURCE_BUDGET,
            on.copy(window = WakeWindow(8, 10), hour = 12) to WakePause.OUTSIDE_HOURS,
            on.copy(microphoneAllowed = false) to WakePause.MICROPHONE_NOT_ALLOWED,
            on.copy(modelInstalled = false) to WakePause.MODEL_MISSING,
        ).forEach { (state, reason) ->
            conditions.value = state
            runCurrent()
            assertEquals(WakeWordStatus.Paused(reason), runner.status.value)
            assertFalse("paused for $reason means no microphone", mic.isOpen)
        }
    }

    @Test
    fun anEngineFailureEndsListeningAsFailedAndNeverCrashes() = runTest {
        val mic = FakeOpenMicrophone(listOf(ShortArray(4)))
        conditions.value = on
        val failing = WakeWordDetector { _, _ -> flow { throw IllegalStateException("engine") } }
        val runner = runner(mic, failing)
        assertEquals(WakeWordStatus.Failed, runner.status.value)
        assertFalse(mic.isOpen)
    }
}
