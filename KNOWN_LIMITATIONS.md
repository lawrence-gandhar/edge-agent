# Known Limitations

Legend: **E** = verifiable on emulator, **P** = physical-device validation required, **D** = design limitation (by choice).

## Platform / hardware

| # | Limitation | Type | Notes |
|---|---|---|---|
| L1 | Gemini Nano (AICore / ML Kit Prompt API) is not expected to be available on x86_64 emulators. **Confirmed in Phase 6**: the probe reports Unavailable on API 35, 26 and 37 and the router falls back to LiteRT-LM | P | The emulator only verifies capability detection and graceful `ModelUnavailable`. |
| L2 | Gemini Nano function calling requires Gemini Nano 4 (PREVIEW stage) on supported devices | P | On other devices Nano is used for text-only tasks, or not at all. |
| L3 | ML Kit GenAI enforces battery quotas and doesn't run in the background | D/P | Background agents route to LiteRT-LM. |
| L4 | Flashlight: the `Agent_API35` emulator advertises a flash feature (Phase 1 probe reports Available), so it cannot prove a working torch. Corrected in Phase 1; the earlier assumption that emulators report no flash was wrong for this AVD | P | Phase 2 exercises `CameraManager.setTorchMode` on the emulator and handles failure; physical validation is still pending. The no-flash path is covered by a fake. |
| L5 | Thermal status (`PowerManager.getCurrentThermalStatus`, API 29+) is synthetic on emulators | P | API 26–28 report "unknown". |
| L6 | Real RAM pressure, OEM battery optimisation and app-standby behaviour differ per manufacturer | P | — |
| L7 | Notification reply via `RemoteInput` depends on the sending app; emulator tests use a test app that posts its own notifications | E/P | — |
| L8 | Gemma inference on the emulator runs CPU-only, so latency is not representative of a device GPU/NPU. **Measured in Phase 6** (TEST_RESULTS): about 11 tokens/s on the 8 GB emulator, 2.5 on the 2 GB one | P | Benchmarks are labelled per environment. |
| L9 | API 26 AVD is used for smoke tests only; behaviour on API 27–34 is inferred | D | Spot checks are run if regressions appear. |
| L10 | Phase 0 performance baselines (cold start 4970 ms on API 35, 917 ms on API 26) are debug builds on emulators | P | The API 35 emulator is much slower to cold start. Re-measure on the real device and on a release build. |
| L12 | The Permissions screen's live refresh-on-resume after a permission change was not demonstrated: revoking a runtime permission kills the process | E | Relaunch reads real OS state (verified). Resume refresh is covered for capabilities by `NavigationTest`. |
| L13 | Instrumented suites were run on API 35 and API 26. API 37 got an install, launch and (Phase 16) the wake word acceptance script, not the instrumented suites | E | API 27 to 34 remain inferred (L9). |
| L11 | Phase 0 verified only the minimal Compose screen. Nothing in Phase 0 exercises accessibility, notifications, AI or background features | — | Covered by later phases. |

## Tooling

| # | Limitation | Notes |
|---|---|---|
| T1 | detekt 2.0.0-alpha.6 is a pre-release | Rechecked in Phase 10: alpha.6 is still the newest published version; no stable 2.0 exists. Revisit when it ships. |
| T2 | Java on this machine fails on IPv6 redirects, so Gradle/wrapper downloads need `-Djava.net.preferIPv4Stack=true` | `scripts/common.ps1` sets `JAVA_OPTS`. Direct `./gradlew` use needs it too (TROUBLESHOOTING). |
| T3 | ADK vs Koog require different `litertlm` versions | ARCHITECTURE_DECISIONS ADR-008. Resolve in Phase 6/7. |
| T4 | `accessibility` and `notification access` status are read from system settings strings and `NotificationManagerCompat`; they do not prove our services are bound | Service binding is verified in Phase 2 when the services exist. |
| T5 | Only approval summaries and arguments are encrypted (`FieldCipher`); the log table is plain | Log entries and audit rows never contain private text or arguments (audit stores a digest only). Memory and artifact encryption arrive with those features |

## Design choices

| # | Limitation | Reason |
|---|---|---|
| D1 | `strictOffline` build cannot download models; files are imported via `adb push` / SAF | ADR-001 |
| D2 | Inference is serialised (1 permit by default); "parallel agents" overlap only on non-inference work | ADR-004 |
| D3 | Financial/purchase actions are always blocked, even with approval | ADR-005, spec §12 |
| D4 | Encrypted columns cannot be SQL-searched | ADR-007 |
| D5 | Accessibility automation never interacts with password fields, secure (FLAG_SECURE) screens, or authentication prompts | spec §10 |
| D6 | Foreground services don't guarantee indefinite execution; the OS may still stop work | spec §17 |


## Phase 2 findings

| # | Limitation | Type | Notes |
|---|---|---|---|
| L14 | **Android 15+ hides reply-capable notifications from third-party listeners.** Without the user allowing the `RECEIVE_SENSITIVE_NOTIFICATIONS` app-op, the title becomes the app name and the text "Sensitive notification content hidden" (replies and actions still work). Real chat apps' notifications are exactly this shape | P | The tool flags `contentHidden: true` so agents never treat the placeholder as a message. One-time user step: `adb shell appops set com.personal.edgeagent RECEIVE_SENSITIVE_NOTIFICATIONS allow`, then re-toggle notification access (trust is decided when the listener binds). Verified on API 35 emulator only; **must be validated on the physical device**. Not redacted on the API 37 emulator build |
| L15 | AppFunctions cannot be executed by this app: `EXECUTE_APP_FUNCTIONS` is `internal\|privileged`, the service only exists on newer platforms, and no functions are registered on the test images | D | Investigated, documented, not faked. Revisit only if the app is ever installed as a privileged system app |
| L16 | Android disables an app's accessibility service when the app is force-stopped | D | After `am force-stop` or a crash the user must re-enable it. Test scripts re-enable it through adb (emulator only) |
| L17 | Accessibility cannot read `FLAG_SECURE` windows, password fields (masked), or this app's own screens (blocked on purpose) | D | By design (docs/ACCESSIBILITY_SERVICE.md) |
| L18 | Payments and account-security controls are refused even with approval; the word list over-blocks ("Payment methods", "Checkout") | D | Safer to over-block. The list is one place to tune (`SensitiveActionLexicon`) |
| L19 | The Bluetooth settings page is absent on the API 26 image; the tool reports `Unavailable` | E | Correct behaviour; other panels open |
| L20 | Flashlight: the emulators accept `setTorchMode` or report it unavailable, which cannot prove a physical torch | P | Physical validation pending (L4) |
| L21 | Notification reply was verified only against the app's own test notification (real `RemoteInput` + `PendingIntent`), not WhatsApp/Messages | P | Physical-device validation with a real messaging app pending |
| L22 | Compose-based instrumented tests cannot run on the API 37 emulator (androidx.test/Espresso incompatibility) | T | Target API for tests is 35 per spec. The real-service tests do run on API 37 |
| L23 | ~~Tool Testing is reachable in release builds and can drive the tools~~ **Resolved in Phase 3**: Tool Testing holds only the `ToolInvoker`, so every call it makes passes validation, policy and approval. It is still present in release builds, as a fixed fully permitted principal | D | Phase 5+ gives agents their own restricted principals; whether the screen stays in release builds is a Phase 10 decision |
| L24 | `SEND_SMS` is not requested and never will be: SMS only opens the composer, the user presses Send | D | Spec section 10 |
| T6 | Repeated `FileSystemException` build failures on Windows (temp jars locked by lingering Gradle daemons) | T | `./gradlew --stop`, then rerun |

## Phase 3 findings

| ID | Limitation | Type | Mitigation / next step |
|---|---|---|---|
| L25 | User policy rules (tighten-only) are implemented and validated but not persisted and have no UI | D | The built-in policy (allow LOW/MEDIUM, ask for HIGH, deny CRITICAL) is what runs today. A rules screen and storage fit Phase 10 |
| L26 | Approval summaries contain the text that would be sent (for example a reply) and are shown on screen | D | Encrypted at rest, shown only in the `FLAG_SECURE` Approval Centre, never in the notification or in logs |
| L27 | If the Keystore key is lost (app data restore, OS fault), stored approvals cannot be decrypted | D | They show as "Unreadable (the encryption key changed)" and expire within minutes anyway; new requests fail closed if encryption fails. No reset screen was built because nothing long-lived is encrypted yet |
| L28 | Approval and audit rows are never pruned | D | Rows are small and digests only. Retention settings belong to the Privacy Dashboard (Phase 10) |
| L29 | The audit log is append-only in the app (no update or delete API) but a rooted device can edit the database file | D | Out of scope (SECURITY_MODEL section 7) |
| L30 | After a tool call fails, its idempotency key stays used: retrying needs a new key | D | Intentional ("never blindly retry uncertain actions"). The Tool Testing screen makes a new key per tap |
| L31 | While a call waits for approval, the pinned result and waiting cards take most of a small screen, leaving little room for the control list | D | Scrolling still works. A compact layout is a Phase 10 polish item |
| L32 | The approval heads-up notification is silently dropped if the notification permission is not granted | D | The request is still in the Approval Centre. The Permissions screen shows the missing permission |
| L33 | A process kill while a call is parked loses the parked call from Tool Testing (the approval itself is expired by the restart rule) | D | By design (docs/APPROVAL_ENGINE.md). Phase 8 recovery covers agent tasks |
| L34 | Keystore protection level (hardware, TEE or StrongBox) was verified only for the API surface; emulators are software-backed | P | Physical-device validation pending: `KeystoreSecretKeyProvider.protection()` should report HARDWARE |
| L35 | The R8 release build was smoke-tested only with the debug key, on one emulator | E | Release signing and a physical-device check belong to Phase 10 |
| L36 | Cold-start timing depends heavily on ART compilation state (3.3 s fresh install, 1.2 s after compile on the same emulator) | E | Earlier phases' timings are not comparable. Measure on the physical device with a compiled build in Phase 10 |
| T7 | `scripts/install.ps1` installs the last built APK and does not rebuild | T | Run `./gradlew :app:assembleDebug` first (a stale build was caught during acceptance) |
| L37 | Concurrent writers on one hot key can give up after the retry bound and the update is reported as `StateContention` (consistency is preserved: stored value = reported successes). Default bound 200 with capped random backoff (raised from 25 in Phase 5); the State Lab uses 1,000. Phase 5 must decide what an agent does when its write gives up | D | Documented in docs/SHARED_STATE.md; State Lab shows the "gave up" count |
| L38 | The State Lab developer screen is part of every build (not only debug) and appears under "Screens" on the dashboard | D | Hide it behind a developer toggle or a debug source set in Phase 10 |
| L39 | Instrumented runs on a cold or loaded emulator can time out once (Settings load, activity launch, one pipeline assertion); each passed alone and on rerun. In Phase 5 the API 26 full `:app` run failed in 4 of 6 runs this way (also with the engine tests excluded); in Phase 6 it failed in 1 of 4. One API 35 failure was traced to a racy Phase 3 test and fixed. The root cause of the API 26 failures is unproven | E | Phase 10 hardening: investigate with logcat captured on failure |
| L40 | Events are stored as plaintext identifiers (task id, key, version) and never values; anyone with the database file can see which keys changed and when | D | ADR-021. Values, goals and artifact content are encrypted |
| L41 | The live event flow drops the oldest event for a slow collector; the database is the source of truth and can be re-read | D | Persisted events are ordered by an autoincrement sequence |
| L42 | Tables `agent_configs`, `conversation_turns`, `memory_items` are not created yet. Phase 5 uses `tasks` rows (plus events) for node history and created no `node_runs` table | D | Created by Phase 7 and 8 when first used |
| L43 | DB latency on real storage (p95) is unmeasured | P | Physical-device validation pending |
| L44 | The Execution Monitor shows only the most recently started plan, in memory; the database holds the history but no screen lists past runs yet | D | Run history view belongs to Phase 10 (Logs) |
| L45 | `OutputSchemaChecker` checks that required output keys exist, not their types. A full schema check needs the JSON-schema validator that lives in `:tools:registry`, which `:execution` may not import | D | Move the validator to a shared module when the real agents (Phase 7) need typed outputs |
| L46 | ~~A plain `Semaphore` caps concurrency; the cap cannot change while a plan runs~~ **Resolved in Phase 9**: `PriorityGate` resizes while plans run; running work is never stopped, new nodes follow the new size | D | Done |
| L47 | Delegation loop detection compares `(agentId, params)` along the chain; two agents that delegate to each other with changing parameters are stopped only by the depth limit (3) | D | By design, the depth limit is the backstop |
| L48 | Failures to write task rows or events never stop a run (the monitor and the result still tell the truth for this session), and are not surfaced anywhere yet | D | Surface in the Logs screen, Phase 10 |
| L49 | The Engine Demo and Execution Monitor are visible in every build, and the scripted agents ship in the app | D | Hide behind a developer toggle or a debug source set in Phase 10 |
| L50 | Scripted agents are given no tools through the engine (least privilege); the retry-safety rule is proven with a fake tool invoker and the real `ToolEffects` wiring, not with a real side-effecting tool | D | Real agents with real tools arrive in Phase 7 |
## Phase 6 findings
| ID | Limitation | Type | Mitigation / plan |
|---|---|---|---|
| L51 | The smallest Gemma (Gemma 3 1B, 584 MB) is license-gated on Hugging Face, so it could not be downloaded without the owner accepting the license. Verification used Gemma 4 E2B (2.6 GB), the smallest ungated Gemma | E | The provider takes any `.litertlm` file. The owner can download Gemma 3 1B and import it with "Import a model file" (see BUILD_AND_DEPLOY section 8); it has not been run |
| L52 | Gemini Nano has never run: the emulator has no AICore, so only the availability probe and graceful degradation are verified. Native tool calling (Nano 4 preview) is not used at all | P | Physical-device validation pending. Written against the real 1.0.0-beta5 signatures |
| L53 | LiteRT-LM ships only `arm64-v8a` and `x86_64` libraries, so 32-bit-only phones cannot run local models | D | The `LOCAL_MODEL_RUNTIME` capability reports it; the rest of the app still works |
| L54 | Only the CPU backend is used. GPU and NPU backends, real phone speed, thermal behaviour and battery cost are unmeasured. Emulator speed (about 11 tokens/s on a fast host, 2.5 on the 2 GB emulator) says nothing about a phone | P | Physical-device validation pending |
| L55 | Token counts are an estimate (3.5 characters per token) because the providers expose no tokenizer here, so tokens/s is approximate and the context window check is conservative | D | Use a real tokenizer count if a provider exposes one |
| L56 | A small model can fail to follow the JSON tool-call format. The codec repairs once, then stops the loop; nothing is executed from an unusable reply. Real reliability of tool calling per model is not measured beyond one call | D | Phase 7 measures it with the real agents; deterministic paths stay preferred |
| L57 | The release (R8) build has keep rules for LiteRT-LM and compiles, but it was not run on a device. The debug APK is what was tested and what is sideloaded | E | Release signing and a physical-device check belong to Phase 10 (L35) |
| L58 | Importing a multi-gigabyte model copies it (so storage briefly holds two copies when imported with the picker) and takes about 20 s on the emulator; there is no progress bar and no resume | D | The screen says it is importing; polish in Phase 10 |
| L59 | Routing is still a fixed preference (LiteRT-LM first, Gemini Nano second). Since Phase 9 heat and low memory give the model back and refuse loads (`ModelResourceGuard`), but they do not change which provider is chosen | D | By design: there is one local runtime that works on the emulator |
| L60 | Only one model is loaded at a time and a model unloads after 5 minutes without use; the first request after that pays the load time again (0.5 s to 10 s here) | D | By design (ADR-004); the idle time becomes a setting in Phase 9 |
| L61 | ML Kit pulls in Google's telemetry transport. The `INTERNET` permission it declares is removed, so it cannot send anything, but its code and manifest components are still in the APK | D | ADR-029. Re-check the merged manifest whenever a Google library is added (the manifest check does) |

| T8 | Konsist reads source files Gradle could not see, so the build cache could answer the architecture tests without re-reading changed sources | T | Fixed in Phase 5: all production sources are declared inputs of the app unit tests (see `app/build.gradle.kts`) |

## Phase 7 findings
| ID | Limitation | Type | Mitigation / plan |
|---|---|---|---|
| L62 | Gemini Nano has not driven an agent: the emulator has no AICore (L52). The adapters and agents are model-agnostic and tested with Gemma through the gateway | P | Physical-device validation pending |
| L63 | The model planner was measured on 11 prompts with one model (Gemma 4 E2B): 11 of 11 plans well formed, 10 of 11 chose the right agents (it sent "draft a text to 5551234 saying I am late" to the notification agent). Before a worked example and a bracket repair it was 4 of 11 well formed. A smaller model (Gemma 3 1B) is untested | D | Fixed rule templates handle the common requests with no model; the planner is the fallback. Re-measure per model |
| L64 | ADK and Koog work through the shared runtime but are heavy: the debug APK grew from 68.6 to 91.8 MB and the release (R8) APK from 53.2 to 67.7 MB, and they carry network-capable libraries (Google auth and GenAI client code, Ktor client and server, kotlin-reflect, SLF4J). They are inert (no `INTERNET` permission; cloud model classes are forbidden by an architecture rule) but present; lint reports a trust-all TLS manager inside ADK's `google-http-client`, which cannot run without a network. The release build needed two fixes: ADK's `kxml2` copy of the XML parser interface is excluded (Android has its own) and one R8 `-dontwarn` for Ktor. Their own LiteRT-LM models are not used (ADR-032) | D | The native loop is the default (ADR-035). Drop a framework if it is never chosen; R8 shrinking of the release build is unmeasured (L57) |
| L65 | The fixed rule templates are English and keyword based ("battery", "flashlight", "reply ... saying ..."). Another phrasing falls to the model planner, which needs a model | D | Add templates or phrasings as needed; a model fallback exists |
| L66 | The Automation agent does one action per step, shows the model only the labels of the controls on screen (not positions or structure), and was run on the Settings app only. A wrong choice by a small model is possible; every action still passes the pipeline and approval | D | Multi-step automation and OEM apps are physical-device validation; plan several steps with the planner |
| L67 | Replying through a real third-party app (a messenger) is not tested; the reply path is verified against the debug test notification, whose reply action is a real `RemoteInput` | P | Physical-device validation pending (L10) |
| L68 | An approval lasts two minutes and the step that waits for it is allowed 150 s, so a person who decides after that finds the request expired or the step ended | D | Intended; the Approval Centre shows expired requests; the longer limits are a setting for Phase 9 |
| L69 | The Security Advisor is rule based (links, codes, secrets, money words, length). It does not use a model to explain a risk, though its descriptor allows it | D | A model explanation can be added without changing the policy path; the notes never decide anything |
| L70 | The Notification agent groups by Android's own category and app, not by a model's classification, and the summary is two or three sentences from the model. Categorisation by the model is not implemented | D | Add if the summaries prove too coarse |
| L71 | The Dashboard request is held in the screen's state: closing the app mid-request cancels it, and nothing resumes it. Persisted runs and recovery are Phase 8; background execution is Phase 9 | D | By phase plan |
| L72 | Notification and screen text is sent to the local model unredacted (it never leaves the device). The redaction code protects logs and the audit log, not the prompt | D | Decide in Phase 10 whether prompts need redaction |
| L73 | Emulator only: after a reinstall while the accessibility service is enabled, Android marks it "crashed" and will not bind it until the setting is deleted and set again. Gradle's `connectedDebugAndroidTest` and `installDebug` do this | T | Documented in TROUBLESHOOTING Phase 7; `grant-test-access.ps1` and the device tests reset it. Not an app defect |
| L74 | ~~The Workflow agent is a placeholder (off by default) until Phase 8.~~ **Resolved in Phase 8** (the agent runs saved workflows). Original note:  Per-agent concurrency is enforced by a limiter inside the agent; the engine's own limit of four parallel nodes still applies | D | Phase 8 |

## Phase 8 findings
| ID | Limitation | Type | Mitigation / plan |
|---|---|---|---|
| L75 | Only a workflow run started from the Workflow Manager can be resumed after the process dies. A request typed in the Dashboard command bar has no stored plan (L71): after a restart its running tasks are closed, or handed to the person if an action may have happened, and its waiting tasks are cancelled. The same holds for a workflow run through the Workflow agent inside a request (it is a delegation of that request, with no run row) | D | Intended for now; the person asks again. A persisted plan for every request is a possible later step |
| L76 | Recovery is stricter than TASK_RECOVERY section 3: a task whose journal shows any call to a tool that is not safe to repeat goes to NEEDS_REVIEW even if that call finished, because the task did not, and running it again would repeat the call (ADR-037). The person sees "needs your review" for a step that probably did happen | D | Intended; "Close it" ends it and nothing runs again. Per-tool "resume after this call" rules are a possible refinement |
| L77 | Recovery runs when the app process starts (`AgentApplication.onCreate`). **Phase 9 added** the recovery worker, the restart receiver (a setting, off by default) and the notification; both were run on the emulator including a real restart of the phone image. If nothing starts the app after a kill and the setting is off, nothing recovers until the app is opened | D | Phase 9. Process kill (SIGKILL) and force-stop were run on the emulator; OEM task killers and reboot are physical-device validation |
| L78 | An approval that was waiting when the process died is expired, not carried over (arguments may be stale). A resumed checkpoint asks again | D | Intended (APPROVAL_ENGINE) |
| L79 | Retention runs when the app starts and when the person taps "Remove expired items now". **Phase 9 added** the daily retention worker. **Phase 10 added** the structured log to the Execution history tier, so it ages out with it. The audit log and the tool journal are not deleted by retention (the audit log is append-only by design and the journal is what refuses duplicate calls), so they grow | D | Phase 9 schedules it; Phase 10 decides how to age the audit log |
| L80 | The workflow editor is a form: a step's settings are `name=value` lines, conditions are one test on one earlier step, and the only trigger is "run now" (no schedule, no event trigger). There is no graph view and no way to pick a retry count except in the stored definition (the form keeps the default of one try) | D | Enough for the exit gate; richer editing and triggers can be added without changing the model |
| L81 | Memory is recorded and inspectable but not yet used: no agent reads the conversation or the long-term memory, and there is no vector retrieval (ADR-039) | D | Add a reader where a concrete agent need appears |
| L82 | The built-in workflows are stored once, when they are missing. A later version of the app that changes a built-in will need an update step | D | Handle when a built-in first changes |
| L83 | A workflow is not checked against device features when it is saved or compiled: the Morning Assistant's notification step needs notification access, and without it that step fails when it runs and the run ends "some steps did not run". The Dashboard planner, by contrast, refuses a plan up front | D | Add required capabilities to the step model if it proves confusing |
| L84 | Node outputs are stored (encrypted) with their task so a resumed run can reuse them, including a notification summary; they live as long as the execution tier's retention (30 days by default) | D | Visible and deletable on the Shared Memory screen (Execution history) |
| L85 | Physical-device validation pending: how aggressive phone makers' task killers behave, how long recovery takes on a phone, and whether a run survives a real low-memory kill during a long model step | P | Physical-device validation pending |

| L86 | Nothing in the screens schedules a workflow: the scheduled-workflow worker and `BackgroundScheduling` are built and tested (and the Recovery Demo style run is shown on the emulator), but there is no screen for choosing when a workflow runs | D | Phase 10 |
| L87 | A plan started by a worker (a scheduled run, or the recovery after a restart) usually cannot have the foreground service: Android refuses the start from the background. It runs inside the worker's window (up to about 10 minutes per piece of work); a longer scheduled run is stopped and retried | D | By Android's rules (ADR-041) |
| L88 | Memory has no "all clear" event: low memory is read from the system when any event arrives (a battery change, battery saver, heat), so a trim warning can stay in force until the next one | D | Android gives no better signal |
| L89 | Heat is read only on Android 10 and later; on Android 8 and 9 the heat part of the budget never applies | D | No API |
| L90 | Not measured on a phone: real thermal throttling, how phone makers' battery rules end the service or the app, Doze and App Standby on hardware, battery drain (the emulator has no battery model). Recorded as emulator observations only | D | Physical-device validation pending |
| L91 | The listeners for battery, heat and memory are registered once for the life of the process, not only while work runs. They do nothing while nothing changes, but the process keeps them while it lives | D | Revisit if a measurement shows a cost |
| L92 | Stop cancels the plans but cannot stop a tool call that is already inside Android (a send in progress): that finishes, and the step is then recorded as cancelled | D | Same rule as a Phase 5 cancel |

## Phase 10 findings

| ID | Limitation | Type | Mitigation / next step |
|---|---|---|---|
| L93 | Model rows in the Logs carry an agent and a request but no task id (an inference request does not know its task), so the "Task contains" filter never matches them. Tool rows have a task id | D | Filter by agent, or by time, to find a task's model use |
| L94 | The Logs screen reads the newest 500 entries and cannot export or delete single rows; log rows age out with the Execution history tier (30 days by default) and are deleted with it | D | Raise the limit if a person needs more |
| L95 | Token counts in the Logs are the provider's estimate (about 3.5 characters per token); a provider that gives none leaves the field empty (same limit as L55) | D | Needs a tokenizer the runtime does not expose |
| L96 | The audit log is never pruned by retention (append-only by design, L28, L79), so it grows with every tool call. It holds digests and outcomes only, no arguments or results | D | **Owner decision**: keep forever, or age it with its own period |
| L97 | The Privacy Dashboard shows whether the Keystore key is hardware-backed; on every emulator it reads "software only". Hardware backing is unverified until a phone runs it (L34) | P | Physical-device checklist item |
| L98 | App memory on a fresh debug install is about 120 MB; the same build after ahead-of-time compilation is about 88 MB (Phase 0 baseline 68 MB with a 13 MB APK). The difference is the runtime handling a 92 MB debug APK (ADK, Koog and LiteRT-LM, L64) and a larger app image, not application data. Release builds are 68 MB | D | Measure a release build on a phone |
| L99 | The combined `scripts/acceptance.ps1` runs each phase's script in turn on one emulator, but the phases leave different app state (a wiped model, accessibility settings, a Settings screen in front), so a phase can fail in the combined run and pass alone. Every phase script passes alone on a prepared emulator | T | Run phases alone, or reset state between them (`grant-test-access.ps1`, `push-model.ps1`) |
| L100 | Some emulator launches exit when the guest reboots (`adb reboot`), so Phase 9's restart step starts the same AVD again when the emulator process is gone | T | Handled in `acceptance-phase9.ps1`; data is kept, the boot is a cold boot |

| L101 | Plaintext in the database by decision (ADR-007): ids, timestamps, statuses, tool and agent names, workflow names, memory tags and intents, agent prompt overrides, log messages. All free-text content is encrypted. Someone who can read the database file of an unlocked rooted phone sees this metadata | D | Whole-database encryption (SQLCipher) was considered and rejected; revisit only for a stronger threat model |

## Phase 11 findings (voice extension)

| ID | Limitation | Type | Mitigation / next step |
|---|---|---|---|
| L102 | sherpa-onnx has no official Maven Central artifact; it is vendored from the project's GitHub release (pinned v1.13.8), so upgrades are manual and checked by hash | D | ADR-043; revisit v2.x once it has aged; the contracts are engine-neutral so a swap touches one module |
| L103 | The contracts in `domain.voice` were written before an engine was linked and may need small changes when Phase 13 verifies the real API | T | Any change is recorded as a deviation in Phase 13 |
| L104 | The emulator has no real microphone, so audio quality, noise, accents and Bluetooth can only be checked on a phone | T | WAV fixtures for correctness; physical-device checklist below |

## Phase 12 findings (voice extension)

| ID | Limitation | Type | Mitigation / next step |
|---|---|---|---|
| L105 | Voice bundles must be `.zip` (or a folder with `asset.properties` for the `adb push` route); tar.bz2 archives, which model projects publish, must be re-zipped first | D | Android has no built-in tar.bz2 reader; adding a library only for this was not worth the dependency |
| L106 | Integrity is checked on request (Verify) and, from Phase 13, at load; a bundle changed on a rooted phone between checks is not noticed until then. The hash proves the files are the ones imported, not that they are the publisher's: the person compares it with the published value | T | By design (same as models, L51) |
| L107 | Re-hashing a large bundle takes seconds on a slow phone, and Verify blocks the other buttons while it runs | T | Bundles are small (tens of MB) |
| L108 | Gradle's build cache can serve a stale KSP output after a partial build and break Hilt at run time | T | `./gradlew :presentation:kspDebugKotlin --rerun` (TROUBLESHOOTING) |

## Phase 13 findings (voice extension)

| ID | Limitation | Type | Mitigation / next step |
|---|---|---|---|
| L109 | The speech model is sensitive to how long the silence before speech is; with a long pause (several seconds) before the first word it may lose that word. The 0.5 s lead-in and beam search cover pauses up to about a second | T | ADR-046; a larger model or a voice activity detector that trims silence (Phase 16) would remove it |
| L110 | Accuracy is a small English model's: 4 to 6 % word error on clean read speech, worse with noise, accents, names and numbers; English only | T | A bigger or other-language bundle can be imported without code changes |
| L111 | The release and debug APKs grew by about 46 MB (the engine libraries) and the speech model is a further 78 MB on the phone | D | Per-ABI splits (a phone needs only arm64-v8a) are a later packaging choice |
| L112 | The emulator microphone gives silence, so the emulator proves the microphone is opened, listened to and released, and that silence ends cleanly; what the model hears is proved with recordings only | T | The physical-device checklist (real voices, noise, Bluetooth) |
| L113 | The microphone permission can be revoked while listening; Android then ends the app's process, so there is no in-app message for it, only a denied state on the next start | T | Platform behaviour |
| L116 | The voice needs the eSpeak NG phonemiser data (`espeak-ng-data`), and the engine library links its code; eSpeak NG is licensed GPL-3.0 (the voice data itself is public domain and the engine Apache-2.0). Every English voice of this engine has the same dependency | D | Fine for a personal build. Before the app is given to anyone else the owner must decide: accept the GPL terms, or replace the phonemiser (a different engine or voice family) |
| L117 | Android 15 refuses audio focus to an app that is not on screen; the speaker then stays silent for that answer without an error. Push to talk and every Phase 15 entry point keep the app on screen, so it works; an answer that finishes after the person has left the app may be silent | T | Phase 16 hardening may speak a short line when focus is refused |
| L118 | The engine makes a whole sentence before it can be told to stop, so after Stop the speaker is cut at once but the voice gate stays held until the sentence in progress is made (up to about a second on the emulator, longer on a slow phone); a new Speak waits that long | T | Short sentences (the player already splits long ones at 280 characters) |
| L119 | One voice: US English, female, "medium" quality, 22.05 kHz; numbers, abbreviations and names are read as the phonemiser guesses. Links, code and numbers of nine or more digits are not read at all, and an answer is cut after about 600 characters | D | Another voice bundle can be imported without code changes (a different speaker or language also needs the speech model to match) |
| L120 | Voice requests are recorded in conversation memory like typed ones, with no "spoken" tag (a tag needs a database change); the timing rows in the log say `voice.tts` but not which request they belong to | D | A memory-tag schema change in a later phase if the owner wants it |
| L121 | The emulator proves the speaker is opened, played, stopped and given back, and that focus changes cut speech, but cannot be listened to; how the voice sounds, its loudness, Bluetooth and speaker routing are on the physical-device checklist | T | Owner checklist |
| L122 | The speech model heard a synthetic voice's first word wrongly ("What is my battery status" became "UCK IS MY BATTERY STATUS") yet the planner still understood it; spoken requests that start with a short word are the most likely to be misheard, which is why they wait in the text box by default | T | L109; keep confirm-before-run as the default |
| L123 | Hands-free starts always bring the app on screen (the tile, the headset button and the assistant gesture open the Dashboard listening); nothing listens from the background and there is no standing notification button | D | By design (ADR-048); the wake word of Phase 16 is the only optional exception |
| L124 | On a locked phone with a screen lock the tile asks for the unlock before it opens the app; this path cannot be exercised on an emulator without a PIN and is on the owner checklist | T | Owner checklist |
| L125 | Which headset buttons and assistant gestures reach `VOICE_COMMAND` and `ASSIST` depends on the phone maker and the default assistant app; Bluetooth headset microphone routing is not selected by the app | T | Owner checklist |
| L126 | If Android refuses the microphone service (an unusual background state) the session still runs while the app is visible and ends by the no-speech limit if the app leaves; the refusal is counted and logged, with no message on screen | T | Phase 16 hardening may show it |
| L127 | On Android 13 and later the "Listening" notification is hidden until the notification permission is granted (the service and the system's microphone indicator still work); the Permissions screen offers the notification permission | T | Grant it under Permissions |
| L128 | The wake word is only as available as its microphone service: after a restart of the phone, or if Android refuses the start from the background, it stays off until the app is opened (then it starts again by itself, because the setting is still on); it keeps a persistent notification and costs battery that the emulator cannot measure | D | By design (ADR-049); the owner checks battery on a phone |
| L129 | The wake word was measured with a synthetic voice only: 9 of 9 tellings of "Hey computer" heard, no false accept in 12 other sentences and 60 s of silence, 20 of 20 phrases in 18 minutes of audio. A real voice in a noisy room, other accents, a TV in the background and a phone in a pocket will differ; the phrase is fixed by the model bundle ("Hey computer") and another phrase needs its tokens made with the model's `bpe.model` | T | Owner checklist: say it, say near misses, leave it on for a day |
| L130 | A wake word bundle the engine cannot run (the `-mobile` int8 archive) aborts the process on the first audio; a native abort cannot be caught. The app verifies a bundle's hash but cannot know the engine will accept it | T | Only import the bundle in VOICE_MODELS.md section 2c; try any other on a device first |
| L131 | A hit with the app away only posts "Heard you - tap to speak"; the wake word never listens for the request or answers from the background (Android 14 and 15, ADR-048). With the app on screen it opens the Dashboard listening | D | By design |
| L132 | The wake word pauses for battery saver, low battery, heat, low memory, the hours chosen and while push to talk has the microphone; the pause is shown on the Settings card and in the notification, not announced | D | By design |
| L133 | The soak run is minutes of audio on an emulator (faster than real time), not hours of battery drain, heat or a phone maker's background rules | T | Owner checklist |
| L134 | The release (R8) build was run on the emulator with the real speech and wake word models (the engine's JNI names survive R8); the text-to-speech voice was not exercised in the release build | T | Owner checklist: hear an answer on a release build |
| L135 | The wake word acceptance script cannot reach the notification's Turn off action on API 37 (its notification shade is laid out differently); there it turns the wake word off with the Settings switch (`-SwitchInsteadOfNotification`, check D1 reported as SKIP). The action itself is covered on API 35 and API 26 | T | Owner checklist: tap Turn off on a phone |
| L136 | On a long emulator session the UI-driven acceptance scripts degrade (the keyboard's Back stops hiding it, the silent microphone hears noise); restarting the emulator restores them. Single checks on the notification shade (Stop, Turn off) are timing sensitive and have failed once in a full run and passed on the rerun | T | Restart the emulator between full acceptance runs |
| L137 | On API 26 one measurement of the wake word in a combined run heard 6 of 9 synthetic tellings (the same test passed alone); the synthetic voice and a slow emulator make single runs vary (L129) | T | Owner checklist with a real voice |
| L138 | With Server mode (ADR-050) the app holds `INTERNET`, so ML Kit's telemetry transport (the reason ADR-029 removed the permission) is no longer blocked by the operating system. The app has no code that enables it and Gemini Nano is not used in Server mode, but the structural guarantee is gone | D | Decision recorded in ADR-050; owner may ask for a build without Server mode or a library-level block |
| L139 | The optional server access token is stored in the settings DataStore without field encryption (the other secrets use `FieldCipher`); it is app-private, excluded from backups, and shown masked | D | Move it behind `FieldCipher` if a token is used outside a home network |
| L140 | Plain `http://` is permitted (self-hosted servers are usually plain HTTP and an IP range cannot be listed in the network security config). Settings warns for public addresses, but a person can still save one | D | Use `https://` (reverse proxy) for anything beyond a private network |
| L141 | Server mode replies are not streamed and tool calls are read from text, like the phone. Speech is sent as one recording per utterance, ended by loudness (not by the server), so a noisy room can end an utterance late or early; Kokoro and Whisper models must be downloaded into the Speaches container once | T | Owner tries it in a real room; tune `EnergyEndpointer` constants if needed |
| L142 | The wake word still runs on the phone in Server mode and needs its imported model; a heard phrase then uses the server for the request | D | By design |
| L143 | The Docker stack in `D:\dockers_containers\ollama-docker` publishes Ollama and Speaches on all interfaces without authentication | D | README explains binding to 127.0.0.1 or an authenticating proxy |
| L145 | An edit typed into the My server card and not saved is lost on rotation (the draft is kept out of saved state because it holds the access token) | D | Save with Save and test connection |
| L146 | A new APK installs over the old one as an update (same package, same debug signing key, versionCode = minutes since 1970) and keeps all settings and data, but Android refuses to install an older build over a newer one: the release is built after the debug, so install the release, or the most recently built file. Updating needs the same signing key; a phone that has an APK signed with another key needs one last uninstall. Saved server addresses (last 10) can only be replaced, not deleted one by one | T | Per-address delete and one shared versionCode for both variants if wanted |
| L144 | Phase 17 was verified on the API 35 emulator only, with no new instrumented run of the other modules, API 26 or API 37; the full Konsist, unit, detekt, lint and both builds were run | T | Run the earlier acceptance scripts and instrumented suites before approving |
| L149 | Run can change volume (any stream), brightness and open the camera, but not silent or Do Not Disturb (needs notification-policy access) and not the Wi-Fi, Bluetooth or mobile-data switches (Android 10 and later do not let an app flip them); those requests can only open the Settings panel | D | Add the Do Not Disturb permission flow if the owner wants silent mode |
| L150 | Brightness needs the special "Modify system settings" permission, allowed once on a system page that the app opens itself the first time; until then the request reports the missing permission. "Take a picture" opens the system camera in Photo mode and the person taps the shutter; the camera app saves the photo and the app does not learn that it was taken. Brightness is set in manual mode (auto-brightness is turned off) | D | Use `ACTION_IMAGE_CAPTURE` with a result to confirm a photo; restore auto-brightness on request || L115 | The release (R8) build was run on the emulator in Phase 16 (`scripts/release-smoke.ps1`, rooted emulator, models copied in as root); see L134 for what that did not cover | T | Owner checklist |
| L114 | A spoken request is put in the text box and the person runs it (unless they turn on running spoken requests at once, Phase 14); an answer is read aloud only for a request that was spoken | D | By design (ADR-047) |

## Physical-device validation checklist (consolidated in Phase 10)

Nothing below can be verified on an emulator. Tick each on a phone (sideload the debug APK; the emulator results are in TEST_RESULTS.md).

| Area | What to check | Limitations |
|---|---|---|
| Local model | Import Gemma 3 1B with the picker, answer a question with Wi-Fi and data off; note speed and heat; try GPU/NPU later | L8, L51, L54 |
| Gemini Nano | The probe on a supported phone; a text answer; tool calling only with Nano 4 | L1, L2, L3, L52, L62 |
| Flashlight | The torch really lights; the no-flash path on a phone without one | L4, L20 |
| Notifications | Reply to a real message in a messenger; Android 15 sensitive-notification app-op | L7, L14, L21, L67 |
| Accessibility | Enable the service by hand; an action in a real app; the service survives a force-stop and a restart | L16, L17 |
| Keystore | The Privacy Dashboard reads "hardware-backed" (or StrongBox) | L34, L97 |
| Background | Heat throttling, the phone maker's battery rules ending the service, Doze and App Standby, battery drain over a day | L5, L6, L90 |
| Recovery | Kill a run (swipe away, task killer) and restart the phone with the setting on; how long recovery takes | L77, L85 |
| Performance | Cold start, memory and database speed on the phone; a release build | L10, L43, L98 |
| Memory | A 4 GB phone with a 2.6 GB model: memory pressure and unload behaviour | L54, L60 |
| Voice (Phases 13 to 16) | Real microphone and speaker, noise, accents, Bluetooth headset, lock screen, phone makers' background-microphone rules, wake-word false triggers and battery drain; how long a pause before speech the model tolerates on the person's own voice | L104, L109, L112 |
| L147 | The over-the-air update (Phase 18) shows Android's install prompt (a normal app cannot install silently; Android 12 and later may skip it for later updates), needs "Install unknown apps" allowed once, and the build that first contains it must be installed by hand. The daily check can be delayed by battery saver or Doze. The signing key (`%USERPROFILE%\.android\debug.keystore`) must be backed up and never changed, or the update fails until one manual reinstall | D | By design (ADR-051); a real release key is a one-time manual reinstall |
| L148 | Phase 18 was verified on the API 35 emulator against a local http server on 10.0.2.2 only: the once-a-day background run and its notification, a real HTTPS (ngrok) address, and "Install unknown apps" granted from Android's own screen (the script uses appops) were not exercised; API 26 and API 37 were not run. The in-app update is proved by an update from release 1.0.2 to 1.0.3 and a refusal of a release signed with another key | T | Owner checklist on the physical phone; run `scripts/acceptance-phase18.ps1` on the other emulators |


- **L151** (Phase 20) A song is played through YouTube Music: the agent opens its search with the official play-from-search request and then presses the Play button with the Accessibility service (needs the service on). YouTube Music on the free tier plays a short ad first and stops playing when it leaves the screen, so a typed request cannot mute it from the background and show sound still playing. A different YouTube Music layout can break the Play tap (it matches the first control whose label has the word Play, skipping the mini player).
- **L152** (Phase 20) A message is sent by the agent tapping Send in the messaging app. The first time, the owner approves `sms.draft` and the Send tap (choose "Always allow this" to stop being asked, L154); voice cannot approve (ADR-044). Recipients are phone numbers or contact names (READ_CONTACTS); a name that matches several contacts, or none, fails with a message asking for the full name. WhatsApp and group chats are not supported.
- **L153** (Phase 20) The APK carries the voice models (about 110 MB), so installs and updates are larger. The bundled voice includes GPL-3.0 eSpeak NG data (see L116).
- **L154** (Phase 20, ADR-055) "Always allow this" stores a kind of action (tool plus, for a click, the control label) with no expiry and covers any contact or text. Destructive and financial kinds can never be stored. A spoken request for a stored kind runs with no card (voice still cannot approve). Remove a kind in the Approval Centre, "Always allowed" tab.
- **L155** (Phase 20) Several recipients work only through the fixed-rule planner (names split on commas, "and" and "&", then "saying", "that" or a colon). The messages go one after another because they share one Messages screen; a failed name does not stop the next (`runsAfter`). After a process kill mid-run, recovery has not been checked to keep that order.
- **L156** (Phase 20) The Send tap waits up to 8 s for another app to be in front, and the Approval Centre moves this app to the back when its last waiting request is decided, even if the owner opened it by hand.
- **L157** (Phase 20) The YouTube Music free tier plays an ad before the song and the agent does not skip it (taking over ads is out of scope). Voice send and play, the Accessibility-off message and the emulator runs for this phase are not done (TEST_RESULTS).
- **L158** (Phase 21, ADR-056) Android gives an app no call audio. The assistant uses the speakerphone: the other person hears the room, echo is possible, and the microphone behaviour during a call is unproven (Step 0 spike not run). On the emulator the script is played in full during a call (about 6 s of audio written, call mode, 2026-11-20) but nobody can hear it there; whether the far end hears it, and what the microphone picks up, is unproven until tried on the phone. During a call Telecom owns audio focus and refuses other apps, so the speaker plays without asking for focus (found on the emulator: with the request the script was silently skipped).
- **L159** (Phase 21) Model-worded replies on a call are not built: a script is read as written; `useModel` and the prompt are stored but unused. The notification has Answer and Decline only; "Assistant answers" is on the in-app call screen.
- **L160** (Phase 21) Listening on a call opens the microphone from the app process; on Android 14 and later this may be refused when the app is not on screen (ADR-048 rules). Speaker switching uses the deprecated `setAudioRoute` (still works). Transcripts have no automatic expiry, only manual delete; no call log, contacts list, voicemail, video, merge or blocking.
- **L161** (Phase 21) Not tested: API 26 and 37, a real SIM, Bluetooth, lock-screen ring, OEM role dialogs, `phone.call` approval end to end.
