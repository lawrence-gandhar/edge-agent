<# Installs the debug APK on the connected emulator/device. #>
param([ValidateSet('Debug', 'Release')][string]$Variant = 'Debug')
. "$PSScriptRoot\common.ps1"

Assert-DeviceConnected
$apk = Get-ChildItem (Join-Path $RepoRoot "app\build\outputs\apk\$($Variant.ToLower())") -Filter *.apk | Select-Object -First 1
if (-not $apk) { throw 'APK not found. Run scripts/build.ps1 first.' }
& $Adb install -r $apk.FullName
if ($LASTEXITCODE -ne 0) { throw 'adb install failed.' }
