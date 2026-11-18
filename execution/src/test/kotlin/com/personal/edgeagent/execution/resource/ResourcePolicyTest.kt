package com.personal.edgeagent.execution.resource

import com.personal.edgeagent.domain.resource.ResourceSnapshot
import com.personal.edgeagent.domain.resource.ThermalLevel
import com.personal.edgeagent.domain.resource.UserLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourcePolicyTest {
    private val limits = UserLimits(maxConcurrentAgents = 4, maxConcurrentInference = 1)

    private fun budget(snapshot: ResourceSnapshot, user: UserLimits = limits) = ResourcePolicy.budgetFor(snapshot, user)

    @Test
    fun aPhoneThatIsFineGetsTheLimitsThePersonSet() {
        val budget = budget(ResourceSnapshot(batteryPercent = 80, charging = false))
        assertEquals(4, budget.maxConcurrentAgents)
        assertEquals(1, budget.maxConcurrentInference)
        assertTrue(budget.allowModelLoad && budget.allowBackgroundWork)
        assertFalse(budget.unloadModel)
        assertNull(budget.reason)
    }

    @Test
    fun noThermalSignalAndLightHeatChangeNothing() {
        listOf(ThermalLevel.NONE, ThermalLevel.LIGHT).forEach {
            assertEquals(4, budget(ResourceSnapshot(thermal = it)).maxConcurrentAgents)
        }
    }

    @Test
    fun aWarmPhoneRunsTwoAgentsAndOneInference() {
        val budget = budget(ResourceSnapshot(thermal = ThermalLevel.MODERATE), UserLimits(4, 2))
        assertEquals(2, budget.maxConcurrentAgents)
        assertEquals(1, budget.maxConcurrentInference)
        assertTrue(budget.allowModelLoad)
        assertNotNull(budget.reason)
    }

    @Test
    fun aVeryHotPhoneRunsOneAgentHoldsInferenceAndGivesTheModelBack() {
        listOf(ThermalLevel.SEVERE, ThermalLevel.CRITICAL).forEach {
            val budget = budget(ResourceSnapshot(thermal = it))
            assertEquals(1, budget.maxConcurrentAgents)
            assertEquals(0, budget.maxConcurrentInference)
            assertFalse(budget.allowModelLoad)
            assertFalse(budget.allowBackgroundWork)
            assertTrue(budget.unloadModel)
        }
    }

    @Test
    fun lowMemoryGivesTheModelBackAndRefusesToLoadItButLeavesTheAgentsAlone() {
        val budget = budget(ResourceSnapshot(lowMemory = true))
        assertTrue(budget.unloadModel)
        assertFalse(budget.allowModelLoad)
        assertEquals(4, budget.maxConcurrentAgents)
        assertEquals(1, budget.maxConcurrentInference)
        assertTrue(budget.allowBackgroundWork)
    }

    @Test
    fun aLowBatteryPutsOffScheduledWorkButOnlyWhenNotCharging() {
        assertFalse(budget(ResourceSnapshot(batteryPercent = 14, charging = false)).allowBackgroundWork)
        assertTrue(budget(ResourceSnapshot(batteryPercent = 14, charging = true)).allowBackgroundWork)
        assertTrue(budget(ResourceSnapshot(batteryPercent = 15, charging = false)).allowBackgroundWork)
        assertTrue("an unknown level is not low", budget(ResourceSnapshot(batteryPercent = null)).allowBackgroundWork)
    }

    @Test
    fun aLowBatteryNeverTouchesWhatAPersonAskedFor() {
        val budget = budget(ResourceSnapshot(batteryPercent = 5, charging = false))
        assertEquals(4, budget.maxConcurrentAgents)
        assertTrue(budget.allowModelLoad)
        assertFalse(budget.unloadModel)
    }

    @Test
    fun batterySaverPutsOffScheduledWorkEvenWhenCharging() {
        val budget = budget(ResourceSnapshot(powerSave = true, charging = true, batteryPercent = 90))
        assertFalse(budget.allowBackgroundWork)
        assertTrue(budget.reason!!.contains("saver"))
    }

    @Test
    fun theWorstConditionWinsWhenSeveralApply() {
        val budget = budget(ResourceSnapshot(thermal = ThermalLevel.MODERATE, lowMemory = true, powerSave = true))
        assertEquals(2, budget.maxConcurrentAgents)
        assertFalse(budget.allowModelLoad)
        assertFalse(budget.allowBackgroundWork)
        assertTrue(budget.unloadModel)
    }

    @Test
    fun thePolicyNeverGoesAboveThePersonsLimitAndNeverBelowOneAgent() {
        assertEquals(1, budget(ResourceSnapshot(thermal = ThermalLevel.MODERATE), UserLimits(1, 1)).maxConcurrentAgents)
        assertEquals(1, budget(ResourceSnapshot(), UserLimits(0, 0)).maxConcurrentAgents)
        assertEquals(1, budget(ResourceSnapshot(), UserLimits(0, 0)).maxConcurrentInference)
    }
}
