<#
  Phase 6 emulator acceptance, driven through the real screens with a REAL model: the model file is placed in the app,
  imported (its SHA-256 is compared with the one computed here on the host), loaded, asked a question with Wi-Fi and
  mobile data switched off, unloaded, and deleted. Gemini Nano must report itself unavailable on the emulator.
  Requires the rebuilt debug app (install.ps1 does not build) on a running emulator, and a .litertlm model file.
  Usage: ./scripts/acceptance-phase6.ps1 -Model D:\android_apps\models\gemma-4-E2B-it.litertlm
#>
param([Parameter(Mandatory = $true)][string]$Model)
. "$PSScriptRoot\ui.ps1"

$failures = @()
trap { Write-Host "ERROR: $($_ | Out-String)"; & "$PSScriptRoot\screenshot.ps1" -Name phase6-failure | Out-Null; & $Adb shell svc wifi enable | Out-Null; & $Adb shell svc data enable | Out-Null; throw }
function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }

function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 2 }
function Wait-ForText { param([string]$Text, [int]$Seconds = 12)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Scroll-To { param([string]$Text)
    for ($i = 0; $i -lt 10 -and -not (Get-UiNode $Text); $i++) { & $Adb shell input swipe 540 1400 540 700 600; Start-Sleep 1 } }
function Tap-Scrolling { param([string]$Text) Scroll-To $Text; Invoke-UiTap $Text }
function Scroll-ToTop { 1..3 | ForEach-Object { & $Adb shell input swipe 540 400 540 1700 250; Start-Sleep -Milliseconds 250 } }
function Open-Models { Start-App; Tap-Scrolling 'Model Management'; Wait-ForText 'On-device runtime' | Out-Null }

$modelName = [IO.Path]::GetFileNameWithoutExtension($Model)
$hostHash = (Get-FileHash $Model -Algorithm SHA256).Hash.ToLower()
Assert-That ($hostHash.Length -eq 64) "Setup: the host SHA-256 of $modelName is $($hostHash.Substring(0, 16))..."

& $Adb shell pm clear $AppId | Out-Null
Start-Sleep 2
& "$PSScriptRoot\push-model.ps1" -Model $Model | Out-Null

# A. Nothing imported yet, nothing loaded
Open-Models
Assert-That (Wait-ForText 'No model loaded') 'A1: the screen says no model is loaded'
Assert-That ($null -ne (Get-UiNode 'No models imported yet')) 'A2: the screen says no models are imported'

# B. Import from the models folder: hashing a multi-gigabyte file takes a while
Tap-Scrolling 'Import from the models folder'
Assert-That (Wait-ForText 'new model file' 180) 'B1: the folder import finishes'
Assert-That ($null -ne (Get-UiNode "Imported 1 new")) 'B2: exactly one new model file was imported'
Scroll-To $modelName
Assert-That ($null -ne (Get-UiNode $modelName)) "B3: the model card shows $modelName"
Assert-That ($null -ne (Get-UiNode "SHA-256 $($hostHash.Substring(0, 16))")) 'B4: the shown SHA-256 matches the one computed on the host'
& "$PSScriptRoot\screenshot.ps1" -Name phase6-imported | Out-Null

# C. Load it
Tap-Scrolling "Load $modelName"
Assert-That (Wait-ForText "Loaded: $modelName" 120) 'C1: the model loads'
$loadedText = (Get-UiNode "Loaded: $modelName").text
Write-Host "      $loadedText"

# D. Ask with Wi-Fi and mobile data OFF: inference never needs a network
& $Adb shell svc wifi disable | Out-Null
& $Adb shell svc data disable | Out-Null
Start-Sleep 2
Tap-Scrolling 'Your prompt'
& $Adb shell input text 'Reply%swith%sthe%ssingle%sword:%spong'
& $Adb shell input keyevent KEYCODE_BACK | Out-Null
Start-Sleep 1
Tap-Scrolling 'Ask the model'
Assert-That (Wait-ForText 'Answered in' 180) 'D1: the model answers with the network switched off'
$answerLine = (Get-UiNode 'Answered in').text
Write-Host "      $answerLine"
Assert-That ($answerLine -match 'about [\d.]+ tokens/s') 'D2: the answer reports its timing and an estimated speed'
Assert-That ($null -ne (Get-UiNode 'pong')) 'D3: the answer is on screen and contains the word asked for'
& "$PSScriptRoot\screenshot.ps1" -Name phase6-answer | Out-Null
& $Adb shell svc wifi enable | Out-Null
& $Adb shell svc data enable | Out-Null

# E. The loaded model is released on request and asking again explains why it cannot answer
Scroll-ToTop
Tap-Scrolling 'Unload the model'
Assert-That (Wait-ForText 'Model unloaded') 'E1: the model unloads'
Assert-That ($null -ne (Get-UiNode 'No model loaded')) 'E2: the screen says no model is loaded again'
Tap-Scrolling 'Ask the model'
Assert-That (Wait-ForText 'litert-lm: No LiteRT-LM model is loaded' 20) 'E3: asking without a model says why, and names the provider'
Assert-That ($null -ne (Get-UiNode 'gemini-nano')) 'E4: Gemini Nano is reported unavailable on the emulator (no fallback exists)'
& "$PSScriptRoot\screenshot.ps1" -Name phase6-unavailable | Out-Null

# F. The imported model survives a restart, but is not loaded
Open-Models
Scroll-To $modelName
Assert-That ($null -ne (Get-UiNode $modelName)) 'F1: the imported model is still listed after a restart'
Scroll-ToTop
Assert-That ($null -ne (Get-UiNode 'No model loaded')) 'F2: nothing is loaded after a restart'

# G. Deleting removes the file as well as the entry
Tap-Scrolling "Delete $modelName"
Assert-That (Wait-ForText 'No models imported yet' 20) 'G1: the model is gone from the list'
$left = & $Adb shell "run-as $AppId ls files/models"
Assert-That (-not ($left -match 'litertlm')) 'G2: the model file is deleted from the app'

# H. Phase 5 regression: the scripted engine still passes
Start-App
Tap-Scrolling 'Engine Demo'
Assert-That (Wait-ForText 'Scripted agents, no model') 'H1: the Engine Demo still opens'
Scroll-To 'Run B'; Invoke-UiTap 'Run B' -Exact
Assert-That (Wait-ForText 'PASSED' 30) 'H2: scenario B still passes'

if ($failures.Count) { throw "Acceptance failed: $($failures -join '; ')" }
Write-Host "`nPhase 6 emulator acceptance: ALL PASSED"
