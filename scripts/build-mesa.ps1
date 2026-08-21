# Cross-build Mesa 26.1.6 (Turnip freedreno KGSL + Zink + glvnd EGL) for the
# Arch ARM guest, in WSL2 archlinux (x86_64 host, aarch64-linux-gnu-gcc +
# Arch Linux ARM package sysroot). Docker aarch64 container = fallback.
# Output: SpatialStudio/app/mesa-asset/gpu-mesa.tar.zst (gitignored asset)
# Exit 0 iff the artifact passes the ELF gate (AArch64 DYN, NEEDED whitelist,
# no absolute RPATH) and is staged into the asset dir.
# Usage: pwsh -File scripts/build-mesa.ps1 [-Force]

[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

# --- frozen inputs (versions/manifest.json is the single source of truth) ---
$MESA_VERSION = "26.1.6"
$MESA_SHA256 = "5296b88a0f1e012e2cb9ada150a2bbadf728ca81e5a4fb2ab43c83a4d2158606"

$tarball = Join-Path $root "downloads\mesa\mesa-$MESA_VERSION.tar.xz"
$artifact = Join-Path $root "downloads\mesa-artifacts\gpu-mesa.tar.zst"
$assetDir = Join-Path $root "SpatialStudio\app\mesa-asset"
$assetFile = Join-Path $assetDir "gpu-mesa.tar.zst"
$wslScriptRel = "scripts\mesa\build-in-wsl.sh"

# --- input verification ---
if (-not (Test-Path $tarball)) {
    & pwsh -NoProfile -File (Join-Path $root "scripts\fetch-mesa.ps1")
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $tarball)) { throw "Mesa source tarball missing after fetch-mesa: $tarball" }
}
$actual = (Get-FileHash -Algorithm SHA256 $tarball).Hash.ToLower()
if ($actual -ne $MESA_SHA256) { throw "mesa tarball SHA256 mismatch: expected $MESA_SHA256, got $actual" }

# tools/meson-venv: not used by this step, but its absence means the host tool
# bootstrap was never done - fail with the unified message.
$venvScripts = Join-Path $root "tools\meson-venv\Scripts"
if (-not (Test-Path (Join-Path $venvScripts "meson.exe"))) {
    & pwsh -NoProfile -File (Join-Path $root "scripts\fetch-tools.ps1")
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path (Join-Path $venvScripts "meson.exe"))) {
        throw "tools/meson-venv missing after fetch-tools.ps1"
    }
}

# --- NDK llvm-readelf (ELF gate), derived from sdk.dir like build-xkbcommon.ps1 ---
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

# --- build (WSL2 archlinux primary; docker aarch64 fallback) ---
if (-not $Force -and (Test-Path $artifact)) {
    Write-Host "gpu-mesa.tar.zst up to date; skipping build (use -Force to rebuild)"
} else {
    # WSL_UTF8 makes wsl.exe emit UTF-8 (PS7 decodes it correctly).
    $env:WSL_UTF8 = "1"
    $wslList = (& wsl.exe -l -v) -join "`n"
    $drive = $root.Substring(0,1).ToLower()
    $wslRepo = ($root -replace '\\','/') -replace '^([A-Za-z]):', "/mnt/$drive"
    if ($wslList -match "archlinux\s+(Stopped|Running)") {
        & wsl.exe -d archlinux -u root -e bash "$wslRepo/$($wslScriptRel -replace '\\','/')"
        if ($LASTEXITCODE -ne 0) { throw "WSL mesa build failed (exit $LASTEXITCODE)" }
    } else {
        Write-Warning "WSL archlinux distro missing; falling back to docker aarch64 container (slow)"
        $dockerRepo = $root.Replace('/', '\')
        & docker.exe run --rm -e REPO_DIR=/work -v "$($dockerRepo):/work" archlinux:latest bash /work/scripts/mesa/build-in-wsl.sh
        if ($LASTEXITCODE -ne 0) { throw "docker mesa build failed (exit $LASTEXITCODE)" }
    }
    if (-not (Test-Path $artifact)) { throw "build did not produce $artifact" }
}

# --- ELF gate on the packaged artifact ---
$checkDir = Join-Path $root "downloads\mesa-artifacts\elf-check"
if (Test-Path $checkDir) { Remove-Item -Recurse -Force $checkDir }
New-Item -ItemType Directory -Force -Path $checkDir | Out-Null
tar -xf $artifact -C $checkDir
if ($LASTEXITCODE -ne 0) { throw "failed to extract $artifact for ELF gate" }

$whitelist = @(
    "libc.so.6", "libm.so.6", "libdl.so.2", "libpthread.so.0", "librt.so.1",
    "ld-linux-aarch64.so.1", "libstdc++.so.6", "libgcc_s.so.1",
    "libz.so.1", "libzstd.so.1", "libexpat.so.1", "libxml2.so.2",
    "libdrm.so.2", "libdrm_freedreno.so.2", "libudev.so.1",
    "libwayland-client.so.0", "libwayland-egl.so.1", "libffi.so.8"
)
$libs = @(Get-ChildItem (Join-Path $checkDir "lib") -Filter "*.so*" -File)
if ($libs.Count -eq 0) { throw "no shared libraries found in artifact" }
foreach ($lib in $libs) {
    $hdr = (& $readelf -h $lib.FullName) -join "`n"
    if (-not $hdr -or $hdr -notmatch "AArch64") { throw "$($lib.Name): not AArch64" }
    if ($hdr -notmatch "DYN \(Shared object file\)") { throw "$($lib.Name): not a shared object (DYN)" }
    $dyn = (& $readelf -d $lib.FullName) -join "`n"
    foreach ($m in [regex]::Matches($dyn, "\(NEEDED\)\s+Shared library: \[([^\]]+)\]")) {
        $n = $m.Groups[1].Value
        # libgallium-N.N.N.so is the versioned in-prefix gallium lib
        # ($ORIGIN-resolved, shipped in the same artifact)
        if ($whitelist -notcontains $n -and $n -notmatch "^libgallium-[0-9.]+\.so$") {
            throw "$($lib.Name): NEEDED $n not in whitelist"
        }
    }
    foreach ($m in [regex]::Matches($dyn, "\((?:RPATH|RUNPATH)\)\s+Library (?:rpath|runpath): \[([^\]]*)\]")) {
        $v = $m.Groups[1].Value
        if ($v -ne "" -and $v -notmatch "^\`$ORIGIN(/[^:]*)?$") {
            throw "$($lib.Name): unexpected rpath [$v]"
        }
    }
    if ($dyn -match "com\.termux|/data/|/system/") { throw "$($lib.Name): forbidden Android/termux path" }
}
Write-Host "ELF gate OK: $($libs.Count) shared libraries checked"
Remove-Item -Recurse -Force $checkDir

# --- stage asset ---
New-Item -ItemType Directory -Force -Path $assetDir | Out-Null
Copy-Item $artifact $assetFile -Force
$artHash = (Get-FileHash -Algorithm SHA256 $artifact).Hash.ToLower()
Write-Host "build-mesa OK: $assetFile"
Write-Host "artifact sha256: $artHash"
