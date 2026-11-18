package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.personal.edgeagent.core.testing.fakeModel
import com.personal.edgeagent.domain.models.LoadedModelInfo
import com.personal.edgeagent.domain.models.PromptAnswer
import com.personal.edgeagent.presentation.models.MODELS_ASK_LABEL
import com.personal.edgeagent.presentation.models.MODELS_IMPORT_FOLDER_LABEL
import com.personal.edgeagent.presentation.models.MODELS_NONE_IMPORTED_TEXT
import com.personal.edgeagent.presentation.models.MODELS_NO_MODEL_TEXT
import com.personal.edgeagent.presentation.models.MODELS_PROMPT_LABEL
import com.personal.edgeagent.presentation.models.MODELS_UNLOAD_LABEL
import com.personal.edgeagent.presentation.models.ModelsActions
import com.personal.edgeagent.presentation.models.ModelsScreen
import com.personal.edgeagent.presentation.models.ModelsUiState
import com.personal.edgeagent.presentation.models.deleteLabel
import com.personal.edgeagent.presentation.models.loadLabel
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ModelsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val loaded = mutableListOf<String>()
    private val deleted = mutableListOf<String>()
    private val asked = mutableListOf<String>()
    private var unloads = 0
    private var folderImports = 0

    private fun show(state: ModelsUiState) = rule.setContent {
        EdgeAgentTheme {
            ModelsScreen(
                state, {},
                ModelsActions(
                    { _, _ -> }, { folderImports++ }, { loaded += it.id }, { unloads++ }, { deleted += it.id },
                    { asked += it },
                ),
            )
        }
    }

    @Test
    fun withNothingImportedTheScreenSaysSoAndNoModelIsLoaded() {
        show(ModelsUiState())
        rule.onNodeWithText(MODELS_NONE_IMPORTED_TEXT).assertIsDisplayed()
        rule.onNodeWithText(MODELS_NO_MODEL_TEXT).assertIsDisplayed()
    }

    @Test
    fun theFolderImportButtonWorks() {
        show(ModelsUiState())
        rule.onNodeWithText(MODELS_IMPORT_FOLDER_LABEL).performScrollTo().performClick()
        assertEquals(1, folderImports)
    }

    @Test
    fun anImportedModelShowsItsSizeHashAndCanBeLoadedOrDeleted() {
        val model = fakeModel("gemma")
        show(ModelsUiState(models = listOf(model)))
        rule.onNodeWithText("SHA-256 0000000000000000...").assertIsDisplayed()
        rule.onNodeWithText(loadLabel(model)).performScrollTo().performClick()
        rule.onNodeWithText(deleteLabel(model)).performScrollTo().performClick()
        assertEquals(listOf("gemma"), loaded)
        assertEquals(listOf("gemma"), deleted)
    }

    @Test
    fun theLoadedModelIsShownAndCanBeUnloaded() {
        val model = fakeModel("gemma")
        show(ModelsUiState(models = listOf(model), loaded = LoadedModelInfo("gemma", model.displayName, 42)))
        rule.onNodeWithText("Loaded: ${model.displayName} (42 ms to load)").assertIsDisplayed()
        rule.onNodeWithText("Loaded").assertIsNotEnabled()
        rule.onNodeWithText(MODELS_UNLOAD_LABEL).performScrollTo().performClick()
        assertEquals(1, unloads)
    }

    @Test
    fun aPromptCanBeAskedAndTheAnswerShowsItsTiming() {
        show(ModelsUiState(answer = PromptAnswer("pong", 1_085, 1.8)))
        rule.onNodeWithText(MODELS_ASK_LABEL).performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText(MODELS_PROMPT_LABEL).performScrollTo().performTextInput("ping")
        rule.onNodeWithText(MODELS_ASK_LABEL).performScrollTo().assertIsEnabled().performClick()
        assertEquals(listOf("ping"), asked)
        rule.onNodeWithText("pong").assertIsDisplayed()
        rule.onNodeWithText("Answered in 1085 ms, about 1.8 tokens/s (estimate)").assertIsDisplayed()
    }

    @Test
    fun whileBusyEveryButtonIsDisabledAndTheActionIsNamed() {
        show(ModelsUiState(models = listOf(fakeModel("gemma")), busy = "Loading Model gemma"))
        rule.onNodeWithText("Loading Model gemma...").assertIsDisplayed()
        rule.onNodeWithText(MODELS_IMPORT_FOLDER_LABEL).assertIsNotEnabled()
        rule.onNodeWithText(loadLabel(fakeModel("gemma"))).performScrollTo().assertIsNotEnabled()
    }
}
