<#
  UI automation helpers built on `uiautomator dump` (dot-source this file; used by acceptance scripts).
  Usage:  . ./scripts/ui.ps1; Invoke-UiTap 'Permissions'; Get-UiNode 'Disabled'
#>
. "$PSScriptRoot\common.ps1"

function Get-UiHierarchy {
    Assert-DeviceConnected
    # uiautomator answers "null root node" while a screen is changing (an app starting or stopping); look again.
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        for ($i = 0; $i -lt 5; $i++) {
            $out = & $Adb shell uiautomator dump /sdcard/ui.xml 2>&1 | Out-String
            if ($out -notmatch 'null root node') { break }
            Start-Sleep -Seconds 1
        }
    } finally { $ErrorActionPreference = $previous }
    [xml](& $Adb exec-out cat /sdcard/ui.xml)
}

function Get-UiNode {
    param([Parameter(Mandatory)][string]$Text, [switch]$Exact)
    $predicate = if ($Exact) { "@text='$Text' or @content-desc='$Text'" } else { "contains(@text, '$Text') or contains(@content-desc, '$Text')" }
    (Get-UiHierarchy).SelectNodes("//node[$predicate]") | Select-Object -First 1
}

function Test-UiSelected {
    # Compose puts selected/checked on the clickable row that contains the text, so check the ancestor chain too.
    param([Parameter(Mandatory)][string]$Text)
    $hit = (Get-UiHierarchy).SelectNodes("//node[@text='$Text']/ancestor-or-self::node[@selected='true' or @checked='true']")
    $null -ne $hit -and $hit.Count -gt 0
}

function Get-UiCenter {
    param([Parameter(Mandatory)]$Node)
    if ($Node.bounds -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { throw "Bad bounds: $($Node.bounds)" }
    [pscustomobject]@{ X = ([int]$Matches[1] + [int]$Matches[3]) / 2; Y = ([int]$Matches[2] + [int]$Matches[4]) / 2 }
}

function Invoke-UiTap {
    param([Parameter(Mandatory)][string]$Text, [int]$Retries = 3, [switch]$Exact)
    for ($i = 0; $i -lt $Retries; $i++) {
        $node = Get-UiNode $Text -Exact:$Exact
        if ($node) {
            $c = Get-UiCenter $node
            & $Adb shell input tap ([int]$c.X) ([int]$c.Y)
            Start-Sleep -Milliseconds 800
            return
        }
        Start-Sleep -Milliseconds 500
    }
    throw "UI element with text '$Text' not found."
}

function Invoke-UiScrollDown {
    & $Adb shell input swipe 540 1700 540 600 300
    Start-Sleep -Milliseconds 600
}

function Invoke-UiTapScrolling {
    param([Parameter(Mandatory)][string]$Text, [int]$MaxScrolls = 6)
    for ($i = 0; $i -le $MaxScrolls; $i++) {
        if (Get-UiNode $Text) { Invoke-UiTap $Text; return }
        Invoke-UiScrollDown
    }
    throw "UI element '$Text' not found after scrolling."
}
