package com.personal.edgeagent.domain.memory

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.Flow

/** The long-lived tiers the person can inspect (docs/MEMORY_ARCHITECTURE.md section 1). */
enum class MemoryTier(val label: String) {
    CONVERSATION("Conversation"),
    LONG_TERM("Long-term memory"),
    EXECUTION("Execution history"),
}

/** Why something is being remembered. Without one nothing is written (no silent accumulation). */
enum class MemoryIntent { USER_ASKED, WORKFLOW_DECLARED }

data class MemoryItem(
    val id: String,
    val content: String,
    val tags: Set<String>,
    val intent: MemoryIntent,
    val createdAtMillis: Long,
)

data class ConversationTurn(
    val id: String,
    val sessionId: String,
    val role: String,
    val text: String,
    val atMillis: Long,
)

/** One row of the Shared Memory screen: a short preview, never the whole content. */
data class MemoryEntry(
    val id: String,
    val tier: MemoryTier,
    val preview: String,
    val atMillis: Long,
    val sizeBytes: Int,
)

data class TierSummary(val tier: MemoryTier, val count: Int, val sizeBytes: Long)

interface MemoryItemStore {
    suspend fun insert(item: MemoryItem): AppResult<Unit>
    suspend fun recent(limit: Int): AppResult<List<MemoryItem>>
    suspend fun withTag(tag: String, limit: Int): AppResult<List<MemoryItem>>
    suspend fun delete(id: String)
    suspend fun deleteAll()
    suspend fun deleteOlderThan(cutoffMillis: Long): Int
    suspend fun count(): Int
    suspend fun sizeBytes(): Long
}

interface ConversationStore {
    suspend fun append(turn: ConversationTurn): AppResult<Unit>
    suspend fun recent(sessionId: String, limit: Int): AppResult<List<ConversationTurn>>
    suspend fun all(limit: Int): AppResult<List<ConversationTurn>>
    suspend fun delete(id: String)
    suspend fun deleteAll()
    suspend fun deleteOlderThan(cutoffMillis: Long): Int
    suspend fun count(): Int
    suspend fun sizeBytes(): Long

    /** Keeps only the newest [keep] turns of a session, so a conversation stays bounded. */
    suspend fun trim(sessionId: String, keep: Int)
}

/** How long each tier keeps things. A null period means "until deleted". */
data class RetentionSettings(
    val conversationDays: Int? = DEFAULT_CONVERSATION_DAYS,
    val longTermDays: Int? = null,
    val executionDays: Int? = DEFAULT_EXECUTION_DAYS,
) {
    companion object {
        const val DEFAULT_CONVERSATION_DAYS = 7
        const val DEFAULT_EXECUTION_DAYS = 30
    }
}

interface RetentionSettingsStore {
    val settings: Flow<RetentionSettings>
    suspend fun update(settings: RetentionSettings)
}

/** The Shared Memory screen's whole view of memory. */
interface MemoryManager {
    val summaries: Flow<List<TierSummary>>
    val retention: Flow<RetentionSettings>
    suspend fun entries(tier: MemoryTier, limit: Int): List<MemoryEntry>
    suspend fun deleteEntry(tier: MemoryTier, id: String)
    suspend fun deleteTier(tier: MemoryTier)
    suspend fun deleteAll()
    suspend fun remember(text: String, tags: Set<String>): AppResult<Unit>
    suspend fun applyRetention(): Int
    suspend fun setRetention(settings: RetentionSettings)
}
