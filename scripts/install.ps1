# Install a built APK and launch the main activity.
# Usage: powershell -File scripts/install.ps1 [-Configuration Debug|Release] [-Serial <adb-serial>] [-AllowDataReset]
# Release requires keystore.properties (never falls back to debug signing for install).

[CmdletBinding()]
param(
    [ValidateSet("Debug", "Release")]
    [string]$Configuration = "Release",
    [string]$Serial = "",
    [switch]$AllowDataReset
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) {
    $lp = Join-Path $root "SpatialStudio\local.properties"
    if (Test-Path $lp) {
        foreach ($line in Get-Content $lp) {
            if ($line -match "^sdk\.dir=(.*)$") {
                $adb = Join-Path ($Matches[1].Trim() -replace '\\\\', '\' -replace '\\:', ':') "platform-tools\adb.exe"
                break
            }
        }
    }
}
if (-not $adb -or -not (Test-Path $adb)) { throw "adb not found (set PATH or configure sdk.dir in SpatialStudio/local.properties)" }

$serial = if ($Serial) { $Serial } else {
    $lines = & $adb devices | Select-String "\sdevice$"
    if (-not $lines) { throw "no connected device (adb devices)" }
    if ($lines.Count -gt 1) { throw "multiple devices; pass -Serial: $($lines -join '; ')" }
    ($lines[0].ToString() -split "\s")[0]
}

if ($Configuration -eq "Release") {
    $props = Join-Path $root "SpatialStudio\keystore\keystore.properties"
    if (-not (Test-Path $props)) {
        throw "keystore.properties missing (release install refuses debug-signed fallback). Create the keystore, then run the WSL/Linux release build documented in scripts/AGENTS.md."
    }
}

$apk = Join-Path $root "SpatialStudio\app\build\outputs\apk\$($Configuration.ToLower())\app-$($Configuration.ToLower()).apk"
if (-not (Test-Path $apk)) { throw "APK not found: $apk (run the WSL/Linux build documented in scripts/AGENTS.md)" }

$previousPreference = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$installOutput = (& $adb -s $serial install -r $apk 2>&1 | Out-String)
$installExit = $LASTEXITCODE
$ErrorActionPreference = $previousPreference
Write-Host $installOutput.Trim()
if ($installExit -ne 0) {
    $signatureConflict =
        $installOutput -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE|INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES"
    if (-not $signatureConflict) {
        throw "adb install -r failed without a signature conflict; existing app data was preserved: $installOutput"
    }
    if (-not $AllowDataReset) {
        throw "Signature conflict; existing app data/rootfs was preserved. Re-run with -AllowDataReset only if deleting it is acceptable."
    }
    # Debug/release signatures differ. A clean install can help, but only
    # explicit caller consent may delete rootfs/home/app data.
    Write-Warning "Signature conflict: uninstalling com.zkwz.spatialstudio will delete app data/rootfs."
    & $adb -s $serial uninstall com.zkwz.spatialstudio 2>&1 | Out-Null
    & $adb -s $serial install $apk
    if ($LASTEXITCODE -ne 0) { throw "adb install failed with exit code $LASTEXITCODE" }
}
& $adb -s $serial shell am start -n com.zkwz.spatialstudio/.platform.LaunchActivity
if ($LASTEXITCODE -ne 0) { throw "am start failed with exit code $LASTEXITCODE" }

Write-Host "INSTALL OK: $apk -> $serial (started com.zkwz.spatialstudio/.platform.LaunchActivity)"
