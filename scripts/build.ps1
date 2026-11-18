<# Assembles the app and runs static checks + manifest verification.
   Usage: ./scripts/build.ps1 [-Variant Debug|Release] #>
param([ValidateSet('Debug', 'Release')][string]$Variant = 'Debug')
. "$PSScriptRoot\common.ps1"

Invoke-Gradle "assemble$Variant" 'detekt' "lint$Variant"
& "$PSScriptRoot\verify-manifest.ps1" -Variant $Variant
