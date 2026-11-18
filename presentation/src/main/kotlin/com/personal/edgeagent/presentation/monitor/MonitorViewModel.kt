package com.personal.edgeagent.presentation.monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.agent.ExecutionMonitor
import com.personal.edgeagent.domain.agent.NodeView
import com.personal.edgeagent.domain.agent.PlanRunView
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

@HiltViewModel
class MonitorViewModel @Inject constructor(monitor: ExecutionMonitor) : ViewModel() {
    val run: StateFlow<PlanRunView?> = monitor.current.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        monitor.current.value,
    )
}

/** "Running" while open, otherwise how the plan ended. */
fun planStatusText(run: PlanRunView): String =
    if (run.finished) "Finished: ${run.status?.name ?: "UNKNOWN"}" else "Running"

/** One line counting the steps by outcome, e.g. "5 steps: 3 SUCCEEDED, 1 RUNNING, 1 PENDING". */
fun countsText(nodes: List<NodeView>): String {
    val parts = nodes.groupingBy { it.status }.eachCount().entries
        .sortedBy { it.key.ordinal }
        .joinToString(", ") { "${it.value} ${it.key.name}" }
    return "${nodes.size} steps: $parts"
}

/** The status with its attempt count and duration once known, e.g. "SUCCEEDED, 2 attempts, 1200 ms". */
fun nodeStatusText(node: NodeView): String {
    val attempts = if (node.attempts > 1) ", ${node.attempts} attempts" else ""
    val took = node.durationMillis?.let { ", $it ms" } ?: ""
    return node.status.name + attempts + took
}

fun dependencyText(node: NodeView): String? =
    node.dependsOn.takeIf { it.isNotEmpty() }?.sorted()?.joinToString(", ", prefix = "after ")
