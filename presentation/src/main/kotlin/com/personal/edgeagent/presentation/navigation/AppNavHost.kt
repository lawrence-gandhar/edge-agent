package com.personal.edgeagent.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.personal.edgeagent.presentation.agents.AgentsRoute
import com.personal.edgeagent.presentation.approvals.ApprovalsRoute
import com.personal.edgeagent.presentation.callassistant.CallAssistantRoute
import com.personal.edgeagent.presentation.dashboard.DashboardRoute
import com.personal.edgeagent.presentation.enginedemo.EngineDemoRoute
import com.personal.edgeagent.presentation.logs.LogsRoute
import com.personal.edgeagent.presentation.memory.MemoryRoute
import com.personal.edgeagent.presentation.models.ModelsRoute
import com.personal.edgeagent.presentation.voice.VoiceModelsRoute
import com.personal.edgeagent.presentation.monitor.MonitorRoute
import com.personal.edgeagent.presentation.permissions.PermissionsRoute
import com.personal.edgeagent.presentation.privacy.PrivacyRoute
import com.personal.edgeagent.presentation.settings.SettingsRoute
import com.personal.edgeagent.presentation.statelab.StateLabRoute
import com.personal.edgeagent.presentation.tooltesting.ToolTestingRoute
import com.personal.edgeagent.presentation.workflows.WorkflowsRoute

@Composable
fun AppNavHost(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
    routeRequest: RouteRequest? = null,
) {
    val goBack: () -> Unit = { navController.popBackStack() }
    // A notification can open the app straight on a screen (the Approval Centre).
    LaunchedEffect(routeRequest) { routeRequest?.let { openRoute(navController, it.route) } }
    NavHost(navController = navController, startDestination = Destination.start.route, modifier = modifier) {
        composable(Destination.Dashboard.route) {
            DashboardRoute(onNavigate = { navController.navigate(it.route) })
        }
        composable(Destination.Permissions.route) { PermissionsRoute(onBack = goBack) }
        composable(Destination.Settings.route) { SettingsRoute(onBack = goBack) }
        composable(Destination.Approvals.route) { ApprovalsRoute(onBack = goBack) }
        composable(Destination.StateLab.route) { StateLabRoute(onBack = goBack) }
        composable(Destination.Monitor.route) { MonitorRoute(onBack = goBack) }
        composable(Destination.Models.route) { ModelsRoute(onBack = goBack) }
        composable(Destination.VoiceModels.route) { VoiceModelsRoute(onBack = goBack) }
        composable(Destination.CallAssistant.route) { CallAssistantRoute(onBack = goBack) }
        composable(Destination.Agents.route) { AgentsRoute(onBack = goBack) }
        composable(Destination.Memory.route) { MemoryRoute(onBack = goBack) }
        composable(Destination.Workflows.route) { WorkflowsRoute(onBack = goBack) }
        composable(Destination.EngineDemo.route) {
            EngineDemoRoute(onBack = goBack, onOpenMonitor = { navController.navigate(Destination.Monitor.route) })
        }
        composable(Destination.ToolTesting.route) {
            ToolTestingRoute(onBack = goBack, onOpenApprovals = { navController.navigate(Destination.Approvals.route) })
        }
        composable(Destination.Logs.route) { LogsRoute(onBack = goBack) }
        composable(Destination.Privacy.route) { PrivacyRoute(onBack = goBack) }
    }
}

/** The Dashboard is the bottom of the stack, so asking for it goes back to it instead of stacking a second one. */
private fun openRoute(navController: NavHostController, route: String) {
    if (route == Destination.Dashboard.route) {
        navController.popBackStack(route, inclusive = false)
    } else {
        navController.navigate(route)
    }
}
