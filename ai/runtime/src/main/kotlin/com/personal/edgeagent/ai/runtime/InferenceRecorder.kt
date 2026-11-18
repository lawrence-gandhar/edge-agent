package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogStatus
import com.personal.edgeagent.core.common.StructuredLogger
import com.personal.edgeagent.core.common.TimeProvider
import java.time.Duration

/**
 * Writes one structured log row for every model request: which model answered, how long it took and how many
 * tokens it used. Token counts are the provider's estimate (it reports no exact count); when it gives none the
 * field stays null. The prompt and the reply are never logged, only their sizes.
 */
class InferenceRecorder(private val logger: StructuredLogger, private val time: TimeProvider) {
    suspend fun record(request: InferenceRequest, provider: ProviderId?, result: InferenceResult, took: Duration) {
        logger.log(
            LogEntry(
                timestamp = time.now(),
                status = statusOf(result),
                message = "inference ${provider?.value ?: "none"}: ${result::class.simpleName}",
                agentId = request.agentId,
                durationMillis = took.toMillis(),
                error = (result as? InferenceResult.Failed)?.error?.message
                    ?: (result as? InferenceResult.Unavailable)?.reason,
                modelName = provider?.value,
                tokenUsage = tokensOf(result),
            ),
        )
    }

    private fun tokensOf(result: InferenceResult): Int? =
        (result as? InferenceResult.Text)?.usage?.let { it.promptTokensEstimate + it.outputTokensEstimate }

    private fun statusOf(result: InferenceResult): LogStatus = when (result) {
        is InferenceResult.Text -> LogStatus.SUCCEEDED
        is InferenceResult.Failed -> LogStatus.FAILED
        is InferenceResult.Unavailable -> LogStatus.DENIED
    }
}
