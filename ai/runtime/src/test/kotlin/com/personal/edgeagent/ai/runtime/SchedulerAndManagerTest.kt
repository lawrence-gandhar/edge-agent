package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.testing.FakeLlmProvider
import com.personal.edgeagent.core.testing.FakeModelStore
import com.personal.edgeagent.core.testing.fakeModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class SchedulerAndManagerTest {
    @Test
    fun onlyAsManyRequestsRunAtOnceAsThereArePermits() = runTest {
        val scheduler = InferenceScheduler(permits = 1)
        val running = AtomicInteger()
        val peak = AtomicInteger()
        (1..5).map {
            async {
                scheduler.run(InferencePriority.INTERACTIVE) {
                    peak.set(maxOf(peak.get(), running.incrementAndGet()))
                    delay(10)
                    running.decrementAndGet()
                }
            }
        }.awaitAll()
        assertEquals(1, peak.get())
    }

    @Test
    fun interactiveRequestsOvertakeWaitingBackgroundOnes() = runTest {
        val scheduler = InferenceScheduler()
        val order = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val first = launch { scheduler.run(InferencePriority.BACKGROUND) { gate.await() } }
        runCurrent()
        val background = launch { scheduler.run(InferencePriority.BACKGROUND) { order += "background" } }
        runCurrent()
        val interactive = launch { scheduler.run(InferencePriority.INTERACTIVE) { order += "interactive" } }
        runCurrent()
        gate.complete(Unit)
        listOf(first, background, interactive).forEach { it.join() }
        assertEquals(listOf("interactive", "background"), order)
    }

    @Test
    fun aCancelledWaiterLeavesTheQueueAndNobodyLosesTheirTurn() = runTest {
        val scheduler = InferenceScheduler()
        val gate = CompletableDeferred<Unit>()
        val holder = launch { scheduler.run(InferencePriority.INTERACTIVE) { gate.await() } }
        runCurrent()
        val doomed = launch { scheduler.run(InferencePriority.INTERACTIVE) { error("must not run") } }
        runCurrent()
        doomed.cancelAndJoin()
        val after = async { scheduler.run(InferencePriority.INTERACTIVE) { "ran" } }
        runCurrent()
        gate.complete(Unit)
        holder.join()
        assertEquals("ran", after.await())
    }

    @Test
    fun aFailingRequestStillReleasesItsPermit() = runTest {
        val scheduler = InferenceScheduler()
        runCatching { scheduler.run(InferencePriority.INTERACTIVE) { error("boom") } }
        assertEquals("next", scheduler.run(InferencePriority.INTERACTIVE) { "next" })
    }

    private fun TestScope.manager(provider: FakeLlmProvider, idle: Long = 1_000L): ModelManager {
        val store = FakeModelStore(listOf(fakeModel("a"), fakeModel("b")))
        return ModelManager(listOf(provider), store, InferenceScheduler(), backgroundScope, idle)
    }

    @Test
    fun loadingASecondModelUnloadsTheFirstFirst() = runTest {
        val provider = FakeLlmProvider()
        val manager = manager(provider)
        manager.load("a")
        manager.load("b")
        assertEquals(listOf("load a", "unload", "load b"), provider.events)
        assertEquals("b", manager.loaded.value?.modelId)
    }

    @Test
    fun aFailedLoadLeavesNothingLoaded() = runTest {
        val provider = FakeLlmProvider().apply { loadFails = true }
        val manager = manager(provider)
        assertTrue(manager.load("a") is AppResult.Failure)
        assertNull(manager.loaded.value)
    }

    @Test
    fun anUnknownModelIsRefused() = runTest {
        assertTrue(manager(FakeLlmProvider()).load("nope") is AppResult.Failure)
    }

    @Test
    fun anIdleModelIsUnloadedAndUseRestartsTheCountdown() = runTest {
        val provider = FakeLlmProvider()
        val manager = manager(provider, idle = 1_000)
        manager.load("a")
        advanceTimeBy(900)
        manager.markUsed()
        advanceTimeBy(900)
        assertEquals("a", manager.loaded.value?.modelId)
        advanceTimeBy(200)
        runCurrent()
        assertNull(manager.loaded.value)
        assertEquals("unload", provider.events.last())
    }

    @Test
    fun unloadWaitsForARunningReply() = runTest {
        val provider = FakeLlmProvider(answerDelayMillis = 500)
        val scheduler = InferenceScheduler()
        val manager = ModelManager(listOf(provider), FakeModelStore(listOf(fakeModel("a"))), scheduler, backgroundScope)
        manager.load("a")
        val turns = listOf(ChatTurn(ChatRole.USER, "hi"))
        val request = InferenceRequest("r", "a", InferencePriority.INTERACTIVE, "", turns)
        val reply = async { scheduler.run(InferencePriority.INTERACTIVE) { provider.generate(request) } }
        runCurrent()
        val unload = launch { manager.unload() }
        advanceTimeBy(100)
        assertEquals(listOf("load a"), provider.events)
        advanceUntilIdle()
        reply.await()
        unload.join()
        assertEquals(listOf("load a", "unload"), provider.events)
    }
}
