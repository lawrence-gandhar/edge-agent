<#
  Phase 2 emulator acceptance, driven through the real Tool Testing screen (what a user would do):
  system control, notifications, the approval dialog, and accessibility across apps.
  Requires the debug app installed on a running emulator. Enables test access through adb (emulator only).
#>
. "$PSScriptRoot\ui.ps1"

$failures = @()
# Any unexpected error leaves a screenshot of what the screen looked like.
trap { & "$PSScriptRoot\screenshot.ps1" -Name phase2-failure | Out-Null; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2 }
function Open-ToolTesting { Start-App; Invoke-UiTapScrolling 'Tool Testing'; Start-Sleep 1 }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12, [switch]$Exact)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text -Exact:$Exact) { return $true }; Start-Sleep 1 }; return $false }
function Set-Field { param([string]$Label, [string]$Value)
    Invoke-UiTapScrolling $Label; & $Adb shell input keyevent KEYCODE_MOVE_END
    1..40 | ForEach-Object { & $Adb shell input keyevent KEYCODE_DEL }
    & $Adb shell input text $Value; & $Adb shell input keyevent KEYCODE_BACK; Start-Sleep -Milliseconds 400 }

& "$PSScriptRoot\grant-test-access.ps1"
& $Adb shell appops set $AppId RECEIVE_SENSITIVE_NOTIFICATIONS allow | Out-Null
Start-Sleep 3

# A. System control
Open-ToolTesting
Invoke-UiTapScrolling 'Device status'
Assert-That (Wait-ForText 'deviceModel') 'A1: Device status shows model, battery, volumes and network'
./scripts/screenshot.ps1 -Name phase2-device-status | Out-Null
Invoke-UiTapScrolling 'Set volume'
Assert-That (Wait-ForText '"ok":true') 'A2: Set volume MUSIC 50% reports ok'
Invoke-UiTapScrolling 'Flashlight on'; Start-Sleep 1
Assert-That ((Get-UiNode '"ok":true') -or (Get-UiNode 'Error')) 'A3: Flashlight returns a result (OK or a readable error), never a crash'
Invoke-UiTapScrolling 'Panel: WIFI'; Start-Sleep 2
$focus = (& $Adb shell dumpsys window | Select-String 'mCurrentFocus').Line
Assert-That ($focus -notmatch $AppId) 'A4: Wi-Fi settings panel opened outside the app'
& $Adb shell input keyevent KEYCODE_BACK | Out-Null

# B. Web search asks each time. Since Phase 3 the request is parked for the Approval Centre (the old local dialog is gone,
#    ADR-005); acceptance-phase3.ps1 drives the approval itself.
Open-ToolTesting
Set-Field 'Web search query' 'weather'
Invoke-UiTapScrolling 'Search web'
Assert-That (Wait-ForText 'Needs your approval') 'B1: web search is parked for approval (policy = ask each time) and nothing opens'
./scripts/screenshot.ps1 -Name phase2-approval-parked | Out-Null
$focus = (& $Adb shell dumpsys window | Select-String 'mCurrentFocus').Line
Assert-That ($focus -match $AppId) 'B2: the query was not handed to another app before approval'
& $Adb shell input keyevent KEYCODE_HOME | Out-Null

# C. Notifications
Open-ToolTesting
# Explicit component: since Android 8 an implicit broadcast cannot reach a manifest-declared receiver.
& $Adb shell am broadcast -n "$AppId/.debug.PostTestNotificationReceiver" --es title 'Alice' --es text 'LunchAtNoon' | Out-Null
Start-Sleep 3
Invoke-UiTapScrolling 'Read recent notifications'
Assert-That (Wait-ForText 'LunchAtNoon') 'C1: the posted notification is read with its real text (sensitive access allowed)'
Assert-That (-not (Get-UiNode 'contentHidden')) 'C2: content is not flagged hidden'
./scripts/screenshot.ps1 -Name phase2-notifications | Out-Null

# D. Accessibility across apps (delayed, so the Settings app is in front when the command runs)
Open-ToolTesting
# Android disables an app's accessibility service when the app is force-stopped (Open-ToolTesting does that).
& "$PSScriptRoot\grant-test-access.ps1" | Out-Null
Start-Sleep 4
Invoke-UiTapScrolling 'Run accessibility commands after 5 s'
Invoke-UiTapScrolling 'Read screen'
& $Adb shell input keyevent KEYCODE_HOME | Out-Null
Invoke-AdbQuiet shell am start -a android.settings.SETTINGS
Start-Sleep 8
Invoke-AdbQuiet shell am start -n "$AppId/.MainActivity"
Assert-That (Wait-ForText 'com.android.settings' 5) 'D1: Read screen captured the Settings app while it was in front'
./scripts/screenshot.ps1 -Name phase2-read-screen | Out-Null

& "$PSScriptRoot\grant-test-access.ps1" -Revoke
if ($failures.Count) { throw "Acceptance failed: $($failures -join '; ')" }
Write-Host "`nPhase 2 emulator acceptance: ALL PASSED"
