package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceBudgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val NO_LOAD_REASON = "The phone cannot spare the memory or the heat for a model right now"

/**
 * Applies the resource budget to inference: gives the model back when the phone is hot or short of memory, and
 * sets how many requests may run at once. Reacts to changes as they come; it never looks on a timer.
 *
 * When the budget gets tighter the model is unloaded first (waiting for a reply that is being made) and the gate is
 * narrowed after, so the unload is never stuck behind the very limit it is applying.
 */
class ModelResourceGuard(
    budgets: ResourceBudgets,
    private val manager: ModelManager,
    private val scheduler: InferenceScheduler,
    scope: CoroutineScope,
) {
    init {
        scope.launch { budgets.budget.collectLatest { apply(it) } }
    }

    private suspend fun apply(budget: ResourceBudget) {
        if (budget.unloadModel && manager.loaded.value != null) manager.unload()
        scheduler.resize(budget.maxConcurrentInference)
    }

    companion object {
        /** The reason a model must not be loaded now, for [ModelManager]; null when it may be. */
        fun refusalFrom(budgets: ResourceBudgets): () -> String? = {
            budgets.budget.value.takeIf { !it.allowModelLoad }?.let { it.reason ?: NO_LOAD_REASON }
        }
    }
}
