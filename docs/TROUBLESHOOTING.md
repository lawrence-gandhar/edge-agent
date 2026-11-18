# Troubleshooting

This doc grows with each phase. Entries say **Symptom → Cause → Fix**.

## Environment
| Symptom | Cause | Fix |
|---|---|---|
| `emulator: ERROR: x86_64 emulation currently requires hardware acceleration` | WHPX disabled | Enable "Windows Hypervisor Platform" in Windows Features; `emulator -accel-check` |
| AVD boots but adb shows `offline` | adb server stale | `adb kill-server; adb start-server` |
| `SDK location not found` | Neither `ANDROID_HOME` nor `local.properties` is set | Set `ANDROID_HOME` (preferred). If you use `local.properties`, write `sdk.dir` with forward slashes |
| Gradle uses wrong JDK | `JAVA_HOME` differs from Gradle JDK | Set `org.gradle.java.home` in `gradle.properties` only if needed; verify with `./gradlew -version` |
| Emulator very slow with 8 GB AVD | Host memory pressure | Close other AVDs; use `-Headless`; reduce to 6 GB if no model testing |
| Wrapper or Gradle fails with `Connection timed out: getsockopt` while downloading a distribution/artifact, though `curl` works | Java tries IPv6 for the redirect target | Set `JAVA_OPTS=-Djava.net.preferIPv4Stack=true` (the scripts do this). A previous failed download leaves a `.part` file in `~/.gradle/wrapper/dists`, which is replaced on the next successful run |
| `Minimum supported Gradle version is 9.6.0` | AGP 9.5.x needs Gradle ≥ 9.6.0 | Wrapper is pinned to 9.6.0. Generate a wrapper from a scratch directory when the project's own build-logic can't be evaluated by the available Gradle |
| `The filename, directory name, or volume label syntax is incorrect` during `assembleDebug` | A hand-written `local.properties` with unescaped backslashes in `sdk.dir` | Delete it. `ANDROID_HOME` is used |
| `Dependency ... requires libraries and applications that depend on it to compile against version 37` | Compose 1.12 needs compileSdk 37 | compileSdk is 37 (targetSdk stays 35). Install `platforms;android-37.0` |
| detekt `Property '...threshold' is misspelled` | detekt 2.x renamed properties to `allowed*` | See `config/detekt/detekt.yml` |
| Instrumented test run leaves the app uninstalled | `connectedAndroidTest` uninstalls the app and the test APK afterwards | Re-run `scripts/install.ps1` before manual launch or benchmarks |
| `INSTALL_FAILED_ALREADY_EXISTS` when running `connectedDebugAndroidTest` | Stale install state on the AVD | `adb uninstall com.personal.edgeagent` (and `.test`) and rerun |
| `CommonExtension` has no `defaultConfig`/`lint` in a convention plugin | AGP 9 changed the shared DSL interface | Configure `ApplicationExtension` and `LibraryExtension` separately (see `build-logic`); shared constants live in `AndroidCommon.kt` |
| `hiltViewModel` unresolved | hilt-navigation-compose 1.3+ moved the package | Import `androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel` |
| `Cannot access class 'androidx.datastore.core.DataStore'` in `:app` | A module exposed a library type in its public API without an `api` dependency | Hide the type behind a domain interface (preferred) or declare the dependency as `api` |
| `ArchitectureTest` flags `AndroidCommon.kt` | Konsist scans build-logic | Rules exclude `/build-logic/`; keep build scripts out of app packages |
| Compose `performScrollTo` cannot find a node in a `LazyColumn` | The item is not composed until scrolled into view | Use `onNode(hasScrollAction()).performScrollToNode(hasText(...))` |
| uiautomator `selected` is false for a Compose radio | Compose sets `selected` on the clickable row, not the text node | `scripts/ui.ps1` `Test-UiSelected` checks the ancestor chain |

## Permissions and services
| Symptom | Cause | Fix |
|---|---|---|
| Accessibility toggle greyed out | Android 13+ restricted settings for sideloaded apps | App info → ⋮ → Allow restricted settings, then enable |
| Service enabled but tools report `ACCESSIBILITY not connected` | Service killed or not yet bound | Toggle off/on; check `adb shell dumpsys accessibility` |
| Notification listener receives nothing | Access not granted or listener disconnected | Re-grant; `requestRebind` is called on `onListenerDisconnected` |
| `volume.set` fails with PERMISSION_REQUIRED for RING | Do Not Disturb active | Grant notification-policy access or turn off DND |
| `app.open` "not found" for an installed app | Package visibility | App lacks a launcher activity, or `<queries>` is missing the intent |

## AI runtime (Phase 6+)
| Symptom | Cause | Fix |
|---|---|---|
| `ModelUnavailable: Gemini Nano not supported` | Emulator / unsupported device / AICore not ready | Expected on the emulator (KNOWN_LIMITATIONS L1); use LiteRT-LM |
| LiteRT-LM load fails with OOM | Model too large for AVD RAM | Use a smaller Gemma variant; check `ModelDescriptor.minRamMb` |
| Model import rejected | SHA-256 mismatch | Re-copy the file and check the hash on the PC |

## Build
| Symptom | Cause | Fix |
|---|---|---|
| detekt fails `CognitiveComplexMethod` | Function too complex | Split into named helpers (CODING_STANDARDS §3). Don't raise the threshold |
| `verify-manifest.ps1` fails on INTERNET | A library declares it | Add `tools:node="remove"` for that permission in the app manifest and document the library |
| Duplicate class / version conflicts with `litertlm` | ADK and Koog pull different versions | Check `./gradlew :app:dependencies`; align with a constraint; record it in ARCHITECTURE_DECISIONS |

## Native tools (Phase 2)

| Symptom | Cause | Fix |
|---|---|---|
| `screen.read`/click says "Accessibility service is not enabled" right after a crash or force-stop | Android disables an app's accessibility service when the app is force-stopped | Enable it again in Settings > Accessibility (emulator: `scripts/grant-test-access.ps1`) |
| Notification text is "Sensitive notification content hidden" and the title is the app name | Android 15+ hides reply-capable notifications from third-party listeners | `adb shell appops set com.personal.edgeagent RECEIVE_SENSITIVE_NOTIFICATIONS allow`, then turn notification access off and on. The tool marks such items `contentHidden` |
| Listener enabled in Settings but captures nothing | Trust is decided when the listener binds | Toggle notification access off and on |
| Accessibility switch greyed out on Android 13+ | Restricted settings for sideloaded apps | App info > menu > Allow restricted settings |
| `appops set ... RECEIVE_SENSITIVE_NOTIFICATIONS` errors on Android 14 or older | The app-op does not exist before Android 15 | Not needed there |
| `am broadcast -a ...POST_TEST_NOTIFICATION` does nothing | Implicit broadcasts cannot reach manifest receivers (Android 8+) or a stopped app | Use `-n com.personal.edgeagent/.debug.PostTestNotificationReceiver` with the app running |
| Test cannot start Settings after pressing HOME | Background activity starts are blocked on newer Android | Do not press HOME before starting an activity from the test |
| `cmd notification` prints "No shell command implementation" | Android 8 | Use the secure setting `enabled_notification_listeners` (scripts and `DeviceShell` do) |
| Compose tests fail with `NoSuchMethodException: InputManager.getInstance` | androidx.test/Espresso is not yet compatible with Android 17 (API 37) | Use the API 35 emulator for Compose tests |
| `FileSystemException ... being used by another process` | Windows temp jars held by lingering Gradle daemons | `./gradlew --stop` and rerun |
| Settings panel `BLUETOOTH` reports unavailable | The emulator image has no such page | Expected; works on devices that have it |

| Acceptance or manual test shows the old UI after a code change | `scripts/install.ps1` installs the last built APK; it does not rebuild | Run `./gradlew :app:assembleDebug` first, then install |
| The Approval Centre screenshot is solid black | `FLAG_SECURE` is working | Expected. Use `uiautomator dump` or `dumpsys window` to inspect it |
| A call stays "Needs your approval" and never runs | The approval was denied or expired (2 minutes for HIGH), or it was not approved | Open the Approval Centre, approve it, then press Run approved action. After a denial or expiry, run the test again |
| Run approved action says the approval is missing or already used | A grant is single use and bound to the exact arguments | Run the test again to get a new request |
| A call fails with `DUPLICATE_CALL` | The same idempotency key was used twice (agents and tests must use a new key per attempt) | Use a new key; Tool Testing does so per tap |
| `INVALID_ARGS` for a value that looks right | The validator is strict: a text argument must be text, whole numbers may be digits, choices must match the listed names, unknown fields are rejected | Read the message; it names the argument and the rule |
| Approval list shows "Unreadable (the encryption key changed)" | The Keystore key was lost or replaced (for example after restoring app data) | The request is already expired; make a new one |
| Heads-up notification does not appear | The notification permission is not granted | Grant it (Permissions screen); the request is still in the Approval Centre |
| `Cancel` or another button cannot be tapped on a small screen | Buttons placed in a row can be clipped (this happened and was fixed for the waiting card) | Stack buttons or use a flow layout; add a Compose test that clicks the last one |

## Phase 4
| Symptom | Cause and fix |
|---|---|
| State Lab shows "Expected 1000, stored 793" and a large "Gave up" count | Writers ran out of retries on one hot key. The value is still consistent (stored = reported successes). The lab uses a 1,000-attempt loop; the app default is 200 (L37) |
| Instrumented class fails with "Method ... should be void" | A `@Test` written as `= runBlocking { ... }` whose last expression is not Unit. Declare `: Unit` |
| `run-as ... sh -c` returns nothing through PowerShell | Quote the whole remote command in one string: `adb shell "run-as <pkg> sh -c '...'"` |
| UI script cannot find a dashboard row on API 26 though it is there | `Invoke-UiScrollDown` is a fast fling that can skip the row on a tall screen; scroll with `input swipe 540 1400 540 700 600` and re-check after each step |
| State Lab slow on a fresh emulator | Software-backed Keystore plus contention; the lab reports the time (about 11 s for 1,000 updates on API 35) |

## Phase 5
| Symptom | Cause and fix |
|---|---|
| A plan returns INVALID with a message | The validator found a cycle, an unknown agent or dependency, a duplicate node id, too many nodes, or an unavailable capability; no node ran. The message names the node |
| A node with a retry policy was not retried | It either failed non-retryably, or it attempted a tool not marked idempotent (never retried by design, ADR-024). Check `ToolEffects` / the tool's `idempotent` flag |
| A delegating node FAILED with "loop" or "deeper than" | Delegation loop or depth limit (3); the message is the child's real cause |
| Plan ended PARTIAL_SUCCESS with writers that gave up | Contention on one hot key exhausted the CAS bound (L37). Default is 200 with backoff |
| Architecture test passes although a forbidden import was just added | Should no longer happen (T8). If it does, run `./gradlew :app:cleanTestDebugUnitTest :app:testDebugUnitTest` and check that `konsistSources` is still declared in `app/build.gradle.kts` |
| `:app:transformDebug...ClassesWithAsm` fails with "Tried to overwrite the destination" | T6: a locked temp jar. `./gradlew --stop`, delete `%TEMP%\agp_cache_*.jar` and `app/build/intermediates/compile_and_runtime_r_class_jar`, rerun |
| API 26 install fails with `INSTALL_FAILED_ALREADY_EXISTS` during `connectedDebugAndroidTest` | Stale package state after an emulator restart: `adb uninstall com.personal.edgeagent` and `.test`, rerun |

## Phase 6
| Symptom | Cause and fix |
|---|---|
| `adb push` or `adb shell ... /data/local/tmp/...` from Git Bash fails with "C:/Program Files/Git/..." in the path | Git Bash rewrites paths that start with `/`. Use PowerShell for adb, or set `MSYS_NO_PATHCONV=1` |
| `push-model.ps1` stops with `NativeCommandError` after "1 file pushed" | adb writes push progress to stderr and strict mode treats it as an error; the script uses `Invoke-AdbQuiet` for this. Use it for any adb call that prints progress |
| "Import from the models folder" finds nothing | The file must be a `.litertlm` in the app's private `files/models` folder. `scripts/push-model.ps1` puts it there (debug builds only: it uses `run-as`). `pm clear` and a Gradle connected test run both delete it |
| Import seems stuck | A 2.6 GB file takes about 20 s to copy and hash on the emulator, longer on a slow disk. The screen shows "Importing ... (hashing as it copies)" |
| The model card's hash differs from the published one | The file is corrupt or a different variant; delete it and import again |
| Asking says "litert-lm: No LiteRT-LM model is loaded" | Load a model first. The message lists every provider's reason, for example "gemini-nano: AICore is not usable" on an emulator |
| Loading fails with "Could not load ..." | The file is not a valid `.litertlm` for this runtime, or the device is 32-bit only (L53). Check logcat for `LiteRtLmJniException` |
| Very slow answers | CPU backend (L54); the 2 GB emulator manages about 2.5 tokens/s. Use the 8 GB `Agent_API35` AVD |
| `verify-manifest.ps1` reports `INTERNET` after adding a library | A library declares it. Find the source in `app/build/outputs/logs/manifest-merger-debug-report.txt` and remove the permission with `tools:node="remove"` in the app manifest (ADR-029) |
| A release build crashes in native code or finds no `JniMessageCallback` | R8 renamed LiteRT-LM classes; keep rules are in `app/proguard-rules.pro` (L57) |
| `connectedDebugAndroidTest` finishes but the model tests were skipped | The run uninstalled the app and the model with it; see TESTING section 14 |

## Phase 7
- **"Node ... needs NOTIFICATION_ACCESS, which is not available"** right after switching it on: the system applies the setting a moment later. The Dashboard re-reads capabilities before every request, so asking again works.
- **"... is switched off in Agent Management"**: switch the agent on (the Workflow agent is off until Phase 8).
- **"No local model is loaded"** for a request that needs one: import a model in Model Management. A model that unloaded itself after idle time is loaded again automatically when a step needs it.
- **A reply "ran out of time" or stays waiting**: it is waiting in the Approval Centre (open it from the command bar). An approval lasts two minutes.
- **The model planner answers "not valid JSON"**: small models slip on brackets. Common requests do not need the planner (fixed rules); rephrase, or use a bigger model. The refusal shows the start of what the model said.
- **Build: "3 files found with path META-INF/INDEX.LIST"**: a new library added a file the packaging rules do not exclude; add it to `packaging { resources { excludes } }` in `app/build.gradle.kts`.
- **Hilt: "List<? extends X> cannot be provided"**: Dagger cannot bind a Kotlin `List` parameter; wrap the list in a class (see `RuntimeAdapters`).
- **Emulator: the accessibility service never connects after a reinstall.** Android marks a service whose app was replaced while it was enabled as "crashed" and will not bind it (`dumpsys accessibility` shows it under "Crashed services"). Delete the setting and enable it again: `adb shell settings delete secure enabled_accessibility_services` then `scripts/grant-test-access.ps1`. Not an app defect (L73).
- **A device test sees a model although none was imported (or the reverse):** a Gradle `connectedDebugAndroidTest` run starts from whatever the previous run left on the emulator and uninstalls the app at the end, which deletes the model. Real-model tests use `adb shell am instrument` after `push-model.ps1`.
- **"Permission denied" instead of "Operation not permitted" from the socket test:** the errno differs by Android version (EPERM on newer, EACCES on Android 8). Both mean the OS refused the connection because the app has no network permission.
- **`:app:connectedDebugAndroidTest` reports success with 0 tests on one device:** seen once on the API 26 emulator right after another module's tests; running the instrumentation directly (`adb shell am instrument -w com.personal.edgeagent.test/androidx.test.runner.AndroidJUnitRunner`) after `installDebug installDebugAndroidTest` runs all tests. Check the test count, not only "BUILD SUCCESSFUL".
- **Build: "Tried to overwrite the destination, but failed to delete it" (`agp_cache_*.jar`):** the known Windows lock (T6). `gradlew --stop`, end any leftover `java` process, delete `%TEMP%\agp_cache_*.jar`, run again.

## Phase 8
- **A run says "Needs your review".** The app stopped while a step that cannot safely be repeated was running or had just finished. Look at the step's result in the other app, then tap "Close it". Nothing runs it again on its own. Use "Run" to start the workflow again.
- **A workflow will not save.** The message names the problem: an unknown agent, a step that waits for a step that does not exist, a condition on a step it does not wait for, a cycle, a name that is empty.
- **The Morning Assistant ends "some steps did not run".** The notification step needs notification access (Permissions); the device step does not.
- **Shared Memory shows a size that does not shrink after a delete.** Sizes are the stored content, not the file. "Delete everything" also compacts the database file.
- **The kill test fails on `verify` with "no run id".** `start` did not reach the mid-run state; run it again. On a slow emulator the first run may need more than 20 s to reach it.
- **`run-as ... kill -9` does nothing.** It works only for the debug build. `adb shell am force-stop com.personal.edgeagent` also ends the process (and is what the script falls back to).
- **`transformDebugAndroidTestClassesWithAsm` fails with "failed to delete" an `agp_cache` jar** after killing Java: same lock as before (`gradlew --stop`, end leftover `java.exe`, delete `%TEMP%\agp_cache_*.jar`).

## Phase 9
- **The Dashboard says scheduled work waits.** Battery is under 15 percent and the phone is not plugged in, or battery saver is on. Nothing a person asks for is slowed. The card says which.
- **The Dashboard says "no new model work".** The phone reported severe heat (or low memory): the model is given back and will not be loaded until it cools. Emulator: `adb shell cmd thermalservice reset` and `adb shell dumpsys battery reset` put things back.
- **No notification while a workflow runs.** Android 13 and later shows it only with the notification permission (`adb shell pm grant com.personal.edgeagent android.permission.POST_NOTIFICATIONS`). The service still runs without it.
- **The Stop button is missing in the shade.** The notification is collapsed; expand it with its arrow.
- **A scheduled workflow did not run.** An app that was force-stopped (Settings, or `am force-stop`, or the end of an instrumented test) does not run jobs until it is opened once. Killing the process (`run-as ... kill -9`) leaves the job in the system.
- **"startForegroundService() not allowed" in logcat tagged `AgentForeground`.** The app was not visible when work began (a scheduled run). The work runs anyway, inside the worker's window.
- **`adb shell am broadcast -a android.intent.action.BOOT_COMPLETED` is refused.** It is protected; restart the emulator instead (`adb reboot`).
- **`dumpsys battery set level` leaves "charging" wrong.** Use `dumpsys battery unplug` as well, and `dumpsys battery reset` afterwards.

## Phase 10
- **The Logs screen is empty.** Entries appear as tools run and models answer (try Tool Testing, then open Logs). Filters narrow what you see; "Clear filters" resets them. Rows older than the Execution history period (30 days by default) are removed by retention.
- **Model rows show no tokens.** The provider gave no estimate; the field stays empty (L95). They also have no task id (L93).
- **The Privacy Dashboard says "software only" for the key.** Normal on an emulator; a phone should say hardware-backed (L97).
- **`acceptance.ps1` fails a phase that passes alone.** Phases leave different app state (L99). Run the failing phase by itself; Phases 6 and 7 need `push-model.ps1` first.
- **The emulator disappears at Phase 9's restart step.** Some launches exit when the guest reboots (L100); the script starts the same AVD again. If adb shows no device afterwards, `adb kill-server`, kill `qemu-system-x86_64.exe` and start the AVD with `-no-snapshot`.
- **`adb` shows an emulator as `offline` for a while after a cold start.** Wait for `getprop sys.boot_completed` to read 1.
- **Coverage:** `./gradlew koverHtmlReport` writes `build/reports/kover/html`; `./gradlew koverVerify` fails under 80 percent of lines.

## Phase 12
- **The app crashes on the Dashboard with "Cannot create an instance of class ...CommandViewModel" (`NoSuchMethodException`).** Hilt has no entry for the view model: Gradle's build cache served a stale KSP output with Hilt code for only some view models (L108). Run `./gradlew :presentation:kspDebugKotlin --rerun`, then build again. Check with `find presentation/build -name "*_HiltModules.java"`: there should be one per `@HiltViewModel`.
- **An acceptance script types garbage into the command bar on API 26.** The keyboard opens at launch and covers the lower screen, so a scroll swipe types into it. Close it first (`acceptance-phase12.ps1` does this when `dumpsys input_method` says `mInputShown=true`).
- **`pm grant ... POST_NOTIFICATIONS` fails on API 26.** The permission does not exist before Android 13; only grant it on newer images.
- **A voice bundle pushed with `push-voice-model.ps1` is not imported.** The folder needs an `asset.properties` file with `kind=STT|TTS|VAD|KWS` (the script writes it) and must not end in `.partial`.
- **Imported zip says "is already imported".** Delete the bundle of that name first (a name can be imported once).

## Phase 13
- **Speak says "No speech model is ready".** Import one under Voice Models (a zip, or `scripts/push-voice-model.ps1` with `-ModelType zipformer` for the shipped model).
- **Listening ends with "I did not hear anything" on an emulator.** Its microphone is silent; speech accuracy is tested with recordings (`SpeechDeviceTest`).
- **The first words of a sentence are missing.** The model needs about half a second of silence before speech (ADR-046, L109); the app adds it. Check the bundle's `asset.properties` has `modelType=zipformer`.
- **`SpeechDeviceTest` is skipped.** The model is not on the device: run `scripts/push-voice-model.ps1`, then run the test with `adb shell am instrument -w -e class com.personal.edgeagent.tools.SpeechDeviceTest com.personal.edgeagent.test/androidx.test.runner.AndroidJUnitRunner` (a Gradle `connected` run uninstalls the app and removes the pushed model).
- **An acceptance script taps the permission dialog's title.** The title contains "Allow"; tap the button by its whole text (`ALLOW` on Android 8 and 9, `While using the app` later).

## Phase 14
- **Nothing is read aloud.** Check Settings > Voice (Read answers aloud), that a voice is imported (Voice Models) and that the app is on screen: Android 15 refuses audio focus to an app that is not visible (L117), and the answer stays silent.
- **"No voice is ready to read answers".** Import a voice (a zip with the model, `tokens.txt` and the `espeak-ng-data` folder, or `scripts/push-voice-model.ps1 -Kind TTS` on an emulator).
- **The app crashes the first time it speaks, with `NoSuchMethodError ... invoke([F)Ljava/lang/Integer`.** The engine's audio callback was turned into a lambda. It must stay the real class `TtsCallback`, kept by `proguard-rules.pro`.
- **A Konsist rule seems not to see a planted file.** The file was written with a byte-order mark (PowerShell `Set-Content -Encoding utf8`), which makes Konsist skip it. Write planted files with the Write tool.
- **`AudioSinkDeviceTest` fails with "focus DENIED" in `dumpsys audio`.** The app was not on screen; the test launches `MainActivity` first for that reason.
- **Run the real voice tests:** `gradlew :app:installDebug :app:installDebugAndroidTest`, push both bundles with `scripts/push-voice-model.ps1` (the voice folder must be named `tts-en-ljspeech`, the speech folder `stt-en-zipformer-20M`), then `adb shell am instrument -w -e class com.personal.edgeagent.tools.VoiceDeviceTest com.personal.edgeagent.test/androidx.test.runner.AndroidJUnitRunner`.

## Phase 15
- **The tile does nothing / is not in the Quick Settings list.** Edit the Quick Settings panel and add "Ask by voice". On Android 13+ an emulator can add and tap it: `adb shell cmd statusbar add-tile com.personal.edgeagent/com.personal.edgeagent.voice.VoiceTileService`, then `click-tile` with the same name.
- **Listening ends when I leave the app.** The microphone service should keep it open (a "Listening" notification shows). If it does not, Android refused the service (see logcat `AgentForeground`); the no-speech limit ends the session.
- **An acceptance check says the notification is still there.** `dumpsys notification` keeps listing the channel `ea_voice` after the notification is gone; look for the `NotificationRecord` with `id=4003`.
- **`dumpsys activity services` shows no `VoiceForegroundService` right after Home.** The session may already have ended: with a silent emulator microphone the no-speech limit is 8 seconds. Check the service before doing slow UI steps.
- **`am startservice` cannot start the Stop action from the shell.** The service is not exported. Send the intent from the app's own process (the device test does) or tap Stop in the notification.

## Phase 16
- **The wake word model aborts the app on the first audio** (`Ort::Exception ... Reshape`). The `-mobile` archive's int8 parts do this; use the full archive's `encoder`, `decoder` and `joiner` (VOICE_MODELS.md section 2c).
- **The phrase is never heard.** Check `keywords.txt`: the tokens must come from the model's `bpe.model` with sentencepiece (a hand split is not the same), and the phrase must be words the model knows. `-e wakePhrase "hey computer"` makes `WakeWordDeviceTest` measure a phrase.
- **The wake word is on but does nothing after a restart.** By design: Android 14 forbids starting a microphone service from the background, so open the app once (it starts again by itself while it is on screen).
- **Is the microphone really closed?** `adb shell dumpsys audio` lists recording events per recorder (`rec start`, `rec release`) with the package; the acceptance script reads that log.
- **`:app:transformDebugClassesWithAsm` fails with "failed to delete" on Windows.** A transient file lock; run `./gradlew --stop` and again.
- **`connectedDebugAndroidTest` uninstalls the app at the end**; install it again before running an acceptance script.
- **`adb root` breaks `push-voice-model.ps1`** (`run-as` cannot read root-owned staging files); run `adb unroot` first.
