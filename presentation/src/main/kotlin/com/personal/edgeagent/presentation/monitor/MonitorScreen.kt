package com.personal.edgeagent.presentation.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.NodeView
import com.personal.edgeagent.domain.agent.PlanRunView
import com.personal.edgeagent.presentation.components.EmptyState
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

const val MONITOR_EMPTY_TITLE = "No plan has run yet"
const val MONITOR_LIST_TAG = "monitor-list"
private const val INDENT_DP = 16

@Composable
fun MonitorRoute(onBack: () -> Unit, viewModel: MonitorViewModel = hiltViewModel()) {
    val run = viewModel.run.collectAsStateWithLifecycle().value
    MonitorScreen(run, onBack)
}

@Composable
fun MonitorScreen(run: PlanRunView?, onBack: () -> Unit) {
    ScreenScaffold(title = "Execution Monitor", onBack = onBack) { padding ->
        if (run == null) {
            EmptyState(
                title = MONITOR_EMPTY_TITLE,
                message = "Run a scenario from the Engine Demo and watch its steps here.",
                modifier = Modifier.padding(padding),
            )
        } else {
            RunDetails(run, Modifier.padding(padding))
        }
    }
}

@Composable
private fun RunDetails(run: PlanRunView, modifier: Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp).testTag(MONITOR_LIST_TAG),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Summary(run) }
        items(run.nodes, key = { it.taskId }) { NodeRow(it) }
    }
}

@Composable
private fun Summary(run: PlanRunView) {
    SectionCard(title = "Plan ${run.planId}") {
        Text(planStatusText(run))
        Text(countsText(run.nodes))
    }
}

@Composable
private fun NodeRow(node: NodeView) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = (node.depth * INDENT_DP).dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("${node.nodeId}  ${node.agentId}", style = MaterialTheme.typography.titleSmall)
        Text(nodeStatusText(node), color = statusColor(node.status))
        dependencyText(node)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        node.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Theme colours, so light and dark both stay readable; the status name is always printed as well. */
@Composable
private fun statusColor(status: NodeStatus): Color = when (status) {
    NodeStatus.SUCCEEDED -> MaterialTheme.colorScheme.primary
    NodeStatus.FAILED, NodeStatus.TIMED_OUT -> MaterialTheme.colorScheme.error
    NodeStatus.RUNNING -> MaterialTheme.colorScheme.tertiary
    NodeStatus.SKIPPED, NodeStatus.CANCELLED -> MaterialTheme.colorScheme.outline
    NodeStatus.PENDING -> MaterialTheme.colorScheme.secondary
}
