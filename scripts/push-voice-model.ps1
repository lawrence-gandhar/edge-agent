<#
  Puts a voice model folder into the debug app's private voice-models folder on the running emulator, so the Voice
  Models screen can import it ("Import from the voice-models folder"). The app must be installed (debug builds only:
  this uses run-as). An asset.properties file naming the kind is written into the pushed folder.
  Usage: ./scripts/push-voice-model.ps1 -Folder D:\models\stt-en -Kind STT -Language en -Version 1 -Licence Apache-2.0 [-ModelType zipformer]
  On a real phone zip the folder and use the "Import a ... model" buttons: they open the system file picker.
#>
param(
    [Parameter(Mandatory = $true)][string]$Folder,
    [Parameter(Mandatory = $true)][ValidateSet('STT', 'TTS', 'VAD', 'KWS')][string]$Kind,
    [string]$Language = 'unknown',
    [string]$Version = 'unknown',
    [string]$Licence = 'unknown',
    # The engine's name for the model family when it cannot detect it itself (for example 'zipformer'); optional.
    [string]$ModelType = '',
    # 'greedy_search' (default, fastest) or 'modified_beam_search'; optional.
    [string]$DecodingMethod = ''
)
. "$PSScriptRoot\common.ps1"

if (-not (Test-Path $Folder -PathType Container)) { throw "Model folder not found: $Folder" }
$name = (Split-Path $Folder -Leaf) -replace '[^A-Za-z0-9._-]', '_'
$staging = "/data/local/tmp/voice-$name"
# adb push reports progress on stderr, which strict mode would treat as a failure.
Invoke-AdbQuiet push $Folder $staging
$manifest = "kind=$Kind`nlanguage=$Language`nversion=$Version`nlicence=$Licence`n"
if ($ModelType) { $manifest += "modelType=$ModelType`n" }
if ($DecodingMethod) { $manifest += "decodingMethod=$DecodingMethod`n" }
$manifestFile = Join-Path ([IO.Path]::GetTempPath()) 'asset.properties'
[IO.File]::WriteAllText($manifestFile, $manifest)
Invoke-AdbQuiet push $manifestFile "$staging/asset.properties"
& $Adb shell "run-as $AppId sh -c 'mkdir -p files/voice-models && rm -rf files/voice-models/$name && cp -r $staging files/voice-models/$name && ls -la files/voice-models'"
& $Adb shell "rm -r $staging"
