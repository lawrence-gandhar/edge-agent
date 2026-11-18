package com.personal.edgeagent.execution.mock

import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.ScenarioId
import com.personal.edgeagent.domain.agent.ScenarioReport
import kotlinx.serialization.json.JsonPrimitive

private const val SLACK_MILLIS = 50L
private const val PARALLEL_NODES = 3
private const val WATCH_NODES = 5

/** One thing a scenario has to prove, with what was actually seen. */
data class Check(val label: String, val ok: Boolean, val seen: String)

/** Decides whether a scenario passed. Pure: it only looks at the result, the probe and the final counter. */
class ScenarioJudge(private val probe: ConcurrencyProbe) {
    fun judge(scenario: ScenarioId, result: PlanResult, counter: Long?, wallMillis: Long): ScenarioReport {
        val checks = checksFor(scenario, result, counter, wallMillis)
        val failed = checks.count { !it.ok }
        val summary = if (failed == 0) "All ${checks.size} checks passed" else "$failed of ${checks.size} checks failed"
        val lines = checks.map { (if (it.ok) "PASS " else "FAIL ") + it.label + " (" + it.seen + ")" }
        return ScenarioReport(scenario, failed == 0, summary, lines, wallMillis)
    }

    private fun checksFor(scenario: ScenarioId, result: PlanResult, counter: Long?, wall: Long): List<Check> =
        when (scenario) {
            ScenarioId.PARALLEL -> parallel(result, wall)
            ScenarioId.CHAIN -> chain(result)
            ScenarioId.HYBRID -> hybrid(result)
            ScenarioId.FAILURE_ISOLATION -> failureIsolation(result)
            ScenarioId.SHARED_STATE -> sharedState(result, counter)
            ScenarioId.WATCH -> watch(result)
        }

    private fun parallel(result: PlanResult, wallMillis: Long): List<Check> {
        val step = MockPlans.PARALLEL_DELAY_MILLIS
        val spans = probe.intervals.values.toList()
        val overlap = spans.size == PARALLEL_NODES && spans.maxOf { it.startMillis } < spans.minOf { it.endMillis }
        val outputs = result.nodes.values.count { it.output != null }
        return listOf(
            statusCheck(result, PlanStatus.SUCCESS),
            Check("three outputs", outputs == PARALLEL_NODES, "$outputs outputs"),
            Check("all three ran at once", overlap && probe.maxObserved == PARALLEL_NODES, "peak ${probe.maxObserved}"),
            Check("took about one step, not three", wallMillis < step * 2, "$wallMillis ms for steps of $step ms"),
        )
    }

    private fun chain(result: PlanResult): List<Check> = listOf(
        statusCheck(result, PlanStatus.SUCCESS),
        Check("last output is the exact chain", textOf(result, "c") == MockPlans.CHAIN_RESULT, seen(result, "c")),
        Check("never more than one at a time", probe.maxObserved == 1, "peak ${probe.maxObserved}"),
    )

    private fun hybrid(result: PlanResult): List<Check> {
        val spans = probe.intervals
        val mergeStart = spans["m"]?.startMillis ?: Long.MAX_VALUE
        val branchesEnd = maxOf(spans["a2"]?.endMillis ?: Long.MAX_VALUE, spans["b1"]?.endMillis ?: Long.MAX_VALUE)
        return listOf(
            statusCheck(result, PlanStatus.SUCCESS),
            Check("merge got both branches", textOf(result, "m") == MockPlans.HYBRID_RESULT, seen(result, "m")),
            Check("merge waited for both", mergeStart + SLACK_MILLIS >= branchesEnd, "$mergeStart vs $branchesEnd"),
        )
    }

    private fun failureIsolation(result: PlanResult): List<Check> = listOf(
        statusCheck(result, PlanStatus.PARTIAL_SUCCESS),
        statusOf("a failed", result, "a", NodeStatus.FAILED),
        statusOf("sibling b succeeded", result, "b", NodeStatus.SUCCEEDED),
        statusOf("sibling c succeeded", result, "c", NodeStatus.SUCCEEDED),
        statusOf("d was skipped", result, "d", NodeStatus.SKIPPED),
    )

    private fun watch(result: PlanResult): List<Check> = listOf(
        statusCheck(result, PlanStatus.SUCCESS),
        Check("five steps finished", succeeded(result) == WATCH_NODES, "${result.nodes.size} nodes"),
        Check("the side step ran beside the chain", probe.maxObserved >= 2, "peak ${probe.maxObserved}"),
    )

    private fun sharedState(result: PlanResult, counter: Long?): List<Check> {
        val expected = (MockPlans.WRITERS * MockPlans.INCREMENTS_EACH).toLong()
        return listOf(
            statusCheck(result, PlanStatus.SUCCESS),
            Check("counter is exactly $expected", counter == expected, "stored $counter"),
        )
    }
}

private fun succeeded(result: PlanResult) = result.nodes.values.count { it.status == NodeStatus.SUCCEEDED }

private fun statusCheck(result: PlanResult, expected: PlanStatus) =
    Check("plan is $expected", result.status == expected, result.status.name)

private fun statusOf(label: String, result: PlanResult, node: String, expected: NodeStatus) =
    Check(label, result.nodes[node]?.status == expected, result.nodes[node]?.status?.name ?: "missing")

private fun seen(result: PlanResult, node: String): String = textOf(result, node).orEmpty()

private fun textOf(result: PlanResult, node: String): String? =
    (result.nodes[node]?.output?.get("text") as? JsonPrimitive)?.content
