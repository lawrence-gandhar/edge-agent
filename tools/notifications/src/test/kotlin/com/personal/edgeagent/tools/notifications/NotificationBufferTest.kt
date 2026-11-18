package com.personal.edgeagent.tools.notifications

import com.personal.edgeagent.core.testing.aNotification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationBufferTest {
    private fun keys(buffer: NotificationBuffer) = buffer.notifications.value.map { it.key }

    @Test
    fun startsEmpty() {
        assertEquals(emptyList<String>(), keys(NotificationBuffer()))
    }

    @Test
    fun keepsOnlyTheLast50AndEvictsOldestFirst() {
        val buffer = NotificationBuffer()
        (1..60).forEach { buffer.upsert(aNotification(key = "k$it")) }
        assertEquals(50, buffer.notifications.value.size)
        assertEquals("k11", keys(buffer).first())
        assertEquals("k60", keys(buffer).last())
    }

    @Test
    fun upsertWithSameKeyReplacesAndMovesToNewest() {
        val buffer = NotificationBuffer()
        buffer.upsert(aNotification(key = "a", text = "old"))
        buffer.upsert(aNotification(key = "b"))
        buffer.upsert(aNotification(key = "a", text = "new"))
        assertEquals(listOf("b", "a"), keys(buffer))
        assertEquals("new", buffer.notifications.value.last().text)
    }

    @Test
    fun removeDeletesOnlyThatKey() {
        val buffer = NotificationBuffer()
        listOf("a", "b", "c").forEach { buffer.upsert(aNotification(key = it)) }
        buffer.remove("b")
        buffer.remove("missing")
        assertEquals(listOf("a", "c"), keys(buffer))
    }

    @Test
    fun replaceAllRespectsCapacity() {
        val buffer = NotificationBuffer(capacity = 3)
        buffer.replaceAll((1..5).map { aNotification(key = "k$it") })
        assertEquals(listOf("k3", "k4", "k5"), keys(buffer))
    }

    @Test
    fun hundredConcurrentPostsAreNeverLost() = runBlocking {
        val buffer = NotificationBuffer(capacity = 200)
        (1..100).map { n -> async(Dispatchers.Default) { buffer.upsert(aNotification(key = "k$n")) } }.awaitAll()
        assertEquals(100, buffer.notifications.value.size)
        assertEquals((1..100).map { "k$it" }.toSet(), keys(buffer).toSet())
    }

    @Test
    fun concurrentPostsAndRemovalsStayConsistent() = runBlocking {
        val buffer = NotificationBuffer(capacity = 500)
        (1..200).map { n ->
            async(Dispatchers.Default) {
                buffer.upsert(aNotification(key = "k$n"))
                if (n % 2 == 0) buffer.remove("k$n")
            }
        }.awaitAll()
        assertEquals((1..200).filter { it % 2 == 1 }.map { "k$it" }.toSet(), keys(buffer).toSet())
    }
}
