# Cross-build guest PackageService (libalpm) and stage it as a guest-bin asset.
# Usage: pwsh -File scripts/build-package-service.ps1 [-Force]
[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root "tools\package-service\package-service"
$assetDir = Join-Path $root "SpatialStudio\app\guest-bin-asset\guest-bin"
$asset = Join-Path $assetDir "package-service"
$wslScript = "scripts/guest-base/build-package-service-in-wsl.sh"

if (-not $Force -and (Test-Path $asset)) {
    Write-Host "package-service up to date; skipping (use -Force to rebuild)"
    exit 0
}

$env:WSL_UTF8 = "1"
$wslList = (& wsl.exe -l -v) -join "`n"
$drive = $root.Substring(0, 1).ToLower()
$wslRepo = ($root -replace '\\', '/') -replace '^([A-Za-z]):', "/mnt/$drive"
$script = "$wslRepo/$wslScript"

if ($wslList -match "archlinux\s+(Stopped|Running)") {
    & wsl.exe -d archlinux -u root -e sed -i "s/\r$//" $script
    & wsl.exe -d archlinux -u root -e bash $script
    if ($LASTEXITCODE -ne 0) { throw "WSL package-service build failed (exit $LASTEXITCODE)" }
} else {
    throw "WSL archlinux distro missing (required to cross-build package-service)"
}

if (-not (Test-Path $out)) { throw "build did not produce $out" }
New-Item -ItemType Directory -Force -Path $assetDir | Out-Null
Copy-Item -Force $out $asset
Write-Host "package-service staged: $asset"
