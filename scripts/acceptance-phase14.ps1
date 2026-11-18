<#
  Phase 14 emulator acceptance: spoken replies and the voice settings, through the real app with Wi-Fi and data off.
    A. Both voice models (speech to text and the voice) import from the voice-models folder.
    B. Settings has a Voice card: replies on and spoken requests off by default; both switches persist across a restart.
    C. A typed request on the Dashboard still runs and shows its answer (and is not read aloud: typed requests are silent).
    D. The app's real voice session reads a sentence aloud (debug broadcast; the emulator microphone cannot say a request):
       the button becomes "Stop speaking", tapping it stops the speech at once, and a finished answer leaves timing rows
       in the Logs screen, with no words in them.
    E. With the voice deleted, speaking says so in plain words instead of failing silently.
    F. No audio file exists on the phone afterwards, and the app has no forbidden permission (INTERNET is allowed since ADR-050).
  What the voice and the speech model get right (intelligibility, cancel timing, memory, the spoken round trip through
  the real supervisor) is proved by VoiceDeviceTest and AudioSinkDeviceTest. Needs a running emulator with the debug app
  installed (gradlew :app:installDebug) and both model folders.
  Usage: ./scripts/acceptance-phase14.ps1 -SttFolder <stt bundle> -TtsFolder <tts bundle named tts-en-ljspeech>
#>
param(
    [Parameter(Mandatory = $true)][string]$SttFolder,
    [Parameter(Mandatory = $true)][string]$TtsFolder
)
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase14-failure | Out-Null; Restore-Network; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Hide-Keyboard {
    if ((& $Adb shell dumpsys input_method) -match 'mInputShown=true') { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
}
function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2; Hide-Keyboard }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Wait-Gone { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (-not (Get-UiNode $Text)) { return $true }; Start-Sleep 1 }; return $false }
function Scroll-ToText { param([string]$Text, [int]$Max = 8)
    for ($i = 0; $i -le $Max; $i++) { if (Get-UiNode $Text) { return $true }; Invoke-UiScrollDown }; return $false }
function Scroll-ToTop { 1..3 | ForEach-Object { & $Adb shell input swipe 540 400 540 1700 250; Start-Sleep -Milliseconds 250 } }
function Back { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 }
function Restore-Network { & $Adb shell svc wifi enable | Out-Null; & $Adb shell svc data enable | Out-Null }
function Speak-Aloud { param([string]$Text)
    & $Adb shell am broadcast -a com.personal.edgeagent.debug.SPEAK -p $AppId --es text ($Text -replace ' ', '\ ') | Out-Null }

$longAnswer = 'This is a long answer for the acceptance test. It has several sentences so that it is still being read when the Stop speaking button is tapped. The voice keeps going for a while. Here is one more sentence to be sure.'

& $Adb shell pm clear $AppId | Out-Null
& $Adb shell svc wifi disable | Out-Null; & $Adb shell svc data disable | Out-Null

# A. Both models import
& "$PSScriptRoot\push-voice-model.ps1" -Folder $SttFolder -Kind STT -Language en -Version 2023-02-17 -Licence Apache-2.0 -ModelType zipformer | Out-Null
& "$PSScriptRoot\push-voice-model.ps1" -Folder $TtsFolder -Kind TTS -Language en -Version 2025-07-26 -Licence 'Public domain voice data (LJ Speech)' | Out-Null
Start-App
Invoke-UiTapScrolling 'Voice Models'; Start-Sleep 1
Invoke-UiTapScrolling 'Import from the voice-models folder'
Assert-That (Wait-ForText 'Imported 2 new voice model(s)') 'A1: the speech model and the voice are imported from the folder'
Assert-That ((Scroll-ToText 'tts-en-ljspeech') -and (Scroll-ToText 'stt-en-zipformer-20M')) 'A2: both are listed'
Back

# B. The Voice card and its two switches
Start-App
Invoke-UiTapScrolling 'Settings'; Start-Sleep 1
Assert-That (Scroll-ToText 'Read answers aloud') 'B1: Settings has a Voice card with "Read answers aloud"'
Assert-That (Scroll-ToText 'Run spoken requests without asking') 'B2: and "Run spoken requests without asking"'
Assert-That ($null -ne (Get-UiNode 'Speaking speed: 100%')) 'B3: the speaking speed starts at 100%'
Assert-That (Test-UiSelected 'Read answers aloud') 'B4: replies are on by default'
Assert-That (-not (Test-UiSelected 'Run spoken requests without asking')) 'B5: spoken requests are NOT run by themselves by default'
Invoke-UiTap 'Run spoken requests without asking'
Invoke-UiTap 'Read answers aloud'
Start-App
Invoke-UiTapScrolling 'Settings'; Start-Sleep 1
Scroll-ToText 'Read answers aloud' | Out-Null
Assert-That ((Test-UiSelected 'Run spoken requests without asking') -and -not (Test-UiSelected 'Read answers aloud')) 'B6: both choices persist across a restart'
Invoke-UiTap 'Run spoken requests without asking'
Invoke-UiTap 'Read answers aloud'
Assert-That ((Test-UiSelected 'Read answers aloud') -and -not (Test-UiSelected 'Run spoken requests without asking')) 'B7: and can be put back'
Back

# C. A typed request still runs, silently
Start-App
Scroll-ToTop
Invoke-UiTap 'What should I do?'
& $Adb shell input text 'What%sis%smy%sbattery%sstatus?'
Back
Invoke-UiTap 'Run' -Exact
Assert-That (Wait-ForText 'Battery' 25) 'C1: the typed request runs and shows its answer'
Assert-That ($null -ne (Get-UiNode 'Speak')) 'C2: nothing is being spoken for a typed request'

# D. The voice session reads a sentence aloud; Stop speaking cuts it
Start-App
Speak-Aloud $longAnswer
Assert-That (Wait-ForText 'Stop speaking' 20) 'D1: while the answer is read the button reads "Stop speaking"'
Assert-That ($null -ne (Get-UiNode 'Speaking...')) 'D2: and the screen says it is speaking'
Invoke-UiTap 'Stop speaking'
Assert-That (Wait-ForText 'Speak' 5) 'D3: tapping it stops the speech and the button reads Speak again'
Assert-That ($null -eq (Get-UiNode 'Stop speaking')) 'D4: nothing is still being spoken'
Start-Sleep 3
Speak-Aloud 'Your battery is fine.'
Assert-That (Wait-ForText 'Stop speaking' 20) 'D5: a short answer is also read'
Assert-That (Wait-Gone 'Stop speaking' 30) 'D6: and ends by itself'
Back
$null = & $Adb shell input keyevent KEYCODE_HOME
Start-App
Invoke-UiTapScrolling 'Logs'; Start-Sleep 2
Assert-That (Scroll-ToText 'voice.tts.total') 'D7: a finished answer left a timing row in the Logs screen'
Assert-That ($null -eq (Get-UiNode 'battery is fine')) 'D8: the log holds no words that were said'
Back

# E. Without a voice, speaking says so
Start-App
Invoke-UiTapScrolling 'Voice Models'; Start-Sleep 1
Invoke-UiTapScrolling 'Delete tts-en-ljspeech'
Assert-That (Wait-ForText 'Deleted tts-en-ljspeech') 'E1: the voice is deleted from the Voice Models screen'
Back
Start-App
Speak-Aloud 'Hello there.'
Assert-That (Wait-ForText 'No voice is ready to read answers' 15) 'E2: with no voice, speaking says so in plain words'

# F. No audio on disk, no network permission
$files = & $Adb shell "run-as $AppId sh -c 'find files cache -type f 2>/dev/null'"
$audio = $files | Where-Object { $_ -match '\.(wav|pcm|raw|3gp|m4a|aac|ogg|opus|mp3|flac|amr)$' }
Assert-That ($null -eq $audio -or @($audio).Count -eq 0) 'F1: no audio file exists in the app storage'
$perms = & $Adb shell dumpsys package $AppId | Select-String 'android.permission.(SEND_SMS|QUERY_ALL_PACKAGES)'
Assert-That ($null -eq $perms) 'F2: the installed app has none of the forbidden permissions (INTERNET is allowed since ADR-050)'

Restore-Network
if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) failed"; exit 1 }
Write-Host "`nAll Phase 14 acceptance checks passed"
