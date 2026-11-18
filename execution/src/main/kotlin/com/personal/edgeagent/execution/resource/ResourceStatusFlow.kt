package com.personal.edgeagent.execution.resource

import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.resource.ResourceMonitor
import com.personal.edgeagent.domain.resource.ResourceStatus
import com.personal.edgeagent.domain.resource.ResourceStatusSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** The phone's condition beside what it allows: one stream for the Dashboard. */
class ResourceStatusFlow(
    monitor: ResourceMonitor,
    budgets: ResourceBudgets,
    scope: CoroutineScope,
) : ResourceStatusSource {
    override val status: StateFlow<ResourceStatus> = combine(monitor.snapshot, budgets.budget, ::ResourceStatus)
        .stateIn(scope, SharingStarted.Eagerly, ResourceStatus(monitor.snapshot.value, budgets.budget.value))
}
