# Build guest test clients (static musl) for the PRoot guest test-client asset:
# guest-shm-client (Phase 3/4) + guest-window-probe (Phase 5).
# Uses project-local zig (tools/zig) + cargo-zigbuild; no global toolchain deps.
# Outputs: SpatialStudio/app/build/nativeBinaries/arm64-v8a/<name>
#          SpatialStudio/app/guest-bin-asset/guest-bin/<name> (APK asset)
# Usage: pwsh -File scripts/build-guestclient.ps1 [-Force]
# Exit 0 iff both musl static ELFs pass ELF checks.
[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
# Cursor/sandbox shells may redirect CARGO_TARGET_DIR outside the repo;
# the copy step below reads native/target/... so force it back.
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

$outDir = Join-Path $root "SpatialStudio\app\build\nativeBinaries\arm64-v8a"
$assetDir = Join-Path $root "SpatialStudio\app\guest-bin-asset\guest-bin"
New-Item -ItemType Directory -Force -Path $outDir, $assetDir | Out-Null

foreach ($name in @("guest-shm-client", "guest-window-probe")) {
    $crate = Join-Path $root "native\crates\$name"
    $outFile = Join-Path $outDir $name
    $assetFile = Join-Path $assetDir $name
    $builtBin = Join-Path $root "native\target\aarch64-unknown-linux-musl\release\$name"

    # Rebuild when the crate sources are newer than the cached binary.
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
        if ($LASTEXITCODE -ne 0) { throw "$name musl build failed" }
    }

    $hdr = (& $readelf -h $builtBin) -join "`n"
    if (-not $hdr -or $hdr -notmatch "AArch64" -or $hdr -notmatch "EXEC") {
        throw "$name is not a static AArch64 EXEC ELF"
    }
    $dyn = (& $readelf -d $builtBin) -join "`n"
    if ($dyn -match "NEEDED") { throw "$name must have no NEEDED entries (static)" }

    Copy-Item $builtBin $outFile -Force
    Copy-Item $builtBin $assetFile -Force
    Write-Host "build-guestclient OK: $outFile"
}
