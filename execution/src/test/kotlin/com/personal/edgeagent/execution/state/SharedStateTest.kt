package com.personal.edgeagent.execution.state

import app.cash.turbine.test
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.InMemoryEventStore
import com.personal.edgeagent.core.testing.InMemorySharedStateStore
import com.personal.edgeagent.core.testing.InMemoryTaskStore
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.CasResult
import com.personal.edgeagent.domain.state.DomainEvent
import com.personal.edgeagent.domain.state.LiveState
import com.personal.edgeagent.domain.state.SharedStateStore
import com.personal.edgeagent.domain.state.StateAccessGrant
import com.personal.edgeagent.domain.state.StateEntry
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.domain.state.TaskStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val PLAN_A = StateScope.Plan("a")
private val PLAN_B = StateScope.Plan("b")

private fun increment(current: JsonElement?): JsonElement = JsonPrimitive((current?.jsonPrimitive?.long ?: 0L) + 1)

private class Fixture(attempts: Int = DEFAULT_CAS_ATTEMPTS, val store: SharedStateStore = InMemorySharedStateStore()) {
    val time = FakeTimeProvider()
    val tasks = InMemoryTaskStore()
    val eventStore = InMemoryEventStore()
    val updater = CasUpdater(store, attempts)
    val events = EventPublisher(eventStore, time)
    val live = LiveStateHolder(store, tasks)
    val manager = SharedStateManager(store, updater, events, live, time)

    fun access(scope: StateScope = PLAN_A, agent: String = "agent", globalWrite: Boolean = false) =
        manager.accessFor(StateAccessGrant(scope, agent, globalWrite))
}

class SharedStateTest {
    @Test
    fun aNewKeyStartsAtVersionOneAndEachChangeAddsOne() = runTest {
        val access = Fixture().access()
        assertNull(access.read("k").getOrNull())
        assertEquals(1L, access.update("k", ::increment).getOrNull()!!.version)
        assertEquals(2L, access.update("k", ::increment).getOrNull()!!.version)
        assertEquals(2L, access.read("k").getOrNull()!!.value.jsonPrimitive.long)
    }

    @Test
    fun compareAndSetSucceedsOnlyAtTheExpectedVersion() = runTest {
        val access = Fixture().access()
        assertTrue(access.compareAndSet("k", 0, JsonPrimitive(1)).getOrNull() is CasResult.Ok)
        val stale = access.compareAndSet("k", 0, JsonPrimitive(99)).getOrNull() as CasResult.Conflict
        assertEquals(1L, stale.current!!.version)
        assertTrue(access.compareAndSet("k", 1, JsonPrimitive(2)).getOrNull() is CasResult.Ok)
        assertEquals(2L, access.read("k").getOrNull()!!.value.jsonPrimitive.long)
    }

    @Test
    fun aConflictOnAMissingKeyReportsNoCurrentEntry() = runTest {
        val access = Fixture().access()
        val conflict = access.compareAndSet("k", 5, JsonPrimitive(1)).getOrNull() as CasResult.Conflict
        assertNull(conflict.current)
    }

    @Test
    fun tenWritersTimesAHundredIncrementsLoseNothing() = runBlocking(Dispatchers.Default) {
        val fixture = Fixture(attempts = 10_000)
        val results = (1..10).map { writer ->
            async {
                val access = fixture.access(agent = "w$writer")
                (1..100).map { access.update("counter", ::increment) }
            }
        }.awaitAll().flatten()
        assertTrue(results.all { it is AppResult.Success })
        val entry = fixture.access().read("counter").getOrNull()!!
        assertEquals(1000L, entry.value.jsonPrimitive.long)
        assertEquals(1000L, entry.version)
    }

    @Test
    fun withTheDefaultBoundNothingIsLostEvenIfSomeWritersGiveUp() = runBlocking(Dispatchers.Default) {
        val fixture = Fixture()
        val results = (1..10).map { async { val a = fixture.access(); (1..100).map { a.update("c", ::increment) } } }
            .awaitAll().flatten()
        val succeeded = results.count { it is AppResult.Success }
        val gaveUp = results.filter { it is AppResult.Failure }
        assertTrue(gaveUp.all { it.errorOrNull() is AppError.StateContention })
        assertEquals(succeeded.toLong(), fixture.access().read("c").getOrNull()?.value?.jsonPrimitive?.long ?: 0L)
    }

    @Test
    fun aLostRaceIsRetriedWithTheCurrentValueNotTheStaleOne() = runTest {
        val fixture = Fixture()
        val access = fixture.access()
        access.update("k", ::increment)
        var firstTransform = true
        val result = access.update("k") { current ->
            if (firstTransform) {
                firstTransform = false
                runBlocking { fixture.access(agent = "rival").update("k", ::increment) }
            }
            increment(current)
        }
        // The rival won (value 2); our first attempt (based on 1) lost, retried on 2 and committed 3.
        assertEquals(3L, result.getOrNull()!!.value.jsonPrimitive.long)
        assertEquals(1, fixture.updater.conflicts)
    }

    @Test
    fun givingUpIsReportedAsContentionNotAsASilentLoss() = runTest {
        val alwaysLoses = object : SharedStateStore by InMemorySharedStateStore() {
            override suspend fun compareAndSet(
                scope: StateScope,
                key: String,
                expectedVersion: Long,
                value: JsonElement,
                updatedBy: String,
                nowMillis: Long,
            ): AppResult<CasResult> = AppResult.Success(CasResult.Conflict(null))
        }
        val fixture = Fixture(attempts = 3, store = alwaysLoses)
        val error = fixture.access().update("k", ::increment).errorOrNull()
        assertTrue(error is AppError.StateContention)
        assertEquals(3, fixture.updater.conflicts)
    }

    @Test
    fun aStoreFailureIsReturnedAtOnceWithoutRetrying() = runTest {
        val store = InMemorySharedStateStore().apply { failNextWrite = true }
        val fixture = Fixture(store = store)
        assertTrue(fixture.access().update("k", ::increment).errorOrNull() is AppError.Unavailable)
        assertEquals(0, fixture.updater.conflicts)
    }

    @Test
    fun onePlanCannotSeeAnotherPlansState() = runTest {
        val fixture = Fixture()
        fixture.access(PLAN_A).update("secret") { JsonPrimitive("a-only") }
        assertNull(fixture.access(PLAN_B).read("secret").getOrNull())
        assertNull(fixture.access(PLAN_B).readGlobal("secret").getOrNull())
        assertEquals("a-only", fixture.access(PLAN_A).read("secret").getOrNull()!!.value.jsonPrimitive.content)
    }

    @Test
    fun sameKeyInTwoPlansNeverCollides() = runTest {
        val fixture = Fixture()
        fixture.access(PLAN_A).update("n", ::increment)
        fixture.access(PLAN_A).update("n", ::increment)
        fixture.access(PLAN_B).update("n", ::increment)
        assertEquals(2L, fixture.access(PLAN_A).read("n").getOrNull()!!.version)
        assertEquals(1L, fixture.access(PLAN_B).read("n").getOrNull()!!.version)
    }

    @Test
    fun globalStateIsReadableByEveryoneButWritableOnlyWithTheGrant() = runTest {
        val fixture = Fixture()
        val writer = fixture.access(PLAN_A, "boss", globalWrite = true)
        assertTrue(writer.updateGlobal("mode") { JsonPrimitive("quiet") } is AppResult.Success)
        val reader = fixture.access(PLAN_B, "worker")
        assertEquals("quiet", reader.readGlobal("mode").getOrNull()!!.value.jsonPrimitive.content)
        assertTrue(reader.updateGlobal("mode") { JsonPrimitive("loud") }.errorOrNull() is AppError.Blocked)
        assertEquals("quiet", reader.readGlobal("mode").getOrNull()!!.value.jsonPrimitive.content)
    }

    @Test
    fun aCommitUpdatesTheLiveViewAndRecordsWhoChangedIt() = runTest {
        val fixture = Fixture()
        fixture.live.live.test {
            assertTrue(awaitItem().entries.isEmpty())
            fixture.access(agent = "writer-1").update("k") { JsonPrimitive("v") }
            val entry = awaitItem().entry(PLAN_A, "k")!!
            assertEquals("v", entry.value.jsonPrimitive.content)
            assertEquals("writer-1", entry.updatedBy)
        }
    }

    @Test
    fun aFailedWriteNeverReachesTheLiveViewOrTheEventStream() = runTest {
        val store = InMemorySharedStateStore()
        val fixture = Fixture(store = store)
        store.failNextWrite = true
        fixture.access().update("k") { JsonPrimitive("never stored") }
        assertTrue(fixture.live.live.value.entries.isEmpty())
        assertTrue(fixture.eventStore.recent(10).isEmpty())
        assertNull(fixture.access().read("k").getOrNull())
    }

    @Test
    fun theLiveViewNeverMovesBackToAnOlderVersion() = runTest {
        val fixture = Fixture()
        val newer = StateEntry(PLAN_A, "k", JsonPrimitive(2), 2, "a", 2)
        val older = StateEntry(PLAN_A, "k", JsonPrimitive(1), 1, "a", 1)
        fixture.live.apply(newer)
        fixture.live.apply(older)
        assertEquals(2L, fixture.live.live.value.entry(PLAN_A, "k")!!.version)
    }

    @Test
    fun rebuildingFromPersistenceGivesTheSameViewAsTheOneThatWasLive() = runTest {
        val fixture = Fixture()
        fixture.access(PLAN_A).update("x", ::increment)
        fixture.access(PLAN_B).update("y", ::increment)
        fixture.tasks.upsert(AgentTask("t1", "a", null, "agent", "goal", TaskStatus.RUNNING, 1, 1))
        val before = fixture.live.live.value
        val restarted = LiveStateHolder(fixture.store, fixture.tasks)
        assertTrue(restarted.live.value.entries.isEmpty())
        restarted.rebuildFromPersistence()
        assertEquals(before.entries, restarted.live.value.entries)
        assertEquals(mapOf(TaskStatus.RUNNING to 1), restarted.live.value.tasksByStatus)
    }

    @Test
    fun aFailedRebuildKeepsWhatWasShown() = runTest {
        val broken = object : SharedStateStore by InMemorySharedStateStore() {
            override suspend fun all(): AppResult<List<StateEntry>> = AppResult.Failure(AppError.Unavailable("db"))
        }
        val holder = LiveStateHolder(broken, InMemoryTaskStore())
        val entry = StateEntry(PLAN_A, "k", JsonPrimitive(1), 1, "a", 1)
        holder.apply(entry)
        holder.rebuildFromPersistence()
        assertEquals(entry, holder.live.value.entry(PLAN_A, "k"))
    }

    @Test
    fun stateUpdatedEventsCarryNoValues() = runTest {
        val fixture = Fixture()
        fixture.access(agent = "w").update("k") { JsonPrimitive("private text") }
        val stored = fixture.eventStore.recent(5).single()
        assertEquals(DomainEvent.StateUpdated("plan:a", "k", 1, "w"), stored.event)
        assertFalse("private text" in stored.event.payload().toString())
    }

    @Test
    fun eventsReachSubscribersInTheSameOrderAsTheTableUnderConcurrentPublishers() = runBlocking(Dispatchers.Default) {
        val fixture = Fixture()
        val received = mutableListOf<Long>()
        val collector = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            fixture.events.events.take(100).collect { received += it.sequence }
        }
        (1..10).map { w ->
            async { repeat(10) { fixture.events.publish(DomainEvent.TaskAssigned("t$w-$it", "a")) } }
        }.awaitAll()
        collector.await()
        assertEquals(received.sorted(), received)
        assertEquals((1L..100L).toList(), received)
        assertEquals(100, fixture.eventStore.recent(500).size)
    }

    @Test
    fun everyEventTypeSurvivesEncodingAndDecoding() {
        val events = listOf(
            DomainEvent.TaskAssigned("t", "a"), DomainEvent.TaskCompleted("t", "a", true),
            DomainEvent.StateUpdated("plan:x", "k", 3, "a"), DomainEvent.ApprovalRequested("ap", "ui.click"),
            DomainEvent.ApprovalResolved("ap", "APPROVED"), DomainEvent.ExecutionFailed("t", "boom"),
        )
        events.forEach {
            assertEquals(it, com.personal.edgeagent.domain.state.DomainEventCodec.decode(it.type, it.payload()))
        }
        assertNull(com.personal.edgeagent.domain.state.DomainEventCodec.decode("future.event", events[0].payload()))
    }

    @Test
    fun scopeIdsAreStableAndDistinct() {
        assertEquals("plan:p1", StateScope.Plan("p1").id)
        assertEquals("workflow:w1", StateScope.Workflow("w1").id)
        assertEquals("global", StateScope.Global.id)
        assertFalse(LiveState().entries.containsKey("anything"))
        assertNotNull(LiveState.liveKey(PLAN_A, "k"))
    }
}
