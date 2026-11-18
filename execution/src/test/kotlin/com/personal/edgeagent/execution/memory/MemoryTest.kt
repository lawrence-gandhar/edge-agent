package com.personal.edgeagent.execution.memory

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.testing.CountingCompactor
import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.core.testing.FakeSupervisor
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.InMemoryConversationStore
import com.personal.edgeagent.core.testing.InMemoryExecutionHistory
import com.personal.edgeagent.core.testing.InMemoryMemoryItemStore
import com.personal.edgeagent.core.testing.completedReport
import com.personal.edgeagent.domain.memory.MemoryIntent
import com.personal.edgeagent.domain.memory.MemoryTier
import com.personal.edgeagent.domain.memory.RetentionSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

private val DAY = Duration.ofDays(1).toMillis()

private class Memory {
    val time = FakeTimeProvider()
    val items = InMemoryMemoryItemStore()
    val conversation = InMemoryConversationStore()
    val history = InMemoryExecutionHistory()
    val settings = FakeSettingsRepository()
    val compactor = CountingCompactor()
    val ids = FakeIdGenerator("m")
    val writer = MemoryWriter(items, ids, time)
    val service = MemoryService(
        items, conversation, history, writer, SettingsRetentionStore(settings), compactor, time,
    )

    fun now() = time.now().toEpochMilli()
}

class MemoryWriterTest {
    @Test
    fun aWriteWithoutAReasonIsRefusedAndNothingIsStored() = runTest {
        val memory = Memory()
        val result = memory.writer.write(MemoryDraft("my sister is Ana", setOf("family"), intent = null))
        assertTrue(result is AppResult.Failure)
        assertEquals(0, memory.items.count())
    }

    @Test
    fun aWriteWithAReasonIsStoredWithCleanTags() = runTest {
        val memory = Memory()
        val written = memory.writer.write(MemoryDraft("  prefers short replies ", setOf(" Style ", "STYLE", ""),
            MemoryIntent.USER_ASKED))
        val item = (written as AppResult.Success).value
        assertEquals("prefers short replies", item.content)
        assertEquals(setOf("style"), item.tags)
        assertEquals(MemoryIntent.USER_ASKED, item.intent)
        assertEquals(1, memory.items.count())
    }

    @Test
    fun emptyOversizedOrBadlyTaggedMemoriesAreRefused() = runTest {
        val memory = Memory()
        val ask = MemoryIntent.WORKFLOW_DECLARED
        assertTrue(memory.writer.write(MemoryDraft("   ", emptySet(), ask)) is AppResult.Failure)
        assertTrue(memory.writer.write(MemoryDraft("x".repeat(MemoryWriter.MAX_TEXT + 1), emptySet(),
            ask)) is AppResult.Failure)
        assertTrue(memory.writer.write(MemoryDraft("ok", (1..9).map { "t$it" }.toSet(), ask)) is AppResult.Failure)
        assertTrue(memory.writer.write(MemoryDraft("ok", setOf("has space"), ask)) is AppResult.Failure)
        assertEquals(0, memory.items.count())
    }

    @Test
    fun theReaderFindsMemoriesNewestFirstOrByTag() = runTest {
        val memory = Memory()
        val reader = MemoryReader(memory.items)
        memory.writer.write(MemoryDraft("first", setOf("a"), MemoryIntent.USER_ASKED))
        memory.time.advance(Duration.ofMinutes(1))
        memory.writer.write(MemoryDraft("second", setOf("a", "b"), MemoryIntent.USER_ASKED))
        memory.time.advance(Duration.ofMinutes(1))
        memory.writer.write(MemoryDraft("third", setOf("b"), MemoryIntent.USER_ASKED))
        assertEquals(listOf("third", "second", "first"), reader.recent(10).map { it.content })
        assertEquals(listOf("third", "second"), reader.byTag(" B ", 10).map { it.content })
        assertEquals(listOf("third"), reader.recent(1).map { it.content })
        assertTrue(reader.byTag("none", 10).isEmpty())
    }
}

class ConversationTest {
    @Test
    fun aConversationIsBoundedToItsLastTurns() = runTest {
        val memory = Memory()
        val recorder = ConversationRecorder(memory.conversation, memory.ids, memory.time, "session")
        repeat(ConversationRecorder.MAX_TURNS + 10) {
            recorder.record(ConversationRecorder.USER, "turn $it")
            memory.time.advance(Duration.ofSeconds(1))
        }
        assertEquals(ConversationRecorder.MAX_TURNS, memory.conversation.count())
        val newest = memory.conversation.recent("session", 1)
        assertEquals("turn ${ConversationRecorder.MAX_TURNS + 9}", (newest as AppResult.Success).value.single().text)
    }

    @Test
    fun theSupervisorsRequestAndAnswerAreKeptAndNothingElse() = runTest {
        val memory = Memory()
        val recorder = ConversationRecorder(memory.conversation, memory.ids, memory.time, "session")
        val fake = FakeSupervisor(reply = { completedReport(it).copy(answer = "Battery is 80%") })
        val supervisor = RecordingSupervisor(fake, recorder)
        val report = supervisor.handle("what is my battery")
        assertEquals("Battery is 80%", report.answer)
        val turns = memory.conversation.rows.sortedBy { it.atMillis }
        assertEquals(listOf("user", "assistant"), turns.map { it.role })
        assertEquals(listOf("what is my battery", "Battery is 80%"), turns.map { it.text })
    }
}

class RetentionTest {
    @Test
    fun theCutoffIsFixedByTheNumberOfDaysAndNullOrZeroMeansForever() {
        assertEquals(10 * DAY - 3 * DAY, RetentionPolicy.cutoff(10 * DAY, 3))
        assertNull(RetentionPolicy.cutoff(10 * DAY, null))
        assertNull(RetentionPolicy.cutoff(10 * DAY, 0))
    }

    @Test
    fun retentionRemovesOnlyWhatIsOlderThanEachTiersPeriod() = runTest {
        val memory = Memory()
        memory.time.advance(Duration.ofDays(100))
        val now = memory.now()
        memory.service.setRetention(RetentionSettings(conversationDays = 7, longTermDays = 30, executionDays = 30))
        memory.conversation.rows += com.personal.edgeagent.domain.memory.ConversationTurn("old-c", "s", "user", "x",
            now - 8 * DAY)
        memory.conversation.rows += com.personal.edgeagent.domain.memory.ConversationTurn("new-c", "s", "user", "y",
            now - 6 * DAY)
        memory.items.rows += com.personal.edgeagent.domain.memory.MemoryItem("old-m", "a", emptySet(),
            MemoryIntent.USER_ASKED, now - 31 * DAY)
        memory.items.rows += com.personal.edgeagent.domain.memory.MemoryItem("new-m", "b", emptySet(),
            MemoryIntent.USER_ASKED, now - 29 * DAY)
        memory.history.rows += InMemoryExecutionHistory.Row("old-h", "done", now - 31 * DAY)
        memory.history.rows += InMemoryExecutionHistory.Row("new-h", "done", now - 1 * DAY)

        val removed = memory.service.applyRetention()

        assertEquals(3, removed)
        assertEquals(listOf("new-c"), memory.conversation.rows.map { it.id })
        assertEquals(listOf("new-m"), memory.items.rows.map { it.id })
        assertEquals(listOf("new-h"), memory.history.rows.map { it.id })
    }

    @Test
    fun aTierSetToKeepEverythingIsNeverTouched() = runTest {
        val memory = Memory()
        memory.time.advance(Duration.ofDays(1000))
        memory.service.setRetention(RetentionSettings(conversationDays = null, longTermDays = null,
            executionDays = null))
        memory.items.rows += com.personal.edgeagent.domain.memory.MemoryItem("ancient", "a", emptySet(),
            MemoryIntent.USER_ASKED, 1L)
        memory.history.rows += InMemoryExecutionHistory.Row("ancient-h", "done", 1L)
        assertEquals(0, memory.service.applyRetention())
        assertEquals(1, memory.items.count())
        assertEquals(1, memory.history.count())
    }

    @Test
    fun theRetentionPeriodsAreSavedWithTheSettingsAndDefaultToSevenAndThirtyDays() = runTest {
        val memory = Memory()
        val defaults = memory.service.retention.first()
        assertEquals(7, defaults.conversationDays)
        assertNull("long-term memory is kept until deleted", defaults.longTermDays)
        assertEquals(30, defaults.executionDays)
        memory.service.setRetention(RetentionSettings(conversationDays = 1, longTermDays = 90, executionDays = null))
        val saved = memory.settings.settings.first()
        assertEquals(1, saved.conversationRetentionDays)
        assertEquals(90, saved.longTermRetentionDays)
        assertEquals(0, saved.executionRetentionDays)
        assertNull(memory.service.retention.first().executionDays)
    }
}

class MemoryServiceTest {
    private suspend fun filled(): Memory {
        val memory = Memory()
        memory.service.remember("likes tea", setOf("taste"))
        memory.service.remember("likes coffee", setOf("taste"))
        memory.conversation.rows += com.personal.edgeagent.domain.memory.ConversationTurn("c1", "s", "user",
            "hello there", 5L)
        memory.history.rows += InMemoryExecutionHistory.Row("h1", "device - SUCCEEDED", 5L)
        return memory
    }

    @Test
    fun everyTierShowsItsEntriesAndItsSize() = runTest {
        val memory = filled()
        val summaries = memory.service.summaries.first().associateBy { it.tier }
        assertEquals(1, summaries.getValue(MemoryTier.CONVERSATION).count)
        assertEquals(2, summaries.getValue(MemoryTier.LONG_TERM).count)
        assertEquals("likes tea".length + "likes coffee".length.toLong(),
            summaries.getValue(MemoryTier.LONG_TERM).sizeBytes)
        assertEquals(1, summaries.getValue(MemoryTier.EXECUTION).count)
        assertEquals("user: hello there", memory.service.entries(MemoryTier.CONVERSATION, 10).single().preview)
        assertEquals(2, memory.service.entries(MemoryTier.LONG_TERM, 10).size)
        assertEquals("device - SUCCEEDED", memory.service.entries(MemoryTier.EXECUTION, 10).single().preview)
    }

    @Test
    fun anEntryAWholeTierOrEverythingCanBeDeleted() = runTest {
        val memory = filled()
        val first = memory.service.entries(MemoryTier.LONG_TERM, 10).first()
        memory.service.deleteEntry(MemoryTier.LONG_TERM, first.id)
        assertEquals(1, memory.items.count())
        memory.service.deleteTier(MemoryTier.CONVERSATION)
        assertEquals(0, memory.conversation.count())
        assertEquals("other tiers are untouched", 1, memory.history.count())
        assertEquals(0, memory.compactor.compactions)
        memory.service.deleteAll()
        assertEquals(0, memory.items.count() + memory.conversation.count() + memory.history.count())
        assertEquals("space is given back after delete-all", 1, memory.compactor.compactions)
        assertTrue(memory.service.summaries.first().all { it.count == 0 && it.sizeBytes == 0L })
    }

    @Test
    fun rememberingFromTheScreenRecordsThatThePersonAskedAndRefusesBadInput() = runTest {
        val memory = Memory()
        assertTrue(memory.service.remember("my sister is Ana", setOf("family")) is AppResult.Success)
        assertEquals(MemoryIntent.USER_ASKED, memory.items.rows.single().intent)
        assertTrue(memory.service.remember("  ", emptySet()) is AppResult.Failure)
        assertFalse(memory.items.rows.size > 1)
    }
}
