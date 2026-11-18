---
name: build-apk
description: Build the Edge Agent APK (debug by default, release on request) and report where it is. Use when the user asks to build, rebuild or make the APK, e.g. to sideload onto their phone.
---

# Build the APK

Run from the repo root in PowerShell:

```powershell
./scripts/build.ps1            # Debug (default)
./scripts/build.ps1 -Variant Release
```

This assembles the app, runs detekt and lint, then verifies the manifest. If any step fails, fix the root cause; never weaken a check.

Then print the APK path and size:

```powershell
Get-ChildItem app\build\outputs\apk\debug -Filter *.apk | Select-Object FullName, @{n='MB';e={[math]::Round($_.Length/1MB,1)}}
```

(use `release` in the path for a Release build)

Rules:
- Do not run `scripts/install.ps1` unless asked; the user sideloads onto their own phone, with no adb to a real device (installing is only for emulators).
- Report the full absolute path of the APK so the user can copy it.
- No git commands.
