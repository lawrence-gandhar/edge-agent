<# Boots an AVD, waits for boot completion and disables animations for stable UI tests.
   Usage: ./scripts/emulator.ps1 -Avd Agent_API35 [-Headless] [-Wipe] #>
param([string]$Avd = 'Agent_API35', [switch]$Headless, [switch]$Wipe)
. "$PSScriptRoot\common.ps1"

function Start-EmulatorProcess {
    $emuArgs = @('-avd', $Avd, '-no-snapshot-save', '-no-boot-anim')
    if ($Headless) { $emuArgs += '-no-window' }
    if ($Wipe) { $emuArgs += '-wipe-data' }
    Start-Process -FilePath $Emulator -ArgumentList $emuArgs -WindowStyle Hidden | Out-Null
}

function Wait-ForBoot {
    & $Adb wait-for-device | Out-Null
    for ($i = 0; $i -lt 120; $i++) {
        if ((& $Adb shell getprop sys.boot_completed 2>$null).Trim() -eq '1') { return }
        Start-Sleep -Seconds 3
    }
    throw "Emulator '$Avd' did not finish booting within 6 minutes."
}

function Disable-Animations {
    foreach ($key in 'window_animation_scale', 'transition_animation_scale', 'animator_duration_scale') {
        & $Adb shell settings put global $key 0 | Out-Null
    }
}

Start-EmulatorProcess
Wait-ForBoot
Disable-Animations
Write-Host "Emulator '$Avd' ready (API $((& $Adb shell getprop ro.build.version.sdk).Trim()))."
