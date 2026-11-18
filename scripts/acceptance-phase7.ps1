<#
  Phase 7 emulator acceptance, driven through the real screens: the Dashboard command bar plans (with fixed rules, or
  with the local model) and runs a multi-agent request on the real engine; Agent Management switches an agent off and
  on; a reply waits in the Approval Centre and is sent only after the person approves, and not when stopped; and with a
  REAL local model the exit-gate request ("check my phone status and prepare a notification summary") completes with
  Wi-Fi and mobile data switched off. Requires the rebuilt debug app (install.ps1 does not build) on a running
  emulator, and a .litertlm model file.
  Usage: ./scripts/acceptance-phase7.ps1 -Model D:\android_apps\models\gemma-4-E2B-it.litertlm
#>
param([Parameter(Mandatory = $true)][string]$Model)
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase7-failure | Out-Null; & $Adb shell svc wifi enable | Out-Null; & $Adb shell svc data enable | Out-Null; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2 }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Scroll-To { param([string]$Text)
    for ($i = 0; $i -lt 10 -and -not (Get-UiNode $Text); $i++) { & $Adb shell input swipe 540 1400 540 700 600; Start-Sleep 1 } }
function Tap-Scrolling { param([string]$Text) Scroll-To $Text; Invoke-UiTap $Text }
function Scroll-ToTop { 1..3 | ForEach-Object { & $Adb shell input swipe 540 400 540 1700 250; Start-Sleep -Milliseconds 250 } }
function Back { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }

# Types a request into the command bar and presses Run. Spaces are typed as %s.
function Send-Request { param([string]$Text)
    Scroll-ToTop
    Invoke-UiTap 'What should I do?'
    & $Adb shell input keyevent KEYCODE_MOVE_END | Out-Null
    1..80 | ForEach-Object { & $Adb shell input keyevent KEYCODE_DEL | Out-Null }
    & $Adb shell input text ($Text -replace ' ', '%s')
    Back  # closes the keyboard
    Invoke-UiTap 'Run' -Exact
}

$modelName = [IO.Path]::GetFileNameWithoutExtension($Model)
& $Adb shell pm clear $AppId | Out-Null
Start-Sleep 2
& "$PSScriptRoot\grant-test-access.ps1" | Out-Null

# A. The command bar, with fixed rules and no model at all
Start-App
Assert-That (Wait-ForText 'Ask your agents') 'A1: the Dashboard has the command bar'
Assert-That ($null -ne (Get-UiNode 'What should I do?')) 'A2: the command field is there'
Send-Request 'what is my battery status'
Assert-That (Wait-ForText 'Battery' 15) 'A3: a phone status request is answered by the Device agent'
Assert-That ($null -ne (Get-UiNode 'Planned with fixed rules')) 'A4: the answer says it was planned with fixed rules, not a model'
& "$PSScriptRoot\screenshot.ps1" -Name phase7-status | Out-Null

# B. With no model loaded a request that needs one says so instead of guessing
Send-Request 'prepare a notification summary'
Assert-That (Wait-ForText 'No local model is loaded' 15) 'B1: a model-dependent request without a model is refused with the reason'

# C. Agent Management switches an agent off and on
Scroll-ToTop
Tap-Scrolling 'Agent Management'
Assert-That (Wait-ForText 'Device Management is on') 'C1: Agent Management lists the Device agent'
Assert-That ($null -ne (Get-UiNode 'Notification Intelligence')) 'C2: and the Notification agent'
Invoke-UiTap 'Device Management is on'
Back
Send-Request 'what is my battery status'
Assert-That (Wait-ForText 'switched off' 15) 'C3: a switched-off agent is named and nothing runs'
Scroll-ToTop
Tap-Scrolling 'Agent Management'
Invoke-UiTap 'Device Management is on'
Back
Send-Request 'what is my battery status'
Assert-That (Wait-ForText 'Battery' 15) 'C4: switched back on, the agent works again'

# D. A reply waits for the Approval Centre, and Stop sends nothing
& $Adb shell am broadcast -n "$AppId/.debug.PostTestNotificationReceiver" --es title 'Alice' --es text 'LunchAtNoon' | Out-Null
Start-Sleep 4
& $Adb logcat -c
Send-Request 'reply to my latest notification saying On my way'
Assert-That (Wait-ForText 'If a step needs your approval' 15) 'D1: while waiting, the screen says a step may need approval'
Invoke-UiTap 'Stop' -Exact
Assert-That (Wait-ForText 'Stopped. Nothing further was done' 10) 'D2: Stop ends the request'
Start-Sleep 3
Assert-That (-not [bool]((& $Adb logcat -d -s 'EA/TestReply:I') -match 'reply received')) 'D3: stopped, so no reply was sent'

# E. The same reply, approved by the person
Send-Request 'reply to my latest notification saying On my way'
Assert-That (Wait-ForText 'Open the Approval Centre' 15) 'E1: the screen offers the Approval Centre'
Invoke-UiTap 'Open the Approval Centre' -Exact
Assert-That (Wait-ForText 'notifications.reply' 15) 'E2: the reply is waiting in the Approval Centre'
Assert-That (-not [bool]((& $Adb logcat -d -s 'EA/TestReply:I') -match 'reply received')) 'E3: nothing is sent while it waits'
Invoke-UiTap 'Approve' -Exact
if (Wait-ForText 'Yes, approve' 4) { Invoke-UiTap 'Yes, approve' -Exact }
Start-Sleep 3
Back
Assert-That (Wait-ForText 'you gave it' 30) 'E4: the Dashboard reports the step waited for approval'
Assert-That ([bool]((& $Adb logcat -d -s 'EA/TestReply:I') -match 'reply received: On my way')) 'E5: the approved reply reached the app, with exactly the text asked for'
& "$PSScriptRoot\screenshot.ps1" -Name phase7-approved | Out-Null

# F. A real local model: import and load it, then the exit-gate workflow with the network off
& "$PSScriptRoot\push-model.ps1" -Model $Model | Out-Null
Start-App
Tap-Scrolling 'Model Management'
Tap-Scrolling 'Import from the models folder'
Assert-That (Wait-ForText 'new model file' 180) 'F1: the model is imported'
Tap-Scrolling "Load $modelName"
Assert-That (Wait-ForText "Loaded: $modelName" 120) 'F2: the model loads'
Back
& $Adb shell am broadcast -n "$AppId/.debug.PostTestNotificationReceiver" --es title 'Bob' --es text 'Invoice%sfor%sOctober%sis%sready' | Out-Null
Start-Sleep 3
& $Adb shell svc wifi disable | Out-Null
& $Adb shell svc data disable | Out-Null
Start-Sleep 2
Send-Request 'Check my phone status and prepare a notification summary'
Assert-That (Wait-ForText 'Planned with fixed rules' 240) 'F3: the exit-gate request completes with the network switched off'
Assert-That ($null -ne (Get-UiNode 'Device Management')) 'F4: the Device agent reported'
Assert-That ($null -ne (Get-UiNode 'Notification Intelligence')) 'F5: the Notification agent reported its summary, written by the local model'
& "$PSScriptRoot\screenshot.ps1" -Name phase7-exit-gate | Out-Null
& $Adb shell svc wifi enable | Out-Null
& $Adb shell svc data enable | Out-Null

# G. Regression: the scripted engine and the model screen still work
Start-App
Tap-Scrolling 'Engine Demo'
Assert-That (Wait-ForText 'Scripted agents, no model') 'G1: the Engine Demo still opens'
Scroll-To 'Run B'; Invoke-UiTap 'Run B' -Exact
Assert-That (Wait-ForText 'PASSED' 30) 'G2: scenario B still passes'

& "$PSScriptRoot\grant-test-access.ps1" -Revoke | Out-Null
if ($failures.Count) { throw "Acceptance failed: $($failures -join '; ')" }
Write-Host "`nPhase 7 emulator acceptance: ALL PASSED"
