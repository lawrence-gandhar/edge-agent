# Phase 21 — Default phone app and call-answering assistant

## 1. Goal and exit gate
The app can be the device's default phone app (developer.android.com/develop/connectivity/telecom#create-a-replacement-phone-app): dial pad for `ACTION_DIAL`, an `InCallService` with incoming and ongoing call screens. On top of that, typed or spoken: "call Ankur and say I am busy", "answer the call and say I will call you later", "read the <script> script". A management section holds scripts and the transcript switch. Call transcripts (text only) can be kept, deleted and exported for later training. Added by the owner on 2026-11-20.
**Exit gate:** all gates green; on the owner's phone a real call is placed and answered from the pad and from Run/voice, the script is heard by the other person, the transcript is stored and exports. Then STOP for owner approval and tell the owner to run /compact.

## 2. Status
`AUTOMATED_TESTS_PASSED` (see IMPLEMENTATION_STATUS.md). Phase 20 stays AUTOMATED_TESTS_PASSED; the owner chose to start Phase 21 anyway (2026-11-20).

## 3. Prerequisites
ADR-056. Voice models bundled (Phase 20). `CALL_PHONE` granted in the app (runtime). The owner accepts the role dialog that makes this app the phone app.

## 4. Scope
**In:**
- Dial pad screen, "Make this your phone app" (RoleManager `ROLE_DIALER` on API 29+, `ACTION_CHANGE_DEFAULT_DIALER` on 26 to 28), incoming call notification with full-screen intent, in-call screen (answer, decline, hang up, mute, speaker, hold, "Assistant answers").
- Tools: `phone.call` (HIGH, approval each time bound to the number), `phone.answer`, `phone.end`, `phone.script.read` (MEDIUM). Contact names through the existing `ContactLookup`.
- Assistant on the call by the **speakerphone bridge** (ADR-056): speaker on, spoken notice, the script read aloud, the other person heard through the microphone with the offline speech model, no listening while speaking.
- Scripts (seeded "Busy" and "Call you later", add/edit/delete, optional model-written replies per script), transcript switch (off by default), transcript list with delete and JSONL export.
- Answering only when told (typed, spoken, or the "Assistant answers" tap).
**Out:** auto-answer rules, call recording, far-end audio capture (impossible for an app), call log, contacts list screen, voicemail, video, conference, blocking and screening, emergency special-casing.

## 5. Implementation steps
0. **Spike** (gate for steps 5 and 6): does the microphone give non-silent audio during a call, does the far end hear the speaker, echo. Result written in section 10.
1. This file, ADR-056, status row.
2. `:domain` `domain/telecom`: models, `CallController`, `CallPlacer`, `DialerRole`, stores, `DialNumber` (search `:core:common` first).
3. `:tools:telecom` (only module importing `android.telecom`): `AgentInCallService`, `CallRegistry`, controller, placer, role helper, notifier, tools. Manifest entries and the two permissions.
4. `:presentation`: `DialerScreen`, `InCallScreen`, Call assistant management screen; permission row; navigation; Hilt wiring.
5. Room next version (auto-migration, migration test): scripts, transcripts, turns, fields through `FieldCipher`; retention; DataStore settings.
6. `AssistantCallSession` reusing `SpeechPlayer`, `DictationSession`, `VoiceResourceGuard`.
7. Planner phrasings, App Integration agent tool list, model-planner descriptions.
8. Konsist rules with planted violations; unit tests; `scripts/acceptance-phase21.ps1`.
9. Gates, both APKs, owner phone checklist, TEST_RESULTS, KNOWN_LIMITATIONS (from L158), docs.

## 6. Test plan
Unit: tools (approval and exact arguments, ambiguous contact, nothing ringing, no `CALL_PHONE`); planner phrasings typed and spoken; session with fake source and sink (notice, turn taking, echo guard, hang up); stores and encryption round trip; export format; view models; `DialNumber`; `CallRegistry`; Konsist. Emulator: role via `adb shell cmd role add-role-holder`, `adb emu gsm call` and `gsm cancel`, outgoing from the pad, `ACTION_DIAL tel:` only fills the pad, `dumpsys telecom` shows the service bound.

## 7. Common acceptance criteria
- [ ] compile, unit, detekt, lint, Kover, Konsist, `verify-manifest.ps1` clean
- [ ] emulator acceptance passes
- [ ] debug and signed release APKs produced
- [ ] physical phone checklist run (real SIM, far end hears the script, echo, Bluetooth, lock screen)
- [ ] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS updated; status AWAITING_APPROVAL

## 8. Risks
Microphone silence or echo during a call (spike). OEM role dialogs and full-screen-intent limits. Call-recording consent laws vary: the spoken notice is a mitigation, not legal advice. The model must never gain a tool that places calls or approves anything.

## 10. As built
Built: domain `telecom`; module `:tools:telecom` (in-call service, registry, controller, placer, role helper, incoming notification); `DialerActivity` with the DIAL/tel filters; dial pad, call screen, Call assistant screen (scripts, transcript switch, list, delete, JSONL export); tools `phone.call` (HIGH, approval), `phone.answer`, `phone.end`, `phone.script.read`; planner phrasings ("say I am busy" uses the Busy script, "call you later" the other); `DefaultCallAssistant`/`AssistedCall` (speaker on, notice, script, echo-guarded listening, text-only transcript); Room v8; Konsist rules. Deviations: transcript turns are one sealed JSON blob in one table (no turns table); no model-worded replies (L159); no auto-expiry of transcripts. Step 0 spike and everything on a real call remain (L158, L160, L161). The owner decides APPROVED.

**Step 0 spike result (2026-11-20, owner's RMX3762, Android 14): failed.** The speaker plays the script but the person on the call does not hear it (echo cancellation removes the phone's own speaker from the call microphone). The exit gate line "the script is heard by the other person" cannot be met by the speakerphone bridge on this phone. The owner decides what replaces it.
