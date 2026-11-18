package com.personal.edgeagent.remote.ollama

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.inference.ConnectionReport
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings

/** Asks the servers named in the settings whether they answer. */
fun interface ConnectionTester {
    suspend fun run(settings: RemoteInferenceSettings): ConnectionReport
}

/**
 * Asks the two servers what they have, nothing more: the language server's model list and the speech server's
 * model list. No prompt and no audio is sent, so it is safe to run before the person has agreed to Server mode.
 */
class RemoteHealthCheck(private val http: RemoteHttp) : ConnectionTester {
    private companion object {
        const val NO_SPEECH_SERVER =
            "No speech server address set, so listening and speaking stay unavailable on the server"
    }

    override suspend fun run(settings: RemoteInferenceSettings): ConnectionReport =
        ConnectionReport(languageProblem(settings), speechProblem(settings))

    private suspend fun languageProblem(settings: RemoteInferenceSettings): String? =
        when (val reply = http.get(join(settings.baseUrl, "/api/tags"), settings.token)) {
            is AppResult.Failure -> reply.error.message
            is AppResult.Success -> missingModel(settings.model, installedModels(reply.value))
        }

    private fun missingModel(wanted: String, installed: Set<String>): String? =
        if (hasModel(installed, wanted)) null else "No model \"$wanted\" on the server. Run: ollama pull $wanted"

    private suspend fun speechProblem(settings: RemoteInferenceSettings): String? =
        if (!settings.hasSpeechServer) NO_SPEECH_SERVER else askSpeechServer(settings)

    private suspend fun askSpeechServer(settings: RemoteInferenceSettings): String? =
        when (val reply = http.get(join(settings.speechBaseUrl, "/v1/models"), settings.token)) {
            is AppResult.Failure -> reply.error.message
            is AppResult.Success -> missingSpeechModels(settings, reply.value.decodeToString())
        }

    private fun missingSpeechModels(settings: RemoteInferenceSettings, body: String): String? {
        val missing = listOf(settings.sttModel, settings.ttsModel).filter { it !in body }
        return if (missing.isEmpty()) null else "The speech server has not downloaded: ${missing.joinToString()}"
    }
}
