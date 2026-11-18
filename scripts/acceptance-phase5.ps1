<#
  Phase 5 emulator acceptance, driven through the real screens: scripted agents run through the real engine, and the
  five mandatory scenarios (parallel, chain, hybrid, failure isolation, shared state) are shown passing on the Engine
  Demo. A slow scenario is watched on the Execution Monitor while it runs and is then cancelled. No model is involved.
  Requires the debug app (rebuilt: install.ps1 does not build) on a running emulator.
#>
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { & "$PSScriptRoot\screenshot.ps1" -Name phase5-failure | Out-Null; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2 }
function Get-Focus { (& $Adb shell dumpsys window | Select-String 'mCurrentFocus').Line }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
# The verdict a scenario card shows below its own button ("PASSED: ..." or "FAILED: ..."), or $null while it runs.
function Get-VerdictBelow { param([double]$ButtonY)
    $nodes = (Get-UiHierarchy).SelectNodes("//node[contains(@text, 'PASSED: ') or contains(@text, 'FAILED: ')]")
    foreach ($node in $nodes) { if ((Get-UiCenter $node).Y -gt $ButtonY) { return $node.text } }
    return $null }
function Wait-ForVerdict { param([string]$Button, [int]$Seconds = 60)
    $y = (Get-UiCenter (Get-UiNode $Button -Exact)).Y
    for ($i = 0; $i -lt $Seconds; $i++) { $v = Get-VerdictBelow $y; if ($v) { return $v }; Start-Sleep 1 }
    return $null }
# Slow, short swipes: a fast fling can carry a list past the row on a tall screen (seen on API 26).
function Scroll-To { param([string]$Text)
    for ($i = 0; $i -lt 10 -and -not (Get-UiNode $Text); $i++) { & $Adb shell input swipe 540 1400 540 700 600; Start-Sleep 1 } }
function Tap-Scrolling { param([string]$Text) Scroll-To $Text; Invoke-UiTap $Text }
function Scroll-ToTop { 1..3 | ForEach-Object { & $Adb shell input swipe 540 400 540 1700 250; Start-Sleep -Milliseconds 250 } }

& $Adb shell pm clear $AppId | Out-Null
Start-Sleep 2

# A. The Execution Monitor before anything has run
Start-App
Tap-Scrolling 'Execution Monitor'
Assert-That (Wait-ForText 'No plan has run yet') 'A1: the Execution Monitor says nothing has run yet'
& $Adb shell input keyevent KEYCODE_BACK | Out-Null

# B. The five mandatory scenarios, each judged by the engine's own checks
Start-App
Tap-Scrolling 'Engine Demo'
Assert-That (Wait-ForText 'Scripted agents, no model') 'B0: the Engine Demo opens'
$letters = @('A', 'B', 'C', 'D', 'E')
foreach ($letter in $letters) {
    Scroll-To "Run $letter"
    $button = "Run $letter"
    $y = (Get-UiCenter (Get-UiNode $button -Exact)).Y
    Invoke-UiTap $button -Exact
    $verdict = Wait-ForVerdict $button
    $n = $letters.IndexOf($letter) + 1
    Assert-That ($verdict -like 'PASSED: *') "B${n}: scenario $letter passed all its checks ($verdict)"
}
& "$PSScriptRoot\screenshot.ps1" -Name phase5-scenarios | Out-Null

# C. Watch a slow scenario on the Monitor while it runs, then see it finish
Tap-Scrolling 'Run W'
Scroll-ToTop
Tap-Scrolling 'Open Execution Monitor'
# One snapshot of the screen, so the three checks describe the same moment of the run.
$snapshot = Get-UiHierarchy
function Has-Text { param($Hierarchy, [string]$Text) $null -ne $Hierarchy.SelectSingleNode("//node[contains(@text, '$Text')]") }
Assert-That (Has-Text $snapshot 'Running') 'C1: the Monitor shows the plan as Running mid-run'
Assert-That (Has-Text $snapshot 'RUNNING') 'C2: at least one step is RUNNING'
Assert-That (Has-Text $snapshot 'PENDING') 'C3: later steps are still PENDING (the DAG is not finished)'
& "$PSScriptRoot\screenshot.ps1" -Name phase5-monitor-midrun | Out-Null
Assert-That (Wait-ForText 'Finished: SUCCESS' 30) 'C4: the Monitor shows the plan Finished: SUCCESS'
Assert-That ($null -ne (Get-UiNode 'after step')) 'C5: steps show what they waited for'
& "$PSScriptRoot\screenshot.ps1" -Name phase5-monitor-done | Out-Null
& $Adb shell input keyevent KEYCODE_BACK | Out-Null

# D. Cancel a running plan: every step ends CANCELLED
Scroll-ToTop
Tap-Scrolling 'Run W'
Scroll-ToTop
Tap-Scrolling 'Cancel the running scenario'
Assert-That (Wait-ForText 'cancelled' 10) 'D1: the Engine Demo says the scenario was cancelled'
Tap-Scrolling 'Open Execution Monitor'
Assert-That (Wait-ForText 'Finished: CANCELLED') 'D2: the Monitor shows the plan Finished: CANCELLED'
Assert-That ($null -ne (Get-UiNode 'CANCELLED')) 'D3: the steps that had not finished are CANCELLED'
Assert-That ($null -eq (Get-UiNode 'RUNNING')) 'D4: nothing is still shown as RUNNING after the cancel'
& "$PSScriptRoot\screenshot.ps1" -Name phase5-monitor-cancelled | Out-Null
& $Adb shell input keyevent KEYCODE_BACK | Out-Null

# E. The app is still healthy after all of that
Assert-That ((Get-Focus) -match $AppId) 'E1: the app is still in front, no crash'
Start-App
Tap-Scrolling 'Tool Testing'; Start-Sleep 1
Tap-Scrolling 'Device status'
Assert-That (Wait-ForText 'deviceModel') 'E2: Phase 3 regression: Device status still runs through the pipeline'

if ($failures.Count) { throw "Acceptance failed: $($failures -join '; ')" }
Write-Host "`nPhase 5 emulator acceptance: ALL PASSED"
