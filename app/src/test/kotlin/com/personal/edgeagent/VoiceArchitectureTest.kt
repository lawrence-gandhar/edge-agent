package com.personal.edgeagent

import org.junit.Test

private val VOICE_MODULES = listOf("voice/runtime", "voice/provider-sherpa")
private const val ROOT = "com.personal.edgeagent"

private fun domainVoiceFiles() = productionFiles.filter { "/domain/voice/" in it.normalizedPath }

/** Layer rules for the voice extension (docs/VOICE_ARCHITECTURE.md section 2, ADR-043 to 045). */
class VoiceArchitectureTest {
    @Test
    fun scansTheVoiceSources() {
        val sources = VOICE_MODULES.map(::filesIn) + listOf(domainVoiceFiles())
        sources.forEach { check(it.isNotEmpty()) { "No voice sources found; the rules would pass vacuously" } }
    }

    /** Voice is another way to type: it reaches agents through the supervisor and can never decide an approval. */
    @Test
    fun voiceKnowsNeitherTheEngineTheToolsNorTheApprovalDecision() {
        (VOICE_MODULES.flatMap(::filesIn) + domainVoiceFiles())
            .assertNoImportStartingWith(
                "$ROOT.execution", "$ROOT.tools", "$ROOT.core.security", "$ROOT.core.database",
                "$ROOT.core.platform", "$ROOT.core.datastore", "$ROOT.presentation", "$ROOT.agents",
                "$ROOT.workflow", "$ROOT.ai", "$ROOT.domain.security.ApprovalResolver",
            )
    }

    @Test
    fun voiceNeverTouchesTheNetwork() {
        VOICE_MODULES.flatMap(::filesIn).assertNoImportStartingWith(
            "java.net", "javax.net", "android.net", "okhttp3", "retrofit2", "io.ktor", "com.google.firebase",
        )
    }

    @Test
    fun theVoiceRuntimeIsPlainKotlinOverTheDomain() {
        filesIn("voice/runtime").assertNoImportStartingWith("android.", "androidx.", "com.k2fsa", "$ROOT.voice.sherpa")
    }

    /** Every runtime is imported by exactly one module, so replacing the engine touches that module only. */
    @Test
    fun theSpeechEngineIsImportedOnlyByItsProvider() {
        productionFiles.filterNot { it.normalizedPath.contains("/voice/provider-sherpa/src/main/") }
            .assertNoImportStartingWith("com.k2fsa")
    }

    @Test
    fun onlyTheAppOpensTheMicrophoneOrTheSpeaker() {
        productionFiles.filterNot { it.normalizedPath.contains("/app/src/main/") }.assertNoImportStartingWith(
            "android.media.AudioRecord", "android.media.AudioTrack", "android.media.AudioFocusRequest",
            "android.speech",
        )
    }

    @Test
    fun noOtherLayerImportsAVoiceImplementation() {
        listOf("agents", "execution", "workflow", "presentation", "tools/registry").flatMap(::filesIn)
            .assertNoImportStartingWith("$ROOT.voice")
    }
}
