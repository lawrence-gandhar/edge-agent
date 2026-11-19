# Phase 19 — Run does the setting for you: camera and brightness

## 1. Goal and exit gate
Typing a plain request in "Ask your agents" and pressing Run does the job with no manual settings work: "take a picture" opens the camera ready to shoot, and the picture is captured when the person taps the shutter; "set the brightness to 70%" changes the screen brightness; "set the volume to 50%" sets the volume (a stream-name bug stopped this working, fixed first). Added by the owner on 2026-11-18.
**Exit gate:** all gates green; on the owner's phone each of the three requests works from the Run button, and a missing one-time permission is asked for clearly instead of failing silently. Then STOP for owner approval and tell the owner to run /compact.

## 2. Status
`APPROVED` by the owner on 2026-11-18 (see IMPLEMENTATION_STATUS.md). Started 2026-11-18 on the owner's reply "yes approve the previous phases and start the new one".

## 3. Prerequisites
Phase 18 `APPROVED` by the owner on 2026-11-18. ADR-052. Already in place: the Device and App agents, the tool registry with its risk policy, `RuleBasedPlanner` and `LlmPlanner`.

## 4. Scope
**In:**
- **Volume fix:** the rule planner, the agent description and the summary said stream `media`; the tool only accepts `music`. One name everywhere (done before this phase's code).
- **Camera:** tool `camera.open` opens the system camera in still-photo mode (`MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA`). The person taps the shutter and the camera app saves the photo to the gallery. No camera permission is needed.
- **Brightness:** tool `brightness.set` (percent 0 to 100, never fully black: at least 1 of 255), sets manual brightness through `Settings.System`. It needs the one-time Android permission "Modify system settings"; when it is missing, the tool opens that exact page for this app and reports "Allow Modify system settings, then ask again".
- Rules for common phrasings (take a picture/photo/selfie, open the camera, brightness N) so these cost no model call; agent descriptions list the new actions so the model planner can use them too.
**Out:** silent or Do Not Disturb (needs notification-policy access), Wi-Fi and Bluetooth switches (Android 10 and later do not let an app flip them; the Settings panel stays the way), rotation lock, screen timeout, taking the photo without a tap, in-app camera preview, confirming to the app that the photo was taken.

## 5. Implementation steps
1. Docs and decision (this file, ADR-052, status table).
2. Domain: `LaunchRequest.OpenCamera`, `AppActions.openCamera`, `BrightnessControl`, `SystemControl.setBrightness`.
3. `:tools:appactions`: intent, executor, `CameraOpenTool`. `:tools:systemcontrol`: `AndroidBrightnessControl`, `BrightnessSetTool`.
4. Agents: actions `camera` and `brightness`, descriptions, summaries, rule templates.
5. Manifest permission `WRITE_SETTINGS`; `verify-manifest.ps1` stays clean.
6. Unit tests; both builds; install on the owner's phone and run the three requests.
7. Docs: IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS, as-built notes.

## 6. Test plan
Unit: planner maps the camera, brightness and volume phrasings to the right action and arguments, and "open camera" does not also try to open an app called camera; tools validate percent 0 to 100; the executor sends `OpenCamera`; brightness with and without the permission (fake control); tool counts in the modules. Device: from Run on the physical phone, "take a picture" opens the camera and a tapped shutter saves a photo; "set the volume to 50%" changes the media volume; "set the brightness to 70%" asks for the permission once, then changes brightness.

## 7. Common acceptance criteria
- [x] compile, detekt, lint, Konsist, `verify-manifest.ps1` clean
- [x] unit tests pass; both builds (debug and signed release) produced
- [x] physical phone: camera, volume and brightness work from Run
- [x] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS and this plan's as-built notes updated; status AWAITING_APPROVAL

## 8. Risks
`WRITE_SETTINGS` is a special permission the person grants on a system page; without it brightness cannot change, and an app cannot grant it to itself. Camera apps differ: some phones show a different first screen, but every camera app saves the photo itself. Launching the camera from a background state may be blocked by Android; the Run button is a foreground action, so it works there. The app cannot know whether a photo was taken (accepted, see Out).

## 10. As built
Plan followed. Camera is `LaunchRequest.OpenCamera` (still-image camera intent) behind `AppActions.openCamera` and the `camera.open` tool; brightness is `BrightnessControl` behind `SystemControl.setBrightness` and the `brightness.set` tool, writing `Settings.System` in the 0 to 255 scale (checked on the phone: 70% became 178 and the display followed). When the permission is missing, `AndroidBrightnessControl` opens the grant page itself. Two bugs found and fixed on the way (see TEST_RESULTS.md Phase 19). The emulator was not used; the physical phone was.

Voice parity (owner rule, 2026-11-18): a spoken request lands in the same Dashboard command bar and runs through the same `AgentSupervisor` (`CommandViewModel.onTranscript` then `run()`), so camera, brightness and volume work by voice with no extra code. Only the microphone leg was not exercised on the phone.