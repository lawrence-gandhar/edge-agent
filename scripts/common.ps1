# Shared helpers dot-sourced by every script (DRY). Not meant to be run directly.
$ErrorActionPreference = 'Stop'

$script:RepoRoot  = Split-Path -Parent $PSScriptRoot
$script:AppId     = 'com.personal.edgeagent'
$script:Sdk       = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$script:Adb       = Join-Path $Sdk 'platform-tools\adb.exe'
$script:Emulator  = Join-Path $Sdk 'emulator\emulator.exe'
$script:ArtifactDir = Join-Path $RepoRoot 'build\test-artifacts'

# Java in this environment fails on IPv6 redirects when Gradle downloads artifacts (see docs/TROUBLESHOOTING.md).
$env:JAVA_OPTS = '-Djava.net.preferIPv4Stack=true'

function Invoke-Gradle {
    param([Parameter(ValueFromRemainingArguments)][string[]]$GradleArgs)
    Push-Location $RepoRoot
    try { & .\gradlew.bat @GradleArgs; if ($LASTEXITCODE -ne 0) { throw "Gradle failed: $GradleArgs" } }
    finally { Pop-Location }
}

function Get-ArtifactPath {
    param([string]$Name)
    New-Item -ItemType Directory -Force $ArtifactDir | Out-Null
    Join-Path $ArtifactDir $Name
}

function Assert-DeviceConnected {
    $lines = & $Adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '\tdevice$' }
    if (-not $lines) { throw 'No emulator/device connected. Run scripts/emulator.ps1 first.' }
}

# adb prints benign warnings on stderr (e.g. "task brought to the front"); this keeps strict mode from failing on them.
function Invoke-AdbQuiet {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { & $Adb @args 2>&1 | Out-Null } finally { $ErrorActionPreference = $previous }
}
