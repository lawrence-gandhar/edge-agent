# Test Results

Each phase appends a section using the template at the bottom. Results are copied from actual command output. Nothing is summarised from memory.

---

## Phase 21: Default phone app and call-answering assistant (2026-11-20)

### Owner phone (RMX3762, Android 14, 2026-11-20)
- Role request fixed (it must be started for a result); two-SIM calls fixed (default SIM); outgoing call opens the call screen; call to a real contact connected, assistant ran and hung up.
- **Spike failed:** with "call X and say I am busy" the phone spoke the script aloud but the person called heard nothing (assistant stream and media stream both tried). Listening to the far end was not reached for the same reason.

### Emulator re-run (API 35, 2026-11-20)
- Outgoing from the pad (`tel:` only fills the pad, Call dials): ACTIVE; Mute, Hold, Resume and Hang up confirmed in `dumpsys telecom`.
- Incoming call: panel shows Answer, Decline and one button per script. Found and fixed: the default scripts were seeded only when the Call assistant screen opened, so the dialer had none on a fresh install (the store now seeds on first read). Found and fixed: the speaker asked for audio focus, Telecom refuses it during a call, so the script was skipped silently and the call hung up (now plays without focus in call mode; 137,199 frames at 22.05 kHz written, call ended afterwards). Fixed: number text under the status bar.
- detekt, presentation unit tests and `:core:database` instrumented tests pass after the changes. Not provable on an emulator: that the far end hears the speech.

| Check | Result |
|---|---|
| `detekt`, `lintDebug`, `koverVerify`, manifest check | clean (no SEND_SMS / QUERY_ALL_PACKAGES) |
| Unit tests (`gradlew test`, result files counted) | 969 pass, 0 fail. New: tools 11, planner 8, assistant session 10, transcript codec 3, dialer view model 8, Konsist telecom rules 5 |
| Instrumented `:core:database`, API 35 | 61/61 (adds the 7 to 8 migration and 4 call-store tests: sealed words, round trip, key lost) |
| Planted violation: `android.telecom` imported from `:presentation` | the telecom Konsist test failed; plant removed (which of the five rules failed was not read) |
| Emulator API 35: made this app the phone app (`cmd role add-role-holder`), `adb emu gsm call 5551234` | Telecom bound `AgentInCallService`; incoming heads-up with Decline and Answer shown; tapping Answer: call ACTIVE, notification removed; `gsm cancel` ended it |
| Builds | debug 242.7 MB, signed release 219 MB |

**Not done:** the Step 0 spike (does the microphone hear the far end on speaker, does the caller hear the speech); assistant answering and transcripts on a real call; outgoing call from the pad; hold, mute, speaker, lock-screen ring; API 26 and 37 runs; `acceptance-phase21.ps1`; physical phone. Detekt and lint findings during the work were fixed, not suppressed (two scoped suppressions with reasons: notification permission checked before `notify`, the service reference in `CallRegistry`).

## Phase 20: Play a song on YouTube, write and send a message (2026-11-19)

| Check | Result |
|---|---|
| All unit tests (`gradlew testDebugUnitTest test`, includes the plain JVM modules the script's task skips, such as `:agents` and `:execution`) | 920 tests, 0 failures, 0 errors, 0 skipped (includes Konsist) |
| New unit tests | `StandingApprovalsTest` (remember, other target still asks, destructive and financial never remembered, take back), `ApprovalsTest` (approve always, never-rememberable message), accessibility click waits for the other app to come forward, planner: several names as one chain per person, engine: `runsAfter` waits and still runs after a failure, `runsAfter` cycle refused, `StandingApprovalArchitectureTest` (Konsist) |
| detekt, lint (Debug and Release), `verify-manifest.ps1`, both builds | clean; signed release 229.6 MB, debug 254.3 MB (built 2026-11-19 12:42 and 12:39) |
| Physical phone (realme RMX3762, Android 14) | contact name "Ankur Sharma" and "harish": draft opened to the right contact and the agent tapped Send; "Always allow this" stored `sms.draft` and `ui.click : send`, and the next run sent with no approval card; "to Ankur, Saurabh and Harish": Ankur sent, "Saurabh" refused as matching three contacts, Harish skipped (before `runsAfter`); with `runsAfter`, "to Saurabh Kumar Dotsquares and Harish": both sent, no card; "play Shape of You on YouTube": YouTube Music opened on the song, a 31 s ad first |

### Real defects found by testing (all fixed, nothing weakened)
1. The draft step timed out at 30 s while its approval card waited, so a late approval did nothing: the draft now gets the person-wait (150 s); planner test asserts it.
2. The agent's Send tap was refused ("may not operate this app's own screens") because the approval dialog was in front: a tap now waits up to 8 s for another app, and the Approval Centre steps aside after its last decision.
3. A list of names was read as one contact name ("No contact named 'Ankur, Saurabh and Harish'"): one chain per name.
4. One unclear name cancelled every later name: new `runsAfter` edge (finished, not succeeded).
5. Stale KSP cache left `CommandViewModel` without Hilt code (app crashed on the Dashboard): `:presentation:kspDebugKotlin kspReleaseKotlin --rerun --no-build-cache`, then rebuild.

### Not done
Emulator runs (API 35, 26, 37) and the instrumented tests were not rerun for this phase's changes. Voice (spoken) send and play were not run: they need real speech into the microphone. The Accessibility-off failure message was not run on the phone (switching a security setting off over adb was not done). `scripts/test.ps1` runs `testDebugUnitTest` only, so it skips plain JVM modules; use `gradlew testDebugUnitTest test`.

## Phase 19: Run does the setting for you, camera and brightness (2026-11-18)

| Check | Result |
|---|---|
| Unit tests, all modules (`gradlew testDebugUnitTest`) | 886 tests, 0 failures, 0 errors, 0 skipped (includes Konsist) |
| New unit tests | planner: take a picture / photo / selfie / open the camera, brightness N, volume N (stream `music`); `CameraOpenTool`, `BrightnessSetTool`, executor `openCamera`, `setBrightness` range and missing-permission paths |
| detekt, lint, `verify-manifest.ps1`, debug build | clean (`scripts/build.ps1 -Variant Debug`) |
| Signed release build | clean (`scripts/build.ps1 -Variant Release`); `WRITE_SETTINGS` present in the APK |
| Physical phone (realme RMX3762, Android 14), installed over v1.0.2 | "set the volume to 50%": media volume 16 to 8 of 16, result "Volume for music set to 50%". "take a picture": system camera opened in Photo mode. "set the brightness to 70%": first run opened the Modify system settings page for Edge Agent and reported the missing permission; after the person allowed it, the same request set brightness to 178/255, manual mode, result "Brightness set to 70%" |

### Real defects found by testing (all fixed, nothing weakened)
1. "set the volume to 50%" failed: the rule planner, agent description and summary used stream `media`, the tool accepts `music`. One name everywhere; planner test now asserts the stream.
2. A model plan wrapped in a code fence and missing its last brace ("what is the memory usage" on the server model) was rejected as not JSON: the repair now drops trailing text and the closing fence before closing the braces; test added with the exact reply.

### Not done
Emulator run (API 35, 26, 37) and the earlier acceptance scripts were not rerun; the shutter tap was not performed, so a saved photo was not observed; "silent", Wi-Fi and Bluetooth switches are out of scope (L149).
## Phase 17: Optional Server mode, Ollama and speech server (2026-11-17)

| Check | Result |
|---|---|
| `detekt`, `lintDebug`, `assembleDebug`, `assembleRelease` (R8), `verify-manifest.ps1` (Debug and Release) | all clean; `INTERNET` is now declared on purpose (ADR-050); `SEND_SMS` and `QUERY_ALL_PACKAGES` still forbidden; debug 144.8 MB, release 119.8 MB (unsigned) |
| Unit tests (`gradlew test`, `:presentation:testDebugUnitTest`, `:app:testDebugUnitTest`) | 865 pass, 0 fail (new: `:remote:ollama` 20, controller and mode wrappers 14, domain 4, router 2, Konsist 5) |
| Konsist `RemoteArchitectureTest` negative proof | planted an `okhttp3` import in `:ai:runtime` and a `remote` import in `:presentation`: both rules failed; the planted files were removed |
| Real Docker server (Ollama 0.40.16 `gemma3:4b`, Speaches CPU with `Systran/faster-whisper-small` and `speaches-ai/Kokoro-82M-v1.0-ONNX`), curl | TTS 24 kHz WAV, STT transcribed it exactly, chat answered |
| `RemoteServerDeviceTest` on Agent_API35, real Hilt graph, real server at 10.0.2.2 | 2/2: switch to the server, Gemma answers through `InferenceGateway`, the server voice speaks, the server hears it back, switching back leaves the server provider Unavailable; and the connection check and switch are safe on the main thread |
| `RemoteUrlDeviceTest` with an address passed as `-e remoteUrl` (an ngrok https address of the owner's Ollama) | 1/1: the connection check, the switch and a Gemma answer ("Blue") through the real graph over HTTPS |
| `RemoteInferenceCardTest` (Compose, emulator) | 2/2; both fail with the phone's exception when the old `rememberSaveable` line is put back (negative proof), and pass with the fix |
| UI on the emulator (screenshots in `build/test-artifacts/phase17-*.png`) | chip "Local-only", tap opens the Local or My server sheet, My server asks for agreement naming the host, then the chip reads "Server: 10.0.2.2:11434 (connected)" |

### Real defects found by testing (all fixed, nothing weakened)
- **Settings crashed on opening** (`IllegalArgumentException: MutableState containing RemoteInferenceSettings ... cannot be saved`): the new card kept a settings object in `rememberSaveable`. Found by opening the screen on the emulator; no earlier test rendered the card. Fixed with plain `remember` (the draft also holds the token, which should not be in saved state); a Compose test covers it.
- **A built-in address**: the card pre-filled the emulator-only `http://10.0.2.2:11434`, useless on a phone. Both addresses now start empty and the speech address is optional (language-only servers such as an ngrok Ollama work; the health check says speech is unavailable).
- Two privacy texts still said voice never leaves the phone; both now describe My server.
- **Crash on "I agree"**: the connection check read the response on the main thread (`NetworkOnMainThreadException`). Found only by tapping through the real UI, because the first device test ran off the main thread. Fixed in the one place, `RemoteHttp` (every call runs on the injected IO dispatcher); a device test now calls it from the main thread.
- **Speech started at once was never heard**: the endpointer learnt the quiet level from the first 300 ms, so immediate speech raised the threshold above itself. The learnt threshold is now capped (and a unit test covers it).
- Detekt (line length, magic numbers, return count) and a lint crash caused by running lint and the release build in parallel (rerun in sequence).
- A Docker Desktop (WSL) restart in the middle of the first device run made Ollama drop the connection; the rerun passed.

### Not done
- `scripts/acceptance-phase17.ps1` was not written: the exit gate is covered by `RemoteServerDeviceTest` and the screenshots above. Instrumented suites for other modules and API 26 and API 37 were not rerun (L144).
- Real phone on a LAN, a spoken request through the microphone to the server, and HTTPS were not tried.

---

## Phase 16: Optional wake word and hardening (2026-11-16)

| Check | Result |
|---|---|
| `detekt`, `lintDebug`, `koverVerify`, `assembleDebug`, `assembleRelease`, `verify-manifest.ps1` | clean; no new permission, no INTERNET; debug 140 MB, release 114 MB (the engine library already contained the keyword code: the APK did not grow) |
| Unit tests (`gradlew test`, Android unit tests included) | 820 pass, 0 fail (new: `WakePolicyTest` 4, `WakeWordRunnerTest` 6, `StreamingWakeWordDetectorTest` 1, `WakeWordStressTest` 1 (2,000 flips on real threads, run 4 times), ViewModels +2, Privacy +1, `ServiceArchitectureTest` 2 (moved from `ArchitectureTest`, widened to the wake word service by name, plus "the runner is created only by its service")) |
| Konsist planted violation | a file creating `WakeWordRunner` outside the service fails `theWakeWordRunnerIsCreatedOnlyByTheWakeWordService`; removed, rule green |
| Instrumented API 35 | database 56/56, presentation 95/95 (`WakeWordCardTest` 3), app 153 run, 0 failed, 19 skipped (no Gemma model) |
| Instrumented API 26 | database 56/56, presentation 95/95, app 153 run: 1 failure (`EngineDeviceTest.scenarioEFiveWritersLoseNothingOnRealRoom`, a Room test, passed 9/9 when rerun alone, run right after the emulator had wedged), 40 skipped |
| Real engine, models on the device (API 35) | `WakeWordDeviceTest` 4, `WakeHitDeviceTest` 1, `MicrophoneSharingDeviceTest` 1, `VoiceServiceDeviceTest` 3: all pass. Detection: "hey computer" 9/9 heard (three sentences at three speeds), 0 false accepts in 12 other sentences and 60 s of silence; soak 18 min of audio in 35 s (31x real time), 20/20 phrases, native memory 325 MB before and after; 8 load/listen/unload cycles 120 MB before and after |
| Real engine on API 26 | all 25 pass on the second combined run (the first combined run crashed the process once during the emulator wedge and measured 6/9 in one attempt; each test passes alone) |
| Phrase choice (same fixtures) | "hey computer" 9/9; "hey agent" 4/9 to 9/9 across runs; "hey assistant" 4/9; "hey edge agent" 1/9; a boost 2.0 / threshold 0.15 did worse than the defaults |
| `acceptance-phase16.ps1`, Wi-Fi and data off | API 35: 30/30; API 26: 28/28 (type check is API 34+); API 37: 28/28 with the Settings switch instead of the notification action (D1 SKIP, L135) |
| Off means off (device) | fresh install, "Not now", Turn off, switch off, kill: the audio service's recording log (API 35 and 37) or the audio flinger (API 26) shows no open recorder; a low battery releases the microphone and a recovered battery reopens it |
| Release (R8) build run, `release-smoke.ps1`, rooted emulator (API 35) | R1 to R5 pass: not debuggable; three bundles imported; Speak loads the speech model through the engine; the wake word loads its model and listens, the microphone opens and closes; no crash, missing JNI method or class in the log. Text to speech not exercised in release (L134) |
| Regression, API 35 after an emulator restart | `acceptance-phase13.ps1` 16/16, `acceptance-phase14.ps1` 23/23, `acceptance-phase15.ps1` 24/24 (two earlier runs failed 1 to 5 checks: a stale emulator, the "Listening" label seen only briefly (script now also accepts "Stop listening"), and the notification Stop reveal, L136); `acceptance-phase12.ps1` 11/11; API 26: 13 16/16, 14 23/23, 15 23/24 (Stop reveal) |
| Real defects found by testing (all fixed) | the `-mobile` model archive aborts the engine (not used); a hand-split of the phrase into tokens was never heard (sentencepiece split used); a second microphone listener on API 26 (now serialised); the hit notification test raced the system (now waits); API 26 has no recording log (the script asks the audio flinger); settings function over the complexity limit (split) |
| API 37 | install, launch and the Phase 16 acceptance script (above); the instrumented suites were not run there |

## Phase 15: Hands-free surfaces and lifecycle (2026-11-15)

| Check | Result |
|---|---|
| `detekt`, `lintDebug`, `koverVerify`, `assembleDebug`, `assembleRelease`, `verify-manifest.ps1` | clean; `FOREGROUND_SERVICE_MICROPHONE` added, no INTERNET |
| Unit tests | 804 pass, 0 fail (new: `VoiceLaunchTest` 4, `CommandLaunchTest` 5, `theCoordinatorStartsOnlyTheAgentServiceAndTheMicrophoneService`) |
| Instrumented API 35 / API 26 | database 56/56 both; presentation 92/92 both; app 147 run, 0 failed on API 26; on API 35 the only failure was the new service test (corrected, then 3/3) |
| Real device tests | 19/19 on API 35 (`VoiceServiceDeviceTest` 3, `VoiceDeviceTest` 5, `SpeechDeviceTest` 7, `AudioSinkDeviceTest` 4); `VoiceServiceDeviceTest` 3/3 on API 26 |
| `acceptance-phase15.ps1`, Wi-Fi and data off | API 35 24/24 (tile tapped from the shell, service type `0x80`, Stop from the notification, kill mid-session, headset and assist intents); API 26 22/22 |
| `acceptance-phase14.ps1` / `acceptance-phase13.ps1` on API 35 | 23/23 / 16/16 |
| First runs that failed (all fixed) | lint deprecation of the tile call; service type text; missing notification permission on Android 13+; channel still listed; no-speech limit before slow UI steps; tile needs the panel open; collapsed notification hides Stop |
| API 37 | Not run for this phase |

## Phase 14: Voice to agents and spoken replies (2026-11-15)

| Check | Result |
|---|---|
| `detekt`, `lintDebug`, `koverVerify`, `assembleDebug`, `assembleRelease`, `verify-manifest.ps1` | clean; R8 keeps `TtsCallback` unrenamed (mapping.txt) |
| Unit tests | 794 pass, 0 fail (new: `SpokenTextTest` 9, `SpeechPlayerTest` 7, `SpeakingSessionTest` 7, `LazySpeechSynthesizerTest` 2, `SpokenReplyTest` 5, `VoiceReducerTest` +3, `CommandSpokenReplyTest` 10, `SherpaTtsLayoutTest` 5, DataStore +3) |
| Konsist | audio focus only in `:app` (planted violation fails the rule, then removed) |
| Instrumented API 35 / API 26 | database 56/56 both; presentation 92/92 both (`VoiceSettingsTest` 4, `CommandBarVoiceTest` +1); app 144 run, 0 failed (24 / 33 skipped without models) |
| Real voice and speech model: `VoiceDeviceTest` 5, `SpeechDeviceTest` 7, `AudioSinkDeviceTest` 4 | 16/16 on API 26 (speech word error 0.056 and 0.042, real-time factor 0.06 to 0.13; voice memory 14 to 70 MB loaded and back to 14 MB; speaker cut 0 to 6 ms after Stop; 1 s tone finishes in 1.4 s; focus loss drops the rest of the answer; spoken request through the real speech model and the real supervisor answered and spoken) ; on API 35 see IMPLEMENTATION_STATUS (7 of 8 repeats, last change not re-run there) |
| `acceptance-phase14.ps1`, Wi-Fi and data off | 23/23 on API 35 and API 26 |
| `acceptance-phase13.ps1` (regression) | 16/16 on API 26 |
| First runs that failed (all fixed) | process crash from the lambda callback; Stop left the old answer playing; speaker silent when focus was refused; loop-back word error with "per cent"; synthetic-voice variation; API 26 scroll in the Voice card test; parallel installs |
| API 37 | Not run for this phase |

## Phase 13: Speech to text, push-to-talk (2026-11-15)

| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease`, `detekt`, `lintDebug`, `koverVerify`, `verify-manifest.ps1` (both variants) | clean; no INTERNET, SEND_SMS or QUERY_ALL_PACKAGES; RECORD_AUDIO added |
| Unit tests | 743 pass, 0 fail, 0 skipped (new: `IdleResourceTest` 7, `StreamingSpeechToTextTest` 7, `DictationSessionTest` 12, `VoiceResourceGuardTest` 3, `SherpaModelLayoutTest` 5, `SpeechPreconditionsTest` 3, `CommandVoiceTest` 8; one existing privacy test gained an assertion) |
| Instrumented API 35 | database 56/56, presentation 87/87 (incl. `CommandBarVoiceTest` 7), app 135 run, 0 failed, 26 skipped |
| Instrumented API 26 | database 56/56, presentation 87/87, app 134 run, 0 failed, 27 skipped |
| `SpeechDeviceTest`, real engine and model, API 35 and API 26 | 7/7: word error rate 0.056 and 0.042; real-time factor 0.05 to 0.15; native heap 6 to 9 MB, 110 MB loaded, 13 to 15 MB after unload; cancel 0 to 7 ms; changed model refused; no audio files; lead-ins 0, 0.25, 0.5, 1 s all recognised |
| `acceptance-phase13.ps1`, Wi-Fi and data off | 16/16 on API 35 and API 26: permission asked, listening, real emulator microphone (silence) ends with "I did not hear anything", Stop listening, microphone on Permissions as granted, privacy line, no audio file, no INTERNET |
| `acceptance-phase12.ps1` on API 35 | 11/11 (regression) |
| Release build | R8 keeps `com.k2fsa.sherpa.onnx.*` unrenamed (mapping.txt); not run on a device (L115) |
| First runs that failed (all fixed) | engine config without `modelType`; int8 encoder; greedy search; no silence before speech; API 28 call on API 26; endless flow; early gate check; zero-audio fixture; dialog title tapped; unscrolled rows |
| API 37 | Not run for this phase |

## Phase 12: Voice model assets (2026-11-15)

| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease`, `detekt`, `lintDebug`, `koverVerify`, `verify-manifest.ps1` (both variants) | clean; no INTERNET, SEND_SMS or QUERY_ALL_PACKAGES |
| Unit tests | 698 pass, 0 fail, 0 skipped (24 new: `HashingAndZipTest` 7, `VoiceAssetManifestTest` 3, `VoiceAssetManagementTest` 8, `VoiceModelsViewModelTest` 6) |
| Instrumented API 35 | database 56/56 (incl. `VoiceAssetStoreTest`, migration 6 to 7), presentation 80/80 (incl. `VoiceModelsScreenTest`), app 128 run, 0 failed, 19 skipped (no model) |
| Instrumented API 26 | database 56/56, presentation 80/80, app 128 run; 1 failure in the first run (`AccessibilityDeviceTest.disablingTheServiceMakesEveryToolReportPermissionRequired`, emulator flake class L39), the class passes 9/9 alone |
| Acceptance `acceptance-phase12.ps1` | 11/11 on API 35 and on API 26, Wi-Fi and data off |
| Tamper test | one appended byte is reported "has changed" (device test and acceptance) |
| Safe unzip | an entry that escapes the folder, too many entries and too many bytes are refused, nothing left behind |
| API 37 | Not run for this phase (the plan asked for API 35 and 26; API 37 stays the forward-compatibility smoke, run in Phase 16) |
| Notable | A poisoned build-cache entry made the app crash on the Dashboard until the KSP task was re-run (not a source defect; TROUBLESHOOTING) |

## Phase 11: Voice foundation (2026-11-15)

| Check | Result |
|---|---|
| `assembleDebug`, `detekt`, `lintDebug`, `koverVerify`, `verify-manifest.ps1` | clean; no INTERNET, SEND_SMS or QUERY_ALL_PACKAGES |
| Unit tests | 674 pass, 0 fail, 0 skipped (21 new: `VoiceReducerTest` 12, `VoiceLimitsTest` 2, `VoiceArchitectureTest` 7) |
| Planted violations | 6 of the 7 voice rules failed on a planted violation (network, Android in the runtime, approval resolver, engine outside its provider, microphone outside `:app`, voice imported by another layer); the 7th checks that sources exist. The plants were removed and the rules pass |
| First detekt run | 4 findings (reducer complexity 14, one magic number, two long lines), fixed in code |
| Research gate | sherpa-onnx Apache-2.0; official Maven artifact not found; v1.13.8 chosen (VOICE_MODELS.md) |
| Emulator | Not applicable (no audio or UI in this phase) |

## Phase 0 — Environment validation (2026-11-13)

| Check | Command / method | Result |
|---|---|---|
| JDK | `java -version` | Temurin 17.0.21 ✅ |
| `JAVA_HOME` / `ANDROID_HOME` | env | Both set ✅ |
| SDK platforms | `%ANDROID_HOME%\platforms` | android-34, 35, 36, 37.0 ✅ |
| Build tools | `%ANDROID_HOME%\build-tools` | 34.0.0, 35.0.0, 36.0.0 ✅ |
| cmdline-tools | `%ANDROID_HOME%\cmdline-tools` | latest ✅ |
| Emulator acceleration | `emulator -accel-check` | WHPX installed and usable ✅ |
| AVDs | `emulator -list-avds` | `Agent_API35` (8 GB RAM / 32 GB data), `Agent_API26` (2 GB / 8 GB), plus existing `Pixel_8_API37`, `Medium_Phone_API_37.0` ✅ |
| API 35 system image | `sdkmanager` | Installed (`google_apis;x86_64`) ✅ |
| API 26 system image | `sdkmanager` | Installed (`google_apis;x86_64`) ✅ |
| Gradle wrapper cache | `~/.gradle/wrapper/dists` | 9.3.1 complete; 9.6.0 was a partial download and is now complete ✅ |
| Host resources | CIM | 32 GB RAM, D: 261 GB free ✅ |

### Build and tests (2026-11-13)

| Check | Command | Result |
|---|---|---|
| Gradle | `./gradlew --version` | Gradle 9.6.0, Kotlin 2.3.21 (embedded), JVM 17.0.21 |
| Assemble | `./gradlew assembleDebug` | BUILD SUCCESSFUL |
| Static analysis | `./gradlew detekt lintDebug` | BUILD SUCCESSFUL, 0 findings |
| detekt gate proof | Temporary function with complexity 23 / deep nesting | Build FAILED with `CognitiveComplexMethod (23 > 10)` and `NestedBlockDepth`; file removed, build green again |
| Manifest check | `scripts/verify-manifest.ps1` | OK: no INTERNET / SEND_SMS / QUERY_ALL_PACKAGES |
| Unit tests | `./gradlew testDebugUnitTest` | 2/2 passed (`SanityTest`, Konsist `ArchitectureTest`) |
| Compose UI test | `connectedDebugAndroidTest` on `Agent_API35` | 1/1 passed (`Phase0ScreenTest`, 5.4 s) |

### Emulator results

| AVD | Install | Launch (`am start -W`) | Logcat FATAL | Screenshot |
|---|---|---|---|---|
| `Agent_API35` (primary) | Success | Status: ok, COLD, 6936 ms (first launch) | 0 | `build/test-artifacts/phase0-api35-launch.png`: title, subtitle and Local-only chip rendered |
| `Agent_API26` (minSdk smoke) | Success | Status: ok, 1300 ms | 0 | `phase0-api26-launch.png`: renders with fallback palette |
| `Pixel_8_API37` (forward compat) | Success | Status: ok, COLD, 4593 ms | 0 | `phase0-api37-launch.png` |

### Performance baselines (Phase 0, debug build, emulator, not representative of hardware)

| Metric | `Agent_API35` | `Agent_API26` |
|---|---|---|
| Cold start, `am start -W` TotalTime, median of 5 (3 on API 26) | **4970 ms** (runs: 4970, 5184, 5414, 4172, 3758) | **917 ms** (954, 917, 914) |
| App PSS after launch (`dumpsys meminfo`) | 68 446 KB | not measured |

The API 35 emulator is much slower at cold start than API 26 (software-rendered GPU, 8 GB VM, first-run dex). The numbers are an emulator-only baseline for regression comparison and are not device performance. Re-measure on the physical device.

### Library coordinates verified against Maven (2026-11-13)

| Item | Finding |
|---|---|
| AGP 9.5.1, Kotlin 2.4.21, Compose BOM 2026.09.00 (needs compileSdk 37), activity-compose 1.13.0, detekt 2.0.0-alpha.6 (`dev.detekt`), Konsist 0.18.1 | Used in the build and working |
| ADK for Kotlin | `com.google.adk:google-adk-kotlin-core-android:1.5.0`, `google-adk-kotlin-litertlm-android:1.5.0` (needs `litertlm-android` 0.16.1), `google-adk-kotlin-mlkit-android:1.5.0-beta` |
| Koog | `ai.koog:koog-agents-android:1.3.0`, `ai.koog:prompt-executor-litert-client:1.3.0-beta` (needs `litertlm-android` 0.11.0; beta) |
| LiteRT-LM | `com.google.ai.edge.litertlm:litertlm-android` latest 0.19.1 |
| ML Kit Prompt API | `com.google.mlkit:genai-prompt` 1.0.0-beta5 |
| **Risk** | ADK (0.16.1) and Koog (0.11.0) require different `litertlm` versions, so Gradle will unify them. Not resolved in a build yet. This is read from POMs only. Decide in Phase 6/7 (see ADR-008). |

---

## Phase 10: Complete application and hardening (2026-11-15) - FINAL TEST REPORT

### Build and static checks
| Check | Command | Result |
|---|---|---|
| Assemble | `./gradlew assembleDebug assembleRelease` | BUILD SUCCESSFUL (debug 92.6 MB, release/R8 67.9 MB) |
| Static analysis | `./gradlew detekt lintDebug` | 0 detekt findings, lint 0 errors (`NewApi` clean for minSdk 26 to targetSdk 35) |
| Manifest check | `scripts/verify-manifest.ps1` | OK: no `INTERNET`, `SEND_SMS`, `QUERY_ALL_PACKAGES` |
| Architecture rules | `ArchitectureTest`, `ObservabilityArchitectureTest` | 32 Konsist rules pass. The 2 new rules (screens only read logs; only the inference recorder writes model rows) were each proven by a planted violation that failed, then removed |
| Dependency graph | read from every `build.gradle.kts` | Acyclic; `:domain` knows only `:core:common`; tool modules never know each other; providers and frameworks know only `:ai:runtime` (docs/ARCHITECTURE.md section 18) |

### Unit tests: 653 pass, 0 fail (Phase 9: 625)
New: `LogsAndPrivacyTest` (10), `InferenceRecorderTest` (5), `PromptInjectionTest` (6), `StressTest` (5), `DestinationTest` (updated), 2 architecture rules. All earlier suites unchanged and green.

### Coverage (Kover, merged unit tests, `./gradlew koverVerify`, gate: 80 percent of lines per the plan)
| Module | Lines covered | Result |
|---|---|---|
| `:domain` | 85.8 % (464 of 541) | pass |
| `:execution` | 87.5 % (758 of 866) | pass |
| `:core:security` | 97.7 % (172 of 176) | pass |
| `:tools:registry` | 95.8 % (316 of 330) | pass |
| Together | 89.4 % | `koverVerify` passes |

(`:domain` alone is 3.9 % from its own tests, because its code is exercised by the other modules' tests; the merged report is the honest number.)

### Concurrency stress
- `StressTest`: a 32-node plan (the engine's maximum) 50 times (every run finishes, in dependency order, never more than the limit at once, and the limit is reached); eight plans at once on one engine; the five-writer shared counter ends at exactly 500 in 50 runs; a failure inside a large plan skips only its dependents. Virtual time makes these deterministic.
- **Repeat run:** the concurrency-heavy unit suites (`:core:common`, `:execution`, `:ai:runtime`, `:workflow`) were run **25 times in a row** with cleaned test tasks: 25 of 25 passed (`build/test-artifacts/phase10-repeat.log`). The plan asked for 50 iterations of the engine suite; the virtual-time stress covers 50 and the real-time suites 25.

### Security tests
Everything in SECURITY_MODEL section 8 re-ran green (unit, Room and device tests). New: `PromptInjectionTest` (a model talked round cannot call a tool it was not given, cannot reach any approving tool, is capped at its call limit, and the text of a tool result is never run as a call); every bypass, replay, expiry and escalation test fails closed.

### Instrumented tests
| Device | database | presentation | app |
|---|---|---|---|
| `Agent_API35` | 51/51 | 77/77 | 124 run, 0 failed (19 skipped: real-model tests with no model, script-driven methods) |
| `Agent_API26` | 51/51 | 77/77 | 124 run, 0 failed on the third full run (21 skipped). The first two full runs each had one different launch failure (`AppActionsDeviceTest`, then `NavigationTest.resumeRunsTheRealCapabilityProbes`, "no compose hierarchies"); each passed alone (3 of 3) and the next full run was clean. Same class as L39 |
| `Pixel_8_API37` | 51/51 | not run (Compose, L22) | 124 run, 3 failed: the known Compose `NavigationTest` cases (L22) |

New: `LogsPrivacyScreensTest` (5 Compose tests), two Room tests for log retention. The API 35 database count was 49 at the first run and 51 after the retention fix was re-run.

### Offline tests
Phase 10's script checks the Logs and Privacy screens with Wi-Fi and data off; the Phase 6 and 7 scripts (Gemma answering, the exit-gate multi-agent request) run with the network off; the manifest has no `INTERNET`, the installed app requests none (shown on the Privacy Dashboard), and a socket attempt is refused (Phase 6 device test).

### Emulator acceptance (API 35; `scripts/acceptance.ps1`, one script per phase)
| Phase | Result | Checks |
|---|---|---|
| 1 | pass | 10 |
| 2 | pass (after updating the script, below) | 9 |
| 3 | pass | 27 |
| 4 | pass | 10 |
| 5 | pass | 18 |
| 6 (real Gemma, network off) | pass | 21 |
| 7 (real Gemma) | pass (run alone) | 24 |
| 8 | pass (run alone) | 24 |
| 9 (includes a real restart of the phone image) | pass (run alone) | 31 |
| 10 (Logs and Privacy screens) | pass | 15 |

In the combined run Phases 1, 3, 4, 5 and 6 passed; 7 and 8 failed on leftover state from earlier phases (a Settings screen in front, the imported model wiped by an earlier phase) and passed alone; Phase 9's restart step lost the emulator (below). The combined script is therefore a convenience, not the evidence: see L99 and L100. Evidence: `build/test-artifacts/acceptance-phase*.log`, `solo-phase*.log`, `phase10-*.png`.

### Performance against the baselines (emulator, debug build, not phone numbers)
| Metric | Baseline (Phase 0) | Phase 10 | Change |
|---|---|---|---|
| Cold start, fresh install, API 35 | 4 970 ms (Phase 4 fresh install 3 257 ms) | 4 100 to 4 200 ms (Phase 9, same build) | -17 % against Phase 0; about +26 % against Phase 4 (see below) |
| Cold start after ahead-of-time compile | 1 217 ms (Phase 4) | 1 341 ms | +10 % |
| App memory at rest (PSS) | 68 MB | 123 MB fresh, **88 MB after compile** | +81 % fresh, +29 % compiled |
| Debug APK | 13.6 MB (Phase 4) | 92.6 MB | ADK, Koog and LiteRT-LM (L64) |

**Regressions above 20 percent, investigated.** Memory: `dumpsys meminfo` and `/proc/<pid>/smaps` showed 71 MB in "Unknown" (large anonymous mappings), with **no app native libraries mapped at all**; after `cmd package compile -m speed -f` the "Unknown" fell from 71 MB to 0.5 MB and the total from 123 to 88 MB. So the fresh-install figure is the runtime handling a 92 MB debug APK, not app data. The compiled 88 MB (+29 % on Phase 0) matches what was added since Phase 0 (a larger app image, Dalvik heap 8 MB, native heap 11 MB, ADK and Koog classes). Fresh-install start-up scales with the dex size for the same reason. Release builds are 68 MB. No code change was warranted; recorded as L98. Phone numbers remain unmeasured (L10, L43).

### Reviews (plan step 9)
| Review | Finding |
|---|---|
| Architecture boundaries | 32 Konsist rules pass; the graph is acyclic and as designed |
| Security | Section 8 re-run; injection fixtures added; no screen can write a log or approve a request |
| Data retention | **Defect found and fixed:** the structured log (`log_entries`) was never pruned, and Phase 10's model logging makes it grow with every request. It now ages out and is deleted with the Execution history tier (two Room tests). The audit log is still never pruned by design: L96, owner decision |
| Battery and memory | Phase 9 measurements stand; memory investigated above; battery needs a phone (L90) |
| Model lifecycle | Phase 6 and 9 behaviour re-run in the acceptance scripts (unload on idle, heat, low memory) |
| API 26 to 35 compatibility | Lint `NewApi` clean; instrumented runs on 26, 35 and 37 |
| Dependencies | `detekt` 2.0.0-alpha.6 is still the newest (T1); no forbidden telemetry or cloud dependency |

### Defects found by the hardening work (all fixed, each with a test)
- Logs were never pruned (above).
- `scripts/acceptance-phase2.ps1` still tested the pre-Phase-3 interface (a local approve dialog, a bare "OK"); updated to the Approval Centre and JSON results that Phase 3 introduced on purpose. Not a weakened check: the same flows, current behaviour.
- `scripts/acceptance.ps1` aborted on a child's stderr (fixed) and the restart step of Phase 9 assumed the emulator process survives `adb reboot` (it now starts the same AVD again if it does not).

### Not run
Everything on the physical-device checklist in KNOWN_LIMITATIONS (real thermal throttling, phone makers' battery rules, Doze on hardware, battery drain, Gemini Nano, a real messenger reply, hardware-backed Keystore, phone speed), a signed release build on a device, API 27 to 34.

---

## Phase 9: Background and resource management (2026-11-14)

### Build and static checks
| Check | Command | Result |
|---|---|---|
| Assemble | `./gradlew assembleDebug assembleRelease` | BUILD SUCCESSFUL (debug 92.7 MB, release/R8 67.9 MB) |
| Static analysis | `./gradlew detekt lintDebug` | 0 detekt findings, lint 0 errors |
| Manifest check | `scripts/verify-manifest.ps1` | OK: no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES` (new: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `RECEIVE_BOOT_COMPLETED`) |
| Architecture rules | `ArchitectureTest` | 30 rules pass (3 new: one limiter, no polling or loops in resource code, the foreground service is started only by its coordinator). Negative proof: a planted `Semaphore`, a planted `delay` and a planted `startForegroundService` each failed their rule; removing them passed |

### Unit tests: 625 pass, 0 fail
New: `PriorityGateTest` (9), `ResourcePolicyTest` (10, the whole table), `SchedulingTest` (9: plans at once follow the budget, priority order, scheduled plans held and released, `cancelAll`, governor, running plans follow the budget for new nodes only), `ModelResourceGuardTest` (5), Dashboard card text (4), restart setting, progress text (3), thermal mapping (2). Phase 5 scenarios A to E, the Phase 8 recovery tests and all earlier suites unchanged and green (the engine's node gate, the inference queue and the per-agent limiter now run on `PriorityGate`).

### Instrumented tests
| Device | database | presentation | app |
|---|---|---|---|
| `Agent_API35` | 49/49 | 73/73 | 124/124 (19 skipped: real-model tests with no model, and the script-driven methods) |
| `Agent_API26` | 49/49 | 73/73 | 124 run, 0 failed (21 skipped; the heat test needs Android 10) |
| `Pixel_8_API37` | 49/49 | not run (Compose, L22) | 121/124; the 3 failures are the known Compose `NavigationTest` cases (L22) |

`BackgroundDeviceTest` (13) drives the real operating system: heat (`cmd thermalservice override-status 3`), battery (`dumpsys battery unplug / set level`), memory pressure (`am send-trim-memory`), the service (`dumpsys activity services`, `dumpsys notification`), the Stop action, the three workers, unique and cancellable scheduling, and the boot receiver following the setting.

### Exit gate: compliant background execution and task recovery (`scripts/acceptance-phase9.ps1`, API 35)
31/31 checks, run on the final build. A: the Dashboard shows the resources card. B: severe heat shows on the card as "one agent at a time, no new model work, model not loaded" and clears when the phone cools; a low battery makes scheduled work wait and does not slow what a person asks for. C: a workflow under the foreground service (`isForeground=true`, type `0x40000000` special use, a notification that says "N task running"), the app sent to the background and the work going on, the service ending by itself when the work ends; then a long workflow held by the test runner while the real **Stop** button in the notification is pressed: run and step are recorded as CANCELLED, nothing is left running, the service ends. D: with the restart setting on, the app was killed with SIGKILL mid-run, **the emulator was restarted**, the system started the app with no screen, a worker kept it alive while the safe step ran again, and the step with the recorded action ran once in all and went to the person. E: a workflow scheduled with the system's scheduler ran to the end (3 of 3 steps) after the app process was killed and no screen was open; Android refused the foreground service for it ("not allowed due to mAllowStartForeground false"), the run completed anyway. F: Doze forced on and off (state IDLE, then released), the app was fine afterwards. Phase 8's script was re-run on the same build: all checks pass. Evidence: `build/test-artifacts/phase9-*.png`, `phase9-recovery-worker.log`, `phase9-scheduled.log`.

### Measurements (`scripts/measure-phase9.ps1`, API 35 emulator; not phone numbers)
| Measurement | Result |
|---|---|
| Cold start to the first screen, three runs | 4.2, 4.1, 4.1 s |
| App memory at rest (PSS) | 119 MB |
| App memory while a workflow runs under the service (PSS) | 125 MB |
| App memory after the work | 123 MB |
| Run tapped to foreground service present | 0.37 s |
| Service gone after the work ends | with the 20 s demo step, 20.6 s from the tap, so within a second of the end |
| Battery | Not measurable: the emulator has no battery model (L90). The design avoids cost where it can: no timers or polling, listeners that do nothing between events, work in the system's windows |
| Doze (`deviceidle force-idle`) | State went to IDLE; the app survived and showed the Dashboard; nothing needed to change |

### Defects found by the tests (all fixed)
- **Charging read wrong after an unplug** (status text lagged; now the plugged reading). Found by the low-battery device test.
- **The service crashed the app when stopped right after starting** (Android: "did not then call startForeground"). Found on API 37. The service now ends itself and nothing stops it from outside.
- **A service that ended while another plan had just started cancelled that plan.** Found by the API 35 regression run (a benchmark test was cancelled). Plans belong to the app; only Stop and the system's timeout cancel.
- **A scheduled workflow could be lost** when the process ended before WorkManager had stored the request (the test step now waits for it; in the app the request is stored long before).
- **The recovery worker could end early** when the app's own start-up recovery had already resumed the run; it now waits for any work that starts, so the process stays alive.
- **Test flake, not an app defect:** the Settings screen did not always open because a test process sent to the background may not start an activity; it is now started through the shell.

### Not run
Real thermal throttling, phone makers' battery rules ending the service or the app, Doze and App Standby on hardware, battery drain, reboot recovery on a physical phone (L90), Gemini Nano agents.

---

## Phase 8: Workflow, memory and recovery (2026-11-14)

### Build and static checks
| Check | Command | Result |
|---|---|---|
| Assemble | `./gradlew assembleDebug assembleRelease` | BUILD SUCCESSFUL (debug 92.4 MB, release/R8 67.8 MB) |
| Static analysis | `./gradlew detekt lintDebug` | 0 detekt findings, lint 0 errors |
| Manifest check | `scripts/verify-manifest.ps1` | OK: no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES` |
| Architecture rules | `ArchitectureTest` | 27 rules pass (3 new: workflow module isolation, memory written only through the writer, task status written only through the state machine). Negative proof: planted violations of each failed their rule, removing them passed |

### Unit tests: 578 pass, 0 fail
New and changed: `:workflow` 35 (compiler, conditions, run, cancel, approval checkpoint, recovery table, simulated process death with a separate scheduler, a run killed again during recovery, closing the last waiting step closes the run), `:execution` (state machine, guards, resume, memory writer/reader/retention), `:presentation` 77 (workflow and memory view models). Phase 5 scenarios A to E and all earlier suites unchanged and green.

### Instrumented tests
| Device | database | presentation | app |
|---|---|---|---|
| `Agent_API35` | 49/49 | 70/70 | 107/107 (includes 11 `WorkflowsDeviceTest` on real Room and the real engine, and the Phase 5 and 7 device scenarios) |
| `Agent_API26` | 49/49 | 70/70 | 107 run, 0 failed (16 skipped: no model on that device) |
| `Pixel_8_API37` | 49/49 | not run (Compose, L22) | 104/107; the 3 failures are the known Compose `NavigationTest` cases (L22) |

### Exit gate: a workflow survives process death (`scripts/acceptance-phase8.ps1`, API 35)
23/23 checks. The Recovery Demo (prepare, then a safe wait step in parallel with a step that performs a recorded action, then finish) was killed twice in two ways: (1) started with Run on the real screen and killed with `kill -9` (what the system does for memory); (2) started by an instrumented method whose end kills the process. After each, a new process ran recovery on its own at start-up and `RecoveryKillDeviceTest#verify` checked: the finished step ran once, the safe step ran again, the step with the recorded action ran **once in all** and was handed to the person (NEEDS_REVIEW), the audit log shows one execution and no duplicate attempt, the journal shows one completed call, the run is owned by the new process. The Workflow Manager then showed "Needs your review", the step states, and "Close it" cleared every review. Also checked on the real screens: the built-in workflows, creating a workflow through the form and running it to Finished, and the Shared Memory screen (remember, count, delete with a confirmation, decline, delete). Evidence: `build/test-artifacts/phase8-*.png`, `phase8-recovery-c2.log`, `phase8-recovery-c5.log`.

### Defects the tests found (all fixed)
- A retried or resumed step needed namespaced idempotency keys; they are now prefixed with the task id (ADR-037).
- The recovery decision was too lenient for a half-finished unrepeatable action; any call to such a tool now sends the task to review.
- A process killed again during recovery was recovered under the wrong owner; owner is now rewritten at every recovery (test: three processes).
- The "LONG_TERM 90" retention chip was clipped on a narrow screen (now a `FlowRow`).
- The workflow editor text fields moved the caret to the start while typing (state round-trips through a flow), so a typed name came out as "attery checkB". Each field now keeps its own caret.
- Closing the last waiting step on the review list left its run labelled "Needs your review"; the run is now closed with its last waiting step.
- Test and script fixes: the registry test expected 15 tools (the demo marker is the 16th); a conversation test assumed an empty history in a shared database; the acceptance script now retries `uiautomator` "null root node", scrolls to lines below the fold, and types one character at a time.

### Not run
OEM task killers, recovery timing and reboot recovery on a physical phone (L77, L85), Gemini Nano agents.

---

## Phase 7: Multi-agent AI integration (2026-11-14)

### Build and static checks
| Check | Command | Result |
|---|---|---|
| Assemble | `./gradlew assembleDebug assembleRelease` | BUILD SUCCESSFUL (debug 91.8 MB, release/R8 67.7 MB) |
| Static analysis | `./gradlew detekt lintDebug` | 0 detekt findings, lint 0 errors (a trust-all TLS manager warning inside ADK's `google-http-client`, L64) |
| Manifest check | `scripts/verify-manifest.ps1` (Debug and Release) | OK: no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES` |
| Architecture rules | `ArchitectureTest` | 24 rules pass. Negative proof: three planted violations (`java.net` in `:agents`, `android.os` in the ADK adapter, a Koog cloud-client import) each failed their rule; removing them passed |

### Unit tests: 494 pass, 0 fail
| Module | Tests | What |
|---|---|---|
| `:agents` | 68 | specialists (least privilege, denied tool, failed tool, no retry after an effect, concurrency limit), notification agent (data block, injected text cannot call a tool, approve / decline / expire, retry with a new key), automation agent (one action, approval, screen digest), planners (templates, model planner strictness, `JsonRepair`, readiness), supervisor (parallel plan, model fallback, no model, switched-off agent, invalid plan, partial failure), aggregator, settings (narrowing, clamping, write-through) |
| `:ai:runtime`, `:ai:framework-adk`, `:ai:framework-koog` | 46, 13, 13 | the 12-case adapter contract plus the call-cap case, run against the native loop, ADK and Koog |
| `:execution` | 46 | Phase 5 suites untouched, plus an agent switched off mid-plan, and the Monitor showing a step's summary |
| `:presentation` | 56 | Agent Management and command bar view models |
| others | unchanged | |

### Instrumented tests
| Device | database | presentation | app |
|---|---|---|---|
| `Agent_API35` (8 GB) | 35/35 | 55/55 | 94/94 (includes 7 `AgentsDeviceTest`, 7 `AgentsModelDeviceTest` with the real model) |
| `Agent_API26` (2 GB) | 35/35 | 55/55 | 94/94, 3 of 3 consecutive runs (model tests skipped: no model) |

API 37 (`Pixel_8_API37`, 4 GB, freshly wiped): database 35/35; app 91/94. Every real-service test passes, including the 7 agent device tests and the 7 real-model tests (exit-gate request 6.7 s, model planner 11/11 well-formed and 10/11 right in 72 s, load on demand 13.6 s). The 3 failures are the Compose `NavigationTest` cases, which cannot run on API 37 (Espresso fails on `InputManager.getInstance`, L22); the presentation tests are all Compose and cannot run there either

Real-model device tests on API 26: 7/7 pass (the exit-gate request took 62.5 s, a request after an unload 79 s because the model is loaded first, the model planner made 11/11 well-formed plans with 10/11 right in 473 s, a notification summary took 28 to 39 s on the native loop, 18 to 43 s on ADK and 13 to 48 s on Koog; this 2 GB emulator runs at about 2.5 tokens/s)

### Acceptance through the real screens (`scripts/acceptance-phase7.ps1`, API 35)
24/24: command bar answered by rules; a model-dependent request with no model refused with the reason; Agent Management switches an agent off (request names it) and on; Stop sends nothing; a reply waits in the Approval Centre, nothing is sent while it waits, and exactly the asked text arrives after approval; with the model imported and loaded and **Wi-Fi and mobile data off**, "Check my phone status and prepare a notification summary" completes with both agents reporting; the Phase 5 Engine Demo still passes. Screenshots: `phase7-exit-gate.png`, `phase7-approved.png`, `phase7-status.png`.

### Measurements (API 35 emulator, CPU only, Gemma 4 E2B; not phone numbers)
| Measurement | Result |
|---|---|
| Exit-gate request (device status in parallel with a notification summary) | 6.4 to 7.4 s |
| Model planner on 11 fixed prompts | before the fixes 4/11 well-formed; after a worked example and a bracket repair 11/11 well-formed, 10/11 chose the right agents, 69 to 76 s for all 11 |
| One notification-summary request, three runs per adapter | native 6.1, 6.2, 6.6 s; ADK 6.2, 6.2, 6.5 s; Koog 6.1, 6.9, 6.2 s; 3/3 each |
| A model-proposed `device.status` call through each adapter | reaches the pipeline once on native, ADK and Koog |
| Request after the model was unloaded (loaded again on demand) | 6.6 s |
| Automation agent on the Settings screen | read the screen, the model chose a control, the click went through the pipeline, one action, step succeeded |

### Defects the tests found
Listed in IMPLEMENTATION_STATUS (Phase 7, "Real defects found by testing"): release build with ADK, duplicate tool-call keys on retry, a retry after a tool call, stale agent settings, a process crash when an agent is switched off mid-plan, a screen that did not fit the window, planner JSON slips, notification access read as on after removal (Android 8), the window panning over the Back button.

---

## Phase 6: Local AI inference (2026-11-14)

### Build and static analysis
| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease`, `detekt`, `lint` on 18 modules | BUILD SUCCESSFUL, detekt 0 findings, lint 0 errors |
| detekt findings during the phase | about 20: line length, `ReturnCount` (5), `TooManyFunctions` (a Hilt module, split in two), `MagicNumber`. All fixed in code; no threshold changed |
| Layer rules (Konsist, 20 rules) | 6 new (one old rule replaced): agent frameworks unused; each model runtime only in its own provider module; no `java.net`/`android.net`/OkHttp/Ktor/Firebase under `:ai`; the runtime knows only the domain; providers know neither each other nor the tools; screens and the engine know nothing of `:ai`. **Negative proof:** a planted `import java.net.URL` in the runtime and a planted `import android.net.Uri` in a provider both failed the network rule; removing them passed all 20. The other planted imports (screens, app) could not even compile, because those modules do not depend on the model libraries: the compiler is a first layer and the rule a second |
| Manifest | **Found a defect**: `INTERNET` appeared in the merged manifest through `transport-backend-cct` (ML Kit's telemetry transport). Removed with `tools:node="remove"` (ADR-029). `verify-manifest.ps1` passes for Debug and Release. Still no `SEND_SMS`, `QUERY_ALL_PACKAGES` |
| Offline, behaviour not paperwork | On the device the installed app's requested permissions exclude `INTERNET`, and opening a socket fails with EPERM |

### Unit tests (JVM, virtual time): 372 passed, 0 failed (45 new)
| Area | Tests | What they prove |
|---|---|---|
| Router | 4 | Preference order wins; an unavailable provider is skipped; with nothing available the reasons are returned and nothing else is tried; a provider outside the preference list (for example a cloud one) is never chosen |
| Context window | 4 | A request that fits is untouched; oldest turns are dropped first and the newest kept; an oversize system prompt or tool list is refused |
| Scheduler | 4 | One permit means one request at a time; interactive requests overtake waiting background ones; a cancelled waiter leaves the queue and nobody loses a turn; a failing request still releases its permit |
| Model manager | 5 | Loading a second model unloads the first first; a failed load leaves nothing loaded; an unknown model is refused; an idle model is unloaded after the timeout and use restarts the countdown; unload waits for a running reply |
| Codec | 4 | Plain text is a reply; a fenced tool call parses; broken JSON, an unknown tool, a missing name, bad arguments are all Malformed; the tool list is described in the prompt |
| Tool loop | 9 | A call runs through the invoker and the model sees the result; a call needing approval stops the loop and nothing repeats; denied and failed calls are reported to the model; malformed JSON gets one repair then succeeds; a second bad reply ends the loop with nothing executed; a model that never stops calling tools is cut off at the round limit; idempotency keys are derived per call |
| Gateway | 3 | No loaded model gives Unavailable with the reason and the provider is never called; a slow model times out with the right error; a request that can never fit is refused before reaching the provider |
| `:presentation` | 7 | Models view model: list and loaded state, load reports timing, a second action while busy is ignored, answers show timing, failures show the reason, a blank prompt is not sent, importing adds to the list |
| `:app` Konsist | +5 | See above |

### Instrumented tests (emulator)
| Module | API 35 | API 26 (2 GB RAM) | API 37 |
|---|---|---|---|
| `:core:database` (Log 4, Migration 4, SecurityStores 11, StateStores 12) | 31/31 | 31/31 | 31/31 |
| `:presentation` (Screens 7, ToolTesting 10, Approvals 10, StateLab 4, EngineScreens 6, **ModelsScreen 6**) | 43/43 | 43/43 | not runnable (L22) |
| `:app` (earlier classes 59, **InferenceDeviceTest 11, ModelImporterDeviceTest 4, ModelInferenceDeviceTest 6**) | 80/80 | 77/77 in 3 of 4 full runs (L39) | subset 41/41 |

What the new device tests prove on the real Hilt graph and the real database:
- **InferenceDeviceTest (11):** Gemini Nano reports its real availability without crashing, and is Unavailable on the emulator; the capability mirrors it; the local-runtime capability matches the device ABI; model metadata round-trips through Room; asking with no model loaded says why instead of guessing; **a model-proposed read-only call runs through the pipeline and is audited as EXECUTED under the model principal; a tool outside the model's allow-list is refused by the pipeline even when the model was wrongly told about it (audit NOT_ALLOWED); a risky proposal is never executed without a human decision**; the model is told only about the tools it may use; the installed app requests no network permission and the OS refuses a socket (EPERM); refreshing all capabilities takes 6 ms, so the inference probes did not slow any tool call.
- **ModelImporterDeviceTest (4):** a picked file is copied into the private folder with its true SHA-256; a non-`.litertlm` file is refused; an unreadable source fails cleanly; a folder scan finds only new model files.
- **ModelInferenceDeviceTest (6), with a real model:** load, answer, unload and memory comes back; answer with Wi-Fi and mobile data switched off; cancel a running reply; two requests at once run one after the other; a longer answer gives a steady-state speed; a real model proposes `device.status`, the call goes through the pipeline and the model answers from its result. The tests skip, never fake, when no model file is present; the acceptance script fails if the model is missing.

### Emulator acceptance (`scripts/acceptance-phase6.ps1`, real screens, real model): 21/21 on API 35 and 21/21 on API 26
| # | Check | Result |
|---|---|---|
| Setup | Host SHA-256 of the model computed | PASS |
| A1, A2 | Nothing loaded, nothing imported yet | PASS |
| B1 to B4 | Folder import finishes, exactly one model, its card is shown, **the SHA-256 shown equals the one computed on the host** | PASS |
| C1 | The model loads (4.3 s API 35, 8.9 s API 26) | PASS |
| D1 to D3 | **With Wi-Fi and mobile data off**, the model answers; timing and speed shown; the answer ("pong") is on screen | PASS |
| E1 to E4 | Unload works; asking again says "litert-lm: No LiteRT-LM model is loaded" and names gemini-nano as unavailable (no fallback exists) | PASS |
| F1, F2 | The imported model survives a restart, but is not loaded | PASS |
| G1, G2 | Delete removes the entry and the file | PASS |
| H1, H2 | Phase 5 regression: Engine Demo opens and scenario B passes | PASS |

Screenshots (build/test-artifacts): `phase6-imported.png`, `phase6-answer.png`, `phase6-unavailable.png`.

### Inference baseline (Gemma 4 E2B, int4, 2.6 GB, LiteRT-LM 0.19.1, CPU backend; emulators on an i5-10400F, **not a phone**)
| Measurement | API 35 (8 GB) | API 26 (2 GB) | API 37 (4 GB) |
|---|---|---|---|
| Model load, first time (second load, cache warm) | 4.1 s (0.5 s) | 10.1 s (1.6 s) | 6.4 s |
| One-word answer, end to end | 1.1 s | 7.4 s (6.6 s) | 1.4 s |
| Longer answer (about 120 words): time and speed (estimate, characters / 3.5) | 19.2 s, 10.9 tokens/s | 82.5 s, 2.5 tokens/s | 21.2 s, 9.9 tokens/s |
| Answer with Wi-Fi and data off | 1.2 s | 6.0 s | 1.4 s |
| Cancel a running reply | 23 to 68 ms | 693 ms | 96 ms |
| App memory (PSS): before, after load, while answering, after unload | 117, 646, 1,489, 214 MB | 75, 935, 1,033, 489 MB | 141, 658, 1,495, 181 MB |
| Capability refresh with the new probes | 6 ms | not measured | not measured |
The 2 GB emulator can load and run the 2.6 GB model (the file is memory-mapped), but slowly. Phone speed and thermal behaviour are not measured (no device).

### Reliability notes (honest account)
- API 35 full `:app` runs: two early runs failed on the Phase 3 test described in IMPLEMENTATION_STATUS (racy wait condition, fixed); after the fix 4 of 4 runs passed (3 + the final one).
- API 26 full `:app` runs: 4 runs, 3 passed 77/77, 1 had one failure whose test name was not captured. This is the same flakiness family as L39 and the failure rate is lower than in Phase 5 (4 of 6); the cause is still unproven.
- Windows temp-jar lock (T6) hit twice; the documented fix worked.

---

## Phase 5: Agent execution engine with mock agents (2026-11-14)

### Build and static analysis
| Check | Result |
|---|---|
| `assembleDebug`, `detekt`, `lint` on 15 modules | BUILD SUCCESSFUL, detekt 0 findings, lint 0 errors |
| detekt findings during the phase | about 40, all structural or style: line length, `TooManyFunctions` (twice), `ReturnCount`, `SwallowedException`, `MagicNumber`. All fixed in code (extracted functions, named constants, theme colours); no threshold changed |
| Layer rules (Konsist, 15 rules) | 2 new. **Negative proof:** a planted file in the engine that imported a scripted agent and an ML Kit class failed both new rules; removing it made all 15 pass. The proof also exposed that the build cache could answer the architecture tests without re-reading changed sources; fixed (T8), then re-proven |
| Manifest | Still no `INTERNET`, `SEND_SMS`, `QUERY_ALL_PACKAGES`, `CAMERA`. No permission added |
| No model code | A Konsist rule fails the build on any import from `com.google.ai.edge`, `com.google.mlkit`, `com.google.adk` or `ai.koog` |

### Unit tests (JVM, virtual time): 327 passed, 0 failed (28 new)
| Area | Tests | What they prove |
|---|---|---|
| Scenario A parallel | 1 | 3 x 1 s agents finish at exactly 1,000 ms of virtual time, intervals overlap, peak concurrency 3, three outputs |
| Scenario B chain | 1 | Each step receives exactly its predecessor's structured output and nothing else; result `start-a-b-c`; never two at once |
| Scenario C hybrid | 1 | Merge gets both branches in dependency order and starts only after both end; the side branch overlaps the first |
| Scenario D failure isolation | 1 | Failed node does not cancel siblings, only its dependent is SKIPPED, plan is PARTIAL_SUCCESS |
| Scenario E shared state | 1 | 5 writers x 100 = exactly 500 at version 500 |
| Behaviour | 14 | Cancel marks every node CANCELLED in the monitor and in stored tasks (virtual time 100 ms, no later); node timeout at exactly 2,000 ms and dependents SKIPPED; plan timeout marks everything TIMED_OUT at 1,000 ms; self-delegation stopped as a loop; delegation deeper than 3 refused (depths 0 to 3 recorded); child tasks carry `parentTaskId` and depth; 10 nodes with cap 4 never exceed 4 (and take 300 ms); priority decides who gets a free permit; retryable failure retried to success (3 attempts); non-retryable not retried; **a node that attempted a tool unsafe to repeat is never retried (the tool was called once)**; a node that only read an idempotent tool is retried; output missing a required key fails before dependents start; invalid plans (cycle, unknown agent, unknown dependency, missing capability, duplicate id, too many nodes) rejected with the agent never started and no event written; stored task rows and events carry identifiers only (a secret parameter never appears in an event) |
| `:presentation` | 6 new (40 total) | Engine Demo view model (report shown, second tap ignored while running, cancel says so, labels), Monitor view model follows the engine, Monitor text helpers |
| `:app` Konsist | 2 new (22 total) | See above |

### Instrumented tests (emulator)
| Module | API 35 | API 26 | API 37 |
|---|---|---|---|
| `:app` (Navigation, Accessibility 9, AppActions 9, Notifications 9, SystemControl 6, Pipeline 11, **Engine 9, EngineBenchmark 3**) | 59/59 | see below | engine + pipeline subset 23/23 |
| `:core:database` (Log 4, Migration 3, SecurityStores 11, StateStores 12) | 30/30 | 30/30 | 30/30 |
| `:presentation` (Screens 7, ToolTesting 10, Approvals 10, StateLab 4, **EngineScreens 6**) | 37/37 | 37/37 | not runnable (L22) |

What **EngineDeviceTest** proves on the real Hilt graph, real Room (tasks and events, goals encrypted with the real Keystore) and real time: scenarios A to E and W pass through the real engine (A in under 5 s; overlap proven by the probe, not by the clock alone); a run is persisted as task rows readable afterwards; cancelling a real run cancels every step and persists CANCELLED; a hanging step times out in real time (1.5 s to 6.5 s window) and its dependent is skipped.

### API 26 reliability (honest account)
Full `:app` runs on the API 26 emulator this phase: 6 runs, 2 passed, 4 failed with exactly one failure each, from the two known cold-emulator timeouts (`AccessibilityDeviceTest` waiting for Settings; `NavigationTest` launching the activity, L39). The same classes pass alone (3 of 3). With the two engine test classes excluded the full run still failed 1 of 2, so Phase 5 did not cause it. Every engine, state and pipeline test passed in every API 26 run.

### Emulator acceptance (`scripts/acceptance-phase5.ps1`, real screens): 18/18 on API 35 and 18/18 on API 26
| # | Check | API 35 | API 26 |
|---|---|---|---|
| A1 | Monitor says nothing has run yet | PASS | PASS |
| B1 to B5 | Scenarios A, B, C, D, E each report PASSED on the Engine Demo | PASS (A 1.29 s, B 0.16 s, C 0.53 s, D 0.40 s, E 6.6 s) | PASS (A 1.22 s, B 0.17 s, C 0.58 s, D 0.43 s, E 9.0 s) |
| C1 to C3 | Mid-run snapshot of the Monitor: plan Running, a step RUNNING, a later step PENDING | PASS (screenshot: 3 SUCCEEDED, 1 RUNNING, 1 PENDING) | PASS |
| C4, C5 | Monitor ends Finished: SUCCESS, steps show what they waited for | PASS | PASS |
| D1 to D4 | Cancel mid-run: demo says cancelled, Monitor Finished: CANCELLED, unfinished steps CANCELLED, nothing RUNNING | PASS | PASS |
| E1, E2 | App in front, Phase 3 pipeline regression | PASS | PASS |

Screenshots (build/test-artifacts): `phase5-scenarios.png`, `phase5-monitor-midrun.png`, `phase5-monitor-done.png`, `phase5-monitor-cancelled.png`.

### Benchmarks (baseline; emulators, software Keystore, not a phone)
| Measurement | API 35 | API 26 | API 37 |
|---|---|---|---|
| Engine cost per step (10 zero-length steps, cap 4, tasks and events written to real Room), median of 5 | 13.3 ms | 24.9 ms | 13.1 ms |
| Parallel: 3 x 1,000 ms steps together | 1,046 ms | 1,091 ms | 1,065 ms |
| The same steps one after another | 3,048 ms | 3,106 ms | 3,062 ms |
| Cancel: three hanging steps stopped and recorded | 31 ms | 140 ms | 23 ms |
Real-time scheduling latency on a physical phone is not measured (no device).

## Phase 4: Local data and shared state (2026-11-13)

### Build and static analysis
| Check | Result |
|---|---|
| `assembleDebug`, `detekt`, `lint` on 15 modules | BUILD SUCCESSFUL, detekt 0 findings, lint 0 errors |
| detekt findings during the phase | 7 (all `MaxLineLength`), fixed by wrapping; no threshold changed |
| Layer rules (Konsist, 13 rules) | 1 new: `:execution` imports nothing from database, datastore, platform, tools, presentation or Room. Scanned-module list now includes `execution` |

### Unit tests (JVM): 299 passed, 0 failed (31 new)
| Module | Tests | Highlights |
|---|---|---|
| `:execution` | 24 | CAS: stale version is a conflict carrying the current entry, `expectedVersion=0` means must-not-exist, 16 concurrent creators have exactly one winner; 10 x 100 concurrent increments lose nothing; with the default bound the counter equals the number of reported successes (never more, never fewer); live state updated only after commit and never goes backwards; events ordered by sequence, identifiers only; scope isolation (plan A cannot read plan B, Global is read-only unless granted); State Lab report consistency |
| `:presentation` | 34 (6 new) | State Lab view model: typed numbers forwarded, a typo explained and nothing runs, a refused run shows its reason, saved result read from live state (survives restart), inconsistent run reported as such |
| `:app` | 20 (1 new) | Konsist `:execution` rule |

### Instrumented tests (emulator)
| Module | API 35 | API 26 | API 37 |
|---|---|---|---|
| `:app` (Navigation, Accessibility 9, AppActions 9, Notifications 9, SystemControl 6, Pipeline 11) | 47/47 | 47/47 on the final run | not rerun (no Phase 4 change to real services) |
| `:core:database` (Log 4, Migration 3, SecurityStores 11, **StateStores 12**) | 30/30 | 30/30 | not rerun |
| `:presentation` (Screens 7, ToolTesting 10, Approvals 10, **StateLab 4**) | 31/31 | 31/31 after the `ScreensTest` fix | not runnable (L22) |

What **StateStores** prove on a real Room database with the real Android Keystore cipher: 10 writers x 100 increments lose nothing (1,000), the default bound gives counter = reported successes, 16 creators have one winner, stale versions conflict, values are ciphertext in the file and cannot be moved to another key (AAD), scope isolation, a failure mid-transaction leaves no partial rows, tasks and artifacts round-trip encrypted, artifacts die with their task, event order is kept, an unknown event type from a newer version is skipped, and **the live view is rebuilt from the database after the database is closed and reopened** (process death).

### Flaky runs seen and what they were (nothing was weakened)
| Run | Failure | Finding |
|---|---|---|
| API 35, one of four full `:app` runs | `PipelineDeviceTest.withoutNotificationAccess...` | Passed 3 of 3 alone and 2 of 2 in two further full runs. Not reproduced; recorded as a one-off (L39) |
| API 26, first full run | `AccessibilityDeviceTest` timed out waiting for Settings to load; `NavigationTest` could not launch within 45 s | Both passed alone and in two later full runs on the same emulator. Cold, loaded emulator (L39) |
| API 26 | `ScreensTest.dashboardShowsLocalOnlyCapabilitiesAndBattery` | **Real, deterministic**: see IMPLEMENTATION_STATUS, fixed in the test by scrolling to the asserted row |

### Emulator acceptance (`scripts/acceptance-phase4.ps1`, real State Lab screen, API 35): 11/11
| # | Check | Result |
|---|---|---|
| A1 | Fresh install shows "No run saved yet." | PASS |
| A2, A3 | 10 agents x 100 increments: "Expected 1000, stored 1000", consistent | PASS (0 given up, 634 lost races retried, 11.0 s) |
| B1 | 20 agents x 25 increments: 500 stored | PASS |
| C1, C2 | Writers = 0: no crash, previous saved result untouched | PASS |
| D1, D2 | `am kill` + `force-stop`, relaunch: the saved run is rebuilt from the database | PASS |
| E1 | Database file contains `v1:` ciphertext tokens | PASS |
| F1 | Phase 3 regression: Device status runs through the pipeline | PASS |

**API 26 acceptance: 11/11 pass** (same script). Check F (the Phase 3 regression) was changed after the API 35 run to scroll in short, slow steps, because the shared fast-fling helper carried the dashboard list past "Tool Testing" on API 26 (a script problem, not an app problem). The whole script was rerun on API 35 afterwards with the final navigation: 11/11 pass.

### Honest measurements (API 35 emulator, software-backed Keystore, not a phone)
| Measurement | Value |
|---|---|
| State Lab 10 x 100, same key, 10-way contention | 11.0 s for 1,000 updates, about 11 ms per update including every retry (634 lost races) |
| Same run before caching the Keystore key | 18.3 s (207 given up), then 11.9 s (76 given up) |
| DB latency baseline (p95) on a physical phone | **Not measured** (no device; see Physical-device validation). The numbers above are an emulator-only upper-bound sample, not a p95 |

## Phase 3: Tool registry and security (2026-11-13)

### Build and static analysis
| Check | Result |
|---|---|
| `assembleDebug`, `assembleRelease` (R8), `detekt`, `lint` on 14 modules | BUILD SUCCESSFUL, detekt 0 findings, lint 0 errors |
| detekt findings during the phase | 19 in total: 14 line length, 1 `TooManyFunctions` (Hilt module), 1 cognitive complexity (approval card, 12), 1 cyclomatic complexity (command mapper, 16), 1 file-name rule, 1 `ReturnCount`. All fixed in code by splitting functions; no threshold changed |
| Manifest | Still no `INTERNET`, `SEND_SMS`, `QUERY_ALL_PACKAGES`, `CAMERA`. No new permission was added in this phase |
| Layer rules (Konsist, 12 rules) | 5 new. **Negative proof:** a planted file that referenced `ApprovalResolver`, called `.execute(`, imported a tool facade from a screen made 4 of the new rules fail; removing it made all 12 pass |

### Unit tests (JVM): 268 passed, 0 failed (111 new)
| Module | Tests | Highlights |
|---|---|---|
| `:core:security` | 42 (36 new) | Risk floors from side effect and sensitive words; policy order, user rules can only tighten and cannot unlock a critical action; AES-GCM round trip, fresh IV, wrong key / wrong context / altered token / garbage all fail without throwing; canonical JSON ignores key order and number type; digest binds tool name and arguments; approvals: encrypted at rest, deduplicated, single use, expiry (virtual time), wrong nonce, wrong tool or arguments, 8 concurrent consumes have one winner, restart expires everything, lost key fails closed |
| `:tools:registry` | 36 | Duplicate tool names rejected, `forAccess` filtering, schema snapshot, validator (missing, unknown, wrong type, range, length, pattern, choice, strict coercion), every error maps to one result code, **pipeline**: invalid arguments never reach the tool, tool outside the allowed set, missing capability, HIGH waits for approval, approved call runs once and the grant cannot be reused, grant for other arguments / expired / forged id / never approved rejected, CRITICAL denied before any approval is requested (even with a grant), run-time approval round trip, duplicate idempotency key, timeout, tool that throws, audit never contains arguments, a failing audit store becomes a failure result |
| `:tools:accessibility` / `appactions` / `notifications` / `systemcontrol` | 8 / 7 / 7 / 6 new | Each wrapper: arguments, risk and capabilities, approval flag passed through unchanged, error mapping, self-description for the approval prompt |
| `:presentation` | 28 (6 new) | Every command maps to its tool and arguments, typed numbers forwarded as text, blank optional fields omitted, parked call follows the approval status, approved retry reuses the key and spends the grant once, cancel never runs it, Approval Centre view model (state, nonce forwarded, refused decision explained), countdown text |
| `:app` | 19 (5 new) | Konsist rules |

### Instrumented tests (emulator)
| Module | API 35 | API 26 | API 37 |
|---|---|---|---|
| `:app` (Navigation 3, Accessibility 9, AppActions 9, Notifications 9, SystemControl 6, **Pipeline 11**) | 47/47 | 47 run, 1 skipped | 44 run (no Compose), 1 skipped |
| `:core:database` (Log 4, **Migration 1, SecurityStores 11**) | 16/16 | 16/16 | 16/16 |
| `:presentation` (Screens 7, ToolTesting 10, **Approvals 10**) | 27/27 | 27/27 | not runnable (L22) |

The skipped test is the Android 15-only notification redaction check (it skips with a stated reason on other versions). One Compose test failed on the first run (the clipped Cancel button, see IMPLEMENTATION_STATUS); it passes after the fix.

What the **Pipeline** device tests prove on the real Hilt graph, Room database, Android Keystore, real accessibility and notification services:
- A low-risk tool runs and leaves an audit row; invalid arguments are rejected first; an unregistered tool is denied.
- Without notification access the call stops at the permission check.
- `notifications.reply`: parked as AwaitingApproval, nothing is sent; the request shows exactly the text to be sent; a forged nonce cannot approve it; after approval the reply reaches the notification's own action **exactly once**; a second call with the same grant is denied and nothing is sent again; the audit rows read requested, executed, rejected.
- A grant for different arguments is rejected; a restart (`expireAllPending`) expires what was waiting; the same call key never executes twice.
- A click on "Pay now" is denied by policy and no approval is requested.
- The Keystore key encrypts, survives a new provider instance, and a wrong context fails to decrypt. The key protection level (hardware or software) is read through `KeystoreSecretKeyProvider.protection()`.

The Room tests run the real SQL: 16 concurrent consumes of one approval have exactly one winner; 16 concurrent journal starts of one key have exactly one winner; expiry is enforced in SQL; approval text in the database file is ciphertext; the audit DAO has no update or delete method; the version 1 log row survives the 1 to 2 migration.

### Emulator acceptance through the real UI (`scripts/acceptance-phase3.ps1`, API 35): 29/29
| Group | Checks |
|---|---|
| A. Low/medium risk through the pipeline | Device status, set volume ok, out-of-range volume rejected with `INVALID_ARGS`, flashlight returns a result, Wi-Fi panel opens |
| B. Approval round trip (web search, "ask each time") | Parks in "Needs your approval", browser not opened before approval, request listed with the query, Deny removes it, a new attempt asks again, Approve then Run approved action hands the query to another app once |
| C. Critical | "Pay now" denied by policy, no approval request created |
| D. Audit | Policy denied, approval requested and invalid arguments are listed; History shows denied and consumed |
| E. Notification | A heads-up notification announces the request, has no Approve button, and opens the Approval Centre |
| F. Secure window | The Approval Centre window has `FLAG_SECURE` (a screenshot of it is solid black) |
| G, H. Phase 2 regression | Read screen across apps; a posted notification is read with its real text |

### Release build smoke
The R8-minified release APK (2.0 MB), signed with the debug key and installed on API 35: Tool Testing device status works; a web-search request is parked, stored encrypted and listed readable in the Approval Centre; Deny works; 0 fatal exceptions.

### Baselines (API 35 emulator, debug build)
| Metric | Value | Notes |
|---|---|---|
| Cold start, fresh install (not yet compiled by ART) | median 3 257 ms (5 runs, 3.1 to 3.3 s) | Mostly JIT warm-up of a just-installed app |
| Cold start after `cmd package compile -m speed` | median 1 217 ms | The steady-state number. Phase 1 and 2 figures (5 583 ms, 1 713 ms) were taken in different emulator and ART states and cannot be compared with these; this is not claimed as an improvement |
| `AgentApplication` startup work | Approval expiry now runs on the background scope through `dagger.Lazy` | Changed as a precaution; the measured startup did not change, so the extra time is not from it |
| PSS after launch | 75 119 KB | Phase 2: 72 541 KB (+3.5%) |
| APK size | debug 13.6 MB (Phase 2: 13.3), release unsigned minified 2.0 MB | |

## Phase 2: Native Android toolkit (2026-11-13)

### Build and static analysis
| Check | Result |
|---|---|
| `assembleDebug`, `detekt`, `lintDebug` on 13 modules | BUILD SUCCESSFUL, detekt 0 findings, lint 0 errors |
| detekt first run | About 50 findings (mostly line length), one real structural one (screen file with 12 functions, limit 11), one `ReturnCount`. All fixed in code; no threshold changed |
| Lint first run | 3 real errors: version-gated APIs were not recognised as guarded because lint could not see through `Sdk.atLeast()`. Fixed with `@ChecksSdkIntAtLeast` |
| Manifest | Still no `INTERNET` / `SEND_SMS` / `QUERY_ALL_PACKAGES` (added `ACCESS_WIFI_STATE`, `SET_ALARM`) |
| Layer rules | Konsist: tool modules never import each other, never touch persistence or the UI layer. (A violation is already impossible at compile time because the Gradle module graph forbids it; the Konsist rules are a second guard.) |

### Unit tests (JVM): 157 passed, 0 failed
| Module | Tests | Highlights |
|---|---|---|
| `:core:security` | 6 | Lexicon: sensitive vs critical, whole-word matching, no false positives for "Resend"/"Sender info" |
| `:tools:accessibility` | 30 | Matcher precedence and ambiguity, serializer (masking, limits, flags), facade safety (own app blocked, sensitive needs approval, financial blocked even when approved, spec wrapper cannot bypass approval) |
| `:tools:appactions` | 20 | App resolution tiers, phone/alarm/message/query validation, search policy gating (disabled / ask / allowed) |
| `:tools:notifications` | 18 | 50-entry buffer incl. 100 and 200 concurrent posts, JSON fields, reply approval, expired action, hidden-content flag |
| `:tools:systemcontrol` | 15 | Volume conversion edge cases for 0-15 and 1-7 ranges, status JSON, panel mapping, graceful failures |
| `:presentation` | 22 | Command runner routing, approval flow, delay, bad numbers |
| `:core:common` | 19, `:domain` 3, `:core:platform` 7, `:core:datastore` 3, `:app` 14 | Includes new `ConnectedService`, `andThen`, battery health and architecture rules |

### Instrumented tests on `Agent_API35` (real services, real Settings app): 55 passed, 0 failed, 0 skipped
| Suite | Tests | What it proves on the real device |
|---|---|---|
| `AccessibilityDeviceTest` | 9 | Reads the real Settings tree within the 300-node limit; clicks "Network & internet" and the page changes; ambiguous query `e` is rejected and does nothing; unknown element reported; scrolling a long list and refusal at the top; BACK/HOME/RECENTS; types into the real search field; own app's screens are blocked; disabling the service gives `PermissionRequired` |
| `NotificationsDeviceTest` | 9 | Posted notification captured with all fields; package filter; `ea_` channel excluded; reply needs approval and is delivered through the notification's own RemoteInput action only after approval; dismiss removes it; expired PendingIntent reported (not retried); missing notification reported; hidden content flagged when Android redacts it; no access gives `PermissionRequired` |
| `AppActionsDeviceTest` | 9 | SMS intent is `ACTION_SENDTO smsto:` with no send extras; alarm extras and `EXTRA_SKIP_UI=false`; web-search intent carries only the query; Settings app found through manifest `<queries>`; opening by name brings Settings to front; alarm and SMS composer open another app, nothing sent; search follows the policy |
| `SystemControlDeviceTest` | 6 | Real battery/volume/network/model values; setting MUSIC volume changes the real stream and is restored; invalid arguments never touch the device; flashlight succeeds or fails gracefully; all five Settings panels open |
| `NavigationTest` 3, `ScreensTest` 7, `ToolTestingScreenTest` 8, `LogDaoTest` 4 | 22 | Compose UI and database (Tool Testing: dispatch, settings shortcuts, switch, approval dialog, result stays visible while controls scroll) |

### Emulator acceptance through the real UI (`scripts/acceptance-phase2.ps1`, API 35): 10/10
Device status, volume, flashlight, Wi-Fi panel; the web-search approval dialog (appears, Cancel does nothing, Approve hands the query to another app); a posted notification read with its real text and not flagged hidden; the accessibility "Read screen" run while the Settings app was in front. Screenshots: `build/test-artifacts/phase2-*.png`.

### Compatibility
| AVD | Result |
|---|---|
| `Agent_API26` (minSdk) | Real-service tests 36/36, Compose 15/15, database 4/4. Needed three real fixes: no `cmd notification` on Android 8, a Bluetooth settings page missing from that image (graceful `Unavailable`), and the scroll-target choice |
| `Pixel_8_API37` | Real-service tests 33/33. Compose tests cannot run: `NoSuchMethodException: InputManager.getInstance` inside Espresso (library not yet compatible with Android 17). On this build the platform did not redact reply notifications, unlike API 35 |
| AppFunctions (API 37) | `AppFunctionManager` service exists; `EXECUTE_APP_FUNCTIONS` has protection level `internal\|privileged` and no functions are registered on the image. Not available to a sideloaded app |

### Performance baseline (debug, `Agent_API35`)
| Metric | Phase 1 | Phase 2 | Note |
|---|---|---|---|
| Cold start median of 5 | 5583 ms | 1713 ms | Not an improvement: the Phase 1 runs were taken right after emulator boot. Emulator state dominates, so only same-state comparisons are meaningful |
| PSS after launch | 71 453 KB | 72 541 KB | +1.5 % |
| Debug APK | 13.2 MB | 13.3 MB | |

### Failures during the phase and resolutions
| Failure | Cause | Resolution |
|---|---|---|
| All notification tests (API 35) | Android 15 redacts reply-capable notifications for untrusted listeners | Real finding: added `contentHidden` detection, documented the app-op, tests set it explicitly |
| `ActionInputValidatorTest` | Validator rejected `(555) 123 4567` | Replaced with "phone characters only, 3 to 15 digits" and added negative cases |
| NewApi lint errors | Lint did not understand `Sdk.atLeast` | `@ChecksSdkIntAtLeast` on the helper |
| Tool Testing acceptance | Result card scrolled away from the pressed button; switch label not tappable | UI fixes (result pinned, whole row toggles) |
| API 26 notification tests | No `cmd notification` on Android 8 | Choose the secure-setting path by API level |
| API 26 scroll test | First scrollable was not the list | Largest scrollable that can move in the direction |
| API 37 accessibility tests (flake) | Settings window present before content loaded; later a `HOME` press blocked activity start | Wait for real content; kept only the shade collapse |
| Several `FileSystemException` build failures | Windows file locks from lingering Gradle daemons | Not a code problem; `./gradlew --stop` and rerun (TROUBLESHOOTING) |

---

## Phase 1: Android foundation (2026-11-13)

### Build and static analysis
| Check | Command | Result |
|---|---|---|
| Assemble | `scripts/build.ps1` (`assembleDebug detekt lintDebug` + manifest check) | BUILD SUCCESSFUL |
| detekt on 8 modules | cognitive complexity <= 10, function <= 30 lines, nesting <= 3, no `GlobalScope` | 0 findings after fixes (first run found 8: one DI object with 12 functions, a file-name mismatch, six over-long lines; all fixed, no threshold changed) |
| Lint | `lintDebug` | 0 errors |
| Manifest | `verify-manifest.ps1` | OK, still no INTERNET / SEND_SMS / QUERY_ALL_PACKAGES |
| Konsist rule proof | Temporary `GlobalScope` import in `:domain` | `ArchitectureTest > nothingUsesGlobalScope` FAILED as intended; file restored, green again. (An `android.*` import in `:domain` is rejected earlier by the compiler.) |

### Unit tests (JVM), forced rerun: 49 passed, 0 failed
| Module | Tests | Covers |
|---|---|---|
| `:core:common` | 15 | `AppResult`, `suspendRunCatching` (cancellation rethrown), `withTimeoutResult`, `withRetry` (backoff, non-retryable, cancellation) |
| `:core:platform` | 7 | `Redactor`, `Sdk.atLeast`, accessibility-service string parsing, battery conversion, `DefaultPermissionManager` (Turbine) |
| `:core:datastore` | 3 | defaults, update + emit, persistence across store recreation |
| `:presentation` | 12 | view models (dashboard, permissions, settings), destination integrity (12 unique routes), label formatting |
| `:app` | 12 | `DefaultDeviceCapabilityManager` (failing probe reported not thrown, missing probe unavailable, snapshot publication), probes, Konsist architecture rules |

### Instrumented tests: 14 passed, 0 failed, on `Agent_API35` and on `Agent_API26`
| Module | Tests | Covers |
|---|---|---|
| `:core:database` | 4 | Room in-memory: full-field round trip, newest-first + limit, retention delete, unknown status fallback |
| `:presentation` | 7 | Compose: dashboard (local-only chip, counts, battery, navigation tap), permissions (granted/not granted, Grant only when requestable, Open settings, Back), settings radio, placeholder |
| `:app` | 3 | Real `MainActivity` + Hilt graph: dashboard launch, all 11 destinations reachable and Back returns, real capability probes run on resume |

### Emulator acceptance (`scripts/acceptance-phase1.ps1`, `Agent_API35`): 10/10 checks passed
Permission granted shows "Granted" (no Grant button); after `pm revoke` the relaunched screen shows "Not granted" with Grant and Open settings; Open settings opens the system `AppNotificationSettingsActivity` (we never grant silently); network policy "Disabled" persists after `am force-stop` and relaunch; capability probes ran (no "Not probed yet"). Screenshots in `build/test-artifacts/phase1-*.png`.

Observed capability results on `Agent_API35`: flashlight, camera, network, storage, alarm/SMS/web-search handlers and thermal API all **Available**; Gemini Nano, local model runtime/installed and foreground service report "Not implemented until a later phase". The emulator advertises a flash feature, so "Flashlight: Available" does not prove a working torch (Phase 2 tests the real `CameraManager` behaviour; physical validation pending).

Not demonstrated: the Permissions screen refreshing live while the app stays open after a permission change. `pm revoke` kills the app process, so the revoke test proves the screen reads real OS state on relaunch, not refresh-on-resume. Refresh-on-resume is exercised for capabilities by `NavigationTest.resumeRunsTheRealCapabilityProbes`.

### Compatibility smoke
| AVD | Result |
|---|---|
| `Agent_API26` (minSdk) | 14/14 instrumented tests pass; launch Status ok, 0 fatal exceptions; fallback (non-dynamic) palette renders |
| `Pixel_8_API37` | install + launch Status ok, 0 fatal exceptions (no instrumented run) |

### Performance baseline vs Phase 0 (debug build, emulator)
| Metric | Phase 0 | Phase 1 | Change |
|---|---|---|---|
| Cold start, API 35, median of 5 (`am start -W`) | 4970 ms (runs 3758 to 5414) | 5583 ms (runs 4198 to 6214) | +12 %, within the run-to-run spread |
| Cold start, API 26, median of 3 | 917 ms | 1092 ms | +19 % |
| App PSS after launch, API 35 | 68 446 KB | 71 453 KB | +4 % |
| Debug APK size | not recorded | 13.2 MB | baseline |

Hilt, Room, DataStore, navigation and the capability probes were added, so a modest startup increase is expected. The API 26 change is just under the 20 % attention threshold; re-measure on a release build and on hardware.

### Failed tests and resolutions during the phase
| Failure | Cause | Resolution |
|---|---|---|
| 2 view model tests | `backgroundScope` collector had not started on the test's separate scheduler | Shared the main dispatcher with `runTest`; assertions unchanged |
| `ArchitectureTest.everySourceLivesUnderTheBasePackage` | `build-logic` constants file lives in the default package | Rule scoped to application modules (build scripts are tooling); a vacuity check ensures the scanned modules are non-empty |
| `NavigationTest` (2 failures over 2 runs) | The Screens list was inside one lazy item below a 15-row card, so the main navigation was buried | Real UX defect: moved navigation near the top with one lazy row per screen; tests now scroll lists. A second, wrong assertion (the list keeps its scroll position after Back) was fixed to use the app bar title |
| Acceptance check C | Script read the `selected` flag from the text node instead of its row | Fixed the helper; the screenshot had already shown persistence working |
| API 26 first app-module run | `INSTALL_FAILED_ALREADY_EXISTS` from a stale install state | Reran after clearing; passes (note in TROUBLESHOOTING) |

---

## Template for each phase

```
## Phase N — <title> (<date>)
### Build
`./gradlew assembleDebug detekt lint` → <result>
### Unit tests
`./gradlew testDebugUnitTest` → <passed>/<total>, failures: <list>
### Integration / instrumented tests
`./gradlew connectedDebugAndroidTest` on <AVD> → <passed>/<total>
### Emulator acceptance
| Scenario | Steps | Expected | Actual | Evidence |
### Performance baseline delta
| Metric | Baseline | This phase | Δ |
### Failed tests and resolution
```

## Phase 18 - versioned releases and over-the-air update (2026-11-18)
- Build: `scripts/build.ps1` and `-Variant Release` (assemble, detekt, lint, manifest check) passed; the release is signed by the script.
- Unit tests: `./gradlew testDebugUnitTest detekt` passed across all modules, including the new `UpdateTest` (manifest parsing, no request without address or agreement or with a public http address, newer or same release, redirect and 404 refused, verified download installed and cached file removed, wrong size, checksum or signer never reaches the installer, missing install permission asks first, agreement per host, one announcement per release), the privacy line test, and the Konsist rules (`onlyTheAppKnowsTheUpdateModule`, `theUpdateModuleKnowsOnlyTheDomain`, connections only in `:remote:ollama` and `:update`).
- Emulator acceptance (`scripts/acceptance-phase18.ps1`, Agent_API35): A1-A4 a release signed with another key is announced and then refused with the reason, nothing installed; B1-B3 the newer release is announced and installed over the old one (1.0.2 to 1.0.3, no uninstall); C1-C3 the saved address, the agreement and the new installed version are there after the update. All 10 checks passed.
- Not run: see L148.


## Phase 21A - call audio feasibility (2026-11-20)
- Phone RMX3762, Android 14: `ro.build.type=user`, release-keys, verified boot green, bootloader locked, no su.
- Debug probe (`CALL_AUDIO_PROBE`), no call active: VOICE_DOWNLINK, VOICE_UPLINK, VOICE_CALL NOT_INITIALIZED on the emulator (API 35) and the phone; MIC and VOICE_COMMUNICATION read silence in a quiet room.
- Not yet run: the probe during a real call; Bluetooth HFP to a second device.
