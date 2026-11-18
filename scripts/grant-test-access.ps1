<# Enables (or disables) the accessibility service, notification listener and the sensitive-notification app-op
   through adb, for emulator testing and development.
   Real use is manual: Settings > Accessibility / Notifications > Device & app notifications (docs/ANDROID_PERMISSIONS.md).
   Usage: ./scripts/grant-test-access.ps1 [-Revoke] #>
param([switch]$Revoke)
. "$PSScriptRoot\common.ps1"

Assert-DeviceConnected
$accessibility = "$AppId/$AppId.tools.accessibility.AccessibilityAutomationService"
$listener = "$AppId/$AppId.tools.notifications.AgentNotificationListener"

# Android 8 has no `cmd notification`; the secure setting does the same job there.
function Set-Listener {
    param([bool]$Enabled)
    $verb = if ($Enabled) { 'allow_listener' } else { 'disallow_listener' }
    $output = (& $Adb shell cmd notification $verb $listener) -join ' '
    if ($output -notmatch 'No shell command') { return }
    $current = ((& $Adb shell settings get secure enabled_notification_listeners) -join '').Trim().Split(':') |
        Where-Object { $_ -and $_ -ne 'null' -and $_ -ne $listener }
    $updated = if ($Enabled) { @($current) + $listener } else { @($current) }
    if ($updated.Count -eq 0) { & $Adb shell settings delete secure enabled_notification_listeners | Out-Null }
    else { & $Adb shell settings put secure enabled_notification_listeners ($updated -join ':') | Out-Null }
}

if ($Revoke) {
    & $Adb shell settings delete secure enabled_accessibility_services | Out-Null
    Set-Listener -Enabled $false
    & $Adb shell appops set $AppId RECEIVE_SENSITIVE_NOTIFICATIONS default | Out-Null
    Write-Host 'Test access revoked.'
    return
}

& $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS | Out-Null
& $Adb shell settings put secure enabled_accessibility_services $accessibility | Out-Null
& $Adb shell settings put secure accessibility_enabled 1 | Out-Null
Set-Listener -Enabled $true
# Android 15+ hides reply notifications from untrusted listeners until the user allows this app-op.
& $Adb shell appops set $AppId RECEIVE_SENSITIVE_NOTIFICATIONS allow | Out-Null
Write-Host 'Enabled: accessibility service, notification listener, sensitive-notification access, POST_NOTIFICATIONS.'
