package com.personal.edgeagent.tools

import android.app.NotificationManager
import android.os.Build
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.debug.PostedTestNotification
import com.personal.edgeagent.debug.ReplyRecorder
import com.personal.edgeagent.debug.TestNotificationPoster
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

private const val SERVICE_TIMEOUT_MILLIS = 20_000L
private const val FIRST_ID = 4_100
private const val ANDROID_15 = 35

/** Module 3 against the real notification listener, using a notification posted by the debug-only poster. */
class NotificationsDeviceTest {
    private val entry = tools()
    private val notifications = entry.notifications()
    private val context = targetContext()
    private val title = "EA test " + UUID.randomUUID().toString().take(8)
    private var nextId = FIRST_ID

    private fun post(text: String = "hello", channel: String = "debug_test"): PostedTestNotification =
        TestNotificationPoster.post(context, nextId++, title, text, channel)

    private fun list(count: Int = 50, packageFilter: String? = null): List<JsonObject> = runBlocking {
        notifications.listRecent(count, packageFilter)
    }.getOrNull().orEmpty().let { Json.parseToJsonElement(it).jsonArray.map { item -> item.jsonObject } }

    private fun mine(): JsonObject? = list().firstOrNull { it["title"]?.jsonPrimitive?.content == title }

    private fun keyOf(notification: JsonObject): String = notification.getValue("key").jsonPrimitive.content

    @Before
    fun enableListenerAndPermission() {
        DeviceShell.grantNotificationPermission()
        // Android 15+ hides reply notifications from untrusted listeners unless the user allows this app-op.
        // A user does this once with adb; the app never grants it to itself.
        DeviceShell.setSensitiveNotificationAccess(true)
        DeviceShell.setNotificationListener(true)
        eventually("the notification listener to connect", SERVICE_TIMEOUT_MILLIS) {
            entry.notificationConnection().current != null
        }
        ReplyRecorder.clear()
    }

    @After
    fun cleanUp() {
        context.getSystemService(NotificationManager::class.java).cancelAll()
        DeviceShell.setNotificationListener(false)
        DeviceShell.setSensitiveNotificationAccess(null)
    }

    @Test
    fun hiddenContentIsFlaggedInsteadOfPassedOffAsTheMessage() {
        assumeTrue("Redaction exists on Android 15+", Build.VERSION.SDK_INT >= ANDROID_15)
        DeviceShell.setSensitiveNotificationAccess(false)
        reconnectListener() // Android decides a listener's trust when it binds.
        post("a real message")
        eventually("the notification to be captured") { mine() != null || hiddenOne() != null }
        // Verified on Android 15 (API 35). Newer builds may stop hiding it (observed on API 37), which is fine.
        assumeTrue("this Android build did not redact the notification", hiddenOne() != null || Build.VERSION.SDK_INT == ANDROID_15)
        val hidden = hiddenOne()!!
        assertTrue(hidden.getValue("contentHidden").jsonPrimitive.boolean)
        assertEquals("Edge Agent", hidden.getValue("title").jsonPrimitive.content)
        assertFalse("the real text must not appear", hidden.toString().contains("a real message"))
    }

    private fun reconnectListener() {
        DeviceShell.setNotificationListener(false)
        eventually("the listener to disconnect", SERVICE_TIMEOUT_MILLIS) { entry.notificationConnection().current == null }
        DeviceShell.setNotificationListener(true)
        eventually("the listener to reconnect", SERVICE_TIMEOUT_MILLIS) { entry.notificationConnection().current != null }
    }

    private fun hiddenOne(): JsonObject? = list().firstOrNull { it["contentHidden"]?.jsonPrimitive?.boolean == true }

    @Test
    fun postedNotificationIsCapturedWithItsFields() {
        post("Lunch at noon?")
        eventually("the notification to be captured") { mine() != null }
        val captured = mine()!!
        assertEquals(APP_ID, captured.getValue("package").jsonPrimitive.content)
        assertEquals("Lunch at noon?", captured.getValue("text").jsonPrimitive.content)
        assertTrue(captured.getValue("canReply").jsonPrimitive.boolean)
        assertEquals("Reply", captured.getValue("actions").jsonArray.first().jsonPrimitive.content)
        assertEquals("msg", captured.getValue("category").jsonPrimitive.content)
        assertNull("content must not be flagged hidden once access is allowed", captured["contentHidden"])
        assertTrue(captured.getValue("postedAt").jsonPrimitive.content.toLong() > 0)
    }

    @Test
    fun packageFilterSelectsOnlyThatApp() {
        post()
        eventually("capture") { mine() != null }
        assertTrue(list(packageFilter = APP_ID).any { it["title"]?.jsonPrimitive?.content == title })
        assertTrue(list(packageFilter = "com.not.an.app").isEmpty())
    }

    @Test
    fun ownFunctionalChannelsAreNeverCaptured() {
        post(channel = "ea_agent_service")
        TestNotificationPoster.post(context, nextId++, "$title visible", "x")
        eventually("the visible control notification to be captured") {
            list().any { it["title"]?.jsonPrimitive?.content == "$title visible" }
        }
        assertNull("the ea_ channel must be excluded", mine())
    }

    @Test
    fun replyNeedsApprovalAndThenReachesTheNotificationsOwnAction() {
        post()
        eventually("capture") { mine() != null }
        val key = keyOf(mine()!!)
        assertTrue(runBlocking { notifications.reply(key, "On my way") }.errorOrNull() is AppError.ApprovalRequired)
        assertTrue("nothing may be sent without approval", ReplyRecorder.replies.isEmpty())
        assertEquals(Unit, runBlocking { notifications.reply(key, "On my way", approved = true) }.getOrNull())
        eventually("the reply to arrive at the app that owns the notification") { "On my way" in ReplyRecorder.replies }
    }

    @Test
    fun dismissRemovesTheLiveNotification() {
        post()
        eventually("capture") { mine() != null }
        val key = keyOf(mine()!!)
        assertEquals(Unit, runBlocking { notifications.dismiss(key) }.getOrNull())
        eventually("the notification to leave the buffer") { mine() == null }
        val active = context.getSystemService(NotificationManager::class.java).activeNotifications
        assertFalse(active.any { it.key == key })
    }

    @Test
    fun anExpiredReplyActionIsReportedNotRetried() {
        val posted = post()
        eventually("capture") { mine() != null }
        posted.replyIntent.cancel()
        val error = runBlocking { notifications.reply(keyOf(mine()!!), "late reply", approved = true) }.errorOrNull()
        assertTrue("expected expiry, got $error", error is AppError.Unavailable)
        assertTrue(error!!.message.contains("expired"))
        assertTrue(ReplyRecorder.replies.isEmpty())
    }

    @Test
    fun aMissingNotificationIsReportedUnavailable() {
        val error = runBlocking { notifications.reply("0|nope|1|null|1", "hi", approved = true) }.errorOrNull()
        assertTrue(error is AppError.Unavailable)
        assertTrue(runBlocking { notifications.dismiss("0|nope|1|null|1") }.errorOrNull() is AppError.Unavailable)
    }

    @Test
    fun withoutNotificationAccessEveryToolReportsPermissionRequired() {
        DeviceShell.setNotificationListener(false)
        eventually("the listener to disconnect", SERVICE_TIMEOUT_MILLIS) { entry.notificationConnection().current == null }
        assertTrue(runBlocking { notifications.listRecent(5, null) }.errorOrNull() is AppError.PermissionRequired)
        assertTrue(runBlocking { notifications.dismiss("k") }.errorOrNull() is AppError.PermissionRequired)
    }
}
