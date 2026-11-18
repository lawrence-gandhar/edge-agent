package com.personal.edgeagent.tools

import android.app.UiAutomation
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.personal.edgeagent.debug.ToolsEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.fail

const val APP_ID = "com.personal.edgeagent"
const val ACCESSIBILITY_SERVICE_COMPONENT = "$APP_ID/$APP_ID.tools.accessibility.AccessibilityAutomationService"
const val NOTIFICATION_LISTENER_COMPONENT = "$APP_ID/$APP_ID.tools.notifications.AgentNotificationListener"
private const val DEFAULT_TIMEOUT_MILLIS = 10_000L
private const val POLL_INTERVAL_MILLIS = 250L

/** The real, injected tools (same Hilt graph as the app). Debug-only entry point. */
fun tools(): ToolsEntryPoint =
    EntryPointAccessors.fromApplication(ApplicationProvider.getApplicationContext<Context>(), ToolsEntryPoint::class.java)

fun targetContext(): Context = ApplicationProvider.getApplicationContext()

/**
 * Test-only shell access. This is how the emulator tests enable the accessibility service and notification
 * listener; the app itself never grants anything, and real users enable both manually in Settings.
 */
object DeviceShell {
    // Without this flag, an active UiAutomation connection would suppress accessibility services.
    private val automation: UiAutomation
        get() = InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)

    fun run(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader()
            .use { it.readText() }

    fun setAccessibilityService(enabled: Boolean) {
        if (enabled) {
            run("settings put secure enabled_accessibility_services $ACCESSIBILITY_SERVICE_COMPONENT")
            run("settings put secure accessibility_enabled 1")
        } else {
            run("settings delete secure enabled_accessibility_services")
        }
    }

    fun setNotificationListener(enabled: Boolean) {
        // Android 8 has no `cmd notification` (and shell stderr is not captured here), so choose by API level:
        // the secure setting has the same effect.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            setListenerThroughSettings(enabled)
        } else {
            val verb = if (enabled) "allow_listener" else "disallow_listener"
            run("cmd notification $verb $NOTIFICATION_LISTENER_COMPONENT")
        }
    }

    private fun setListenerThroughSettings(enabled: Boolean) {
        val current = run("settings get secure enabled_notification_listeners").trim()
            .split(':').filter { it.isNotBlank() && it != "null" && it != NOTIFICATION_LISTENER_COMPONENT }
        val updated = if (enabled) current + NOTIFICATION_LISTENER_COMPONENT else current
        if (updated.isEmpty()) {
            run("settings delete secure enabled_notification_listeners")
        } else {
            run("settings put secure enabled_notification_listeners ${updated.joinToString(":")}")
        }
    }

    /** true = allow, false = ignore (Android's default), null = reset to default. Android 15+ only. */
    fun setSensitiveNotificationAccess(allow: Boolean?) {
        val mode = when (allow) {
            true -> "allow"
            false -> "ignore"
            null -> "default"
        }
        run("appops set $APP_ID RECEIVE_SENSITIVE_NOTIFICATIONS $mode")
    }

    fun grantNotificationPermission() {
        run("pm grant $APP_ID android.permission.POST_NOTIFICATIONS")
    }

    /** Package of the window that currently has focus, from `dumpsys window`. */
    fun focusedWindow(): String = run("dumpsys window").lineSequence().firstOrNull { "mCurrentFocus" in it }.orEmpty()
}

/** Polls [condition] until it holds, failing the test with [description] on timeout. */
fun eventually(description: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (!condition()) {
        if (System.currentTimeMillis() > deadline) fail("Timed out after $timeoutMillis ms waiting for: $description")
        Thread.sleep(POLL_INTERVAL_MILLIS)
    }
}

/** The nodes array of a UiTreeSerializer document. */
fun screenNodes(json: String): List<JsonObject> =
    Json.parseToJsonElement(json).jsonObject.getValue("n").jsonArray.map { it.jsonObject }
