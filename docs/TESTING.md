# Testing Strategy

**Applies to:** every phase · **Related:** [TEST_RESULTS](../TEST_RESULTS.md), [KNOWN_LIMITATIONS](../KNOWN_LIMITATIONS.md)

## 1. Test pyramid

| Level | Tooling | Location | Runs on |
|---|---|---|---|
| Unit (pure logic) | JUnit 5 (JVM modules) / JUnit 4 (Android modules), MockK, Turbine, `kotlinx-coroutines-test` | `src/test` | JVM |
| Android unit | Robolectric (only where Android framework types are unavoidable, e.g. Intent building) | `src/test` | JVM |
| Architecture | Konsist | `:core:testing` arch test source set, run in `:app` tests | JVM |
| Integration | Room in-memory DB, real `ToolExecutor` + fakes, engine + mock agents | `src/test` / `src/androidTest` | JVM / emulator |
| Instrumented | AndroidX Test, `MigrationTestHelper`, service tests | `src/androidTest` | Emulator |
| Compose UI | `createAndroidComposeRule`, semantics-based | `presentation/src/androidTest` | Emulator |
| Emulator acceptance | PowerShell + adb scripts, screenshots, logcat checks | `scripts/` | Emulator |

## 2. Shared test infrastructure (`:core:testing`, DRY)
- `MainDispatcherRule`, `TestDispatcherProvider`, `FakeTimeProvider`, `FakeIdGenerator`
- Fakes for every `:domain` interface: `FakeAccessibilityGateway`, `FakeNotificationSource`, `FakeIntentLauncher`, `FakeDeviceStatusReader`, `FakeLlmProvider` (scripted responses), `FakeCapabilityManager`, `InMemorySharedStateStore`
- Builders: `aPlan { node("A") ; node("B", dependsOn = "A") }`, `aToolSpec {}`, `aNotification {}`
- Mock agents: `ScriptedAgent` + `MockBehaviour` (MULTI_AGENT_DESIGN §5)
- `ConcurrencyProbe`: records start/end timestamps and max observed concurrency (scenario A, concurrency cap)

A fake is never re-declared in a feature module. If one is missing, it is added to `:core:testing`.

## 3. Emulator environment

| AVD | Image | RAM / data | Role |
|---|---|---|---|
| `Agent_API35` | `system-images;android-35;google_apis;x86_64` | 8 GB / 32 GB | **Primary target**: all instrumented and acceptance tests; Gemma inference |
| `Agent_API26` | `system-images;android-26;google_apis;x86_64` | 2 GB / 8 GB | minSdk smoke: install, launch, navigation, Room, non-AI tools, permission flows |
| `Pixel_8_API37` (existing) | API 37 google_apis_playstore | 4 GB | Forward-compat smoke at the end of each phase |

Acceleration: WHPX (verified). The `google_apis` images (not playstore) allow `adb root` for test setup such as enabling services.

**minSdk strategy:** Android Lint `NewApi` errors are fatal, every API-gated call goes through `Sdk.atLeast`, unit tests cover both branches with injected SDK level, and API 26 AVD smoke runs at each phase gate. KNOWN_LIMITATIONS L9 records that this doesn't prove compatibility on API 27–34.

## 4. Emulator scripts (`scripts/`, PowerShell, created in Phase 0 build)

| Script | Does |
|---|---|
| `emulator.ps1 -Avd <name> [-Headless] [-Wipe]` | Boot the AVD, wait for `sys.boot_completed`, disable animations |
| `build.ps1` | `gradlew assembleDebug detekt lintDebug` + manifest verification |
| `install.ps1` / `launch.ps1` | `adb install -r` / `adb shell am start -W` (records cold-start time) |
| `test.ps1 -Suite unit|instrumented|all` | Runs the Gradle tasks and copies reports to `build/test-artifacts/<timestamp>/` |
| `logs.ps1` | `adb logcat` filtered by app PID + tag prefix `EA/` |
| `grant-test-access.ps1` | **Emulator-only**: enables the accessibility service/notification listener via adb for automated tests |
| `offline.ps1 -On/-Off` | Toggles Wi-Fi/data on the emulator |
| `kill-process.ps1` | `adb shell am kill` for recovery tests |
| `screenshot.ps1 -Name` | `adb exec-out screencap -p` into the test artifacts |
| `verify-manifest.ps1` | Fails if `INTERNET` or forbidden permissions appear in the merged manifest |
| `benchmark-startup.ps1 -Runs N` | Cold-start median via `am start -W` (baselines in TEST_RESULTS) |
| `ui.ps1` | Helpers for UI automation with `uiautomator dump` (tap by text, scroll, selected-state check) |
| `acceptance-phase1.ps1` | Scripted Phase 1 emulator acceptance (10 checks); later phases get their own `acceptance-phaseN.ps1` |

## 5. Mock-agent strategy (before any LLM, spec §23.3)
- Phase 5 tests use only `ScriptedAgent`s, `runTest` virtual time and `ConcurrencyProbe`. **No inference is used to validate concurrency.**
- They prove scheduling, chaining, aggregation, shared-state consistency, failure isolation, cancellation, timeout and recovery (scenarios A–E plus extras in PARALLEL_EXECUTION §5).
- A debug-only "Engine Demo" screen runs the same scenario plans on the emulator so the dashboard shows the DAG live. Screenshots are captured for TEST_RESULTS.
- The same scenario suite is re-run unchanged in Phases 7–10 as regression.

## 6. Hardware-specific validation
For each hardware-bound feature (KNOWN_LIMITATIONS L1–L8): test emulator behaviour, verify capability detection, verify graceful failure, record the limitation, and mark physical-device validation **PENDING** in TEST_RESULTS. Emulator acceptance is never reported as hardware validation.

## 7. Observability checks
Structured log rows (`log_entries`) contain task ID, agent ID, parent task ID, tool, timestamps, duration, status, error, model, token usage and approval status. Tests assert that the row exists for each tool call and that no notification text appears in any log column (redaction test).

## 8. Performance baselines
Captured from Phase 0 (app start) onward and extended each phase (RESOURCE_MANAGEMENT §6). Each measurement records the AVD, a cold/warm label and the median of 5 runs.

## 9. Gate checklist (every phase)
1. `build.ps1` green (compile + detekt + lint + manifest check)
2. Unit and integration tests green
3. Instrumented and Compose tests green on `Agent_API35`
4. Smoke on `Agent_API26` (from Phase 1)
5. Phase acceptance scenarios executed with evidence
6. Docs updated, status `AWAITING_APPROVAL`

## 10. Device test infrastructure (Phase 2)

- **Where:** all on-device tests for the four tools are in `:app` (`app/src/androidTest/.../tools`) so they run against the real app: the real manifest (`<queries>`), real Hilt graph and real system services. A debug-only `ToolsEntryPoint` gives tests the same injected instances the app uses.
- **Enabling services:** `DeviceShell` (test-only) turns on the accessibility service and notification listener with `settings put secure` / `cmd notification`, and falls back to the secure setting on Android 8 (no `cmd notification`). It uses `UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES` so the test harness does not suppress the service under test. Real users enable both manually in Settings.
- **Debug source set (`app/src/debug`, never in release):** `TestNotificationPoster` posts a messaging-style notification with a reply action; `ReplyRecorderReceiver` records replies; `PostTestNotificationReceiver` lets adb post one (explicit component required, implicit broadcasts cannot reach manifest receivers on Android 8+).
- **Scripts:** `grant-test-access.ps1 [-Revoke]` (adb convenience), `acceptance-phase2.ps1` (drives the real Tool Testing screen), `Invoke-AdbQuiet` in `common.ps1`.
- **Rules learned:** wait for real content, not just the package, before asserting on another app's screen; never press HOME before starting an activity from the test process (background activity starts are blocked on newer Android); do not assert on a platform behaviour that differs per version without making the dependency explicit (the notification redaction test asserts on API 35 and skips elsewhere with a stated reason).
- **API 37:** Compose/Espresso tests cannot run (`InputManager.getInstance` missing); real-service tests run.

## 11. Phase 3 test infrastructure
- **Fakes** (in `:core:testing`, `SecurityFakes.kt`): `InMemoryApprovalStore` (same compare-and-set rules as the Room store, guarded by a mutex), `InMemoryAuditStore`, `InMemoryToolJournal`, `FakeApprovalAnnouncer`, `FakeToolInvoker`, `FakeApprovalRequester`, `FakeApprovalResolver`, `BrokenFieldCipher`, and `testFieldCipher()` (the real AES-GCM class with a fixed key, so tests exercise production crypto).
- **Pipeline fixture:** `PipelineFixture` and `SpyTool` in `:tools:registry` tests wire every stage with in-memory stores. A tool that counts its executions makes "never reaches the tool" an assertion.
- **Two implementations, one rulebook:** the in-memory approval store and the Room store must behave the same, so the concurrency and expiry rules are tested twice (JVM and real SQL on a device).
- **Migration test:** `MigrationTest` uses `MigrationTestHelper` with the exported schemas as androidTest assets (configured in `core/database/build.gradle.kts`).
- **API 37:** run only the tests that do not need Compose: `./gradlew :app:connectedDebugAndroidTest :core:database:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.package=com.personal.edgeagent.tools,com.personal.edgeagent.core.database"`.
- **Acceptance:** `scripts/acceptance-phase3.ps1` (29 checks through the real UI). Rebuild before installing: `./gradlew :app:assembleDebug`, then `scripts/install.ps1`.
- **Secure screens:** a screenshot of the Approval Centre is solid black by design, so the script takes no screenshot there; `FLAG_SECURE` is asserted from `dumpsys window` instead.
- **Negative proof for architecture rules:** plant a violating file, confirm the rule fails, remove it, confirm it passes (done for the four new rules).

## 12. Phase 4 test infrastructure
- `:core:testing` `StateFakes.kt`: in-memory `SharedStateStore`, `TaskStore`, `ArtifactStore`, `EventStore`, `FakeLiveStateSource`, `FakeStateLab`. Shared by `:execution` and `:presentation` tests (no second set of fakes).
- `StateStoresTest` (`:core:database` androidTest) runs the same scenarios against real Room and the real Keystore; the process-death test closes and reopens the database file.
- `MigrationTest` covers 1 to 2 and 2 to 3 with exported schemas.
- `scripts/acceptance-phase4.ps1` drives the State Lab through the UI and kills the process. Rebuild first: `install.ps1` does not build (T7).
- Concurrency tests assert the invariant (stored = reported successes) with the default bound and exactness (1,000) with a large bound, instead of asserting that nothing ever gives up.

## 13. Phase 5 test infrastructure (mock strategy as built)
- Engine tests run in virtual time (`runTest`), so "3 x 1 s takes 1 s" is an exact assertion (1,000 ms), not a tolerance. `EngineFixture` builds the real engine over in-memory stores and the scripted agents, with the probe on the test scheduler's clock.
- Device tests run the same scenarios in real time on real Room and Keystore with generous tolerances; overlap is proven by `ConcurrencyProbe`, never by the clock alone.
- `FakeScenarioRunner` and `FakeExecutionMonitor` (`:core:testing`) drive the view-model and Compose tests; there is no second set of fakes.
- `EngineBenchmarkTest` logs the baseline numbers (logcat tag `EngineBenchmark`); it only asserts that nothing is absurdly slow.
- `scripts/acceptance-phase5.ps1` drives the Engine Demo and Monitor through the UI, reads one screen snapshot for the mid-run checks, and cancels a run. Rebuild first (T7).
- New layer rules need a negative proof (plant a violation, see it fail, remove it). Architecture sources are Gradle test inputs (ADR-027).

## 14. Phase 6 test infrastructure
- **`FakeLlmProvider`** (`:core:testing`, in the style of the Phase 5 scripted agents): answers from a script, can delay, records every request and every load and unload event. **`FakeModelStore`** and **`FakeModelManagement`** serve the runtime and screen tests, so no test builds its own.
- **Runtime tests** run in virtual time on the JVM (`:ai:runtime`, 33 tests); timeouts, idle unload and queue order need no real waiting.
- **Real-model tests** (`ModelInferenceDeviceTest`) need a `.litertlm` file in the app's models folder. Without it they are skipped, never faked, and the acceptance script fails instead. Put one there with `scripts/push-model.ps1`. A Gradle `connectedDebugAndroidTest` run **uninstalls the app at the end, which deletes the model**; to run the model tests, install the APKs and use `adb shell am instrument -w -e class com.personal.edgeagent.tools.ModelInferenceDeviceTest com.personal.edgeagent.test/androidx.test.runner.AndroidJUnitRunner`.
- **Pipeline proof:** `InferenceDeviceTest` drives a scripted model through the real `ToolCallLoop` and the real security pipeline and reads the audit log: EXECUTED for an allowed read, NOT_ALLOWED for a tool outside the model's allow-list, never EXECUTED for a risky call.
- **Offline proof:** `theInstalledAppHasNoNetworkPermission` and `theOperatingSystemRefusesAnyConnectionFromTheApp`.
- **Benchmarks** log to logcat (tag `InferenceBenchmark`): load time, answer time, speed, PSS before and after, cancel latency, capability refresh time.

## 15. Phase 7 test infrastructure
- **`AgentsFixture`** (`:agents` tests): the real engine, the real settings repository (in-memory store), the real specialists and the real native adapter, with a scripted model (`ScriptedModel`) and a fake invoker factory that enforces each agent's grant the way the real scoped invoker does. Approval is played with `FakeApprovalRequester`.
- **`AgentRuntimeAdapterContract`** (`:core:testing`): 12 behaviours every adapter must show, run against the native loop, ADK and Koog (`NativeAdapterContractTest`, `AdkAdapterContractTest`, `KoogAdapterContractTest`). A new adapter is one subclass.
- **Device tests:** `AgentsDeviceTest` (no model: rules, least privilege, switched-off agents, settings in the database, approval and decline of a reply through the real Approval Centre path) and `AgentsModelDeviceTest` (real model, skipped without one: exit-gate workflow, model-drafted reply, planner prompt set, the three adapters, automation on the real screen, load on demand). Numbers go to logcat tag `AgentsBenchmark`.
- **Compose:** `AgentsScreenTest` (7) and `CommandBarTest` (5).

## 16. Phase 8 tests
| Level | What | Where |
|---|---|---|
| Unit | State machine (every pair of statuses), engine guard and resume, compiler, codec, condition evaluator, workflow runs (conditions, parallel steps, cancel, checkpoint approve, decline and expiry), recovery classifier table, **simulated process death** (a "dead" process with its own clock writes into the stores; a second one recovers from them), memory writer, reader, retention, deletion, view models, draft conversion | `:execution`, `:workflow`, `:presentation` |
| Architecture | Workflow module isolation, memory writes only through the writer, task writes only through the state machine (each proven with a planted violation) | `:app` `ArchitectureTest` |
| Integration (device) | Room stores with the real cipher: encrypted at rest, tag filters (a `%` or `_` is not a wildcard), retention touches only finished old work, deleting a task leaves no orphan artifact, `VACUUM`, journal `callsOf`, migration 5 to 6 | `:core:database` androidTest |
| Compose | Workflow Manager (buttons, review list, editor) and Shared Memory (tiers, confirm dialogs, retention chips) | `:presentation` androidTest |
| Emulator (services) | Create, edit, delete, run, cancel; checkpoint approve and decline through the real Approval Centre path; the Workflow agent; recovery of a seeded interrupted request; memory and retention on the real database | `WorkflowsDeviceTest` |
| **Emulator (exit gate)** | **A real process kill:** `RecoveryKillDeviceTest` is two methods run by `scripts/acceptance-phase8.ps1` with SIGKILL between them; then the real screens are driven | `acceptance-phase8.ps1` |

How to run the kill test by hand: install the app and its test APK (`gradlew :app:installDebug :app:installDebugAndroidTest`), then `adb shell am instrument -w -e phase start -e class com.personal.edgeagent.tools.RecoveryKillDeviceTest#start com.personal.edgeagent.test/androidx.test.runner.AndroidJUnitRunner`, kill the process (`adb shell run-as com.personal.edgeagent kill -9 <pid>`), start the app, and run the same with `-e phase verify` and `#verify`. Without the `phase` argument both methods are skipped, so a normal Gradle run is unaffected.

## 17. Phase 9 tests
- **Unit (host):** `PriorityGateTest` (limit, priority order, shrink and grow while running, zero holds, bypass, cancellation), `ResourcePolicyTest` (the whole table), `SchedulingTest` (budget sets plans at once, priority, background held and released, `cancelAll`, governor, a running plan follows the budget for new nodes only), `ModelResourceGuardTest` (heat unloads and refuses a load, cooling restores, a reply in progress is not cut off), the Dashboard card text and the restart setting, `ProgressText`, the thermal mapping.
- **Device (`BackgroundDeviceTest`, 13 tests):** the conditions are real, not faked: heat from `cmd thermalservice override-status 3`, battery from `dumpsys battery unplug / set level`, memory pressure from `am send-trim-memory`; the app's own monitor hears them. Also the service life cycle (`dumpsys activity services`, `dumpsys notification`), the Stop action through the service, the three workers through `TestListenableWorkerBuilder` with the app's factory, unique and cancellable scheduling, and the boot receiver following the setting. Everything is put back in `@After`.
- **Scripted (`scripts/acceptance-phase9.ps1`):** Dashboard card against real heat and battery; a real foreground service with its type and notification; the app sent to the background; the real Stop button in the notification (a long workflow held by `StopActionDeviceTest`); `kill -9` then a real restart of the emulator (`adb reboot`) with the restart setting on and recovery by a worker without any screen; a scheduled workflow run by the system after the app was killed; Doze forced on and off.
- **Why a real restart:** the shell cannot send the protected `BOOT_COMPLETED` broadcast ("Permission Denial"), so the only honest way to test the boot path is to restart the emulator.

## 18. Phase 10 tests
- **Unit (host):** `LogsAndPrivacyTest` (filters, row wording, the privacy report), `InferenceRecorderTest` (a row per request with model, tokens and duration; the reply text is never logged), `PromptInjectionTest`, `StressTest` (a 32-node plan 50 times, eight plans at once, 50 shared-counter runs, a failure inside a large plan), two new architecture rules.
- **Compose (device):** `LogsPrivacyScreensTest`.
- **Coverage:** `./gradlew koverVerify` (merged unit tests, `:domain`, `:execution`, `:core:security`, `:tools:registry`, 80 percent of lines; the HTML report is `build/reports/kover/html`).
- **Repeat run:** the concurrency-heavy unit suites (`:core:common`, `:execution`, `:ai:runtime`, `:workflow`) were run 25 times in a row with the test tasks cleaned each time (log in `build/test-artifacts/phase10-repeat.log`).
- **Emulator:** `scripts/acceptance-phase10.ps1` for the new screens, and `scripts/acceptance.ps1` runs every phase's script and prints one line per phase.
