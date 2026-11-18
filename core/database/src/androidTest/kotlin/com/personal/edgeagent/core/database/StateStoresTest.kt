package com.personal.edgeagent.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.testFieldCipher
import com.personal.edgeagent.domain.state.AgentArtifact
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.CasResult
import com.personal.edgeagent.domain.state.DomainEvent
import com.personal.edgeagent.domain.state.StateAccessGrant
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.execution.state.CasUpdater
import com.personal.edgeagent.execution.state.EventPublisher
import com.personal.edgeagent.execution.state.LiveStateHolder
import com.personal.edgeagent.execution.state.SharedStateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private val PLAN_A = StateScope.Plan("a")
private val PLAN_B = StateScope.Plan("b")

private fun increment(current: JsonElement?): JsonElement = JsonPrimitive((current?.jsonPrimitive?.long ?: 0L) + 1)

/** The real SQL, the real Keystore-independent cipher class and the real manager together. */
@RunWith(AndroidJUnit4::class)
class StateStoresTest {
    private lateinit var database: EdgeAgentDatabase
    private val time = FakeTimeProvider()
    private val cipher = testFieldCipher()
    private lateinit var store: RoomSharedStateStore
    private lateinit var taskStore: RoomTaskStore
    private lateinit var eventStore: RoomEventStore

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EdgeAgentDatabase::class.java).build()
        store = RoomSharedStateStore(database.sharedStateDao(), cipher)
        taskStore = RoomTaskStore(database.taskDao(), cipher)
        eventStore = RoomEventStore(database.eventDao())
    }

    @After
    fun close() = database.close()

    private fun manager(attempts: Int, updater: CasUpdater = CasUpdater(store, attempts)): SharedStateManager =
        SharedStateManager(store, updater, EventPublisher(eventStore, time), LiveStateHolder(store, taskStore), time)

    private fun aTask(id: String = "t1", plan: String = "a") =
        AgentTask(id, plan, null, "agent", "private goal text", TaskStatus.PENDING, 1, 1)

    @Test
    fun tenWritersTimesAHundredIncrementsLoseNothingInRoom() = runBlocking {
        val manager = manager(attempts = 10_000)
        val results = (1..10).map { writer ->
            async(Dispatchers.IO) {
                val access = manager.accessFor(StateAccessGrant(PLAN_A, "w$writer"))
                (1..100).map { access.update("counter", ::increment) }
            }
        }.awaitAll().flatten()
        assertTrue(results.all { it is AppResult.Success })
        val entry = store.read(PLAN_A, "counter").getOrNull()!!
        assertEquals(1000L, entry.value.jsonPrimitive.long)
        assertEquals(1000L, entry.version)
    }

    @Test
    fun withTheDefaultBoundTheCounterEqualsTheNumberOfSuccessfulUpdates() = runBlocking {
        val manager = manager(attempts = 10)
        val results = (1..10).map {
            async(Dispatchers.IO) {
                val access = manager.accessFor(StateAccessGrant(PLAN_A, "w$it"))
                (1..100).map { access.update("counter", ::increment) }
            }
        }.awaitAll().flatten()
        val stored = store.read(PLAN_A, "counter").getOrNull()?.value?.jsonPrimitive?.long ?: 0L
        assertEquals(results.count { it is AppResult.Success }.toLong(), stored)
    }

    @Test
    fun sixteenWritersCreatingTheSameKeyHaveExactlyOneWinner() = runBlocking {
        val outcomes = (1..16).map { writer ->
            async(Dispatchers.IO) { store.compareAndSet(PLAN_A, "k", 0, JsonPrimitive(writer), "w$writer", 1L) }
        }.awaitAll()
        assertEquals(1, outcomes.count { it.getOrNull() is CasResult.Ok })
        assertEquals(15, outcomes.count { it.getOrNull() is CasResult.Conflict })
        assertEquals(1L, store.read(PLAN_A, "k").getOrNull()!!.version)
    }

    @Test
    fun aStaleVersionIsAConflictCarryingTheCurrentEntry() = runBlocking {
        store.compareAndSet(PLAN_A, "k", 0, JsonPrimitive(1), "a", 1L)
        store.compareAndSet(PLAN_A, "k", 1, JsonPrimitive(2), "a", 2L)
        val stale = store.compareAndSet(PLAN_A, "k", 1, JsonPrimitive(99), "b", 3L).getOrNull() as CasResult.Conflict
        assertEquals(2L, stale.current!!.value.jsonPrimitive.long)
        assertEquals(2L, stale.current!!.version)
    }

    @Test
    fun valuesAreCiphertextInTheDatabaseAndTheyCannotBeMovedToAnotherKey() = runBlocking {
        store.compareAndSet(PLAN_A, "mine", 0, JsonPrimitive("private plan text"), "a", 1L)
        val row = database.sharedStateDao().find(PLAN_A.id, "mine")!!
        assertFalse("private" in row.encryptedValue)
        database.sharedStateDao().insertIfAbsent(row.copy(key = "moved"))
        assertTrue(store.read(PLAN_A, "moved") is AppResult.Failure)
        assertEquals("private plan text", store.read(PLAN_A, "mine").getOrNull()!!.value.jsonPrimitive.content)
    }

    @Test
    fun planStateIsIsolatedAndGlobalIsSharedReadOnly() = runBlocking {
        val manager = manager(10)
        manager.accessFor(StateAccessGrant(PLAN_A, "a")).update("secret") { JsonPrimitive("a-only") }
        manager.accessFor(StateAccessGrant(PLAN_A, "boss", globalWrite = true)).updateGlobal("mode") { JsonPrimitive("q") }
        val other = manager.accessFor(StateAccessGrant(PLAN_B, "b"))
        assertNull(other.read("secret").getOrNull())
        assertEquals("q", other.readGlobal("mode").getOrNull()!!.value.jsonPrimitive.content)
        assertTrue(other.updateGlobal("mode") { JsonPrimitive("loud") } is AppResult.Failure)
    }

    @Test
    fun aFailureMidTransactionLeavesNoPartialRows() = runBlocking {
        val result = runCatching {
            database.withTransaction {
                taskStore.upsert(aTask("tx"))
                RoomArtifactStore(database.artifactDao(), cipher)
                    .insert(AgentArtifact("art", "tx", "n", "text/plain", "c", 1))
                error("crash before commit")
            }
        }
        assertTrue(result.isFailure)
        assertNull(taskStore.find("tx").getOrNull())
        assertTrue(RoomArtifactStore(database.artifactDao(), cipher).byTask("tx").getOrNull()!!.isEmpty())
    }

    @Test
    fun tasksRoundTripWithTheGoalEncryptedAtRest() = runBlocking {
        taskStore.upsert(aTask("t1"))
        assertFalse("private" in database.taskDao().find("t1")!!.encryptedGoal)
        assertEquals("private goal text", taskStore.find("t1").getOrNull()!!.goal)
        taskStore.upsert(aTask("t1").copy(status = TaskStatus.SUCCEEDED))
        assertEquals(TaskStatus.SUCCEEDED, taskStore.find("t1").getOrNull()!!.status)
        assertEquals(mapOf(TaskStatus.SUCCEEDED to 1), taskStore.countsByStatus())
        assertEquals(listOf("t1"), taskStore.byPlan("a").getOrNull()!!.map { it.id })
        assertTrue(taskStore.byPlan("other").getOrNull()!!.isEmpty())
    }

    @Test
    fun artifactsRoundTripEncryptedAreRefusedWithoutATaskAndDieWithTheirTask() = runBlocking {
        val artifacts = RoomArtifactStore(database.artifactDao(), cipher)
        assertTrue(artifacts.insert(AgentArtifact("orphan", "nope", "n", "text/plain", "x", 1)) is AppResult.Failure)

        taskStore.upsert(aTask("t1"))
        assertTrue(artifacts.insert(AgentArtifact("a1", "t1", "summary", "text/plain", "private summary", 5)) is AppResult.Success)
        assertFalse("private" in database.artifactDao().byTask("t1").single().encryptedContent)
        assertEquals("private summary", artifacts.byTask("t1").getOrNull()!!.single().content)

        taskStore.delete("t1")
        assertTrue(artifacts.byTask("t1").getOrNull()!!.isEmpty())
    }

    @Test
    fun eventsKeepTheirOrderAndCarryNoValues() = runBlocking {
        val publisher = EventPublisher(eventStore, time)
        (1..20).map { async(Dispatchers.IO) { publisher.publish(DomainEvent.TaskAssigned("t$it", "agent")) } }.awaitAll()
        val sequences = eventStore.recent(100).map { it.sequence }
        assertEquals((20L downTo 1L).toList(), sequences)
        manager(10).accessFor(StateAccessGrant(PLAN_A, "w")).update("k") { JsonPrimitive("private text") }
        assertFalse(database.eventDao().recent(100).any { "private text" in it.payload })
        assertTrue(eventStore.recent(1).single().event is DomainEvent.StateUpdated)
    }

    @Test
    fun anEventTypeFromANewerVersionIsSkippedNotFatal() = runBlocking {
        database.eventDao().insert(EventEntity(atMillis = 1, type = "future.event", payload = "{}"))
        eventStore.append(DomainEvent.TaskAssigned("t", "a"), 2)
        assertEquals(1, eventStore.recent(10).size)
    }

    @Test
    fun theLiveViewIsRebuiltFromTheDatabaseAfterTheProcessRestarts(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("state-restart.db")
        var file = Room.databaseBuilder(context, EdgeAgentDatabase::class.java, "state-restart.db").build()
        val before = writeAndSnapshot(file)
        file.close() // the process "dies": nothing in memory survives

        file = Room.databaseBuilder(context, EdgeAgentDatabase::class.java, "state-restart.db").build()
        val restarted = LiveStateHolder(
            RoomSharedStateStore(file.sharedStateDao(), cipher),
            RoomTaskStore(file.taskDao(), cipher),
        )
        assertTrue(restarted.live.value.entries.isEmpty())
        restarted.rebuildFromPersistence()
        assertEquals(before.entries, restarted.live.value.entries)
        assertEquals(before.tasksByStatus, restarted.live.value.tasksByStatus)
        file.close()
        context.deleteDatabase("state-restart.db")
    }

    private suspend fun writeAndSnapshot(file: EdgeAgentDatabase) = run {
        val fileStore = RoomSharedStateStore(file.sharedStateDao(), cipher)
        val tasks = RoomTaskStore(file.taskDao(), cipher)
        val live = LiveStateHolder(fileStore, tasks)
        val manager = SharedStateManager(fileStore, CasUpdater(fileStore), EventPublisher(RoomEventStore(file.eventDao()), time), live, time)
        manager.accessFor(StateAccessGrant(PLAN_A, "w")).update("n", ::increment)
        manager.accessFor(StateAccessGrant(PLAN_B, "w")).update("n", ::increment)
        tasks.upsert(aTask("t9"))
        live.rebuildFromPersistence()
        live.live.value
    }
}
