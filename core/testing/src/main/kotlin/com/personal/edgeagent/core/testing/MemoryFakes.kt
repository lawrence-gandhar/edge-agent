package com.personal.edgeagent.core.testing

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.memory.ConversationStore
import com.personal.edgeagent.domain.memory.ConversationTurn
import com.personal.edgeagent.domain.memory.DatabaseCompactor
import com.personal.edgeagent.domain.memory.ExecutionHistory
import com.personal.edgeagent.domain.memory.MemoryEntry
import com.personal.edgeagent.domain.memory.MemoryItem
import com.personal.edgeagent.domain.memory.MemoryItemStore
import com.personal.edgeagent.domain.memory.MemoryManager
import com.personal.edgeagent.domain.memory.MemoryTier
import com.personal.edgeagent.domain.memory.RetentionSettings
import com.personal.edgeagent.domain.memory.TierSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Long-term memory in memory, with the same ordering rules as the Room store. */
class InMemoryMemoryItemStore : MemoryItemStore {
    val rows = mutableListOf<MemoryItem>()

    override suspend fun insert(item: MemoryItem): AppResult<Unit> {
        rows.removeAll { it.id == item.id }
        rows += item
        return AppResult.Success(Unit)
    }

    override suspend fun recent(limit: Int): AppResult<List<MemoryItem>> =
        AppResult.Success(rows.sortedByDescending { it.createdAtMillis }.take(limit))

    override suspend fun withTag(tag: String, limit: Int): AppResult<List<MemoryItem>> =
        AppResult.Success(rows.filter { tag in it.tags }.sortedByDescending { it.createdAtMillis }.take(limit))

    override suspend fun delete(id: String) {
        rows.removeAll { it.id == id }
    }

    override suspend fun deleteAll() = rows.clear()

    override suspend fun deleteOlderThan(cutoffMillis: Long): Int {
        val old = rows.filter { it.createdAtMillis < cutoffMillis }
        rows.removeAll(old)
        return old.size
    }

    override suspend fun count(): Int = rows.size

    override suspend fun sizeBytes(): Long = rows.sumOf { it.content.toByteArray().size.toLong() }
}

class InMemoryConversationStore : ConversationStore {
    val rows = mutableListOf<ConversationTurn>()

    override suspend fun append(turn: ConversationTurn): AppResult<Unit> {
        rows += turn
        return AppResult.Success(Unit)
    }

    override suspend fun recent(sessionId: String, limit: Int): AppResult<List<ConversationTurn>> =
        AppResult.Success(rows.filter { it.sessionId == sessionId }.sortedByDescending { it.atMillis }.take(limit))

    override suspend fun all(limit: Int): AppResult<List<ConversationTurn>> =
        AppResult.Success(rows.sortedByDescending { it.atMillis }.take(limit))

    override suspend fun delete(id: String) {
        rows.removeAll { it.id == id }
    }

    override suspend fun deleteAll() = rows.clear()

    override suspend fun deleteOlderThan(cutoffMillis: Long): Int {
        val old = rows.filter { it.atMillis < cutoffMillis }
        rows.removeAll(old)
        return old.size
    }

    override suspend fun count(): Int = rows.size

    override suspend fun sizeBytes(): Long = rows.sumOf { it.text.toByteArray().size.toLong() }

    override suspend fun trim(sessionId: String, keep: Int) {
        val mine = rows.filter { it.sessionId == sessionId }.sortedByDescending { it.atMillis }
        rows.removeAll(mine.drop(keep).toSet())
    }
}

/** Finished history as plain rows: (id, label, time). Live work never appears here, as in the Room version. */
class InMemoryExecutionHistory : ExecutionHistory {
    data class Row(val id: String, val label: String, val atMillis: Long)

    val rows = mutableListOf<Row>()

    override suspend fun entries(limit: Int): List<MemoryEntry> = rows.sortedByDescending { it.atMillis }
        .take(limit)
        .map { MemoryEntry(it.id, MemoryTier.EXECUTION, it.label, it.atMillis, it.label.length) }

    override suspend fun delete(id: String) {
        rows.removeAll { it.id == id }
    }

    override suspend fun deleteAll() = rows.clear()

    override suspend fun deleteOlderThan(cutoffMillis: Long): Int {
        val old = rows.filter { it.atMillis < cutoffMillis }
        rows.removeAll(old)
        return old.size
    }

    override suspend fun count(): Int = rows.size

    override suspend fun sizeBytes(): Long = rows.sumOf { it.label.length.toLong() }
}

class CountingCompactor : DatabaseCompactor {
    var compactions = 0
        private set

    override suspend fun compact() {
        compactions++
    }
}

/** A memory manager with a few rows per tier, recording what the screen deleted. */
class FakeMemoryManager : MemoryManager {
    private val rows = MutableStateFlow<List<MemoryEntry>>(emptyList())
    private val period = MutableStateFlow(RetentionSettings())
    val calls = mutableListOf<String>()

    fun fill(vararg entries: MemoryEntry) {
        rows.value = entries.toList()
    }

    override val summaries: Flow<List<TierSummary>> = rows.map { all ->
        MemoryTier.entries.map { tier ->
            val mine = all.filter { it.tier == tier }
            TierSummary(tier, mine.size, mine.sumOf { it.sizeBytes.toLong() })
        }
    }

    override val retention: Flow<RetentionSettings> get() = period

    override suspend fun entries(tier: MemoryTier, limit: Int) = rows.value.filter { it.tier == tier }.take(limit)

    override suspend fun deleteEntry(tier: MemoryTier, id: String) {
        calls += "deleteEntry $tier $id"
        rows.value = rows.value.filterNot { it.id == id }
    }

    override suspend fun deleteTier(tier: MemoryTier) {
        calls += "deleteTier $tier"
        rows.value = rows.value.filterNot { it.tier == tier }
    }

    override suspend fun deleteAll() {
        calls += "deleteAll"
        rows.value = emptyList()
    }

    override suspend fun remember(text: String, tags: Set<String>): AppResult<Unit> {
        calls += "remember $text $tags"
        if (text.isBlank()) return failure(AppError.InvalidArgument("There is nothing to remember"))
        rows.value = rows.value + MemoryEntry("new-${rows.value.size}", MemoryTier.LONG_TERM, text, 0L, text.length)
        return AppResult.Success(Unit)
    }

    override suspend fun applyRetention(): Int {
        calls += "applyRetention"
        return 0
    }

    override suspend fun setRetention(settings: RetentionSettings) {
        calls += "setRetention $settings"
        period.value = settings
    }
}
