package com.personal.edgeagent.remote.ollama

import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RemoteHealthCheckTest {
    private lateinit var server: MockWebServer

    @Before
    fun start() {
        server = MockWebServer().also { it.start() }
    }

    @After
    fun stop() = server.close()

    private fun settings(): RemoteInferenceSettings {
        val base = server.url("/").toString().trimEnd('/')
        return RemoteInferenceSettings(baseUrl = base, speechBaseUrl = base)
    }

    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()

    @Test
    fun `both servers fine`() = runBlocking {
        server.enqueue(ok("""{"models":[{"name":"gemma3:4b"}]}"""))
        val installed = """{"data":[{"id":"Systran/faster-whisper-small"},{"id":"speaches-ai/Kokoro-82M-v1.0-ONNX"}]}"""
        server.enqueue(ok(installed))
        val report = RemoteHealthCheck(RemoteHttp()).run(settings())
        assertTrue(report.languageOk && report.speechOk)
    }

    @Test
    fun `no speech address is reported without a request`() = runBlocking {
        server.enqueue(ok("""{"models":[{"name":"gemma3:4b"}]}"""))
        val base = server.url("/").toString().trimEnd('/')
        val report = RemoteHealthCheck(RemoteHttp()).run(RemoteInferenceSettings(baseUrl = base))
        assertTrue(report.languageOk)
        assertTrue(report.speechProblem!!.contains("No speech server address"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `missing models are named`() = runBlocking {
        server.enqueue(ok("""{"models":[]}"""))
        server.enqueue(ok("""{"data":[]}"""))
        val report = RemoteHealthCheck(RemoteHttp()).run(settings())
        assertTrue(report.languageProblem!!.contains("ollama pull gemma3:4b"))
        assertTrue(report.speechProblem!!.contains("faster-whisper-small"))
    }
}
