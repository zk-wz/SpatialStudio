# Build the offline guest-base overlay (foot, CJK font, git, base-devel,
# pulseaudio, yay) and stage it as an APK asset. Never runs on the headset.
# Usage: pwsh -File scripts/fetch-guest-base.ps1 [-Force]
#
# Legacy Windows compatibility entry. The default WSL/Linux entry is
# scripts/fetch-guest-base-linux.sh.
# The overlay is a pacman -S delta on top of the official rootfs local db,
# packed as SpatialStudio/app/guest-base-asset/guest-base.tar.zst (gitignored).

[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$artifact = Join-Path $root "downloads\guest-base\guest-base.tar.zst"
$manifest = Join-Path $root "downloads\guest-base\guest-base-manifest.json"
$assetDir = Join-Path $root "SpatialStudio\app\guest-base-asset"
$assetFile = Join-Path $assetDir "guest-base.tar.zst"
$wslScriptRel = "scripts/guest-base/build-in-wsl.sh"

if (-not $Force -and (Test-Path $artifact) -and (Test-Path $assetFile)) {
    Write-Host "guest-base.tar.zst up to date; skipping build (use -Force to rebuild)"
    exit 0
}

$env:WSL_UTF8 = "1"
$wslList = (& wsl.exe -l -v) -join "`n"
$drive = $root.Substring(0, 1).ToLower()
$wslRepo = ($root -replace '\\', '/') -replace '^([A-Za-z]):', "/mnt/$drive"
$wslScript = "$wslRepo/$wslScriptRel"

# CRLF from Windows editors would break bash; strip in the distro.
if ($wslList -match "archlinux\s+(Stopped|Running)") {
    & wsl.exe -d archlinux -u root -e sed -i "s/\r$//" $wslScript
    & wsl.exe -d archlinux -u root -e bash $wslScript
    if ($LASTEXITCODE -ne 0) { throw "WSL guest-base build failed (exit $LASTEXITCODE)" }
} else {
    Write-Warning "WSL archlinux distro missing; falling back to docker archlinux (slow)"
    $dockerRepo = $root.Replace('/', '\')
    & docker.exe run --rm -e REPO_DIR=/work -v "${dockerRepo}:/work" archlinux:latest bash -lc "sed -i 's/\r`$//' /work/scripts/guest-base/build-in-wsl.sh && bash /work/scripts/guest-base/build-in-wsl.sh"
    if ($LASTEXITCODE -ne 0) { throw "docker guest-base build failed (exit $LASTEXITCODE)" }
}

if (-not (Test-Path $artifact)) { throw "build did not produce $artifact" }

New-Item -ItemType Directory -Force -Path $assetDir | Out-Null
Copy-Item -Force $artifact $assetFile
if (Test-Path $manifest) {
    Copy-Item -Force $manifest (Join-Path $assetDir "guest-base-manifest.json")
}
$sha = (Get-FileHash -Algorithm SHA256 $assetFile).Hash.ToLower()
$size = (Get-Item $assetFile).Length
Write-Host "guest-base staged: $assetFile sha256=$sha bytes=$size"
