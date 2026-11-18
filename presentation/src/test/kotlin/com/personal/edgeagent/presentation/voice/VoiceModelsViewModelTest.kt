package com.personal.edgeagent.presentation.voice

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.testing.FakeVoiceAssetManagement
import com.personal.edgeagent.core.testing.InMemoryVoiceAssetStore
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.core.testing.fakeVoiceAsset
import com.personal.edgeagent.domain.voice.VoiceAssetCheck
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private suspend fun ReceiveTurbine<VoiceModelsUiState>.until(
    predicate: (VoiceModelsUiState) -> Boolean,
): VoiceModelsUiState {
    var latest = awaitItem()
    while (!predicate(latest)) latest = awaitItem()
    return latest
}

class VoiceModelsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val asset = fakeVoiceAsset("a")
    private val management = FakeVoiceAssetManagement(InMemoryVoiceAssetStore(listOf(asset)))
    private val viewModel = VoiceModelsViewModel(management)

    @Test
    fun theScreenListsImportedBundles() = runTest {
        viewModel.state.test {
            assertEquals(listOf("a"), until { it.assets.isNotEmpty() }.assets.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun importingPassesTheChosenKindAndReportsTheResult() = runTest {
        viewModel.state.test {
            viewModel.importPicked("content://x", "tts-voice.zip", VoiceAssetKind.TTS)
            val done = until { it.message == "Imported Voice tts-voice" && it.assets.size == 2 }
            assertNull(done.busy)
            assertEquals(listOf("tts-voice.zip" to VoiceAssetKind.TTS), management.imported)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anImportFailureShowsItsMessage() = runTest {
        management.importError = AppError.InvalidArgument("Only .zip voice model bundles can be imported")
        viewModel.state.test {
            viewModel.importPicked("content://x", "model.bin", VoiceAssetKind.STT)
            assertEquals("Only .zip voice model bundles can be imported", until { it.message != null }.message)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun verifyingRecordsTheCheckForThatBundle() = runTest {
        management.check = VoiceAssetCheck.Changed
        viewModel.state.test {
            viewModel.verify(asset)
            val done = until { it.checks.containsKey("a") && it.message != null }
            assertEquals(VoiceAssetCheck.Changed, done.checks["a"])
            assertTrue(done.message!!.contains("changed"))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun deletingRemovesTheBundleAndItsCheck() = runTest {
        viewModel.state.test {
            viewModel.verify(asset)
            until { it.checks.containsKey("a") && it.busy == null }
            viewModel.delete(asset)
            val done = until { it.message == "Deleted Voice a" && it.assets.isEmpty() }
            assertTrue(done.checks.isEmpty())
            assertEquals(listOf("a"), management.deleted)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theMessagesNameTheOutcome() {
        assertEquals("Voice a is intact", verifyMessage(asset, VoiceAssetCheck.Verified))
        assertEquals("Voice a is missing from the phone", verifyMessage(asset, VoiceAssetCheck.Missing))
    }
}
