package com.personal.edgeagent.tools

import android.app.NotificationManager
import androidx.test.core.app.ActivityScenario
import com.personal.edgeagent.MainActivity
import com.personal.edgeagent.background.ACTION_STOP_VOICE
import com.personal.edgeagent.background.VoiceForegroundService
import com.personal.edgeagent.domain.voice.VoiceState
import com.personal.edgeagent.domain.voice.isCapturing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

private const val STT_FOLDER = "stt-en-zipformer-20M"
private const val VOICE_NOTIFICATION_ID = 4_003
private const val WAIT_MILLIS = 20_000L
private val MICROPHONE_TYPE = Regex("types=0x0*80 ")

/**
 * The microphone foreground service and its notification, on the real app graph: listening starts the service (type
 * microphone) with a "Listening" notification; ending the session, by cancel or by the notification's Stop action,
 * removes both; a session that ends by itself (nothing said) removes both. Needs the speech model pushed to the device
 * (a session refuses to listen without one) and brings the app on screen first, as a tap on Speak or on the tile does.
 */
class VoiceServiceDeviceTest {
    private val context = targetContext()
    private val voice = tools().voiceSession()
    private lateinit var screen: ActivityScenario<MainActivity>

    @Before
    fun appIsOnScreenWithTheModel() {
        assumeTrue("The speech model is not on the device", File(context.filesDir, "voice-models/$STT_FOLDER").isDirectory)
        // The microphone is allowed first, as the person does with the permission dialog.
        DeviceShell.run("pm grant ${context.packageName} android.permission.RECORD_AUDIO")
        DeviceShell.grantNotificationPermission()
        // The folder is only imported when the Voice Models screen (or a device test) asks for it.
        runBlocking { tools().voiceAssetManagement().importFromAppFolder() }
        screen = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun cleanUp() {
        voice.cancel()
        if (this::screen.isInitialized) screen.close()
    }

    private fun serviceRunning(): Boolean {
        val dump = DeviceShell.run("dumpsys activity services ${context.packageName}")
        return dump.contains(VoiceForegroundService::class.java.simpleName) &&
            dump.contains("isForeground=true")
    }

    private fun notificationShown(): Boolean = context.getSystemService(NotificationManager::class.java)
        .activeNotifications.any { it.id == VOICE_NOTIFICATION_ID }

    @Test
    fun listeningStartsTheMicrophoneServiceAndItsNotificationAndCancelRemovesThem() {
        voice.start()
        eventually("the service runs while listening", WAIT_MILLIS) { serviceRunning() }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val dump = DeviceShell.run("dumpsys activity services ${context.packageName}")
            assertTrue("it is a microphone service", MICROPHONE_TYPE.containsMatchIn(dump))
        }
        eventually("the notification says it is listening", WAIT_MILLIS) { notificationShown() }
        voice.cancel()
        eventually("the service ends with the session", WAIT_MILLIS) { !serviceRunning() }
        eventually("and so does its notification", WAIT_MILLIS) { !notificationShown() }
        assertFalse(voice.state.value.isCapturing)
    }

    @Test
    fun theNotificationsStopActionEndsTheSession() {
        voice.start()
        eventually("the service runs while listening", WAIT_MILLIS) { serviceRunning() }
        // What tapping Stop in the notification does: the same intent, sent to the service.
        context.startService(android.content.Intent(context, VoiceForegroundService::class.java).setAction(ACTION_STOP_VOICE))
        runBlocking { withTimeout(WAIT_MILLIS) { voice.state.first { !it.isCapturing } } }
        eventually("the service ends", WAIT_MILLIS) { !serviceRunning() }
        assertEquals(VoiceState.Idle, voice.state.value)
    }

    @Test
    fun aSessionThatHearsNothingEndsOnItsOwnAndTakesTheServiceWithIt() {
        voice.start()
        eventually("the service runs while listening", WAIT_MILLIS) { serviceRunning() }
        // The emulator's microphone is silent: the no-speech limit (8 s) ends the session.
        runBlocking { withTimeout(WAIT_MILLIS) { voice.state.first { it is VoiceState.Error } } }
        eventually("the service ends", WAIT_MILLIS) { !serviceRunning() }
        eventually("the notification goes", WAIT_MILLIS) { !notificationShown() }
    }
}
