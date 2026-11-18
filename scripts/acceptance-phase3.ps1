<#
  Phase 3 emulator acceptance, driven through the real screens (what a person would do): every tool call goes
  through the security pipeline, sensitive calls wait in the Approval Centre, critical ones are refused, and the
  audit log shows what happened. Also re-runs the Phase 2 checks that the new pipeline changed.
  Requires the debug app installed on a running emulator. Enables test access through adb (emulator only).
#>
. "$PSScriptRoot\ui.ps1"

$failures = @()
# Any unexpected error leaves a screenshot of what the screen looked like.
trap { & "$PSScriptRoot\screenshot.ps1" -Name phase3-failure | Out-Null; throw }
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
function Get-Focus { (& $Adb shell dumpsys window | Select-String 'mCurrentFocus').Line }

& "$PSScriptRoot\grant-test-access.ps1"
& $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS | Out-Null
Start-Sleep 3

# A. System control through the pipeline (low and medium risk: allowed, no approval)
Open-ToolTesting
Invoke-UiTapScrolling 'Device status'
Assert-That (Wait-ForText 'deviceModel') 'A1: Device status runs through the pipeline and shows model, battery, volumes, network'
Invoke-UiTapScrolling 'Set volume'
Assert-That (Wait-ForText '"ok":true') 'A2: Set volume MUSIC 50% runs without approval and reports ok'
Set-Field 'Volume percent' '500'
Invoke-UiTapScrolling 'Set volume'
Assert-That (Wait-ForText 'INVALID_ARGS') 'A3: an out-of-range volume is rejected by the validator with a readable error'
Invoke-UiTapScrolling 'Flashlight on'; Start-Sleep 1
Assert-That ((Get-UiNode '"ok":true') -or (Get-UiNode 'Error')) 'A4: Flashlight returns a result (ok or a readable error), never a crash'
Invoke-UiTapScrolling 'Panel: WIFI'; Start-Sleep 2
Assert-That ((Get-Focus) -notmatch $AppId) 'A5: Wi-Fi settings panel opened outside the app'
& $Adb shell input keyevent KEYCODE_BACK | Out-Null

# B. Approval through the Approval Centre (web search is "ask each time" under the default network policy)
Open-ToolTesting
Set-Field 'Web search query' 'weather'
Invoke-UiTapScrolling 'Search web'
Assert-That (Wait-ForText 'Needs your approval') 'B1: web search parks in "Needs your approval" and nothing opens'
Assert-That ((Get-Focus) -match $AppId) 'B2: the browser was not opened before approval'
Assert-That (-not (Get-UiNode 'Run approved action' -Exact) -or (Get-UiNode 'Waiting for you to decide')) 'B3: the run button is not usable before a decision'
./scripts/screenshot.ps1 -Name phase3-waiting | Out-Null
Invoke-UiTap 'Open Approval Centre' -Exact
Assert-That (Wait-ForText 'web.search' 8) 'B4: the Approval Centre lists the pending web.search request'
Assert-That ($null -ne (Get-UiNode 'weather')) 'B5: the request shows exactly what will be allowed (the query)'
# No screenshot here on purpose: the Approval Centre is FLAG_SECURE, so a capture is solid black (checked in F).
Invoke-UiTap 'Deny' -Exact
Start-Sleep 1
Assert-That (Wait-ForText 'Nothing waiting' 6) 'B6: Deny removes the request from Pending'
& $Adb shell input keyevent KEYCODE_BACK | Out-Null
Assert-That (Wait-ForText 'You denied this request' 6) 'B7: Tool Testing reports the denial and cannot run it'
Invoke-UiTap 'Cancel' -Exact

Invoke-UiTapScrolling 'Search web'
Assert-That (Wait-ForText 'Needs your approval') 'B8: a new attempt asks again (a denial is never remembered as consent)'
Invoke-UiTap 'Open Approval Centre' -Exact
Wait-ForText 'web.search' 8 | Out-Null
Invoke-UiTap 'Approve' -Exact
Start-Sleep 1
& $Adb shell input keyevent KEYCODE_BACK | Out-Null
Assert-That (Wait-ForText 'Approved. Press' 6) 'B9: after approval the parked call can be run'
Invoke-UiTap 'Run approved action' -Exact
Start-Sleep 3
Assert-That ((Get-Focus) -notmatch $AppId) 'B10: Run approved action carries it out once (the query is handed to another app)'
& $Adb shell input keyevent KEYCODE_HOME | Out-Null

# C. Critical actions are refused outright; nobody is asked
Open-ToolTesting
& "$PSScriptRoot\grant-test-access.ps1" | Out-Null   # force-stop (above) switches the accessibility service off
Start-Sleep 4
Set-Field 'Element text or id' 'Pay now'
Invoke-UiTapScrolling 'Click element'
Assert-That (Wait-ForText 'Denied') 'C1: clicking "Pay now" is denied by policy'
Assert-That (-not (Get-UiNode 'Needs your approval')) 'C2: no approval request is created for a critical action'
./scripts/screenshot.ps1 -Name phase3-critical-denied | Out-Null

# D. The audit log shows every outcome
& $Adb shell input keyevent KEYCODE_BACK | Out-Null
Start-App
Invoke-UiTapScrolling 'Approval Centre'
Invoke-UiTap 'Audit log' -Exact
Assert-That (Wait-ForText 'policy denied' 6) 'D1: the audit log lists the refused critical click'
Assert-That ($null -ne (Get-UiNode 'approval requested')) 'D2: the audit log lists the approval request'
Assert-That ($null -ne (Get-UiNode 'invalid arguments')) 'D3: the audit log lists the rejected volume call'
Invoke-UiTap 'History' -Exact
Assert-That ((Get-UiNode 'denied') -and (Get-UiNode 'consumed')) 'D4: History shows the denied request and the approved-and-used one'

# E. The approval notification opens the Approval Centre (and has no Approve button)
Open-ToolTesting
Set-Field 'Web search query' 'notify me'
Invoke-UiTapScrolling 'Search web'
Wait-ForText 'Needs your approval' | Out-Null
& $Adb shell input keyevent KEYCODE_HOME | Out-Null
Start-Sleep 1
& $Adb shell cmd statusbar expand-notifications | Out-Null
Start-Sleep 2
$note = Get-UiNode 'An action needs your approval'
Assert-That ($null -ne $note) 'E1: a heads-up notification announces the waiting request'
Assert-That (-not (Get-UiNode 'Approve' -Exact)) 'E2: the notification itself has no Approve action'
if ($note) { Invoke-UiTap 'An action needs your approval'; Start-Sleep 2 }
Assert-That (Wait-ForText 'Approval Centre' 6) 'E3: tapping the notification opens the Approval Centre'

# F. The Approval Centre is a secure window (no screenshots, no Recents thumbnail)
$flags = (& $Adb shell dumpsys window windows | Select-String 'com.personal.edgeagent/.*MainActivity' -Context 0,12 | Out-String)
Assert-That ($flags -match 'SECURE') 'F1: the Approval Centre window carries FLAG_SECURE'
& $Adb shell input keyevent KEYCODE_BACK | Out-Null

# G. Phase 2 regression: accessibility across apps through the pipeline
Open-ToolTesting
& "$PSScriptRoot\grant-test-access.ps1" | Out-Null
Start-Sleep 4
Invoke-UiTapScrolling 'Run accessibility commands after 5 s'
Invoke-UiTapScrolling 'Read screen'
& $Adb shell input keyevent KEYCODE_HOME | Out-Null
Invoke-AdbQuiet shell am start -a android.settings.SETTINGS
Start-Sleep 8
Invoke-AdbQuiet shell am start -n "$AppId/.MainActivity"
Assert-That (Wait-ForText 'com.android.settings' 5) 'G1: Read screen captured the Settings app while it was in front'

# H. Phase 2 regression: a posted notification is read through the pipeline
Open-ToolTesting
& $Adb shell appops set $AppId RECEIVE_SENSITIVE_NOTIFICATIONS allow | Out-Null
& $Adb shell am broadcast -n "$AppId/.debug.PostTestNotificationReceiver" --es title 'Alice' --es text 'LunchAtNoon' | Out-Null
Start-Sleep 3
Invoke-UiTapScrolling 'Read recent notifications'
Assert-That (Wait-ForText 'LunchAtNoon') 'H1: the posted notification is read with its real text'

& "$PSScriptRoot\grant-test-access.ps1" -Revoke
if ($failures.Count) { throw "Acceptance failed: $($failures -join '; ')" }
Write-Host "`nPhase 3 emulator acceptance: ALL PASSED"
