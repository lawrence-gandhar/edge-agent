<# Captures a screenshot from the connected device. Usage: ./scripts/screenshot.ps1 -Name phase0-launch #>
param([Parameter(Mandatory)][string]$Name)
. "$PSScriptRoot\common.ps1"

Assert-DeviceConnected
$path = Get-ArtifactPath "$Name.png"
cmd /c "`"$Adb`" exec-out screencap -p > `"$path`""
Write-Host "Screenshot saved to $path"
