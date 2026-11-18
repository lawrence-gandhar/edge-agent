# Phase 0 — Architecture and Project Analysis

## 1. Goal and exit gate
Analyse the environment and libraries, design the architecture, produce the documentation, configure the emulator environment, and build a minimal app.
**Exit gate (spec):** *The minimal application must compile and launch successfully on the emulator.*

## 2. Status
`APPROVED` by the owner on 2026-11-13. Results are in TEST_RESULTS.md.

## 3. Prerequisites
- None (first phase).
- Owner decisions recorded 2026-11-13: add API 35 + API 26 AVDs; stop after docs for review; no git.

## 4. Scope
**In:** environment inspection, library research, all docs, AVD creation, version catalog with pinned versions, Gradle skeleton with `:app` + `build-logic`, minimal Compose screen, detekt/lint/Konsist baseline, PowerShell scripts, emulator launch.
**Out:** Hilt, navigation, Room, any feature module (Phase 1+). The other 21 modules are created when their phase needs them, not as empty shells.

## 5. Gradle modules touched
`:app`, `build-logic` (convention plugins), `:core:testing` (only if Konsist needs a home now; otherwise Phase 1).

## 6. Components
| Item | Responsibility |
|---|---|
| `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, wrapper | Build skeleton and pinned versions |
| `build-logic/` `edgeagent.android.application`, `edgeagent.detekt` | Shared build configuration (DRY from day one) |
| `config/detekt/detekt.yml` | Complexity thresholds from CODING_STANDARDS §8 |
| `AgentApplication` | Empty `Application` subclass (Hilt added in P1) |
| `MainActivity` + `Phase0Screen` | Material 3 Compose screen: title, version, "local-only" chip |
| `AndroidManifest.xml` | `allowBackup=false`, data extraction rules, no INTERNET |
| `scripts/*.ps1` | See TESTING §4 |

## 7. Reuse from earlier phases
None (first phase). Everything created here becomes the reuse base: the convention plugins, detekt config, scripts and the version catalog.

## 8. Implementation steps
**A. Documentation (done)**
1. Inspect the workspace and environment ✅
2. Research ADK Kotlin, LiteRT-LM, ML Kit Prompt API and Koog ✅
3. Write the architecture, security, testing and roadmap docs plus the phase plans ✅
4. **Owner review ⏸**

**B. Build (after approval)**
1. `sdkmanager "system-images;android-35;google_apis;x86_64" "system-images;android-26;google_apis;x86_64"`
2. `avdmanager create avd -n Agent_API35 ...` (8 GB RAM, 32 GB data) and `Agent_API26`. Edit `config.ini` for RAM/data size.
3. Verify the exact latest stable versions (AGP, Kotlin, Compose BOM, detekt, Konsist; also record the AI library coordinates for P6/P7) from Google Maven / Maven Central. Write `libs.versions.toml`. Decide compileSdk (ADR-008).
4. Generate the Gradle wrapper (`gradle wrapper --gradle-version <pin>` using the cached distribution).
5. Create `build-logic` convention plugins, the `:app` module and the minimal Compose screen.
6. Add the detekt config and a Konsist placeholder test (asserts the package naming convention).
7. Write the scripts in `scripts/`.
8. Build → unit test → boot `Agent_API35` → install → launch → screenshot → Compose UI test.
9. Spot-check install and launch on `Agent_API26` and `Pixel_8_API37`.
10. Capture the baseline: cold start time (median of 5).
11. Check whether the ADK and Koog dependency graphs conflict. **Done by reading POMs only** (a real resolution in a scratch module was not run); result in ADR-008.

## 9. Test plan
| Level | Test |
|---|---|
| Build | `./gradlew assembleDebug detekt lintDebug` green; `verify-manifest.ps1` passes (no INTERNET) |
| Unit | One sample JVM test (proves the test infrastructure) + the Konsist placeholder |
| Compose UI | `Phase0ScreenTest`: title and "Local-only" chip displayed (on emulator) |
| Emulator | `install.ps1` + `launch.ps1` on `Agent_API35`: `am start -W` reports `Status: ok`; screenshot; logcat has no `FATAL EXCEPTION` |
| Compat smoke | Same launch on `Agent_API26` and `Pixel_8_API37` |

## 10. Acceptance criteria
- [x] All docs exist (owner then instructed the build to start; formal approval of Phase 0 is still pending)
- [x] Both AVDs exist and boot with acceleration (WHPX)
- [x] Versions are pinned and recorded with their verification source
- [x] Minimal app compiles, with static checks green (detekt gate proven to fail on complex code)
- [x] App launches on `Agent_API35`, the Compose screen renders (screenshot + 1 instrumented UI test)
- [x] Launch smoke on API 26 and API 37
- [x] Cold-start baseline recorded (API 35: 4970 ms median; API 26: 917 ms)
- [x] IMPLEMENTATION_STATUS, TEST_RESULTS and KNOWN_LIMITATIONS updated
- [x] **Owner approval** given 2026-11-13

## 11. Physical-device validation pending
None required for Phase 0. The owner's target device model should be recorded so later phases know whether Gemini Nano is possible on it.

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| AGP 9 / Kotlin 2.3 / Compose version mismatch | Use the official compatibility tables; pin together |
| AVD 8 GB + 32 GB disk too heavy | Host has 32 GB RAM and 261 GB free; run one AVD at a time |
| ADK/Koog `litertlm` conflict | Found from POMs: ADK needs 0.16.1, Koog 0.11.0 (latest 0.19.1). Not yet resolved in a build. Decide in Phase 6/7 (ADR-008) |
| sdkmanager licence prompts | Accepted interactively only with the owner's consent (`sdkmanager --licenses`) |

## 13. Docs to update
IMPLEMENTATION_STATUS, TEST_RESULTS (build/emulator evidence, baseline), ARCHITECTURE_DECISIONS (ADR-008 final versions), BUILD_AND_DEPLOY (pins), KNOWN_LIMITATIONS (any new ones), TROUBLESHOOTING (issues hit).
