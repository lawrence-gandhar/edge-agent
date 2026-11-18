package com.personal.edgeagent.core.common

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ConnectedServiceTest {
    @Test
    fun startsDisconnected() {
        assertNull(ConnectedService<String>().current)
    }

    @Test
    fun connectPublishesTheService() {
        val holder = ConnectedService<String>()
        holder.connect("a")
        assertSame("a", holder.connected.value)
    }

    @Test
    fun disconnectClearsOnlyTheSameInstance() {
        val holder = ConnectedService<String>()
        val first = "first"
        val second = String(charArrayOf('s', 'e', 'c', 'o', 'n', 'd'))
        holder.connect(first)
        holder.connect(second)
        holder.disconnect(first)
        assertSame(second, holder.current)
        holder.disconnect(second)
        assertNull(holder.current)
    }

    @Test
    fun andThenShortCircuitsOnFailure() {
        val ok: AppResult<Int> = AppResult.Success(2)
        val bad: AppResult<Int> = failure(AppError.Unavailable("x"))
        org.junit.Assert.assertEquals(AppResult.Success(4), ok.andThen { AppResult.Success(it * 2) })
        org.junit.Assert.assertEquals(bad, bad.andThen { AppResult.Success(it * 2) })
    }
}
