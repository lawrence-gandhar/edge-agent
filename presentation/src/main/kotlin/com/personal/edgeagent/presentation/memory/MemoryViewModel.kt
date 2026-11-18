package com.personal.edgeagent.presentation.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.memory.MemoryEntry
import com.personal.edgeagent.domain.memory.MemoryManager
import com.personal.edgeagent.domain.memory.MemoryTier
import com.personal.edgeagent.domain.memory.RetentionSettings
import com.personal.edgeagent.domain.memory.TierSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the person asked to delete and has not yet confirmed. Deleting is never one tap. */
sealed interface PendingDelete {
    data class Tier(val tier: MemoryTier) : PendingDelete

    data object Everything : PendingDelete
}

data class MemoryUiState(
    val summaries: List<TierSummary> = emptyList(),
    val retention: RetentionSettings = RetentionSettings(),
    val openTier: MemoryTier? = null,
    val entries: List<MemoryEntry> = emptyList(),
    val confirm: PendingDelete? = null,
    val message: String? = null,
)

/** The retention periods the screen offers; zero stands for "until I delete it". */
val RETENTION_CHOICES: List<Int> = listOf(1, 7, 30, 90, 0)

private const val STOP_TIMEOUT_MILLIS = 5_000L
private const val ENTRY_LIMIT = 50

private data class Mine(
    val openTier: MemoryTier? = null,
    val confirm: PendingDelete? = null,
    val message: String? = null,
)

/** The Shared Memory screen: look at each tier, delete from it, set how long things are kept. */
@HiltViewModel
class MemoryViewModel @Inject constructor(private val manager: MemoryManager) : ViewModel() {
    private val mine = MutableStateFlow(Mine())

    /** Bumped after every change, so the open list is read again. */
    private val reads = MutableStateFlow(0)

    val state: StateFlow<MemoryUiState> =
        combine(manager.summaries, manager.retention, mine, reads) { summaries, retention, local, _ ->
            MemoryUiState(summaries, retention, local.openTier, emptyList(), local.confirm, local.message)
        }.map { base -> base.copy(entries = base.openTier?.let { manager.entries(it, ENTRY_LIMIT) }.orEmpty()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), MemoryUiState())

    fun open(tier: MemoryTier) = mine.update {
        it.copy(openTier = tier.takeIf { opened -> opened != it.openTier }, message = null)
    }

    fun deleteEntry(entry: MemoryEntry) = launch { manager.deleteEntry(entry.tier, entry.id) }

    fun askDeleteTier(tier: MemoryTier) = mine.update { it.copy(confirm = PendingDelete.Tier(tier)) }

    fun askDeleteAll() = mine.update { it.copy(confirm = PendingDelete.Everything) }

    fun cancelDelete() = mine.update { it.copy(confirm = null) }

    fun confirmDelete() = launch {
        when (val pending = mine.value.confirm) {
            is PendingDelete.Tier -> manager.deleteTier(pending.tier)
            PendingDelete.Everything -> manager.deleteAll()
            null -> return@launch
        }
        mine.update { it.copy(confirm = null, message = "Deleted") }
    }

    fun remember(text: String, tags: String) = launch {
        val parsed = tags.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        when (val result = manager.remember(text, parsed)) {
            is AppResult.Success -> say("Remembered")
            is AppResult.Failure -> say(result.error.message)
        }
    }

    fun applyRetentionNow() = launch { say("Removed ${manager.applyRetention()} expired items") }

    fun setRetention(tier: MemoryTier, days: Int) = launch {
        val current = manager.retention.first()
        val period = days.takeIf { it > 0 }
        manager.setRetention(
            when (tier) {
                MemoryTier.CONVERSATION -> current.copy(conversationDays = period)
                MemoryTier.LONG_TERM -> current.copy(longTermDays = period)
                MemoryTier.EXECUTION -> current.copy(executionDays = period)
            },
        )
    }

    private fun say(text: String) {
        mine.update { it.copy(message = text) }
        reads.update { it + 1 }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            reads.update { it + 1 }
        }
    }
}
