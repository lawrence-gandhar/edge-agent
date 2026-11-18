<#
  Phase 9 measurements on the emulator (observations, not phone numbers): memory of the app (PSS) at rest, while a
  workflow runs under the foreground service, and after it; how long the foreground service takes to appear after Run;
  how long the service takes to go away after the work ends; app cold start. The emulator has no battery model, so there
  is no battery number here (KNOWN_LIMITATIONS L90).
  Needs the debug app installed.  Usage: ./scripts/measure-phase9.ps1
#>
. "$PSScriptRoot\ui.ps1"

function Get-TotalPss {
    $text = (& $Adb shell dumpsys meminfo $AppId | Out-String)
    if ($text -match 'TOTAL PSS:\s+(\d+)') { return [math]::Round([int]$Matches[1] / 1024, 1) }
    if ($text -match 'TOTAL\s+(\d+)') { return [math]::Round([int]$Matches[1] / 1024, 1) }
    return $null
}
function Test-ServiceForeground {
    $d = (& $Adb shell dumpsys activity services $AppId | Out-String)
    ($d -match 'AgentForegroundService') -and ($d -match 'isForeground=true')
}
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Scroll-To { param([string]$Text)
    for ($i = 0; $i -lt 12 -and -not (Get-UiNode $Text); $i++) { & $Adb shell input swipe 540 1400 540 700 600; Start-Sleep 1 } }

& $Adb shell pm clear $AppId | Out-Null
& $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS | Out-Null

# Cold start (activity displayed), three times
$starts = @()
foreach ($i in 1..3) {
    & $Adb shell am force-stop $AppId | Out-Null
    Start-Sleep 2
    $out = (& $Adb shell am start -W -n "$AppId/.MainActivity" | Out-String)
    if ($out -match 'TotalTime:\s+(\d+)') { $starts += [int]$Matches[1] }
}
Write-Host "Cold start (ms), three runs: $($starts -join ', ')"
Start-Sleep 8
$idle = Get-TotalPss
Write-Host "App memory at rest (PSS, MB): $idle"

# A workflow under the foreground service
Scroll-To 'Workflow Manager'
Invoke-UiTap 'Workflow Manager'
$nodes = @((Get-UiHierarchy).SelectNodes("//node[@text='Run']"))
$clock = [System.Diagnostics.Stopwatch]::StartNew()
$c = Get-UiCenter $nodes[1]
& $Adb shell input tap ([int]$c.X) ([int]$c.Y)
while (-not (Test-ServiceForeground) -and $clock.Elapsed.TotalSeconds -lt 20) { Start-Sleep -Milliseconds 100 }
Write-Host "Run tapped to foreground service present (ms): $([int]$clock.Elapsed.TotalMilliseconds)"
Start-Sleep 6
$running = Get-TotalPss
Write-Host "App memory while the workflow runs under the service (PSS, MB): $running"

# The service goes away when the work ends (the demo's wait step is 20 s; the run ends needing review after that)
$clock.Restart()
while ((Test-ServiceForeground) -and $clock.Elapsed.TotalSeconds -lt 90) { Start-Sleep -Milliseconds 250 }
Write-Host "Seconds from the run to the service going away (includes the 20 s demo step): $([math]::Round($clock.Elapsed.TotalSeconds + 6, 1))"
Start-Sleep 3
$after = Get-TotalPss
Write-Host "App memory after the work (PSS, MB): $after"
