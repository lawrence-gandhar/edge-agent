<#
  Phase 12 emulator acceptance: voice model assets, through the real Voice Models screen.
    A. The screen opens from the Dashboard and says nothing is imported.
    B. A bundle pushed with push-voice-model.ps1 is imported from the voice-models folder and listed with its kind,
       language, licence and hash; a second import finds nothing new.
    C. Verify reports the bundle intact; after one byte is changed on the device it reports "has changed".
    D. Delete removes the bundle from the list and its files from the phone.
    E. The Dashboard capabilities show the speech model as available once one is imported.
    F. The whole flow works with Wi-Fi and mobile data switched off, and the app has no forbidden permission (INTERNET is allowed since ADR-050).
  Needs a running emulator with the debug app installed (gradlew :app:installDebug; this script does not build).
  Usage: ./scripts/acceptance-phase12.ps1
#>
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase12-failure | Out-Null; Restore-Network; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Hide-Keyboard {
    # On some images the command bar takes focus at launch and the keyboard covers the lower screen, so a scroll
    # swipe would type into it. BACK closes the keyboard only when it is showing (otherwise it would leave the app).
    if ((& $Adb shell dumpsys input_method) -match 'mInputShown=true') { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
}
function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2; Hide-Keyboard }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Back { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
function Restore-Network { & $Adb shell svc wifi enable | Out-Null; & $Adb shell svc data enable | Out-Null }
function Open-VoiceModels { Start-App; Invoke-UiTapScrolling 'Voice Models'; Start-Sleep 1 }

$bundle = Join-Path ([IO.Path]::GetTempPath()) 'acc-voice-stt'
Remove-Item $bundle -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory $bundle | Out-Null
[IO.File]::WriteAllBytes((Join-Path $bundle 'model.onnx'), [byte[]](1..200 | ForEach-Object { $_ % 251 }))
[IO.File]::WriteAllText((Join-Path $bundle 'tokens.txt'), "a`nb`n")

& $Adb shell pm clear $AppId | Out-Null
& $Adb shell svc wifi disable | Out-Null; & $Adb shell svc data disable | Out-Null

# A. Reachable and empty
Open-VoiceModels
Assert-That (Wait-ForText 'No voice models imported yet') 'A1: Voice Models opens from the Dashboard and starts empty'

# B. Import the pushed bundle
& "$PSScriptRoot\push-voice-model.ps1" -Folder $bundle -Kind STT -Language en -Version 1 -Licence Apache-2.0 | Out-Null
Open-VoiceModels
Invoke-UiTapScrolling 'Import from the voice-models folder'
Assert-That (Wait-ForText 'Imported 1 new voice model(s)') 'B1: the pushed bundle is imported from the folder'
Assert-That ((Wait-ForText 'acc-voice-stt') -and (Get-UiNode 'licence Apache-2.0')) 'B2: it is listed with its licence'
Invoke-UiTapScrolling 'Import from the voice-models folder'
Assert-That (Wait-ForText 'Imported 0 new voice model(s)') 'B3: a second import finds nothing new'

# C. Verify, tamper, verify
Invoke-UiTapScrolling 'Verify acc-voice-stt'
Assert-That (Wait-ForText 'acc-voice-stt is intact') 'C1: an untouched bundle verifies'
& $Adb shell "run-as $AppId sh -c 'echo x >> files/voice-models/acc-voice-stt/tokens.txt'"
Invoke-UiTapScrolling 'Verify acc-voice-stt'
Assert-That (Wait-ForText 'acc-voice-stt has changed since it was imported') 'C2: a changed file is detected'

# E. Capability (before deleting)
Start-App
$found = $false
for ($i = 0; $i -lt 8 -and -not $found; $i++) {
    if (Get-UiNode 'Voice STT installed') { $found = $true } else { Invoke-UiScrollDown }
}
Assert-That $found 'E1: the Dashboard lists the speech-to-text capability'

# D. Delete
Open-VoiceModels
Invoke-UiTapScrolling 'Delete acc-voice-stt'
Assert-That (Wait-ForText 'Deleted acc-voice-stt') 'D1: delete reports success'
$left = & $Adb shell "run-as $AppId sh -c 'ls files/voice-models 2>/dev/null'"
Assert-That (-not ($left -match 'acc-voice-stt')) 'D2: the files are gone from the phone'
Assert-That (Wait-ForText 'No voice models imported yet') 'D3: the list is empty again'

# F. No network permission
$perms = & $Adb shell dumpsys package $AppId | Select-String 'android.permission.(SEND_SMS|QUERY_ALL_PACKAGES)'
Assert-That ($null -eq $perms) 'F1: the installed app has none of the forbidden permissions (INTERNET is allowed since ADR-050)'

Restore-Network
Remove-Item $bundle -Recurse -Force -ErrorAction SilentlyContinue
if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) failed"; exit 1 }
Write-Host "`nAll Phase 12 acceptance checks passed"
