<# Fails if the merged manifest declares forbidden permissions (docs/OFFLINE_OPERATION.md). INTERNET is allowed since ADR-050 (optional Server mode); the Konsist rule confines network code to :remote:ollama. #>
param([ValidateSet('Debug', 'Release')][string]$Variant = 'Debug')
. "$PSScriptRoot\common.ps1"

$forbidden = @('android.permission.SEND_SMS', 'android.permission.QUERY_ALL_PACKAGES')
$manifest = Get-ChildItem (Join-Path $RepoRoot "app\build\intermediates\merged_manifests") -Recurse -Filter AndroidManifest.xml |
    Where-Object { $_.FullName -match $Variant } | Select-Object -First 1
if (-not $manifest) { throw "Merged manifest for $Variant not found. Build first." }

$content = Get-Content $manifest.FullName -Raw
$hits = $forbidden | Where-Object { $content -match [regex]::Escape($_) }
if ($hits) { throw "Forbidden permission(s) in merged manifest: $($hits -join ', ')" }
Write-Host "Manifest OK: none of [$($forbidden -join ', ')] declared."
