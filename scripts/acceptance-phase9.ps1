<#
  Phase 9 emulator acceptance: compliant background execution and task recovery.
    A. The Dashboard shows the phone's resources.
    B. The budget follows real heat and battery conditions (cmd thermalservice, dumpsys battery) and the card says so.
    C. A running workflow is held by a foreground service of the right type with a notification; the app is sent to the
       background and the work goes on; the Stop action in the notification cancels it and the service ends.
    D. Recovery with nobody at the screen: the person turns on "after a restart", the app process is killed with SIGKILL
       in the middle of a run, the restart broadcast arrives, and a worker finishes what is safe, without any activity.
    E. A workflow scheduled with the system's scheduler runs to the end when the app was not running and no screen exists.
    F. Doze is forced on and off; what happens is recorded.
  Needs a running emulator with the rebuilt debug app and its test APK installed (gradlew :app:installDebug
  :app:installDebugAndroidTest; this script does not build).  Usage: ./scripts/acceptance-phase9.ps1
#>
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase9-failure | Out-Null; Reset-Phone; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2 }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Scroll-To { param([string]$Text)
    for ($i = 0; $i -lt 12 -and -not (Get-UiNode $Text); $i++) { & $Adb shell input swipe 540 1400 540 700 600; Start-Sleep 1 } }
function Scroll-ToTop { 1..4 | ForEach-Object { & $Adb shell input swipe 540 400 540 1700 250; Start-Sleep -Milliseconds 250 } }
function Tap-Scrolling { param([string]$Text, [switch]$Exact) Scroll-To $Text; Invoke-UiTap $Text -Exact:$Exact }
function Back { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
function Home { & $Adb shell input keyevent KEYCODE_HOME | Out-Null; Start-Sleep 1 }
function Get-UiNodes { param([string]$Text) @((Get-UiHierarchy).SelectNodes("//node[@text='$Text' or @content-desc='$Text']")) }
function Tap-NthExact { param([string]$Text, [int]$N)
    for ($i = 0; $i -lt 12 -and (Get-UiNodes $Text).Count -lt $N; $i++) { & $Adb shell input swipe 540 1400 540 700 600; Start-Sleep 1 }
    $nodes = Get-UiNodes $Text
    if ($nodes.Count -lt $N) { throw "Only $($nodes.Count) '$Text' on screen, wanted number $N." }
    $c = Get-UiCenter $nodes[$N - 1]
    & $Adb shell input tap ([int]$c.X) ([int]$c.Y)
    Start-Sleep -Milliseconds 800 }

function Reset-Phone {
    & $Adb shell dumpsys battery reset | Out-Null
    & $Adb shell cmd thermalservice reset | Out-Null
    & $Adb shell dumpsys deviceidle unforce | Out-Null
}

function Get-ServiceDump { (& $Adb shell dumpsys activity services $AppId | Out-String) }
function Test-ServiceForeground { $d = Get-ServiceDump; ($d -match 'AgentForegroundService') -and ($d -match 'isForeground=true') }
function Wait-Until { param([scriptblock]$Condition, [int]$Seconds = 20)
    for ($i = 0; $i -lt $Seconds; $i++) { if (& $Condition) { return $true }; Start-Sleep 1 }; return $false }
function Test-AppRunning { [bool]((& $Adb shell pidof $AppId 2>$null | Out-String).Trim()) }
function Stop-ProcessHard {
    $id = (& $Adb shell pidof $AppId 2>$null | Out-String).Trim()
    if (-not $id) { return $false }
    & $Adb shell "run-as $AppId kill -9 $id" 2>&1 | Out-Null
    Start-Sleep 2
    return -not (Test-AppRunning)
}
function Invoke-Instrumented { param([string]$Class, [string]$Method, [string]$Phase)
    $runner = "$AppId.test/androidx.test.runner.AndroidJUnitRunner"
    $out = & $Adb shell am instrument -w -e phase $Phase -e class "com.personal.edgeagent.tools.${Class}#$Method" $runner 2>&1 | Out-String
    Write-Host $out.Trim()
    return $out
}
function Get-DashboardText { Start-App; Scroll-To 'Phone resources'; (Get-UiHierarchy).SelectNodes('//node[@text]') | ForEach-Object { $_.text } }

& $Adb shell pm clear $AppId | Out-Null
& $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS | Out-Null
Reset-Phone
Start-Sleep 2

# A. The Dashboard shows the phone's resources
Start-App
Scroll-To 'Phone resources'
Assert-That ($null -ne (Get-UiNode 'Phone resources')) 'A1: the Dashboard has a Phone resources card'
Assert-That ($null -ne (Get-UiNode 'Heat: normal')) 'A2: it reads the heat as normal'
Assert-That ($null -ne (Get-UiNode 'Allowed at once: 4 agents, 1 model request')) 'A3: and what the phone allows at once'
& "$PSScriptRoot\screenshot.ps1" -Name phase9-resources | Out-Null

# B. The budget follows the real conditions
& $Adb shell cmd thermalservice override-status 3 | Out-Null
Start-Sleep 3
Start-App; Scroll-To 'Phone resources'
Assert-That ($null -ne (Get-UiNode 'Heat: hot')) 'B1: severe heat shows on the card'
Assert-That ($null -ne (Get-UiNode 'Allowed at once: 1 agents, 0 model requests')) 'B2: one agent at a time and no new model work'
Assert-That ($null -ne (Get-UiNode 'Model: not loaded for now')) 'B3: and the model is not loaded'
& "$PSScriptRoot\screenshot.ps1" -Name phase9-hot | Out-Null
& $Adb shell cmd thermalservice reset | Out-Null
Start-Sleep 3
Start-App; Scroll-To 'Phone resources'
Assert-That ($null -ne (Get-UiNode 'Heat: normal')) 'B4: when the phone cools the card reads normal again'
& $Adb shell dumpsys battery unplug | Out-Null
& $Adb shell dumpsys battery set level 10 | Out-Null
Start-Sleep 3
Start-App; Scroll-To 'Phone resources'
Assert-That ($null -ne (Get-UiNode 'Scheduled work: waits')) 'B5: a low battery makes scheduled work wait'
Assert-That ($null -ne (Get-UiNode 'Allowed at once: 4 agents')) 'B6: but not what a person asks for'
& $Adb shell dumpsys battery reset | Out-Null

# C. Foreground service, background, Stop
Write-Host '== C: foreground service'
Start-App
Tap-Scrolling 'Workflow Manager'
Tap-NthExact 'Run' 2  # the Recovery Demo
Assert-That (Wait-Until { Test-ServiceForeground } 15) 'C1: while the workflow runs a foreground service is running'
$dump = Get-ServiceDump
Assert-That ($dump -match '0x40000000') 'C2: its type is special use'
$notes = (& $Adb shell dumpsys notification --noredact | Out-String)
Assert-That (($notes -match 'Agents are working') -and ($notes -match 'task running')) 'C3: its notification says what is running'
Home
Start-Sleep 8
Assert-That ((Test-AppRunning) -and (Test-ServiceForeground)) 'C4: with the app in the background the work goes on under the service'
Assert-That (Wait-Until { -not ((Get-ServiceDump) -match 'AgentForegroundService') } 60) 'C5: when the work ends the service ends by itself'

# Stop: a long workflow is held by the test runner while the real button is pressed
Write-Host '== C: the Stop action'
$stopJob = Start-Job -ScriptBlock {
    param($adb, $app)
    & $adb shell am instrument -w -e phase hold -e class com.personal.edgeagent.tools.StopActionDeviceTest#holdUntilStopped "$app.test/androidx.test.runner.AndroidJUnitRunner" 2>&1 | Out-String
} -ArgumentList $Adb, $AppId
Assert-That (Wait-Until { Test-ServiceForeground } 60) 'C6: the long workflow is held by the foreground service'
& $Adb shell cmd statusbar expand-notifications | Out-Null
Start-Sleep 2
# The action buttons show when the notification is expanded: tap its arrow, level with its title.
$title = Get-UiNode 'Agents are working'
$arrowY = [int](Get-UiCenter $title).Y
& $Adb shell input tap 964 $arrowY | Out-Null
Start-Sleep 1
& "$PSScriptRoot\screenshot.ps1" -Name phase9-notification | Out-Null
Assert-That ($null -ne (Get-UiNode 'Stop' -Exact)) 'C7: the notification offers Stop'
Invoke-UiTap 'Stop' -Exact
$stopOut = Receive-Job $stopJob -Wait -AutoRemoveJob
Write-Host ($stopOut | Out-String).Trim()
Assert-That ($stopOut -match 'OK \(1 test\)') 'C8: Stop cancelled the plan: run and step are cancelled and nothing is left running'
Assert-That (Wait-Until { -not ((Get-ServiceDump) -match 'AgentForegroundService') } 30) 'C9: and the service ended'
& $Adb shell cmd statusbar collapse | Out-Null

# D. Recovery with nobody at the screen, across a real restart of the phone
Write-Host '== D: recovery without the screen, across a restart'
Start-App
Tap-Scrolling 'Settings' -Exact
Tap-Scrolling 'Check for interrupted work after the phone restarts'
Start-Sleep 2
$receivers = (& $Adb shell cmd package query-receivers --brief -a android.intent.action.BOOT_COMPLETED | Out-String)
Assert-That ($receivers -match 'BootReceiver') 'D1: with the setting on the restart receiver is active'
Back
Tap-Scrolling 'Workflow Manager'
Tap-NthExact 'Run' 2
Start-Sleep 5
$killed = Stop-ProcessHard
Assert-That $killed 'D2: the app process was killed with SIGKILL in the middle of the run'
Home
Write-Host 'Restarting the emulator (a real restart of the phone)...'
& $Adb reboot | Out-Null
Start-Sleep 20
# Some emulator launches exit when the guest reboots. The data stays on disk, so starting the same AVD again is the same
# restart of the phone (a cold boot sends BOOT_COMPLETED); emulator.ps1 waits for the boot to finish.
if (-not (Get-Process -Name 'qemu-system-x86_64*' -ErrorAction SilentlyContinue)) {
    Write-Host 'The emulator process ended with the restart; starting the same AVD again (data kept).'
    & "$PSScriptRoot\emulator.ps1"
}
& $Adb wait-for-device | Out-Null
Assert-That (Wait-Until { ((& $Adb shell getprop sys.boot_completed 2>$null | Out-String).Trim()) -eq '1' } 240) 'D3: the phone started again'
Assert-That (Wait-Until { Test-AppRunning } 120) 'D4: with nobody opening anything the app was started by the restart'
Assert-That (Wait-Until { ((& $Adb logcat -d -s BackgroundWork | Out-String) -match 'the resumed work has ended') } 150) 'D5: the recovery worker kept the app alive until the resumed work ended'
$log = (& $Adb logcat -d -s BackgroundWork AgentForeground | Out-String)
Write-Host $log.Trim()
$log | Set-Content (Get-ArtifactPath 'phase9-recovery-worker.log')
$activities = (& $Adb shell dumpsys activity activities | Out-String)
Assert-That ($activities -notmatch 'ResumedActivity.*com\.personal\.edgeagent') 'D6: no screen of the app was opened'
$out = Invoke-Instrumented 'RecoveryKillDeviceTest' 'verifyBackground' 'verify-background'
Assert-That ($out -match 'OK \(1 test\)') 'D7: the safe step ran again, the recorded action happened once and went to the person'

# E. A scheduled workflow runs with nobody there
Write-Host '== E: scheduled workflow'
Home
$scheduled = Invoke-Instrumented 'ScheduledRunDeviceTest' 'schedule' 'schedule'
Assert-That ($scheduled -match 'OK \(1 test\)') 'E1: the workflow was stored and handed to the work scheduler'
# Ending the test runner force-stops the app, which cancels the system's jobs; opening the app once lets it hand the job
# over again, and killing the process the way the system does leaves the job in the system.
Start-App
Start-Sleep 4
Home
& $Adb logcat -c
Assert-That (Stop-ProcessHard) 'E2: the app process is gone and the job is waiting in the system'
$ran = Wait-Until { ((& $Adb logcat -d -s BackgroundWork | Out-String) -match 'ScheduledWorkflowWorker: run .* ended as SUCCEEDED') } 150
Assert-That $ran 'E3: the system started the app by itself and the scheduled workflow ended as succeeded'
$schedLog = (& $Adb logcat -d -s BackgroundWork AgentForeground | Out-String)
Write-Host $schedLog.Trim()
$schedLog | Set-Content (Get-ArtifactPath 'phase9-scheduled.log')
$activities = (& $Adb shell dumpsys activity activities | Out-String)
Assert-That ($activities -notmatch 'ResumedActivity.*com\.personal\.edgeagent') 'E4: no screen of the app was open while it ran'
$verified = Invoke-Instrumented 'ScheduledRunDeviceTest' 'verify' 'verify'
Assert-That ($verified -match 'OK \(1 test\)') 'E5: all three steps of the scheduled run succeeded'

# F. Doze
Write-Host '== F: Doze'
& $Adb shell dumpsys deviceidle force-idle | Out-Null
Start-Sleep 5
$state = (& $Adb shell dumpsys deviceidle get deep | Out-String).Trim()
Write-Host "Doze state after force-idle: $state"
& $Adb shell dumpsys deviceidle unforce | Out-Null
Reset-Phone
Start-App
Assert-That (Wait-ForText 'Phone resources') 'F1: after Doze the app is fine and shows the Dashboard'

if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) FAILED:"; $failures | ForEach-Object { Write-Host "  - $_" }; exit 1 }
Write-Host "`nAll Phase 9 acceptance checks passed."
