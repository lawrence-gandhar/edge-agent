package com.personal.edgeagent.core.database

import com.personal.edgeagent.core.common.AppJson
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.map
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.state.CasResult
import com.personal.edgeagent.domain.state.SharedStateStore
import com.personal.edgeagent.domain.state.StateEntry
import com.personal.edgeagent.domain.state.StateScope
import kotlinx.serialization.json.JsonElement

private const val NOT_CREATED = -1L

/**
 * Shared state in Room. Values are encrypted with the row's identity as authenticated data, so a ciphertext copied to
 * another key fails to decrypt. The version stays plain: that is what lets one SQL statement decide a race.
 */
class RoomSharedStateStore(private val dao: SharedStateDao, private val cipher: FieldCipher) : SharedStateStore {
    override suspend fun read(scope: StateScope, key: String): AppResult<StateEntry?> {
        val row = dao.find(scope.id, key) ?: return AppResult.Success(null)
        return open(row).map { it }
    }

    override suspend fun compareAndSet(
        scope: StateScope,
        key: String,
        expectedVersion: Long,
        value: JsonElement,
        updatedBy: String,
        nowMillis: Long,
    ): AppResult<CasResult> = cipher.encrypt(value.toString(), context(scope.id, key)).andThen { sealed ->
        val won = if (expectedVersion == 0L) {
            dao.insertIfAbsent(SharedStateEntity(scope.id, key, sealed, 1, updatedBy, nowMillis)) != NOT_CREATED
        } else {
            dao.updateIfVersion(scope.id, key, expectedVersion, sealed, updatedBy, nowMillis) == 1
        }
        if (won) {
            AppResult.Success(CasResult.Ok(StateEntry(scope, key, value, expectedVersion + 1, updatedBy, nowMillis)))
        } else {
            read(scope, key).map { CasResult.Conflict(it) }
        }
    }

    override suspend fun all(): AppResult<List<StateEntry>> {
        val opened = dao.all().map(::open)
        val failure = opened.firstOrNull { it is AppResult.Failure }
        return failure as? AppResult.Failure ?: AppResult.Success(opened.map { (it as AppResult.Success).value })
    }

    private fun open(row: SharedStateEntity): AppResult<StateEntry> =
        cipher.decrypt(row.encryptedValue, context(row.scope, row.key)).map { plain ->
            val value = AppJson.instance.parseToJsonElement(plain)
            StateEntry(scopeOf(row.scope), row.key, value, row.version, row.updatedBy, row.updatedAtMillis)
        }

    private fun context(scopeId: String, key: String) = "shared_state:$scopeId/$key"
}

/** Maps the stored scope text back to a scope; the text is only ever written by [StateScope.id]. */
internal fun scopeOf(id: String): StateScope = when {
    id == StateScope.Global.id -> StateScope.Global
    id.startsWith("plan:") -> StateScope.Plan(id.removePrefix("plan:"))
    id.startsWith("workflow:") -> StateScope.Workflow(id.removePrefix("workflow:"))
    else -> error("Unknown scope '$id'")
}
