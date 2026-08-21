# Fetch + assemble + package the xkeyboard-config data tree as the APK xkb asset.
# Download policy: fetch ONLY when the local copy is missing; always verify MD5
# against the frozen value in versions/manifest.json.
#
# Usage: pwsh -File scripts/fetch-xkbdata.ps1 [-Force] [-Redownload]
# Exit 0 iff SpatialStudio/app/xkb-asset/xkb.tar.zst exists and the manifest
# xkeyboard-config entry matches the fetched source.

[CmdletBinding()]
param(
    [switch]$Force,
    [switch]$Redownload
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$env:CARGO_TARGET_DIR = Join-Path $root "native\target"

$XKB_DATA_VERSION = "2.44"
$officialUrl = "https://xorg.freedesktop.org/releases/individual/data/xkeyboard-config/xkeyboard-config-$XKB_DATA_VERSION.tar.xz"
$expectedMd5 = "623a88fe63c6aefe3621bdfd5ba72764"

$cacheDir = Join-Path $root "downloads\xkeyboard-config"
$tarball = Join-Path $cacheDir "xkeyboard-config-$XKB_DATA_VERSION.tar.xz"
$srcDir = Join-Path $cacheDir "xkeyboard-config-$XKB_DATA_VERSION"
$assetDir = Join-Path $root "SpatialStudio\app\xkb-asset"
$zstPath = Join-Path $assetDir "xkb.tar.zst"

New-Item -ItemType Directory -Force -Path $cacheDir, $assetDir | Out-Null

# 1. fetch ONLY when absent (or explicitly requested); always verify MD5
if ($Redownload -or -not (Test-Path $tarball)) {
    Write-Host "downloading $officialUrl ..."
    curl.exe --retry 5 --retry-delay 5 -C - -L -o $tarball $officialUrl
    if ($LASTEXITCODE -ne 0) { throw "download failed" }
} else {
    Write-Host "using local tarball: $tarball"
}
$actualMd5 = (Get-FileHash -Algorithm MD5 $tarball).Hash.ToLower()
if ($actualMd5 -ne $expectedMd5) { throw "xkeyboard-config tarball MD5 mismatch: expected $expectedMd5, got $actualMd5" }

# 2. assemble the rulesets + stage an install tree. The release tarball ships
#    rules/*.part only; meson concatenates them into the final evdev/base
#    rulesets (python custom targets), then `meson install` lays out the six
#    data dirs under share/X11/xkb.
$venvScripts = Join-Path $root "tools\meson-venv\Scripts"
if (-not (Test-Path (Join-Path $venvScripts "meson.exe"))) {
    & pwsh -NoProfile -File (Join-Path $root "scripts\fetch-tools.ps1")
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path (Join-Path $venvScripts "meson.exe"))) { throw "meson missing after fetch-tools" }
}
$stagedXkb = Join-Path $cacheDir "staged\share\X11\xkb"
if ($Force -or -not (Test-Path (Join-Path $stagedXkb "rules\evdev"))) {
    if (-not (Test-Path (Join-Path $srcDir "meson.build"))) {
        tar -xf $tarball -C $cacheDir
        if ($LASTEXITCODE -ne 0) { throw "tar extract failed" }
    }
    $env:PATH = "$venvScripts;$env:PATH"
    $buildDir = Join-Path $srcDir "build-native"
    if (Test-Path $buildDir) { Remove-Item -Recurse -Force $buildDir }
    & (Join-Path $venvScripts "meson.exe") setup $buildDir $srcDir
    if ($LASTEXITCODE -ne 0) { throw "meson setup failed" }
    & (Join-Path $venvScripts "ninja.exe") -C $buildDir
    if ($LASTEXITCODE -ne 0) { throw "ninja failed" }
    & (Join-Path $venvScripts "meson.exe") install -C $buildDir --destdir (Join-Path $cacheDir "staged")
    if ($LASTEXITCODE -ne 0) { throw "meson install failed" }
}
if (-not (Test-Path (Join-Path $stagedXkb "rules\evdev"))) { throw "staged tree missing rules/evdev" }
if (-not (Test-Path (Join-Path $stagedXkb "symbols\us"))) { throw "staged tree missing symbols/us" }

# 3. package the six data dirs as a deterministic zstd tar. rootfs-transcode
#    --pack-xkb walks the tree; entry paths are relative to the data root so
#    on-device extraction lands directly under $XKB_CONFIG_ROOT/.
if ($Force -or -not (Test-Path $zstPath)) {
    Write-Host "packaging xkb data to zstd ..."
    & cargo run --release --quiet --manifest-path (Join-Path $root "native\crates\rootfs-transcode\Cargo.toml") `
        -- --pack-xkb $stagedXkb $zstPath
    if ($LASTEXITCODE -ne 0) { throw "xkb zstd packaging failed" }
}
$zstHash = (Get-FileHash $zstPath -Algorithm SHA256).Hash.ToLower()

# 4. update versions/manifest.json xkeyboard-config block
$versionsPath = Join-Path $root "versions\manifest.json"
$versions = Get-Content $versionsPath -Raw | ConvertFrom-Json
$versions.upstream | Add-Member -NotePropertyName xkeyboardConfig -NotePropertyValue ([ordered]@{
    status = "staged-host"
    version = $XKB_DATA_VERSION
    url = $officialUrl
    md5 = $expectedMd5
    asset = "xkb.tar.zst"
    assetSha256 = $zstHash
    fetchedAt = (Get-Date -Format "yyyy-MM-dd")
}) -Force
$versions | ConvertTo-Json -Depth 10 | Set-Content -Path $versionsPath -Encoding utf8
Write-Host "fetch-xkbdata OK: $zstPath (sha256=$zstHash)"
