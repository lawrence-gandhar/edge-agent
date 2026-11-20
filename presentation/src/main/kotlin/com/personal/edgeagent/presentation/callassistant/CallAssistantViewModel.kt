package com.personal.edgeagent.presentation.callassistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.telecom.CallScript
import com.personal.edgeagent.domain.telecom.CallTranscript
import com.personal.edgeagent.domain.telecom.ScriptStore
import com.personal.edgeagent.domain.telecom.TranscriptJson
import com.personal.edgeagent.domain.telecom.TranscriptStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

data class CallAssistantUi(
    val scripts: List<CallScript> = emptyList(),
    val transcripts: List<CallTranscript> = emptyList(),
    val keepTranscripts: Boolean = false,
)

/** The management section: what the assistant says on a call, and whether the words of calls are kept. */
@HiltViewModel
class CallAssistantViewModel @Inject constructor(
    private val scripts: ScriptStore,
    private val transcripts: TranscriptStore,
    private val settings: SettingsRepository,
    private val ids: IdGenerator,
) : ViewModel() {
    val ui: StateFlow<CallAssistantUi> = combine(
        scripts.scripts,
        transcripts.transcripts,
        settings.settings,
    ) { saved, kept, current -> CallAssistantUi(saved, kept, current.callTranscripts) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), CallAssistantUi())

    init {
        viewModelScope.launch { scripts.seedDefaults() }
    }

    fun saveScript(existing: CallScript?, name: String, text: String) {
        if (name.isBlank() || text.isBlank()) return
        viewModelScope.launch {
            val id = existing?.id ?: ids.newId()
            scripts.save((existing ?: CallScript(id, name, text)).copy(name = name.trim(), text = text.trim()))
        }
    }

    fun deleteScript(id: String) {
        viewModelScope.launch { scripts.delete(id) }
    }

    fun setKeepTranscripts(enabled: Boolean) {
        viewModelScope.launch { settings.update { it.copy(callTranscripts = enabled) } }
    }

    fun deleteTranscript(id: String) {
        viewModelScope.launch { transcripts.delete(id) }
    }

    fun deleteAllTranscripts() {
        viewModelScope.launch { transcripts.deleteAll() }
    }

    /** One JSON object per call, one per line: the same text the database keeps (one codec). */
    suspend fun exportText(): String = TranscriptJson.exportJsonl(transcripts.transcripts.first())
}
