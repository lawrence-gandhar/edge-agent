package com.personal.edgeagent.tools

import android.util.Log
import com.personal.edgeagent.domain.agent.ExecutionLimits
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.execution.mock.MockPlans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

private const val TAG = "EngineBenchmark"
private const val RUNS = 5
private const val NODES = 10
private const val CANCEL_AFTER_MILLIS = 300L
private const val SANE_LIMIT_MILLIS = 5_000L

private fun id(prefix: String) = prefix + "-" + UUID.randomUUID().toString().take(8)

/**
 * The Phase 5 baseline on the device it runs on: what the engine itself costs (task rows and events are written
 * to the real encrypted Room database for every step), how much parallelism saves, and how fast a cancel lands.
 * Numbers go to logcat (tag EngineBenchmark); the only assertions are that nothing is absurdly slow.
 */
class EngineBenchmarkTest {
    private val engine = tools().executionEngine()

    private fun median(values: List<Long>): Long = values.sorted()[values.size / 2]

    private fun instant(count: Int) = ExecutionPlan(
        id("bench"),
        (1..count).map { PlanNode("n$it", "fast", params = JsonObject(mapOf("delayMillis" to JsonPrimitive(0)))) },
        ExecutionLimits(maxConcurrentAgents = 4),
    )

    @Test
    fun theEnginesOwnCostPerStepIsSmall() = runBlocking {
        engine.run(instant(NODES)) // warm up: first run pays for class loading and the database
        val perRun = (1..RUNS).map {
            val started = System.nanoTime()
            val result = engine.run(instant(NODES))
            assertEquals(PlanStatus.SUCCESS, result.status)
            (System.nanoTime() - started) / NANOS_PER_MILLI
        }
        val perStep = median(perRun).toDouble() / NODES
        val about = "%.1f".format(perStep)
        Log.i(TAG, "overhead: median $NODES zero-length steps took ${median(perRun)} ms, about $about ms per step")
        assertTrue(median(perRun) < SANE_LIMIT_MILLIS)
    }

    @Test
    fun runningThreeOneSecondStepsTogetherBeatsRunningThemOneAfterAnother() = runBlocking {
        val together = timed { engine.run(MockPlans.parallel(id("par"))) }
        val oneAfterAnother = timed { engine.run(chainOfThree()) }
        Log.i(TAG, "parallel: 3 x 1000 ms together took $together ms; one after another took $oneAfterAnother ms")
        assertTrue(together < oneAfterAnother)
    }

    @Test
    fun aCancelReachesEveryRunningStepQuickly() = runBlocking {
        val plan = ExecutionPlan(id("cancel"), (1..3).map { PlanNode("h$it", "hang") })
        val job = launch(Dispatchers.Default) { engine.run(plan) }
        delay(CANCEL_AFTER_MILLIS)
        val latency = timed { job.cancelAndJoin() }
        Log.i(TAG, "cancel: three hanging steps stopped and recorded in $latency ms")
        assertTrue(latency < SANE_LIMIT_MILLIS)
    }

    private fun chainOfThree() = ExecutionPlan(
        id("seq"),
        listOf("s1", "s2", "s3").mapIndexed { index, name ->
            PlanNode(
                name, "fast",
                dependsOn = if (index == 0) emptySet() else setOf("s$index"),
                params = JsonObject(mapOf("delayMillis" to JsonPrimitive(MockPlans.PARALLEL_DELAY_MILLIS))),
            )
        },
    )

    private suspend fun timed(block: suspend () -> Unit): Long {
        val started = System.nanoTime()
        block()
        return (System.nanoTime() - started) / NANOS_PER_MILLI
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
