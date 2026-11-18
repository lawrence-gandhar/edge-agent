package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.personal.edgeagent.core.testing.fakeVoiceAsset
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import com.personal.edgeagent.presentation.voice.VOICE_IMPORT_FOLDER_LABEL
import com.personal.edgeagent.presentation.voice.VOICE_NONE_IMPORTED_TEXT
import com.personal.edgeagent.presentation.voice.VoiceModelsActions
import com.personal.edgeagent.presentation.voice.VoiceModelsScreen
import com.personal.edgeagent.presentation.voice.VoiceModelsUiState
import com.personal.edgeagent.presentation.voice.deleteLabel
import com.personal.edgeagent.presentation.voice.importLabel
import com.personal.edgeagent.presentation.voice.verifyLabel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VoiceModelsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val verified = mutableListOf<String>()
    private val deleted = mutableListOf<String>()
    private var folderImports = 0
    private val asset = fakeVoiceAsset("english")

    private fun show(state: VoiceModelsUiState) = rule.setContent {
        EdgeAgentTheme {
            VoiceModelsScreen(
                state = state,
                onBack = {},
                actions = VoiceModelsActions(
                    onPick = { _, _, _ -> },
                    onImportFolder = { folderImports++ },
                    onVerify = { verified += it.id },
                    onDelete = { deleted += it.id },
                ),
            )
        }
    }

    @Test
    fun anEmptyScreenSaysSoAndOffersEveryImportRoute() {
        show(VoiceModelsUiState())
        rule.onNodeWithText(VOICE_NONE_IMPORTED_TEXT).assertIsDisplayed()
        listOf(VoiceAssetKind.STT, VoiceAssetKind.TTS, VoiceAssetKind.VAD).forEach {
            rule.onNodeWithText(importLabel(it)).performScrollTo().assertIsEnabled()
        }
        rule.onNodeWithText(VOICE_IMPORT_FOLDER_LABEL).performScrollTo().performClick()
        assertEquals(1, folderImports)
    }

    @Test
    fun anImportedBundleShowsItsDetailsAndItsButtonsWork() {
        show(VoiceModelsUiState(assets = listOf(asset), checks = mapOf(asset.id to VoiceAssetCheck.Changed)))
        rule.onNodeWithText("Voice english").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Voice english has changed since it was imported").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(verifyLabel(asset)).performScrollTo().performClick()
        rule.onNodeWithText(deleteLabel(asset)).performScrollTo().performClick()
        assertEquals(listOf("english"), verified)
        assertEquals(listOf("english"), deleted)
    }

    @Test
    fun whileBusyEveryButtonIsDisabledAndTheMessageShows() {
        show(VoiceModelsUiState(assets = listOf(asset), busy = "Importing x.zip", message = "Imported earlier"))
        rule.onNodeWithText("Importing x.zip...").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Imported earlier").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(verifyLabel(asset)).performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText(deleteLabel(asset)).performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText(VOICE_IMPORT_FOLDER_LABEL).performScrollTo().assertIsNotEnabled()
    }
}
