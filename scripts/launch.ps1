<# Cold-starts the app and prints the Android-reported launch time (TotalTime, ms). #>
. "$PSScriptRoot\common.ps1"

Assert-DeviceConnected
& $Adb shell am force-stop $AppId | Out-Null
$out = & $Adb shell am start -W -n "$AppId/.MainActivity"
$out | Write-Host
if (-not ($out -match 'Status: ok')) { throw 'App did not launch (Status: ok missing).' }
