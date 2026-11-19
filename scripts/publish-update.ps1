<#
  Publishes a release for the in-app updater (ADR-051, Phase 18).
    1. raises the release number in version.properties (unless -NoBump), so the release has a new version
    2. builds Debug and the signed Release (scripts/build.ps1 does the signing and the checks)
    3. copies the signed APK into -Dest and writes -Dest\version.json (versionCode, versionName, apk, size, sha256, notes)
  Then serve -Dest over HTTPS yourself, for example `python -m http.server 8000` and `ngrok http 8000`, and put that
  address in the app (Settings > App updates).
  Usage: ./scripts/publish-update.ps1 -Dest <folder> [-Notes "what changed"] [-NoBump]
#>
param(
    [Parameter(Mandatory = $true)][string]$Dest,
    [string]$Notes = '',
    [switch]$NoBump
)
. "$PSScriptRoot\common.ps1"

$props = Join-Path $RepoRoot 'version.properties'
if (-not $NoBump) {
    $text = Get-Content $props -Raw
    $next = [int]([regex]::Match($text, '(?m)^release=(\d+)').Groups[1].Value) + 1
    [IO.File]::WriteAllText($props, ($text -replace '(?m)^release=\d+', "release=$next"), (New-Object Text.UTF8Encoding $false))
}

& "$PSScriptRoot\build.ps1"
& "$PSScriptRoot\build.ps1" -Variant Release

$signed = Join-Path $RepoRoot 'app\build\outputs\apk\release\app-release-signed.apk'
$tools = Get-ChildItem "$Sdk\build-tools" | Sort-Object Name | Select-Object -Last 1
$badging = (& "$($tools.FullName)\aapt2.exe" dump badging $signed) -match '^package:' | Select-Object -First 1
if ($badging -notmatch "versionCode='(\d+)' versionName='([^']+)'") { throw "Could not read the version from $signed" }
$code = [long]$Matches[1]; $name = $Matches[2]

New-Item -ItemType Directory -Force $Dest | Out-Null
$file = "edge-agent-$name.apk"
Copy-Item $signed (Join-Path $Dest $file) -Force
$manifest = [ordered]@{
    versionCode = $code; versionName = $name; apk = $file
    sizeBytes = (Get-Item (Join-Path $Dest $file)).Length
    sha256 = (Get-FileHash (Join-Path $Dest $file) -Algorithm SHA256).Hash.ToLower()
    notes = $Notes
}
[IO.File]::WriteAllText((Join-Path $Dest 'version.json'), ($manifest | ConvertTo-Json), (New-Object Text.UTF8Encoding $false))
Write-Host "Published version $name (code $code) to $Dest"
