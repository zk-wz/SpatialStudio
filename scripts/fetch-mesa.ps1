# Download the frozen Mesa source tarball into downloads/mesa/.
# Does not build. Usage: pwsh -File scripts/fetch-mesa.ps1 [-Force]
[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$MESA_VERSION = "26.1.6"
$MESA_URL = "https://archive.mesa3d.org/mesa-$MESA_VERSION.tar.xz"
$MESA_SHA256 = "5296b88a0f1e012e2cb9ada150a2bbadf728ca81e5a4fb2ab43c83a4d2158606"

$dir = Join-Path $root "downloads\mesa"
$tarball = Join-Path $dir "mesa-$MESA_VERSION.tar.xz"
New-Item -ItemType Directory -Force -Path $dir | Out-Null

if (-not $Force -and (Test-Path $tarball)) {
    $actual = (Get-FileHash -Algorithm SHA256 $tarball).Hash.ToLower()
    if ($actual -eq $MESA_SHA256) {
        Write-Host "mesa tarball already present: $tarball"
        exit 0
    }
    Write-Warning "existing tarball hash mismatch; re-downloading"
}

Write-Host "downloading $MESA_URL ..."
curl.exe --retry 5 --retry-delay 5 -C - -L -o $tarball $MESA_URL
if ($LASTEXITCODE -ne 0) { throw "mesa download failed" }
$actual = (Get-FileHash -Algorithm SHA256 $tarball).Hash.ToLower()
if ($actual -ne $MESA_SHA256) { throw "mesa tarball SHA256 mismatch: expected $MESA_SHA256, got $actual" }
Write-Host "mesa $MESA_VERSION -> $tarball"
