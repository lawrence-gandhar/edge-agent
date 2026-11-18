package com.personal.edgeagent.tools.notifications

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeNotificationActions
import com.personal.edgeagent.core.testing.FakeNotificationSource
import com.personal.edgeagent.core.testing.aNotification
import com.personal.edgeagent.domain.tools.NotificationActions
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentNotificationToolsTest {
    private val actions = FakeNotificationActions()
    private val source = FakeNotificationSource(
        listOf(
            aNotification("k1", pkg = "com.chat", title = "Alice", text = "Lunch?", postedAt = 1),
            aNotification("k2", pkg = "com.mail", title = "Bob", text = "Invoice", postedAt = 2, canReply = false),
            aNotification("k3", pkg = "com.chat", title = "Carol", text = "Hi", postedAt = 3),
        ),
    )
    private val connection = ConnectedService<NotificationActions>().apply { connect(actions) }
    private val tools = AgentNotificationTools(source, connection)

    private fun JsonArray.titles() = map { it.jsonObject.getValue("title").jsonPrimitive.content }

    private suspend fun list(count: Int, pkg: String? = null): JsonArray =
        Json.parseToJsonElement(tools.listRecent(count, pkg).getOrNull().orEmpty()).jsonArray

    @Test
    fun withoutNotificationAccessEverythingNeedsPermission() = runTest {
        val offline = AgentNotificationTools(source, ConnectedService())
        assertTrue(offline.listRecent(5, null).errorOrNull() is AppError.PermissionRequired)
        assertTrue(offline.reply("k1", "hi", approved = true).errorOrNull() is AppError.PermissionRequired)
        assertTrue(offline.dismiss("k1").errorOrNull() is AppError.PermissionRequired)
        assertTrue(offline.getRecentNotifications(5, null).contains("error"))
    }

    @Test
    fun listsNewestFirstWithCountLimit() = runTest {
        assertEquals(listOf("Carol", "Bob"), list(2).titles())
    }

    @Test
    fun packageFilterNarrowsResultsCaseInsensitively() = runTest {
        assertEquals(listOf("Carol", "Alice"), list(10, "COM.CHAT").titles())
        assertEquals(0, list(10, "com.none").size)
    }

    @Test
    fun countIsClampedToSaneBounds() = runTest {
        assertEquals(1, list(0).size)
        assertEquals(3, list(1_000).size)
    }

    @Test
    fun jsonIncludesReplyCapabilityAndActions() = runTest {
        val first = list(1).first().jsonObject
        assertTrue(first.getValue("canReply").jsonPrimitive.boolean)
        assertEquals("Reply", first.getValue("actions").jsonArray.first().jsonPrimitive.content)
        assertEquals("k3", first.getValue("key").jsonPrimitive.content)
    }

    @Test
    fun hiddenContentIsReportedOnlyWhenItIsHidden() = runTest {
        source.set(
            listOf(
                aNotification("visible", text = "Hello"),
                aNotification("hidden", text = "Sensitive notification content hidden").copy(contentHidden = true),
            ),
        )
        val items = list(10)
        fun item(key: String) = items.map { it.jsonObject }.first { it.getValue("key").jsonPrimitive.content == key }
        assertEquals(null, item("visible")["contentHidden"])
        val hidden = item("hidden")
        assertTrue(hidden.getValue("contentHidden").jsonPrimitive.boolean)
    }

    @Test
    fun replyWithoutApprovalIsRefusedAndNothingIsSent() = runTest {
        assertTrue(tools.reply("k1", "On my way").errorOrNull() is AppError.ApprovalRequired)
        assertFalse(tools.replyToNotification("k1", "On my way"))
        assertTrue(actions.replies.isEmpty())
    }

    @Test
    fun approvedReplyIsDelivered() = runTest {
        assertTrue(tools.reply("k1", "On my way", approved = true).getOrNull() != null)
        assertEquals(listOf("k1" to "On my way"), actions.replies)
    }

    @Test
    fun replyValidatesTextTargetAndCapability() = runTest {
        assertTrue(tools.reply("k1", "  ", approved = true).errorOrNull() is AppError.InvalidArgument)
        assertTrue(tools.reply("k1", "x".repeat(501), approved = true).errorOrNull() is AppError.InvalidArgument)
        assertTrue(tools.reply("gone", "hi", approved = true).errorOrNull() is AppError.Unavailable)
        assertTrue(tools.reply("k2", "hi", approved = true).errorOrNull() is AppError.Unavailable)
        assertTrue(actions.replies.isEmpty())
    }

    @Test
    fun expiredReplyActionFailureIsSurfaced() = runTest {
        actions.result = failure(AppError.Unavailable("The reply action has expired"))
        val error = tools.reply("k1", "hi", approved = true).errorOrNull()
        assertEquals("The reply action has expired", error?.message)
    }

    @Test
    fun dismissDelegatesAndReportsFailure() = runTest {
        assertTrue(tools.dismissNotification("k1"))
        assertEquals(listOf("k1"), actions.dismissed)
        actions.result = failure(AppError.Unavailable("no longer active"))
        assertFalse(tools.dismissNotification("k1"))
    }
}
