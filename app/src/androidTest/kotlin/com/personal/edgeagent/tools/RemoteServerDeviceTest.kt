package com.personal.edgeagent.tools

import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.InferencePriority
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.ProviderAvailability
import com.personal.edgeagent.ai.runtime.ProviderId
import com.personal.edgeagent.domain.inference.ConnectionHealth
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.inference.SwitchResult
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

private const val SILENCE_MILLIS = 1_500
private const val FRAME_MILLIS = 100
private const val MILLIS_PER_SECOND = 1_000
private const val SETTLE_MILLIS = 10_000L

/**
 * Phase 17 on a real emulator against the real Docker server (Ollama with gemma3:4b and Speaches with a Whisper and a
 * Kokoro model, reached at 10.0.2.2). It uses the app's own Hilt graph, so it proves the wiring, not just the classes.
 * Skipped with a clear message when the server is not running, so the suite never fails for a missing container.
 */
class RemoteServerDeviceTest {
    private val entry = tools()
    private val controller = entry.inferenceModeController()

    @Before
    fun serverIsUpOrSkip() = runBlocking {
        entry.settings().update {
            it.copy(
                inferenceMode = InferenceMode.LOCAL,
                remote = it.remote.copy(baseUrl = "http://10.0.2.2:11434", speechBaseUrl = "http://10.0.2.2:8000"),
            )
        }
        controller.grantConsent()
        val report = controller.test()
        org.junit.Assume.assumeTrue("Docker server not reachable: $report", report.languageOk && report.speechOk)
    }

    @After
    fun backToThePhone() = runBlocking {
        controller.switchTo(InferenceMode.LOCAL)
        Unit
    }

    private fun ask(text: String) = InferenceRequest(
        UUID.randomUUID().toString(), "test", InferencePriority.INTERACTIVE, "Answer in one word.",
        listOf(ChatTurn(ChatRole.USER, text)),
    )

    @Test
    fun theWholeServerPathWorksThroughTheRealGraphAndSwitchingBackStopsIt() = runBlocking {
        assertEquals(SwitchResult.Switched, controller.switchTo(InferenceMode.REMOTE))
        val settled = withTimeout(SETTLE_MILLIS) { controller.state.first { it.health != ConnectionHealth.CHECKING } }
        assertEquals(ConnectionHealth.CONNECTED, settled.health)
        assertEquals(InferenceMode.REMOTE, settled.mode)

        val answer = entry.inferenceGateway().generate(ask("What colour is the sky on a clear day?"))
        assertTrue("Gemma on the server must answer: $answer", answer is InferenceResult.Text && answer.text.isNotBlank())

        val chunks = entry.speechSynthesizer().synthesize("Hello there, this is a test of the server voice.").toList()
        assertTrue("the server voice must produce audio", chunks.sumOf { it.samples.size } > 0)
        val format = chunks.first().format
        assertTrue(format.sampleRateHz >= 16_000)

        val frames = audioWithPause(chunks.flatMap { it.samples.toList() }, format)
        val heard = entry.speechToText().transcribe(frames, format).toList()
        val text = (heard.single() as SpeechEvent.Final).text.lowercase()
        assertTrue("the server must hear what was said: $text", "hello" in text && "test" in text)

        controller.switchTo(InferenceMode.LOCAL)
        assertEquals(InferenceMode.LOCAL, entry.settings().settings.first().inferenceMode)
        val provider = entry.modelManager().provider(ProviderId.OLLAMA_REMOTE)!!
        assertTrue("nothing is sent after switching back", provider.probe() is ProviderAvailability.Unavailable)
    }

    /** The crash seen on a phone: tapping "I agree" ran the connection check on the main thread (StrictMode kills that). */
    @Test
    fun theConnectionCheckAndTheSwitchAreSafeOnTheMainThread() = runBlocking {
        withContext(Dispatchers.Main) {
            assertTrue(controller.test().languageOk)
            assertEquals(SwitchResult.Switched, controller.switchTo(InferenceMode.REMOTE))
            controller.check()
        }
    }

    /** The synthesized sentence as microphone frames, followed by the pause a person leaves at the end of a request. */
    private fun audioWithPause(samples: List<Short>, format: PcmFormat) = flow {
        val frame = format.sampleRateHz * FRAME_MILLIS / MILLIS_PER_SECOND
        samples.chunked(frame).forEach { emit(it.toShortArray()) }
        repeat(SILENCE_MILLIS / FRAME_MILLIS) { emit(ShortArray(frame)) }
    }
}
