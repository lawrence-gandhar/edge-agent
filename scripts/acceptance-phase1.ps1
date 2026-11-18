<# Phase 1 emulator acceptance: permission state vs real OS, settings persistence across process death,
   capability probing, and navigation. Requires the app installed on a running emulator. #>
. "$PSScriptRoot\ui.ps1"

$failures = @()
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2 }
function Show-Permissions { Start-App; Invoke-UiTapScrolling 'Permissions' ; Start-Sleep 1 }

# A. Permission granted -> Permissions screen shows Granted for notifications
& $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS
Show-Permissions
Assert-That ($null -ne (Get-UiNode 'Granted' -Exact)) 'A: notifications granted shows "Granted"'
Assert-That ($null -eq (Get-UiNode 'Grant' -Exact)) 'A: no in-app Grant button when already granted'
./scripts/screenshot.ps1 -Name phase1-permissions-granted | Out-Null

# B. Revoke (the OS kills the process) -> relaunch shows Not granted and offers Grant
& $Adb shell pm revoke $AppId android.permission.POST_NOTIFICATIONS
Show-Permissions
Assert-That ($null -ne (Get-UiNode 'Not granted' -Exact)) 'B: revoked permission shows "Not granted"'
Assert-That ($null -ne (Get-UiNode 'Grant' -Exact)) 'B: Grant button offered when requestable'
Assert-That ($null -ne (Get-UiNode 'Open settings' -Exact)) 'B: Open settings button present'
./scripts/screenshot.ps1 -Name phase1-permissions-revoked | Out-Null

# B2. Open settings deep link leaves our app for the system Settings (never grants silently)
Invoke-UiTap 'Open settings' -Exact
Start-Sleep 2
$focus = (& $Adb shell dumpsys window | Select-String 'mCurrentFocus').Line
Assert-That ($focus -notmatch $AppId) "B2: Open settings opened a system screen ($($focus.Trim()))"
& $Adb shell input keyevent KEYCODE_BACK | Out-Null

# C. Settings persist across process death
Start-App; Invoke-UiTapScrolling 'Settings' -MaxScrolls 8; Start-Sleep 1
Invoke-UiTap 'Disabled' -Exact
& $Adb shell am force-stop $AppId | Out-Null
Start-App; Invoke-UiTapScrolling 'Settings' -MaxScrolls 8; Start-Sleep 1
Assert-That (Test-UiSelected 'Disabled') 'C: network policy "Disabled" still selected after process kill'
Assert-That (-not (Test-UiSelected 'Ask each time')) 'C: default policy no longer selected'
./scripts/screenshot.ps1 -Name phase1-settings-persisted | Out-Null
# restore default so reruns start clean
Invoke-UiTap 'Ask each time' -Exact

# D. Capabilities are really probed (no row still says "Not probed yet")
Start-App
foreach ($i in 1..8) { Invoke-UiScrollDown }
Start-Sleep 1
Assert-That ($null -eq (Get-UiNode 'Not probed yet')) 'D: capability probes have run (no "Not probed yet")'
Assert-That ($null -ne (Get-UiNode 'available')) 'D: capability summary visible'
./scripts/screenshot.ps1 -Name phase1-capabilities | Out-Null

if ($failures.Count) { throw "Acceptance failed: $($failures -join '; ')" }
Write-Host "`nPhase 1 emulator acceptance: ALL PASSED"
