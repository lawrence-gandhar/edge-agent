package com.personal.edgeagent.tools

import android.content.Intent
import android.provider.Settings
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val SERVICE_TIMEOUT_MILLIS = 20_000L
private const val SETTINGS_PACKAGE = "com.android.settings"
private const val MAX_NODES = 300
private const val MAX_SCROLL_STEPS = 30
private const val DIAGNOSTIC_CHARS = 900
private const val MIN_LABELLED_NODES = 4

private fun hasText(node: kotlinx.serialization.json.JsonObject): Boolean =
    node["t"]?.jsonPrimitive?.content?.isNotBlank() == true

/** Module 1 against the real accessibility service, driving the real Settings app. */
class AccessibilityDeviceTest {
    private val entry = tools()
    private val automation = entry.accessibility()

    private fun screen(): String = runBlocking { automation.readScreen() }.getOrNull().orEmpty()

    private fun openSettingsHome() {
        // No notification shade left open by a previous test. (Do not press HOME here: a backgrounded app is not
        // allowed to start activities on newer Android versions.)
        DeviceShell.run("cmd statusbar collapse")
        // Through the shell: a test process that was sent to the background by the previous test is only sometimes
        // allowed to start an activity (a grace period), which made this step depend on timing.
        DeviceShell.run("am start --activity-clear-task -a ${Settings.ACTION_SETTINGS}")
        try {
            eventually("the Settings home to have loaded its content") {
                val raw = screen()
                "\"pkg\":\"$SETTINGS_PACKAGE\"" in raw && screenNodes(raw).count { hasText(it) } >= MIN_LABELLED_NODES
            }
        } catch (error: AssertionError) {
            throw AssertionError("${error.message}; screen was: ${screen().take(DIAGNOSTIC_CHARS)}", error)
        }
    }

    @Before
    fun enableServiceAndOpenSettings() {
        DeviceShell.setAccessibilityService(true)
        eventually("the accessibility service to connect", SERVICE_TIMEOUT_MILLIS) {
            entry.accessibilityConnection().current != null
        }
        openSettingsHome()
    }

    @After
    fun disableService() {
        DeviceShell.run("input keyevent KEYCODE_HOME")
        DeviceShell.setAccessibilityService(false)
    }

    @Test
    fun readScreenReturnsTheForegroundAppWithinLimits() {
        val raw = screen()
        val nodes = screenNodes(raw)
        assertTrue("expected some nodes: ${raw.take(DIAGNOSTIC_CHARS)}", nodes.isNotEmpty())
        assertTrue("limit is $MAX_NODES, got ${nodes.size}", nodes.size <= MAX_NODES)
        assertTrue("some node should carry text: ${raw.take(DIAGNOSTIC_CHARS)}", nodes.any { it["t"]?.jsonPrimitive?.content?.isNotBlank() == true })
        assertTrue("every node has bounds", nodes.all { it["b"] != null })
    }

    @Test
    fun clickingAUniqueElementNavigatesInTheRealApp() {
        val before = screen()
        assertTrue("home screen should list Battery", "\"t\":\"Battery\"" in before)
        assertEquals(Unit, runBlocking { automation.click("Network & internet") }.getOrNull())
        eventually("the Network page to replace the Settings home") { "\"t\":\"Battery\"" !in screen() }
    }

    @Test
    fun ambiguousQueriesAreRejectedAndDoNothing() {
        val error = runBlocking { automation.click("e") }.errorOrNull()
        assertTrue("expected ambiguity, got $error on: ${screen().take(DIAGNOSTIC_CHARS)}", error is AppError.InvalidArgument)
        assertTrue(error!!.message.contains("ambiguous"))
        assertTrue("\"t\":\"Battery\"" in screen())
    }

    @Test
    fun unknownElementIsNotFound() {
        val error = runBlocking { automation.click("zzzz-no-such-element") }.errorOrNull()
        assertTrue(error is AppError.Unavailable)
    }

    @Test
    fun scrollingWorksOnALongListAndReportsWhenThereIsNothingMoreToScroll() {
        targetContext().startActivity(
            Intent(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        // The list fills in asynchronously; the first successful scroll proves it is scrollable.
        eventually("the long list to accept SCROLL_FORWARD") {
            runBlocking { automation.globalAction("SCROLL_FORWARD") }.getOrNull() != null
        }
        // Scrolling back eventually reaches the top; there Android refuses, and the tool says so instead of
        // pretending success.
        var refused: AppError? = null
        repeat(MAX_SCROLL_STEPS) {
            if (refused == null) refused = runBlocking { automation.globalAction("SCROLL_BACKWARD") }.errorOrNull()
        }
        assertTrue("expected a refusal at the top, got $refused", refused is AppError.Unavailable)
    }

    @Test
    fun globalActionsWorkOnTheRealSystem() = runBlocking {
        assertEquals(Unit, automation.globalAction("RECENTS").getOrNull())
        assertEquals(Unit, automation.globalAction("HOME").getOrNull())
        assertEquals(Unit, automation.globalAction("BACK").getOrNull())
    }

    @Test
    fun typingGoesIntoTheEditableSearchFieldOnly() {
        assertEquals(Unit, runBlocking { automation.click("Search settings") }.getOrNull())
        var fieldId: String? = null
        eventually("an editable field to appear") {
            fieldId = screenNodes(screen()).firstOrNull { "d" in it["f"]?.jsonPrimitive?.content.orEmpty() }
                ?.let { it["id"]?.jsonPrimitive?.content ?: it["t"]?.jsonPrimitive?.content }
            fieldId != null
        }
        assertEquals(Unit, runBlocking { automation.typeText(fieldId!!, "wifi") }.getOrNull())
        eventually("the typed text to appear on screen") { "wifi" in screen() }
    }

    @Test
    fun ownAppScreensAreBlocked() {
        targetContext().startActivity(
            targetContext().packageManager.getLaunchIntentForPackage(APP_ID)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        eventually("our own screen to be refused") { runBlocking { automation.readScreen() }.errorOrNull() is AppError.Blocked }
        assertTrue(runBlocking { automation.click("Tool Testing") }.errorOrNull() is AppError.Blocked)
    }

    @Test
    fun disablingTheServiceMakesEveryToolReportPermissionRequired() {
        DeviceShell.setAccessibilityService(false)
        eventually("the service to disconnect", SERVICE_TIMEOUT_MILLIS) { entry.accessibilityConnection().current == null }
        assertTrue(runBlocking { automation.readScreen() }.errorOrNull() is AppError.PermissionRequired)
        assertTrue(runBlocking { automation.globalAction("BACK") }.errorOrNull() is AppError.PermissionRequired)
        assertNotNull(runBlocking { automation.click("x") }.errorOrNull())
    }
}
