package com.personal.edgeagent.presentation.statelab

import app.cash.turbine.test
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.testing.FakeLiveStateSource
import com.personal.edgeagent.core.testing.FakeStateLab
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.state.LiveState
import com.personal.edgeagent.domain.state.StateEntry
import com.personal.edgeagent.domain.state.StateLabReport
import com.personal.edgeagent.domain.state.StateScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private fun savedEntry(consistent: Boolean = true) = StateEntry(
    scope = StateScope.Plan("state-lab"),
    key = "last-report",
    value = buildJsonObject {
        put("writers", 10)
        put("incrementsEach", 100)
        put("expected", 1000)
        put("actual", 1000)
        put("succeeded", 1000)
        put("gaveUp", 0)
        put("conflicts", 42)
        put("durationMillis", 350)
        put("consistent", consistent)
    },
    version = 1,
    updatedBy = "lab",
    updatedAtMillis = 1,
)

private fun liveWith(entry: StateEntry) =
    LiveState(entries = mapOf(LiveState.liveKey(entry.scope, entry.key) to entry))

class StateLabTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val lab = FakeStateLab()
    private val source = FakeLiveStateSource()

    private fun viewModel() = StateLabViewModel(lab, source)

    private fun report() = StateLabReport(10, 100, 1000, 1000, 1000, 0, 42, 350)

    @Test
    fun theSavedRunIsReadFromTheLiveStateSoItSurvivesARestart() {
        assertNull(savedRunOf(LiveState()))
        val live = liveWith(savedEntry())
        val saved = savedRunOf(live)!!
        assertEquals(1000L, saved.actual)
        assertEquals(42, saved.conflicts)
        assertTrue(saved.consistent)
    }

    @Test
    fun anInconsistentRunIsReportedAsSuch() {
        val live = liveWith(savedEntry(false))
        assertEquals(false, savedRunOf(live)!!.consistent)
    }

    @Test
    fun runningPassesTheTypedNumbersToTheLab() = runTest(mainRule.dispatcher) {
        lab.result = AppResult.Success(report())
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.setWriters("4")
            viewModel.setIncrements("25")
            viewModel.run()
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf(4 to 25), lab.runs)
    }

    @Test
    fun aTypoIsExplainedAndNothingRuns() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.setWriters("ten")
            viewModel.run()
            var latest = awaitItem()
            while (latest.message == null) latest = awaitItem()
            assertEquals("Writers and increments must be whole numbers", latest.message)
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(lab.runs.isEmpty())
    }

    @Test
    fun aRefusedRunShowsTheReasonAndStopsRunning() = runTest(mainRule.dispatcher) {
        lab.result = AppResult.Failure(AppError.InvalidArgument("Use 1-50 writers"))
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.run()
            var latest = awaitItem()
            while (latest.message == null) latest = awaitItem()
            assertEquals("Use 1-50 writers", latest.message)
            assertEquals(false, latest.running)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun thePersistedEntryCountFollowsTheLiveState() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        viewModel.state.test {
            assertEquals(0, awaitItem().persistedEntries)
            source.set(LiveState(entries = mapOf("a" to savedEntry())))
            var latest = awaitItem()
            while (latest.persistedEntries == 0) latest = awaitItem()
            assertEquals(1, latest.persistedEntries)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
