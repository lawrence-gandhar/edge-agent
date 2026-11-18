package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogStatus
import com.personal.edgeagent.presentation.logs.LOGS_AGENT_LABEL
import com.personal.edgeagent.presentation.logs.LOGS_CLEAR_LABEL
import com.personal.edgeagent.presentation.logs.LOGS_EMPTY_TITLE
import com.personal.edgeagent.presentation.logs.LOGS_TITLE
import com.personal.edgeagent.presentation.logs.LogFilter
import com.personal.edgeagent.presentation.logs.LogWindow
import com.personal.edgeagent.presentation.logs.LogsActions
import com.personal.edgeagent.presentation.logs.LogsScreen
import com.personal.edgeagent.presentation.logs.LogsUiState
import com.personal.edgeagent.presentation.privacy.PRIVACY_ENCRYPTION_TITLE
import com.personal.edgeagent.presentation.privacy.PRIVACY_LOADING
import com.personal.edgeagent.presentation.privacy.PRIVACY_TITLE
import com.personal.edgeagent.presentation.privacy.PrivacyReport
import com.personal.edgeagent.presentation.privacy.PrivacyScreen
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class LogsPrivacyScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private val entry = LogEntry(
        Instant.parse("2026-11-15T12:00:00Z"), LogStatus.SUCCEEDED, "inference litert-lm: Text",
        agentId = "writer", modelName = "litert-lm", tokenUsage = 15, durationMillis = 40,
    )

    private fun actions(onAgent: (String) -> Unit = {}, onClear: () -> Unit = {}, onStatus: (LogStatus?) -> Unit = {}) =
        LogsActions(onStatus, onAgent, {}, {}, { _: LogWindow -> }, onClear)

    @Test
    fun logsShowEachEntryWithModelAndTokens() {
        rule.setContent { EdgeAgentTheme { LogsScreen(LogsUiState(listOf(entry), 1), {}, actions()) } }
        rule.onNodeWithText(LOGS_TITLE).assertIsDisplayed()
        rule.onNodeWithText("Succeeded: inference litert-lm: Text").assertIsDisplayed()
        rule.onNodeWithText("1 entries").assertIsDisplayed()
    }

    @Test
    fun anEmptyListSaysSoAndFiltersReportTyping() {
        var typed: String? = null
        rule.setContent {
            EdgeAgentTheme { LogsScreen(LogsUiState(emptyList(), 0), {}, actions(onAgent = { typed = it })) }
        }
        rule.onNodeWithText(LOGS_EMPTY_TITLE).assertIsDisplayed()
        rule.onNodeWithText(LOGS_AGENT_LABEL).performTextInput("mail")
        assertEquals("mail", typed)
    }

    @Test
    fun anActiveFilterOffersClearingAndShowsTheCount() {
        var cleared = false
        var status: LogStatus? = LogStatus.INFO
        val state = LogsUiState(listOf(entry), 9, LogFilter(agent = "writer"))
        rule.setContent {
            EdgeAgentTheme { LogsScreen(state, {}, actions(onClear = { cleared = true }, onStatus = { status = it })) }
        }
        rule.onNodeWithText("Showing 1 of 9 entries").assertIsDisplayed()
        rule.onNodeWithText("failed").performClick()
        assertEquals(LogStatus.FAILED, status)
        rule.onNodeWithText(LOGS_CLEAR_LABEL).performClick()
        assertEquals(true, cleared)
    }

    @Test
    fun privacyShowsTheVerdictAndEverySection() {
        val report = PrivacyReport(
            "Local only: this app cannot use the network", listOf("Network permission: not requested"),
            listOf("Database: 2.0 KB"), listOf("Conversation: kept 7 days"), listOf("Key protection: hardware-backed"),
            listOf("POST_NOTIFICATIONS"),
        )
        rule.setContent { EdgeAgentTheme { PrivacyScreen(report, onBack = {}) } }
        rule.onNodeWithText(PRIVACY_TITLE).assertIsDisplayed()
        rule.onNodeWithText("Local only: this app cannot use the network").assertIsDisplayed()
        rule.onNodeWithText("Network permission: not requested").assertIsDisplayed()
        rule.onNodeWithText("Database: 2.0 KB").assertIsDisplayed()
        rule.onNodeWithText(PRIVACY_ENCRYPTION_TITLE).assertIsDisplayed()
    }

    @Test
    fun privacySaysItIsReadingBeforeTheFactsArrive() {
        rule.setContent { EdgeAgentTheme { PrivacyScreen(null, onBack = {}) } }
        rule.onNodeWithText(PRIVACY_LOADING).assertIsDisplayed()
    }
}
