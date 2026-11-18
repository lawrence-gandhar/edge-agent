package com.personal.edgeagent.tools

import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.voice.AndroidAudioSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val WAIT_MILLIS = 10_000L
private const val QUIET_MILLIS = 1_500L

/**
 * The wake word and push to talk share one microphone source. Two listeners never hold a recorder at the same time:
 * the second waits for the first to let go (older Android refuses a second recorder), and gets its frames as soon as
 * the first is cancelled. This is the hand-over between the wake word and a session.
 */
class MicrophoneSharingDeviceTest {
    private val context = targetContext()
    private val source = AndroidAudioSource(DefaultDispatcherProvider)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before
    fun microphoneIsAllowed() {
        DeviceShell.run("pm grant ${context.packageName} android.permission.RECORD_AUDIO")
    }

    @After
    fun cleanUp() {
        scope.cancel()
    }

    @Test
    fun aSecondListenerWaitsForTheFirstAndTakesOverWhenItIsCancelled() = runBlocking {
        val first = Channel<ShortArray>(Channel.CONFLATED)
        val second = Channel<ShortArray>(Channel.CONFLATED)
        val firstJob = scope.launch { source.frames().collect { first.trySend(it) } }
        withTimeout(WAIT_MILLIS) { first.receive() }
        val secondJob = scope.launch { source.frames().collect { second.trySend(it) } }
        assertNull("the second listener gets nothing while the first holds the microphone",
            withTimeoutOrNull(QUIET_MILLIS) { second.receive() })
        firstJob.cancel()
        firstJob.join()
        val frame = withTimeout(WAIT_MILLIS) { second.receive() }
        assertEquals("a 100 ms frame of 16 kHz audio", 1_600, frame.size)
        secondJob.cancel()
        secondJob.join()
        assertTrue(firstJob.isCancelled && secondJob.isCancelled)
    }
}
