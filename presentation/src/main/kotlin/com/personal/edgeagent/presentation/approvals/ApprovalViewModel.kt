package com.personal.edgeagent.presentation.approvals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.ApprovalRequest
import com.personal.edgeagent.domain.security.ApprovalResolver
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.domain.security.AuditHistory
import com.personal.edgeagent.domain.security.StandingApprovals
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TICK_MILLIS = 1_000L
private const val STOP_TIMEOUT_MILLIS = 5_000L
private const val AUDIT_LIMIT = 100

data class ApprovalsUiState(
    val pending: List<ApprovalRequest> = emptyList(),
    val history: List<ApprovalRequest> = emptyList(),
    val audit: List<AuditEntry> = emptyList(),
    val nowMillis: Long = 0,
    val message: String? = null,
    /** The kinds of action the person said "always allow" to, each with a way to take it back. */
    val remembered: List<String> = emptyList(),
)

/**
 * The Approval Centre's view model. It is the only class that holds [ApprovalResolver] (Konsist enforces this), so
 * approving is something only a person tapping this screen can do.
 */
@HiltViewModel
class ApprovalViewModel @Inject constructor(
    private val resolver: ApprovalResolver,
    audit: AuditHistory,
    private val time: TimeProvider,
    private val standing: StandingApprovals,
) : ViewModel() {
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<ApprovalsUiState> = combine(
        resolver.pending(), resolver.history(), audit.observeRecent(AUDIT_LIMIT), clock(), message,
    ) { pending, history, entries, nowMillis, note ->
        ApprovalsUiState(pending, history, entries, nowMillis, note)
    }.combine(standing.remembered) { state, remembered -> state.copy(remembered = remembered) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ApprovalsUiState())

    fun approve(request: ApprovalRequest) = decide(request, ApprovalDecision.APPROVE)

    fun deny(request: ApprovalRequest) = decide(request, ApprovalDecision.DENY)

    /** Approves this request and stops asking about this kind of action (ADR-055); only a tap gets here. */
    fun approveAlways(request: ApprovalRequest) = decide(request, ApprovalDecision.APPROVE, remember = true)

    fun forget(key: String) {
        viewModelScope.launch { standing.forget(key) }
    }

    fun dismissMessage() {
        message.value = null
    }

    /** Ticks once a second so countdowns move, and moves requests whose time ran out out of the pending list. */
    private fun clock(): Flow<Long> = flow {
        while (true) {
            resolver.sweepExpired()
            emit(time.now().toEpochMilli())
            delay(TICK_MILLIS)
        }
    }

    private fun decide(request: ApprovalRequest, decision: ApprovalDecision, remember: Boolean = false) {
        viewModelScope.launch {
            val result = resolver.resolve(request.id, request.nonce, decision)
            message.value = (result as? AppResult.Failure)?.error?.message
            if (remember && result is AppResult.Success && !standing.remember(request.toolName, request.argsJson)) {
                message.value = "This kind of action can never be remembered; it was approved this once."
            }
        }
    }
}
