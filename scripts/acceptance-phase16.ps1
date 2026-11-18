<#
  Phase 16 emulator acceptance: the optional wake word, with Wi-Fi and data off.
    A. Off by default: no wake word service and no microphone is open on a fresh install.
    B. Turning it on asks first (the consent screen); "Not now" changes nothing; agreeing starts a microphone foreground
       service with its notification, and the microphone is open.
    C. It keeps listening when the app leaves the screen; a low battery pauses it (the microphone is let go) and a
       recovered battery resumes it.
    D. The notification's Turn off action, and the switch, turn it off: the service and notification go and the
       microphone is let go (off means off). Turning it off also takes the consent back.
    E. Killing the app leaves no service and no microphone (it is not sticky); opening the app again, with the
       setting still on, starts it again while the app is visible.
    F. The Privacy Dashboard shows the wake word state; only expected permissions; no audio file; no forbidden permission.
  Not testable on an emulator: saying the phrase into a real microphone (the detector is measured with a real model on
  spoken fixtures by WakeWordDeviceTest), real battery drain and heat, phone makers' background rules.
  Needs a running emulator with the debug app installed and the wake word model folder: -ModelFolder D:\...\kws-en-gigaspeech.
  -SwitchInsteadOfNotification: turns it off with the Settings switch instead of the notification's Turn off action (the
  notification shade of the newest Android (API 37) is laid out differently and the script cannot reach the action there;
  D1 is then reported as not run, not as passed).
  Usage: ./scripts/acceptance-phase16.ps1 -ModelFolder <folder> [-SwitchInsteadOfNotification]
#>
param([Parameter(Mandatory = $true)][string]$ModelFolder, [switch]$SwitchInsteadOfNotification)
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase16-failure | Out-Null; Restore-Network; Reset-Battery; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Hide-Keyboard {
    if ((& $Adb shell dumpsys input_method) -match 'mInputShown=true') { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
}
function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2; Hide-Keyboard }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Back { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
function Home { & $Adb shell input keyevent KEYCODE_HOME | Out-Null; Start-Sleep 1 }
function Restore-Network { & $Adb shell svc wifi enable | Out-Null; & $Adb shell svc data enable | Out-Null }
function Reset-Battery { & $Adb shell dumpsys battery reset | Out-Null }
function Wake-ServiceRunning { (& $Adb shell dumpsys activity services $AppId | Out-String) -match 'WakeWordForegroundService' }
# The channel stays listed after the notification is gone, so look for the notification record itself.
function Wake-NotificationShown { (& $Adb shell dumpsys notification --noredact | Out-String) -match "NotificationRecord\([^
]*pkg=$AppId[^
]*id=4005" }
# True while the app has a microphone open: the audio service's recording log, per recorder, whose last event for the
# app is neither a stop nor a release.
function Mic-Open {
    $log = (& $Adb shell dumpsys audio) -split "`n" | Where-Object { $_ -match "pack:$AppId" -and $_ -match ' rec ' }
    if (@($log).Count -gt 0) {
        $last = @{}
        foreach ($line in $log) {
            if ($line -match ' rec (\w+) riid:(\d+)') { $last[$Matches[2]] = $Matches[1] }
        }
        return @($last.Values | Where-Object { $_ -ne 'stop' -and $_ -ne 'release' }).Count -gt 0
    }
    # Older Android (8) keeps no recording log: ask the audio flinger whether any input thread has a record client.
    # Only this app records in these runs, so any active input means the app's microphone is open.
    $flinger = (& $Adb shell dumpsys media.audio_flinger | Out-String)
    $inputs = ([regex]::Matches($flinger, 'Input thread')).Count
    $idle = ([regex]::Matches($flinger, 'No active record clients')).Count
    return $inputs -gt $idle
}
function Wait-Until { param([scriptblock]$Condition, [int]$Seconds = 15)
    for ($i = 0; $i -lt $Seconds; $i++) { if (& $Condition) { return $true }; Start-Sleep 1 }; return $false }
# Scrolls down until the text is on screen; true when it is.
function Find-Scrolling { param([string]$Text, [int]$MaxScrolls = 6)
    for ($i = 0; $i -le $MaxScrolls; $i++) { if (Get-UiNode $Text) { return $true }; Invoke-UiScrollDown }; return $false }
function Open-Settings { Start-App; Invoke-UiTapScrolling 'Settings'; Start-Sleep 1 }
function Tap-Switch { Invoke-UiTapScrolling 'Listen for the wake phrase'; Start-Sleep 1 }

& $Adb shell pm clear $AppId | Out-Null
& $Adb shell svc wifi disable | Out-Null; & $Adb shell svc data disable | Out-Null
Reset-Battery
& $Adb shell pm grant $AppId android.permission.RECORD_AUDIO | Out-Null
$sdk = [int](& $Adb shell getprop ro.build.version.sdk).Trim()
if ($sdk -ge 33) { & $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS | Out-Null }

# The wake word model must be imported for it to listen.
& "$PSScriptRoot\push-voice-model.ps1" -Folder $ModelFolder -Kind KWS -Language en -Version 2024-01-01 -Licence Apache-2.0 -ModelType zipformer2 | Out-Null
Start-App
Invoke-UiTapScrolling 'Voice Models'; Start-Sleep 1
Invoke-UiTapScrolling 'Import from the voice-models folder'
Assert-That (Wait-ForText 'Imported 1 new voice model(s)') 'A0: the wake word model is imported'
Back

# A. Off by default
Assert-That (-not (Wake-ServiceRunning)) 'A1: on a fresh install no wake word service runs'
Assert-That (-not (Mic-Open)) 'A2: and no microphone is open'
Open-Settings
Assert-That (Find-Scrolling 'Wake word (optional)') 'A3: the Settings screen has the wake word card'
Assert-That (-not (Wake-ServiceRunning)) 'A4: opening Settings starts nothing'

# B. Consent first
Tap-Switch
Assert-That ($null -ne (Get-UiNode 'Turn on the wake word?')) 'B1: turning it on asks first, with the full explanation'
Assert-That ($null -ne (Get-UiNode 'Not now')) 'B2: the person can say Not now'
Invoke-UiTap 'Not now'; Start-Sleep 1
Assert-That ((-not (Wake-ServiceRunning)) -and (-not (Mic-Open))) 'B3: Not now changes nothing: no service, no microphone'
Tap-Switch
Invoke-UiTap 'I agree, turn it on'
Assert-That (Wait-Until { Wake-ServiceRunning } 20) 'B4: agreeing starts the wake word service'
if ($sdk -ge 34) {
    Assert-That ((& $Adb shell dumpsys activity services $AppId | Out-String) -match 'types=0x0*80 ') 'B5: its type is microphone'
}
Assert-That (Wait-Until { Wake-NotificationShown } 5) 'B6: the "Wake word is on" notification is shown'
Assert-That (Wait-Until { Mic-Open } 10) 'B7: the microphone is open while it listens'
Assert-That (Wait-ForText 'Listening for the wake phrase' 10) 'B8: the card says it is listening'

# C. Keeps listening away from the app; the battery pauses it
Home
Assert-That ((Wake-ServiceRunning) -and (Mic-Open)) 'C1: it keeps listening when the app leaves the screen'
& $Adb shell dumpsys battery unplug | Out-Null
& $Adb shell dumpsys battery set level 8 | Out-Null
Assert-That (Wait-Until { -not (Mic-Open) } 15) 'C2: a low battery pauses it and the microphone is let go'
Assert-That (Wake-ServiceRunning) 'C3: its notification stays so the person can turn it off'
Reset-Battery
Assert-That (Wait-Until { Mic-Open } 15) 'C4: a recovered battery resumes it'

# D. Turn off from the notification
if ($SwitchInsteadOfNotification) {
    Write-Host 'SKIP  D1: the notification action was not exercised (switch used instead)'
    Open-Settings; Tap-Switch; $off = $true
} else {
& $Adb shell cmd statusbar expand-notifications | Out-Null
Start-Sleep 2
$off = $false
for ($i = 0; $i -lt 3 -and -not $off; $i++) {
    if (Get-UiNode 'Turn off' -Exact) { Invoke-UiTap 'Turn off' -Exact; $off = $true; break }
    $title = Get-UiNode 'Wake word is on' -Exact
    if ($title) { $c = Get-UiCenter $title; & $Adb shell input swipe ([int]$c.X) ([int]$c.Y) ([int]$c.X) ([int]($c.Y + 260)) 250; Start-Sleep 1 }
}
& $Adb shell cmd statusbar collapse | Out-Null
}
if (-not $SwitchInsteadOfNotification) { Assert-That $off 'D1: the notification has a Turn off action and it can be tapped' }
Assert-That (Wait-Until { -not (Wake-ServiceRunning) } 10) 'D2: Turn off removes the service'
Assert-That (-not (Wake-NotificationShown)) 'D3: and its notification'
Assert-That (-not (Mic-Open)) 'D4: and the microphone is let go (off means off)'
Open-Settings
Assert-That ((Find-Scrolling 'Wake word (optional)') -and $null -eq (Get-UiNode 'Active hours: all day')) 'D5: the setting is off again, and the consent is taken back'

# E. Kill and resume
Tap-Switch
Invoke-UiTap 'I agree, turn it on'
Assert-That (Wait-Until { Wake-ServiceRunning } 20) 'E1: turned on again'
& $Adb shell am force-stop $AppId | Out-Null
Start-Sleep 2
Assert-That ((-not (Wake-ServiceRunning)) -and (-not (Wake-NotificationShown)) -and (-not (Mic-Open))) 'E2: killing the app leaves no service, notification or microphone'
Start-App
Assert-That (Wait-Until { Wake-ServiceRunning } 20) 'E3: opening the app again, with the setting still on, starts it again'

# F. Privacy and permissions
Start-App; Invoke-UiTapScrolling 'Privacy Dashboard'; Start-Sleep 2
Assert-That (Find-Scrolling 'Wake word: on') 'F1: the Privacy Dashboard says the wake word is on'
Start-App; Invoke-UiTapScrolling 'Settings'; Start-Sleep 1; Tap-Switch
Assert-That (-not (Wait-Until { Wake-ServiceRunning } 3)) 'F2: the switch turns it off: the service is gone'
Assert-That (-not (Mic-Open)) 'F3: and so is the microphone'
$files = & $Adb shell "run-as $AppId sh -c 'find files cache -type f 2>/dev/null'"
$audio = $files | Where-Object { $_ -match '\.(wav|pcm|raw|3gp|m4a|aac|ogg|opus|mp3|flac|amr)$' }
Assert-That ($null -eq $audio -or @($audio).Count -eq 0) 'F4: no audio file exists in the app storage'
Assert-That ($null -eq (& $Adb shell dumpsys package $AppId | Select-String 'android.permission.(SEND_SMS|QUERY_ALL_PACKAGES)')) 'F5: the installed app has none of the forbidden permissions (INTERNET is allowed since ADR-050)'

Restore-Network
Reset-Battery
if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) failed"; exit 1 }
Write-Host "`nAll Phase 16 acceptance checks passed"
