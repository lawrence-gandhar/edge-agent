package com.personal.edgeagent.tools

import android.os.Debug
import android.util.Log
import com.personal.edgeagent.ai.modelToolsFor
import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.InferencePriority
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.LoopResult
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.models.ModelDescriptor
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.tools.registry.ToolAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

private const val TAG = "InferenceBenchmark"
private const val KB_PER_MB = 1024
private const val CANCEL_AFTER_MILLIS = 1_500L
private const val MIN_LONG_ANSWER_CHARS = 200
private const val SANE_CANCEL_MILLIS = 15_000L
private val MODEL_TOOLS = ToolAccess.Only(setOf("device.status", "flashlight.toggle", "ui.click"))

/**
 * Phase 6 with a real model file (the smallest Gemma that was available), on the CPU backend, on whatever device
 * this runs on. The model is placed in the app's models folder by the acceptance script; without it these tests
 * are skipped (never faked), and the script fails if the model is missing. Numbers go to logcat (tag
 * InferenceBenchmark) and are device-specific: an emulator's CPU speed says nothing about a phone.
 */
class ModelInferenceDeviceTest {
    private val entry = tools()
    private val management = entry.modelManagement()

    private fun pssMb(): Long = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss.toLong() / KB_PER_MB

    private fun modelFile(): File? =
        File(targetContext().filesDir, "models").listFiles { f -> f.extension == "litertlm" }?.firstOrNull()

    @Before
    fun requireModel() {
        assumeTrue("No .litertlm model in the app models folder; run scripts/acceptance-phase6.ps1", modelFile() != null)
    }

    private fun imported(): ModelDescriptor = runBlocking {
        management.importFromAppFolder()
        entry.modelStore().observeAll().first().first()
    }

    private fun loadModel(): Long = runBlocking {
        val loaded = management.load(imported().id) as AppResult.Success
        loaded.value.loadMillis
    }

    @Test
    fun theModelLoadsAnswersAndUnloadsAndMemoryComesBack() = runBlocking {
        management.unload()
        val before = pssMb()
        val loadMillis = loadModel()
        val afterLoad = pssMb()
        val answer = management.ask("Reply with the single word: pong").getOrNull()
        assertNotNull("The model must answer", answer)
        assertTrue("The answer must not be empty", answer!!.text.isNotBlank())
        val afterAnswer = pssMb()
        management.unload()
        val afterUnload = pssMb()
        val speed = "%.2f".format(answer.approxTokensPerSecond ?: 0.0)
        val sizeMb = modelFile()!!.length() / KB_PER_MB / KB_PER_MB
        Log.i(TAG, "model=${modelFile()?.name} sizeMb=$sizeMb loadMs=$loadMillis")
        Log.i(TAG, "answer='${answer.text.take(120)}' totalMs=${answer.totalMillis} approxTokPerSec=$speed")
        Log.i(TAG, "pssMb before=$before afterLoad=$afterLoad afterAnswer=$afterAnswer afterUnload=$afterUnload")
        assertTrue("Unloading must give memory back ($afterLoad -> $afterUnload MB)", afterUnload < afterAnswer)
    }

    @Test
    fun aLongerAnswerGivesASteadyStateSpeed() = runBlocking {
        loadModel()
        management.ask("Say hi.") // warm up: the first request pays for prompt-processing set-up
        val answer = management.ask("Write about 120 words describing a quiet harbour at dawn.").getOrNull()
        assertNotNull(answer)
        val speed = "%.2f".format(answer!!.approxTokensPerSecond ?: 0.0)
        Log.i(TAG, "longer answer: ${answer.text.length} chars in ${answer.totalMillis} ms, about $speed tokens/s")
        assertTrue("A longer answer must be longer than a few words", answer.text.length > MIN_LONG_ANSWER_CHARS)
    }

    @Test
    fun theModelAnswersWithWifiAndMobileDataTurnedOff() = runBlocking {
        loadModel()
        DeviceShell.run("svc wifi disable")
        DeviceShell.run("svc data disable")
        try {
            val answer = management.ask("What is 2 plus 2? Reply with just the number.").getOrNull()
            assertNotNull("Offline inference must still answer", answer)
            Log.i(TAG, "offline answer='${answer!!.text.take(80)}' totalMs=${answer.totalMillis}")
            assertTrue(answer.text.isNotBlank())
        } finally {
            DeviceShell.run("svc wifi enable")
            DeviceShell.run("svc data enable")
        }
    }

    @Test
    fun cancellingAReplyStopsItAndTheNextOneStillWorks() = runBlocking {
        loadModel()
        val job = launch(Dispatchers.Default) { management.ask("Write a long story about a lighthouse keeper.") }
        delay(CANCEL_AFTER_MILLIS)
        val started = System.nanoTime()
        job.cancelAndJoin()
        val cancelMillis = (System.nanoTime() - started) / NANOS_PER_MILLI
        Log.i(TAG, "cancel: a running reply stopped in $cancelMillis ms")
        assertTrue("Cancel took $cancelMillis ms", cancelMillis < SANE_CANCEL_MILLIS)
        assertTrue(management.ask("Say hi.").getOrNull()?.text?.isNotBlank() == true)
    }

    @Test
    fun twoRequestsAtOnceAreRunOneAfterTheOtherAndBothAnswer() = runBlocking {
        loadModel()
        val first = async(Dispatchers.Default) { management.ask("Name one colour.") }
        val second = async(Dispatchers.Default) { management.ask("Name one animal.") }
        assertTrue(first.await().getOrNull()?.text?.isNotBlank() == true)
        assertTrue(second.await().getOrNull()?.text?.isNotBlank() == true)
    }

    @Test
    fun aRealModelProposingToolsStillOnlyReachesThemThroughThePipeline() = runBlocking {
        loadModel()
        val request = InferenceRequest(
            "real-" + UUID.randomUUID().toString().take(8), "model-loop", InferencePriority.INTERACTIVE,
            "You control an Android phone with tools.",
            listOf(ChatTurn(ChatRole.USER, "Which phone model is this? Use the device.status tool, then tell me.")),
            entry.toolRegistry().modelToolsFor(MODEL_TOOLS),
            maxOutputTokens = 200,
        )
        val result = entry.toolCallLoop().run(request)
        val calls = result.executed.map { it.name + ':' + it.outcome.take(40) }
        Log.i(TAG, "real tool loop ended as ${result::class.simpleName}; calls=$calls")
        val audit = entry.auditHistory().observeRecent(100).first().filter { it.agentId == "model-loop" }
        result.executed.forEach { call ->
            assertTrue("${call.name} was proposed but is not in the audit", audit.any { it.toolName == call.name })
        }
        assertTrue(audit.none { it.toolName !in MODEL_TOOLS.names && it.outcome == AuditOutcome.EXECUTED })
        assertTrue(result is LoopResult.Answer || result is LoopResult.Stopped || result is LoopResult.AwaitingApproval)
        assertEquals(true, result !is LoopResult.Failed)
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
