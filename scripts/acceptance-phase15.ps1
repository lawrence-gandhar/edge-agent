<#
  Phase 15 emulator acceptance: hands-free entry points and the microphone lifecycle, with Wi-Fi and data off.
    A. With the app closed, the voice entry point (the tile's intent, and on Android 13+ the tile itself) opens the app on
       the Dashboard, listening.
    B. While listening the app runs a microphone foreground service with a "Listening" notification; it keeps running when
       the app leaves the screen, and ends with the session (the no-speech limit) together with its notification.
    C. The notification's Stop action ends the session and removes the service.
    D. Killing the app mid-session leaves no service and no notification, and the app starts clean (Speak, not Listening).
    E. The headset-button intent (VOICE_COMMAND) and the assist intent open the app listening too.
    F. The tile service is declared with the system's tile permission; only the microphone permission was added;
       no audio file is written; no forbidden permission.
  Not testable on an emulator: the lock screen with a screen lock (the tile asks the person to unlock first), Bluetooth
  headsets, OEM background rules (the owner checklist). Needs a running emulator with the debug app installed and the
  speech model bundle folder: -ModelFolder D:\...\stt-en-zipformer-20M.
  Usage: ./scripts/acceptance-phase15.ps1 -ModelFolder <folder>
#>
param([Parameter(Mandatory = $true)][string]$ModelFolder)
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase15-failure | Out-Null; Restore-Network; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Hide-Keyboard {
    if ((& $Adb shell dumpsys input_method) -match 'mInputShown=true') { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
}
function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2; Hide-Keyboard }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
# Listening shows as the button label "Stop listening" most of the time and as "Listening" only briefly.
function Wait-Listening { param([int]$Seconds = 15)
    for ($i = 0; $i -lt $Seconds; $i++) { if ((Get-UiNode 'Listening') -or (Get-UiNode 'Stop listening')) { return $true }; Start-Sleep 1 }; return $false }
function Back { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
function Home { & $Adb shell input keyevent KEYCODE_HOME | Out-Null; Start-Sleep 1 }
function Restore-Network { & $Adb shell svc wifi enable | Out-Null; & $Adb shell svc data enable | Out-Null }
function Voice-ServiceRunning { (& $Adb shell dumpsys activity services $AppId | Out-String) -match 'VoiceForegroundService' }
# The channel stays listed after the notification is gone, so look for the notification record itself.
function Voice-NotificationShown { (& $Adb shell dumpsys notification --noredact | Out-String) -match "NotificationRecord\([^
]*pkg=$AppId[^
]*id=4003" }
function Wait-Until { param([scriptblock]$Condition, [int]$Seconds = 15)
    for ($i = 0; $i -lt $Seconds; $i++) { if (& $Condition) { return $true }; Start-Sleep 1 }; return $false }
function Launch-Voice { param([string]$Action = 'com.personal.edgeagent.action.VOICE')
    & $Adb shell am force-stop $AppId | Out-Null; Home
    & $Adb shell am start -a $Action -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2; Hide-Keyboard }

& $Adb shell pm clear $AppId | Out-Null
& $Adb shell svc wifi disable | Out-Null; & $Adb shell svc data disable | Out-Null
& $Adb shell pm grant $AppId android.permission.RECORD_AUDIO | Out-Null
# Android 13 and later hide a notification until the permission is given (the service still runs without it, L127).
if ([int](& $Adb shell getprop ro.build.version.sdk).Trim() -ge 33) { & $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS | Out-Null }
$sdk = [int](& $Adb shell getprop ro.build.version.sdk).Trim()

# The speech model must be imported for a session to listen.
& "$PSScriptRoot\push-voice-model.ps1" -Folder $ModelFolder -Kind STT -Language en -Version 2023-02-17 -Licence Apache-2.0 -ModelType zipformer | Out-Null
Start-App
Invoke-UiTapScrolling 'Voice Models'; Start-Sleep 1
Invoke-UiTapScrolling 'Import from the voice-models folder'
Assert-That (Wait-ForText 'Imported 1 new voice model(s)') 'A0: the speech model is imported'
Back

# A. From a closed app
Launch-Voice
Assert-That (Wait-Listening 15) 'A1: the voice entry point opens the closed app on the Dashboard, listening'

# B. The microphone service and its notification
Assert-That (Wait-Until { Voice-ServiceRunning }) 'B1: a microphone foreground service is running while listening'
if ($sdk -ge 34) {
    Assert-That ((& $Adb shell dumpsys activity services $AppId | Out-String) -match 'types=0x0*80 ') 'B2: its type is microphone'
}
Assert-That (Wait-Until { Voice-NotificationShown } 3) 'B3: the "Listening" notification is shown'
Home
Assert-That (Voice-ServiceRunning) 'B4: the service keeps running after the app leaves the screen'
Assert-That (Wait-Until { -not (Voice-ServiceRunning) } 25) 'B5: it ends with the session (nothing was said)'
Assert-That (-not (Voice-NotificationShown)) 'B6: and its notification is gone'
Start-App
Assert-That ($null -ne (Get-UiNode 'Speak')) 'B7: the app is back to Speak (Idle or the no-speech message)'

# C. Stop from the notification
Launch-Voice
Assert-That (Wait-Until { Voice-ServiceRunning }) 'C1: a second session starts the service again'
& $Adb shell cmd statusbar expand-notifications | Out-Null
Start-Sleep 2
$stopped = $false
for ($i = 0; $i -lt 3 -and -not $stopped; $i++) {
    if (Get-UiNode 'Stop' -Exact) { Invoke-UiTap 'Stop' -Exact; $stopped = $true; break }
    # Newer Android shows a notification collapsed; pulling it down reveals its actions.
    $title = Get-UiNode 'Listening' -Exact
    if ($title) { $c = Get-UiCenter $title; & $Adb shell input swipe ([int]$c.X) ([int]$c.Y) ([int]$c.X) ([int]($c.Y + 260)) 250; Start-Sleep 1 }
}
& $Adb shell cmd statusbar collapse | Out-Null
Assert-That $stopped 'C2: the notification shows a Stop action and it can be tapped'
Assert-That (Wait-Until { -not (Voice-ServiceRunning) } 10) 'C3: Stop ends the session and removes the service'
Assert-That (-not (Voice-NotificationShown)) 'C4: and the notification'

# D. Killed mid-session
Launch-Voice
Assert-That (Wait-Until { Voice-ServiceRunning }) 'D1: a third session starts the service'
& $Adb shell am force-stop $AppId | Out-Null
Start-Sleep 2
Assert-That (-not (Voice-ServiceRunning)) 'D2: killing the app leaves no service'
Assert-That (-not (Voice-NotificationShown)) 'D3: and no notification'
Start-App
Assert-That (($null -ne (Get-UiNode 'Speak')) -and ($null -eq (Get-UiNode 'Listening'))) 'D4: the app starts clean, not stuck listening'

# E. Headset button and assistant gesture
Launch-Voice 'android.intent.action.VOICE_COMMAND'
Assert-That (Wait-Listening 15) 'E1: the headset-button intent opens the app listening'
Launch-Voice 'android.intent.action.ASSIST'
Assert-That (Wait-Listening 15) 'E2: the assist intent opens the app listening'
Start-App

# F. The tile (Android 13 and later can add and tap it from the shell)
$package = & $Adb shell dumpsys package $AppId | Out-String
Assert-That ($package -match 'VoiceTileService' -and $package -match 'android.service.quicksettings.action.QS_TILE') 'F1: the tile service is declared for the Quick Settings tile action'
if ($sdk -ge 33) {
    & $Adb shell am force-stop $AppId | Out-Null; Home
    & $Adb shell cmd statusbar add-tile "$AppId/com.personal.edgeagent.voice.VoiceTileService" | Out-Null
    # The tile only takes a tap while its panel is open, as when a person pulls the panel down.
    & $Adb shell cmd statusbar expand-settings | Out-Null
    Start-Sleep 3
    & $Adb shell cmd statusbar click-tile "$AppId/com.personal.edgeagent.voice.VoiceTileService" | Out-Null
    Start-Sleep 3
    Assert-That (Wait-Listening 15) 'F2: tapping the tile with the app closed opens it listening'
    & $Adb shell cmd statusbar remove-tile "$AppId/com.personal.edgeagent.voice.VoiceTileService" | Out-Null
}
$manifest = & $Adb shell dumpsys package $AppId | Select-String 'android.permission.FOREGROUND_SERVICE_MICROPHONE'
Assert-That ($null -ne $manifest) 'F3: the microphone foreground-service permission is the one that was added'
$files = & $Adb shell "run-as $AppId sh -c 'find files cache -type f 2>/dev/null'"
$audio = $files | Where-Object { $_ -match '\.(wav|pcm|raw|3gp|m4a|aac|ogg|opus|mp3|flac|amr)$' }
Assert-That ($null -eq $audio -or @($audio).Count -eq 0) 'F4: no audio file exists in the app storage'
Assert-That ($null -eq (& $Adb shell dumpsys package $AppId | Select-String 'android.permission.(SEND_SMS|QUERY_ALL_PACKAGES)')) 'F5: the installed app has none of the forbidden permissions (INTERNET is allowed since ADR-050)'

Restore-Network
if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) failed"; exit 1 }
Write-Host "`nAll Phase 15 acceptance checks passed"
