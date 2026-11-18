# Approval Engine

**Module:** `:core:security` (logic), `:presentation/approvals` (UI) · **Phase:** 3

## 1. Model
```kotlin
data class ApprovalRequest(
    val id: ApprovalId, val taskId: TaskId, val agentId: AgentId,
    val toolName: String, val argsDigest: String,          // SHA-256(toolName + canonicalJson(args))
    val displaySummary: String,                            // human-readable, built by ToolSummaryFormatter
    val risk: RiskLevel, val createdAt: Instant, val expiresAt: Instant,
    val status: ApprovalStatus,                            // PENDING | APPROVED | DENIED | EXPIRED | CONSUMED
    val nonce: String,
)
```
Arguments are stored encrypted (`FieldCipher`) for display. The digest is the binding.

## 2. Components
| Class | Job |
|---|---|
| `ArgsCanonicalizer` | Deterministic JSON (sorted keys, normalised numbers) |
| `ArgsDigester` | SHA-256 over tool name + canonical args |
| `ApprovalManager` | Implements `ApprovalRequester` (`request`, `pendingFlow`, `consume(id, toolName, args)`) and `ApprovalResolver` (`resolve(id, nonce, decision)`) over one Room-backed store |
| `ApprovalExpiryPolicy` | Expiry per risk (default HIGH 2 min) using `TimeProvider` |
| `ToolSummaryFormatter` | Human description: "Reply to *Alice* in *Messages*: 'On my way'" |

## 3. Rules
- **Exact argument binding.** `consume` recomputes the digest from the arguments actually about to execute. A mismatch fails the call.
- **Single use / replay prevention.** `consume` runs in a Room transaction: `UPDATE approvals SET status='CONSUMED' WHERE id=? AND status='APPROVED' AND expires_at>?`. Exactly 1 row must change.
- **Expiry.** Expired requests are evaluated lazily at consume time and swept for the UI on view.
- **Duplicate execution protection.** This is separate from approval: the tool journal idempotency key (TASK_RECOVERY §3).
- **The LLM never approves.** Requesting and resolving are split into two interfaces: `ApprovalRequester` (`request`, `consume`, `pendingFlow`) is injectable anywhere, and `ApprovalResolver` (`resolve(id, decision)`) is injected **only** into `ApprovalViewModel`. A Konsist test fails the build if any class outside `presentation.approvals` references `ApprovalResolver`. Resolution also needs the request's `nonce`, which is shown only on the approval screen and never included in `ToolResult.AwaitingApproval`, so an agent has nothing to replay.
- **Never automate CRITICAL financial actions.** Policy denies them before an approval is ever requested.
- After a process restart, pending approvals are expired (TASK_RECOVERY §4).

## 4. UI
- **Approval Centre:** a pending list with risk chip, agent, summary, countdown, and full args (expandable). Approve requires a deliberate action (press-and-hold or a confirm dialog for HIGH). Deny is one tap. History tab.
- A heads-up notification (own channel) deep-links to the request. The notification itself has **no** Approve action, so approval always happens in the app UI.
- `FLAG_SECURE` on the screen.

## 5. Tests
Expiry with virtual time, a different-args digest mismatch, double consume (second fails), concurrent consume from 2 coroutines (exactly one wins), deny → tool `Denied`, a restart expires pending requests, and a Compose UI test of the approve/deny flow and countdown.

## 6. As built (Phase 3)

- **Interfaces** (in `:domain`): `ApprovalRequester` (request, statusOf, consume, expireAllPending), `ApprovalResolver` (pending, history, resolve, sweepExpired), `ApprovalStore` (atomic compare-and-set operations), `ApprovalAnnouncer`. `ApprovalManager` (in `:core:security`) implements both sides; `ApprovalSealer` converts between readable and encrypted forms.
- **Request lifecycle:** request (deduplicated by task, agent and digest while pending), then `PENDING`; the Approval Centre resolves it to `APPROVED` or `DENIED` with the request's nonce; the pipeline spends it (`CONSUMED`) when the call is retried with the grant; time or a restart turns open requests into `EXPIRED`. Expiry is enforced inside the same SQL statement as every change, so a late tap or a late retry cannot succeed.
- **Expiry:** 2 minutes for HIGH and above, 5 minutes otherwise (`ApprovalExpiryPolicy`).
- **Approving needs a deliberate action:** Deny is one tap; approving a HIGH or CRITICAL-risk request asks "Approve this high-risk action?" with the exact summary first. Arguments are collapsed behind "Show details". Countdown updates once a second and the list is swept for expiry on the same tick.
- **Tabs:** Pending, History (decided, used and expired requests), Audit log (every tool call outcome, newest first).
- **Notification:** channel `ea_approvals`, high importance, title "An action needs your approval", text names the tool and risk level only, tapping it opens the Approval Centre (`singleTop` activity with a route extra). No Approve action.
- **Windows:** the screen sets `FLAG_SECURE` for as long as it is shown.
- **Verification:** unit tests (36 in `:core:security`), Room tests with real SQL and concurrency, Compose tests, device tests with the real services, and the UI acceptance script. See TEST_RESULTS.

## Phase 7 addendum: waiting for the person
An agent step that gets "approval required" does not fail: it waits inside its node for the request to be decided, then retries the same call (same idempotency key, now with the approval id). The step's time limit (150 s) is longer than an approval's life (two minutes), so an unanswered request expires first and the step reports it. Declining ends the step without sending; stopping the request cancels the wait. The Dashboard command bar says that a step may need approval and links to the Approval Centre.

## Phase 8 addendum: checkpoints in workflows
A workflow step marked "ask me before this step runs" compiles to a checkpoint node. It creates an approval request (tool name `workflow.checkpoint`, risk MEDIUM, summary "Workflow 'X' wants to run its step 'S' (agent)") and waits for the answer. Approved: the request is spent and the guarded step runs. Declined or expired: the checkpoint fails and the guarded step and everything after it are skipped, so nothing happens. A checkpoint is not asked for when the step's own condition is false. After a process restart a waiting checkpoint is expired and, if its run is resumed, asks again.
