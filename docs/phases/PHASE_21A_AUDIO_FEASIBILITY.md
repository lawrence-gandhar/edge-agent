# Phase 21A - Can an app hear and speak into a real SIM call? (feasibility)

## Goal
Owner brief (2026-11-20): a local AI answers real SIM calls, hears the caller, speaks to them, with human takeover. The speakerphone bridge failed (L158), so before any engine work, prove or disprove a legitimate two-way audio path on the owner's RMX3762 (Android 14). 21B to 21G start only if this passes.

## Not in scope
Any audio engine, STT, LLM or TTS work (21B+). VoIP in place of the SIM (needs approval). Cloud.

## Pass rule
Both directions on a real SIM call, by a route that is not speaker-to-microphone: (1) the app reads the caller's voice (non-silent frames), (2) the caller hears audio the app produced (the owner confirms on the other phone).

## Routes and how each is tested
| # | Route | Test | Result |
|---|---|---|---|
| R1 | `AudioRecord` VOICE_DOWNLINK / UPLINK / CALL (needs `CAPTURE_AUDIO_OUTPUT`, system only) | debug probe `CALL_AUDIO_PROBE` | idle: all three NOT_INITIALIZED (emulator and phone); in-call run: owner |
| R2 | `AudioRecord` MIC / VOICE_COMMUNICATION during a call | same probe, while a call is active | in-call run: owner |
| R3 | `AudioTrack` into the uplink | not possible for apps (no API); speaker route already failed (L158) | FAIL (known) |
| R4 | Privileged or rooted | `ro.build.type=user`, release-keys, verified boot green, bootloader locked, no su | FAIL: not available, and unlocking voids integrity (owner decision, not taken) |
| R5 | Bluetooth HFP to a second device (phone is the audio gateway) | needs a second Android device or HFP headset | owner hardware needed |
| R6 | OEM call recording / call-assistant services | `pm list packages`: no OEM call-recorder or assistant API found; `com.android.soundrecorder` only | FAIL (no public API) |

## Evidence so far (2026-11-20)
- Phone: Android 14, user build, release-keys, locked bootloader, no su. The app holds RECORD_AUDIO and CALL_PHONE; `CAPTURE_AUDIO_OUTPUT` and `MODIFY_AUDIO_ROUTING` are signature or privileged and cannot be granted to a sideloaded app. The default-phone role does not grant them.
- Probe, no call active: VOICE_DOWNLINK, VOICE_UPLINK and VOICE_CALL do not initialise on the emulator or the phone.

## Remaining to decide (needs the owner)
In-call probe on the phone (one real call to a number the owner picks), and whether a second Bluetooth device is available for R5.

## Fallback if all routes fail
Stop at 21A. Alternative architecture in ADR-057: (a) a second device acts as a Bluetooth HFP headset and runs the local STT, LLM and TTS while the SIM phone stays the dialer; (b) decline the call and send an SMS with the script (needs SEND_SMS, which the project blocks on purpose); (c) local speech and transcripts only.
