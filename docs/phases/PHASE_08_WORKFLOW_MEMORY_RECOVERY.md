# Phase 8 — Workflow, Memory and Recovery

## 1. Goal and exit gate
Add reusable persisted workflows, the memory tiers with retention and deletion, the task state machine, and safe recovery after process death.
**Exit gate:** *Demonstrate a workflow that survives application process termination and recovers safely on the emulator.*

## 2. Status
`AWAITING_APPROVAL`

## 3. Prerequisites
Phase 7 `APPROVED`.

## 4. Scope
**In:** `WorkflowDefinition`, `WorkflowStep`, `StepCondition`, `WorkflowCompiler`, `ConditionEvaluator`, `NodeGuard` hook in the engine, `WorkflowRunner`, `WorkflowRepository`, `ApprovalCheckpointAgent`, the built-in Morning Assistant and Recovery Demo workflows, the Workflow Manager screen (create/edit/run), the memory tiers (MEMORY_ARCHITECTURE §1), `MemoryWriter`, `RetentionPolicy`, the Shared Memory screen (inspect/delete), `TaskStateMachine`, `RecoveryCoordinator` (finder, classifier, executor), and the full `WorkflowAgent` implementation.
**Out:** WorkManager scheduling and the foreground service (P9). `RetentionWorker` is scheduled in P9; the retention logic is built and unit-tested here.

## 5. Gradle modules touched
New: `:workflow`. Modified: `:execution` (state machine, recovery, NodeGuard), `:core:database` (workflows, workflow_runs, migration), `:agents` (WorkflowAgent), `:presentation` (Workflows, Memory), `:app` (startup recovery hook).

## 6. Components
See WORKFLOW_ENGINE §3, TASK_RECOVERY §2–4 and MEMORY_ARCHITECTURE §2.

## 7. Reuse from earlier phases
- **The workflow engine compiles to `ExecutionPlan` and runs on `AgentExecutionEngine`** (P5). There is no second executor.
- `DagValidator` (P5) validates compiled workflows
- `ApprovalRequester` (P3) inside `ApprovalCheckpointAgent`
- `tool_journal` + idempotency keys (P3) drive recovery decisions. Recovery adds no new journal.
- `tasks`/`node_runs`/`event_log`/`memory_items`/`conversation_turns` tables (P4)
- `EncryptedString` (P3) for memory content
- `SharedStateManager` scopes (P4): a Workflow scope is already defined
- Mock agents (P5) build the Recovery Demo workflow, so the recovery test is deterministic

## 8. Implementation steps
1. `TaskStateMachine` (transition table) and refactor engine status writes through it (a behaviour-preserving refactor; the P5 suite proves it).
2. Workflow model + serialization + repository + migration.
3. `WorkflowCompiler`, `ConditionEvaluator`, `NodeGuard` in the engine.
4. `WorkflowRunner`, `ApprovalCheckpointAgent`, built-in workflows.
5. Recovery: `InterruptedTaskFinder` (owner process id), `RecoveryClassifier` (pure table), `RecoveryExecutor`; app startup hook; pending approvals expired on recovery.
6. Memory: `MemoryWriter` (intent required), `MemoryReader` (tag/recency), `RetentionPolicy` + deletion service.
7. Workflow Manager screen (list, create/edit via a structured form, run, history); Shared Memory screen (per-tier list, sizes, delete item/tier/all).
8. Decide on vector retrieval: only if an agent need is demonstrated (record the decision as an ADR).

## 9. Test plan
| Test | Level |
|---|---|
| Workflow persistence round-trip and versioning | Integration |
| Compile correctness (dependencies, params) | Unit |
| Conditional execution: false guard → SKIPPED, dependents handled | Unit |
| Parallel workflow nodes (Morning Assistant) | Unit + emulator |
| Workflow cancellation mid-run | Unit + emulator |
| Approval checkpoint blocks until approved; deny ends the run | Unit + emulator |
| State machine rejects illegal transitions | Unit |
| Recovery classifier full decision table | Unit |
| Agent context recovery: completed node outputs reused, not recomputed | Integration |
| **Process termination:** start Recovery Demo → `kill-process.ps1` mid-run → relaunch → completed nodes not re-run; idempotent node resumed; non-idempotent STARTED → NEEDS_REVIEW; consistent final state | Emulator |
| Duplicate action prevention: the same idempotency key never executes twice across the restart | Emulator |
| Memory retention removes only expired rows | Unit (virtual time) |
| Memory deletion (item/tier/all) leaves no orphan rows | Integration |
| MemoryWriter rejects writes without intent | Unit |
| Regression: P3, P5, P7 suites | All |

## 10. Acceptance criteria
- [x] Workflows can be created, edited, run and cancelled from the UI (create and run through the real form in `acceptance-phase8.ps1`; edit, duplicate, delete, checkpoint approve/decline and cancel in the Compose and `WorkflowsDeviceTest` suites)
- [x] Recovery demo passes on the emulator, with logcat and screenshot evidence (`phase8-recovery-c2.log`, `phase8-recovery-c5.log`, `phase8-midrun.png`, `phase8-recovered.png`; SIGKILL from the screen and a test-runner kill)
- [x] No duplicate side effects after a restart (journal, audit log and stored counters checked in a new process; a second kill during recovery is covered by a unit test)
- [x] Memory inspection and deletion work; retention policy configurable (Shared Memory screen, acceptance E1 to E7, retention tests)
- [x] All regressions green (host 578, API 35, 26 and 37 instrumented runs; API 37 Compose navigation cases are the known L22)

## 11. Physical-device validation pending
OEM process-killing behaviour (aggressive task killers) and recovery timing on the device.

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| Ambiguous "was the side effect done?" | Never auto-retry non-idempotent; user review |
| Refactoring the engine status writes regresses P5 | Full P5 suite run before and after |

## 13. Docs to update
WORKFLOW_ENGINE, TASK_RECOVERY, MEMORY_ARCHITECTURE, TEST_RESULTS, KNOWN_LIMITATIONS, IMPLEMENTATION_STATUS, ARCHITECTURE_DECISIONS (vector retrieval decision).

## 14. Deviations from this plan (as built)
- **Recovery classes live in `:workflow`, not `:execution`.** Resuming a run needs the workflow compiler, and `:workflow` depends on `:execution`. The state machine and the engine additions (`guard`, `resume`) are in `:execution`; the pure decision table (`RecoveryClassifier`) is in `:workflow` next to the classes that use it.
- **Models are plain Kotlin classes with a hand-written text form** (`WorkflowCodec`), not `@Serializable`: the domain module has no serialization plugin, and adding one for a single type was not worth it.
- **`TaskStateMachine` has no `AWAITING_APPROVAL`.** A step that waits for approval simply stays RUNNING (or PENDING, behind its checkpoint node); the checkpoint is a node, so its own status says what it is doing. Added instead: INTERRUPTED and NEEDS_REVIEW.
- **Recovery is stricter than the plan's table** (ADR-037): any call to an unrepeatable tool in a RUNNING task's journal, finished or not, sends it to the person.
- **The journal got no task column; the engine namespaces the idempotency key with the task** (ADR-037). `ToolJournal` gained `callsOf(taskId)`.
- **Node outputs are stored as `artifacts` rows** (one `output` per task, encrypted, removed with the task) instead of a new table.
- **The Recovery Demo uses a demo step agent and a demo tool, not the Phase 5 mock agents.** The mock agents have no stored form a real restart can rebuild and they must not be reachable from a stored workflow; `demo.step` counts its runs in shared state and `demo.marker` is a tool that is not safe to repeat and changes nothing. Both are granted to nothing else.
- **The Morning Assistant is two parallel steps** (device status, notification summary); Categorise, Briefing and Present from the design sketch were not built (L83 and WORKFLOW_ENGINE section 7).
- **No `WorkflowTrigger`, no `RetentionWorker`, no recovery notification, no vector retrieval (ADR-039).** Triggers and scheduling are Phase 9; the retention logic is built and tested here and runs at start-up and from the Shared Memory screen.
- **Added beyond the plan:** `RunReviews` and the "needs your review" list (the plan said the person decides but not where), `DatabaseCompactor` (`VACUUM` after "Delete everything"), the conversation recorder (`RecordingSupervisor`), the Workflow agent running a saved workflow as a delegation, and the rule phrase "run <name> workflow" in the fixed-rule planner.
- **Defects found and fixed during the phase:** see TEST_RESULTS (Phase 8). Each has a test.
