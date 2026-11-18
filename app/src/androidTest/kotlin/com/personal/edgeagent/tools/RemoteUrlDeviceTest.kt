package com.personal.edgeagent.tools

import androidx.test.platform.app.InstrumentationRegistry
import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.InferencePriority
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.inference.SwitchResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/**
 * The language model on any Ollama address, given as the instrumentation argument `remoteUrl` (for example an ngrok
 * address). Language only: the speech server is not needed. Skipped when no address is given.
 */
class RemoteUrlDeviceTest {
    private val entry = tools()
    private val controller = entry.inferenceModeController()
    private val url = InstrumentationRegistry.getArguments().getString("remoteUrl")

    @After
    fun backToThePhone() = runBlocking {
        controller.switchTo(InferenceMode.LOCAL)
        Unit
    }

    @Test
    fun theLanguageModelAnswersFromTheGivenAddressThroughTheRealGraph() = runBlocking<Unit> {
        assumeTrue("pass -e remoteUrl <address>", !url.isNullOrBlank())
        entry.settings().update { it.copy(remote = it.remote.copy(baseUrl = url!!.trim())) }
        controller.grantConsent()
        val report = controller.test()
        assertTrue("language server: ${report.languageProblem}", report.languageOk)
        assertEquals(SwitchResult.Switched, controller.switchTo(InferenceMode.REMOTE))
        val ask = InferenceRequest(
            UUID.randomUUID().toString(), "test", InferencePriority.INTERACTIVE, "Answer in one word.",
            listOf(ChatTurn(ChatRole.USER, "What colour is the sky on a clear day?")),
        )
        val answer = entry.inferenceGateway().generate(ask)
        assertTrue("the server must answer: $answer", answer is InferenceResult.Text && answer.text.isNotBlank())
        android.util.Log.i("RemoteUrlDeviceTest", "answer from $url: ${(answer as InferenceResult.Text).text.take(80)}")
    }
}
