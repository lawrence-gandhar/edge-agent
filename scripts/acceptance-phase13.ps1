<#
  Phase 13 emulator acceptance: speech to text, push to talk, through the real Dashboard.
    A. Speak asks for the microphone first; allowing it starts listening ("Listening...").
    B. Listening with nothing said ends with "I did not hear anything" (the no-speech limit), never hangs.
    C. "Stop listening" ends a session at once and the button reads "Speak" again.
    D. The Permissions screen lists the microphone as granted; the Privacy Dashboard states the audio promise.
    E. With no speech model imported, Speak says so instead of listening.
    F. No audio file exists on the phone afterwards, and the app has no forbidden permission (INTERNET is allowed since ADR-050).
    G. All of it works with Wi-Fi and mobile data switched off.
  What the speech model gets right (accuracy, pauses, cancel timing) is proved by SpeechDeviceTest with real recordings:
  the emulator's microphone is not speech. Needs a running emulator with the debug app installed (gradlew :app:installDebug)
  and the speech model bundle folder: -ModelFolder D:\...\stt-en-zipformer-20M (a folder with encoder, decoder, joiner, tokens).
  Usage: ./scripts/acceptance-phase13.ps1 -ModelFolder <folder>
#>
param([Parameter(Mandatory = $true)][string]$ModelFolder)
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase13-failure | Out-Null; Restore-Network; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Hide-Keyboard {
    if ((& $Adb shell dumpsys input_method) -match 'mInputShown=true') { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
}
function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2; Hide-Keyboard }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Scroll-ToText { param([string]$Text, [int]$Max = 8)
    for ($i = 0; $i -le $Max; $i++) { if (Get-UiNode $Text) { return $true }; Invoke-UiScrollDown }; return $false }
function Back { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
function Restore-Network { & $Adb shell svc wifi enable | Out-Null; & $Adb shell svc data enable | Out-Null }
function Tap-PermissionDialog {
    # Android 10 and later offer "While using the app"; earlier versions a plain "Allow" (shown as ALLOW). The dialog's
    # title also contains "Allow", so the button is matched by its whole text.
    foreach ($label in 'While using the app', 'WHILE USING THE APP', 'Allow', 'ALLOW') {
        if (Get-UiNode $label -Exact) { Invoke-UiTap $label -Exact; return $true }
    }
    return $false
}

& $Adb shell pm clear $AppId | Out-Null
& $Adb shell svc wifi disable | Out-Null; & $Adb shell svc data disable | Out-Null

# E. With no model: Speak explains instead of listening (microphone allowed first so only the model is missing)
& $Adb shell pm grant $AppId android.permission.RECORD_AUDIO | Out-Null
Start-App
Assert-That (Wait-ForText 'Speak') 'A0: the Dashboard has a Speak button'
Invoke-UiTap 'Speak'
Assert-That (Wait-ForText 'No speech model is ready') 'E1: without a speech model Speak says so instead of listening'
& $Adb shell pm revoke $AppId android.permission.RECORD_AUDIO | Out-Null

# Import the model through the real Voice Models screen
& "$PSScriptRoot\push-voice-model.ps1" -Folder $ModelFolder -Kind STT -Language en -Version 2023-02-17 -Licence Apache-2.0 -ModelType zipformer | Out-Null
Start-App
Invoke-UiTapScrolling 'Voice Models'; Start-Sleep 1
Invoke-UiTapScrolling 'Import from the voice-models folder'
Assert-That (Wait-ForText 'Imported 1 new voice model(s)') 'A1: the speech model is imported from the folder'
Back

# A. Permission, then listening
Start-App
Invoke-UiTap 'Speak'
$asked = $false
for ($i = 0; $i -lt 8 -and -not $asked; $i++) { $asked = [bool](Tap-PermissionDialog); if (-not $asked) { Start-Sleep 1 } }
Assert-That $asked 'A2: Speak asks for the microphone first'
Assert-That (Wait-ForText 'Listening' 15) 'A3: after allowing it the app is listening'

# B. Nothing said: the no-speech limit ends the session
Assert-That (Wait-ForText 'I did not hear anything' 25) 'B1: listening to silence ends with "I did not hear anything"'
Assert-That ($null -ne (Get-UiNode 'Speak')) 'B2: the button is back to Speak'

# C. Stop listening
Invoke-UiTap 'Speak'
Assert-That (Wait-ForText 'Stop listening' 15) 'C1: while listening the button reads Stop listening'
Invoke-UiTap 'Stop listening'
Start-Sleep 1
Assert-That ($null -eq (Get-UiNode 'Stop listening')) 'C2: Stop listening ends the session at once'
Assert-That ($null -ne (Get-UiNode 'Speak')) 'C3: the button reads Speak again'

# D. Permissions and privacy screens
Start-App
Invoke-UiTapScrolling 'Permissions'; Start-Sleep 1
Assert-That (Scroll-ToText 'Microphone') 'D1: the Permissions screen lists the microphone'
# Only the microphone is granted in this run, and "Not granted" has a small g, so the capital-G label is the microphone's.
Assert-That (Scroll-ToText 'Granted') 'D2: it shows as granted'
Back
Invoke-UiTapScrolling 'Privacy Dashboard'; Start-Sleep 1
Assert-That (Scroll-ToText 'sound is turned into text on this phone') 'D3: the Privacy Dashboard states what happens to the sound'
Assert-That (Scroll-ToText 'RECORD_AUDIO') 'D4: and lists the microphone permission the app asks for'

# F. No audio on disk, no network permission
$files = & $Adb shell "run-as $AppId sh -c 'find files cache -type f 2>/dev/null'"
$audio = $files | Where-Object { $_ -match '\.(wav|pcm|raw|3gp|m4a|aac|ogg|opus|mp3|flac|amr)$' }
Assert-That ($null -eq $audio -or @($audio).Count -eq 0) 'F1: no audio file exists in the app storage'
$perms = & $Adb shell dumpsys package $AppId | Select-String 'android.permission.(SEND_SMS|QUERY_ALL_PACKAGES)'
Assert-That ($null -eq $perms) 'F2: the installed app has none of the forbidden permissions (INTERNET is allowed since ADR-050)'

Restore-Network
if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) failed"; exit 1 }
Write-Host "`nAll Phase 13 acceptance checks passed"
