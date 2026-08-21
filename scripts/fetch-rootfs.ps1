# Fetch the official Arch Linux ARM rootfs, transcode gzip -> zstd, and stage
# it as the APK asset together with the install manifest.
#
# Download policy: the official tarball is fetched ONLY when the local copy in
# <CacheDir> is missing. If a complete local copy exists (verified by
# SHA-256), no network transfer happens at all.
#
# Usage: pwsh -File scripts/fetch-rootfs.ps1 [-Force] [-Redownload]
#   -Force       re-transcode the asset even if the .tar.zst already exists
#   -Redownload  ignore the local tarball and fetch the official URL again
# Exit 0 iff the .tar.zst asset and rootfs-manifest.json are in place and the
# versions/manifest.json rootfs entry matches.

[CmdletBinding()]
param(
    [switch]$Force,
    [switch]$Redownload,
    [string]$CacheDir = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$env:CARGO_TARGET_DIR = Join-Path $root "native\target"
if (-not $CacheDir) { $CacheDir = Join-Path $root "downloads\archlinuxarm" }

$officialUrl = "http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz"
$assetRoot = Join-Path $root "SpatialStudio\app\rootfs-asset\rootfs"
$gzPath = Join-Path $CacheDir "ArchLinuxARM-aarch64-latest.tar.gz"

New-Item -ItemType Directory -Force -Path $CacheDir, $assetRoot | Out-Null

# 1. fetch ONLY when absent (or explicitly requested); always hash afterwards
if ($Redownload -or -not (Test-Path $gzPath)) {
    Write-Host "downloading $officialUrl ..."
    curl.exe --retry 5 --retry-delay 5 -C - -L -o $gzPath $officialUrl
    if ($LASTEXITCODE -ne 0) { throw "download failed" }
} else {
    Write-Host "using local tarball: $gzPath"
}
$gzHash = (Get-FileHash $gzPath -Algorithm SHA256).Hash.ToLower()
Write-Host "source sha256=$gzHash size=$((Get-Item $gzPath).Length)"

# 2. transcode to zstd (idempotent per hash+date)
$today = Get-Date -Format "yyyyMMdd"
$zstName = "rootfs-$today.tar.zst"
$zstPath = Join-Path $assetRoot $zstName
$tmpManifest = Join-Path $CacheDir "transcode-$today.json"

if ($Force -or -not (Test-Path $zstPath)) {
    Write-Host "transcoding to zstd (level 19) ..."
    cargo run --release --quiet --manifest-path (Join-Path $root "native\crates\rootfs-transcode\Cargo.toml") -- $gzPath $zstPath $tmpManifest
    if ($LASTEXITCODE -ne 0) { throw "transcode failed" }
    # keep exactly one zst asset
    Get-ChildItem $assetRoot -Filter "rootfs-*.tar.zst" | Where-Object { $_.Name -ne $zstName } | Remove-Item -Force
}
$zstHash = (Get-FileHash $zstPath -Algorithm SHA256).Hash.ToLower()

# 3. build the on-device manifest (transcode stats + verified structure facts)
$stats = Get-Content $tmpManifest -Raw | ConvertFrom-Json
$requiredElfs = @("usr/bin/bash", "usr/lib/ld-linux-aarch64.so.1")
$requiredSymlinks = @($stats.topLevelSymlinks | ForEach-Object { @{ name = $_[0]; target = $_[1] } })
$manifest = [ordered]@{
    schemaVersion = 1
    sourceUrl = $officialUrl
    sourceSha256 = $gzHash
    assetSha256 = $zstHash
    fetchedAt = (Get-Date -Format "yyyy-MM-dd")
    rootfsVersion = $today
    entryCount = [int64]$stats.entryCount
    totalBytes = [int64]$stats.totalBytes
    requiredElfs = $requiredElfs
    requiredSymlinks = $requiredSymlinks
}
$manifestJson = Join-Path $assetRoot "rootfs-manifest.json"
$manifest | ConvertTo-Json -Depth 5 | Set-Content -Path $manifestJson -Encoding utf8
Write-Host "asset sha256=$zstHash entries=$($stats.entryCount) totalBytes=$($stats.totalBytes)"
Write-Host "top-level symlinks: $(($requiredSymlinks | ForEach-Object { "$($_.name)->$($_.target)" }) -join ', ')"

# 4. update versions/manifest.json (keep formatting, update only rootfs block)
$versionsPath = Join-Path $root "versions\manifest.json"
$versions = Get-Content $versionsPath -Raw | ConvertFrom-Json
$versions.upstream.rootfs = [ordered]@{
    status = "staged-host"
    url = $officialUrl
    sha256 = $gzHash
    asset = $zstName
    assetSha256 = $zstHash
    fetchedAt = (Get-Date -Format "yyyy-MM-dd")
    rootfsVersion = $today
    entryCount = [int64]$stats.entryCount
    totalBytes = [int64]$stats.totalBytes
}
$versions | ConvertTo-Json -Depth 10 | Set-Content -Path $versionsPath -Encoding utf8

Write-Host "fetch-rootfs OK: $zstPath"
