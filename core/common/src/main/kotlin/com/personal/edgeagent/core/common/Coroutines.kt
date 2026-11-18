package com.personal.edgeagent.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** Injectable dispatchers (never hard-code Dispatchers.* in production classes). */
interface DispatcherProvider {
    val main: CoroutineDispatcher
    val default: CoroutineDispatcher
    val io: CoroutineDispatcher
}

object DefaultDispatcherProvider : DispatcherProvider {
    override val main: CoroutineDispatcher get() = Dispatchers.Main
    override val default: CoroutineDispatcher get() = Dispatchers.Default
    override val io: CoroutineDispatcher get() = Dispatchers.IO
}

/**
 * Runs [block] and wraps any failure in [AppResult]. Cancellation is always rethrown so that
 * structured concurrency keeps working (docs/CODING_STANDARDS.md section 4).
 */
// Catching Throwable is the purpose of this helper: it is the single place that converts failures to results.
@Suppress("TooGenericExceptionCaught")
suspend inline fun <T> suspendRunCatching(block: suspend () -> T): AppResult<T> =
    try {
        AppResult.Success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (throwable: Throwable) {
        AppResult.Failure(AppError.Unknown(throwable.message ?: throwable::class.simpleName.orEmpty(), throwable))
    }

/** Runs [block] with a timeout and reports expiry as [AppError.Timeout] instead of throwing. */
suspend fun <T> withTimeoutResult(millis: Long, block: suspend () -> T): AppResult<T> =
    try {
        AppResult.Success(withTimeout(millis) { block() })
    } catch (_: TimeoutCancellationException) {
        AppResult.Failure(AppError.Timeout(millis))
    }
