package com.personal.edgeagent.presentation

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.StateRestorationTester
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import com.personal.edgeagent.presentation.settings.REMOTE_CARD_TITLE
import com.personal.edgeagent.presentation.settings.RemoteInferenceCard
import com.personal.edgeagent.presentation.settings.SAVE_AND_TEST_LABEL
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The Settings card for the person's own server (ADR-050): empty at first, and the person types the address. */
class RemoteInferenceCardTest {
    @get:Rule
    val rule = createComposeRule()

    private var saved: RemoteInferenceSettings? = null

    private fun show(settings: RemoteInferenceSettings = RemoteInferenceSettings()) {
        rule.setContent {
            EdgeAgentTheme { RemoteInferenceCard(settings, report = null, testing = false, onSaveAndTest = { saved = it }) }
        }
    }

    @Test
    fun theAddressStartsEmptyAndWhatIsTypedIsSaved() {
        show()
        rule.onNodeWithText(REMOTE_CARD_TITLE).assertExists()
        rule.onNodeWithText("Ollama address").performTextInput("https://my-box.ngrok-free.app")
        rule.onNodeWithText(SAVE_AND_TEST_LABEL).performClick()
        assertEquals("https://my-box.ngrok-free.app", saved?.baseUrl)
        assertEquals("the speech address stays empty", "", saved?.speechBaseUrl)
    }

    /** The crash seen on a phone: opening Settings died because the card kept an unsaveable object in saved state. */
    @Test
    fun theCardSurvivesTheSystemSavingAndRestoringItsState() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            EdgeAgentTheme {
                RemoteInferenceCard(RemoteInferenceSettings(), report = null, testing = false, onSaveAndTest = {})
            }
        }
        restoration.emulateSavedInstanceStateRestore()
        rule.onNodeWithText(REMOTE_CARD_TITLE).assertExists()
    }
}
