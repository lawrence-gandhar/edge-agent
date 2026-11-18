@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.personal.edgeagent.core.common

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PriorityGateTest {
    @Test
    fun atMostThePermittedNumberRunAtOnce() = runTest {
        val gate = PriorityGate(2)
        val release = CompletableDeferred<Unit>()
        var running = 0
        var peak = 0
        repeat(5) {
            launch {
                gate.run {
                    running++
                    peak = maxOf(peak, running)
                    release.await()
                    running--
                }
            }
        }
        advanceUntilIdle()
        assertEquals(2, peak)
        assertEquals(3, gate.waiting)
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(0, gate.holders)
    }

    @Test
    fun theLowestPriorityNumberGoesFirstAndEqualOnesInOrder() = runTest {
        val gate = PriorityGate(1)
        val release = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()
        launch { gate.run { release.await() } }
        advanceUntilIdle()
        launch { gate.run(priority = 2) { order += "background" } }
        launch { gate.run(priority = 0) { order += "first" } }
        launch { gate.run(priority = 0) { order += "second" } }
        advanceUntilIdle()
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("first", "second", "background"), order)
    }

    @Test
    fun makingTheGateSmallerNeverStopsWorkThatHoldsAPermit() = runTest {
        val gate = PriorityGate(3)
        val release = CompletableDeferred<Unit>()
        var finished = 0
        repeat(3) { launch { gate.run { release.await(); finished++ } } }
        advanceUntilIdle()
        gate.resize(1)
        advanceUntilIdle()
        assertEquals("the three running ones were left alone", 3, gate.holders)

        var late = false
        launch { gate.run { late = true } }
        advanceUntilIdle()
        assertTrue("new work waits while three hold permits and one is allowed", !late)

        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(3, finished)
        assertTrue("and goes once the permits are back", late)
    }

    @Test
    fun makingTheGateLargerLetsWaitingWorkIn() = runTest {
        val gate = PriorityGate(1)
        val release = CompletableDeferred<Unit>()
        var started = 0
        repeat(3) { launch { gate.run { started++; release.await() } } }
        advanceUntilIdle()
        assertEquals(1, started)
        gate.resize(3)
        advanceUntilIdle()
        assertEquals(3, started)
        release.complete(Unit)
    }

    @Test
    fun aGateOfZeroHoldsEverythingUntilItIsOpened() = runTest {
        val gate = PriorityGate(0)
        var ran = false
        launch { gate.run { ran = true } }
        advanceUntilIdle()
        assertTrue(!ran)
        gate.resize(1)
        advanceUntilIdle()
        assertTrue(ran)
    }

    @Test
    fun aRequestThatBypassesTheLimitGoesWhenNothingElseHoldsAPermit() = runTest {
        val gate = PriorityGate(0)
        var unloaded = false
        launch { gate.run(bypassLimit = true) { unloaded = true } }
        advanceUntilIdle()
        assertTrue("a closed gate still lets an unload through", unloaded)
    }

    @Test
    fun aRequestThatBypassesTheLimitStillWaitsForRunningWork() = runTest {
        val gate = PriorityGate(1)
        val release = CompletableDeferred<Unit>()
        launch { gate.run { release.await() } }
        advanceUntilIdle()
        gate.resize(0)
        var unloaded = false
        launch { gate.run(bypassLimit = true) { unloaded = true } }
        advanceUntilIdle()
        assertTrue("not while a reply is being made", !unloaded)
        release.complete(Unit)
        advanceUntilIdle()
        assertTrue(unloaded)
    }

    @Test
    fun aWaitingRequestThatIsCancelledLeavesTheQueueAndLosesNoPermit() = runTest {
        val gate = PriorityGate(1)
        val release = CompletableDeferred<Unit>()
        launch { gate.run { release.await() } }
        advanceUntilIdle()
        val waiter = launch { gate.run { error("must not run") } }
        advanceUntilIdle()
        assertEquals(1, gate.waiting)
        waiter.cancel()
        advanceUntilIdle()
        assertEquals(0, gate.waiting)
        release.complete(Unit)
        advanceUntilIdle()
        var ran = false
        launch { gate.run { ran = true } }
        advanceUntilIdle()
        assertTrue(ran)
        assertEquals(0, gate.holders)
    }

    @Test
    fun aNegativeSizeIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { PriorityGate(-1) }
        assertThrows(IllegalArgumentException::class.java) { PriorityGate(1).resize(-1) }
    }
}
