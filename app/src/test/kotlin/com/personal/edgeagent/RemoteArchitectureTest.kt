package com.personal.edgeagent

import org.junit.Test

private const val ROOT = "com.personal.edgeagent"
private const val REMOTE = "remote/ollama"

private fun outsideRemote() = productionFiles.filterNot { it.normalizedPath.contains("/$REMOTE/src/main/") }

/**
 * Layer rules for optional Server mode (ADR-050). The app may reach the person's own server, but only one module
 * knows how, so the rest of the code stays as offline-by-construction as before.
 */
class RemoteArchitectureTest {
    @Test
    fun scansTheRemoteSources() {
        check(filesIn(REMOTE).isNotEmpty()) { "No :remote:ollama sources found; the rules would pass vacuously" }
    }

    /** The only code that opens a connection lives in :remote:ollama. */
    @Test
    fun onlyTheRemoteModuleOpensConnections() {
        outsideRemote().assertNoImportStartingWith(
            "okhttp3", "retrofit2", "io.ktor", "javax.net", "com.google.firebase",
            "java.net.HttpURLConnection", "java.net.Socket", "java.net.http", "android.net.http",
        )
    }

    /** Nothing but the app (which wires it) may know the module exists: the layers stay free of any server code. */
    @Test
    fun onlyTheAppKnowsTheRemoteModule() {
        productionFiles.filterNot {
            it.normalizedPath.contains("/$REMOTE/src/main/") || it.normalizedPath.contains("/app/src/main/")
        }.assertNoImportStartingWith("$ROOT.remote")
    }

    /** A server's answer is text like any other: it never reaches the engine, the tools or an approval. */
    @Test
    fun theRemoteModuleKnowsOnlyTheDomainAndTheRuntime() {
        filesIn(REMOTE).assertNoImportStartingWith(
            "android.", "androidx.", "$ROOT.execution", "$ROOT.tools", "$ROOT.core.security", "$ROOT.core.database",
            "$ROOT.core.platform", "$ROOT.core.datastore", "$ROOT.presentation", "$ROOT.agents", "$ROOT.workflow",
            "$ROOT.voice", "$ROOT.ai.litert", "$ROOT.ai.gemini", "$ROOT.domain.security.ApprovalResolver",
        )
    }

    /** No audio is written by the module that sends it (ADR-045). */
    @Test
    fun theRemoteModuleWritesNoFiles() {
        filesIn(REMOTE).assertNoImportStartingWith("java.io.File", "java.nio.file", "okio.FileSystem")
    }
}
