@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.personal.edgeagent.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoroutinesTest {
    @Test
    fun suspendRunCatching_wrapsSuccess() = runTest {
        val result = suspendRunCatching { 42 }
        assertEquals(AppResult.Success(42), result)
    }

    @Test
    fun suspendRunCatching_wrapsFailure() = runTest {
        val result = suspendRunCatching { error("boom") }
        val error = result.errorOrNull()
        assertTrue(error is AppError.Unknown)
        assertEquals("boom", error?.message)
    }

    @Test
    fun suspendRunCatching_rethrowsCancellation() = runTest {
        var reachedAfter = false
        val job = launch {
            suspendRunCatching { throw CancellationException("cancelled") }
            reachedAfter = true
        }
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(reachedAfter)
    }

    @Test
    fun withTimeoutResult_returnsValueWithinTimeout() = runTest {
        val result = withTimeoutResult(1_000) { "ok" }
        assertEquals("ok", result.getOrNull())
    }

    @Test
    fun withTimeoutResult_reportsTimeoutAsError() = runTest {
        val result = withTimeoutResult(100) { delay(1_000) }
        assertEquals(AppError.Timeout(100), result.errorOrNull())
    }

    @Test
    fun withTimeoutResult_doesNotSwallowOuterCancellation() = runTest {
        val job = launch { withTimeoutResult(10_000) { delay(5_000) } }
        advanceTimeBy(100)
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
    }
}
