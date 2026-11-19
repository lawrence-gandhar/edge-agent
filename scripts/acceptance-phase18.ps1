<#
  Phase 18 emulator acceptance: the in-app update (ADR-051), against a local update server on 10.0.2.2:8000.
    A. A release signed with another key is refused with a reason, and nothing is installed.
    B. A newer release is announced ("Version X is available"), Update now downloads and installs it over the old one,
       and the new version number is the one installed (no uninstall in between).
    C. After the update the saved update address is still there and the card shows the new installed version
       (settings survive the update).
  Not testable on an emulator: a real ngrok HTTPS address, "Install unknown apps" from Android's own screen (the script
  allows it with appops), the once-a-day background run on a real phone's schedule.
  Builds two releases (it raises version.properties twice and puts it back afterwards), so it takes several minutes.
  Needs a running emulator (scripts/emulator.ps1). Usage: ./scripts/acceptance-phase18.ps1
#>
param([switch]$Reuse)
. "$PSScriptRoot\ui.ps1"

$failures = @()
$propsFile = Join-Path $RepoRoot 'version.properties'
$propsBackup = Get-Content $propsFile -Raw
$work = Join-Path ([IO.Path]::GetTempPath()) 'phase18'
$server = $null

function Assert-That { param([bool]$Condition, [string]$Message)
    if ($Condition) { Write-Host "PASS  $Message" } else { Write-Host "FAIL  $Message"; $script:failures += $Message } }
function Wait-ForText { param([string]$Text, [int]$Seconds = 15)
    for ($i = 0; $i -lt $Seconds; $i++) { if (Get-UiNode $Text) { return $true }; Start-Sleep 1 }; return $false }
function Hide-Keyboard {
    if ((& $Adb shell dumpsys input_method) -match 'mInputShown=true') { & $Adb shell input keyevent KEYCODE_BACK | Out-Null; Start-Sleep 1 } }
function Start-App { & $Adb shell am force-stop $AppId | Out-Null; & $Adb shell am start -W -n "$AppId/.MainActivity" | Out-Null; Start-Sleep 3 }
function Installed-Version { ((& $Adb shell dumpsys package $AppId) | Select-String 'versionName=' | Select-Object -First 1).Line.Trim() -replace 'versionName=', '' }
function Stop-Server { if ($script:server -and -not $script:server.HasExited) { Stop-Process -Id $script:server.Id -Force }; $script:server = $null }
function Start-Server { param([string]$Folder)
    Stop-Server
    # A server left over from an earlier run would keep answering for a folder that no longer exists.
    Get-NetTCPConnection -LocalPort 8000 -State Listen -ErrorAction SilentlyContinue |
        ForEach-Object { Stop-Process -Id $_.OwningProcess -Force -ErrorAction SilentlyContinue }
    $script:server = Start-Process python -ArgumentList '-m', 'http.server', '8000', '--bind', '0.0.0.0', '--directory', $Folder -WindowStyle Hidden -PassThru
    Start-Sleep 2 }

# Native tools print warnings on stderr; run them without letting that stop the script, and check the exit code.
function Invoke-Native { param([string]$Exe, [string[]]$ToolArgs)
    $previous = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try { & $Exe @ToolArgs 2>&1 | Out-Null } finally { $ErrorActionPreference = $previous }
    if ($LASTEXITCODE -ne 0) { throw "$Exe failed ($LASTEXITCODE)" } }

# Taps an element, scrolling the Settings list to find it.
function Tap-Scrolling { param([string]$Text, [switch]$Exact)
    for ($i = 0; $i -lt 5; $i++) {
        if (Get-UiNode $Text -Exact:$Exact) { Invoke-UiTap $Text -Exact:$Exact; return }
        Invoke-UiScrollDown
    }
    throw "Could not find '$Text' on the Settings screen." }
# Focusing the address field opens the keyboard, which would swallow the next taps, so it is closed again at once.
function Open-UpdateCard { Start-App; Tap-Scrolling 'Settings' -Exact; Start-Sleep 1; Tap-Scrolling 'Update address'; Start-Sleep 1; Hide-Keyboard }
function Enter-Address { param([string]$Url)
    Open-UpdateCard
    & $Adb shell input text $Url | Out-Null; Start-Sleep 1; Hide-Keyboard
    Tap-Scrolling 'Save address'; Start-Sleep 1
    if (Get-UiNode 'Agree' -Exact) { Invoke-UiTap 'Agree' -Exact } }

try {
    Assert-DeviceConnected
    if (-not $Reuse) { Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue }
    New-Item -ItemType Directory -Force "$work\first", "$work\second", "$work\badkey" | Out-Null

    if (-not $Reuse) {
        Write-Host '--- building release 1 and release 2'
        & "$PSScriptRoot\publish-update.ps1" -Dest "$work\first" -Notes 'First' | Out-Null
        & "$PSScriptRoot\publish-update.ps1" -Dest "$work\second" -Notes 'Second release: nothing else changes' | Out-Null
    }
    $first = Get-ChildItem "$work\first" -Filter *.apk | Select-Object -First 1
    $second = Get-ChildItem "$work\second" -Filter *.apk | Select-Object -First 1
    $secondManifest = Get-Content "$work\second\version.json" -Raw | ConvertFrom-Json

    Write-Host '--- release 2 re-signed with another key (the refusal case)'
    $tools = Get-ChildItem "$Sdk\build-tools" | Sort-Object Name | Select-Object -Last 1
    $keystore = "$work\other.jks"
    Remove-Item $keystore -ErrorAction SilentlyContinue
    Invoke-Native keytool @('-genkeypair', '-keystore', $keystore, '-storepass', 'password', '-keypass', 'password', '-alias', 'other', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '30', '-dname', 'CN=other')
    Invoke-Native "$($tools.FullName)\apksigner.bat" @('sign', '--ks', $keystore, '--ks-pass', 'pass:password', '--key-pass', 'pass:password', '--out', "$work\badkey\$($second.Name)", $second.FullName)
    $bad = $secondManifest | Select-Object *
    $bad.sha256 = (Get-FileHash "$work\badkey\$($second.Name)" -Algorithm SHA256).Hash.ToLower()
    $bad.sizeBytes = (Get-Item "$work\badkey\$($second.Name)").Length
    [IO.File]::WriteAllText("$work\badkey\version.json", ($bad | ConvertTo-Json), (New-Object Text.UTF8Encoding $false))

    Write-Host '--- install release 1 on the emulator'
    Invoke-AdbQuiet uninstall $AppId
    & $Adb install -r $first.FullName | Out-Null
    & $Adb shell appops set $AppId REQUEST_INSTALL_PACKAGES allow | Out-Null
    & $Adb shell pm grant $AppId android.permission.POST_NOTIFICATIONS | Out-Null
    $before = Installed-Version
    Write-Host "installed: $before"

    Write-Host '--- A. wrong signing key'
    Start-Server "$work\badkey"
    Enter-Address 'http://10.0.2.2:8000'
    Tap-Scrolling 'Check now'
    Assert-That (Wait-ForText 'is available') 'A1 the release is announced'
    Invoke-UiTap 'Update now'
    Assert-That (Wait-ForText 'did not install') 'A2 the update is refused'
    Assert-That ($null -ne (Get-UiNode 'different key')) 'A3 the reason names the different key'
    Invoke-UiTap 'OK' -Exact
    Assert-That ((Installed-Version) -eq $before) 'A4 nothing was installed'

    Write-Host '--- B. the real update'
    Start-Server "$work\second"
    Open-UpdateCard
    Tap-Scrolling 'Check now'
    Assert-That (Wait-ForText 'is available') 'B1 the new version is announced'
    Assert-That ($null -ne (Get-UiNode $secondManifest.versionName)) 'B2 the announcement names the new version'
    Invoke-UiTap 'Update now'
    $confirm = $false
    for ($i = 0; $i -lt 40 -and (Installed-Version) -eq $before; $i++) {
        $node = Get-UiNode 'Update' -Exact
        if ($node -and -not $confirm) { Invoke-UiTap 'Update' -Exact; $confirm = $true }
        Start-Sleep 2
    }
    $after = Installed-Version
    Assert-That ($after -eq $secondManifest.versionName) "B3 the new version is installed ($before -> $after)"

    Write-Host '--- C. settings survive'
    Open-UpdateCard
    Assert-That ($null -ne (Get-UiNode '10.0.2.2:8000')) 'C1 the saved update address is still there'
    Assert-That ($null -ne (Get-UiNode "Installed version: $after")) 'C2 the card shows the new installed version'
    Assert-That ($null -eq (Get-UiNode 'Agree' -Exact)) 'C3 the agreement is still given (no new question)'
} finally {
    Stop-Server
    [IO.File]::WriteAllText($propsFile, $propsBackup, (New-Object Text.UTF8Encoding $false))
}

if ($failures.Count -gt 0) { Write-Host "`n$($failures.Count) check(s) failed:"; $failures | ForEach-Object { Write-Host " - $_" }; exit 1 }
Write-Host "`nAll Phase 18 checks passed."
