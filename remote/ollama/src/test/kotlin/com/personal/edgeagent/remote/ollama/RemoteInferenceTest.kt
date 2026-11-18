package com.personal.edgeagent.remote.ollama

import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.InferencePriority
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.ProviderAvailability
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

class RemoteInferenceTest {
    private lateinit var server: MockWebServer
    private var enabled = true
    private var now = Instant.EPOCH
    private val http = RemoteHttp()
    private val time = object : TimeProvider {
        override fun now(): Instant = now
    }

    @Before
    fun start() {
        server = MockWebServer().also { it.start() }
    }

    @After
    fun stop() = server.close()

    private fun settings(token: String = "") = RemoteInferenceSettings(
        baseUrl = server.url("/").toString().trimEnd('/'),
        speechBaseUrl = server.url("/").toString().trimEnd('/'),
        model = "gemma3:4b",
        token = token,
    )

    private fun source(token: String = "") = RemoteConfigSource { if (enabled) settings(token) else null }

    private fun request(text: String = "hi") = InferenceRequest(
        "r1", "a1", InferencePriority.INTERACTIVE, "be brief", listOf(ChatTurn(ChatRole.USER, text)),
    )

    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()

    @Test
    fun `server mode off means unavailable and no request is made`() = runBlocking {
        enabled = false
        val provider = OllamaLlmProvider(http, source(), time)
        assertTrue(provider.probe() is ProviderAvailability.Unavailable)
        assertTrue(provider.generate(request()) is InferenceResult.Unavailable)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `probe is available when the model is installed and cached for a few seconds`() = runBlocking {
        server.enqueue(ok("""{"models":[{"name":"gemma3:4b"}]}"""))
        val provider = OllamaLlmProvider(http, source(), time)
        assertTrue(provider.probe() is ProviderAvailability.Available)
        assertTrue(provider.probe() is ProviderAvailability.Available)
        assertEquals(1, server.requestCount)
        now = now.plusSeconds(60)
        server.enqueue(ok("""{"models":[]}"""))
        assertTrue(provider.probe() is ProviderAvailability.NeedsModel)
    }

    @Test
    fun `probe reports an unreachable server instead of throwing`() = runBlocking {
        server.close()
        val result = OllamaLlmProvider(http, source(), time).probe()
        assertTrue(result is ProviderAvailability.Unavailable)
    }

    @Test
    fun `generate maps roles and options and reads text and usage`() = runBlocking {
        val reply = """{"message":{"role":"assistant","content":"hello"},"prompt_eval_count":7,"eval_count":3}"""
        server.enqueue(ok(reply))
        val result = OllamaLlmProvider(http, source(token = "secret"), time).generate(request("question"))
        val text = result as InferenceResult.Text
        assertEquals("hello", text.text)
        assertEquals(7, text.usage?.promptTokensEstimate)
        val sent = server.takeRequest()
        assertEquals("/api/chat", sent.url.encodedPath)
        assertEquals("Bearer secret", sent.headers["Authorization"])
        val body = sent.body!!.utf8()
        listOf("\"role\":\"system\"", "\"stream\":false", "\"num_predict\":512").forEach { assertTrue(it in body) }
    }

    @Test
    fun `generate with no token sends no authorization header`() = runBlocking {
        server.enqueue(ok("""{"message":{"content":"x"}}"""))
        OllamaLlmProvider(http, source(), time).generate(request())
        assertNull(server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `malformed answers and missing models fail with a reason`() = runBlocking {
        server.enqueue(ok("not json"))
        assertTrue(OllamaLlmProvider(http, source(), time).generate(request()) is InferenceResult.Failed)
        server.enqueue(MockResponse.Builder().code(404).body("model not found").build())
        val failed = OllamaLlmProvider(http, source(), time).generate(request()) as InferenceResult.Failed
        assertTrue(failed.error.message.contains("404"))
    }

    @Test
    fun `a redirect is refused and never followed`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "http://example.invalid/steal").build())
        val failed = OllamaLlmProvider(http, source(), time).generate(request()) as InferenceResult.Failed
        assertTrue(failed.error is AppError.Blocked)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `unauthorised answers point at the token`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).build())
        val failed = OllamaLlmProvider(http, source(), time).generate(request()) as InferenceResult.Failed
        assertTrue(failed.error.message.contains("token"))
    }

    @Test
    fun `model names match with and without latest`() {
        assertTrue(hasModel(setOf("gemma3:latest"), "gemma3"))
        assertTrue(hasModel(setOf("gemma3:4b"), "gemma3:4b"))
        assertEquals(false, hasModel(setOf("gemma3:4b"), "gemma3"))
    }

    @Test
    fun `wav round trips and a streamed header is read to the end`() {
        val samples = shortArrayOf(1, -2, 300, -400)
        val wav = Wav.encode(samples, PcmFormat(24_000))
        val chunk = Wav.decode(wav)!!
        assertEquals(24_000, chunk.format.sampleRateHz)
        assertEquals(samples.toList(), chunk.samples.toList())
        val streamed = wav.copyOf().also { it[40] = -1; it[41] = -1; it[42] = -1; it[43] = -1 }
        assertEquals(samples.toList(), Wav.decode(streamed)!!.samples.toList())
        assertNull(Wav.decode(ByteArray(10)))
    }

    @Test
    fun `endpointer waits for speech then a pause`() {
        val endpointer = EnergyEndpointer(16_000)
        val quiet = ShortArray(1_600)
        val loud = ShortArray(1_600) { if (it % 2 == 0) 6_000 else -6_000 }
        repeat(4) { assertEquals(false, endpointer.feed(quiet)) }
        assertEquals(false, endpointer.heardSpeech)
        repeat(4) { assertEquals(false, endpointer.feed(loud)) }
        repeat(8) { assertEquals(false, endpointer.feed(quiet)) }
        assertTrue(endpointer.feed(quiet))
    }

    private suspend fun transcribe(frames: List<ShortArray>) =
        RemoteSpeechToText(http, source()).transcribe(flowOf(*frames.toTypedArray()), PcmFormat.SPEECH_16K).toList()

    @Test
    fun `speech that starts at once is still heard`() {
        val endpointer = EnergyEndpointer(16_000)
        val speech = ShortArray(1_600) { if (it % 2 == 0) 6_000 else -6_000 }
        repeat(5) { endpointer.feed(speech) }
        assertTrue(endpointer.heardSpeech)
        repeat(9) { endpointer.feed(ShortArray(1_600)) }
        assertTrue(endpointer.feed(ShortArray(1_600)))
    }

    private fun utterance(): List<ShortArray> {
        val quiet = ShortArray(1_600)
        val loud = ShortArray(1_600) { if (it % 2 == 0) 6_000 else -6_000 }
        return List(3) { quiet } + List(5) { loud } + List(12) { quiet }
    }

    @Test
    fun `speech to text uploads one wav and emits the final text`() = runBlocking {
        server.enqueue(ok("""{"text":" hello there "}"""))
        val events = transcribe(utterance())
        assertEquals(listOf<SpeechEvent>(SpeechEvent.Final("hello there")), events)
        val sent = server.takeRequest()
        assertEquals("/v1/audio/transcriptions", sent.url.encodedPath)
        assertTrue(sent.body!!.utf8().contains("faster-whisper"))
    }

    @Test
    fun `speech to text sends nothing when only quiet was heard`() = runBlocking {
        val quiet = List(10) { ShortArray(1_600) }
        val events = transcribe(quiet)
        assertTrue(events.isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `speech to text reports a server failure and server off`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(500).build())
        val failed = transcribe(utterance())
        assertEquals(VoiceError.ENGINE_FAILURE, (failed.single() as SpeechEvent.Failed).error)
        enabled = false
        val off = transcribe(utterance())
        assertTrue(off.single() is SpeechEvent.Failed)
    }

    @Test
    fun `text to speech turns the servers wav into chunks at its rate`() = runBlocking {
        val wav = Wav.encode(ShortArray(10_000) { 5 }, PcmFormat(24_000))
        server.enqueue(MockResponse.Builder().code(200).body(okio.Buffer().write(wav)).build())
        val chunks = RemoteSpeechSynthesizer(http, source()).synthesize("hello").toList()
        assertEquals(10_000, chunks.sumOf { it.samples.size })
        assertEquals(24_000, chunks.first().format.sampleRateHz)
        assertTrue(server.takeRequest().body!!.utf8().contains("\"input\":\"hello\""))
    }

    @Test
    fun `text to speech failure is a voice exception`() {
        server.enqueue(MockResponse.Builder().code(500).build())
        assertThrows(VoiceException::class.java) {
            runBlocking { RemoteSpeechSynthesizer(http, source()).synthesize("hello").toList() }
        }
    }
}
