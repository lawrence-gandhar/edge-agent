package com.personal.edgeagent.execution.resource

import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.domain.resource.ActiveWork
import com.personal.edgeagent.domain.resource.ResourceBudgets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/** Who is waiting for a plan: lower goes first. */
enum class PlanPriority { INTERACTIVE, USER_WORKFLOW, BACKGROUND }

/** Put in the coroutine context of whoever starts a plan to say how urgent it is. */
class PlanPriorityElement(val priority: PlanPriority) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<PlanPriorityElement>
}

/**
 * Decides which plans run, now and later. As many plans run at once as the budget allows agents; the rest wait,
 * what a person asked for before what runs by itself. While the phone is hot, low on battery or in battery saver,
 * background plans are held back until it recovers. [cancelAll] is what the Stop action uses.
 */
class AgentScheduler(
    private val budgets: ResourceBudgets,
    scope: CoroutineScope,
) : ActiveWork {
    private val gate = PriorityGate(budgets.budget.value.maxConcurrentAgents)
    private val running = MutableStateFlow(0)
    private val jobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    override val count: StateFlow<Int> = running

    init {
        scope.launch { budgets.budget.collect { gate.resize(it.maxConcurrentAgents) } }
    }

    suspend fun <T> run(priority: PlanPriority, block: suspend () -> T): T {
        val mine = Job(coroutineContext[Job])
        jobs += mine
        try {
            return withContext(mine) { admitted(priority, block) }
        } finally {
            jobs -= mine
            mine.cancel()
        }
    }

    private suspend fun <T> admitted(priority: PlanPriority, block: suspend () -> T): T {
        if (priority == PlanPriority.BACKGROUND) budgets.budget.first { it.allowBackgroundWork }
        return gate.run(priority.ordinal) { counted(block) }
    }

    private suspend fun <T> counted(block: suspend () -> T): T {
        running.update { it + 1 }
        try {
            return block()
        } finally {
            running.update { it - 1 }
        }
    }

    /** Stops every plan that is running or waiting. Each one records itself as cancelled. */
    fun cancelAll(reason: String = "Stopped") {
        jobs.toList().forEach { it.cancel(CancellationException(reason)) }
    }
}
