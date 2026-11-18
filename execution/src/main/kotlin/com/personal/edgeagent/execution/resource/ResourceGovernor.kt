package com.personal.edgeagent.execution.resource

import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.resource.ResourceMonitor
import com.personal.edgeagent.domain.resource.UserLimits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Turns the phone's condition and the person's limits into the budget everything else obeys. Event-driven. */
class ResourceGovernor(
    monitor: ResourceMonitor,
    limits: Flow<UserLimits>,
    scope: CoroutineScope,
) : ResourceBudgets {
    override val budget: StateFlow<ResourceBudget> = combine(monitor.snapshot, limits, ResourcePolicy::budgetFor)
        .stateIn(scope, SharingStarted.Eagerly, ResourcePolicy.budgetFor(monitor.snapshot.value, UserLimits()))
}
