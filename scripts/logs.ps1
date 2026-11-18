<# Dumps logcat for the app process (and crash buffer) to build/test-artifacts/logcat.txt. #>
. "$PSScriptRoot\common.ps1"

Assert-DeviceConnected
$out = Get-ArtifactPath 'logcat.txt'
$appPid = (& $Adb shell pidof $AppId).Trim()
if ($appPid) { & $Adb logcat -d --pid=$appPid | Set-Content $out } else { Set-Content $out '' }
& $Adb logcat -d -b crash | Add-Content $out
$fatal = Select-String -Path $out -Pattern 'FATAL EXCEPTION' -SimpleMatch
Write-Host "Log saved to $out ($(@($fatal).Count) fatal exception(s))."
