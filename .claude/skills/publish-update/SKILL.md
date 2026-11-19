---
name: publish-update
description: Publish a new Edge Agent release for the in-app updater (new version number, signed APK, version.json) and serve it so the phone can update itself. Use when the user asks to publish, release, ship or push an update, or says the app's update check shows 404 or "nothing published".
---

# Publish an update for the in-app updater (ADR-051)

The folder is `%USERPROFILE%\edge-agent-updates` unless the user names another. Run from the repo root in PowerShell.

1. **Publish.** This raises the release number in `version.properties`, builds Debug and the signed Release, and writes `version.json` plus `edge-agent-<version>.apk` into the folder:
   ```powershell
   ./scripts/publish-update.ps1 -Dest "$env:USERPROFILE\edge-agent-updates" -Notes "<one line: what changed>"
   ```
   Ask the user for the notes if they gave none; keep them short. Use `-NoBump` only if they say the version was already raised.
2. **Check the files.** `version.json` must exist next to the APK, and its `versionName` must be higher than what is installed on the phone (the script raises it by one). Print the version, size and sha256.
3. **Serve the folder on port 8080, not 8000** (8000 is the user's speech server). First stop anything already listening on 8080, then start it in the background:
   ```powershell
   Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue | ForEach-Object { Stop-Process -Id $_.OwningProcess -Force }
   python -m http.server 8080 --bind 0.0.0.0 --directory "$env:USERPROFILE\edge-agent-updates"
   ```
   Run the server with `run_in_background`. Then check `curl.exe -s http://localhost:8080/version.json` shows the JSON.
4. **Tell the user how the phone reaches it.** Do not start ngrok yourself unless asked.
   - Same Wi-Fi: address `http://<PC LAN IP>:8080` (find it with `ipconfig`); Windows Firewall may ask to allow Python.
   - From anywhere: `ngrok http 8080` (a second tunnel next to the speech one, see the ngrok config with `tunnels:` entries), then use the `https://….ngrok-free.app` address it prints. Test `curl.exe -s <address>/version.json` before the phone.
   - On the phone: Settings > App updates > Update address (no `/version.json`, no trailing path) > Save address > Agree > Check now.
5. **Report** the version published, the APK path (`%USERPROFILE%\edge-agent-updates\edge-agent-<version>.apk`), and the signed release path in `app\build\outputs\apk\release\app-release-signed.apk`.

Rules:
- The release must be signed with the same key as the installed app (build.ps1 signs with `%USERPROFILE%\.android\debug.keystore`). Never change or regenerate that key; a different key breaks updating until one manual reinstall.
- The first build that contains the updater (1.0.1) must be installed by hand once; every later release is an update.
- A 404 ("Nothing published there yet") means the address does not serve `version.json`: usually it points at the speech server on 8000 or at an empty folder. Check `curl.exe -s <address>/version.json` first.
- Do not run `scripts/install.ps1`; the user installs on their own phone. No git commands.
