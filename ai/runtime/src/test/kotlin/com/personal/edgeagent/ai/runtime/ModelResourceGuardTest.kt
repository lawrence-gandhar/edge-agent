package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.testing.FakeLlmProvider
import com.personal.edgeagent.core.testing.FakeModelStore
import com.personal.edgeagent.core.testing.FakeResourceBudgets
import com.personal.edgeagent.core.testing.fakeModel
import com.personal.edgeagent.domain.resource.ResourceBudget
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val HOT = ResourceBudget(
    maxConcurrentAgents = 1,
    maxConcurrentInference = 0,
    allowModelLoad = false,
    unloadModel = true,
    reason = "too hot",
)

@OptIn(ExperimentalCoroutinesApi::class)
class ModelResourceGuardTest {
    private class Parts(
        val budgets: FakeResourceBudgets,
        val provider: FakeLlmProvider,
        val scheduler: InferenceScheduler,
        val manager: ModelManager,
    )

    private fun TestScope.parts(): Parts {
        val budgets = FakeResourceBudgets()
        val provider = FakeLlmProvider()
        val scheduler = InferenceScheduler()
        val manager = ModelManager(
            listOf(provider), FakeModelStore(listOf(fakeModel("a"))), scheduler, backgroundScope, 60_000L,
            ModelResourceGuard.refusalFrom(budgets),
        )
        ModelResourceGuard(budgets, manager, scheduler, backgroundScope)
        return Parts(budgets, provider, scheduler, manager)
    }

    @Test
    fun aHotPhoneGivesTheModelBackAndRefusesToLoadItAgain() = runTest {
        val parts = parts()
        assertTrue(parts.manager.load("a") is AppResult.Success)
        runCurrent()

        parts.budgets.set(HOT)
        runCurrent()

        assertNull("the model was unloaded", parts.manager.loaded.value)
        val again = parts.manager.load("a")
        assertTrue("and is not loaded again while hot", again is AppResult.Failure)
        assertEquals(listOf("load a", "unload"), parts.provider.events)
    }

    @Test
    fun modelCanBeLoadedAgainOnceThePhoneHasCooledDown() = runTest {
        val parts = parts()
        parts.budgets.set(HOT)
        runCurrent()
        parts.budgets.set(FakeResourceBudgets.FULL)
        runCurrent()
        assertTrue(parts.manager.load("a") is AppResult.Success)
    }

    @Test
    fun newInferenceIsHeldWhileHotAndGoesWhenItCoolsDown() = runTest {
        val parts = parts()
        parts.budgets.set(HOT)
        runCurrent()
        var ran = false
        launch { parts.scheduler.run(InferencePriority.INTERACTIVE) { ran = true } }
        runCurrent()
        assertTrue("held, not failed", !ran)

        parts.budgets.set(FakeResourceBudgets.FULL)
        runCurrent()
        assertTrue(ran)
    }

    @Test
    fun aReplyBeingMadeIsNotCutOffByTheUnload() = runTest {
        val parts = parts()
        parts.manager.load("a")
        val finish = CompletableDeferred<Unit>()
        var completed = false
        launch { parts.scheduler.run(InferencePriority.INTERACTIVE) { finish.await(); completed = true } }
        runCurrent()

        parts.budgets.set(HOT)
        runCurrent()
        assertTrue("still loaded while the reply is being made", parts.manager.loaded.value != null)

        finish.complete(Unit)
        runCurrent()
        assertTrue(completed)
        assertNull(parts.manager.loaded.value)
    }

    @Test
    fun theRefusalSaysWhy() = runTest {
        val parts = parts()
        parts.budgets.set(HOT)
        val result = parts.manager.load("a") as AppResult.Failure
        assertTrue(result.error.message.contains("too hot"))
    }
}
