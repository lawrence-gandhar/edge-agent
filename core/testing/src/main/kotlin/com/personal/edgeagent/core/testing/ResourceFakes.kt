package com.personal.edgeagent.core.testing

import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.resource.ResourceMonitor
import com.personal.edgeagent.domain.resource.ResourceSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A phone whose condition the test sets by hand. */
class FakeResourceMonitor(initial: ResourceSnapshot = ResourceSnapshot()) : ResourceMonitor {
    private val state = MutableStateFlow(initial)

    override val snapshot: StateFlow<ResourceSnapshot> = state

    fun set(snapshot: ResourceSnapshot) {
        state.value = snapshot
    }
}

/** A budget the test sets by hand. */
class FakeResourceBudgets(initial: ResourceBudget = FULL) : ResourceBudgets {
    private val state = MutableStateFlow(initial)

    override val budget: StateFlow<ResourceBudget> = state

    fun set(budget: ResourceBudget) {
        state.value = budget
    }

    companion object {
        val FULL = ResourceBudget(maxConcurrentAgents = 4, maxConcurrentInference = 1)
    }
}
