package com.personal.edgeagent.tools

import android.app.SearchManager
import android.content.Intent
import android.provider.AlarmClock
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.domain.tools.LaunchRequest
import com.personal.edgeagent.tools.appactions.AndroidLaunchableApps
import com.personal.edgeagent.tools.appactions.IntentFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Module 2 against the real device: Intent construction, installed-app lookup and real launches. */
class AppActionsDeviceTest {
    private val factory = IntentFactory(targetContext().packageManager)
    private val apps = tools().appActions()

    @Before
    fun startFromHome() {
        DeviceShell.run("input keyevent KEYCODE_HOME")
        runBlocking { tools().settings().update { it.copy(networkPolicy = NetworkPolicy.ASK_EACH_TIME) } }
    }

    @Test
    fun smsIntentOpensAComposerAndNeverSends() {
        val intent = factory.create(LaunchRequest.ComposeMessage("+15551234567", "On my way"))!!
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("smsto", intent.data?.scheme)
        assertEquals("+15551234567", intent.data?.schemeSpecificPart)
        assertEquals("On my way", intent.getStringExtra("sms_body"))
        assertNull("SEND actions would send without the user", intent.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun alarmIntentCarriesTimeLabelAndKeepsTheClockUiVisible() {
        val intent = factory.create(LaunchRequest.SetAlarm(7, 30, "Gym"))!!
        assertEquals(AlarmClock.ACTION_SET_ALARM, intent.action)
        assertEquals(7, intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1))
        assertEquals(30, intent.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
        assertEquals("Gym", intent.getStringExtra(AlarmClock.EXTRA_MESSAGE))
        assertFalse(intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, true))
    }

    @Test
    fun webSearchIntentCarriesOnlyTheQuery() {
        val intent = factory.create(LaunchRequest.WebSearch("weather"))!!
        assertEquals(Intent.ACTION_WEB_SEARCH, intent.action)
        assertEquals("weather", intent.getStringExtra(SearchManager.QUERY))
    }

    @Test
    fun openAppIntentExistsOnlyForLaunchablePackages() {
        assertNotNull(factory.create(LaunchRequest.OpenApp("com.android.settings")))
        assertNull(factory.create(LaunchRequest.OpenApp("com.does.not.exist")))
    }

    @Test
    fun launchableAppsIncludeSettingsThroughTheManifestQueries() {
        val listed = AndroidLaunchableApps(targetContext().packageManager).list()
        assertTrue("apps: ${listed.map { it.packageName }}", listed.any { it.packageName == "com.android.settings" })
        assertEquals(listed.map { it.packageName }.distinct(), listed.map { it.packageName })
    }

    @Test
    fun openingAnAppByNameBringsItToTheFront() = runBlocking {
        assertEquals("com.android.settings", apps.launchApp("Settings").getOrNull())
        eventually("Settings to take focus") { "com.android.settings" in DeviceShell.focusedWindow() }
    }

    @Test
    fun unknownAppIsReportedUnavailable() = runBlocking {
        assertTrue(apps.launchApp("zzz-not-an-installed-app").errorOrNull() is AppError.Unavailable)
    }

    @Test
    fun alarmAndSmsComposerOpenAnotherAppAndNothingIsSent() = runBlocking {
        assertEquals(Unit, apps.createAlarm(7, 30, "Edge Agent test").getOrNull())
        eventually("the clock app to take focus") { APP_ID !in DeviceShell.focusedWindow() }
        DeviceShell.run("input keyevent KEYCODE_HOME")
        assertEquals(Unit, apps.draftMessage("+15551234567", "Edge Agent draft").getOrNull())
        eventually("the messaging composer to take focus") { APP_ID !in DeviceShell.focusedWindow() }
    }

    @Test
    fun webSearchFollowsTheNetworkPolicyDefault() = runBlocking {
        // Default policy is "ask each time": without approval nothing is launched.
        assertTrue(apps.search("weather").errorOrNull() is AppError.ApprovalRequired)
        assertEquals(Unit, apps.search("weather", approved = true).getOrNull())
    }
}
