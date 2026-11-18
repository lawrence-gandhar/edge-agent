# Build and Deploy

**Phase:** 0 (initial), updated whenever dependencies change · **ADR:** ADR-008, ADR-009

## 1. Toolchain (verified on host 2026-11-13)
| Tool | Version | Source |
|---|---|---|
| JDK | Temurin 17.0.21 | `JAVA_HOME` |
| Android SDK | platforms 34–37, build-tools 34–36, cmdline-tools latest | `%LOCALAPPDATA%\Android\Sdk` |
| Gradle | **9.6.0** wrapper (AGP 9.5.1's minimum) | `gradle/wrapper/gradle-wrapper.properties` |
| AGP | **9.5.1** | `gradle/libs.versions.toml` |
| Kotlin | **2.4.21** (≥ 2.3.0 required by ML Kit GenAI) | `gradle/libs.versions.toml` |
| compileSdk / targetSdk / minSdk | **37** / 35 / 26 | `build-logic/.../edgeagent.android.application.gradle.kts` |
| Compose BOM | 2026.09.00 | `gradle/libs.versions.toml` |
| detekt | 2.0.0-alpha.6 (pre-release, `dev.detekt`) | `gradle/libs.versions.toml`, `config/detekt/detekt.yml` |
| Hilt / KSP | 2.60.1 / 2.3.13 | `gradle/libs.versions.toml` |
| Room / DataStore | 2.8.5 / 1.3.0 | `gradle/libs.versions.toml` |
| Coroutines / serialization | 1.11.0 / 1.13.0 | `gradle/libs.versions.toml` |
| Compose navigation / lifecycle / hilt-navigation | 2.10.2 / 2.11.0 / 1.4.0 | `gradle/libs.versions.toml` |
| Test: Turbine, Konsist | 1.2.1, 0.18.1 | `gradle/libs.versions.toml` |

There is no Android Studio on the host, so the build is entirely CLI/Gradle. VS Code is the editor.

## 2. Dependency plan (`gradle/libs.versions.toml`)
Every entry is pinned. Phase 0 declares only what the minimal app needs (Compose, core-ktx, activity-compose, JUnit, Konsist, androidx test). Each later phase adds its own entries after verifying them on Maven. The AI coordinates verified in Phase 0 are listed in TEST_RESULTS (ADK `google-adk-kotlin-*-android` 1.5.0, Koog `koog-agents-android` 1.3.0, `litertlm-android` 0.19.1, `genai-prompt` 1.0.0-beta5).

| Group | Libraries | Introduced |
|---|---|---|
| Compose | Compose BOM, material3, ui-tooling(debug), activity-compose, navigation-compose, lifecycle-runtime-compose | P0/P1 |
| DI | hilt-android, hilt-compiler (KSP), hilt-navigation-compose, hilt-work | P1 |
| Coroutines/serialization | kotlinx-coroutines-android, kotlinx-serialization-json | P1 |
| Persistence | room-runtime, room-ktx, room-compiler (KSP), room-testing, datastore-preferences | P1/P4 |
| Background | work-runtime-ktx | P8/P9 |
| AI | litertlm-android; mlkit genai-prompt; ADK for Kotlin (Android artifact); Koog agents + LiteRT executor | P6/P7 |
| Test | junit, junit-jupiter, mockk, turbine, kotlinx-coroutines-test, robolectric, androidx test (runner, rules, ext-junit), compose-ui-test-junit4, konsist | P0+ |
| Quality | detekt + detekt-formatting | P0 |

**Forbidden dependencies** (checked by a Gradle task): Firebase, Crashlytics, any analytics SDK, any cloud LLM SDK (including `com.google.ai.client.generativeai` / Firebase AI).

## 3. Build configuration
- `applicationId` = `com.personal.edgeagent`, `minSdk 26`, `targetSdk 35`, `compileSdk` per ADR-008.
- Build types: `debug` (includes the Engine Demo screen, TestNotificationPoster, debug-only tools) and `release` (R8 enabled, debug-signed locally for sideloading, or with a personal keystore not committed).
- Flavor: `strictOffline` only. A future `networkEnabled` flavor requires owner approval.
- Convention plugins in `build-logic/`: `edgeagent.android.application`, `edgeagent.android.library`, `edgeagent.android.compose`, `edgeagent.jvm.library`, `edgeagent.hilt`, `edgeagent.room`, `edgeagent.detekt`.
- KSP for Hilt and Room. Room `exportSchema=true` into `core/database/schemas`.

## 4. Deploy (sideload)
**Status:** Phase 0 builds and installs only the debug variant (`./scripts/build.ps1`, `./scripts/install.ps1`). There is no `strictOffline` flavor yet (the manifest simply declares no INTERNET permission, checked by `verify-manifest.ps1`), and the release variant (R8, signing) has not been built or tested. Both are planned for a later phase. Planned release flow:
```powershell
./scripts/build.ps1 -Variant Release
adb install -r <release apk path>
```
Physical device: enable Developer Options → USB debugging. After installing, follow ANDROID_PERMISSIONS §2, including "Allow restricted settings" on Android 13+.

## 5. Phase 0 build verification (done, see TEST_RESULTS)
```powershell
./scripts/emulator.ps1 -Avd Agent_API35
./scripts/build.ps1                 # assemble + detekt + lint + manifest check
./scripts/test.ps1 -Suite all       # unit + Compose UI test on the emulator
./scripts/install.ps1; ./scripts/launch.ps1
./scripts/screenshot.ps1 -Name phase0-launch; ./scripts/logs.ps1
./scripts/benchmark-startup.ps1 -Runs 5
```
If running Gradle directly instead of through the scripts, first set `$env:JAVA_OPTS='-Djava.net.preferIPv4Stack=true'` (see TROUBLESHOOTING).

## 6. Phase 2 additions
- New modules: `:core:security`, `:tools:accessibility`, `:tools:appactions`, `:tools:notifications`, `:tools:systemcontrol` (13 Gradle modules in total).
- Android 15+ needs a one-time user step for full notification content (see NOTIFICATION_SERVICE section 7). After installing, enable the accessibility service and notification access manually in Settings (docs/ANDROID_PERMISSIONS.md); `scripts/grant-test-access.ps1` does the same through adb on an emulator or a development device.
- The debug build contains test-only receivers (`app/src/debug`); release builds do not.

## 7. Phase 3 additions
- New module `:tools:registry` (14 Gradle modules in total). Room schema version 2 is exported to `core/database/schemas/`.
- No new manifest permission. The approval notification uses the existing `POST_NOTIFICATIONS`.
- **Installing on a phone:** `app/build/outputs/apk/debug/app-debug.apk` (13.6 MB). After install, enable the accessibility service and notification access in Settings. The first approval request creates the Keystore key.
- **Release smoke test without a keystore of your own:** `./gradlew :app:assembleRelease`, then `zipalign -f -p 4`, then `apksigner sign` with the debug keystore, install it, and drive Tool Testing and the Approval Centre. A real release key and a physical-device check are Phase 10 work (L35).
- `scripts/install.ps1` does not build: run `./gradlew :app:assembleDebug` first.

## 8. Phase 6 additions (models)
- New dependencies, pinned: `litertlm-android` 0.19.1 and `genai-prompt` 1.0.0-beta5 (`gradle/libs.versions.toml`). The debug APK grew from 13.6 MB (Phase 3) to about 68 MB because LiteRT-LM ships its native library for two ABIs.
- **On the emulator:** `./scripts/push-model.ps1 -Model D:\android_apps\models\gemma-4-E2B-it.litertlm`, then Models, "Import from the models folder", Load.
- **On your phone** (sideloading `app/build/outputs/apk/debug/app-debug.apk`): copy a `.litertlm` file to the phone (Downloads, for example), open **Model Management**, tap **Import a model file**, pick it, wait for "Imported", tap **Load**, then ask a test question. Phone Wi-Fi and data can be off. Start with a small model: Gemma 3 1B (584 MB) after accepting its license on Hugging Face, or Gemma 4 E2B (2.6 GB, no license step). A phone needs about 1.5 GB of free RAM for the 2.6 GB model (the emulator measured 1,489 MB while answering).
- Run `./scripts/acceptance-phase6.ps1 -Model <file>` after rebuilding the debug app (install.ps1 does not build).

## 9. Phase 7 additions (agents and frameworks)
- New pins in `gradle/libs.versions.toml`: `google-adk-kotlin-core-android` 1.5.0 (ADK for Kotlin) and `ai.koog:agents-core-android` 1.3.0 (Koog). Only the core artifacts are used, not the LiteRT-LM ones (ADR-032).
- The two frameworks bring many libraries that ship the same `META-INF` bookkeeping files, so `app/build.gradle.kts` excludes `INDEX.LIST`, `DEPENDENCIES`, license and notice files from the APK.
- The debug APK is now about 92 MB (it was 69 MB). The merged manifest still has no `INTERNET` permission (`scripts/verify-manifest.ps1`).
- Emulator acceptance: `./scripts/acceptance-phase7.ps1 -Model <file>.litertlm` (rebuild and `install.ps1` first). Real-model device tests are run with `adb shell am instrument -e class com.personal.edgeagent.tools.AgentsModelDeviceTest com.personal.edgeagent.test/androidx.test.runner.AndroidJUnitRunner` after `push-model.ps1`; a Gradle `connectedDebugAndroidTest` run reinstalls the app and so deletes the model.
- On a phone: sideload the APK, import a model in Model Management, then use the Dashboard command bar. To reply by voice-free text: "reply to my latest notification saying <text>" needs no model; "summarize my notifications" does.

## 10. Phase 8
- **New module `:workflow`** (in `settings.gradle.kts`; 22 Gradle modules). No new third-party dependency.
- **Room version 6** with an auto-migration from 5; the exported schema is `core/database/schemas/.../6.json`.
- **Acceptance:** `gradlew :app:installDebug :app:installDebugAndroidTest`, then `scripts/acceptance-phase8.ps1` on a running emulator (it kills the app process, so it needs the debug build and the test APK installed).

## 11. Phase 9
- New dependency: `androidx.work:work-runtime-ktx` 2.12.0 (tests: `work-testing`), pinned in `gradle/libs.versions.toml`. Its start-up initializer is removed in the manifest and the app starts it on demand.
- `./scripts/acceptance-phase9.ps1` needs the debug app and its test APK installed (`./gradlew :app:installDebug :app:installDebugAndroidTest`) and an emulator that may be restarted (it runs `adb reboot`).
