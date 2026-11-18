package com.personal.edgeagent.tools

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.test.core.app.ActivityScenario
import com.personal.edgeagent.MainActivity
import com.personal.edgeagent.core.common.DefaultDispatcherProvider
import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.voice.AndroidAudioSink
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

private const val RATE = 22_050
private const val TONE_HZ = 440.0
private const val TONE_AMPLITUDE = 6_000
private const val MAX_STOP_MILLIS = 300L
private const val NANOS_PER_MILLI = 1_000_000L
private const val FOCUS_CHANGE_SETTLE_MILLIS = 500L

/**
 * The real speaker: [AndroidAudioSink] with a real AudioTrack and real audio focus. The emulator cannot be listened to,
 * so these prove what can be observed: playing a tone ends by itself, stop cuts at once, the speaker can be used again,
 * and another app taking audio focus makes the speech stop and stay quiet for the rest of that answer.
 */
class AudioSinkDeviceTest {
    private val context = targetContext()
    private val sink = AndroidAudioSink(context, DefaultDispatcherProvider)
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private lateinit var screen: ActivityScenario<MainActivity>

    /** Android 15 refuses audio focus to an app that is not on screen, so it is brought up first, as a tap on Speak does. */
    @Before
    fun appIsOnScreen() {
        screen = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun closeScreen() {
        screen.close()
    }

    private fun tone(seconds: Double) = PcmChunk(
        ShortArray((RATE * seconds).toInt()) { (TONE_AMPLITUDE * sin(2 * PI * TONE_HZ * it / RATE)).toInt().toShort() },
        PcmFormat(RATE),
    )

    @Test
    fun aToneIsPlayedToTheEndAndTheSpeakerIsGivenBack() = runBlocking {
        val started = System.nanoTime()
        sink.play(tone(1.0))
        sink.finish()
        val millis = (System.nanoTime() - started) / NANOS_PER_MILLI
        println("SINK a 1 s tone took $millis ms to finish")
        assertTrue("finish waits for the sound to be heard (took $millis ms)", millis in 800..4_000)
    }

    @Test
    fun stopCutsTheSoundAtOnceAndTheSpeakerWorksAgain() = runBlocking {
        sink.play(tone(3.0))
        val before = System.nanoTime()
        sink.stop()
        val millis = (System.nanoTime() - before) / NANOS_PER_MILLI
        println("SINK stop took $millis ms")
        assertTrue("stop took $millis ms", millis <= MAX_STOP_MILLIS)
        val started = System.nanoTime()
        sink.play(tone(0.5))
        sink.finish()
        assertTrue("the next answer plays normally", (System.nanoTime() - started) / NANOS_PER_MILLI >= 400)
    }

    @Test
    fun anotherAppTakingFocusStopsTheSpeechAndTheRestOfTheAnswerIsDropped() = runBlocking {
        sink.play(tone(0.2))
        val thief = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setOnAudioFocusChangeListener { }
            .build()
        try {
            assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(thief))
            delay(FOCUS_CHANGE_SETTLE_MILLIS) // the loss is delivered to the sink on the main thread
            val started = System.nanoTime()
            sink.play(tone(3.0))
            sink.play(tone(3.0))
            withTimeout(10_000) { sink.finish() }
            val millis = (System.nanoTime() - started) / NANOS_PER_MILLI
            println("SINK after losing focus the rest of the answer took $millis ms")
            assertTrue("dropped chunks are not played out (took $millis ms)", millis < 2_000)
        } finally {
            audio.abandonAudioFocusRequest(thief)
        }
    }

    @Test
    fun anAnswerThatNeverStartedCanBeFinishedAndStoppedSafely() = runBlocking {
        sink.finish()
        sink.stop()
        sink.play(tone(0.3))
        sink.finish()
    }
}
