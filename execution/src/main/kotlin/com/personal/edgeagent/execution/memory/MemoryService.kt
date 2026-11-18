package com.personal.edgeagent.execution.memory

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.memory.ConversationStore
import com.personal.edgeagent.domain.memory.DatabaseCompactor
import com.personal.edgeagent.domain.memory.ExecutionHistory
import com.personal.edgeagent.domain.memory.MemoryEntry
import com.personal.edgeagent.domain.memory.MemoryIntent
import com.personal.edgeagent.domain.memory.MemoryItemStore
import com.personal.edgeagent.domain.memory.MemoryManager
import com.personal.edgeagent.domain.memory.MemoryTier
import com.personal.edgeagent.domain.memory.RetentionSettings
import com.personal.edgeagent.domain.memory.RetentionSettingsStore
import com.personal.edgeagent.domain.memory.TierSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

/** The retention periods, kept with the rest of the settings. Zero days (or "none") means keep until deleted. */
class SettingsRetentionStore(private val repository: SettingsRepository) : RetentionSettingsStore {
    override val settings: Flow<RetentionSettings> = repository.settings.map { it.toRetention() }

    override suspend fun update(settings: RetentionSettings) {
        repository.update {
            it.copy(
                executionRetentionDays = settings.executionDays ?: AppSettings.KEEP_FOREVER,
                conversationRetentionDays = settings.conversationDays ?: AppSettings.KEEP_FOREVER,
                longTermRetentionDays = settings.longTermDays ?: AppSettings.KEEP_FOREVER,
            )
        }
    }

    private fun AppSettings.toRetention() = RetentionSettings(
        conversationDays = conversationRetentionDays.takeIf { it > 0 },
        longTermDays = longTermRetentionDays.takeIf { it > 0 },
        executionDays = executionRetentionDays.takeIf { it > 0 },
    )
}

/** Pure: which rows are too old, given today and a period. */
object RetentionPolicy {
    private val day = TimeUnit.DAYS.toMillis(1)

    /** The moment before which things are expired, or null when this tier is kept until deleted. */
    fun cutoff(nowMillis: Long, days: Int?): Long? = days?.takeIf { it > 0 }?.let { nowMillis - it * day }
}

/**
 * What the Shared Memory screen and the daily retention job use. Each tier is a different store; this class is the one
 * place that knows how they differ, so a screen deals with tiers only.
 */
class MemoryService(
    private val items: MemoryItemStore,
    private val conversation: ConversationStore,
    private val history: ExecutionHistory,
    private val writer: MemoryWriter,
    private val retentionStore: RetentionSettingsStore,
    private val compactor: DatabaseCompactor,
    private val time: TimeProvider,
) : MemoryManager {
    private val changes = MutableStateFlow(0)

    override val summaries: Flow<List<TierSummary>> = changes.map { currentSummaries() }

    override val retention: Flow<RetentionSettings> get() = retentionStore.settings

    override suspend fun entries(tier: MemoryTier, limit: Int): List<MemoryEntry> = when (tier) {
        MemoryTier.CONVERSATION -> conversation.all(limit).getOrNull().orEmpty().map {
            MemoryEntry(it.id, tier, "${it.role}: ${preview(it.text)}", it.atMillis, it.text.toByteArray().size)
        }
        MemoryTier.LONG_TERM -> items.recent(limit).getOrNull().orEmpty().map {
            MemoryEntry(it.id, tier, preview(it.content), it.createdAtMillis, it.content.toByteArray().size)
        }
        MemoryTier.EXECUTION -> history.entries(limit)
    }

    override suspend fun deleteEntry(tier: MemoryTier, id: String) {
        when (tier) {
            MemoryTier.CONVERSATION -> conversation.delete(id)
            MemoryTier.LONG_TERM -> items.delete(id)
            MemoryTier.EXECUTION -> history.delete(id)
        }
        changes.value++
    }

    override suspend fun deleteTier(tier: MemoryTier) {
        when (tier) {
            MemoryTier.CONVERSATION -> conversation.deleteAll()
            MemoryTier.LONG_TERM -> items.deleteAll()
            MemoryTier.EXECUTION -> history.deleteAll()
        }
        changes.value++
    }

    /** Everything goes, then the freed space is given back so nothing readable is left in the file. */
    override suspend fun deleteAll() {
        MemoryTier.entries.forEach { deleteTier(it) }
        compactor.compact()
    }

    override suspend fun remember(text: String, tags: Set<String>): AppResult<Unit> {
        val written = writer.write(MemoryDraft(text, tags, MemoryIntent.USER_ASKED))
        changes.value++
        return when (written) {
            is AppResult.Success -> AppResult.Success(Unit)
            is AppResult.Failure -> written
        }
    }

    /** Deletes only what is older than each tier's period; a tier set to keep everything is not touched. */
    override suspend fun applyRetention(): Int {
        val settings = retentionStore.settings.first()
        val now = time.now().toEpochMilli()
        var removed = 0
        RetentionPolicy.cutoff(now, settings.conversationDays)?.let { removed += conversation.deleteOlderThan(it) }
        RetentionPolicy.cutoff(now, settings.longTermDays)?.let { removed += items.deleteOlderThan(it) }
        RetentionPolicy.cutoff(now, settings.executionDays)?.let { removed += history.deleteOlderThan(it) }
        changes.value++
        return removed
    }

    override suspend fun setRetention(settings: RetentionSettings) = retentionStore.update(settings)

    private suspend fun currentSummaries() = listOf(
        TierSummary(MemoryTier.CONVERSATION, conversation.count(), conversation.sizeBytes()),
        TierSummary(MemoryTier.LONG_TERM, items.count(), items.sizeBytes()),
        TierSummary(MemoryTier.EXECUTION, history.count(), history.sizeBytes()),
    )

    private fun preview(text: String) = text.replace('\n', ' ').take(PREVIEW_CHARS)

    private companion object {
        const val PREVIEW_CHARS = 80
    }
}
