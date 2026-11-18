package com.personal.edgeagent.presentation.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.BatteryStatus
import com.personal.edgeagent.presentation.components.ListRow
import com.personal.edgeagent.presentation.connection.ConnectionChipRoute
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard
import com.personal.edgeagent.presentation.components.StatusChip
import com.personal.edgeagent.presentation.navigation.Destination
import com.personal.edgeagent.presentation.resources.ResourceCardRoute

const val DASHBOARD_TITLE = "Edge Agent"
const val LOCAL_ONLY_LABEL = "Local-only"

@Composable
fun DashboardRoute(onNavigate: (Destination) -> Unit, viewModel: DashboardViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    DashboardScreen(
        state = state,
        onNavigate = onNavigate,
        connectionChip = { ConnectionChipRoute() },
        commandBar = { CommandBarRoute(onOpenApprovals = { onNavigate(Destination.Approvals) }) },
        resources = { ResourceCardRoute() },
    )
}

@Composable
fun DashboardScreen(
    state: DashboardUiState,
    onNavigate: (Destination) -> Unit,
    connectionChip: @Composable () -> Unit = { StatusChip(text = LOCAL_ONLY_LABEL) },
    commandBar: @Composable () -> Unit = {},
    resources: @Composable () -> Unit = {},
) {
    ScreenScaffold(title = DASHBOARD_TITLE, onBack = null) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { connectionChip() }
            item { commandBar() }
            item { BatteryCard(state.battery) }
            item { resources() }
            item { Text(text = "Screens", style = MaterialTheme.typography.titleMedium) }
            // One lazy row per screen: navigation stays near the top and cheap to compose.
            items(Destination.reachableFromDashboard, key = { it.route }) { destination ->
                ListRow(
                    title = destination.title,
                    supporting = destination.summary,
                    onClick = { onNavigate(destination) },
                )
            }
            item { CapabilitiesCard(state) }
        }
    }
}

@Composable
private fun CapabilitiesCard(state: DashboardUiState) {
    SectionCard(title = "Capabilities") {
        Text("${state.availableCount} of ${state.capabilities.size} available")
        state.capabilities.forEach { ListRow(title = it.name, supporting = it.detail) }
    }
}

@Composable
private fun BatteryCard(battery: BatteryStatus?) {
    SectionCard(title = "Battery") {
        Text(batteryText(battery))
    }
}

internal fun batteryText(battery: BatteryStatus?): String = when {
    battery == null -> "Unavailable"
    battery.charging -> "${battery.percent}% (charging)"
    else -> "${battery.percent}%"
}
