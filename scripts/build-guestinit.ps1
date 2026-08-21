# Build guest-init (static musl) for the PRoot session root process.
# Uses project-local zig (tools/zig) + cargo-zigbuild; no global toolchain deps.
# Output: SpatialStudio/app/build/nativeBinaries/arm64-v8a/libspatial_guestinit.so
# Usage: pwsh -File scripts/build-guestinit.ps1 [-Force]
# Exit 0 iff the musl static ELF was (re)built and passes ELF checks.

[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
# The copy/ELF gates below consume native/target. Cursor and some CI runners
# redirect Cargo globally, which otherwise rebuilds into a temp directory and
# silently copies the previous guest-init.
$env:CARGO_TARGET_DIR = Join-Path $root "native\target"

$zig = Join-Path $root "tools\zig\zig.exe"
$cargoHome = Join-Path $root "tools\cargo-home"
if (-not (Test-Path $zig) -or -not (Test-Path (Join-Path $cargoHome "bin\cargo-zigbuild.exe"))) {
    & pwsh -NoProfile -File (Join-Path $root "scripts\fetch-tools.ps1")
    if ($LASTEXITCODE -ne 0) { throw "fetch-tools.ps1 failed" }
}
$env:CARGO_HOME = $cargoHome
$env:PATH = "$(Join-Path $cargoHome 'bin');$(Split-Path $zig -Parent);$env:PATH"
if (-not (Test-Path $zig)) { throw "zig not found at $zig after fetch-tools.ps1" }
$zbVersion = (& cargo-zigbuild --version) -join " "
if ($zbVersion -notmatch "cargo-zigbuild 0\.23\.0") {
    throw "cargo-zigbuild must be 0.23.0, found: $zbVersion"
}

$ndk = $env:ANDROID_NDK_HOME
if (-not $ndk) {
    $lp = Join-Path $root "SpatialStudio\local.properties"
    if (Test-Path $lp) {
        foreach ($line in Get-Content $lp) {
            if ($line -match "^sdk\.dir=(.*)$") {
                $sdk = $Matches[1].Trim() -replace '\\\\', '\' -replace '\\:', ':'
                $ndk = Join-Path $sdk "ndk\29.0.13599879"
                break
            }
        }
    }
}
if (-not $ndk) { throw "NDK not found (set ANDROID_NDK_HOME or configure sdk.dir in SpatialStudio/local.properties)" }
$readelf = Join-Path $ndk "toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
if (-not (Test-Path $readelf)) { throw "llvm-readelf not found under NDK: $ndk" }

$crate = Join-Path $root "native\crates\guest-init"
$outDir = Join-Path $root "SpatialStudio\app\build\nativeBinaries\arm64-v8a"
$outFile = Join-Path $outDir "libspatial_guestinit.so"
$builtBin = Join-Path $root "native\target\aarch64-unknown-linux-musl\release\guest-init"

New-Item -ItemType Directory -Force -Path $outDir | Out-Null

# Rebuild when the crate sources are newer than the cached binary (pure
# existence checks ship stale protocol versions).
$needsBuild = -not (Test-Path $builtBin)
if (-not $needsBuild) {
    $binTime = (Get-Item $builtBin).LastWriteTime
    $newest = Get-ChildItem (Join-Path $crate "src") -Recurse -File |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($newest -and $newest.LastWriteTime -gt $binTime) { $needsBuild = $true }
    if ((Get-Item (Join-Path $crate "Cargo.toml")).LastWriteTime -gt $binTime) { $needsBuild = $true }
}
if ($Force -or $needsBuild) {
    $env:PATH = "$(Split-Path $zig -Parent);$env:PATH"
    cargo zigbuild --target aarch64-unknown-linux-musl --release --manifest-path (Join-Path $crate "Cargo.toml")
    if ($LASTEXITCODE -ne 0) { throw "guest-init musl build failed" }
}

$hdr = (& $readelf -h $builtBin) -join "`n"
if (-not $hdr -or $hdr -notmatch "AArch64" -or $hdr -notmatch "EXEC") {
    throw "guest-init is not a static AArch64 EXEC ELF"
}

Copy-Item $builtBin $outFile -Force
Write-Host "build-guestinit OK: $outFile"
