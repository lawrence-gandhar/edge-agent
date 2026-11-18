# Phase 11 — Voice foundation and decisions

## 1. Goal and exit gate
Lock the design of the on-device voice assistant and build the empty, rule-guarded skeleton, so Phases 12 to 16 are mechanical. No audio is captured and no speech library is linked in this phase.
**Exit gate:** build, detekt, lint, Konsist (new rules proven by planted violations) and unit tests pass; the research gate (section 8, step 1) is recorded; docs reviewed by the owner. Then STOP.

## 2. Status
`APPROVED` (by the owner, 2026-11-15)

## 3. Prerequisites
Phase 10 `APPROVED`. The owner explicitly asked for the voice extension on 2026-11-15 and approved the plan (push-to-talk first, wake word last and optional, voice never touches approvals, sherpa-onnx). CLAUDE.md's "don't add phases" is lifted for Phases 11 to 16 by that request.

## 4. Scope
**In:** voice contracts in `:domain`; the `VoiceSession` state machine as a pure reducer; module skeletons `:voice:runtime` and `:voice:provider-sherpa` (no engine dependency yet); `VoiceFakes`; new Konsist rules; docs (this plan, Phases 12 to 16, `VOICE_ARCHITECTURE.md`, `VOICE_MODELS.md`, ADR-043 to 045, status docs); the research gate.
**Out:** microphone, `RECORD_AUDIO`, any model file, any engine code, any screen.

## 5. Gradle modules touched
New: `:voice:runtime` (JVM library over `:domain` and `:core:common`), `:voice:provider-sherpa` (Android library over `:voice:runtime`, empty of engine code). Edited: `settings.gradle.kts`, root `build.gradle.kts` (Kover list), `:domain`, `:core:testing`, `:app` (architecture test only).

## 6. Components
| Item | Responsibility |
|---|---|
| `domain/voice/VoiceContracts.kt` | `SpeechToText`, `SpeechSynthesizer`, `VoiceActivityDetector`, `AudioSource`, `AudioSink`, `SpeechEvent`, `PcmFormat` |
| `domain/voice/VoiceSession.kt` | `VoiceState`, `VoiceEvent`, pure `VoiceReducer`, `VoiceSessionController` interface |
| `:voice:runtime` | Home of the orchestrator (Phase 14) and the guard (Phase 13); holds only the package marker and the reducer's tests in this phase |
| `:voice:provider-sherpa` | The only module that will import the engine (Phase 13) |
| `core/testing/VoiceFakes.kt` | `FakeAudioSource`, `FakeSpeechToText`, `FakeSpeechSynthesizer`, `FakeAudioSink` |
| `ArchitectureTest` | Voice rules (section 9) |

## 7. Reuse from earlier phases
`:domain` contract style (`ModelContracts.kt`), the `:ai:runtime` build file and layer rules as the template, `core:testing` fake conventions, the Konsist helpers and the planted-violation technique from Phases 5 to 9, `AgentSupervisor` (consumed in Phase 14, not here).

## 8. Implementation steps
1. **Research gate (done, results in ADR-043 and `VOICE_MODELS.md`):** licence, distribution, size, release age. Remaining for Phase 13: verify the Kotlin API signatures against the vendored sources.
2. Write the docs.
3. Add the contracts and the reducer; unit-test every transition.
4. Add the two module skeletons and register them (settings, Kover).
5. Add `VoiceFakes`.
6. Add the Konsist rules; plant a violation for each and watch it fail, then remove it.
7. Run the gates; update `IMPLEMENTATION_STATUS`, `TEST_RESULTS`, `KNOWN_LIMITATIONS`; set `AWAITING_APPROVAL`.

## 9. Test plan
| Suite | Target |
|---|---|
| `VoiceReducerTest` | Every state and event pair, including illegal ones (ignored, never thrown) |
| Fakes | Used by the reducer and later phases |
| Konsist (new) | `:domain` voice package has no Android import; voice modules import no `execution`, `tools`, `core.security`, `ApprovalResolver`, `java.net`; `android.media.AudioRecord`, `android.speech` and the engine package only where allowed; `:agents`, `:execution`, `:presentation` do not import `voice` implementations |
| Gates | assembleDebug, detekt, lint, `verify-manifest.ps1`, full unit run, regression of all existing rules |

## 10. Acceptance criteria
- [x] Research gate recorded
- [x] Contracts and reducer unit-tested
- [x] Both modules build and are in Kover
- [x] Every new Konsist rule proven by a planted violation
- [x] All earlier tests still pass
- [x] Docs updated, status `AWAITING_APPROVAL`

## 11. Physical-device validation pending
None in this phase (no audio).

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| The engine is not on Maven Central | ADR-043: vendor the pinned release's `.so` files and Kotlin API sources behind one module; contracts are engine-neutral so a swap stays inside it |
| Contracts guessed wrong before an engine exists | They are shaped by the three operations every engine offers (stream PCM in, events out; text in, PCM out; PCM in, speech flag out) and are revisited in Phase 13 with a recorded deviation if needed |

## 13. Docs to update
`IMPLEMENTATION_STATUS`, `TEST_RESULTS`, `KNOWN_LIMITATIONS`, `ARCHITECTURE_DECISIONS` (043 to 045), `ARCHITECTURE`, `DEVELOPMENT_ROADMAP`, `ANDROID_PERMISSIONS`, `OFFLINE_OPERATION`, `SECURITY_MODEL`, `CLAUDE.md`.

## 14. Gap audit and as-built
Built as planned. Added `VoiceLimits` (the one unit of runtime logic) and `SherpaRelease` so each new module has a source for the scan rule. Tests: 674 unit pass. The reducer was split after detekt flagged complexity 14. Open for Phase 13: the Kotlin API signatures and the 16 KB alignment of the vendored `.so` files.
