package com.personal.edgeagent.presentation.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.edgeagent.domain.memory.MemoryEntry
import com.personal.edgeagent.domain.memory.MemoryTier
import com.personal.edgeagent.domain.memory.RetentionSettings
import com.personal.edgeagent.domain.memory.TierSummary
import com.personal.edgeagent.presentation.components.ScreenScaffold
import com.personal.edgeagent.presentation.components.SectionCard

const val MEMORY_TITLE = "Shared Memory"
const val MEMORY_VIEW_LABEL = "Show items"
const val MEMORY_HIDE_LABEL = "Hide items"
const val MEMORY_DELETE_TIER_LABEL = "Delete this tier"
const val MEMORY_DELETE_ALL_LABEL = "Delete everything"
const val MEMORY_DELETE_ITEM_LABEL = "Delete"
const val MEMORY_CONFIRM_LABEL = "Yes, delete"
const val MEMORY_KEEP_LABEL = "No, keep it"
const val MEMORY_REMEMBER_LABEL = "Remember this"
const val MEMORY_TEXT_LABEL = "Something to remember"
const val MEMORY_TAGS_LABEL = "Tags (optional)"
const val MEMORY_RETENTION_TITLE = "How long things are kept"
const val MEMORY_APPLY_LABEL = "Remove expired items now"
const val MEMORY_EMPTY_TEXT = "Nothing stored here."
const val MEMORY_FOREVER_LABEL = "Until I delete it"

/** What the screen can do; the route fills it from the view model. */
data class MemoryActions(
    val onOpen: (MemoryTier) -> Unit,
    val onDeleteEntry: (MemoryEntry) -> Unit,
    val onAskDeleteTier: (MemoryTier) -> Unit,
    val onAskDeleteAll: () -> Unit,
    val onConfirm: () -> Unit,
    val onCancelDelete: () -> Unit,
    val onRemember: (String, String) -> Unit,
    val onApplyRetention: () -> Unit,
    val onRetention: (MemoryTier, Int) -> Unit,
)

@Composable
fun MemoryRoute(onBack: () -> Unit, viewModel: MemoryViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val actions = MemoryActions(
        viewModel::open, viewModel::deleteEntry, viewModel::askDeleteTier, viewModel::askDeleteAll,
        viewModel::confirmDelete, viewModel::cancelDelete, viewModel::remember, viewModel::applyRetentionNow,
        viewModel::setRetention,
    )
    MemoryScreen(state, onBack, actions)
}

@Composable
fun MemoryScreen(state: MemoryUiState, onBack: () -> Unit, actions: MemoryActions) {
    ScreenScaffold(title = MEMORY_TITLE, onBack = onBack) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            state.summaries.forEach { TierCard(it, state, actions) }
            RememberCard(actions)
            RetentionCard(state.retention, actions)
            OutlinedButton(onClick = actions.onApplyRetention) { Text(MEMORY_APPLY_LABEL) }
            Button(onClick = actions.onAskDeleteAll) { Text(MEMORY_DELETE_ALL_LABEL) }
        }
        state.confirm?.let { ConfirmDialog(it, actions) }
    }
}

@Composable
private fun TierCard(summary: TierSummary, state: MemoryUiState, actions: MemoryActions) {
    val open = state.openTier == summary.tier
    SectionCard(title = summary.tier.label) {
        Text("${summary.count} items, ${sizeText(summary.sizeBytes)}", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { actions.onOpen(summary.tier) }) {
                Text(if (open) MEMORY_HIDE_LABEL else MEMORY_VIEW_LABEL)
            }
            TextButton(onClick = { actions.onAskDeleteTier(summary.tier) }) { Text(MEMORY_DELETE_TIER_LABEL) }
        }
        if (open) {
            if (state.entries.isEmpty()) Text(MEMORY_EMPTY_TEXT, style = MaterialTheme.typography.bodySmall)
            state.entries.forEach { EntryRow(it, actions) }
        }
    }
}

@Composable
private fun EntryRow(entry: MemoryEntry, actions: MemoryActions) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(entry.preview, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { actions.onDeleteEntry(entry) }) { Text(MEMORY_DELETE_ITEM_LABEL) }
    }
}

@Composable
private fun RememberCard(actions: MemoryActions) {
    var text by rememberSaveable { mutableStateOf("") }
    var tags by rememberSaveable { mutableStateOf("") }
    SectionCard(title = MEMORY_REMEMBER_LABEL) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, label = { Text(MEMORY_TEXT_LABEL) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = tags, onValueChange = { tags = it }, label = { Text(MEMORY_TAGS_LABEL) },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { actions.onRemember(text, tags); text = ""; tags = "" }) { Text(MEMORY_REMEMBER_LABEL) }
    }
}

@Composable
private fun RetentionCard(retention: RetentionSettings, actions: MemoryActions) {
    SectionCard(title = MEMORY_RETENTION_TITLE) {
        RetentionRow(MemoryTier.CONVERSATION, retention.conversationDays, actions)
        RetentionRow(MemoryTier.LONG_TERM, retention.longTermDays, actions)
        RetentionRow(MemoryTier.EXECUTION, retention.executionDays, actions)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RetentionRow(tier: MemoryTier, days: Int?, actions: MemoryActions) {
    Text(tier.label, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RETENTION_CHOICES.forEach { choice ->
            FilterChip(
                selected = (days ?: 0) == choice,
                onClick = { actions.onRetention(tier, choice) },
                label = { Text(retentionLabel(tier, choice)) },
            )
        }
    }
}

@Composable
private fun ConfirmDialog(pending: PendingDelete, actions: MemoryActions) {
    val what = when (pending) {
        is PendingDelete.Tier -> "everything in ${pending.tier.label}"
        PendingDelete.Everything -> "everything the app remembers"
    }
    AlertDialog(
        onDismissRequest = actions.onCancelDelete,
        title = { Text("Delete $what?") },
        text = { Text("This cannot be undone.") },
        confirmButton = { TextButton(onClick = actions.onConfirm) { Text(MEMORY_CONFIRM_LABEL) } },
        dismissButton = { TextButton(onClick = actions.onCancelDelete) { Text(MEMORY_KEEP_LABEL) } },
    )
}

/** The chip text for one retention choice; the tier is in the label so a screen reader can tell the rows apart. */
fun retentionLabel(tier: MemoryTier, days: Int): String =
    if (days == 0) "${tier.label}: $MEMORY_FOREVER_LABEL" else "${tier.label}: $days d"

/** A size in the unit a person reads: bytes below a kilobyte, otherwise kilobytes with one decimal. */
fun sizeText(bytes: Long): String = if (bytes < KILOBYTE) "$bytes B" else "%.1f KB".format(bytes / KILOBYTE.toDouble())

private const val KILOBYTE = 1024L
