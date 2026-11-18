package com.personal.edgeagent

import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.Test

/** Rules about what is logged and who may write it (Phase 10 observability). */
class ObservabilityArchitectureTest {
    /** The Logs screen only reads the log: no screen holds the write side, so none can forge a record. */
    @Test
    fun screensReadLogsButNeverWriteThem() {
        val screens = filesIn("presentation")
        check(screens.any { "LogHistory" in it.text }) { "Expected the Logs screen to read through LogHistory" }
        screens.assertTrue { "StructuredLogger" !in it.text }
    }

    /** Model use is recorded in one place, so the Logs screen can trust that a model row came from the gateway. */
    @Test
    fun modelUseIsLoggedOnlyByTheInferenceRecorder() {
        val writers = productionFiles.filter {
            "modelName =" in it.text && "LogEntry(" in it.text && !it.normalizedPath.contains("/core/database/")
        }
        check(writers.isNotEmpty()) { "Expected the recorder to write model rows" }
        writers.assertTrue { it.normalizedPath.endsWith("/ai/runtime/InferenceRecorder.kt") }
    }
}
