package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceState
import com.personal.edgeagent.presentation.dashboard.COMMAND_FINISHING_TEXT
import com.personal.edgeagent.presentation.dashboard.COMMAND_LISTENING_TEXT
import com.personal.edgeagent.presentation.dashboard.COMMAND_MIC_DENIED_TEXT
import com.personal.edgeagent.presentation.dashboard.COMMAND_SPEAKING_TEXT
import com.personal.edgeagent.presentation.dashboard.COMMAND_SPEAK_LABEL
import com.personal.edgeagent.presentation.dashboard.COMMAND_STOP_SPEAKING_LABEL
import com.personal.edgeagent.presentation.dashboard.COMMAND_STOP_LISTENING_LABEL
import com.personal.edgeagent.presentation.dashboard.CommandBar
import com.personal.edgeagent.presentation.dashboard.CommandUiState
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The Speak button and the one line about the microphone, as they look on a real screen. */
class CommandBarVoiceTest {
    @get:Rule
    val rule = createComposeRule()

    private var speaks = 0

    private fun show(state: CommandUiState) = rule.setContent {
        EdgeAgentTheme { CommandBar(state, {}, {}, {}, {}, onSpeak = { speaks++ }) }
    }

    @Test
    fun theSpeakButtonIsThereAndWorks() {
        show(CommandUiState())
        rule.onNodeWithText(COMMAND_SPEAK_LABEL).assertIsEnabled().performClick()
        assertEquals(1, speaks)
    }

    @Test
    fun whileListeningTheButtonOffersToStopAndTheHeardWordsAreShown() {
        show(CommandUiState(voice = VoiceState.Listening("open the settings")))
        rule.onNodeWithText(COMMAND_STOP_LISTENING_LABEL).assertIsDisplayed()
        rule.onNodeWithText("open the settings").assertIsDisplayed()
    }

    @Test
    fun beforeAnyWordsItSaysItIsListeningAndThenFinishing() {
        show(CommandUiState(voice = VoiceState.Listening()))
        rule.onNodeWithText(COMMAND_LISTENING_TEXT).assertIsDisplayed()
    }

    @Test
    fun finishingIsShownWhileTheLastWordsAreSettled() {
        show(CommandUiState(voice = VoiceState.Transcribing()))
        rule.onNodeWithText(COMMAND_FINISHING_TEXT).assertIsDisplayed()
    }

    @Test
    fun aFailureIsExplainedInPlainWords() {
        show(CommandUiState(voice = VoiceState.Error(VoiceError.NO_SPEECH)))
        rule.onNodeWithText("I did not hear anything. Try again.").assertIsDisplayed()
    }

    @Test
    fun aRefusedMicrophoneSaysWhereToTurnItOn() {
        show(CommandUiState(micDenied = true))
        rule.onNodeWithText(COMMAND_MIC_DENIED_TEXT).assertIsDisplayed()
    }

    @Test
    fun whileARequestRunsSpeakingIsOff() {
        show(CommandUiState(text = "x", running = true))
        rule.onNodeWithText(COMMAND_SPEAK_LABEL).assertIsNotEnabled()
    }

    @Test
    fun whileTheAnswerIsSpokenTheButtonOffersToStopSpeaking() {
        show(CommandUiState(voice = VoiceState.Speaking("All done")))
        rule.onNodeWithText(COMMAND_STOP_SPEAKING_LABEL).assertIsEnabled().performClick()
        rule.onNodeWithText(COMMAND_SPEAKING_TEXT).assertIsDisplayed()
        assertEquals(1, speaks)
    }
}
