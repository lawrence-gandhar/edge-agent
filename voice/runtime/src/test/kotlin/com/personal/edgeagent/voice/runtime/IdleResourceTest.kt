package com.personal.edgeagent.voice.runtime

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleResourceTest {
    private var loads = 0
    private val closed = mutableListOf<Int>()

    private fun TestScopeResource(scope: kotlinx.coroutines.CoroutineScope, idle: Long = 1_000) =
        IdleResource<Int>({ ++loads }, { closed += it }, idle, scope)

    @Test
    fun itLoadsOnFirstUseAndSharesTheSameInstance() = runTest {
        val resource = TestScopeResource(backgroundScope)
        assertFalse(resource.isLoaded)
        assertEquals(1, resource.use { it })
        assertEquals(1, resource.use { it })
        assertEquals(1, loads)
        assertTrue(resource.isLoaded)
    }

    @Test
    fun itIsGivenBackAfterTheIdleTimeAndLoadedAgainOnNextUse() = runTest {
        val resource = TestScopeResource(backgroundScope)
        resource.use { }
        advanceTimeBy(999)
        runCurrent()
        assertTrue("still loaded just before the idle time", resource.isLoaded)
        advanceTimeBy(2)
        runCurrent()
        assertFalse(resource.isLoaded)
        assertEquals(listOf(1), closed)
        assertEquals(2, resource.use { it })
    }

    @Test
    fun useAgainBeforeTheIdleTimeRestartsTheClock() = runTest {
        val resource = TestScopeResource(backgroundScope)
        resource.use { }
        advanceTimeBy(800)
        resource.use { }
        advanceTimeBy(800)
        runCurrent()
        assertTrue("the clock restarted at the second use", resource.isLoaded)
        advanceTimeBy(300)
        runCurrent()
        assertFalse(resource.isLoaded)
    }

    @Test
    fun unloadWhileIdleClosesAtOnce() = runTest {
        val resource = TestScopeResource(backgroundScope)
        resource.use { }
        resource.unload()
        assertFalse(resource.isLoaded)
        assertEquals(listOf(1), closed)
    }

    @Test
    fun unloadWhileInUseWaitsForTheLastUserAndNeverCutsItOff() = runTest {
        val resource = TestScopeResource(backgroundScope)
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val user = backgroundScope.launch { resource.use { started.complete(Unit); release.await() } }
        started.await()
        resource.unload()
        assertTrue("still loaded while in use", resource.isLoaded)
        assertTrue(closed.isEmpty())
        release.complete(Unit)
        user.join()
        assertFalse(resource.isLoaded)
        assertEquals(listOf(1), closed)
    }

    @Test
    fun aFailingUseStillReleasesIt() = runTest {
        val resource = TestScopeResource(backgroundScope)
        runCatching { resource.use { error("boom") } }
        resource.unload()
        assertEquals(listOf(1), closed)
    }

    @Test
    fun aFailedLoadLeavesNothingLoadedAndCanBeRetried() = runTest {
        var attempts = 0
        val load: suspend () -> Int = { if (++attempts == 1) error("no model") else attempts }
        val resource = IdleResource(load, { }, 1_000, backgroundScope)
        assertTrue(runCatching { resource.use { it } }.isFailure)
        assertFalse(resource.isLoaded)
        assertEquals(2, resource.use { it })
    }
}
