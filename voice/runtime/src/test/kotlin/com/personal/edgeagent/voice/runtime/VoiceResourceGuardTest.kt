package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.testing.FakeResourceBudgets
import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.voice.VoiceError
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceResourceGuardTest {
    private val budgets = FakeResourceBudgets()
    private val gate = PriorityGate(1)
    private var unloads = 0

    @Test
    fun aFullBudgetAllowsListeningAndKeepsOneSession() = runTest {
        val guard = VoiceResourceGuard(budgets, gate, { unloads++ }, backgroundScope)
        runCurrent()
        assertNull(guard.refusal())
        assertEquals(1, gate.size)
        assertEquals(0, unloads)
    }

    @Test
    fun aHotOrShortOfMemoryPhoneRefusesAndGivesTheModelBack() = runTest {
        val guard = VoiceResourceGuard(budgets, gate, { unloads++ }, backgroundScope)
        runCurrent()
        budgets.set(ResourceBudget(1, 0, allowModelLoad = false, unloadModel = true))
        runCurrent()
        assertEquals(VoiceError.RESOURCE_LIMIT, guard.refusal())
        assertEquals(0, gate.size)
        assertEquals(1, unloads)
    }

    @Test
    fun recoveryReopensTheGateAndAllowsListeningAgain() = runTest {
        val guard = VoiceResourceGuard(budgets, gate, { unloads++ }, backgroundScope)
        budgets.set(ResourceBudget(1, 0, allowModelLoad = false))
        runCurrent()
        budgets.set(FakeResourceBudgets.FULL)
        runCurrent()
        assertNull(guard.refusal())
        assertEquals(1, gate.size)
        assertEquals("no unload was asked for", 0, unloads)
    }
}
