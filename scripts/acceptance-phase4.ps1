<#
  Phase 4 emulator acceptance, driven through the real State Lab screen: simulated agents share one persisted counter,
  no update may be lost, and after the process is killed the saved result is rebuilt from the encrypted database.
  Requires the debug app (rebuilt: install.ps1 does not build) on a running emulator.
#>
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { & "$PSScriptRoot\screenshot.ps1" -Name phase4-failure | Out-Null; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2 }
function Open-StateLab { Start-App; Invoke-UiTapScrolling 'State Lab'; Start-Sleep 1 }
function Get-Focus { (& $Adb shell dumpsys window | Select-String 'mCurrentFocus').Line }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Set-Field { param([string]$Label, [string]$Value)
    Invoke-UiTapScrolling $Label; & $Adb shell input keyevent KEYCODE_MOVE_END
    1..12 | ForEach-Object { & $Adb shell input keyevent KEYCODE_DEL }
    & $Adb shell input text $Value; & $Adb shell input keyevent KEYCODE_BACK; Start-Sleep -Milliseconds 400 }

# Start from an empty database so "no run saved" is a real observation.
& $Adb shell pm clear $AppId | Out-Null
Start-Sleep 2

# A. The empty state, then the headline scenario: 10 agents x 100 increments, nothing lost
Open-StateLab
Assert-That (Wait-ForText 'No run saved yet.') 'A1: a fresh install has no saved run'
Invoke-UiTapScrolling 'Run simulation'
Assert-That (Wait-ForText 'Expected 1000, stored 1000' 150) 'A2: 10 agents x 100 increments store exactly 1000'
Assert-That ($null -ne (Get-UiNode 'consistent, no update lost')) 'A3: the screen reports the run as consistent'
& "$PSScriptRoot\screenshot.ps1" -Name phase4-state-lab | Out-Null

# B. A different shape of load
Set-Field 'Simulated agents (writers)' '20'
Set-Field 'Increments per agent' '25'
Invoke-UiTapScrolling 'Run simulation'
Assert-That (Wait-ForText 'Expected 500, stored 500' 150) 'B1: 20 agents x 25 increments store exactly 500'

# C. Bad input is explained, never a crash
Set-Field 'Simulated agents (writers)' '0'
Invoke-UiTapScrolling 'Run simulation'
Start-Sleep 2
Assert-That ((Get-Focus) -match $AppId) 'C1: an out-of-range request does not crash the app'
Assert-That ($null -ne (Get-UiNode 'Expected 500, stored 500')) 'C2: the previous saved result is untouched by a refused run'

# D. Process death: kill the app, start it again, the result is rebuilt from the database
& $Adb shell am kill $AppId | Out-Null
& $Adb shell am force-stop $AppId | Out-Null
Open-StateLab
Assert-That (Wait-ForText 'Expected 500, stored 500' 15) 'D1: after the process was killed the saved run is rebuilt from the database'
Assert-That ($null -ne (Get-UiNode 'Persisted entries')) 'D2: the persisted entry count is shown'

# E. The stored value is ciphertext, not the counter (debug build allows run-as)
$counts = & $Adb shell "run-as $AppId sh -c 'grep -c v1: databases/edge_agent.db*'"
$tokens = ($counts | ForEach-Object { [int]($_ -split ':')[-1] } | Measure-Object -Sum).Sum
Assert-That ($tokens -ge 1) 'E1: shared-state values in the database are v1: ciphertext tokens'

# F. Phase 3 regression: the security pipeline still answers
Start-App
# A fast fling can carry the list past the row on a tall screen (seen on API 26); scroll in short, slow steps.
for ($i = 0; $i -lt 8 -and -not (Get-UiNode 'Tool Testing'); $i++) { & $Adb shell input swipe 540 1400 540 700 600; Start-Sleep 1 }
Invoke-UiTap 'Tool Testing'; Start-Sleep 1
Invoke-UiTapScrolling 'Device status'
Assert-That (Wait-ForText 'deviceModel') 'F1: Device status still runs through the pipeline'

if ($failures.Count) { throw "Acceptance failed: $($failures -join '; ')" }
Write-Host "`nPhase 4 emulator acceptance: ALL PASSED"
