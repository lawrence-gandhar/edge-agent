package com.personal.edgeagent.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePolicyTest {
    private val ready = WakeConditions(
        enabled = true, consented = true, microphoneAllowed = true, modelInstalled = true, budgetAllows = true,
        hour = 12, window = WakeWindow.ALL_DAY, microphoneBusy = false,
    )

    @Test
    fun everythingInOrderListens() {
        assertEquals(WakeDecision.Run, WakePolicy.decide(ready))
    }

    @Test
    fun offOrUnconsentedIsOffWhateverElseIsTrue() {
        assertEquals(WakeDecision.Off, WakePolicy.decide(ready.copy(enabled = false)))
        assertEquals(WakeDecision.Off, WakePolicy.decide(ready.copy(consented = false)))
    }

    @Test
    fun eachMissingConditionPausesWithItsOwnReason() {
        mapOf(
            ready.copy(microphoneAllowed = false) to WakePause.MICROPHONE_NOT_ALLOWED,
            ready.copy(modelInstalled = false) to WakePause.MODEL_MISSING,
            ready.copy(budgetAllows = false) to WakePause.RESOURCE_BUDGET,
            ready.copy(window = WakeWindow(9, 17), hour = 20) to WakePause.OUTSIDE_HOURS,
            ready.copy(microphoneBusy = true) to WakePause.MICROPHONE_BUSY,
        ).forEach { (conditions, reason) -> assertEquals(WakeDecision.Pause(reason), WakePolicy.decide(conditions)) }
    }

    @Test
    fun theHoursWindowIncludesItsStartAndNotItsEndAndWrapsPastMidnight() {
        val day = WakeWindow(9, 17)
        assertTrue(day.contains(9))
        assertTrue(day.contains(16))
        assertFalse(day.contains(17))
        val night = WakeWindow(22, 6)
        assertTrue(night.contains(23))
        assertTrue(night.contains(3))
        assertFalse(night.contains(12))
        assertTrue("equal hours mean all day", WakeWindow(5, 5).contains(0))
    }
}
