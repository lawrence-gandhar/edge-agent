# Task Recovery

**Modules:** `:execution` (recovery package), `:app` (startup hook, foreground service) · **Phases:** 8 (logic), 9 (service integration)

## 1. Goal
After the app process dies (low memory kill, crash, `adb shell am kill`, device reboot), interrupted work must recover **safely**. Recovery must never repeat a side effect that may already have happened.

## 2. Task state machine
```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> RUNNING
    RUNNING --> SUCCEEDED
    RUNNING --> FAILED
    RUNNING --> CANCELLED
    RUNNING --> AWAITING_APPROVAL
    AWAITING_APPROVAL --> RUNNING
    RUNNING --> INTERRUPTED: process death detected on start
    INTERRUPTED --> PENDING: eligible for auto-resume
    INTERRUPTED --> NEEDS_REVIEW: uncertain side effect
```
One `TaskStateMachine` class owns all legal transitions. Every write goes through it, and illegal transitions raise errors.

## 3. Side-effect journal (duplicate prevention)
Each tool call is written to `tool_journal` **before** execution with status `STARTED` and an `idempotencyKey = hash(taskId, nodeId, attempt, toolName, canonicalArgs)`. After execution the row is set to `COMPLETED` or `FAILED`.

On recovery, for each `RUNNING` task:

| Journal state of its last tool call | Tool idempotent? | Action |
|---|---|---|
| No calls or all COMPLETED | — | Resume from the next node (outputs are persisted) |
| STARTED (outcome unknown) | Yes (`ToolSpec.idempotent`) | Re-run the node |
| STARTED (outcome unknown) | No (send/reply/click/submit) | `NEEDS_REVIEW`, so the user decides. **Never auto-retry** |

`ToolExecutor` refuses any call whose `idempotencyKey` already has status `COMPLETED`.

## 4. Recovery flow
`RecoveryCoordinator.recover()` runs once from `AgentApplication.onCreate` through an app-scoped coroutine on IO. It is also scheduled as a one-time `WorkManager` job (Phase 9), so recovery runs even if the UI is never opened:
1. `InterruptedTaskFinder`: tasks in RUNNING whose `ownerProcessId` doesn't match the current process.
2. `RecoveryClassifier`: pure decision table (§3).
3. `RecoveryExecutor`: requeue eligible plans in the engine, mark the rest `NEEDS_REVIEW`, and post a notification.
4. Pending approvals are **expired**, not carried over, because arguments may be stale.

## 5. What is recoverable
Plans and workflow runs (persisted DAG + node outputs) are recoverable. Live inference state isn't: the node is re-run if the agent has no non-idempotent journal entries. Accessibility interactions in progress are never resumed automatically.

## 6. Tests
Unit: the classifier table, illegal state transitions, and an idempotency-key collision.
Instrumented/emulator: start the "Recovery Demo" workflow (slow mock nodes + a non-idempotent mock tool) → `adb shell am kill com.personal.edgeagent` → relaunch → assert the completed nodes are not re-run, idempotent nodes are resumed, the non-idempotent node is `NEEDS_REVIEW`, and the final outputs are consistent.

## 7. As built (Phase 8)
- **State machine:** `TaskStateMachine` in `:execution` is the one transition table; `NodeRecorder`, recovery and the review actions all write through it, and a Konsist rule fails the build if a class that writes tasks does not use it. Allowed: PENDING to RUNNING, SKIPPED, CANCELLED, FAILED, TIMED_OUT; RUNNING to SUCCEEDED, FAILED, CANCELLED, TIMED_OUT, INTERRUPTED; INTERRUPTED to PENDING, NEEDS_REVIEW, FAILED; NEEDS_REVIEW to PENDING, CANCELLED; finished states are final; writing the same status again is allowed (the message or attempt count may change). `AWAITING_APPROVAL` was not added (see WORKFLOW_ENGINE section 7).
- **Owner and keys:** each task row has `ownerProcess`; each tool call's key is prefixed `<taskId>|` so the journal can list a task's calls (`ToolJournal.callsOf`). See ADR-037.
- **Decision table as built:** a RUNNING task owned by another process is run again only if its journal has no call to a tool that is not safe to repeat. Any such call, in any status, sends it to NEEDS_REVIEW (stricter than section 3, which let a finished unsafe call "resume from the next node"). A safe call cut off in flight is simply run again.
- **Flow:** `AgentApplication` expires waiting approvals, stores the built-in workflows, then `RecoveryCoordinator.recover()`: `InterruptedTaskFinder`, `RecoveryDecider`, `TaskMover` (RUNNING to INTERRUPTED to the target), `ResumeBuilder` (finished steps and their stored outputs; a missing output stops the run rather than guessing), `RunResumer` and `OrphanCloser`. The recovery classes live in `:workflow` because resuming needs the workflow compiler; the pure table is `RecoveryClassifier`.
- **Not done here:** the notification the sketch mentions (the person sees the result on the Workflow Manager screen; a notification belongs with the foreground service) and the one-time WorkManager job (Phase 9).
- **Measured on the emulator** (`scripts/acceptance-phase8.ps1`, SIGKILL between two processes): see TEST_RESULTS.

## 8. Recovery without the screen (Phase 9)
- `Recovery` is wrapped in `SerialRecovery`: one recovery at a time. The application starts recovery when the process starts and `RecoveryWorker` may ask for it at the same moment (after a restart of the phone); the second waits and finds nothing left to do.
- `RecoveryWorker` calls the same `Recovery`, then, if work started (by this call or by the application's own start-up recovery, which can get there first), waits until the scheduler has no plan left, so the system keeps the process alive until the resumed run ends (up to the 9 minutes the system allows one worker).
- **Restart of the phone.** With the setting on, the boot receiver is enabled and enqueues the worker. Measured on the emulator with a real restart: the Recovery Demo was killed with SIGKILL mid-run, the emulator was restarted, the app was started by the system with no screen, the safe step ran again, the step with the recorded action was left for review and ran once in all (journal, audit log and counters).
- **Scheduled work.** `ScheduledWorkflowWorker` runs a workflow as BACKGROUND work. If the app was killed (not force-stopped), the system starts it for the job; a force-stopped app does not run jobs until the person opens it, which is Android's rule, not a defect.
- **Stop.** The notification's Stop (and Android 15's `onTimeout`) cancels every plan: runs and steps are recorded as CANCELLED, so recovery never touches them.
