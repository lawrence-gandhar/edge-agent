package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.WakeConditions
import com.personal.edgeagent.domain.voice.WakeWindow
import com.personal.edgeagent.domain.voice.WakeWordDetector
import com.personal.edgeagent.domain.voice.WakeWordStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

private const val FLIPS = 2_000
private const val SETTLE_MILLIS = 5_000L

/**
 * The wake word and push to talk share one microphone while the conditions change as fast as they can, on real threads:
 * the budget flaps, the hours flap, and a "session" takes the microphone and gives it back. However they interleave,
 * never two microphones are open at once, nothing is left open at the end, and the runner finishes in a state that
 * matches the final conditions. This is the part of the voice/LLM/workflow stress that is about the microphone: the
 * model scheduling itself is covered by the resource tests of Phase 9.
 */
class WakeWordStressTest {
    private val open = AtomicInteger()
    private val highest = AtomicInteger()

    /** A microphone that, like the real source, serves one listener at a time and counts how many are open. */
    private val microphone = object : AudioSource {
        private val turn = Mutex()
        override val format = PcmFormat.SPEECH_16K
        override fun frames(): Flow<ShortArray> = flow {
            turn.withLock {
                highest.accumulateAndGet(open.incrementAndGet()) { a, b -> maxOf(a, b) }
                try {
                    awaitCancellation()
                } finally {
                    open.decrementAndGet()
                }
            }
        }
    }

    private val quiet = WakeWordDetector { audio, _ -> flow { audio.collect { } } }

    private fun ready() = WakeConditions(
        enabled = true, consented = true, microphoneAllowed = true, modelInstalled = true, budgetAllows = true,
        hour = 12, window = WakeWindow.ALL_DAY, microphoneBusy = false,
    )

    @Test
    fun flappingConditionsNeverOpenTwoMicrophonesAndEndInTheRightState() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val conditions = MutableStateFlow(ready())
        val runner = WakeWordRunner(microphone, quiet, conditions, { }, scope)
        val session = scope.launch {
            // A push-to-talk session: says the microphone is busy, opens it (waiting its turn), then lets go.
            repeat(FLIPS) { round ->
                conditions.value = conditions.value.copy(microphoneBusy = true)
                val listening = launch { microphone.frames().first { false } }
                if (round % 2 == 0) kotlinx.coroutines.yield()
                listening.cancel()
                listening.join()
                conditions.value = conditions.value.copy(microphoneBusy = false)
            }
        }
        val flapper = scope.launch {
            repeat(FLIPS) { round ->
                conditions.value = conditions.value.copy(budgetAllows = round % 3 != 0, hour = round % 24)
            }
        }
        session.join()
        flapper.join()
        conditions.value = ready()
        withTimeout(SETTLE_MILLIS) { runner.status.first { it == WakeWordStatus.Listening } }
        assertEquals("never two microphones at once", 1, highest.get())
        conditions.value = ready().copy(enabled = false)
        withTimeout(SETTLE_MILLIS) { runner.status.first { it == WakeWordStatus.Off } }
        withTimeout(SETTLE_MILLIS) { while (open.get() != 0) kotlinx.coroutines.yield() }
        assertTrue("nothing is left open", open.get() == 0)
        scope.cancel()
    }
}
