package com.personal.edgeagent.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppResultTest {
    @Test
    fun mapTransformsSuccess() {
        val mapped = AppResult.Success(2).map { it * 3 }
        assertEquals(AppResult.Success(6), mapped)
    }

    @Test
    fun mapKeepsFailureUntouched() {
        val failed: AppResult<Int> = failure(AppError.Unavailable("no"))
        assertEquals(failed, failed.map { it + 1 })
    }

    @Test
    fun accessorsReflectState() {
        val ok: AppResult<String> = AppResult.Success("v")
        val bad: AppResult<String> = failure(AppError.InvalidArgument("x"))
        assertEquals("v", ok.getOrNull())
        assertNull(bad.getOrNull())
        assertTrue(ok.isSuccess)
        assertFalse(bad.isSuccess)
        assertEquals("x", bad.errorOrNull()?.message)
    }
}
