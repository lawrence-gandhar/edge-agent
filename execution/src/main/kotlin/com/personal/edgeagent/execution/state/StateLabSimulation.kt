package com.personal.edgeagent.execution.state

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.domain.state.SharedStateAccess
import com.personal.edgeagent.domain.state.StateAccessGrant
import com.personal.edgeagent.domain.state.StateLab
import com.personal.edgeagent.domain.state.StateLabReport
import com.personal.edgeagent.domain.state.StateScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicInteger

const val LAB_PLAN = "state-lab"
const val LAB_LAST_REPORT_KEY = "last-report"
const val MAX_LAB_WRITERS = 50
const val MAX_LAB_INCREMENTS = 500

/**
 * Simulated agents increment one counter at the same time through the real [SharedStateManager], the real CAS loop
 * and the real database. If any update were lost or invented, the counter would differ from the number of updates
 * that reported success. The result is also saved as state, so it survives a process restart (that is the demo).
 */
class StateLabSimulation(
    private val manager: SharedStateManager,
    private val updater: CasUpdater,
    private val dispatchers: DispatcherProvider,
    private val time: TimeProvider,
    private val ids: IdGenerator,
) : StateLab {
    private val scope = StateScope.Plan(LAB_PLAN)

    override suspend fun run(writers: Int, incrementsEach: Int): AppResult<StateLabReport> {
        val invalid = writers !in 1..MAX_LAB_WRITERS || incrementsEach !in 1..MAX_LAB_INCREMENTS
        if (invalid) {
            val limits = "1-$MAX_LAB_WRITERS writers and 1-$MAX_LAB_INCREMENTS increments"
            return failure(AppError.InvalidArgument("Use $limits"))
        }
        val counterKey = "counter-" + ids.newId()
        val startedAt = time.now().toEpochMilli()
        val conflictsBefore = updater.conflicts
        val succeeded = AtomicInteger()
        withContext(dispatchers.default) { runWriters(writers, incrementsEach, counterKey, succeeded) }
        val conflicts = updater.conflicts - conflictsBefore
        return summarize(writers, incrementsEach, counterKey, succeeded.get(), conflicts, startedAt)
    }

    private suspend fun runWriters(writers: Int, incrementsEach: Int, key: String, succeeded: AtomicInteger) =
        coroutineScope {
            (1..writers).map { writer ->
                async {
                    val access = manager.accessFor(StateAccessGrant(scope, "writer-$writer"))
                    repeat(incrementsEach) {
                        if (increment(access, key) is AppResult.Success) succeeded.incrementAndGet()
                    }
                }
            }.awaitAll()
        }

    private suspend fun increment(access: SharedStateAccess, key: String) =
        access.update(key) { current -> JsonPrimitive((current?.jsonPrimitive?.long ?: 0L) + 1) }

    private suspend fun summarize(
        writers: Int,
        incrementsEach: Int,
        key: String,
        succeeded: Int,
        conflicts: Int,
        startedAt: Long,
    ): AppResult<StateLabReport> {
        val reader = manager.accessFor(StateAccessGrant(scope, "lab"))
        return reader.read(key).fold(
            onSuccess = { entry ->
                val actual = entry?.value?.jsonPrimitive?.long ?: 0L
                val total = writers * incrementsEach
                val report = StateLabReport(
                    writers, incrementsEach, total.toLong(), actual, succeeded, total - succeeded, conflicts,
                    time.now().toEpochMilli() - startedAt,
                )
                saveReport(reader, report)
                AppResult.Success(report)
            },
            onFailure = { failure(it) },
        )
    }

    private suspend fun saveReport(access: SharedStateAccess, report: StateLabReport) {
        access.update(LAB_LAST_REPORT_KEY) { reportJson(report) }
    }

    private fun reportJson(report: StateLabReport): JsonElement = buildJsonObject {
        put("writers", report.writers)
        put("incrementsEach", report.incrementsEach)
        put("expected", report.expected)
        put("actual", report.actual)
        put("succeeded", report.succeeded)
        put("gaveUp", report.gaveUp)
        put("conflicts", report.conflicts)
        put("durationMillis", report.durationMillis)
        put("consistent", report.consistent)
    }
}
