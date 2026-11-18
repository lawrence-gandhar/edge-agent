# Phase 4 — Local Data and Shared State

## 1. Goal and exit gate
Provide the persistent and live state that agents will share, with versioned, transactional updates and an event stream.
**Exit gate:** *Multiple simulated agents must be able to exchange and persist shared state without data corruption. Verify on emulator.*

## 2. Status
`APPROVED` by the owner on 2026-11-13 (implemented and verified on API 35 and API 26).

## 3. Prerequisites
Phase 3 `APPROVED` (DB v2, `FieldCipher`).

## 4. Scope
**In:** domain models (`AgentTask`, `AgentMessage`, `AgentResult`, `AgentArtifact`, `AgentExecutionContext` shell, `AgentSharedState`, `StateEntry`, `DomainEvent`); Room entities (`tasks`, `node_runs`, `shared_state`, `artifacts`, `event_log`, `agent_configs`, `conversation_turns`, `memory_items` table shells); migration v2→v3; `SharedStateManager`, `SharedStateAccess` (scoped), `EventPublisher`, `LiveStateHolder`; a debug "State Lab" screen with simulated writers.
**Out:** The execution engine (P5). Memory retention and inspection logic (P8). Tables created here are reused then.

## 5. Gradle modules touched
New: `:execution` (state package only for now). Modified: `:domain`, `:core:database`, `:core:testing`, `:presentation` (State Lab, debug).

## 6. Components
| Class | Responsibility |
|---|---|
| Entities + DAOs + one mapper per entity | Persistence |
| `SharedStateRepository` | CAS SQL in a transaction |
| `SharedStateManager` | Scope-bound `SharedStateAccess` factory; commits, then updates live state |
| `CasUpdater` | The single bounded CAS retry loop (`update {}`) |
| `EventPublisher` | Write the event row, then emit on `SharedFlow`, ordered by `Mutex` |
| `LiveStateHolder` | `StateFlow<LiveState>`; `rebuildFromPersistence()` on startup |
| `InMemorySharedStateStore` | Fake for JVM tests (`:core:testing`) |

## 7. Reuse from earlier phases
- `EdgeAgentDatabase` + migration test harness (P3), `EncryptedString` converter (P3) for artifact/content columns
- `IdGenerator`, `TimeProvider`, `AppJson`, `AppResult` (P1)
- `withRetry` (P1) is **not** used for CAS. CAS conflicts are an expected outcome rather than a failure, so `CasUpdater` is the dedicated loop. That's documented here to prevent a second loop being written later.
- Shared Compose components (P1)

## 8. Implementation steps
1. Domain models + serialization.
2. Entities, DAOs, mappers, `Migration(2,3)` + test.
3. `SharedStateRepository` CAS + `CasUpdater`.
4. `EventPublisher` + `LiveStateHolder`.
5. `SharedStateManager` with scope enforcement.
6. Fakes in `:core:testing`.
7. Debug State Lab screen: N simulated writers increment one key; shows the final value vs expected, conflicts and retries.

## 9. Test plan
| Test | Level |
|---|---|
| Concurrent CAS: 10 coroutines × 100 increments → 1000, no lost updates | Room integration (JVM Robolectric or instrumented) |
| Transaction rollback: exception mid-transaction leaves no partial rows | Integration |
| StateFlow propagation: commit → `LiveState` update (Turbine) | Unit |
| Live state never shows uncommitted values (failure injected after write) | Unit |
| Artifact persistence incl. encrypted content round-trip | Instrumented |
| Migration v1→v2→v3 | Instrumented (`MigrationTestHelper`) |
| Process recreation: write, `am kill`, relaunch → `LiveState` rebuilt equal | Emulator |
| Data integrity: FK/cascade, scope isolation (plan A can't read plan B) | Integration |
| Event ordering under concurrent publishers | Unit |

## 10. Acceptance criteria
- [x] Concurrent writers never lose or corrupt updates (unit + emulator State Lab)
- [x] State persists across process death and is rebuilt
- [x] Scoped access enforced
- [x] Migrations tested from every prior version
- [x] All tests green on API 35; State Lab smoke on API 26

## 11. Physical-device validation pending
DB latency on real storage (baseline only).

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| SQLite write contention under many coroutines | Room serialises writes; measure p95 latency; batch where safe |
| Schema churn in later phases | Migration test for every version, schemas exported |

## 13. Docs to update
SHARED_STATE, MEMORY_ARCHITECTURE (tables), TEST_RESULTS (DB latency baseline), IMPLEMENTATION_STATUS, KNOWN_LIMITATIONS.

## 14. Deviations from this plan (as built)
- Only the four tables Phase 4 uses were created; `node_runs`, `agent_configs`, `conversation_turns` and `memory_items` wait for the phase that first uses them (L42).
- Compare-and-set is one SQL statement, not a Room transaction around a read and a write (ADR-019).
- The default retry bound is 25 with random backoff (plan said 10); the State Lab has its own 1,000-attempt loop. Found by the emulator run (793 of 1,000).
- `:execution` was created as a new pure-JVM module (ADR-022) instead of living inside `:domain`.
- The Keystore key handle is cached in `KeystoreSecretKeyProvider` (found by the same run).
- DB latency p95 on real storage is not measured (L43).
