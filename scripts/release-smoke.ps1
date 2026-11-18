<#
  Runs the signed RELEASE (R8) build on the emulator with the real speech and wake word models, which the debug-only
  `run-as` route cannot do for a release build. It needs a userdebug emulator image (`adb root` works): the bundles are
  copied into the app's private folder as root, then the app imports them through its own screen.
    R1 the release build installs and is not debuggable
    R2 the three bundles import through the Voice Models screen
    R3 Speak loads the speech model through the engine (the engine's JNI names survive R8) and the session ends cleanly
    R4 the wake word loads its model through the engine and listens (status "Listening for the wake phrase", microphone open)
    R5 no crash, no missing JNI method, no missing class in the log
  Usage: ./scripts/release-smoke.ps1 -SttFolder <dir> -KwsFolder <dir> [-TtsFolder <dir>]
  Restores the debug build afterwards with ./gradlew :app:installDebug (run it yourself when you need it).
#>
param(
    [Parameter(Mandatory = $true)][string]$SttFolder,
    [Parameter(Mandatory = $true)][string]$KwsFolder,
    [string]$TtsFolder = ''
)
. "$PSScriptRoot\ui.ps1"

$failures = @()
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Wait-Until { param([scriptblock]$Condition, [int]$Seconds = 15)
    for ($i = 0; $i -lt $Seconds; $i++) { if (& $Condition) { return $true }; Start-Sleep 1 }; return $false }
function Mic-Open {
    $log = (& $Adb shell dumpsys audio) -split "`n" | Where-Object { $_ -match "pack:$AppId" -and $_ -match ' rec ' }
    $last = @{}
    foreach ($line in $log) { if ($line -match ' rec (\w+) riid:(\d+)') { $last[$Matches[2]] = $Matches[1] } }
    return @($last.Values | Where-Object { $_ -ne 'stop' -and $_ -ne 'release' }).Count -gt 0
}

$release = Get-ChildItem "$PSScriptRoot\..\app\build\outputs\apk\release" -Filter *-release-unsigned.apk | Select-Object -First 1
if (-not $release) { throw "Build it first: ./gradlew assembleRelease" }
$tools = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" | Sort-Object Name | Select-Object -Last 1
$signed = Join-Path ([IO.Path]::GetTempPath()) 'edgeagent-release-signed.apk'
& "$($tools.FullName)\apksigner.bat" sign --ks "$env:USERPROFILE\.android\debug.keystore" --ks-pass pass:android --key-pass pass:android --out $signed $release.FullName
if ($LASTEXITCODE -ne 0) { throw "Signing failed" }

& $Adb root | Out-Null; Start-Sleep 3
& $Adb uninstall $AppId | Out-Null
& $Adb install -r $signed | Out-Null
& $Adb shell pm grant $AppId android.permission.RECORD_AUDIO | Out-Null
& $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS | Out-Null
Assert-That (-not ((& $Adb shell dumpsys package $AppId | Out-String) -match 'DEBUGGABLE')) 'R1: the release build is installed and is not debuggable'

& $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 3
& $Adb shell am force-stop $AppId | Out-Null
$uid = (((& $Adb shell pm list packages -U $AppId) | Where-Object { $_ -match "package:$([regex]::Escape($AppId)) " }) -replace '.*uid:', '').Trim()
$bundles = @(
    @{ Folder = $SttFolder; Kind = 'STT'; Extra = "modelType=zipformer`n" },
    @{ Folder = $KwsFolder; Kind = 'KWS'; Extra = "modelType=zipformer2`n" }
)
if ($TtsFolder) { $bundles += @{ Folder = $TtsFolder; Kind = 'TTS'; Extra = '' } }
& $Adb shell "mkdir -p /data/data/$AppId/files/voice-models"
foreach ($b in $bundles) {
    $name = Split-Path $b.Folder -Leaf
    Invoke-AdbQuiet push $b.Folder "/data/local/tmp/$name"
    $manifest = "kind=$($b.Kind)`nlanguage=en`nversion=1`nlicence=see VOICE_MODELS.md`n$($b.Extra)"
    $file = Join-Path ([IO.Path]::GetTempPath()) 'asset.properties'
    [IO.File]::WriteAllText($file, $manifest)
    Invoke-AdbQuiet push $file "/data/local/tmp/$name/asset.properties"
    & $Adb shell "rm -rf /data/data/$AppId/files/voice-models/$name; cp -r /data/local/tmp/$name /data/data/$AppId/files/voice-models/$name; rm -r /data/local/tmp/$name"
}
Invoke-AdbQuiet shell "chown -R ${uid}:${uid} /data/data/$AppId/files; restorecon -R /data/data/$AppId/files"

& $Adb logcat -c
& $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 3
Invoke-UiTapScrolling 'Voice Models'; Start-Sleep 1
Invoke-UiTapScrolling 'Import from the voice-models folder'
Assert-That (Wait-ForText "Imported $($bundles.Count) new voice model(s)") 'R2: the bundles import through the Voice Models screen'
& $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1

# R3: speech model through the engine
& $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 3
Invoke-UiTap 'Speak'
Assert-That (Wait-ForText 'Listening' 10) 'R3a: Speak starts listening (the speech model loaded through the engine)'
Assert-That (Wait-Until { -not (Get-UiNode 'Listening') } 25) 'R3b: the session ends by itself (silent microphone) without a crash'

# R4: the wake word
Invoke-UiTapScrolling 'Settings'; Start-Sleep 1
Invoke-UiTapScrolling 'Listen for the wake phrase'
Invoke-UiTap 'I agree, turn it on'
Assert-That (Wait-ForText 'Listening for the wake phrase' 20) 'R4a: the wake word model loads through the engine and it listens'
Assert-That (Wait-Until { Mic-Open } 10) 'R4b: the microphone is open for it'
Invoke-UiTapScrolling 'Listen for the wake phrase'
Assert-That (Wait-Until { -not (Mic-Open) } 10) 'R4c: switching it off lets the microphone go'

# R5: the log
Start-Sleep 2
$log = & $Adb logcat -d | Out-String
$bad = [regex]::Matches($log, "(?m)^.*(FATAL EXCEPTION|UnsatisfiedLinkError|NoSuchMethodError|NoSuchFieldError|ClassNotFoundException|Fatal signal).*$") |
    Where-Object { $_.Value -match $AppId -or $_.Value -match 'FATAL|Fatal signal|NoSuchMethod|NoSuchField|ClassNotFound|Unsatisfied' }
Assert-That (@($bad).Count -eq 0) 'R5: no crash, missing JNI method or missing class in the log'
if (@($bad).Count -gt 0) { $bad | Select-Object -First 5 | ForEach-Object { Write-Host $_.Value } }
Write-Host ("Release APK: {0:N1} MB" -f ($release.Length / 1MB))

if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) failed"; exit 1 }
Write-Host "`nRelease smoke passed"
