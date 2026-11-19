<# Assembles the app and runs static checks + manifest verification.
   Usage: ./scripts/build.ps1 [-Variant Debug|Release] #>
param([ValidateSet('Debug', 'Release')][string]$Variant = 'Debug')
. "$PSScriptRoot\common.ps1"

Invoke-Gradle "assemble$Variant" 'detekt' "lint$Variant"
& "$PSScriptRoot\verify-manifest.ps1" -Variant $Variant

if ($Variant -eq 'Release') {
    # ponytail: signs with the debug keystore (sideload use); swap --ks for a real release keystore before publishing.
    $dir = "$PSScriptRoot\..\app\build\outputs\apk\release"
    $tools = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" | Sort-Object Name | Select-Object -Last 1
    & "$($tools.FullName)\apksigner.bat" sign --ks "$env:USERPROFILE\.android\debug.keystore" --ks-pass pass:android --key-pass pass:android --out "$dir\app-release-signed.apk" "$dir\app-release-unsigned.apk"
    if ($LASTEXITCODE -ne 0) { throw 'Signing failed' }
    & "$($tools.FullName)\apksigner.bat" verify "$dir\app-release-signed.apk"
    if ($LASTEXITCODE -ne 0) { throw 'Signature verification failed' }
    Remove-Item "$dir\app-release-signed.apk.idsig" -ErrorAction SilentlyContinue
}
