<#
  Phase 10 emulator acceptance: the last two screens of the spec (Logs and Observability, Privacy Dashboard).
    A. Both screens are reachable from the Dashboard.
    B. A tool run on Tool Testing shows up in the Logs, and the filters narrow it (and say when nothing matches).
    C. The Privacy Dashboard states what the installed app can do, from the system and not from a promise: no network
       permission, the web search policy, stored data sizes, retention, the encryption key and backups.
    D. Both screens work with Wi-Fi and mobile data switched off.
  Needs a running emulator with the debug app installed (gradlew :app:installDebug; this script does not build).
  Usage: ./scripts/acceptance-phase10.ps1
#>
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase10-failure | Out-Null; Restore-Network; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2 }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Back { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
function Restore-Network { & $Adb shell svc wifi enable | Out-Null; & $Adb shell svc data enable | Out-Null }
function Open-Screen { param([string]$Title) Start-App; Invoke-UiTapScrolling $Title; Start-Sleep 1 }

& $Adb shell pm clear $AppId | Out-Null
& $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS | Out-Null

# A. Reachable
Start-App
Invoke-UiTapScrolling 'Logs and Observability'
Assert-That (Wait-ForText 'Agent contains') 'A1: the Logs screen opens from the Dashboard and shows its filters'
Back
Invoke-UiTapScrolling 'Privacy Dashboard'
Assert-That (Wait-ForText 'Stored data') 'A2: the Privacy Dashboard opens from the Dashboard'

# B. A tool run appears in the Logs
Start-App; Invoke-UiTapScrolling 'Tool Testing'; Start-Sleep 1
Invoke-UiTapScrolling 'Device status'
Assert-That (Wait-ForText 'deviceModel') 'B1: Device status ran through the pipeline'
Back
Invoke-UiTapScrolling 'Logs and Observability'
Assert-That (Wait-ForText 'tool device.status') 'B2: the run is in the Logs with its tool name'
Assert-That (Wait-ForText 'Succeeded') 'B3: it is shown as succeeded'
& "$PSScriptRoot\screenshot.ps1" -Name phase10-logs | Out-Null
Invoke-UiTap 'Tool contains'
& $Adb shell input text 'nosuchtool' | Out-Null
Assert-That (Wait-ForText 'No log entries') 'B4: a filter that matches nothing says so'
Invoke-UiTap 'Clear filters'
Assert-That (Wait-ForText 'tool device.status') 'B5: clearing the filters brings the entry back'

# C. Privacy facts
Start-App; Invoke-UiTapScrolling 'Privacy Dashboard'; Start-Sleep 2
Assert-That (Wait-ForText 'Local only: this app cannot use the network') 'C1: the verdict says the app cannot use the network'
Assert-That ($null -ne (Get-UiNode 'Network permission: not requested')) 'C2: it reads the manifest: no network permission'
Assert-That ($null -ne (Get-UiNode 'Web search from agents')) 'C3: it shows the web search policy'
Assert-That ($null -ne (Get-UiNode 'Database:')) 'C4: it shows the size of the stored data'
& "$PSScriptRoot\screenshot.ps1" -Name phase10-privacy | Out-Null
Invoke-UiScrollDown; Invoke-UiScrollDown
Assert-That ($null -ne (Get-UiNode 'Key protection')) 'C5: it shows where the encryption key lives'
Assert-That ($null -ne (Get-UiNode 'Backups: off')) 'C6: backups are off'

# D. With the network switched off
& $Adb shell svc wifi disable | Out-Null; & $Adb shell svc data disable | Out-Null
Start-Sleep 2
Start-App; Invoke-UiTapScrolling 'Privacy Dashboard'
Assert-That (Wait-ForText 'Local only: this app cannot use the network') 'D1: the Privacy Dashboard works offline'
Back
Invoke-UiTapScrolling 'Logs and Observability'
Assert-That (Wait-ForText 'Agent contains') 'D2: the Logs screen works offline'
Restore-Network

if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) FAILED:"; $failures | ForEach-Object { Write-Host "  - $_" }; exit 1 }
Write-Host "`nAll Phase 10 acceptance checks passed."
