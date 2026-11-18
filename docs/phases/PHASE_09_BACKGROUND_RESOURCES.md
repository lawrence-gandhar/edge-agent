# Phase 9 — Background and Resource Management

## 1. Goal and exit gate
Run agent work compliantly in the background and adapt concurrency and model lifecycle to battery, thermal and memory conditions.
**Exit gate:** *Demonstrate compliant background execution and task recovery on the emulator.*

## 2. Status
`APPROVED` (by the owner, 2026-11-15)

## 3. Prerequisites
Phase 8 `APPROVED`.

## 4. Scope
**In:** `AgentForegroundService` (`specialUse`), FGS notification with progress and a Stop action, `ResourceMonitor`, `ResourcePolicy`, `ResourceBudget` applied to `AdjustableSemaphore`s and `ModelManager`, `AgentScheduler` (priority queue for user/background plans), WorkManager: `RecoveryWorker`, `ScheduledWorkflowWorker`, `RetentionWorker`, optional boot recovery (user toggle), graceful shutdown.
**Out:** New UI beyond the FGS notification, resource indicators on the Dashboard, and settings toggles.

## 5. Gradle modules touched
`:app` (service, workers, manifest, ResourceMonitor impl), `:execution` (AgentScheduler, budget application), `:ai:runtime` (budget-driven unload), `:domain` (ResourceSnapshot/Budget), `:presentation` (Dashboard indicators, settings).

## 6. Components
See RESOURCE_MANAGEMENT §1–5.

## 7. Reuse from earlier phases
- `AdjustableSemaphore` (P5) receives budgets. No new limiter.
- `ModelManager.unload(reason)` (P6) for thermal/memory unload
- `RecoveryCoordinator` (P8) invoked by `RecoveryWorker`. No duplicate recovery logic.
- `WorkflowRunner` (P8) invoked by `ScheduledWorkflowWorker`
- `RetentionPolicy` (P8) executed by `RetentionWorker`
- `DeviceCapabilityManager` (P1): FOREGROUND_SERVICE and THERMAL_API probes
- `PriorityDispatchQueue` shared by `AgentScheduler` and `InferenceScheduler` (P6), extracted to `:core:common` if it isn't already there

## 8. Implementation steps
1. Verify Android 14/15 FGS rules against the current docs (special-use subtype property, timeouts, start-from-background restrictions). Record them in RESOURCE_MANAGEMENT §4.
2. `ResourceMonitor` (event-driven listeners, lifecycle-scoped) + `ResourcePolicy` (pure table).
3. Apply budgets: semaphores, model load gating, background inference gating.
4. `AgentScheduler` with priorities. The engine's `run` is invoked through it.
5. `AgentForegroundService`: start on a user-initiated plan, update the notification from `LiveState`, stop on queue empty, Stop action → graceful shutdown.
6. Workers: Recovery, ScheduledWorkflow, Retention; boot receiver behind a toggle.
7. Dashboard: battery/thermal/RAM/budget indicators.

## 9. Test plan
| Test | Level |
|---|---|
| ResourcePolicy table (thermal × battery × memory × power save) | Unit |
| Budget change affects only new permits; running nodes untouched | Unit |
| Model unload on thermal SEVERE / low memory (fake monitor) | Unit |
| Foreground service start/stop, notification content, Stop action → plans CANCELLED and model unloaded | Instrumented |
| Background restrictions: starting the FGS from background is refused/handled; app backgrounded mid-run keeps running under FGS | Emulator |
| Service lifecycle: `onDestroy`/`onTimeout` path persists status | Instrumented |
| WorkManager: `TestListenableWorkerBuilder` / `WorkManagerTestInitHelper` for each worker | Instrumented |
| Cancellation from the notification and the UI | Emulator |
| Resource limit enforcement: `dumpsys battery set level 10 unplug` → background plans deferred; `adb shell cmd thermalservice override-status 3` → concurrency drops (API 29+) | Emulator |
| Recovery: kill during a background run → RecoveryWorker resumes per the P8 rules | Emulator |
| Doze: `adb shell dumpsys deviceidle force-idle` → behaviour documented | Emulator |
| Regression: P3, P5, P7, P8 suites | All |

## 10. Acceptance criteria
- [x] FGS is used only while work is active, with a correct notification and type (checked with `dumpsys activity services`: `isForeground=true`, type `0x40000000` special use; it ends by itself when the work ends)
- [x] Budgets respond to simulated battery/thermal/memory conditions (unit table, plus the real signals on the emulator: `cmd thermalservice`, `dumpsys battery`, `am send-trim-memory`)
- [x] Workers run and recovery works without opening the UI (restart of the emulator with the setting on; a scheduled workflow after the process was killed)
- [x] No polling loops (Konsist rule over the resource code; proven with a planted `delay`)
- [x] Battery/memory measurements recorded (TEST_RESULTS, Phase 9; battery on the emulator is observation only, L90)
- [x] All regressions green (host 625, API 35, 26 and 37 instrumented runs; the API 37 Compose navigation cases are the known L22)

## 11. Physical-device validation pending
Real thermal throttling, OEM battery optimisation killing the FGS, Doze/App Standby behaviour on hardware, battery drain measurements.

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| FGS policy changes in newer Android | Verified at implementation; type isolated to one manifest entry + one class |
| OEM kills despite FGS | Documented (D6); recovery covers it |

## 13. Docs to update
RESOURCE_MANAGEMENT, TASK_RECOVERY, ANDROID_PERMISSIONS (FGS, boot), TEST_RESULTS (battery/memory), KNOWN_LIMITATIONS, IMPLEMENTATION_STATUS.

## 14. Deviations from this plan (as built)
- **`PriorityGate` instead of `AdjustableSemaphore` + `PriorityDispatchQueue`.** One class does both jobs (resizable permits and a priority queue), in `:core:common`; it also replaced the engine's semaphore, the inference queue and the per-agent limiter. `AgentScheduler` is a thin layer over it.
- **The listeners live as long as the process**, not only while work is active (L91); they cost nothing while nothing changes.
- **No `RetentionWorker` constraint on idle**, only "battery not low"; the daily period and the work itself are as planned.
- **The boot wake-up is a component the setting switches on and off**, and only enqueues the recovery worker; `SerialRecovery` makes it safe next to the start-up recovery (ADR-042).
- **No screen to schedule a workflow** (L86): the plan's out-of-scope list allowed only the notification, the Dashboard indicators and settings toggles.
- **A scheduled run started from the background cannot have the foreground service** (L87); the plan expected the service to start from any user-visible action only, which holds, and the rest is logged and handled.
- **Charging is the "plugged" reading** (a defect found on the emulator), not the battery status text.
- **Doze** was forced on and off and recorded; nothing in the app needed to change for it.
