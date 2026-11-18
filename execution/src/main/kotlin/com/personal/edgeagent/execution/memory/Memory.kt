package com.personal.edgeagent.execution.memory

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.agent.AgentSupervisor
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.memory.ConversationStore
import com.personal.edgeagent.domain.memory.ConversationTurn
import com.personal.edgeagent.domain.memory.MemoryIntent
import com.personal.edgeagent.domain.memory.MemoryItem
import com.personal.edgeagent.domain.memory.MemoryItemStore

/** What someone wants remembered. [intent] is null when nobody said why, and that is refused. */
data class MemoryDraft(val text: String, val tags: Set<String>, val intent: MemoryIntent?)

/**
 * The only way anything reaches long-term memory (docs/MEMORY_ARCHITECTURE.md section 2). A write needs a reason: the
 * person asked, or a workflow declared it. There is no silent accumulation, and nothing is collected by default.
 */
class MemoryWriter(
    private val items: MemoryItemStore,
    private val ids: IdGenerator,
    private val time: TimeProvider,
) {
    suspend fun write(draft: MemoryDraft): AppResult<MemoryItem> {
        val text = draft.text.trim()
        val intent = draft.intent
        val problem = if (intent == null) NO_REASON else problemWith(text, draft.tags)
        return if (problem != null || intent == null) refuse(problem.orEmpty()) else store(text, draft.tags, intent)
    }

    private suspend fun store(text: String, tags: Set<String>, intent: MemoryIntent): AppResult<MemoryItem> {
        val item = MemoryItem(ids.newId(), text, normalised(tags), intent, time.now().toEpochMilli())
        return when (val stored = items.insert(item)) {
            is AppResult.Success -> AppResult.Success(item)
            is AppResult.Failure -> stored
        }
    }

    private fun problemWith(text: String, tags: Set<String>): String? = when {
        text.isEmpty() -> "There is nothing to remember"
        text.length > MAX_TEXT -> "A memory can be at most $MAX_TEXT characters"
        tags.size > MAX_TAGS -> "A memory can have at most $MAX_TAGS tags"
        normalised(tags).any { !TAG_SHAPE.matches(it) } -> "Tags use letters, digits and dashes only"
        else -> null
    }

    private fun normalised(tags: Set<String>) = tags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    private fun refuse(message: String): AppResult<MemoryItem> = failure(AppError.InvalidArgument(message))

    companion object {
        private const val NO_REASON = "Nothing is remembered without a reason"
        const val MAX_TEXT = 2_000
        const val MAX_TAGS = 8
        private val TAG_SHAPE = Regex("[a-z0-9-]{1,24}")
    }
}

/** Deterministic retrieval: newest first, or by tag. There is no ranking model and no embedding (ADR-036). */
class MemoryReader(private val items: MemoryItemStore) {
    suspend fun recent(limit: Int): List<MemoryItem> = (items.recent(limit) as? AppResult.Success)?.value.orEmpty()

    suspend fun byTag(tag: String, limit: Int): List<MemoryItem> =
        (items.withTag(tag.trim().lowercase(), limit) as? AppResult.Success)?.value.orEmpty()
}

/** Keeps what the person asked and what the supervisor answered, nothing else, and only the last turns of a session. */
class ConversationRecorder(
    private val store: ConversationStore,
    private val ids: IdGenerator,
    private val time: TimeProvider,
    private val sessionId: String,
) {
    suspend fun record(role: String, text: String) {
        val turn = ConversationTurn(ids.newId(), sessionId, role, text.take(MAX_TURN_TEXT), time.now().toEpochMilli())
        if (store.append(turn) is AppResult.Success) store.trim(sessionId, MAX_TURNS)
    }

    companion object {
        const val MAX_TURNS = 40
        const val MAX_TURN_TEXT = 1_000
        const val USER = "user"
        const val ASSISTANT = "assistant"
    }
}

/**
 * Wraps the supervisor so each request and its final answer are kept as conversation turns. Raw tool output never goes
 * through here: the answer is the supervisor's own short text.
 */
class RecordingSupervisor(
    private val delegate: AgentSupervisor,
    private val recorder: ConversationRecorder,
) : AgentSupervisor {
    override suspend fun handle(request: String): SupervisorReport {
        recorder.record(ConversationRecorder.USER, request)
        return delegate.handle(request).also { recorder.record(ConversationRecorder.ASSISTANT, it.answer) }
    }
}
