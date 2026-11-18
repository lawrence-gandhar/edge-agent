package com.personal.edgeagent.tools

import android.content.pm.PackageManager
import android.os.Build
import com.personal.edgeagent.ai.modelToolsFor
import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.ai.runtime.InferencePriority
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.LoopResult
import com.personal.edgeagent.ai.runtime.PromptToolCallingCodec
import com.personal.edgeagent.ai.runtime.ProviderAvailability
import com.personal.edgeagent.ai.runtime.ProviderId
import com.personal.edgeagent.ai.runtime.ToolCallLoop
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.models.ModelDescriptor
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.tools.registry.ToolAccess
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

private val MODEL_TOOLS = ToolAccess.Only(setOf("device.status", "flashlight.toggle", "ui.click"))

private const val AUDIT_WINDOW = 100
private const val REFRESH_RUNS = 5
private const val MAX_REFRESH_MILLIS = 500L
private const val NANOS_PER_MILLI = 1_000_000L

private fun call(tool: String, args: String = "{}") = """{"tool_call": {"name": "$tool", "arguments": $args}}"""

/** A generator that says what a script says, so the real pipeline can be exercised without a model file. */
private class ScriptedGenerator(vararg replies: String) : InferenceGenerator {
    private val script = replies.toMutableList()
    override suspend fun generate(request: InferenceRequest): InferenceResult =
        InferenceResult.Text(if (script.isEmpty()) "done" else script.removeAt(0), null)
}

/**
 * Phase 6 on a real device without needing a model file: provider probes, the model table in the real database, and
 * the proof that whatever a model proposes goes through the one security pipeline.
 */
class InferenceDeviceTest {
    private val entry = tools()
    private val registry = entry.toolRegistry()

    private fun request(text: String, told: ToolAccess = MODEL_TOOLS) = InferenceRequest(
        "dev-" + UUID.randomUUID().toString().take(8), "test", InferencePriority.INTERACTIVE, "Be brief.",
        listOf(ChatTurn(ChatRole.USER, text)), registry.modelToolsFor(told),
    )

    private fun loopWith(vararg replies: String) =
        ToolCallLoop(ScriptedGenerator(*replies), PromptToolCallingCodec(), entry.modelToolInvoker())

    private fun modelAudit() =
        runBlocking { entry.auditHistory().observeRecent(AUDIT_WINDOW).first() }.filter { it.agentId == "model-loop" }

    @Test
    fun geminiNanoReportsItsRealAvailabilityWithoutCrashing() = runBlocking {
        val availability = entry.geminiNanoProvider().probe()
        val onEmulator = Build.FINGERPRINT.contains("generic") || Build.HARDWARE.contains("ranchu")
        if (onEmulator) {
            assertTrue("Nano must not work on an emulator: $availability", availability is ProviderAvailability.Unavailable)
        }
        entry.deviceCapabilities().refresh()
        val state = entry.deviceCapabilities().snapshot.value.stateOf(Capability.GEMINI_NANO)
        assertEquals(availability is ProviderAvailability.Available, state == CapabilityState.Available)
    }

    /** Every tool call refreshes all capabilities first, so a slow probe would slow every call. */
    @Test
    fun refreshingAllCapabilitiesStaysFastNowThatInferenceProbesAreIncluded() = runBlocking {
        entry.deviceCapabilities().refresh() // warm up
        val started = System.nanoTime()
        repeat(REFRESH_RUNS) { entry.deviceCapabilities().refresh() }
        val perRefresh = (System.nanoTime() - started) / NANOS_PER_MILLI / REFRESH_RUNS
        val nanoStarted = System.nanoTime()
        entry.geminiNanoProvider().probe()
        val nanoMillis = (System.nanoTime() - nanoStarted) / NANOS_PER_MILLI
        android.util.Log.i("InferenceBenchmark", "capability refresh: $perRefresh ms each; gemini probe alone: $nanoMillis ms")
        assertTrue("A refresh took $perRefresh ms", perRefresh < MAX_REFRESH_MILLIS)
    }

    /**
     * The installed app, not just the build output. Since ADR-050 the app holds INTERNET for the optional Server mode
     * (and only that); the other permissions the offline design forbids must still be absent.
     */
    @Test
    fun theInstalledAppRequestsNetworkOnlyForServerModeAndNoOtherForbiddenPermission() {
        val info = targetContext().packageManager.getPackageInfo(APP_ID, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions.orEmpty().toList()
        assertTrue("INTERNET is needed for Server mode: $requested", "android.permission.INTERNET" in requested)
        assertFalse("android.permission.SEND_SMS" in requested)
        assertFalse("android.permission.QUERY_ALL_PACKAGES" in requested)
    }

    /**
     * Behaviour, not paperwork: with the person's settings in the default On-this-phone mode the server provider is
     * switched off by construction, so it answers Unavailable and makes no request.
     */
    @Test
    fun inTheDefaultModeTheServerProviderIsOffAndAnswersNothing() = runBlocking {
        entry.settings().update { it.copy(inferenceMode = InferenceMode.LOCAL) }
        val provider = entry.modelManager().provider(ProviderId.OLLAMA_REMOTE)!!
        assertTrue(provider.probe() is ProviderAvailability.Unavailable)
        val request = InferenceRequest(
            UUID.randomUUID().toString(), "test", InferencePriority.INTERACTIVE, "", listOf(ChatTurn(ChatRole.USER, "hi")),
        )
        assertTrue(provider.generate(request) is InferenceResult.Unavailable)
    }

    @Test
    fun theLocalRuntimeCapabilityMatchesThisDevicesAbi() = runBlocking {
        entry.deviceCapabilities().refresh()
        val supported = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
        assertEquals(supported, entry.deviceCapabilities().snapshot.value.isAvailable(Capability.LOCAL_MODEL_RUNTIME))
    }

    @Test
    fun anImportedModelsMetadataSurvivesInTheRealDatabase() = runBlocking {
        val store = entry.modelStore()
        val id = "device-test-" + UUID.randomUUID().toString().take(8)
        val model = ModelDescriptor(id, "Round trip", "/nowhere/$id.litertlm", 42L, "ab".repeat(32), "litert-lm")
        store.upsert(model)
        assertEquals(model, store.find(id))
        assertTrue(store.observeAll().first().any { it.id == id })
        store.delete(id)
        assertEquals(null, store.find(id))
    }

    @Test
    fun withNoModelLoadedAnAskSaysWhyInsteadOfGuessing() = runBlocking {
        entry.modelManagement().unload()
        val result = entry.modelManagement().ask("hello")
        val failure = result as AppResult.Failure
        assertTrue(failure.error.message, "litert-lm" in failure.error.message)
    }

    @Test
    fun aModelProposedReadOnlyCallRunsThroughThePipelineAndIsAudited() = runBlocking {
        val loop = loopWith(call("device.status"), "The phone is fine.")
        val result = loop.run(request("what phone is this?")) as LoopResult.Answer
        assertEquals("The phone is fine.", result.text)
        assertTrue(result.executed.single().outcome.startsWith("success"))
        assertTrue(modelAudit().any { it.toolName == "device.status" && it.outcome == AuditOutcome.EXECUTED })
    }

    @Test
    fun aToolOutsideTheModelsAllowListIsRefusedByThePipeline() = runBlocking {
        val loop = loopWith(call("volume.set", """{"stream": "music", "percent": 100}"""), "ok")
        // The model is (wrongly) told about every tool, so only the pipeline's own allow-list stands in the way.
        val result = loop.run(request("make it loud", told = ToolAccess.All)) as LoopResult.Answer
        assertFalse(result.executed.single().outcome.startsWith("success"))
        assertTrue(modelAudit().any { it.toolName == "volume.set" && it.outcome == AuditOutcome.NOT_ALLOWED })
        assertFalse(modelAudit().any { it.toolName == "volume.set" && it.outcome == AuditOutcome.EXECUTED })
    }

    @Test
    fun aRiskyProposalIsNeverExecutedWithoutAHumanDecision() = runBlocking {
        val loop = loopWith(call("ui.click", """{"query": "Send"}"""), "ok")
        val result = loop.run(request("click send"))
        val outcome = modelAudit().first { it.toolName == "ui.click" }.outcome
        assertFalse("ui.click must not execute: $result", outcome == AuditOutcome.EXECUTED)
    }

    @Test
    fun theModelOnlyHearsAboutTheToolsItMayUse() {
        val names = registry.modelToolsFor(MODEL_TOOLS).map { it.name }
        assertEquals(listOf("device.status", "flashlight.toggle", "ui.click"), names)
    }
}
