# Cross-compile libxkbcommon 1.7.0 for aarch64-linux-android (bionic).
# Toolchain: NDK clang + meson + ninja + win_bison (bison is required: parser.y is
# generated at build time; the release tarball does not ship a pre-generated parser).
# Output: tools/xkbcommon-android/{lib/libxkbcommon.so, include/xkbcommon/*.h} (gitignored)
# Usage: pwsh -File scripts/build-xkbcommon.ps1 [-Force]
# Exit 0 iff the library exists and passes ELF checks (AArch64 DYN, SONAME libxkbcommon.so).

[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

# --- frozen inputs (versions/manifest.json is the single source of truth) ---
$XKB_VERSION = "1.7.0"
$XKB_URL = "https://xkbcommon.org/download/libxkbcommon-$XKB_VERSION.tar.xz"
$XKB_MD5 = "b05b1a0d473189efb2dd995dd944f152"
$BISON_ZIP_URL = "https://github.com/lexxmark/winflexbison/releases/download/v2.5.25/win_flex_bison-2.5.25.zip"
$BISON_ZIP_SHA256 = "8d324b62be33604b2c45ad1dd34ab93d722534448f55a16ca7292de32b6ac135"

$downloads = Join-Path $root "downloads\xkbcommon"
$tarball = Join-Path $downloads "libxkbcommon-$XKB_VERSION.tar.xz"
$srcDir = Join-Path $downloads "libxkbcommon-$XKB_VERSION"
$outDir = Join-Path $root "tools\xkbcommon-android"
$outLib = Join-Path $outDir "lib\libxkbcommon.so"
$venvScripts = Join-Path $root "tools\meson-venv\Scripts"
$bisonDir = Join-Path $root "tools\winflexbison"
$crossFile = Join-Path $PSScriptRoot "xkbcommon\cross-android.ini"

# --- toolchain resolution ---
if (-not (Test-Path (Join-Path $venvScripts "meson.exe")) -or -not (Test-Path (Join-Path $venvScripts "ninja.exe")) -or -not (Test-Path (Join-Path $bisonDir "win_bison.exe"))) {
    & pwsh -NoProfile -File (Join-Path $root "scripts\fetch-tools.ps1")
    if ($LASTEXITCODE -ne 0) { throw "fetch-tools.ps1 failed" }
}
$bisonExe = Join-Path $bisonDir "win_bison.exe"
if (-not (Test-Path $bisonExe) -or -not (Test-Path (Join-Path $bisonDir "data\m4sugar\m4sugar.m4"))) {
    throw "win_bison missing after fetch-tools: $bisonExe"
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
$clang = Join-Path $ndk "toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe"
$readelf = Join-Path $ndk "toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
if (-not (Test-Path $clang)) { throw "NDK clang not found: $clang" }
if (-not (Test-Path $readelf)) { throw "llvm-readelf not found under NDK: $ndk" }

# --- source acquisition (idempotent, verified) ---
New-Item -ItemType Directory -Force -Path $downloads | Out-Null
if (-not (Test-Path $tarball)) {
    Invoke-WebRequest -Uri $XKB_URL -OutFile $tarball
}
$actualMd5 = (Get-FileHash -Algorithm MD5 $tarball).Hash.ToLower()
if ($actualMd5 -ne $XKB_MD5) { throw "libxkbcommon tarball MD5 mismatch: expected $XKB_MD5, got $actualMd5" }
if (-not (Test-Path $srcDir)) {
    tar -xf $tarball -C $downloads
    if ($LASTEXITCODE -ne 0) { throw "tar extract failed" }
}

# --- cross file: rewrite each run so toolchain paths never go stale ---
$ndkBin = Split-Path $clang -Parent
$llvmAr = Join-Path $ndkBin "llvm-ar.exe"
$llvmStrip = Join-Path $ndkBin "llvm-strip.exe"
$crossContent = @"
[binaries]
c = '$($clang -replace '\\','/')'
ar = '$($llvmAr -replace '\\','/')'
strip = '$($llvmStrip -replace '\\','/')'
bison = '$($bisonExe -replace '\\','/')'

[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'

[built-in options]
c_args = ['--target=aarch64-linux-android35']
c_link_args = ['--target=aarch64-linux-android35', '-shared']
c_std = 'c11'
buildtype = 'release'
default_library = 'shared'
"@
New-Item -ItemType Directory -Force -Path (Split-Path $crossFile) | Out-Null
Set-Content -Path $crossFile -Value $crossContent -Encoding ascii

# --- build (meson + ninja via the project venv; PATH in Windows form) ---
$env:PATH = "$venvScripts;$bisonDir;$env:PATH"
$buildDir = Join-Path $srcDir "build-android"
if ($Force -or -not (Test-Path $buildDir)) {
    if (Test-Path $buildDir) { Remove-Item -Recurse -Force $buildDir }
    & (Join-Path $venvScripts "meson.exe") setup $buildDir $srcDir --cross-file $crossFile `
        -Denable-x11=false -Denable-wayland=false -Denable-docs=false `
        -Denable-tools=false -Denable-xkbregistry=false -Denable-bash-completion=false `
        "-Dxkb-config-root=/nonexistent"
    if ($LASTEXITCODE -ne 0) { throw "meson setup failed" }
}
& (Join-Path $venvScripts "ninja.exe") -C $buildDir libxkbcommon.so
if ($LASTEXITCODE -ne 0) { throw "ninja libxkbcommon.so failed" }

# --- ELF gate ---
$builtLib = Join-Path $buildDir "libxkbcommon.so"
$hdr = (& $readelf -h $builtLib) -join "`n"
if (-not $hdr -or $hdr -notmatch "AArch64") { throw "libxkbcommon.so is not AArch64" }
$dyn = (& $readelf -d $builtLib) -join "`n"
if ($dyn -notmatch "SONAME.*libxkbcommon\.so\]") { throw "libxkbcommon.so SONAME missing" }

# --- install into tools/xkbcommon-android ---
New-Item -ItemType Directory -Force -Path (Join-Path $outDir "lib") | Out-Null
Copy-Item $builtLib (Join-Path $outDir "lib\libxkbcommon.so") -Force
Copy-Item (Join-Path $srcDir "include") $outDir -Recurse -Force
Write-Host "build-xkbcommon OK: $outLib"
