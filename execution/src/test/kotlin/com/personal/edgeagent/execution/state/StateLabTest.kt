package com.personal.edgeagent.execution.state

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.InMemoryEventStore
import com.personal.edgeagent.core.testing.InMemorySharedStateStore
import com.personal.edgeagent.core.testing.InMemoryTaskStore
import com.personal.edgeagent.core.testing.TestDispatcherProvider
import com.personal.edgeagent.domain.state.StateScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StateLabTest {
    private val store = InMemorySharedStateStore()
    private val time = FakeTimeProvider()
    private val updater = CasUpdater(store, maxAttempts = 10_000)
    private val live = LiveStateHolder(store, InMemoryTaskStore())
    private val manager = SharedStateManager(store, updater, EventPublisher(InMemoryEventStore(), time), live, time)
    private val dispatchers = TestDispatcherProvider(Dispatchers.Default)
    private val lab = StateLabSimulation(manager, updater, dispatchers, time, FakeIdGenerator("run"))

    @Test
    fun simulatedAgentsLoseNoUpdates() = runBlocking {
        val report = lab.run(writers = 10, incrementsEach = 100).getOrNull()!!
        assertEquals(1000L, report.expected)
        assertEquals(1000L, report.actual)
        assertEquals(1000, report.succeeded)
        assertEquals(0, report.gaveUp)
        assertTrue(report.consistent)
    }

    @Test
    fun theReportIsSavedAsStateSoItSurvivesARestart() = runBlocking {
        lab.run(writers = 3, incrementsEach = 20)
        val saved = live.live.value.entry(StateScope.Plan(LAB_PLAN), LAB_LAST_REPORT_KEY)!!.value.jsonObject
        assertEquals(60, saved.getValue("expected").jsonPrimitive.content.toInt())
        assertTrue(saved.getValue("consistent").jsonPrimitive.boolean)
    }

    @Test
    fun everyRunUsesItsOwnCounter() = runBlocking {
        val first = lab.run(2, 5).getOrNull()!!
        val second = lab.run(2, 5).getOrNull()!!
        assertEquals(10L, first.actual)
        assertEquals(10L, second.actual)
    }

    @Test
    fun absurdSizesAreRejected() = runBlocking {
        assertTrue(lab.run(0, 10).errorOrNull() is AppError.InvalidArgument)
        assertTrue(lab.run(10, 0).errorOrNull() is AppError.InvalidArgument)
        assertTrue(lab.run(MAX_LAB_WRITERS + 1, 1).errorOrNull() is AppError.InvalidArgument)
        assertTrue(lab.run(1, MAX_LAB_INCREMENTS + 1).errorOrNull() is AppError.InvalidArgument)
    }
}
