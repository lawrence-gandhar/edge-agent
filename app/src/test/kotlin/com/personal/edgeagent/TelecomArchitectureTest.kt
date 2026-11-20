package com.personal.edgeagent

import org.junit.Test

private const val ROOT = "com.personal.edgeagent"

/** Layer rules for the phone app and the call assistant (ADR-056). */
class TelecomArchitectureTest {
    @Test
    fun scansTheTelecomSources() {
        check(filesIn("tools/telecom").isNotEmpty()) { "No telecom sources found; the rules would pass vacuously" }
        check(productionFiles.any { "/domain/telecom/" in it.normalizedPath }) { "No domain telecom sources found" }
    }

    /** Telecom's `Call` objects never leave one module; everything else sees the domain's `CallInfo`. */
    @Test
    fun onlyTheTelecomModuleImportsAndroidTelecom() {
        productionFiles.filterNot { it.normalizedPath.contains("/tools/telecom/src/main/") }
            .assertNoImportStartingWith("android.telecom")
    }

    /** Agents, the engine and voice reach calls only through the domain interfaces and the registered tools. */
    @Test
    fun noOtherLayerImportsTheTelecomImplementation() {
        val layers = listOf("agents", "execution", "workflow", "voice/runtime", "voice/provider-sherpa")
        (layers + listOf("presentation", "tools/registry")).flatMap(::filesIn)
            .assertNoImportStartingWith("$ROOT.tools.telecom")
    }

    /** The module that touches the phone cannot approve, run tools or reach an agent: it only carries out commands. */
    @Test
    fun theTelecomModuleKnowsNeitherAgentsNorApprovals() {
        filesIn("tools/telecom").assertNoImportStartingWith(
            "$ROOT.agents", "$ROOT.execution", "$ROOT.workflow", "$ROOT.tools.registry", "$ROOT.domain.security",
            "$ROOT.core.security", "$ROOT.core.database",
        )
    }

    /** A call is never placed by the model or by voice on its own: the assistant and the voice code cannot dial. */
    @Test
    fun voiceAndTheAssistantCannotPlaceACall() {
        filesIn("voice/runtime").assertNoImportStartingWith("$ROOT.domain.telecom.CallPlacer")
    }
}
