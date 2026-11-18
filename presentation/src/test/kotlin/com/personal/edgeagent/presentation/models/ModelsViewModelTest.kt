package com.personal.edgeagent.presentation.models

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.testing.FakeModelManagement
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.core.testing.fakeModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private suspend fun ReceiveTurbine<ModelsUiState>.until(predicate: (ModelsUiState) -> Boolean): ModelsUiState {
    var latest = awaitItem()
    while (!predicate(latest)) latest = awaitItem()
    return latest
}

class ModelsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val management = FakeModelManagement(listOf(fakeModel("a")))
    private val viewModel = ModelsViewModel(management)

    @Test
    fun theScreenListsImportedModelsAndWhichOneIsLoaded() = runTest {
        viewModel.state.test {
            assertEquals(listOf("a"), until { it.models.isNotEmpty() }.models.map { it.id })
            viewModel.load(fakeModel("a"))
            val loaded = until { it.loaded != null }
            assertEquals("a", loaded.loaded?.modelId)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun loadingReportsHowLongItTook() = runTest {
        viewModel.state.test {
            viewModel.load(fakeModel("a"))
            val done = until { it.message != null }
            assertEquals("Loaded Model a in 7 ms", done.message)
            assertNull(done.busy)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun whileOneActionRunsASecondIsIgnored() = runTest {
        management.gate = CompletableDeferred()
        viewModel.state.test {
            viewModel.load(fakeModel("a"))
            until { it.busy != null }
            viewModel.ask("hi")
            management.gate?.complete(Unit)
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(management.prompts.isEmpty())
    }

    @Test
    fun anAnswerIsShownWithItsTiming() = runTest {
        viewModel.state.test {
            viewModel.ask("hello?")
            val done = until { it.answer != null }
            assertEquals("hello", done.answer?.text)
            assertEquals(10L, done.answer?.totalMillis)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aFailedAnswerShowsTheReason() = runTest {
        management.answer = AppResult.Failure(AppError.Unavailable("litert-lm: No LiteRT-LM model is loaded"))
        viewModel.state.test {
            viewModel.ask("hello?")
            val done = until { it.message != null }
            assertEquals("litert-lm: No LiteRT-LM model is loaded", done.message)
            assertNull(done.answer)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aBlankPromptIsNotSent() = runTest {
        viewModel.ask("   ")
        assertTrue(management.prompts.isEmpty())
    }

    @Test
    fun importingAPickedFileAddsItToTheList() = runTest {
        viewModel.state.test {
            viewModel.importPicked("content://x", "gemma.litertlm")
            // The message and the list come from different flows, so wait until both have arrived.
            val done = until { it.message == "Imported Model gemma" && it.models.any { m -> m.id == "gemma" } }
            assertEquals("Imported Model gemma", done.message)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
