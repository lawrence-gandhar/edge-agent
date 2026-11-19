package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.presentation.settings.RUN_SPOKEN_LABEL
import com.personal.edgeagent.presentation.settings.SPEAK_REPLIES_LABEL
import com.personal.edgeagent.presentation.settings.SettingsScreen
import com.personal.edgeagent.presentation.settings.VOICE_CARD_TITLE
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The voice choices on the Settings screen: defaults, what each switch reports, and the safe default for running. */
class VoiceSettingsTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(settings: AppSettings, onSpeak: (Boolean) -> Unit = {}, onRun: (Boolean) -> Unit = {}) =
        rule.setContent {
            EdgeAgentTheme {
                SettingsScreen(
                    settings, onBack = {}, onNetworkPolicy = {}, onSpeakReplies = onSpeak, onRunSpoken = onRun,
                )
            }
        }

    private fun scrollTo(text: String) {
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(text))
    }

    @Test
    fun theVoiceCardShowsTheChoicesWithTheSafeDefaults() {
        show(AppSettings())
        scrollTo(VOICE_CARD_TITLE)
        rule.onNodeWithText(VOICE_CARD_TITLE).assertIsDisplayed()
        scrollTo(RUN_SPOKEN_LABEL)
        rule.onNodeWithText(SPEAK_REPLIES_LABEL).assertIsDisplayed()
        rule.onNodeWithText(RUN_SPOKEN_LABEL).assertIsDisplayed()
        scrollTo("Speaking speed: 100%")
        rule.onNodeWithText("Speaking speed: 100%").assertIsDisplayed()
    }

    @Test
    fun turningRepliesOffIsReported() {
        var chosen: Boolean? = null
        show(AppSettings(), onSpeak = { chosen = it })
        scrollTo(SPEAK_REPLIES_LABEL)
        rule.onNodeWithText(SPEAK_REPLIES_LABEL).performClick()
        assertEquals("replies start on, so a tap turns them off", false, chosen)
    }

    @Test
    fun theTapTurnsRunningSpokenRequestsOnWhenItIsOff() {
        var chosen: Boolean? = null
        // The default is on since Phase 14's follow-up; this test is about the tap, so it starts from off.
        show(AppSettings(runSpokenRequests = false), onRun = { chosen = it })
        scrollTo(RUN_SPOKEN_LABEL)
        rule.onNodeWithText(RUN_SPOKEN_LABEL).performClick()
        assertEquals(true, chosen)
    }

    @Test
    fun theSavedSpeedIsShown() {
        show(AppSettings(speechSpeedPercent = 130))
        scrollTo("Speaking speed: 130%")
        rule.onNodeWithText("Speaking speed: 130%").assertIsDisplayed()
    }
}
