# Offline Operation

**Phase:** every phase (strictOffline is the only build flavor until a need is shown) · **ADR:** ADR-001

## 1. Guarantees
| Concern | Mechanism |
|---|---|
| No app network I/O by default | **Changed by ADR-050 (Phase 17):** the app declares `INTERNET` for the optional "My server" mode. Network code exists only in `:remote:ollama` (Konsist `RemoteArchitectureTest`); nothing connects until the person switches to My server and agrees; the Dashboard chip and the Privacy Dashboard show which mode is active. `verify-manifest.ps1` still forbids `SEND_SMS` and `QUERY_ALL_PACKAGES` |
| App updates (optional) | **Added by ADR-051 (Phase 18):** the app can look for a newer version of itself, but only at an HTTPS (or private-network http) address the person entered and agreed to; nothing is requested before that. Network code is in `:update` (Konsist `RemoteArchitectureTest`); the request only reads `version.json` and sends nothing about the person or the phone; redirects are refused; the APK is installed only if its checksum, package name and signing key match. The daily check is off until the person turns it on; the Privacy Dashboard names the update host |
| No third-party cloud inference | Providers are LiteRT-LM (local file), Gemini Nano (AICore, on-device) and, only in My server mode, the person's own Ollama; one mode at a time, no fallback |
| No telemetry | No analytics/crash SDKs; Gradle dependency check `forbiddenDependencies` list (Firebase, Crashlytics, etc.) |
| No remote config | DataStore only |
| Web search | Delegated to the external browser via Intent, gated by `NetworkPolicy` and an approval-style confirmation showing the exact query |

## 2. AICore note
Gemini Nano runs in the AICore system service. AICore downloads and updates the model **itself**, outside our app's permissions. Inference stays on-device. Our app sends no data off the device. This is documented so the "local-only" claim is precise.

## 3. Model provisioning without network
1. Download a Gemma `.litertlm` model on a PC.
2. `adb push model.litertlm /sdcard/Android/data/com.personal.edgeagent/files/import/`
3. In-app **Models → Import**, or SAF picker. The file is copied into app-private storage and its SHA-256 is verified.

## 4. Tests
- Manifest check: no `android.permission.INTERNET` in `build/intermediates/merged_manifests`.
- Instrumented: a socket attempt from a test helper fails with `SecurityException` / EPERM (proves the absence of the permission).
- Emulator: `adb shell svc wifi disable && adb shell svc data disable`, then run the Phase 5/6/7 scenarios, and assert identical results.

## 5. As built in Phase 6
- **A library tried to give the app a network permission** (ML Kit's telemetry transport declares `INTERNET`). It is removed in the app manifest (ADR-029) and the guarantee is checked three ways: the merged-manifest script (Debug and Release), the installed app's requested permissions, and a real socket attempt, which the OS refuses with EPERM.
- **Inference needs no network:** the model is a local file, loaded by a native engine. The device test and the acceptance script both answer a question with Wi-Fi and mobile data switched off (`svc wifi disable`, `svc data disable`).
- **Models arrive without network:** the picker or `adb push` (section 3). The app never downloads one.
- **Gemini Nano** may download its own model through Google's AICore service, outside this app. This app has no network access either way; its probe reports "not downloaded" and the router uses LiteRT-LM.

## 6. As built in Phase 7
A multi-agent request runs with Wi-Fi and mobile data off: rules plan it, the engine runs it, the tools are local, and the model (when a step needs one) is the on-device one. Both agent frameworks are driven over the local gateway; neither can reach a cloud model (their cloud model classes are forbidden by an architecture rule) and the app has no network permission to begin with. The emulator acceptance runs the exit-gate request with the network switched off.

## 7. As built in Phase 10
The two new screens work with Wi-Fi and mobile data off (`scripts/acceptance-phase10.ps1`, section D). The Privacy Dashboard reads the installed app's requested permissions from the package manager, so "this app cannot use the network" is shown from the system and not asserted by the app. The full emulator acceptance run (`scripts/acceptance.ps1`) includes the offline checks of Phases 6 and 7.

## Voice (planned, Phases 11 to 16)
Speech recognition and synthesis run from model files on the phone through one on-device engine (ADR-043). The platform recognizer and system TTS are not used because they can reach a network. Voice must pass the same offline tests with Wi-Fi and data off.
