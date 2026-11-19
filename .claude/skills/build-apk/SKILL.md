---
name: build-apk
description: Build the Edge Agent APKs (debug and signed release, always both) and report where they are. Use when the user asks to build, rebuild or make the APK, e.g. to sideload onto their phone.
---

# Build the APKs

Always build BOTH variants, every time. Run from the repo root in PowerShell:

```powershell
./scripts/build.ps1                    # Debug
./scripts/build.ps1 -Variant Release   # Release, signed automatically
```

Each run assembles the app, runs detekt and lint, then verifies the manifest. The Release run also signs the APK
(apksigner, debug keystore) and verifies the signature. If any step fails, fix the root cause; never weaken a check.

Then print both APKs, with path, timestamp and size:

```powershell
Get-ChildItem app\build\outputs\apk\debug\app-debug.apk, app\build\outputs\apk\release\app-release-signed.apk | Select-Object FullName, LastWriteTime, @{n='MB';e={[math]::Round($_.Length/1MB,1)}}
```

Rules:
- The release must be signed. Report `app-release-signed.apk` only; never hand over `app-release-unsigned.apk` (a Gradle intermediate that `release-smoke.ps1` reads).
- Check the timestamps. If Gradle says everything is up to date, say the APK is unchanged rather than implying a fresh build.
- Do not run `scripts/install.ps1` unless asked; the user sideloads onto their own phone, with no adb to a real device (installing is only for emulators).
- Report the full absolute path of each APK so the user can copy it.
- The signing key is the debug keystore, fine for sideloading. Use a real release keystore before publishing.
- No git commands.
