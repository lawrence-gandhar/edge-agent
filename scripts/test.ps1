<# Runs tests and copies every module's reports to build/test-artifacts/<timestamp>/<module>-<kind>/.
   Usage: ./scripts/test.ps1 -Suite unit|instrumented|all #>
param([ValidateSet('unit', 'instrumented', 'all')][string]$Suite = 'unit')
. "$PSScriptRoot\common.ps1"

$ReportKinds = @('reports', 'test-results', 'outputs\androidTest-results')

function Get-ModuleBuildDirs {
    Get-ChildItem $RepoRoot -Directory -Recurse -Depth 2 -Filter build |
        Where-Object { $_.FullName -notmatch '\\(build-logic|test-artifacts)\\' -and $_.Parent.FullName -ne $RepoRoot -and (Test-Path (Join-Path $_.Parent.FullName 'build.gradle.kts')) }
}

function Copy-ModuleReports {
    param($BuildDir, [string]$Destination)
    $module = $BuildDir.Parent.FullName.Substring($RepoRoot.Length).Trim('\') -replace '\\', '_'
    foreach ($kind in $ReportKinds) {
        $source = Join-Path $BuildDir.FullName $kind
        if (Test-Path $source) { Copy-Item $source (Join-Path $Destination "$module-$($kind -replace '\\', '_')") -Recurse }
    }
}

function Copy-Reports {
    $dest = Get-ArtifactPath (Get-Date -Format 'yyyyMMdd-HHmmss')
    New-Item -ItemType Directory -Force $dest | Out-Null
    Get-ModuleBuildDirs | ForEach-Object { Copy-ModuleReports -BuildDir $_ -Destination $dest }
    Write-Host "Reports copied to $dest"
}

try {
    if ($Suite -in 'unit', 'all') { Invoke-Gradle 'testDebugUnitTest' }
    if ($Suite -in 'instrumented', 'all') { Assert-DeviceConnected; Invoke-Gradle 'connectedDebugAndroidTest' }
}
finally { Copy-Reports }
