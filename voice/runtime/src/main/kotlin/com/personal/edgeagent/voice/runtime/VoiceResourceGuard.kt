package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceBudgets
import com.personal.edgeagent.domain.voice.VoiceError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Applies the resource budget to voice, the way `ModelResourceGuard` does for the language model: when the phone is hot
 * or short of memory the speech model is given back and no new listening starts; otherwise one session may run. It
 * reacts to changes as they come and never looks on a timer. A session already running is never cut off by it.
 */
class VoiceResourceGuard(
    private val budgets: ResourceBudgets,
    private val gate: PriorityGate,
    private val unload: suspend () -> Unit,
    scope: CoroutineScope,
) {
    init {
        scope.launch { budgets.budget.collectLatest { apply(it) } }
    }

    /** Why listening must not start now, or null when it may. */
    fun refusal(): VoiceError? = if (budgets.budget.value.allowModelLoad) null else VoiceError.RESOURCE_LIMIT

    private suspend fun apply(budget: ResourceBudget) {
        if (budget.unloadModel) unload()
        gate.resize(if (budget.allowModelLoad) 1 else 0)
    }
}
