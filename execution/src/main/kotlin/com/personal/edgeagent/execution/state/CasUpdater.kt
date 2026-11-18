package com.personal.edgeagent.execution.state

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.state.CasResult
import com.personal.edgeagent.domain.state.SharedStateStore
import com.personal.edgeagent.domain.state.StateEntry
import com.personal.edgeagent.domain.state.StateScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

const val DEFAULT_CAS_ATTEMPTS = 200
private const val BACKOFF_STEP_MILLIS = 4L
private const val MAX_BACKOFF_ROUNDS = 12

/**
 * The only compare-and-set retry loop (docs/SHARED_STATE.md section 2, docs/CODING_STANDARDS.md section 1). A lost
 * race is an expected outcome of optimistic concurrency, not a failure, so this is deliberately not `withRetry`: it
 * re-reads nothing on conflict (the store hands back the current entry), waits a short random time that grows with
 * each lost race (capped, so a long fight never turns into long sleeps) so contending writers spread out instead
 * of colliding again, and gives up after [maxAttempts] with [AppError.StateContention].
 */
class CasUpdater(
    private val store: SharedStateStore,
    private val maxAttempts: Int = DEFAULT_CAS_ATTEMPTS,
) {
    private val conflictCounter = AtomicInteger()

    /** Total lost races so far; a diagnostic for the State Lab, not part of any decision. */
    val conflicts: Int get() = conflictCounter.get()

    private sealed interface Step {
        data class Done(val result: AppResult<StateEntry>) : Step
        data class Retry(val current: StateEntry?) : Step
    }

    suspend fun update(
        scope: StateScope,
        key: String,
        updatedBy: String,
        nowMillis: () -> Long,
        transform: (JsonElement?) -> JsonElement,
    ): AppResult<StateEntry> {
        var step: Step = load(scope, key)
        repeat(maxAttempts) { round ->
            val last = step
            if (last is Step.Retry) step = attempt(scope, key, updatedBy, nowMillis(), transform, last.current, round)
        }
        return when (val finished = step) {
            is Step.Done -> finished.result
            is Step.Retry -> failure(AppError.StateContention("'$key' kept changing; gave up after $maxAttempts tries"))
        }
    }

    private suspend fun load(scope: StateScope, key: String): Step = when (val read = store.read(scope, key)) {
        is AppResult.Failure -> Step.Done(read)
        is AppResult.Success -> Step.Retry(read.value)
    }

    private suspend fun attempt(
        scope: StateScope,
        key: String,
        updatedBy: String,
        nowMillis: Long,
        transform: (JsonElement?) -> JsonElement,
        current: StateEntry?,
        round: Int,
    ): Step {
        val next = transform(current?.value)
        return when (val outcome = store.compareAndSet(scope, key, current?.version ?: 0, next, updatedBy, nowMillis)) {
            is AppResult.Failure -> Step.Done(outcome)
            is AppResult.Success -> when (val cas = outcome.value) {
                is CasResult.Ok -> Step.Done(AppResult.Success(cas.entry))
                is CasResult.Conflict -> lostRace(cas, round)
            }
        }
    }

    private suspend fun lostRace(conflict: CasResult.Conflict, round: Int): Step {
        conflictCounter.incrementAndGet()
        delay(Random.nextLong(1, 1 + minOf(round + 1, MAX_BACKOFF_ROUNDS) * BACKOFF_STEP_MILLIS))
        return Step.Retry(conflict.current)
    }
}
