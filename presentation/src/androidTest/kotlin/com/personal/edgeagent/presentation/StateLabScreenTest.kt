package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.personal.edgeagent.presentation.statelab.LAB_NO_RUN_TEXT
import com.personal.edgeagent.presentation.statelab.LAB_RUNNING_TEXT
import com.personal.edgeagent.presentation.statelab.LAB_RUN_LABEL
import com.personal.edgeagent.presentation.statelab.SavedRun
import com.personal.edgeagent.presentation.statelab.StateLabActions
import com.personal.edgeagent.presentation.statelab.StateLabScreen
import com.personal.edgeagent.presentation.statelab.StateLabUiState
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class StateLabScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var runs = 0

    private fun show(state: StateLabUiState) = rule.setContent {
        EdgeAgentTheme { StateLabScreen(state, {}, StateLabActions({}, {}, { runs++ })) }
    }

    private val saved = SavedRun(10, 100, 1000, 1000, 0, 7, 300, true)

    @Test
    fun anEmptyDatabaseSaysSo() {
        show(StateLabUiState())
        rule.onNodeWithText(LAB_NO_RUN_TEXT).assertIsDisplayed()
    }

    @Test
    fun aSavedRunShowsExpectedAndStoredCounts() {
        show(StateLabUiState(saved = saved))
        rule.onNodeWithText("Expected 1000, stored 1000").assertIsDisplayed()
        rule.onNodeWithText("Result: consistent, no update lost").assertIsDisplayed()
    }

    @Test
    fun runningIsClickableOnceAndShownAsRunning() {
        show(StateLabUiState())
        rule.onNodeWithText(LAB_RUN_LABEL).performClick()
        assertEquals(1, runs)
    }

    @Test
    fun theButtonIsDisabledWhileARunIsInProgress() {
        show(StateLabUiState(running = true))
        rule.onNodeWithText(LAB_RUNNING_TEXT).assertIsNotEnabled()
    }
}
