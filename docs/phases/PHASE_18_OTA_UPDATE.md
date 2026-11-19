# Phase 18 — Over-the-air update from the person's own server

## 1. Goal and exit gate
Every release has its own version number. The app tells the person when a newer version exists ("Version 1.0.7 is available. Update?"), and on Yes it downloads and installs it with no file handling, no uninstall and no change to any saved setting. Added by the owner on 2026-11-18, revised the same day (versioned releases, automatic notification).
**Exit gate:** all gates green; on the API 35 emulator build N is installed, a release N+1 is published, the app posts the notification on its own, Yes downloads and installs it, and every saved setting (server addresses, toggles) is unchanged afterwards. A fresh install makes no update request until the person saves an update address and agrees. Then STOP for owner approval and tell the owner to run /compact.

## 2. Status
`APPROVED` by the owner on 2026-11-18 (see IMPLEMENTATION_STATUS.md). Started 2026-11-18 on the owner's reply "start"; built and verified the same day.

## 3. Prerequisites
Phase 17 `APPROVED`. ADR-051. Already in place (not part of this phase): `versionCode` rises with every build and every build is signed with the same key, so an APK installs as an update and keeps data (L146).

## 4. Scope
**In:**
- **Release versions:** `version.properties` (`major.minor` set by hand, `release` number bumped by `publish-update.ps1`); `versionName` = `major.minor.release`, `versionCode` stays the rising number; every published release has a new `versionName`, optional release notes in `version.json`.
- **Notification:** a once-a-day WorkManager check (Wi-Fi only, battery not low) that posts "Version X is available. Update?" on a new notification channel; tapping it opens an update dialog with the notes and Update / Not now / Skip this version.
- **Update:** Yes downloads (progress, cancel) and installs; domain `AppUpdater`, `UpdateOffer`, `UpdateState`, settings `appUpdateUrl`, `updateConsentedTo`, `skippedVersionCode`, `updateCheckEnabled` (default off until the person saves an address and agrees).
- New module `:update` (`VersionManifest`, `UpdateDownloader`, `ApkVerifier`, `PackageInstallerGateway`, the check worker); Settings "App update" card (address with recent-address chips, "Check now", daily-check switch, installed version); consent naming the host; manifest `REQUEST_INSTALL_PACKAGES`; Privacy Dashboard line; Konsist rules (only `:update` and `:remote:ollama` open connections; only `:app` knows `:update`); `scripts/publish-update.ps1`; `scripts/acceptance-phase18.ps1`.
**Out:** forced updates, delta updates, release channels, a real release key (a one-time manual reinstall when the owner chooses it), model-file updates, a hosted update service.

## 5. Implementation steps
1. Docs and decision (this file, ADR-051).
2. Version numbering: `version.properties`, `app/build.gradle.kts`, `publish-update.ps1`.
3. Domain contracts and the new settings keys in DataStore.
4. `:update` with MockWebServer and fake-gateway tests.
5. Worker, notification, `:app` wiring (`UpdateModule`), manifest permission.
6. Settings card, update dialog, consent, Privacy Dashboard line.
7. Architecture rules with a planted-violation proof.
8. Gates, emulator acceptance, docs.

## 6. Test plan
Unit: manifest parsing (good, missing field, bad number); version compare; skipped version not offered again but a newer one is; sha256 or size mismatch rejected; different package or signer rejected; plain http to a public host and redirects refused; no request before consent or with the switch off; worker posts one notification per new version (not daily repeats); cached file removed after install or failure. Konsist. Emulator `acceptance-phase18.ps1`: install N, save settings, publish N+1 to a folder served on 10.0.2.2, run the worker, see the notification, tap Yes, confirm the system prompt, assert the new versionName and unchanged settings with no uninstall; wrong-signature APK refused with a clear message; no network shows a clear error.

## 7. Common acceptance criteria
- [x] compile, detekt, lint, Konsist, `verify-manifest.ps1` clean
- [x] unit tests pass; both builds (debug and signed release) produced
- [x] emulator: Update now installs N+1 over N, settings kept; a release signed with another key is refused (the background run and its notification are not proved on the emulator, L148)
- [x] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS and this plan's as-built notes updated; status AWAITING_APPROVAL

## 8. Risks
Losing or changing the signing key breaks OTA until one manual reinstall; Android shows its own install prompt (a normal app cannot install silently; Android 12 and later may skip it for later updates once this app is the installer of record, but that is not guaranteed) and needs "Install unknown apps" allowed once; the build that first holds the updater must be installed by hand; the daily check is a background network call, so it is off until the person agrees and Android may delay it (battery saver, Doze); an update over live data needs Room migrations (no destructive fallback exists, keep it so); a compromised update host can only offer APKs signed with the same key, which is why the signature, not the checksum, is the trust anchor.

## 9. Design
See ADR-051. **Check.** `UpdateCheckWorker` (unique periodic, 24 h, unmetered, battery not low) reads `<address>/version.json` (`versionCode`, `versionName`, `apk`, `sizeBytes`, `sha256`, `notes`); it offers only a `versionCode` higher than the installed `longVersionCode` and not skipped, and posts one notification per version. **Update.** Yes streams the APK to `cacheDir/updates/` with progress and cancel; checks size and sha256; checks with `PackageManager.getPackageArchiveInfo(GET_SIGNING_CERTIFICATES)` that package name and signing certificate match the running app and the version is higher; installs through a `PackageInstaller` session (no FileProvider), handling `STATUS_PENDING_USER_ACTION`; deletes the cached file. **Settings** live in DataStore with defaults, so they are untouched by the replace. **Publishing.** `publish-update.ps1 -Dest <folder> [-Notes "..."]` bumps `release` in `version.properties`, builds both variants, copies `app-release-signed.apk`, reads version fields with `aapt2 dump badging`, writes `version.json`; the owner serves the folder (for example `python -m http.server 8000` and `ngrok http 8000`).

## 10. As built
Plan followed. Differences: the worker, notifier and scheduling live in `:app` (`appupdate` package) because workers are built from the app's graph, and `:update` holds only the network, file and installer code; the dialog is shown by `UpdatePromptRoute` in `MainActivity`; the app also checks when it opens (always after a tap on the notification, otherwise only if the daily check is on) so a user who denied notifications still sees the question; a failed check is shown on the card only, a failed install in the dialog. `UpdateHttp` uses the enqueue style because the Konsist rule reserves `.execute(` for tools. Emulator proof: `scripts/acceptance-phase18.ps1` (A wrong key refused, B update installed 1.0.2 to 1.0.3 with no uninstall, C address, agreement and installed version after the update).
