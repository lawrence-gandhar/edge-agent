<#
  The whole emulator acceptance run: every phase's acceptance script, in order, on the emulator that is running.
  Each script is run as its own process so one failure cannot hide another; the output of every script goes to
  build/test-artifacts/acceptance-phaseN.log and a one-line summary per phase is printed at the end and saved to
  build/test-artifacts/acceptance-summary.txt.
  Needs the debug app and its test APK installed and the Gemma model pushed (scripts/push-model.ps1) for Phases 6 and 7.
  The voice phases need the model bundle folders (Phase 13 to 16: speech, voice, wake word); a voice phase without its
  folder is reported as SKIPPED, which is not a pass.
  Usage: ./scripts/acceptance.ps1 [-Phases 1,2,3] [-Model <gemma .litertlm>] [-SttFolder <dir>] [-TtsFolder <dir>] [-KwsFolder <dir>]
  (default: all of 1 to 16; Phase 9 restarts the emulator; Phase 11 has no emulator script)
#>
param(
    [int[]]$Phases = (1..16),
    [string]$Model = 'D:/android_apps/models/gemma-4-E2B-it.litertlm',
    [string]$SttFolder = '',
    [string]$TtsFolder = '',
    [string]$KwsFolder = ''
)
. "$PSScriptRoot\common.ps1"

$summary = @()
foreach ($phase in $Phases) {
    $script = Join-Path $PSScriptRoot ("acceptance-phase{0}.ps1" -f $phase)
    if (-not (Test-Path $script)) { $summary += "Phase ${phase}: no script"; continue }
    $log = Get-ArtifactPath "acceptance-phase$phase.log"
    Write-Host "== Phase $phase"
    $started = Get-Date
    $extra = switch ($phase) {
        { $_ -in 6, 7 } { @('-Model', $Model) }
        { $_ -in 13, 15 } { if ($SttFolder) { @('-ModelFolder', $SttFolder) } else { $null } }
        14 { if ($SttFolder -and $TtsFolder) { @('-SttFolder', $SttFolder, '-TtsFolder', $TtsFolder) } else { $null } }
        16 { if ($KwsFolder) { @('-ModelFolder', $KwsFolder) } else { $null } }
        default { ,@() }
    }
    if ($null -eq $extra) { $line = "Phase ${phase}: SKIPPED (model folder not given)"; Write-Host $line; $summary += $line; continue }
    # A child's stderr is not a failure of this script (common.ps1 makes errors terminating).
    $ErrorActionPreference = 'Continue'
    & powershell -NoProfile -ExecutionPolicy Bypass -File $script @extra *> $log
    $ErrorActionPreference = 'Stop'
    $code = $LASTEXITCODE
    $text = Get-Content $log -Raw
    $passed = ([regex]::Matches($text, '(?m)^PASS ')).Count
    $failed = ([regex]::Matches($text, '(?m)^FAIL ')).Count
    $seconds = [int]((Get-Date) - $started).TotalSeconds
    $state = if ($code -eq 0 -and $failed -eq 0) { 'PASS' } else { 'FAIL' }
    $line = "Phase ${phase}: $state ($passed passed, $failed failed, ${seconds}s)"
    Write-Host $line
    $summary += $line
}

$summary | Set-Content (Get-ArtifactPath 'acceptance-summary.txt')
Write-Host "`n--- Acceptance summary ---"
$summary | ForEach-Object { Write-Host $_ }
if ($summary -match 'FAIL|no script') { exit 1 }
