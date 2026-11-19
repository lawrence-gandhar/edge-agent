# Phase 20 — Play a song on YouTube, write and send a message

## 1. Goal and exit gate
Typed or spoken (voice runs at once, no Run press): "play Shape of You on YouTube" opens YouTube, searches and starts the first result; "send a message to 9876543210 saying I will be late" (or a free-form request the local model words) opens the draft and, after the owner approves, taps Send. Added by the owner on 2026-11-18.
**Exit gate:** all gates green; on the owner's phone the song plays and the message is sent from Run and from voice. Then STOP for owner approval and tell the owner to run /compact.

## 2. Status
`AWAITING_APPROVAL` once built (see IMPLEMENTATION_STATUS.md). Started 2026-11-18 on the owner's request.

## 3. Prerequisites
Phase 19 built (awaiting approval). ADR-053. Accessibility service switched on by the owner (it is a Settings-only grant).

## 4. Scope
**In:**
- `youtube.search` tool: asks YouTube Music to play a song (`MEDIA_PLAY_FROM_SEARCH`, package `com.google.android.apps.youtube.music`). No approval card: it opens another app and makes no network request itself (changed after the phone test; the YouTube app has no such request and its results screen put ads above the first video).
- `ui.click` gains an optional `first` flag (first match instead of "ambiguous") and the Automation agent gets a deterministic click (`click`, `first`, `avoid`, `wholeWord` params, retried while the screen loads, scrolls after a few misses, no model). The matcher looks at readable text and descriptions before internal ids.
- Rule templates: play chain (open YouTube Music on the song, then press its Play button); send-message chain (SMS draft, then click Send). Free-form message wording is left to the local model planner, which writes the `message` argument.
- Spoken requests are the same requests (voice parity rule).
- Voice models packed in the app (owner request, 2026-11-18): the three zips (`stt-en-zipformer-20M`, `tts-en-ljspeech`, `kws-en-gigaspeech`, "Hey computer") live in `app/src/main/assets/voice-models/` and `BundledVoiceModels` imports them on every start through the existing importer, so nobody imports them by hand. The wake word itself stays off until the person turns it on and consents (ADR-049).
- Added by the owner on 2026-11-19 after the phone test (ADR-055): contact names work (READ_CONTACTS, a runtime permission); "Always allow this" in the Approval Centre stores a kind of action so it is not asked about again (tool + control label, never destructive or financial, revocable in the "Always allowed" tab); the draft step waits the person's time (it timed out at 30 s while the card waited); a tap waits up to 8 s for the target app to be in front and the Approval Centre steps aside after its last decision (the Send tap was refused because this app's own dialog was in front).
- Several recipients ("to Ankur, Saurabh and Harish :: Say \"...\""): one draft-and-Send chain per name, run one after another with `runsAfter` (docs/PARALLEL_EXECUTION.md) because every draft opens in the same Messages screen. A name that matches several contacts, or none, fails only its own chain; the rest still run.
**Out:** WhatsApp, group chats, reading replies, confirming that the song or the message really arrived, taking over when YouTube shows ads or a sign-in prompt.

## 5. Implementation steps
1. This file, ADR-053, status row.
2. Domain: `LaunchRequest.YoutubeSearch`, `AppActions.searchYoutube`, `AccessibilityAutomation.click(first)`.
3. `:tools:appactions`: intent, executor, `YoutubeSearchTool`. `:tools:accessibility`: `first` through `ScreenTargets` and `UiClickTool`.
4. Agents: action `youtube`, descriptors, summaries, deterministic click, planner templates.
5. Unit tests; both builds; phone run.
6. TEST_RESULTS, KNOWN_LIMITATIONS, as-built notes.

## 6. Test plan
Unit: planner maps both phrasings to the right chains; executor sends `YoutubeSearch` and applies the network policy; `first` picks the first of several matches and plain click still rejects ambiguity; the automation click retries then fails clearly. Device: with Accessibility on, the song plays; the message is sent after approval; with Accessibility off the failure tells the owner to turn it on.

## 7. Common acceptance criteria
- [ ] compile, detekt, lint, Konsist, `verify-manifest.ps1` clean (no SEND_SMS)
- [ ] unit tests pass; both builds produced
- [ ] physical phone: song plays, message sent, from Run and from voice
- [ ] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS updated; status AWAITING_APPROVAL

## 8. Risks
YouTube's screen changes; the first-result click is by label and can fail (reported, never guessed). Auto-send is the risky step: it needs the owner's approval (voice cannot approve, ADR-044), and the matched control's label must say Send.

## 10. As built
Phone (physical, realme RMX3762): "play tum bin on YouTube" opened YouTube Music and its Play button was pressed by the agent with no approval card; the state went PAUSED to PLAYING (a short ad first, then the song). Four bugs found on the phone and fixed: results below the fold (scroll), an ad tapped (avoid), an id such as mini_player_metadata matching "play" (text before ids), substring matches such as display or playlist (whole word). Voice models ship in the APK and import on first start (Voice STT and TTS installed: Available). Not shown: muting while the music keeps playing (free YouTube Music pauses in the background); the wake word is off in the saved settings until the owner turns it on; the send-a-message test is still to run.

Phone, 2026-11-19: contact names resolve (READ_CONTACTS granted in Settings); the agent taps Send itself once Messages is in front; "Always allow this" (ADR-055) removed the cards for `sms.draft` and `ui.click : send`; "to Saurabh Kumar Dotsquares and Harish" sent both messages one after another with no card, and a name matching several contacts ("Saurabh") is refused without stopping the next (`runsAfter`). Still to do: emulator runs, voice send and play (needs real speech), the Accessibility-off message. Status AUTOMATED_TESTS_PASSED; the owner decides APPROVED.
