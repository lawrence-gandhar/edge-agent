<# Measures cold-start time (am start -W TotalTime) over N runs and prints the median. Baselines go to TEST_RESULTS.md. #>
param([int]$Runs = 5)
. "$PSScriptRoot\common.ps1"

function Measure-ColdStart {
    & $Adb shell am force-stop $AppId | Out-Null
    Start-Sleep -Seconds 2
    $line = (& $Adb shell am start -W -n "$AppId/.MainActivity") | Where-Object { $_ -match 'TotalTime' }
    if (-not $line) { throw 'No TotalTime in am start output (is the app installed?).' }
    [int]($line -replace '\D', '')
}

Assert-DeviceConnected
$times = 1..$Runs | ForEach-Object { Measure-ColdStart }
$sorted = $times | Sort-Object
$median = $sorted[[int][math]::Floor($sorted.Count / 2)]
Write-Host "Cold start (ms): $($times -join ', ')  median=$median"
