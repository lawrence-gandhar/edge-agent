package com.personal.edgeagent.background

import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.NodeView
import com.personal.edgeagent.domain.agent.PlanRunView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressTextTest {
    private fun node(id: String, status: NodeStatus) =
        NodeView("t-$id", null, id, "agent-$id", 0, emptySet(), status)

    @Test
    fun theNotificationNamesTheStepThatIsRunningAndCountsTheOnesThatEnded() {
        val view = PlanRunView(
            "p", false, null,
            listOf(node("a", NodeStatus.SUCCEEDED), node("b", NodeStatus.RUNNING), node("c", NodeStatus.PENDING)),
        )
        val progress = ProgressText.of(1, view)
        assertEquals("1 task running - b (agent-b)", progress.text)
        assertEquals(1, progress.done)
        assertEquals(3, progress.total)
    }

    @Test
    fun severalPlansAreCountedAndAFinishedPlanIsNotShown() {
        val finished = PlanRunView("p", true, null, listOf(node("a", NodeStatus.SUCCEEDED)))
        val progress = ProgressText.of(2, finished)
        assertEquals("2 tasks running", progress.text)
        assertNull(progress.step)
        assertEquals(0, progress.total)
    }

    @Test
    fun withNoPlanViewTheNotificationHasNoStepAndNoProgressBar() {
        val progress = ProgressText.of(1, null)
        assertEquals("1 task running", progress.text)
        assertEquals(0, progress.total)
    }
}
