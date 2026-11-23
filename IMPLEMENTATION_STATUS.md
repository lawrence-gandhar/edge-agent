# Implementation Status

Status values: `NOT_STARTED` → `IN_PROGRESS` → `IMPLEMENTATION_COMPLETE` → `AUTOMATED_TESTS_PASSED` → `EMULATOR_TESTS_PASSED` → `AWAITING_APPROVAL` → `APPROVED`.
Only the project owner may set `APPROVED`.

| Phase | Title | Plan | Status | Last updated |
|---|---|---|---|---|
| 0 | Architecture and project analysis | [PHASE_00](docs/phases/PHASE_00_ARCHITECTURE.md) | **APPROVED** (by owner, 2026-11-13) | 2026-11-13 |
| 1 | Android foundation | [PHASE_01](docs/phases/PHASE_01_FOUNDATION.md) | **APPROVED** (by owner, 2026-11-13) | 2026-11-13 |
| 2 | Native Android toolkit | [PHASE_02](docs/phases/PHASE_02_NATIVE_TOOLKIT.md) | **APPROVED** (by owner, 2026-11-13) | 2026-11-13 |
| 3 | Tool registry and security | [PHASE_03](docs/phases/PHASE_03_TOOL_REGISTRY_SECURITY.md) | **APPROVED** (by owner, 2026-11-13) | 2026-11-13 |
| 4 | Local data and shared state | [PHASE_04](docs/phases/PHASE_04_DATA_SHARED_STATE.md) | **APPROVED** (by owner, 2026-11-13) | 2026-11-13 |
| 5 | Agent execution engine (mock agents) | [PHASE_05](docs/phases/PHASE_05_EXECUTION_ENGINE.md) | **APPROVED** (by owner, 2026-11-14) | 2026-11-14 |
| 6 | Local AI inference | [PHASE_06](docs/phases/PHASE_06_LOCAL_INFERENCE.md) | **APPROVED** (by owner, 2026-11-14) | 2026-11-14 |
| 7 | Multi-agent AI integration | [PHASE_07](docs/phases/PHASE_07_MULTI_AGENT_AI.md) | **APPROVED** (by owner, 2026-11-14) | 2026-11-14 |
| 8 | Workflow, memory and recovery | [PHASE_08](docs/phases/PHASE_08_WORKFLOW_MEMORY_RECOVERY.md) | **APPROVED** (by owner, 2026-11-14) | 2026-11-14 |
| 9 | Background and resource management | [PHASE_09](docs/phases/PHASE_09_BACKGROUND_RESOURCES.md) | **APPROVED** (by owner, 2026-11-15) | 2026-11-15 |
| 10 | Complete application and hardening | [PHASE_10](docs/phases/PHASE_10_HARDENING.md) | **APPROVED** (by owner, 2026-11-15) | 2026-11-15 |
| 11 | Voice foundation and decisions | [PHASE_11](docs/phases/PHASE_11_VOICE_FOUNDATION.md) | **APPROVED** (by owner, 2026-11-15, reply "start") | 2026-11-15 |
| 12 | Voice model assets | [PHASE_12](docs/phases/PHASE_12_VOICE_MODEL_ASSETS.md) | **APPROVED** (by owner, 2026-11-15, reply "start") | 2026-11-15 |
| 13 | Speech to text, push-to-talk | [PHASE_13](docs/phases/PHASE_13_SPEECH_TO_TEXT.md) | **APPROVED** (by owner, 2026-11-15, reply "approved start next") | 2026-11-15 |
| 14 | Voice to agents and spoken replies | [PHASE_14](docs/phases/PHASE_14_VOICE_TO_AGENTS_AND_TTS.md) | **APPROVED** (by owner, 2026-11-15, reply "do the recommended and start") | 2026-11-15 |
| 15 | Hands-free surfaces and lifecycle | [PHASE_15](docs/phases/PHASE_15_HANDS_FREE_SURFACES.md) | **APPROVED** | 2026-11-15 |
| 16 | Optional wake word and hardening | [PHASE_16](docs/phases/PHASE_16_WAKE_WORD_AND_HARDENING.md) | **APPROVED** (owner, 2026-11-17) | 2026-11-15 |
| 17 | Optional Server mode (Ollama and speech server) | [PHASE_17](docs/phases/PHASE_17_REMOTE_INFERENCE.md) | **APPROVED** (by owner, 2026-11-18, reply "start") | 2026-11-17 |
| 18 | Versioned releases and over-the-air update (notification, one tap, settings kept) | [PHASE_18](docs/phases/PHASE_18_OTA_UPDATE.md) | **APPROVED** (by owner, 2026-11-18, reply "yes approve the previous phases and start the new one") | 2026-11-18 |
| 19 | Run does the setting for you: camera and brightness (volume fixed) | [PHASE_19](docs/phases/PHASE_19_DEVICE_ACTIONS.md) | **APPROVED** (by owner, 2026-11-18, reply "approved") | 2026-11-18 |
| 20 | Play a song on YouTube, write and send a message (typed or spoken) | [PHASE_20](docs/phases/PHASE_20_MEDIA_AND_MESSAGES.md) | **AUTOMATED_TESTS_PASSED** (920 unit tests; phone typed runs pass; emulator runs and voice not done, see TEST_RESULTS) | 2026-11-19 |
| 21 | Default phone app and call-answering assistant (dial pad, in-call UI, call/answer by script, transcripts) | [PHASE_21](docs/phases/PHASE_21_DIALER_ASSISTANT.md) | **AUTOMATED_TESTS_PASSED** (969 unit tests, API 35 phone-app flow incl. Answer; spike, on-call assistant and phone not done, see TEST_RESULTS) | 2026-11-20 |
| 21A | Feasibility: two-way SIM call audio on the owner's phone (investigation only) | [PHASE_21A](docs/phases/PHASE_21A_AUDIO_FEASIBILITY.md) | **IN_PROGRESS** (idle probe done: privileged sources refused; in-call probe and Bluetooth test need the owner) | 2026-11-20 |

## Phase 19 - detail (added by the owner 2026-11-18)

Status: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, verified on the owner's physical phone (the emulator was not used), **APPROVED by the owner on 2026-11-18** (reply "approved").

Built: "take a picture" opens the system camera in Photo mode (`camera.open`); "set the brightness to N%" (`brightness.set`, needs the one-time "Modify system settings" grant, which the app opens itself); "set the volume to N%" fixed (stream name). Rule phrasings and model-planner descriptions updated, ADR-052. Not covered: silent and Do Not Disturb, Wi-Fi and Bluetooth switches, learning that a photo was taken (L149, L150).

## Phase 18 - detail (added by the owner 2026-11-18)

Status: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED (API 35 only), **APPROVED by the owner on 2026-11-18** (reply "yes approve the previous phases and start the new one"). Phase 17 was approved by the owner on 2026-11-18 (reply "start").

Built: versioned releases (`version.properties`, `scripts/publish-update.ps1`), module `:update`, Settings card "App updates (optional)", the "Version X is available. Update now / Not now / Skip this version" dialog, the once-a-day check with a notification (off until the person agrees), installation through `PackageInstaller` with size, checksum, package and signing-key checks, Konsist rules, ADR-051. Not proved on the emulator: the background daily run and its notification, a real HTTPS (ngrok) address (L148).

## Phase 17 - detail (added by the owner 2026-11-17)

Status: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED (API 35 only), **AWAITING_APPROVAL**. Only the owner can set APPROVED. After approving, run `/compact`.

| Area | State |
|---|---|
| `:remote:ollama`: `OllamaLlmProvider`, `RemoteSpeechToText`, `RemoteSpeechSynthesizer`, `RemoteHttp`, `RemoteHealthCheck`, WAV and endpointing helpers | Done |
| Domain `InferenceMode`, `RemoteInferenceSettings`, `InferenceModeController`; settings in DataStore | Done |
| One exclusive mode for the language model, listening and speaking; no fallback; consent naming the host; consent withdrawn when an address changes | Done (ADR-050) |
| Dashboard chip (always shows where the models run, with health) and a one-tap Local or My server sheet; Settings card with Save and test connection; Privacy Dashboard shows mode and host | Done |
| Manifest `INTERNET` and network security config; `verify-manifest.ps1` and five acceptance scripts no longer assert "no INTERNET" | Done (owner decision, L138) |
| Docker: `speaches` service added to `D:\dockers_containers\ollama-docker`, models pulled, endpoints smoke-tested | Done |
| Real phone on a LAN, microphone request to the server, HTTPS, token encryption | **Not done** (L139 to L141) |

Verification and defects: see TEST_RESULTS.md (Phase 17). Deviations: no `acceptance-phase17.ps1` (a device test and screenshots cover the exit gate), the server token is not field-encrypted.

## Phase 16 - detail (voice extension, last phase)

Status: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, AWAITING_APPROVAL, then **APPROVED by the owner on 2026-11-17** (reply "approved"). Phase 15 was approved on 2026-11-16 (reply "start"). This is the last voice phase; there is no Phase 17. Open items for the owner: L116 (eSpeak NG GPL-3.0) and the physical-phone checklist (plan section 11).

| Area | State |
|---|---|
| Wake word, optional, off by default: consent screen, persistent microphone notification with Turn off, active hours, pauses for battery saver, low battery, heat, low memory and while push to talk has the microphone; one microphone at a time | Done (ADR-049) |
| Off means off: the microphone belongs to a runner only its own service creates (Konsist rule with planted violation) and a device check reads the audio service's recording log | Done, tested on API 35, 26 and 37 |
| Model: `sherpa-onnx-kws-zipformer-gigaspeech-3.3M` full-precision bundle, phrase "Hey computer" (VOICE_MODELS.md 2c); the `-mobile` archive aborts the engine and is not used | Done, measured |
| Hardening: false accept and reject, 18-minute soak, leak check, concurrency stress, Kover, Privacy Dashboard line, release (R8) run on the emulator, APK size, API 37 smoke, `acceptance.ps1` for phases 1 to 16, owner checklist (plan section 11) | Done |
| Battery, heat, real voice and noise, phone makers' rules, spoken answer on a release build | **Physical-device validation pending** (L129, L133, L134) |
| Open owner decision | **L116**: eSpeak NG (GPL-3.0) is linked in the engine library and needed by every English voice; decide before anyone else gets the app |

### Verification summary
See TEST_RESULTS.md (Phase 16). Highlights: 820 unit tests pass; detekt, lint, Kover, both builds and the manifest check clean (no INTERNET); API 35 and 26 instrumented suites pass (one Room test failed once on API 26 and passed on rerun); "hey computer" heard 9/9 with no false accept in 12 other sentences and 60 s of silence; soak 20/20 over 18 minutes of audio with no memory growth; `acceptance-phase16.ps1` 30/30 (API 35), 28/28 (API 26), 28/28 (API 37, Settings switch for the notification action); the release build ran with the real speech and wake word models.

### Deviations and limits
The default phrase is "Hey computer", not a name of our own (it was measured best on the shipped model); a hit with the app away posts a notification instead of listening (ADR-048); the wake word does not come back after a restart of the phone until the app is opened (L128). L128 to L137 are new.

## Phase 15 - detail (voice extension)

Status: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, **APPROVED** by the owner on 2026-11-16 (reply "start", after running `/compact`). Phase 14 was approved on 2026-11-15 (reply "do the recommended and start").

| Area | State |
|---|---|
| Android 14 and 15 rules re-checked against developer.android.com (a microphone service must be created while the app is visible; audio focus needs the app on screen; no Android 15 timeout for the type) | Done, recorded in ADR-048 and the plan |
| Entry points: Quick Settings tile "Ask by voice", headset button (`VOICE_COMMAND`), assistant gesture (`ASSIST`); each opens the visible app on the Dashboard listening; locked phone with a screen lock: unlock first | Done |
| `VoiceLaunch` (a request waits once for the Dashboard), `VoiceState.isCapturing`, Dashboard handling (asks for the microphone first, never cancels a session already listening, ignored while a request runs) | Done |
| `VoiceForegroundService` (type `microphone`, "Listening" notification with Stop, ends with the session, `onTimeout`), started only by `ForegroundCoordinator`; Konsist rule names the two services | Done |
| Lifecycle: process death leaves nothing behind; recording permission revoked kills the process (L113); no-speech and cancel end service and notification | Done, tested |
| Standing notification button, wake word, Bluetooth routing | Not in this phase (L123, L125, Phase 16) |
| Lock screen with a PIN, real headset buttons, phone makers' rules | **Physical-device validation pending** (L124, L125) |

### Verification summary
| Check | Result |
|---|---|
| `detekt`, `lintDebug`, `koverVerify`, `assembleDebug`, `assembleRelease`, manifest check | all clean; only `FOREGROUND_SERVICE_MICROPHONE` added; no `INTERNET`; debug 140 MB, release 114 MB |
| Unit tests (`gradlew test` and `testDebugUnitTest`) | 804 pass, 0 fail (10 new: `VoiceLaunchTest` 4, `CommandLaunchTest` 5, one Konsist rule) |
| Instrumented, API 26 | database 56/56, presentation 92/92, app 147 run, 0 failed (36 skipped without models) |
| Instrumented, API 35 | database 56/56, presentation 92/92, app 147 run (the one failure was the new service test, whose type check was wrong; it then passed 3/3 on its own) |
| Real device tests with the real graph, speech model and voice (`VoiceServiceDeviceTest` 3, `VoiceDeviceTest` 5, `SpeechDeviceTest` 7, `AudioSinkDeviceTest` 4) | 19/19 on API 35; `VoiceServiceDeviceTest` 3/3 on API 26 (service type microphone, notification, Stop, no-speech end, all removed with the session) |
| Emulator acceptance `acceptance-phase15.ps1`, Wi-Fi and data off | API 35: 24/24 including the real tile tapped from the shell with the app closed and the service type `0x80`; API 26: 22/22 (run before the last script fixes, which only changed Android 13+ steps and the way the Stop action is revealed) |
| Regression on API 35: `acceptance-phase14.ps1` 23/23, `acceptance-phase13.ps1` 16/16 | pass |
| API 37 | Not run (Phase 16) |

### Real defects found by testing (all fixed, nothing weakened)
- Lint refused the older `startActivityAndCollapse(Intent)` call the tile needs below Android 14: kept for older versions with a reason, the PendingIntent form is used on 14 and later.
- `CommandViewModel` grew past the function limit: two one-line helpers were inlined.
- Script and test mistakes: the service type is printed `0x00000080`; the "Listening" notification is hidden on Android 13+ until the notification permission is granted (L127); the notification channel stays listed after the notification is gone, so the check looks for the notification record; the 8 s no-speech limit ends a session before slow UI steps finish, so the service is checked first; the tile only takes a tap while the Quick Settings panel is open; a collapsed notification must be pulled down to show Stop; a shell cannot start the non-exported service, so the device test sends the Stop intent from the app's own process.
- Tooling: `gradlew test` is needed for the pure modules (`:domain`, `:voice:runtime`): `scripts/test.ps1 -Suite unit` runs only the Android modules.

### Deviations from the Phase 15 plan
The notification action is Stop on the listening notification, not a standing "Speak" button (a standing notification would be a permanent privacy-visible control; the wake word of Phase 16 is the opt-in alternative); a lock screen with a PIN and real headset buttons are not testable on an emulator; the tile shows no live state (it always reads inactive).

## Phase 14 - detail (voice extension)

Status: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, **AWAITING_APPROVAL**. Phase 13 was approved by the owner on 2026-11-15 (reply "approved start next"). Only the owner can set APPROVED. After approving, run `/compact` before Phase 15.

| Area | State |
|---|---|
| Voice: `vits-piper-en_US-ljspeech-medium-int8` (21 MB, public-domain voice data), engine `Tts.kt` vendored, `SherpaSpeechSynthesizer`, `SherpaTtsLayout`, `TtsCallback` (kept by R8) | Done |
| Runtime: `SpokenText` sanitiser, `SpeechPlayer` (sentence-ahead synthesis, instant cut), `LazySpeechSynthesizer`, `DictationSession.speak` | Done |
| Domain: `SpokenReply` (fixed line for approvals, ADR-044), `VoiceLines`, `speak()`, settings `speakReplies` / `runSpokenRequests` / `speechSpeedPercent` in DataStore | Done |
| App: `AndroidAudioSink` (AudioTrack, focus with ducking, focus loss stops speech), `VoiceModelLoader` (hash at load), timing rows `voice.tts.*` in the log, `SynthesisModule`, guard unloads the voice | Done |
| UI: spoken request waits in the text box (default) or runs at once (setting); answer to a spoken request is read; Stop speaking; Settings Voice card | Done |
| ADR-047; `scripts/acceptance-phase14.ps1`; debug-only `SpeakReceiver` | Done |
| Hearing the voice, loudness, Bluetooth, real microphone requests end to end | **Physical-device validation pending** (L121) |
| **Owner decision needed before distribution**: the voice's phonemiser data (eSpeak NG) is GPL-3.0 and already linked in the engine library | L116 |

### Verification summary
| Check | Result |
|---|---|
| `detekt`, `lintDebug`, `koverVerify`, `assembleDebug`, `assembleRelease` (R8), manifest check | all clean; no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES`; debug 140.0 MB, release 114.0 MB (the voice adds no libraries: the engine already had them; the 21 MB voice is imported, not bundled) |
| Unit tests | 794 pass, 0 fail, 0 skipped (51 new) |
| Instrumented, API 35 | database 56/56, presentation 92/92, app 144 run, 0 failed (24 skipped: real-model tests, run separately below) |
| Instrumented, API 26 | database 56/56, presentation 92/92 (after one test fix), app 144 run, 0 failed (33 skipped) |
| Real engine, real voice and speech model (`VoiceDeviceTest` 5, `SpeechDeviceTest` 7, `AudioSinkDeviceTest` 4), API 35 and API 26 | 16/16 on API 26 with the final code. On API 35 the first run had one failure (the synthetic-voice round trip, fixed by retrying the telling, L122); after that fix `VoiceDeviceTest` passed 7 of 8 repeats on API 35 (the one failure was the loop-back test, which was then given best-of-three; that last change was only run on API 26) |
| Emulator acceptance `acceptance-phase14.ps1`, Wi-Fi and data off | 23/23 on API 35 and on API 26 |
| Regression: `acceptance-phase13.ps1` on API 26 | 16/16 |
| API 37 | Not run (Phase 16) |

### Real defects found by testing (all fixed, nothing weakened)
- The first spoken sentence crashed the process: the engine's native code calls the audio callback by the name `invoke(float[])` returning `Integer`, which a Kotlin lambda no longer has after desugaring. Fixed with a real class and an R8 keep rule.
- After Stop, the old answer kept playing until the engine finished its current sentence, because the cancel waited for the engine. Fixed with a watcher that cuts the speaker at once (0 to 6 ms); the engine's own finishing is L118.
- Audio focus was refused on Android 15 to an app not on screen (found because the speaker test stayed silent): documented as L117 for Phase 15; the test now brings the app up first.
- A playback-end marker the emulator never sends made finishing wait too long; it is now bounded by the time still to play.
- Test issues: a loop-back sentence the speech model hears as "PER CENT"; the synthetic voice varies, so the two tests that listen to it use the best of three or four tellings (L122); a Konsist check that missed a planted file written with a byte-order mark; a Windows DataStore rename race when one test wrote twice; the first Voice card test needed a scroll on the small API 26 screen.
- Tooling: `connectedDebugAndroidTest` for every module fails on a packaging conflict in `:ai:framework-adk` (earlier phases ran the three modules by name); two modules installing the app at once collide, so run them one after another.

### Deviations from the Phase 14 plan
Memory is not tagged as voice (needs a schema change, L120); the log rows carry timings only and the word voice in their name; no "speak instead of Run" confirmation screen beyond the text box; voice and speed are not selectable per request (one imported voice, a speed setting); the spoken request through the real UI is covered by unit tests plus the device round trip with the real supervisor, because the emulator microphone cannot say a request (the acceptance script uses a debug broadcast for the spoken reply). The GPL finding (L116) was not in the plan.

## Phase 13 - detail (voice extension)

Status: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, **AWAITING_APPROVAL**. Phase 12 was approved by the owner on 2026-11-15 (their reply "start"). Only the owner can set APPROVED. After approving, run `/compact` before Phase 14.

| Area | State |
|---|---|
| Engine: sherpa-onnx v1.13.8 vendored (Kotlin API unchanged, arm64-v8a and x86_64 libraries 16 KB aligned, archive hash equals GitHub's published digest, `VENDORED.md`), R8 keep rule for its JNI classes (checked in the release mapping) | Done |
| `:voice:runtime`: `StreamingSpeechToText`, `IdleResource`, `VoiceResourceGuard`, `DictationSession`, `VoicePreconditions` | Done |
| `:voice:provider-sherpa`: `SherpaStreamingRecognizer`, `SherpaModelLayout` (model family and search method from the bundle) | Done |
| `:app`: `AndroidAudioSource` (`AudioRecord`), `SpeechPreconditions`, `SpeechModelLoader` (hash re-verified at every load), `SpeechModule`; `RECORD_AUDIO` in the manifest (microphone not required) | Done |
| Domain: `AppPermission.RECORD_AUDIO`, `Capability.MICROPHONE`, `VoiceException`, `VoiceSessionController.transcripts`, `SpeechToText` is a `fun interface` | Done |
| UI: Speak / Stop listening on the Dashboard command bar (permission asked in app, live words, plain-words failures), Microphone row on Permissions, voice line on the Privacy Dashboard | Done |
| Speech model: `sherpa-onnx-streaming-zipformer-en-20M` (Apache-2.0), 77 MB bundle, recorded in VOICE_MODELS.md | Done |
| ADR-046; `scripts/acceptance-phase13.ps1`; `push-voice-model.ps1` gained `-ModelType` and `-DecodingMethod` | Done |
| Real voices, noise, accents, Bluetooth, a release build run on a phone | **Physical-device validation pending** (L109, L112) |

### Verification summary
| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease` (R8), `detekt`, `lintDebug`, `koverVerify`, manifest check (debug and release) | all clean; no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES`; debug 140.0 MB (was 92.7), release 114.0 MB (was 67.9) |
| Unit tests | 743 pass, 0 fail, 0 skipped (45 new) |
| Instrumented, API 35 | database 56/56, presentation 87/87, app 135 run, 0 failed (26 skipped: the real-model tests when no model is on the device) |
| Instrumented, API 26 | database 56/56, presentation 87/87, app 134 run, 0 failed (27 skipped) |
| `SpeechDeviceTest` with the real engine and model (installed test APK, model pushed), API 35 and API 26 | 7/7 on both: word error rate 5.6 % and 4.2 %, 0.05 to 0.15 times real time, native memory 6 to 9 MB, then 110 MB loaded, then 13 to 15 MB after unload, cancel releases the audio in 0 to 7 ms, a changed model file is refused at load, no audio file is written, speech recognised at lead-ins of 0, 0.25, 0.5 and 1 s |
| Emulator acceptance (`acceptance-phase13.ps1`), Wi-Fi and data off | 16/16 on API 35 and on API 26 (the API 26 run was before the last wording change of check D2, a scroll fix in the script) |
| Regression: `acceptance-phase12.ps1` on API 35 | 11/11 |
| API 37 | Not run (Phase 16) |

### Real defects found by testing (all fixed, nothing weakened)
- The recogniser lost the first words of an utterance, and with the int8 encoder whole utterances, depending on the exact silence before speech. Experiments (whole file, 20, 40 and 100 ms pieces) showed it was the model, not the feeding. Fixed with the full-precision encoder, beam search, the model family from the bundle, and 0.5 s of silence either side (ADR-046).
- Test and script issues: an API 28 call (`grantRuntimePermission`) on API 26, an endless microphone flow collected with `toList`, a gate released a moment after the audio stops, a fixture of all-zero audio read as silence, the permission dialog's title tapped instead of its button, rows below the fold not scrolled to.
- Detekt: a function with three returns, a complex condition, a Hilt module with 13 functions (split in two), magic numbers and long lines.

### Deviations from the Phase 13 plan
The engine's endpointing replaces a separate voice activity detector (no VAD model yet); the speech model's full-precision encoder is used (77 MB) instead of int8; beam search by default; silence is fed before and after each utterance; `modelType` and `decodingMethod` can be set in a bundle's `asset.properties`; the hash is checked at load, not every session; the release build was compiled and its mapping checked but not run (the model cannot be pushed to a non-debuggable build, L115).

## Phase 12 - detail (voice extension)

Status: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, **AWAITING_APPROVAL**. Phase 11 was approved by the owner on 2026-11-15 (their reply "start"). Only the owner can set APPROVED. After approving, run `/compact` before Phase 13.

| Area | State |
|---|---|
| Shared helpers in `:core:common`: `Sha256` (one hash for files, streams and whole folders) and `SafeZip` (zip-slip, entry-count and size limits), `safeFileName`; `ModelFileImporter` now uses them (one hashing implementation) | Done |
| `domain.voice`: `VoiceAssetKind`, `VoiceAssetDescriptor`, `VoiceAssetStore`, `VoiceAssetManagement`, `VoiceAssetCheck`, `VoiceAssetManifest` (`asset.properties`) | Done |
| Room v7 (auto-migration 6 to 7, migration test): `voice_assets`; `RoomVoiceAssetStore` (a kind this version does not know is skipped) | Done |
| `VoiceAssetImporter` (zip import, single top-level folder flattened, kind mismatch refused, nothing left behind on failure; folder scan for the `adb push` route), `DefaultVoiceAssetManagement` (import, verify against the stored hash, delete), `VoiceModule` | Done |
| Capabilities `VOICE_STT_INSTALLED`, `VOICE_TTS_INSTALLED` (cheap: ask the store, integrity is checked at load in Phase 13) | Done |
| Voice Models screen (import STT, TTS or VAD zip, import from folder, verify, delete), reachable from the Dashboard | Done |
| `scripts/push-voice-model.ps1`, `scripts/acceptance-phase12.ps1`, `VoiceFakes` additions | Done |
| Real engine, microphone, any speech model | Not in this phase (Phase 13) |

### Verification summary
| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease` (R8), `detekt`, `lintDebug`, `koverVerify`, manifest check (debug and release) | all clean; no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES` |
| Unit tests | 698 pass, 0 fail, 0 skipped (24 new: hashing and zip 7, manifest 3, management 8, view model 6) |
| Instrumented, API 35 | database 56/56, presentation 80/80, app 128 run, 0 failed (19 skipped: real-model tests, no model on the device) |
| Instrumented, API 26 | database 56/56, presentation 80/80, app 128 run, 1 failed in the first run (`AccessibilityDeviceTest`, the known emulator flake class, L39), passing 9/9 when run alone; 0 failures otherwise |
| Emulator acceptance (`acceptance-phase12.ps1`) | 11/11 on API 35 and on API 26, with Wi-Fi and mobile data off |

### Real defects found by the gates and tests (all fixed, nothing weakened)
- Detekt: zip extraction was nested too deeply and had magic numbers (split into small helpers with a `Progress` counter); a three-return import function; two long lines.
- `OutputStream.nullOutputStream()` (API 33) would have crashed on API 26; replaced before it ran.
- **A poisoned Gradle build-cache entry** gave `:presentation:kspDebugKotlin` an output with Hilt code for only one of 17 view models, so the app crashed creating `CommandViewModel` on the Dashboard. Not a source defect: `:presentation:kspDebugKotlin --rerun` regenerated it and overwrote the entry (see TROUBLESHOOTING).
- The first acceptance run on API 26 failed because that image has no `POST_NOTIFICATIONS` permission and its keyboard opens at launch and swallowed a scroll swipe; the script no longer grants it and hides the keyboard when shown.

### Deviations from the Phase 12 plan
Archives are `.zip` only (Android has no built-in tar.bz2); a bundle's `asset.properties` is optional for the picker route (the kind is chosen on the screen) and required for the folder route; the picker route refuses a bundle whose own file names another kind. KWS has no import button until Phase 16. The Phase 12 acceptance check E1 confirms the capability is listed on the Dashboard, not its Available state (that is covered by the device test and the probe logic).

## Phase 11 - detail (voice extension, added by the owner 2026-11-15)

Status: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, **AWAITING_APPROVAL**. No emulator run was needed (no audio, no UI). Only the owner can set APPROVED. After approving, run `/compact` before Phase 12.

| Area | State |
|---|---|
| Research gate: sherpa-onnx is Apache-2.0, has no official Maven Central artifact (only a third-party repackage, rejected); v1.13.8 pinned, vendored from the project's GitHub release in Phase 13 (ADR-043, VOICE_MODELS.md) | Done |
| `:domain` `domain.voice`: `AudioSource`, `AudioSink`, `SpeechToText`, `SpeechSynthesizer`, `VoiceActivityDetector`, `SpeechEvent`, `PcmFormat`, `PcmChunk`, `VoiceError`, `VoiceState`, `VoiceEvent`, pure `VoiceReducer`, `VoiceSessionController` | Done |
| `:voice:runtime` (`VoiceLimits`) and `:voice:provider-sherpa` (`SherpaRelease`; no engine yet), both registered, runtime in Kover | Done |
| `VoiceFakes` in `:core:testing` | Done |
| 7 new Konsist rules (`VoiceArchitectureTest`), 6 proven by planted violations (the 7th only checks the sources exist) | Done |
| Docs: 6 phase plans, VOICE_ARCHITECTURE, VOICE_MODELS, ADR-043 to 045, ARCHITECTURE section 19, ROADMAP, PERMISSIONS, OFFLINE, SECURITY, CLAUDE.md | Done |

### Verification summary
| Check | Result |
|---|---|
| `assembleDebug`, `detekt`, `lintDebug`, `koverVerify`, manifest check | all clean, no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES` |
| Unit tests | 674 pass, 0 fail (21 new: reducer 12, limits 2, voice architecture 7) |

### Real defects found by the gates (fixed, nothing weakened)
Detekt refused the first reducer (cognitive complexity 14 against the limit of 10); it was split into `advance` and four small helpers. Also a magic number, and two over-long lines.

### Deviations from the Phase 11 plan
None of substance. Planted violations needed compilable stand-in files (a fake `com.k2fsa` and `voice` package inside the module under test) because the app's tests compile every module they scan.

## Phase 10 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, AWAITING_APPROVAL, **APPROVED**. Phase 9 was approved by the owner on 2026-11-15 (their reply "start" to the Phase 9 report). Phase 10 was approved on 2026-11-15 on the owner's written instruction ("approve all the phases if completed and tested"), after every phase was confirmed complete and tested. **The application is complete; no further phase exists.** The owner delegated the encryption choice on 2026-11-15 ("follow the best method"): field-level AES-GCM stays, SQLCipher rejected (ADR-007, L101). Still open for the owner: the complexity limit, audit-log pruning (L96), and the physical-device checklist.

| Area | State |
|---|---|
| Logs and Observability screen (filters: status, agent, tool, task, time; model, tokens and duration on model rows) | Done |
| Privacy Dashboard (verdict from the installed app's real permissions, network policy, stored data sizes, retention, key protection, backups) | Done |
| Observability: one log row per model request (`InferenceRecorder`), token usage as the provider's estimate | Done |
| All 12 spec screens real; the placeholder code removed | Done |
| Hardening: coverage gate (Kover 89.4 %, every target module over 80 %), concurrency stress (25 repeat runs, 50-run stress tests), prompt-injection fixtures, 2 new architecture rules (32 in all) | Done |
| Reviews: architecture, dependencies, security, retention (defect found and fixed), memory (investigated), compatibility | Done, findings in TEST_RESULTS (Phase 10) |
| `scripts/acceptance.ps1` (all phases) and `acceptance-phase10.ps1` | Done |
| Physical-device validation | **Pending**: consolidated checklist in KNOWN_LIMITATIONS |

### Verification summary
| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease`, `detekt`, `lintDebug`, `koverVerify`, manifest check | all clean; debug 92.6 MB, release 67.9 MB |
| Unit tests | 653 pass, 0 fail; 25 repeat runs of the concurrency suites all pass |
| Instrumented, API 35 | database 51/51, presentation 77/77, app 124 run, 0 failed |
| Instrumented, API 26 | database 51/51, presentation 77/77, app 124 run, 0 failed (third full run; two earlier runs had one different launch flake each, passing alone) |
| Instrumented, API 37 | database 51/51, app 124 run, 3 failed (the known Compose cases, L22) |
| Emulator acceptance | Phases 1 to 10 all pass (Phases 2, 7, 8, 9, 10 run alone; see TEST_RESULTS) |

### Deviations from the Phase 10 plan (see PHASE_10 plan section 14)
Repeat run is 25 times for the real-time suites and 50 for the virtual-time stress; the combined acceptance script is a convenience and the per-phase runs are the evidence (L99); no new data layer was needed except the log read side and the log retention fix.

## Phase 9 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, **AWAITING_APPROVAL**. Only the owner can set APPROVED. Phase 8 was approved by the owner on 2026-11-14 (their reply "start" to the Phase 8 report).

| Area | State |
|---|---|
| `PriorityGate` (`:core:common`): the one resizable limiter, now behind the engine's node gate, the inference queue, the per-agent limiter and the plan scheduler | Done |
| Resource model and policy: `ResourceSnapshot`, `ResourceBudget`, pure `ResourcePolicy`, `ResourceGovernor`, `ResourceStatusFlow` | Done |
| `AgentScheduler` and `ScheduledEngine` (priorities INTERACTIVE, USER_WORKFLOW, BACKGROUND; scheduled work waits when the phone cannot afford it); the engine follows the agent budget for new nodes only | Done |
| `ModelResourceGuard`: model given back on heat or low memory, loads refused with the reason, inference held at zero without failing requests | Done |
| `AndroidResourceMonitor`: battery, battery saver, thermal (Android 10+), trim memory; event-driven, no polling | Done |
| `AgentForegroundService` (`specialUse`), `ForegroundCoordinator`, notification with progress and Stop, `AgentShutdown`, `onTimeout` | Done; Android 14 and 15 rules verified against the docs |
| WorkManager (on demand): `RecoveryWorker`, `ScheduledWorkflowWorker`, `RetentionWorker`; `BootReceiver` switched by the setting (off by default); `SerialRecovery` | Done; recovery across a real emulator restart |
| Dashboard Phone resources card; Settings "after a restart" switch | Done |
| 3 new Konsist rules (30 in all), proven by planted violations | Done |
| Real thermal throttling, phone makers' battery rules, Doze on hardware, battery drain | **Physical-device validation pending** (L90) |

### Verification summary
| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease`, `detekt`, `lintDebug`, manifest check | BUILD SUCCESSFUL, detekt 0 findings, lint 0 errors, no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES`; debug 92.7 MB, release 67.9 MB |
| Unit tests | 625 pass, 0 fail |
| Instrumented, API 35 | database 49/49, presentation 73/73, app 124/124 |
| Instrumented, API 26 | database 49/49, presentation 73/73, app 124 run, 0 failed |
| Instrumented, API 37 | database 49/49, app 121/124 (3 known Compose navigation cases, L22) |
| Emulator acceptance (`acceptance-phase9.ps1`) | 31/31, including the Stop button, recovery across a real restart of the emulator, a scheduled workflow with no screen; Phase 8's 24 checks re-run and passing |

### Real defects found by testing (all fixed, each with a test)
Charging read from the status text (now the plugged reading); a crash when the service was stopped right after starting; a service ending cancelling plans that had just started; a scheduled request lost when the process ended before it was stored (test step); a recovery worker that could end before the resumed work. Details in TEST_RESULTS (Phase 9).

### Deviations from the Phase 9 plan (see PHASE_09 plan section 14)
`PriorityGate` replaces `AdjustableSemaphore` and the shared queue helper; listeners live for the process; the restart wake-up is a component the setting switches; no screen to schedule a workflow (L86); a scheduled run from the background cannot have the foreground service (L87).

### Files created in Phase 9
`PriorityGate.kt` (`:core:common`), `domain/resource/ResourceModels.kt`, `execution/resource/` (6 sources), `ModelResourceGuard.kt` (`:ai:runtime`), `app/resource/AndroidResourceMonitor.kt`, `app/background/` (`AgentForegroundService`, `Foreground`, `Workers`, `Scheduling`), `BackgroundModule.kt` and `ForegroundModule.kt`, `presentation/resources/ResourceCard.kt`, `ResourceFakes.kt` (`:core:testing`), tests `PriorityGateTest`, `ResourcePolicyTest`, `SchedulingTest`, `ModelResourceGuardTest`, `ResourceTextTest`, `ProgressTextTest`, `ThermalMappingTest`, `BackgroundDeviceTest`, `StopActionDeviceTest`, `ScheduledRunDeviceTest`, `ResourceScreensTest`, `scripts/acceptance-phase9.ps1`, `scripts/measure-phase9.ps1`.

## Phase 8 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, **AWAITING_APPROVAL**. Only the owner can set APPROVED. Phase 7 was approved by the owner on 2026-11-14 (their reply "start"). Phase 8 was approved by the owner on 2026-11-14 (their reply "start" to the Phase 8 report).

| Area | State |
|---|---|
| `:workflow` (new): compiler to `ExecutionPlan`, condition evaluator, runner (start, resume, cancel), service, review list, approval checkpoint agent, built-in workflows (Morning Assistant, Recovery Demo), demo agent and tool | Done |
| Engine additions (additive): step guards, `PlanResumer.resume`; `TaskStateMachine`; INTERRUPTED and NEEDS_REVIEW statuses | Done |
| Recovery: process identity, task-prefixed idempotency keys, `RecoveryClassifier`, resume from the stored definition, orphan handling, start-up `recover()` (ADR-036, ADR-037) | Done; exit gate passed on the emulator |
| Memory: writer, reader, conversation recorder, tiers with retention and deletion, `VACUUM` after delete-all, plan-scoped shared state (ADR-038, ADR-039); no vector retrieval | Done |
| Room v6 (auto-migration 5 to 6, migration test): workflows, workflow_runs, memory_items, conversation_turns, tasks.ownerProcess | Done |
| Workflow Manager and Shared Memory screens; Workflow agent runs a saved workflow ("run <name> workflow") | Done |
| 3 new Konsist rules (27 in all), proven by planted violations | Done |
| OEM task killers, recovery timing and reboot recovery on a phone, Gemini Nano agents | **Physical-device validation pending** (L77, L85) |

### Verification summary
| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease`, `detekt`, `lintDebug`, manifest check | BUILD SUCCESSFUL, detekt 0 findings, lint 0 errors, no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES`; debug 92.4 MB, release 67.8 MB |
| Unit tests | 578 pass, 0 fail |
| Instrumented, API 35 | database 49/49, presentation 70/70, app 107/107 |
| Instrumented, API 26 | database 49/49, presentation 70/70, app 107 run, 0 failed (16 skipped, no model) |
| Instrumented, API 37 | database 49/49, app 104/107 (3 known Compose navigation cases, L22) |
| Emulator acceptance (`acceptance-phase8.ps1`) | 23/23, including the exit gate with a real SIGKILL and with a test-runner kill |

### Real defects found by testing (all fixed, each with a test)
Namespaced idempotency keys for resumed steps; a stricter recovery rule for half-finished unrepeatable actions; owner rewritten at every recovery (a second kill during recovery); a clipped retention chip on a narrow screen; editor text fields jumping the caret while typing; a run left labelled "Needs your review" after its last waiting step was closed. Details in TEST_RESULTS (Phase 8).

### Deviations from the Phase 8 plan (see PHASE_08 plan section 14)
Recovery classes live in `:workflow`; plain-Kotlin models with a hand-written text form; no AWAITING_APPROVAL status; stricter recovery table; no journal column (key namespacing); node outputs in `artifacts`; demo agent and tool instead of mock agents; Morning Assistant is two parallel steps; no triggers, retention worker or recovery notification (Phase 9).

### Files created in Phase 8
`:workflow` (11 sources, 4 test files), `memory` package in `:execution`, `TaskStateMachine`, `StepCondition.kt`, workflow/recovery/memory contracts in `:domain`, `WorkflowRoom.kt`, `MemoryRoom.kt`, `RoomExecutionHistory.kt` in `:core:database`, `WorkflowModule.kt`, `DemoMarkerTool.kt` in `:app`, Workflow Manager and Shared Memory screens, workflow and memory fakes in `:core:testing`, `WorkflowsDeviceTest`, `RecoveryKillDeviceTest`, `WorkflowMemoryStoresTest`, `WorkflowsMemoryScreensTest`, `scripts/acceptance-phase8.ps1`.

## Phase 7 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, **AWAITING_APPROVAL**. Only the owner can set APPROVED. Phase 6 was approved by the owner on 2026-11-14 (their reply "start" to the Phase 6 report).

| Area | State |
|---|---|
| `:agents` (new, plain Kotlin): `SupervisorAgent`, `RuleBasedPlanner`, `LlmPlanner` (+ `PlanParser`, `JsonRepair`), `AgentSelector`, `FailurePolicy`, `ResultAggregator`, `ModelNeed`, settings repository, the six specialists | Done |
| The six agents: Device Management, App Integration (deterministic), Notification Intelligence (summarise, draft, send), Android Automation (screen labels to one action), Security Advisor (advisory only), Workflow (placeholder, off until Phase 8) | Done |
| `AgentRuntimeAdapter` + `NativeRuntimeAdapter` (`:ai:runtime`), `AdkRuntimeAdapter` (`:ai:framework-adk`, ADK for Kotlin 1.5.0), `KoogRuntimeAdapter` (`:ai:framework-koog`, Koog 1.3.0), one 12-case contract suite run against all three | Done; all three ran with the real model |
| Engine: optional per-task tool invoker (`toolsFor`), step summaries on the Monitor, an agent switched off mid-plan fails its step | Done (Phase 5 scenarios A to E untouched and green) |
| `agent_configs` table (database version 5, auto-migration, migration test), `RoomAgentConfigStore` | Done |
| Agent Management screen (on/off, prompt, tools narrowed never widened, concurrency 1 to 4, runtime adapter) and the Dashboard command bar (Run, Stop, approval hint) | Done |
| Load on demand (`ModelReadiness`), capability refresh before every request, approval wait inside the step | Done |
| 4 new Konsist rules (24 in all), proven by planted violations | Done |
| Gemini Nano agents, a real third-party reply, phone performance | **Physical-device validation pending** (L62, L67, L54) |

### Verification summary
| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease` (R8), `detekt`, `lintDebug`, manifest check (debug and release) | BUILD SUCCESSFUL, detekt 0 findings, lint 0 errors, no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES`; release APK 67.7 MB, debug 91.8 MB |
| Unit tests | 494 pass, 0 fail (122 new: `:agents` 68, adapter contract 13 each for native, ADK and Koog, presentation +9, engine +2, architecture +4) |
| Instrumented tests, API 35 | 184/184 pass (database 35, presentation 55, app 94: the app suite includes the 7 real-model agent tests because the model was on the device) |
| Instrumented tests, API 26 | database 35/35, presentation 55/55, app 94/94 in 3 of 3 consecutive runs; real-model agent tests: 7/7 pass (the exit-gate request took 62.5 s, a request after an unload 79 s because the model is loaded first, the model planner made 11/11 well-formed plans with 10/11 right in 473 s, a notification summary took 28 to 39 s on the native loop, 18 to 43 s on ADK and 13 to 48 s on Koog; this 2 GB emulator runs at about 2.5 tokens/s)
| Instrumented tests, API 37 | database 35/35; app 91/94. Every real-service test passes, including the 7 agent device tests and the 7 real-model tests (exit-gate request 6.7 s, model planner 11/11 well-formed and 10/11 right in 72 s, load on demand 13.6 s). The 3 failures are the Compose `NavigationTest` cases, which cannot run on API 37 (Espresso fails on `InputManager.getInstance`, L22); the presentation tests are all Compose and cannot run there either
| Real-model agent tests (`AgentsModelDeviceTest`, 7) on API 35 | Pass: the exit-gate workflow, a model-drafted reply through approval, the model planner prompt set, all three adapters on one task, the Automation agent on the real Settings screen, a model unloaded and loaded again on demand |
| Emulator acceptance through the real screens (`acceptance-phase7.ps1`) | 24/24 checks on API 35, including the exit-gate request with Wi-Fi and mobile data off |
| Measured (API 35 emulator, CPU, Gemma 4 E2B) | exit-gate request 6.4 to 7.4 s; model planner 11/11 well-formed and 10/11 right agents in 69 to 76 s; a notification summary 6.1 to 6.9 s on each adapter (native, ADK, Koog); load on demand after an unload 6.6 s |

### Real defects found by testing (all fixed, each with a test)
- **Release (R8) build broken by ADK's `kxml2`** (a copy of a platform interface) and by a Ktor reference to JVM-only classes; excluded and suppressed (L64). The release build had compiled at the end of Phase 6.
- **A retried step reused tool-call keys** and was refused as a duplicate call; keys are now unique per attempt.
- **A step retried after its tool call** because agents bypassed the engine's call recorder; the engine now gives each task its invoker and still records (ADR-033).
- **Agent settings were visible to the next request only after the database echoed them**; changes are now applied the moment they are saved.
- **An agent switched off mid-plan crashed the process** (`IllegalStateException` in the engine); it now fails that step.
- **The Automation agent overflowed the model's window** with a full screen tree and let a model keep acting; it now sends labels only and allows one action.
- **Planner replies with a missing brace** were rejected (7 of 11 prompts); a worked example and a bracket repair give 11 of 11.
- **Notification access read as "on" after it was removed** on Android 8, because `NotificationManagerCompat` keeps its last answer when the setting becomes null. It is now read from the setting directly. This was the likely cause of the occasional API 26 failure of a Phase 3 test (L39): that suite now passes 3 of 3 on API 26.
- The window panned instead of resizing when the keyboard opened, hiding the screen's Back button; the activity now resizes (`adjustResize`).
- Tests: a socket test expected EPERM where Android 8 reports EACCES (both are a refusal); a placeholder-screen test named a screen that is no longer a placeholder.

### Deviations from the Phase 7 plan (see PHASE_07 plan section 14)
- The frameworks drive a turn over this app's runtime; their own LiteRT-LM models are not used (ADR-032). Koog was compatible and ships enabled.
- `AgentRuntimeAdapter` is in `:ai:runtime`; the catalog is a list in `AgentsModule`, not a multibinding; supervisor tests use the real specialists with a scripted model instead of separate mock specialists.
- The engine gained two small additive things (ADR-033); `ModelReadiness`, `ModelNeed`, `JsonRepair`, `ScreenDigest` and a per-turn call cap were added.
- The native loop is the default adapter (ADR-035).

### Files created in Phase 7
`:agents` (18 sources, 7 test files), `:ai:framework-adk` (3 sources) and `:ai:framework-koog` (4 sources), a contract test each, `AgentManagement.kt` and `AgentParams.kt` and `ToolInvokerFactory.kt` and `ModelReadiness` in `:domain`, `AgentRuntime.kt` in `:ai:runtime`, `AgentConfigRoom.kt` in `:core:database`, `AgentsModule.kt`, `DefaultModelReadiness.kt` in `:app`, the Agents screen and Dashboard command bar in `:presentation`, `AdapterContract.kt` and agent fakes in `:core:testing`, `AgentsDeviceTest`, `AgentsModelDeviceTest`, `AgentConfigStoreTest`, `AgentsScreenTest`, `scripts/acceptance-phase7.ps1`.

## Phase 6 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, **AWAITING_APPROVAL**. Only the owner can set APPROVED. Phase 5 was approved by the owner on 2026-11-14.

| Area | State |
|---|---|
| `:ai:runtime` (pure Kotlin): `LLMProvider`, `ModelRouter`, `InferenceScheduler` (priority queue, permits), `ContextWindowManager`, `PromptToolCallingCodec`, `ToolCallLoop`, `ModelManager` (one loaded model, idle unload), `InferenceGateway` | Done |
| `:ai:provider-litert`: `LiteRtLmProvider` (LiteRT-LM 0.19.1, CPU backend, tested with a real Gemma model) | Done |
| `:ai:provider-gemini`: `GeminiNanoProvider` (ML Kit Prompt API 1.0.0-beta5; reports Unavailable on the emulator) | Done; **physical-device validation pending** |
| `models` table (database version 4, auto-migration, migration test), `RoomModelStore` | Done |
| Model import: file picker or the app's models folder (`adb push` route), SHA-256 computed while copying | Done |
| Model Management screen: import, load, unload, delete, test prompt with timing | Done |
| Capability probes `GEMINI_NANO`, `LOCAL_MODEL_RUNTIME`, `LOCAL_MODEL_INSTALLED` | Done |
| Tool calling: any model's proposal runs only through `ToolInvoker` (the security pipeline), under a least-privilege principal | Done and tested with a real model |
| Model used for verification | Gemma 4 E2B (`gemma-4-E2B-it.litertlm`, 2.6 GB). The smaller Gemma 3 1B is license-gated (see ADR-028 and L51) |

### Verification summary
| Check | Result |
|---|---|
| `assembleDebug`, `detekt`, `lint`, manifest check | BUILD SUCCESSFUL, detekt 0 findings, lint 0 errors, no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES` (after the fix below) |
| Unit tests | 372 pass, 0 fail (45 new: runtime 33, Models view model 7, architecture rules +5) |
| Instrumented tests, API 35 | 154/154 pass (database 31, presentation 43, app 80); the app suite also passed 3 consecutive times earlier in the phase |
| Instrumented tests, API 26 (2 GB RAM) | database 31/31, presentation 43/43, app 77/77 in 3 of 4 runs (1 run had one failure, see L39); model tests 6/6 |
| Instrumented tests, API 37 | database 31/31, app subset (inference, importer, model, pipeline, engine) 41/41 |
| Real-model device tests (`ModelInferenceDeviceTest`, 6) | Pass on API 35, 26 and 37: load, answer, unload and memory comes back; answers with Wi-Fi and data off; cancel; two simultaneous requests run one after the other; a real model proposing a tool call reaches it only through the pipeline |
| Emulator acceptance through the real screens (`acceptance-phase6.ps1`) | 21/21 checks on API 35 and on API 26 |
| Baseline (API 35 emulator, CPU) | load 4.1 s cold (0.5 s warm); a one-word answer in 1.1 s; about 11 tokens/s on a longer answer (estimate); memory 117 MB before, 1,489 MB while answering, 214 MB after unload; cancel in 23 to 68 ms |

### Real defects found by testing (all fixed)
- **A library added `INTERNET` to the merged manifest.** ML Kit GenAI pulls in Google's telemetry transport (`transport-backend-cct`), whose manifest declares `INTERNET`. The manifest check caught it at the end of the phase. The permission is now removed with `tools:node="remove"` (ADR-029) and the installed app is proven to have no network: its requested permissions exclude `INTERNET` and the operating system refuses a socket with EPERM.
- **A pre-existing Phase 3 test was racy** (`withoutNotificationAccessTheToolStopsAtThePermissionCheck`): it waited for the notification listener to disconnect, but the pipeline's check reads the permission setting, which the system applies asynchronously. It failed in 3 of 9 full runs after fresh installs. The test now also waits until the permission check itself sees access as off; its assertions are unchanged.
- A Models view model unit test raced between two flows (message and list); it now waits for both. A Compose test matched a label that equalled a section title; the label was renamed.
- A migration test from version 2 checked a table that only exists from version 4; it now checks the tables that exist at the version it migrates to.
- The release (R8) build had no keep rules for LiteRT-LM, whose JNI callbacks look up Kotlin classes by name and which ships no consumer rules. Rules were added. The release build compiles; it was not run on a device (L57).
- Gemma 3 1B (the smallest Gemma) cannot be downloaded without accepting its license (L51); the verification used the smallest ungated Gemma.

### Deviations from the Phase 6 plan (see PHASE_06 plan section 14)
- **No native tool calling.** Both providers are text in, text out; tools are described in the prompt and parsed by `PromptToolCallingCodec`. One tool-calling path serves every model and is the one that was tested. `supportsNativeToolCalling` exists in the capabilities but is false for both providers.
- `InferenceResult` has no `ToolCalls` case (the codec derives calls from text), and `LLMProvider.load` returns the load time in milliseconds instead of a `LoadedModel`.
- `ModelDescriptor`, `ModelStore` and the Models screen contract (`ModelManagement`) live in `:domain` so the database and screens can use them without importing the runtime.
- `AdjustableSemaphore` is not used (it was deferred in Phase 5); the scheduler has its own fixed permit count and a priority queue.
- `ModelRouter` is a preference order over available providers, not the resource-aware scoring sketched in MODEL_MANAGEMENT (battery, thermal and RAM routing is Phase 9).
- Gemma 4 E2B (2.6 GB) was verified instead of the smaller Gemma 3 1B (584 MB) because the latter is gated.
- The Models screen offers "Import a model file" (system picker) and "Import from the models folder"; there is no catalog and no checksum entry.

### Files created in Phase 6
About 30 new Kotlin files: `:ai:runtime` (7 main, 3 test classes), `:ai:provider-litert`, `:ai:provider-gemini`, `:domain` model contracts, `RoomModelStore`, `:app` (`ModelFileImporter`, `DefaultModelManagement`, `ModelToolSpecs`, `InferenceModule`, `InferenceProbesModule`), `:presentation` (models screen and view model), `:core:testing` (`AiFakes`), tests (`ModelsViewModelTest`, `ModelsScreenTest`, `InferenceDeviceTest`, `ModelImporterDeviceTest`, `ModelInferenceDeviceTest`), `scripts/push-model.ps1`, `scripts/acceptance-phase6.ps1`.

### Files modified
`settings.gradle.kts`, `gradle/libs.versions.toml` (litertlm 0.19.1, genai-prompt 1.0.0-beta5), `EdgeAgentDatabase` (version 4), `MigrationTest`, `app/build.gradle.kts`, `AndroidManifest.xml` (INTERNET removed), `proguard-rules.pro`, `Destination`, `AppNavHost`, `DestinationTest`, `ArchitectureTest` (one rule replaced by six), `PipelineDeviceTest` (wait condition), debug `ToolsEntryPoint`, `core/testing/build.gradle.kts`.

## Phase 5 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, AWAITING_APPROVAL, then **APPROVED by the owner on 2026-11-14** (the owner said to use a small model and start the next phase). Phase 5 had no model code; Phase 6 added the first.

| Area | State |
|---|---|
| `:domain` contracts: `Agent`, `AgentInput`, `AgentRunContext`, `AgentOutcome` (Success / Failure / Delegate), `AgentCatalog`, `CapabilityGate`, `ToolEffects`, `ExecutionPlan`, `PlanNode`, `ExecutionLimits`, `NodeStatus`, `NodeResult`, `PlanResult`, `ExecutionEngine`, `ExecutionMonitor`, `ScenarioRunner` | Done |
| `:execution` engine: `DagValidator`, `ReadySetCalculator`, `NodeInputAssembler`, `OutputSchemaChecker`, `NodeRunner`, `PlanRun` (single-owner coordinator), `AgentExecutionEngine`, `ResultAggregator`, `DelegationResult`, `RecordingToolInvoker`, `NodeRecorder`, `RunStateHolder` | Done |
| Failure isolation (a failed node never cancels siblings; only its dependents are SKIPPED), cancellation (every node CANCELLED, persisted under `NonCancellable`), node timeout, plan timeout, concurrency cap (shared by delegated sub-plans) | Done |
| Retry safety: retried only when the agent says retryable **and** no tool unsafe to repeat was attempted (an attempt counts even if it failed) | Done |
| Delegation: sub-plans run as child tasks (`parentTaskId`, depth), depth limit, loop detection on `(agentId, params)`, children inherit the parent budget and release the permit before running | Done |
| 8 deterministic mock agents (`fast`, `slow`, `fail`, `hang`, `echo`, `writer`, `delegator`, `tooling`) + `ConcurrencyProbe` + plan builders for scenarios A to E (+ W) | Done |
| Execution Monitor screen (live DAG: status, dependencies, depth, attempts, durations) and Engine Demo (A to E, W, cancel) | Done |
| Konsist: engine does not know the mock agents; no model runtime or agent framework imported; architecture sources are now Gradle test inputs (T8) | Done (negative-proofed) |
| Static gates: detekt, lint, manifest | Pass |
| Unit tests | 327/327 pass (28 new: 20 engine, 6 presentation, 2 Konsist) |
| Instrumented tests, API 35 | 126/126 pass (database 30, presentation 37, app 59) |
| Instrumented tests, API 26 | database 30/30, presentation 37/37, app 59 run: engine tests pass; 1 of the known cold-emulator flakes (L39) fails per full run (see TEST_RESULTS) |
| Instrumented tests, API 37 | database 30/30, app engine + pipeline subset 23/23 |
| Emulator acceptance through the real screens (`acceptance-phase5.ps1`) | 18/18 checks pass on API 35 and on API 26 |
| Benchmarks (baseline, API 35 emulator) | about 13 ms engine cost per step including database writes; 3 x 1 s steps take 1.05 s together vs 3.05 s one after another; cancel lands in 31 ms |

### Real defects found by testing (all fixed)
- **Konsist caught a naming collision**: `PlanRun.execute()` matched the rule "only the tool registry may call `.execute(`". The method was renamed (`playOut`); the rule was not touched.
- **The architecture guard could be skipped by the build cache.** Konsist reads source files that Gradle did not know were test inputs, so a source-only violation (an unused forbidden import compiles to identical bytecode) could be answered from cache. Found while negative-proofing the new rules: the planted violation passed with `FROM-CACHE`. All production sources are now declared test inputs of the app unit tests (T8); the planted violation then failed both new rules.
- **Scenario E lost 13 of 500 updates on a real device** with the Phase 4 retry bound (25): five writers on one Room key ran out of retries. Nothing was corrupted (the plan correctly ended PARTIAL_SUCCESS and the stored value equalled the successes). The default is now 200 with a capped backoff; scenario E passes 3 of 3 device runs and in the UI at 6.6 s (API 35) and 9.0 s (API 26).
- A delegated sub-plan that failed reported only "the sub-plan ended as FAILED". The first real cause (loop, depth limit, timeout) now travels up to the delegating node.
- `EngineScreensTest` clicked buttons below the fold; it now scrolls to each button first.
- The acceptance script could not catch the 6 s demo mid-run (each adb step takes seconds); the watch scenario is 12 s and the mid-run checks read one screen snapshot.

### Deviations from the Phase 5 plan (see PHASE_05 plan section 14)
- No new `:agents` module: `AgentCatalog` is a `:domain` interface and the scripted catalog lives in `:execution/mock`. The scripted agents also live in `:execution/mock`, not `:core:testing`, so the app's Engine Demo and the tests use one copy (DRY).
- No `node_runs` table: each node is a `tasks` row (statuses extended with SKIPPED and TIMED_OUT) plus events. The Phase 4 limit L42 is updated.
- `OutputSchemaChecker` checks required output keys only. `:execution` cannot import `:tools:registry`, where the JSON-schema argument validator lives, so reusing it would break the layer rule. A real schema check belongs with the real agents (Phase 7).
- A plain `kotlinx` `Semaphore` caps concurrency; `AdjustableSemaphore` (changing the cap while running) is deferred to Phase 9 where resource management needs it.
- A sixth demo scenario W (watch it run, cancel) was added so the DAG can be shown mid-run and cancelled; it is not one of the five mandatory scenarios.
- Capability checks use the existing `DeviceCapabilityManager` snapshot through a small `CapabilityGate`.

### Files created in Phase 5
About 35 new Kotlin files across `:domain`, `:execution` (engine and mock), `:core:testing`, `:presentation` (monitor, enginedemo), `:app` (`EngineModule`), tests (`EngineFixture`, `ScenarioTest`, `EngineBehaviourTest`, `EngineDemoTest`, `EngineScreensTest`, `EngineDeviceTest`, `EngineBenchmarkTest`), `scripts/acceptance-phase5.ps1`.

### Files modified
`app/build.gradle.kts` (architecture sources as test inputs), `CasUpdater` (bound 200, capped backoff), `TaskStatus` (+SKIPPED, TIMED_OUT), `Destination`, `AppNavHost`, `DestinationTest`, `ArchitectureTest`, debug `ToolsEntryPoint`. Docs updated: IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS, ARCHITECTURE_DECISIONS, PARALLEL_EXECUTION, MULTI_AGENT_DESIGN, TESTING, SHARED_STATE, ARCHITECTURE, TROUBLESHOOTING, README, PHASE_05 plan.

## Phase 4 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, AWAITING_APPROVAL, then **APPROVED by the owner on 2026-11-13** ("start" after the Phase 4 report and an emulator rerun).

| Area | State |
|---|---|
| `:domain` state models: `StateScope` (Plan / Workflow / Global), `StateEntry`, `CasResult`, `SharedStateAccess`, `LiveState`, `AgentTask`, `AgentArtifact`, six `DomainEvent`s with an id-only payload, four store interfaces | Done |
| New module `:execution` (pure JVM): `CasUpdater` (the only CAS retry loop), `EventPublisher`, `LiveStateHolder`, `SharedStateManager` + scope-bound `ScopedStateAccess`, `StateLabSimulation` | Done |
| Room v3: `shared_state`, `tasks`, `artifacts`, `events` + auto-migrations 1 to 2 and 2 to 3 + migration test from every prior version | Done |
| One-statement compare-and-set in SQL (`UPDATE ... WHERE version = ?` / `INSERT OR IGNORE`); values, task goals and artifact content encrypted with `FieldCipher` | Done |
| Live state updated only after commit, monotonic by version; rebuilt from the database on every app start | Done |
| State Lab developer screen (outside the 12 spec screens): run N agents x M increments, saved result survives a process kill | Done |
| Konsist: `:execution` imports only the domain (13 rules, previous 12 still pass) | Done |
| Static gates: detekt, lint, manifest | Pass |
| Unit tests | 299/299 pass (31 new: 24 `:execution`, 6 `:presentation`, 1 `:app`) |
| Instrumented tests, API 35 | 108/108 pass (app 47, database 30, presentation 31) |
| Instrumented tests, API 26 | 108/108 pass on the final runs (see TEST_RESULTS for the flakes seen before them) |
| Emulator acceptance through the real State Lab (`acceptance-phase4.ps1`) | 11/11 checks pass on API 35 and on API 26 |

### Real defects found by testing (all fixed)
- **The headline scenario failed on the first emulator run.** 10 agents x 100 increments stored 793 of 1000 (and 924 after a first fix). Nothing was corrupted (stored value = updates that reported success), but 207 then 76 updates ran out of retries and were reported as given up. Causes: the app-wide retry bound (10) was too low for 10 writers on one key, retries had no backoff, and the Keystore key was reloaded for every field (about 18 s for the run). Fixed by: a 25-attempt default with a random, growing backoff after each lost race (`CasUpdater`), the Keystore key handle cached, and a dedicated, much more patient retry loop for the State Lab (1,000 attempts, its own `SharedStateManager`). Result: 1000/1000, 0 given up, 11 s.
- A first version of the State Lab wired its patient `CasUpdater` only into the conflict counter; the manager that did the writes still used the default one. Caught by reading the report (given up was still 76).
- `StateStoresTest` had one test returning a value, which JUnit rejects ("should be void"); the whole class failed to start. Fixed.
- `ScreensTest` on API 26 failed deterministically once the dashboard had one more screen in its list (the capabilities card sits lower). The test now scrolls to the row it asserts on; the assertion itself is unchanged.
- `acceptance-phase4.ps1` ciphertext check used `adb shell run-as ... sh -c` quoting that returned nothing; the check now runs the whole command inside one adb shell string.

### Deviations from the Phase 4 plan (see PHASE_04 plan section 14)
- Only the tables this phase uses were created (`shared_state`, `tasks`, `artifacts`, `events`). `node_runs`, `agent_configs`, `conversation_turns`, `memory_items` are created by the phase that first uses them (5, 7, 8), to avoid unused tables.
- Events carry identifiers only, as plaintext; nothing sensitive is in them (ADR-021).
- The CAS runs in one SQL statement instead of a Room transaction around read-then-write (ADR-019).
- The State Lab screen is visible in every build (L38).

### Files created in Phase 4
1 Gradle module (`:execution`), about 30 new Kotlin files across `:domain`, `:execution`, `:core:testing`, `:core:database`, `:presentation`, `:app`, exported Room schemas v2/v3 (v1 existed), `scripts/acceptance-phase4.ps1`.

### Files modified
`settings.gradle.kts`, `app/build.gradle.kts`, `core/database/build.gradle.kts`, `EdgeAgentDatabase`, `AgentApplication`, `AppResult` (`StateContention`), `ToolResultMapper`, `KeystoreSecretKeyProvider` (key cached), `Destination`, `AppNavHost`, debug `ToolsEntryPoint`, `ArchitectureTest`, `DestinationTest`, `ScreensTest`, `MigrationTest`. Docs updated: IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS, ARCHITECTURE_DECISIONS, SHARED_STATE, MEMORY_ARCHITECTURE, PHASE_04 plan, ARCHITECTURE, TESTING, TROUBLESHOOTING, README.

## Phase 3 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, **AWAITING_APPROVAL**. Only the owner can set APPROVED. Phase 2 was approved by the owner on 2026-11-13 ("proceed with next phase").

| Area | State |
|---|---|
| `:tools:registry` (new): `AgentTool`, `ToolSpec`, `ValidatedArgs`, `ArgumentValidator`, `ToolRegistry`, `JsonSchemaGenerator`, `ToolResultMapper`, `PermissionChecker`, `ToolGate`, `ApprovalGate`, `ToolRunner`, `ToolExecutor`, `AuditLogger` | Done |
| `:core:security`: `RiskClassifier`, `PolicyEngine` (+ rules, validator), `ArgsCanonicalizer`/`ArgsDigester`, `FieldCipher` (AES-256-GCM), `ApprovalManager` + `ApprovalSealer` | Done |
| Android Keystore key (`KeystoreSecretKeyProvider`) | Done; hardware backing is reported (`KeyProtection`), physical value pending |
| Room v2: `approvals`, `audit_log`, `tool_journal` + auto-migration 1 to 2 + migration test | Done |
| 15 `AgentTool` wrappers over the Phase 2 facades (4 modules, Hilt `@ElementsIntoSet`) | Done |
| Approval Centre (Pending / History / Audit log tabs, countdown, confirm step for HIGH, `FLAG_SECURE`) + heads-up notification (channel `ea_approvals`, no Approve button) | Done |
| Tool Testing rerouted through `ToolInvoker` (it can no longer reach a tool facade) | Done |
| Konsist: only the registry executes tools; only the Approval Centre can resolve approvals; no screen calls a facade; registry knows no tool module (negative proof: 4 rules fail on a planted violation) | Done |
| Static gates: detekt, lint, manifest | Pass |
| Unit tests | 268/268 pass (111 new this phase) |
| Instrumented tests, API 35 | 90/90 pass (app 47, database 16, presentation 27), 0 skipped |
| Instrumented tests, API 26 | 90 run, 89 pass, 1 skipped (the Android 15-only redaction test), 0 failed |
| Instrumented tests, API 37 | Real-service and database tests: 60 run, 59 pass, 1 skipped, 0 failed (Compose tests do not run on API 37, L22) |
| Emulator acceptance script through the real UI (`acceptance-phase3.ps1`) | 29/29 checks pass on API 35 |
| R8-minified release build, debug-signed, run on API 35 | Pipeline, Room and Keystore encryption work; 0 fatal exceptions |

### Real defects found by testing (all fixed)
- The "Needs your approval" card put three buttons in a row; on a phone width **Cancel was clipped off screen and could not be tapped**. Found by a Compose test on the emulator; the buttons are stacked now.
- Design review before the first run: an approval requested at run time (a click whose real target says "Send") would have looped forever on retry, because the approved retry skipped the grant check when the policy had allowed the call. The executor now spends a presented grant whenever one is presented, and a unit test covers the round trip.
- `scripts/install.ps1` installs the last built APK without rebuilding, so one acceptance run exercised a stale build. The rebuild is now part of the documented procedure (TROUBLESHOOTING).

### Deviations from the Phase 3 plan (see PHASE_03 plan section 14)
- `AgentTool.execute` takes `ValidatedArgs` and an `approved` flag instead of `Map<String, Any?>` (ADR-014).
- Approval can also be requested by the tool at run time (ADR-015).
- No Room `TypeConverter` for encrypted columns; `ApprovalSealer` encrypts explicitly (ADR-016).
- Auto-migration 1 to 2 instead of a hand-written `Migration`.
- User policy rules are evaluated and validated (can only tighten) but are not persisted and have no UI yet (L25).
- `ToolSummaryFormatter` is a small helper plus a `summarize` method on each tool, so each tool describes itself.

### Files created in Phase 3
1 Gradle module (`:tools:registry`), 56 new Kotlin files across `:domain`, `:core:security`, `:core:testing`, `:tools:*`, `:core:database`, `:core:platform`, `:presentation` and `:app`, one exported Room schema (v2), `scripts/acceptance-phase3.ps1`.

### Files modified
`settings.gradle.kts`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, the four tool modules' build files, `core/platform` and `core/database` build files, `core/testing` build file, `EdgeAgentDatabase`, `AgentApplication`, `MainActivity`, `AndroidManifest.xml`, `AppNavHost`, `Destination`, Tool Testing (command, runner, view model, screen), `SystemControlTools` (panel list shared), `ToolsEntryPoint`, `ArchitectureTest`, `ScreensTest`, `DestinationTest`, `ToolTestingScreenTest`. Docs updated: IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS, ARCHITECTURE_DECISIONS, TOOL_REGISTRY, SECURITY_MODEL, APPROVAL_ENGINE, ARCHITECTURE, TESTING, TROUBLESHOOTING, CODING_STANDARDS, BUILD_AND_DEPLOY, ANDROID_PERMISSIONS, README, PHASE_03 plan.

## Phase 2 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, AWAITING_APPROVAL, **APPROVED** by the owner on 2026-11-13.

| Area | State |
|---|---|
| Module 1 Accessibility automation (`:tools:accessibility`) | Done: service, tree reader, matcher, serializer, performer, facade with the spec signatures |
| Module 2 App actions (`:tools:appactions`) | Done: app resolver, input validation, Intent factory, search-policy gate, facade with the spec signatures |
| Module 3 Notification intelligence (`:tools:notifications`) | Done: listener, 50-entry buffer, extractor, replier, redaction detection, facade with the spec signatures |
| Module 4 System control (`:tools:systemcontrol`) | Done: status, volume, flashlight, Settings panels, facade with the spec signatures |
| `:core:security` `SensitiveActionLexicon` | Done (single word list for sensitive/critical labels) |
| Tool Testing screen (all four modules, approval dialog, result pinned above controls) | Done |
| Fakes and fixtures for every module in `:core:testing` | Done |
| Debug-only test infrastructure (notification poster, reply recorder, entry point, adb broadcast) | Done |
| AppFunctions investigation | Done: **not feasible** for a sideloaded app (privileged permission); documented, not faked |
| Static gates: detekt, lint, Konsist (now also tool-module rules), manifest check | Pass |
| Unit tests | 157/157 pass (108 new this phase) |
| Instrumented tests, API 35 | 55/55 pass (36 on real services + 15 Compose + 4 database), 0 skipped |
| Instrumented tests, API 26 | All real-service tests pass (36/36); Compose 15/15, database 4/4 |
| Instrumented tests, API 37 | Real-service tests 33/33 pass; Compose tests cannot run (androidx.test/Espresso incompatibility with Android 17, library issue) |
| Emulator acceptance script (10 checks, through the real UI) | All pass on API 35 |

### Real defects found by testing on the device (all fixed)
- Android 15+ hides reply-capable notifications from third-party listeners. The tool now flags this (`contentHidden`) instead of presenting the placeholder as the message, and the docs explain the one-time user step.
- `Sdk.atLeast()` hid API-level guards from lint, so lint rejected correct code: fixed with `@ChecksSdkIntAtLeast` (this also corrected a rule in the coding standards).
- The phone-number check rejected `(555) 123 4567` and accepted `(((`: replaced with a stricter rule.
- Scrolling picked the first scrollable (e.g. a tab strip); it now picks the largest one that can move in the requested direction.
- Tool Testing: results were scrolled out of view next to the buttons that produced them (now pinned above the controls), and the switch label was not tappable (the whole row is now the control).
- Notification listener setup on Android 8 needs the secure setting because `cmd notification` does not exist there (test setup and script).

### Deviations from the Phase 2 plan (see PHASE_02 plan section 14)
- Tool Testing is available in release builds too (not debug-only): sensitive actions always need an approval dialog, and Phase 3 moves it behind the security pipeline.
- All device tests live in `:app` (real app, manifest and Hilt graph) instead of in each tool module.
- Added `:core:security` now (the plan listed only the lexicon, which needs a home).
- Rich `AppResult` interfaces in `:domain` plus the spec's Boolean/String signatures as thin wrappers (ADR-010).

### Files created in Phase 2
5 new Gradle modules, 42 production and test Kotlin files across them, 5 more Kotlin sources in `:domain`/`:core:common`/`:core:platform`/`:core:testing`, Tool Testing (4 files), debug source set (5 files), 4 device test classes plus support, `scripts/grant-test-access.ps1`, `scripts/acceptance-phase2.ps1`. 179 source/config files in the repository excluding docs.

### Files modified
`settings.gradle.kts`, `app/build.gradle.kts`, `Destination`, `AppNavHost`, `SettingsDeepLinker`, `AndroidBatteryReader`, `Sdk`, `AppResult`, `ArchitectureTest`, `ScreensTest`, `scripts/test.ps1`, `scripts/common.ps1`. Docs updated: IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS, ARCHITECTURE_DECISIONS, ACCESSIBILITY_SERVICE, NOTIFICATION_SERVICE, TOOL_REGISTRY, ANDROID_PERMISSIONS, TESTING, TROUBLESHOOTING, ARCHITECTURE, CODING_STANDARDS, BUILD_AND_DEPLOY, README, PHASE_02 plan.

## Phase 1 - detail

Status progression reached: IMPLEMENTATION_COMPLETE, AUTOMATED_TESTS_PASSED, EMULATOR_TESTS_PASSED, AWAITING_APPROVAL, **APPROVED** by the owner on 2026-11-13. Phase 2 is NOT_STARTED and begins only on the owner's go-ahead.

| Area | State |
|---|---|
| New modules: `:core:common`, `:domain`, `:core:platform`, `:core:datastore`, `:core:database`, `:core:testing`, `:presentation`; `:app` reworked | Done |
| Hilt DI (KSP) with core, platform and three capability modules | Done |
| Navigation: all 12 spec screens reachable | Done (3 real: Dashboard, Permissions, Settings; 9 placeholders naming their owning phase) |
| Theme (dynamic colour API 31+, static palette below) | Done |
| PermissionManager + deep links (open Settings only, never grants) | Done |
| DeviceCapabilityManager: 11 probes; 4 capabilities honestly report "Not implemented until a later phase" | Done |
| DataStore settings, Room v1 with exported schema, `StructuredLogger` | Done |
| Static gates: detekt (complexity <= 10), lint, Konsist layer rules, manifest check | Pass |
| Unit tests | 49/49 pass |
| Instrumented tests | 14/14 pass on API 35 and on API 26 |
| Emulator acceptance script (10 checks) | All pass on API 35 |
| Launch smoke | API 35, 26, 37: Status ok, 0 fatal exceptions |

### Deviations from the Phase 1 plan (all deliberate; listed in the PHASE_01 plan section 14)
- `AppLabelResolver` deferred to Phase 2, where it is first used (rule 25: no unused abstractions).
- Capability probes are two generic classes (`PredicateProbe`, `PermissionProbe`) bound with `@IntoSet`, instead of one class per capability and `@IntoMap`.
- The Settings screen is real (the plan said placeholder) so settings persistence could be demonstrated.
- The Phase 0 screen was replaced by the Dashboard; its launch/render check lives on as `NavigationTest`.
- Dashboard navigation moved above the capability list after a test showed it was buried below 15 rows.

### Files created in Phase 1
7 new Gradle modules (build files, manifests), 7 convention plugins in `build-logic/`, about 60 Kotlin sources and tests, `scripts/ui.ps1`, `scripts/acceptance-phase1.ps1`, one exported Room schema. 97 source/config files in the repository excluding docs.

### Files modified
`settings.gradle.kts`, `gradle/libs.versions.toml`, `build-logic/**`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `AgentApplication`, `MainActivity`, `scripts/test.ps1`. Removed: the Phase 0 screen and its two tests. Docs updated: IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS, TROUBLESHOOTING, ARCHITECTURE, TESTING, BUILD_AND_DEPLOY, PHASE_01 plan.

## Phase 0 - detail

Status progression reached: IMPLEMENTATION_COMPLETE → AUTOMATED_TESTS_PASSED → EMULATOR_TESTS_PASSED → AWAITING_APPROVAL → **APPROVED** by the owner on 2026-11-13. Phase 1 is NOT_STARTED and begins only on the owner's go-ahead.

| Step | State |
|---|---|
| Inspect workspace and environment | Done |
| Library research and Maven verification | Done (see TEST_RESULTS) |
| Architecture, security, testing, roadmap docs + 11 phase plans | Done |
| Owner review of docs | Owner instructed "start phase 0". The 4 open decisions were not answered, so defaults were used (see below) |
| Install API 35 / API 26 images, create `Agent_API35`, `Agent_API26` | Done |
| Version catalog with verified pins | Done (`gradle/libs.versions.toml`) |
| Gradle wrapper 9.6.0, convention plugins, detekt gate | Done |
| Minimal Compose app | Done |
| Scripts (`scripts/`) | Done: build, emulator, install, launch, test, logs, screenshot, verify-manifest, benchmark-startup |
| Build + unit + Compose UI tests | Passed (2 unit, 1 instrumented) |
| Launch on API 35 / 26 / 37 | Passed, 0 fatal exceptions |
| Cold-start baseline | Recorded |

### Decisions made during the build (recorded in ARCHITECTURE_DECISIONS)
- compileSdk **37** (Compose BOM 2026.09.00 requires it), minSdk 26, targetSdk 35. ADR-008.
- Gradle **9.6.0** (AGP 9.5.1 needs at least 9.6.0). Gradle 9.9.1 was only 3 days old, so I did not use it.
- detekt **2.0.0-alpha.6**: a pre-release. The latest stable, 1.23.8, was not tested here; I chose the 2.x line because it is the one maintained for current Kotlin. ADR-009.
- Open decisions resolved by default, **please confirm or change**: encryption stays field-level AES-GCM (ADR-007, Phase 3); complexity limit stays 10; compileSdk 37 (forced by Compose). The Gemma variant was decided by the owner in Phase 6: a small variant (see ADR-028).
- Konsist 0.18.1 (stable) works with Kotlin 2.4.21.

### Files created in Phase 0 build
`settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradlew`, `gradlew.bat`, `gradle/libs.versions.toml`, `gradle/wrapper/*`, `build-logic/**` (2 convention plugins), `config/detekt/detekt.yml`, `app/**` (build file, manifest, 3 XML/values resources, `AgentApplication`, `MainActivity`, `EdgeAgentTheme`, `Phase0Screen`, `SanityTest`, `ArchitectureTest`, `Phase0ScreenTest`), `scripts/*.ps1` (10 files).

### Files modified
Docs updated: IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS, ARCHITECTURE_DECISIONS, BUILD_AND_DEPLOY, TROUBLESHOOTING, PHASE_00 plan.
