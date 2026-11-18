package com.personal.edgeagent.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.testFieldCipher
import com.personal.edgeagent.domain.agent.StepCondition
import com.personal.edgeagent.domain.memory.ConversationTurn
import com.personal.edgeagent.domain.memory.MemoryIntent
import com.personal.edgeagent.domain.memory.MemoryItem
import com.personal.edgeagent.domain.memory.MemoryTier
import com.personal.edgeagent.domain.security.JournalStatus
import com.personal.edgeagent.domain.state.AgentArtifact
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowStep
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private fun definition(id: String = "wf", name: String = "Secret plan") = WorkflowDefinition(
    id, name, "about", 1,
    listOf(
        WorkflowStep("a", "device"),
        WorkflowStep("b", "notifications", setOf("a"), condition = StepCondition.OutputExists("a", "x")),
    ),
)

/** The real SQL and the real cipher class behind the Phase 8 stores. */
@RunWith(AndroidJUnit4::class)
class WorkflowMemoryStoresTest {
    private lateinit var database: EdgeAgentDatabase
    private val time = FakeTimeProvider()
    private val cipher = testFieldCipher()

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EdgeAgentDatabase::class.java).build()
    }

    @After
    fun close() = database.close()

    private fun repository() = RoomWorkflowRepository(database.workflowDao(), cipher, time)

    private fun runStore() = RoomWorkflowRunStore(database.workflowRunDao(), cipher)

    private fun items() = RoomMemoryItemStore(database.memoryItemDao(), cipher)

    private fun conversation() = RoomConversationStore(database.conversationDao(), cipher)

    private fun rawText(sql: String): String =
        database.openHelper.readableDatabase.query(sql).use { if (it.moveToFirst()) it.getString(0) else "" }

    @Test
    fun aWorkflowSurvivesAWriteAndReadAndIsEncryptedAtRest() = runBlocking {
        val saved = (repository().save(definition()) as AppResult.Success).value
        assertEquals(saved, repository().find("wf"))
        val stored = rawText("SELECT encryptedDefinition FROM workflows")
        assertFalse("the definition is not readable in the file", stored.contains("Secret plan"))
        assertFalse(stored.contains("notifications"))
    }

    @Test
    fun aChangedWorkflowGetsTheNextVersionAndAnUnchangedOneDoesNot() = runBlocking {
        val repo = repository()
        assertEquals(1, repo.save(definition()).getOrNull()!!.version)
        assertEquals(1, repo.save(definition()).getOrNull()!!.version)
        assertEquals(2, repo.save(definition(name = "Renamed")).getOrNull()!!.version)
        assertEquals("Renamed", repo.find("wf")!!.name)
        repo.delete("wf")
        assertNull(repo.find("wf"))
    }

    @Test
    fun aWorkflowThatCannotBeDecryptedIsLeftOutOfTheListInsteadOfBreakingIt() = runBlocking {
        repository().save(definition())
        database.openHelper.writableDatabase.execSQL("UPDATE workflows SET encryptedDefinition = 'garbage'")
        assertNull(repository().find("wf"))
    }

    @Test
    fun aRunKeepsItsOwnCopyOfTheWorkflowAndCanBeFoundByStatus() = runBlocking {
        val store = runStore()
        val run = WorkflowRun("r1", "wf", "Secret plan", WorkflowRunStatus.RUNNING, 1L, null, null, definition(), "p1")
        store.save(run)
        repository().save(definition(name = "Edited later"))
        assertEquals("Secret plan", store.find("r1")!!.definition.name)
        assertEquals(listOf("r1"), store.byStatus(WorkflowRunStatus.RUNNING).map { it.runId })
        assertTrue(store.byStatus(WorkflowRunStatus.SUCCEEDED).isEmpty())
        store.save(run.copy(status = WorkflowRunStatus.SUCCEEDED, finishedAtMillis = 9L))
        assertEquals(WorkflowRunStatus.SUCCEEDED, store.find("r1")!!.status)
        assertFalse(rawText("SELECT encryptedDefinition FROM workflow_runs").contains("Secret plan"))
    }

    @Test
    fun aMemoryIsEncryptedAndFoundNewestFirstOrByAnExactTag() = runBlocking {
        val store = items()
        store.insert(MemoryItem("m1", "likes green tea", setOf("taste", "50%_sure"), MemoryIntent.USER_ASKED, 1L))
        store.insert(MemoryItem("m2", "lives in Oslo", setOf("place"), MemoryIntent.WORKFLOW_DECLARED, 2L))
        assertEquals(listOf("m2", "m1"), store.recent(10).getOrNull()!!.map { it.id })
        assertEquals(listOf("m1"), store.withTag("taste", 10).getOrNull()!!.map { it.id })
        assertEquals("a percent sign is not a wildcard", emptyList<String>(), store.withTag("%", 10).getOrNull()!!.map { it.id })
        assertEquals("an underscore is not a wildcard", emptyList<String>(), store.withTag("5_%", 10).getOrNull()!!.map { it.id })
        assertEquals(listOf("m1"), store.withTag("50%_sure", 10).getOrNull()!!.map { it.id })
        assertEquals(setOf("taste", "50%_sure"), store.recent(10).getOrNull()!!.last().tags)
        assertFalse(rawText("SELECT encryptedContent FROM memory_items WHERE id = 'm1'").contains("green tea"))
        assertEquals(2, store.count())
        assertEquals("likes green tea".length + "lives in Oslo".length.toLong(), store.sizeBytes())
    }

    @Test
    fun onlyMemoriesOlderThanTheCutoffAreRemoved() = runBlocking {
        val store = items()
        store.insert(MemoryItem("old", "a", emptySet(), MemoryIntent.USER_ASKED, 100L))
        store.insert(MemoryItem("new", "b", emptySet(), MemoryIntent.USER_ASKED, 200L))
        assertEquals(1, store.deleteOlderThan(150L))
        assertEquals(listOf("new"), store.recent(10).getOrNull()!!.map { it.id })
        store.delete("new")
        assertEquals(0, store.count())
    }

    @Test
    fun aConversationIsBoundedPerSessionAndEncrypted() = runBlocking {
        val store = conversation()
        (1..6).forEach { store.append(ConversationTurn("a$it", "s1", "user", "secret $it", it.toLong())) }
        store.append(ConversationTurn("b1", "s2", "user", "other session", 1L))
        store.trim("s1", 2)
        assertEquals(listOf("a6", "a5"), store.recent("s1", 10).getOrNull()!!.map { it.id })
        assertEquals("the other session is untouched", 1, store.recent("s2", 10).getOrNull()!!.size)
        assertFalse(rawText("SELECT encryptedText FROM conversation_turns WHERE id = 'a6'").contains("secret"))
        assertEquals(3, store.count())
        assertEquals(1, store.deleteOlderThan(2L))
        store.deleteAll()
        assertEquals(0, store.count())
    }
}

/** What retention and deletion may touch, and what they must not. */
@RunWith(AndroidJUnit4::class)
class ExecutionHistoryTest {
    private lateinit var database: EdgeAgentDatabase
    private val cipher = testFieldCipher()

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EdgeAgentDatabase::class.java).build()
    }

    @After
    fun close() = database.close()

    private fun history() =
        RoomExecutionHistory(
            database.taskDao(), database.eventDao(), database.workflowRunDao(), database.sharedStateDao(),
            database.logDao(),
        )

    private fun tasks() = RoomTaskStore(database.taskDao(), cipher)

    private suspend fun task(id: String, status: TaskStatus, at: Long, owner: String? = "p1") =
        tasks().upsert(AgentTask(id, "plan-$id", null, "device", "goal", status, at, at, owner))

    private suspend fun output(taskId: String) = RoomArtifactStore(database.artifactDao(), cipher)
        .insert(AgentArtifact("$taskId:output", taskId, "output", "application/json", "{}", 1L))

    private fun count(table: String): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun theOwnerOfATaskAndTheTasksWithAStatusAreStored() = runBlocking {
        task("a", TaskStatus.RUNNING, 1L, owner = "process-9")
        task("b", TaskStatus.SUCCEEDED, 1L)
        val running = tasks().byStatus(TaskStatus.RUNNING).getOrNull()!!
        assertEquals(listOf("a"), running.map { it.id })
        assertEquals("process-9", running.single().ownerProcess)
        assertEquals(TaskStatus.NEEDS_REVIEW, tasks().also { task("c", TaskStatus.NEEDS_REVIEW, 1L) }.find("c").getOrNull()!!.status)
    }

    @Test
    fun retentionRemovesOnlyOldFinishedWorkAndLeavesLiveWorkAlone() = runBlocking {
        task("old-done", TaskStatus.SUCCEEDED, 10L)
        task("old-running", TaskStatus.RUNNING, 10L)
        task("old-waiting", TaskStatus.PENDING, 10L)
        task("old-review", TaskStatus.NEEDS_REVIEW, 10L)
        task("new-done", TaskStatus.SUCCEEDED, 500L)
        val removed = history().deleteOlderThan(100L)
        assertEquals(1, removed)
        val left = database.taskDao().byStatus("SUCCEEDED").map { it.id } + database.taskDao().byStatus("RUNNING").map { it.id } +
            database.taskDao().byStatus("PENDING").map { it.id } + database.taskDao().byStatus("NEEDS_REVIEW").map { it.id }
        assertEquals(setOf("new-done", "old-running", "old-waiting", "old-review"), left.toSet())
    }

    @Test
    fun deletingATaskRemovesItsStoredOutputsAndLeavesNoOrphanRows() = runBlocking {
        task("t1", TaskStatus.SUCCEEDED, 1L)
        output("t1")
        assertEquals(1, count("artifacts"))
        history().delete("t1")
        assertEquals(0, count("tasks"))
        assertEquals("the output went with its task", 0, count("artifacts"))
    }

    @Test
    fun deletingTheTierRemovesFinishedWorkEventsAndPlanStateButNotLiveWork() = runBlocking {
        task("done", TaskStatus.SUCCEEDED, 1L)
        output("done")
        task("live", TaskStatus.RUNNING, 1L)
        RoomEventStore(database.eventDao()).append(com.personal.edgeagent.domain.state.DomainEvent.TaskAssigned("done", "device"), 1L)
        val state = RoomSharedStateStore(database.sharedStateDao(), cipher)
        state.compareAndSet(StateScope.Plan("p"), "k", 0, JsonPrimitive(1), "a", 1L)
        state.compareAndSet(StateScope.Global, "g", 0, JsonPrimitive(1), "a", 1L)
        assertEquals(1, history().count())
        history().deleteAll()
        assertEquals(0, history().count())
        assertEquals(0, count("artifacts"))
        assertEquals(0, count("event_log"))
        assertEquals("live work stays", 1, count("tasks"))
        assertEquals("plan state goes, global state stays", 1, count("shared_state"))
    }

    @Test
    fun theEntriesListShowsFinishedWorkOnlyAndTheDatabaseCanBeCompacted() = runBlocking {
        task("done", TaskStatus.FAILED, 5L)
        task("live", TaskStatus.RUNNING, 6L)
        val entries = history().entries(10)
        assertEquals(listOf("done"), entries.map { it.id })
        assertEquals(MemoryTier.EXECUTION, entries.single().tier)
        RoomDatabaseCompactor(database, DefaultDispatcherProvider).compact()
        assertEquals("the data is still there after compacting", 2, count("tasks"))
    }

    @Test
    fun theJournalSaysWhichCallsATaskMadeAndNoMoreThanThat() = runBlocking {
        val journal = RoomToolJournal(database.toolJournalDao())
        journal.begin("run-1:a|key1", "demo.marker", "d", 1L)
        journal.finish("run-1:a|key1", JournalStatus.COMPLETED, "ok", 2L)
        journal.begin("run-1:a|key2", "read.thing", "d", 3L)
        journal.begin("run-1:ab|key1", "other.tool", "d", 4L)
        journal.begin("run-1:a", "no.separator", "d", 5L)
        val calls = journal.callsOf("run-1:a")
        assertEquals(listOf("demo.marker", "read.thing"), calls.map { it.toolName })
        assertEquals(listOf(JournalStatus.COMPLETED, JournalStatus.STARTED), calls.map { it.status })
        assertTrue(journal.callsOf("run-9:a").isEmpty())
        assertNotNull(journal.statusOf("run-1:a|key1"))
        assertFalse("a prefix match is exact, not a wildcard", journal.callsOf("run-1:_").isNotEmpty())
    }
}
