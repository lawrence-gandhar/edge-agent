package com.personal.edgeagent.tools

import android.app.NotificationManager
import com.personal.edgeagent.voice.AppVisibility
import com.personal.edgeagent.voice.WakeHitHandler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

private const val HIT_NOTIFICATION_ID = 4_004

/**
 * What a wake word hit does with the app away: one "Heard you" notification whose tap opens the app listening (the
 * wake word never answers from the background, ADR-048/049). With the app on screen it opens it directly, which the
 * acceptance script covers with the tile's own intent.
 */
class WakeHitDeviceTest {
    private val context = targetContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @After
    fun cleanUp() {
        manager.cancel(HIT_NOTIFICATION_ID)
    }

    @Test
    fun aHitWithTheAppAwayPostsOneNotificationThatOpensTheAppListening() {
        val handler = WakeHitHandler(context, AppVisibility())
        handler.onHit()
        handler.onHit()
        // The system registers a posted notification a moment later, so wait for it.
        eventually("the hit notification to be listed") { manager.activeNotifications.any { it.id == HIT_NOTIFICATION_ID } }
        val posted = manager.activeNotifications.filter { it.id == HIT_NOTIFICATION_ID }
        assertEquals("two hits in a row are one notification", 1, posted.size)
        val tap = posted.single().notification.contentIntent
        assertNotNull("tapping it must do something", tap)
        assertEquals("it opens this app", context.packageName, tap.creatorPackage)
    }
}
