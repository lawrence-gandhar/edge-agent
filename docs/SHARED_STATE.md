# Shared State Architecture

**Modules:** `:execution` (`SharedStateManager`), `:core:database` (persistence) · **Phase:** 4

## 1. Three layers

```mermaid
flowchart LR
    A[Agents] -- scoped read/compareAndSet --> SSM[SharedStateManager]
    SSM -- StateFlow --> LIVE[Live state: active agents, current task, status, pending approvals, progress]
    SSM -- Room txn --> PERS[(Persistent: tasks, agent state, workflow state, shared context, artifacts, history)]
    SSM -- SharedFlow + event rows --> EV[Event stream]
    LIVE --> UI[Compose]
    EV --> UI
```

| Layer | Tech | Contents | Survives process death |
|---|---|---|---|
| Live | `StateFlow<LiveState>` | Active agents, current task, statuses, pending approvals, progress | No, rebuilt from persistent state on start |
| Persistent | Room | Tasks, agent state, workflow state, shared context entries, artifacts, execution history | Yes |
| Events | `SharedFlow<DomainEvent>` + `event_log` table | Assignments, completions, state updates, workflow transitions, approvals, failures | Yes (rows); flow is hot and replays 0 |

## 2. Versioned updates (optimistic concurrency)

```kotlin
data class StateEntry(val scope: StateScope, val key: String, val value: JsonElement, val version: Long, val updatedBy: AgentId)

interface SharedStateAccess {                       // what an agent receives
    suspend fun read(key: String): StateEntry?
    suspend fun compareAndSet(key: String, expectedVersion: Long, value: JsonElement): CasResult
    suspend fun update(key: String, transform: (JsonElement?) -> JsonElement): StateEntry  // CAS loop helper
}
sealed interface CasResult { data class Ok(val entry: StateEntry) : CasResult; data class Conflict(val current: StateEntry) : CasResult }
```

- `compareAndSet` runs `UPDATE shared_state SET value=?, version=version+1 WHERE scope=? AND key=? AND version=?` inside a Room transaction. If 0 rows are updated, it returns `Conflict`.
- `update()` is the **only** retry loop (bounded at 200 attempts with a short random backoff that grows per lost race and is capped at about 50 ms, then `AppError.StateContention`). Agents never write their own loops (DRY).
- Writes to the DB happen first. The live `StateFlow` is updated only after commit, so the UI never shows uncommitted state.

## 3. Scoping (no unrestricted shared mutable objects)
`StateScope` = `Plan(planId)` | `Workflow(workflowId)` | `Global`. An agent receives a `SharedStateAccess` bound to its plan scope. It gets read-only `Global` access unless its descriptor declares a `globalStateWrite` capability. All values are immutable `JsonElement`s, so no mutable object is ever shared.

## 4. Typed models
`AgentTask`, `AgentMessage`, `AgentResult`, `AgentArtifact`, `AgentExecutionContext`, `AgentSharedState` live in `:domain`. Room entities live in `:core:database`, with mappers in the same module (one mapper per entity).

## 5. Events
```kotlin
sealed interface DomainEvent { val id: EventId; val at: Instant
    data class TaskAssigned(...) ; data class TaskCompleted(...) ; data class StateUpdated(...)
    data class WorkflowTransition(...) ; data class ApprovalRequested(...) ; data class ApprovalResolved(...)
    data class ExecutionFailed(...)
}
```
`EventPublisher.publish(event)` writes the row and then emits it to the flow. The order is preserved by a single `Mutex`. Sensitive payloads are stored through `FieldCipher`.

## 6. Tests (Phase 4)
- Concurrent CAS from 10 coroutines: there are no lost updates.
- A transaction rollback on an exception leaves no partial rows.
- StateFlow propagation is checked with Turbine.
- Artifact persistence round-trips, including encrypted columns.
- Migration test (`MigrationTestHelper`) from v1 to the current version.
- Process recreation: an instrumented test closes and reopens the DB, and `LiveState` is rebuilt.
- Data integrity: foreign keys and cascade rules are checked.

## 7. As built (Phase 4)
- **Where:** contracts in `:domain` (`domain/state/`), logic in `:execution` (`CasUpdater`, `EventPublisher`, `LiveStateHolder`, `SharedStateManager`, `StateLabSimulation`), Room stores in `:core:database` (`RoomSharedStateStore` etc.), wiring in `:app` (`StateModule`).
- **CAS is one SQL statement** (`UPDATE ... WHERE version = ?`, or `INSERT OR IGNORE` for `expectedVersion = 0`; versions start at 1), not a read-then-write transaction (ADR-019).
- **Contention:** the default bound is now 200 attempts with a capped random backoff (it was 25 until Phase 5; five scripted agents on one key gave up 13 of 500 updates at 25, see TEST_RESULTS). With 10 writers on one key a bound of 10 gave up on 207 of 1,000 updates on the emulator, which is why the bound and the backoff changed (see TEST_RESULTS). Even then the invariant holds: the stored value equals the number of updates that reported success. The State Lab uses its own loop with 1,000 attempts.
- **Live state** is updated only after commit and only forward by version (ADR-020); it is rebuilt from the database on every start.
- **Events** carry identifiers only (ADR-021); `StoredEvent.sequence` is the order. An event type written by a newer version is skipped, not fatal.
- **Encryption:** shared-state values, task goals and artifact content go through `FieldCipher` with the row identity as AAD, so a ciphertext copied to another key fails to decrypt.
- **Scoping:** `SharedStateManager.accessFor(StateAccessGrant)` returns an access bound to one scope; Global is read-only unless the grant has `globalWrite`.
- **State Lab** (developer screen): N simulated agents x M increments through the real manager, loop and database; the report is itself saved as state, so it is visible after a process kill.
