# Phase 12 — Voice model assets

## 1. Goal and exit gate
Import, verify, list and delete voice model bundles (STT, TTS, VAD, later keyword spotting) the same trustworthy way LLM models are handled.
**Exit gate:** real bundles imported on API 35 and 26 through the screen, checksums verified, migration test passes. Then STOP for owner approval; the owner runs /compact before the next phase.

## 2. Status
`APPROVED` (by the owner, 2026-11-15)

## 3. Prerequisites
The previous voice phase `APPROVED`. See VOICE_ARCHITECTURE.md and ADR-043 to 045.

## 4. Scope
**In:** `VoiceAssetStore` and descriptor (kind, language, version, licence, per-file SHA-256); folder `filesDir/voice-models/`; Room migration for `voice_assets`; import by picker or `scripts/push-voice-model.ps1`; re-verify at load; Voice Models screen; capability probes `VOICE_STT_INSTALLED`, `VOICE_TTS_INSTALLED`. **Out:** audio, the engine.

## 5. Implementation steps
1. Extract the copy-and-hash code of `ModelFileImporter` into one shared helper (DRY) and use it from both importers.
2. Descriptor, store contract in `:domain`, Room table and auto-migration with a migration test.
3. Directory and archive bundles (several files, one record).
4. Screen and view model in `:presentation`; probes.
5. Push script and acceptance script.

## 6. Test plan
Importer and store device tests, migration test from every prior version, Compose screen test, tamper test (a changed byte fails verification). No model on the device: tests are skipped and acceptance fails, as for the LLM.

## 7. Common acceptance criteria
- [x] compile, detekt, lint, Konsist, `verify-manifest.ps1` (no INTERNET) clean
- [x] unit, instrumented (API 35 and 26, API 37 smoke) and the phase acceptance script pass with Wi-Fi and data off
- [x] Kover at or above 80 % on the pure voice logic added
- [x] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS and this plan's as-built notes updated; status AWAITING_APPROVAL

## 8. Risks
Bundles are directories, not single files: the helper must hash a set. Folder is separate so the LLM scan never picks voice files up.

## 8. As built
Built as planned with the deviations listed in IMPLEMENTATION_STATUS (Phase 12). Tests: 698 unit, database 56, presentation 80, app 128 on API 35 and 26, acceptance 11/11 on both.
