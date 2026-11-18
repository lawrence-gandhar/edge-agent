package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.voice.WakePause
import com.personal.edgeagent.domain.voice.WakeWordStatus
import com.personal.edgeagent.presentation.settings.SettingsScreen
import com.personal.edgeagent.presentation.settings.WAKE_AGREE_LABEL
import com.personal.edgeagent.presentation.settings.WAKE_CANCEL_LABEL
import com.personal.edgeagent.presentation.settings.WAKE_CARD_TITLE
import com.personal.edgeagent.presentation.settings.WAKE_CONSENT_TITLE
import com.personal.edgeagent.presentation.settings.WAKE_SWITCH_LABEL
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The wake word card: off by default, nothing turns on without the consent screen, and the status is on screen. */
class WakeWordCardTest {
    @get:Rule
    val rule = createComposeRule()

    private var turnedOn = 0
    private var turnedOff = 0

    private fun show(settings: AppSettings = AppSettings(), status: WakeWordStatus = WakeWordStatus.Off) =
        rule.setContent {
            EdgeAgentTheme {
                SettingsScreen(
                    settings, onBack = {}, onNetworkPolicy = {}, wakeStatus = status,
                    onWakeOn = { turnedOn++ }, onWakeOff = { turnedOff++ },
                )
            }
        }

    private fun scrollTo(text: String) {
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(text))
    }

    @Test
    fun theSwitchStartsOffAndTappingItAsksBeforeAnythingChanges() {
        show()
        scrollTo(WAKE_SWITCH_LABEL)
        rule.onNodeWithText(WAKE_CARD_TITLE).assertIsDisplayed()
        rule.onNodeWithText(WAKE_SWITCH_LABEL).performClick()
        rule.onNodeWithText(WAKE_CONSENT_TITLE).assertIsDisplayed()
        assertEquals("the dialog is not consent yet", 0, turnedOn)
    }

    @Test
    fun notNowLeavesItOffAndAgreeingTurnsItOn() {
        show()
        scrollTo(WAKE_SWITCH_LABEL)
        rule.onNodeWithText(WAKE_SWITCH_LABEL).performClick()
        rule.onNodeWithText(WAKE_CANCEL_LABEL).performClick()
        assertEquals(0, turnedOn)
        rule.onNodeWithText(WAKE_SWITCH_LABEL).performClick()
        rule.onNodeWithText(WAKE_AGREE_LABEL).performClick()
        assertEquals(1, turnedOn)
    }

    @Test
    fun whenOnTheStatusAndHoursAreShownAndTheSwitchTurnsItOffAtOnce() {
        show(
            AppSettings(wakeWordEnabled = true, wakeWordConsented = true),
            WakeWordStatus.Paused(WakePause.RESOURCE_BUDGET),
        )
        scrollTo("Active hours: all day")
        rule.onNodeWithText("Active hours: all day").assertIsDisplayed()
        rule.onNodeWithText("Paused: battery saver, low battery, heat or low memory").assertIsDisplayed()
        rule.onNodeWithText(WAKE_SWITCH_LABEL).performClick()
        assertEquals(1, turnedOff)
    }
}
