package com.personal.edgeagent.domain

import com.personal.edgeagent.domain.tools.GlobalAction
import com.personal.edgeagent.domain.tools.UiBounds
import com.personal.edgeagent.domain.tools.UiNode
import com.personal.edgeagent.domain.tools.VolumeStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GlobalActionTest {
    @Test
    fun parsesCaseAndSeparatorVariants() {
        assertEquals(GlobalAction.BACK, GlobalAction.parse("back"))
        assertEquals(GlobalAction.SCROLL_FORWARD, GlobalAction.parse(" Scroll Forward "))
        assertEquals(GlobalAction.SCROLL_BACKWARD, GlobalAction.parse("SCROLL_BACKWARD"))
        assertNull(GlobalAction.parse("explode"))
    }

    @Test
    fun volumeStreamParsesAllFiveNamesCaseInsensitively() {
        listOf("music", "RING", "Alarm", "notification", " system ").forEach {
            assertNotNull(VolumeStream.parse(it))
        }
        assertNull(VolumeStream.parse("voice"))
    }

    @Test
    fun nodeShortIdAndLabel() {
        val node = UiNode(
            0, listOf(0), null, "com.app:id/search", "Find", "Search box", UiBounds(0, 0, 1, 1),
            clickable = true, editable = false, focused = false, enabled = true, scrollable = false,
        )
        assertEquals("search", node.shortId)
        assertEquals("Find Search box search", node.label)
    }
}
