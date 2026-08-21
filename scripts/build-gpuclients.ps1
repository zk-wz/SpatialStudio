# Cross-build the GPU probe clients (guest-vk-probe, guest-egl-probe) for the
# Arch ARM guest, via WSL2 archlinux (primary) or docker aarch64 (fallback).
# Outputs: tools/gpu-probes/{guest-vk-probe,guest-egl-probe} (gitignored)
#          SpatialStudio/app/build/nativeBinaries/arm64-v8a/... (jniLibs dir)
#          SpatialStudio/app/guest-bin-asset/guest-bin/... (APK asset)
# Exit 0 iff both ELFs were (re)built and pass the ELF gate.
# Usage: pwsh -File scripts/build-gpuclients.ps1 [-Force]

[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

$toolDir = Join-Path $root "tools\gpu-probes"
$outDir = Join-Path $root "SpatialStudio\app\build\nativeBinaries\arm64-v8a"
$assetDir = Join-Path $root "SpatialStudio\app\guest-bin-asset\guest-bin"
$wslScriptRel = "scripts\mesa\build-gpuclients-in-wsl.sh"
$names = @("guest-vk-probe", "guest-egl-probe")

# --- NDK llvm-readelf (same resolution as build-guestclient.ps1) ---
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

$srcs = @(
    (Join-Path $root "native\gpu-probes\vk_probe.c"),
    (Join-Path $root "native\gpu-probes\egl_probe.c"),
    (Join-Path $root "native\gpu-probes\common.h")
)
foreach ($s in $srcs) {
    if (-not (Test-Path $s)) { throw "probe source missing: $s" }
}

# --- build (WSL2 archlinux primary; docker aarch64 fallback) ---
# mtime-based staleness: rebuild when any probe source is newer than either
# output binary (existence checks shipped stale protocol binaries before).
$builtOk = $true
foreach ($n in $names) {
    $bin = Join-Path $toolDir $n
    if (-not (Test-Path $bin)) { $builtOk = $false; continue }
    $binTime = (Get-Item $bin).LastWriteTime
    foreach ($s in $srcs) {
        if ((Get-Item $s).LastWriteTime -gt $binTime) { $builtOk = $false }
    }
}
if ($Force -or -not $builtOk) {
    $env:WSL_UTF8 = "1"
    $wslList = (& wsl.exe -l -v) -join "`n"
    $drive = $root.Substring(0,1).ToLower()
    $wslRepo = ($root -replace '\\','/') -replace '^([A-Za-z]):', "/mnt/$drive"
    if ($wslList -match "archlinux\s+(Stopped|Running)") {
        & wsl.exe -d archlinux -u root -e bash "$wslRepo/$($wslScriptRel -replace '\\','/')"
        if ($LASTEXITCODE -ne 0) { throw "WSL probe build failed (exit $LASTEXITCODE)" }
    } else {
        Write-Warning "WSL archlinux distro missing; falling back to docker aarch64 container (slow)"
        $dockerRepo = $root.Replace('/', '\')
        & docker.exe run --rm -e REPO_DIR=/work -v "$($dockerRepo):/work" archlinux:latest bash /work/scripts/mesa/build-gpuclients-in-wsl.sh
        if ($LASTEXITCODE -ne 0) { throw "docker probe build failed (exit $LASTEXITCODE)" }
    }
}

# --- ELF gate ---
$needWhitelist = @(
    "libc.so.6", "libm.so.6", "libvulkan.so.1", "libEGL.so.1",
    "libGLESv2.so.2", "libwayland-client.so.0", "libwayland-egl.so.1", "libffi.so.8", "ld-linux-aarch64.so.1"
)
New-Item -ItemType Directory -Force -Path $outDir, $assetDir | Out-Null
foreach ($n in $names) {
    $bin = Join-Path $toolDir $n
    if (-not (Test-Path $bin)) { throw "probe binary missing after build: $bin" }
    $hdr = (& $readelf -h $bin) -join "`n"
    if (-not $hdr -or $hdr -notmatch "AArch64") { throw "${n}: not AArch64" }
    if ($hdr -notmatch "DYN \(Shared object file\)") { throw "${n}: not a dynamic shared object" }
    $dyn = (& $readelf -d $bin) -join "`n"
    if ($dyn -notmatch "NEEDED") { throw "${n}: must be dynamically linked (glibc)" }
    foreach ($m in [regex]::Matches($dyn, "\(NEEDED\)\s+Shared library: \[([^\]]+)\]")) {
        $need = $m.Groups[1].Value
        if ($needWhitelist -notcontains $need) { throw "${n}: NEEDED $need not in whitelist" }
    }
    Copy-Item $bin (Join-Path $outDir $n) -Force
    Copy-Item $bin (Join-Path $assetDir $n) -Force
}
Write-Host "build-gpuclients OK: $outDir"
