package com.personal.edgeagent.presentation.memory

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.personal.edgeagent.core.testing.FakeMemoryManager
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.memory.MemoryEntry
import com.personal.edgeagent.domain.memory.MemoryTier
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private fun entry(id: String, tier: MemoryTier, text: String = id) = MemoryEntry(id, tier, text, 1L, text.length)

class MemoryViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val manager = FakeMemoryManager().apply {
        fill(
            entry("c1", MemoryTier.CONVERSATION), entry("m1", MemoryTier.LONG_TERM), entry("m2", MemoryTier.LONG_TERM),
            entry("e1", MemoryTier.EXECUTION),
        )
    }
    private val viewModel by lazy { MemoryViewModel(manager) }

    private suspend fun ReceiveTurbine<MemoryUiState>.until(check: (MemoryUiState) -> Boolean): MemoryUiState {
        var state = awaitItem()
        while (!check(state)) state = awaitItem()
        return state
    }

    @Test
    fun everyTierShowsItsCountAndSize() = runTest {
        viewModel.state.test {
            val state = until { it.summaries.size == 3 }
            assertEquals(listOf(1, 2, 1), state.summaries.map { it.count })
            assertEquals(4L, state.summaries.first { it.tier == MemoryTier.LONG_TERM }.sizeBytes)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun openingATierListsItsEntriesAndOpeningItAgainHidesThem() = runTest {
        viewModel.state.test {
            until { it.summaries.isNotEmpty() }
            viewModel.open(MemoryTier.LONG_TERM)
            assertEquals(listOf("m1", "m2"), until { it.entries.isNotEmpty() }.entries.map { it.id })
            viewModel.open(MemoryTier.LONG_TERM)
            until { it.openTier == null && it.entries.isEmpty() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun deletingOneEntryRemovesOnlyThatEntryFromTheOpenList() = runTest {
        viewModel.state.test {
            until { it.summaries.isNotEmpty() }
            viewModel.open(MemoryTier.LONG_TERM)
            val first = until { it.entries.size == 2 }.entries.first()
            viewModel.deleteEntry(first)
            assertEquals(listOf("m2"), until { it.entries.size == 1 }.entries.map { it.id })
            assertEquals(listOf("deleteEntry LONG_TERM m1"), manager.calls)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun deletingATierOrEverythingNeedsAConfirmationFirst() = runTest {
        viewModel.state.test {
            until { it.summaries.isNotEmpty() }
            viewModel.askDeleteTier(MemoryTier.CONVERSATION)
            assertEquals(PendingDelete.Tier(MemoryTier.CONVERSATION), until { it.confirm != null }.confirm)
            assertTrue("nothing is deleted by asking", manager.calls.isEmpty())
            viewModel.cancelDelete()
            until { it.confirm == null }
            assertTrue(manager.calls.isEmpty())
            viewModel.askDeleteAll()
            until { it.confirm == PendingDelete.Everything }
            viewModel.confirmDelete()
            val done = until { it.confirm == null && it.summaries.all { s -> s.count == 0 } }
            assertEquals("Deleted", done.message)
            assertEquals(listOf("deleteAll"), manager.calls)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun confirmingATierDeletesOnlyThatTier() = runTest {
        viewModel.state.test {
            until { it.summaries.isNotEmpty() }
            viewModel.askDeleteTier(MemoryTier.EXECUTION)
            until { it.confirm != null }
            viewModel.confirmDelete()
            until { it.summaries.first { s -> s.tier == MemoryTier.EXECUTION }.count == 0 }
            assertEquals(listOf("deleteTier EXECUTION"), manager.calls)
            assertEquals(2, viewModel.state.value.summaries.first { it.tier == MemoryTier.LONG_TERM }.count)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun rememberingSplitsTagsAndShowsAnyProblem() = runTest {
        viewModel.state.test {
            until { it.summaries.isNotEmpty() }
            viewModel.remember("likes tea", "taste, drinks")
            assertEquals("Remembered", until { it.message == "Remembered" }.message)
            assertEquals("remember likes tea [taste, drinks]", manager.calls.single())
            viewModel.remember(" ", "")
            assertEquals("There is nothing to remember", until { it.message == "There is nothing to remember" }.message)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aRetentionChoiceChangesOnlyItsTierAndZeroMeansForever() = runTest {
        viewModel.state.test {
            until { it.summaries.isNotEmpty() }
            viewModel.setRetention(MemoryTier.CONVERSATION, 1)
            assertEquals(1, until { it.retention.conversationDays == 1 }.retention.conversationDays)
            viewModel.setRetention(MemoryTier.EXECUTION, 0)
            val state = until { it.retention.executionDays == null }
            assertEquals(1, state.retention.conversationDays)
            assertNull(state.retention.longTermDays)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun removingExpiredItemsReportsTheCount() = runTest {
        viewModel.state.test {
            until { it.summaries.isNotEmpty() }
            viewModel.applyRetentionNow()
            assertEquals("Removed 0 expired items", until { it.message != null }.message)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun sizesAreShownInTheUnitAPersonReads() {
        assertEquals("12 B", sizeText(12))
        assertEquals("1.5 KB", sizeText(1536))
        assertEquals("Long-term memory: 30 d", retentionLabel(MemoryTier.LONG_TERM, 30))
        assertEquals("Conversation: Until I delete it", retentionLabel(MemoryTier.CONVERSATION, 0))
    }
}
