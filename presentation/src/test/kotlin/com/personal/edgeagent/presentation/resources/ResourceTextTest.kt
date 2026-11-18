package com.personal.edgeagent.presentation.resources

import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceSnapshot
import com.personal.edgeagent.domain.resource.ResourceStatus
import com.personal.edgeagent.domain.resource.ThermalLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceTextTest {
    private val normal = ResourceStatus(
        ResourceSnapshot(batteryPercent = 80, charging = true, availableMemoryMegabytes = 3_072),
        ResourceBudget(4, 1),
    )

    @Test
    fun aPhoneThatIsFineIsDescribedPlainly() {
        val text = ResourceText.of(normal)
        assertTrue("Heat: normal" in text.lines)
        assertTrue("Battery: 80% (charging)" in text.lines)
        assertTrue("Battery saver: off" in text.lines)
        assertTrue("Memory: 3 GB free" in text.lines)
        assertTrue("Allowed at once: 4 agents, 1 model request" in text.lines)
        assertTrue("Scheduled work: runs" in text.lines)
        assertTrue("Model: may be loaded" in text.lines)
        assertNull(text.reason)
    }

    @Test
    fun aHotPhoneShowsWhatIsHeldAndWhy() {
        val hot = ResourceStatus(
            ResourceSnapshot(thermal = ThermalLevel.SEVERE, lowMemory = true, batteryPercent = 9),
            ResourceBudget(
                1, 0, allowModelLoad = false, allowBackgroundWork = false, unloadModel = true, reason = "too hot",
            ),
        )
        val text = ResourceText.of(hot)
        assertTrue("Heat: hot" in text.lines)
        assertTrue("Battery: 9%" in text.lines)
        assertTrue("Memory: low" in text.lines)
        assertTrue("Allowed at once: 1 agents, 0 model requests" in text.lines)
        assertTrue("Scheduled work: waits" in text.lines)
        assertTrue("Model: not loaded for now" in text.lines)
        assertEquals("too hot", text.reason)
    }

    @Test
    fun unknownReadingsAreSaidToBeUnknownNotInvented() {
        val text = ResourceText.of(ResourceStatus(ResourceSnapshot(), ResourceBudget(2, 1)))
        assertTrue("Battery: unknown" in text.lines)
        assertTrue("Memory: fine" in text.lines)
    }

    @Test
    fun smallMemoryIsShownInMegabytes() {
        val small = ResourceStatus(ResourceSnapshot(availableMemoryMegabytes = 700), ResourceBudget(2, 1))
        val text = ResourceText.of(small)
        assertTrue("Memory: 700 MB free" in text.lines)
    }
}
