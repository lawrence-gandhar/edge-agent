package com.personal.edgeagent

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.personal.edgeagent.presentation.components.BACK_LABEL
import com.personal.edgeagent.presentation.dashboard.DASHBOARD_TITLE
import com.personal.edgeagent.presentation.dashboard.LOCAL_ONLY_LABEL
import com.personal.edgeagent.presentation.navigation.Destination
import org.junit.Rule
import org.junit.Test

private const val PROBE_TIMEOUT_MILLIS = 10_000L

/** End-to-end through the real MainActivity and Hilt graph (no test doubles). */
class NavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchShowsTheDashboardInLocalOnlyMode() {
        rule.onNodeWithText(DASHBOARD_TITLE).assertIsDisplayed()
        rule.onNodeWithText(LOCAL_ONLY_LABEL).assertIsDisplayed()
    }

    @Test
    fun everyDestinationIsReachableAndBackReturnsToTheDashboard() {
        Destination.reachableFromDashboard.forEach { destination ->
            try {
                openAndReturn(destination)
            } catch (failure: AssertionError) {
                throw AssertionError("${destination.title}: ${failure.message}", failure)
            }
        }
    }

    private fun openAndReturn(destination: Destination) {
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(destination.title))
        rule.onNodeWithText(destination.title).performClick()
        rule.onNodeWithText(BACK_LABEL).assertIsDisplayed()
        rule.onNodeWithText(destination.title).assertIsDisplayed()
        rule.onNodeWithText(BACK_LABEL).performClick()
        // The list keeps its scroll position, so use the always-visible app bar title as the signal.
        rule.onNodeWithText(DASHBOARD_TITLE).assertIsDisplayed()
    }

    @Test
    fun resumeRunsTheRealCapabilityProbes() {
        // The capability card is the last lazy item. Every row starts as "Not probed yet" and they all
        // disappear once the real probes have run.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Capabilities"))
        rule.waitUntil(PROBE_TIMEOUT_MILLIS) {
            rule.onAllNodes(hasText("Not probed yet")).fetchSemanticsNodes().isEmpty()
        }
        rule.onNodeWithText("Thermal status needs Android 10 or newer").assertDoesNotExistOnApi29Plus()
    }
}

/** Thermal probe reports unavailable only below API 29; this keeps the check honest on the API 26 AVD. */
private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistOnApi29Plus() {
    if (android.os.Build.VERSION.SDK_INT >= 29) assertDoesNotExist() else assertExists()
}
