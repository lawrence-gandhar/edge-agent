<#
  Phase 8 emulator acceptance. The exit gate is a workflow that survives the death of the application process, shown
  twice, with two different ways of dying:
    1. THROUGH THE SCREEN: the Recovery Demo is started with the Run button, and the app process is killed with SIGKILL
       (the way the system kills one for memory, not a polite stop) while two of its steps are running;
    2. THROUGH THE TEST RUNNER: an instrumented method starts the demo and returns; ending the instrumentation kills
       the app process.
  After each, a new process starts, runs recovery on its own at start-up, and the instrumented method `verify` checks
  that the finished step was not run again, the safe step was, the step with a recorded action was handed to the
  person and not repeated, and that the action happened exactly once (journal, audit log and stored counters).
  The real screens are then used to read the outcome, create a workflow through the form and run it, and to use the
  Shared Memory screen (remember, inspect, delete). Needs a running emulator with the rebuilt debug app and its test
  APK installed (gradlew :app:installDebug :app:installDebugAndroidTest; this script does not build).
  Usage: ./scripts/acceptance-phase8.ps1
#>
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase8-failure | Out-Null; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2 }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Scroll-To { param([string]$Text)
    for ($i = 0; $i -lt 12 -and -not (Get-UiNode $Text); $i++) { & $Adb shell input swipe 540 1400 540 700 600; Start-Sleep 1 } }
function Tap-Scrolling { param([string]$Text, [switch]$Exact) Scroll-To $Text; Invoke-UiTap $Text -Exact:$Exact }
function Scroll-ToTop { 1..4 | ForEach-Object { & $Adb shell input swipe 540 400 540 1700 250; Start-Sleep -Milliseconds 250 } }
function Back { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
# One character at a time: typing a whole word at once can drop or reorder letters on a busy emulator.
function Type-Into { param([string]$Label, [string]$Text)
    Tap-Scrolling $Label
    Start-Sleep 2
    foreach ($ch in $Text.ToCharArray()) {
        $typed = if ($ch -eq ' ') { '%s' } else { [string]$ch }
        & $Adb shell input text $typed
        Start-Sleep -Milliseconds 150
    }
    Back }

# Every on-screen node with exactly this text, top to bottom.
function Get-UiNodes { param([string]$Text) @((Get-UiHierarchy).SelectNodes("//node[@text='$Text' or @content-desc='$Text']")) }
# Taps the Nth node with exactly this text (1-based), scrolling until there are that many.
function Tap-NthExact { param([string]$Text, [int]$N)
    for ($i = 0; $i -lt 12 -and (Get-UiNodes $Text).Count -lt $N; $i++) { & $Adb shell input swipe 540 1400 540 700 600; Start-Sleep 1 }
    $nodes = Get-UiNodes $Text
    if ($nodes.Count -lt $N) { throw "Only $($nodes.Count) '$Text' on screen, wanted number $N." }
    $c = Get-UiCenter $nodes[$N - 1]
    & $Adb shell input tap ([int]$c.X) ([int]$c.Y)
    Start-Sleep -Milliseconds 800 }

# Runs one instrumented test method and returns its output.
function Invoke-Instrumented { param([string]$Method, [string]$Phase)
    $runner = "$AppId.test/androidx.test.runner.AndroidJUnitRunner"
    $class = "com.personal.edgeagent.tools.RecoveryKillDeviceTest#$Method"
    $out = & $Adb shell am instrument -w -e phase $Phase -e class $class $runner 2>&1 | Out-String
    Write-Host $out.Trim()
    return $out
}

function Test-AppRunning { [bool]((& $Adb shell pidof $AppId 2>$null | Out-String).Trim()) }

# SIGKILL, as the system does when it needs memory. Works because the debug build allows run-as.
function Stop-ProcessHard {
    $id = (& $Adb shell pidof $AppId 2>$null | Out-String).Trim()
    if (-not $id) { return $false }
    & $Adb shell "run-as $AppId kill -9 $id" 2>&1 | Out-Null
    Start-Sleep 2
    return -not (Test-AppRunning)
}

# After a kill, a NEW process is started by the verifying test; it recovers the run on its own at start-up and checks it.
function Confirm-Recovery { param([string]$Label)
    & $Adb logcat -c
    $out = Invoke-Instrumented 'verify' 'verify'
    Assert-That ($out -match 'OK \(1 test\)') "${Label}: after the restart the finished step was not repeated, the safe step was, the recorded action happened once and went to the person"
    $log = & $Adb logcat -d -s RecoveryKill 2>&1 | Out-String
    Write-Host $log.Trim()
    Assert-That ($log -match 'VERIFIED') "${Label}: the verification ran in a new process and logged its result"
    $log | Set-Content (Get-ArtifactPath "phase8-recovery-$($Label.ToLower()).log")
}

& $Adb shell pm clear $AppId | Out-Null
Start-Sleep 2

# A. The workflow screen lists the built-in workflows
Start-App
Tap-Scrolling 'Workflow Manager'
Assert-That (Wait-ForText 'Morning Assistant') 'A1: the Workflow Manager lists the Morning Assistant'
Assert-That ($null -ne (Get-UiNode 'Recovery Demo')) 'A2: and the Recovery Demo'
Assert-That ($null -ne (Get-UiNode 'Duplicate')) 'A3: a built-in workflow offers Duplicate, not Edit'
& "$PSScriptRoot\screenshot.ps1" -Name phase8-workflows | Out-Null

# B. A workflow is created through the form and run
Invoke-UiTap 'New workflow'
Type-Into 'Workflow name' 'Battery check'
Tap-Scrolling 'Add a step'
Tap-Scrolling 'Device Management'
Type-Into 'Settings (name=value, one per line)' 'action=status'
Tap-Scrolling 'Save workflow'
Scroll-ToTop
Assert-That (Wait-ForText 'Battery check') 'B1: the new workflow is saved and listed under the name typed'
Assert-That ($null -ne (Get-UiNode 'Version 1')) 'B2: it starts at version 1'
Tap-NthExact 'Run' 3  # the built-ins come first, so a workflow of your own is the third
Start-Sleep 6
Scroll-To 'Recent runs'
Assert-That ($null -ne (Get-UiNode 'Finished' -Exact)) 'B3: running it finishes through the real device agent (a run of it is listed as Finished)'
& "$PSScriptRoot\screenshot.ps1" -Name phase8-created | Out-Null

# C. THE EXIT GATE, first way: start on the screen, SIGKILL the process, recover in a new one
Write-Host '== Exit gate 1: Run on the screen, then SIGKILL'
Start-App
Tap-Scrolling 'Workflow Manager'
Tap-NthExact 'Run' 2  # the Recovery Demo
Start-Sleep 5
& "$PSScriptRoot\screenshot.ps1" -Name phase8-midrun | Out-Null
$killed = Stop-ProcessHard
Assert-That $killed 'C1: the app process was killed with SIGKILL while the demo was running'
Confirm-Recovery 'C2'

# C. THE EXIT GATE, second way: started by the test runner, whose end kills the process
Write-Host '== Exit gate 2: started by the test runner'
Start-App
$phase1 = Invoke-Instrumented 'start' 'start'
Assert-That ($phase1 -match 'OK \(1 test\)') 'C3: the demo was started and was mid-run (prepare done, wait and effect running)'
if (Test-AppRunning) { & $Adb shell am force-stop $AppId | Out-Null; Start-Sleep 2 }
Assert-That (-not (Test-AppRunning)) 'C4: the app process is gone'
Confirm-Recovery 'C5'

# D. The recovered runs are shown on the real screen
Start-App
Tap-Scrolling 'Workflow Manager'
Assert-That (Wait-ForText 'Needs your review') 'D1: the Workflow Manager says the interrupted runs need review'
Tap-Scrolling 'Show steps'
Scroll-To 'effect: needs review'
Assert-That ($null -ne (Get-UiNode 'effect: needs review')) 'D2: the step with the recorded action is marked needs review'
Scroll-To 'prepare: succeeded'
Assert-That ($null -ne (Get-UiNode 'prepare: succeeded')) 'D3: the finished step is shown as finished'
& "$PSScriptRoot\screenshot.ps1" -Name phase8-recovered | Out-Null
for ($i = 0; $i -lt 8; $i++) {
    Scroll-ToTop
    Scroll-To 'Close it'
    if (-not (Get-UiNode 'Close it')) { break }
    Invoke-UiTap 'Close it'; Start-Sleep 2
}
Scroll-ToTop
Assert-That ($null -eq (Get-UiNode 'Needs your review')) 'D4: closing every review leaves nothing waiting'

# E. Shared Memory: remember, inspect, delete
Back
Start-App
Tap-Scrolling 'Shared Memory'
Assert-That (Wait-ForText 'Long-term memory') 'E1: the Shared Memory screen lists the tiers'
Type-Into 'Something to remember' 'likes tea'
Tap-NthExact 'Remember this' 2  # the card title is the first, the button the second
Assert-That (Wait-ForText 'Remembered') 'E2: a memory the person asks for is stored'
Scroll-ToTop
Assert-That (Wait-ForText '1 items') 'E3: the tier count shows it'
& "$PSScriptRoot\screenshot.ps1" -Name phase8-memory | Out-Null
Tap-Scrolling 'Delete everything' -Exact
Assert-That (Wait-ForText 'This cannot be undone') 'E4: deleting everything asks first'
Invoke-UiTap 'No, keep it'
Scroll-ToTop
Assert-That ($null -ne (Get-UiNode '1 items')) 'E5: declining deletes nothing'
Tap-Scrolling 'Delete everything' -Exact
Invoke-UiTap 'Yes, delete'
Scroll-ToTop
Assert-That (Wait-ForText 'Deleted') 'E6: confirming deletes everything'
Assert-That ($null -eq (Get-UiNode '1 items')) 'E7: no tier still holds the memory afterwards'

if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) FAILED:"; $failures | ForEach-Object { Write-Host "  - $_" }; exit 1 }
Write-Host "`nAll Phase 8 acceptance checks passed."
