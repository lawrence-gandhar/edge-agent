package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.SystemTimeProvider
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.withTimeoutResult
import java.time.Duration

/**
 * The single entry point for inference: route to a local provider, fit the request to its window, wait for the
 * scheduler, enforce the request's timeout. When nothing local can answer the result says why; nothing is tried
 * beyond the on-device providers.
 */
class InferenceGateway(
    private val manager: ModelManager,
    private val router: ModelRouter,
    private val scheduler: InferenceScheduler,
    private val contextWindow: ContextWindowManager,
    private val recorder: InferenceRecorder? = null,
    private val time: TimeProvider = SystemTimeProvider,
) : InferenceGenerator {
    override suspend fun generate(request: InferenceRequest): InferenceResult {
        val started = time.now()
        val route = router.route(manager.states())
        val result = when (route) {
            is Route.NoProvider -> InferenceResult.Unavailable(route.reasons.joinToString("; "))
            is Route.Use -> generateWith(route, request)
        }
        recorder?.record(request, (route as? Route.Use)?.provider, result, Duration.between(started, time.now()))
        return result
    }

    private suspend fun generateWith(route: Route.Use, request: InferenceRequest): InferenceResult {
        val provider = manager.provider(route.provider) ?: return InferenceResult.Unavailable("Provider vanished")
        return when (val fit = contextWindow.fit(request, route.capabilities.contextWindowTokens)) {
            is FitResult.TooLarge -> InferenceResult.Failed(AppError.InvalidArgument(fit.reason))
            is FitResult.Fits -> schedule(provider, fit.request)
        }.also { manager.markUsed() }
    }

    private suspend fun schedule(provider: LLMProvider, request: InferenceRequest): InferenceResult =
        scheduler.run(request.priority) {
            when (val timed = withTimeoutResult(request.timeout.toMillis()) { provider.generate(request) }) {
                is AppResult.Success -> timed.value
                is AppResult.Failure -> InferenceResult.Failed(timed.error)
            }
        }
}
