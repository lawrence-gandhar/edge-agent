package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.LogStatus
import com.personal.edgeagent.core.testing.FakeLlmProvider
import com.personal.edgeagent.core.testing.FakeModelStore
import com.personal.edgeagent.core.testing.FakeStructuredLogger
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.fakeModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class InferenceRecorderTest {
    private val logger = FakeStructuredLogger()
    private val time = FakeTimeProvider()
    private val provider = FakeLlmProvider()
    private val request = InferenceRequest(
        "req", "writer", InferencePriority.INTERACTIVE, "Be brief.", listOf(ChatTurn(ChatRole.USER, "hi")),
    )

    private suspend fun TestScope.gateway(loaded: Boolean): InferenceGateway {
        val scheduler = InferenceScheduler()
        val manager = ModelManager(listOf(provider), FakeModelStore(listOf(fakeModel())), scheduler, backgroundScope)
        if (loaded) manager.load("m1")
        return InferenceGateway(
            manager, ModelRouter(listOf(provider.id)), scheduler, ContextWindowManager(),
            InferenceRecorder(logger, time), time,
        )
    }

    @Test
    fun anAnswerIsLoggedWithModelAndTokenUsage() = runTest {
        provider.replyWithUsage("Hello", TokenUsage(10, 5))
        gateway(loaded = true).generate(request)
        val row = logger.entries.single()
        assertEquals(LogStatus.SUCCEEDED, row.status)
        assertEquals("writer", row.agentId)
        assertEquals(provider.id.value, row.modelName)
        assertEquals(15, row.tokenUsage)
        assertTrue(row.durationMillis != null)
    }

    @Test
    fun theReplyTextIsNeverLogged() = runTest {
        provider.reply("a secret answer")
        gateway(loaded = true).generate(request)
        assertTrue(logger.entries.none { it.message.contains("secret") || it.error?.contains("secret") == true })
    }

    @Test
    fun aFailureIsLoggedWithItsErrorAndNoTokens() = runTest {
        provider.failWith(AppError.Unavailable("model crashed"))
        gateway(loaded = true).generate(request)
        val row = logger.entries.single()
        assertEquals(LogStatus.FAILED, row.status)
        assertEquals("model crashed", row.error)
        assertNull(row.tokenUsage)
    }

    @Test
    fun noModelIsLoggedAsDeniedWithTheReasonAndNoModelName() = runTest {
        provider.availability = ProviderAvailability.Unavailable("no model installed")
        gateway(loaded = false).generate(request)
        val row = logger.entries.single()
        assertEquals(LogStatus.DENIED, row.status)
        assertNull(row.modelName)
        assertTrue(row.error!!.contains("no model installed"))
    }

    @Test
    fun theDurationComesFromTheClock() = runTest {
        provider.reply("ok")
        val slow = Duration.ofMillis(250)
        val recorder = InferenceRecorder(logger, time)
        recorder.record(request, provider.id, InferenceResult.Text("ok", null), slow)
        assertEquals(250L, logger.entries.single().durationMillis)
    }
}
