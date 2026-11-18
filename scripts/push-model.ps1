<#
  Puts a .litertlm model file into the debug app's private models folder on the running emulator, so the Models screen
  can import it ("Import from the models folder"). The app must be installed (debug builds only: this uses run-as).
  Usage: ./scripts/push-model.ps1 -Model D:\android_apps\models\gemma-4-E2B-it.litertlm
  On a real phone use the "Import a model file" button instead: it opens the system file picker.
#>
param([Parameter(Mandatory = $true)][string]$Model)
. "$PSScriptRoot\common.ps1"

if (-not (Test-Path $Model)) { throw "Model file not found: $Model" }
$name = Split-Path $Model -Leaf
$staging = "/data/local/tmp/$name"
# adb push reports progress on stderr, which strict mode would treat as a failure.
Invoke-AdbQuiet push $Model $staging
& $Adb shell "run-as $AppId sh -c 'mkdir -p files/models && cp $staging files/models/$name && ls -la files/models'"
& $Adb shell "rm $staging"
