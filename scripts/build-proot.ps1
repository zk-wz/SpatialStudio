# Build standalone PRoot (termux/proot fork) + guest loader for arm64 Android.
# Outputs: SpatialStudio/app/build/nativeBinaries/arm64-v8a/libspatial_proot.so
#          SpatialStudio/app/build/nativeBinaries/arm64-v8a/libspatial_proot_loader.so
# Usage: pwsh -File scripts/build-proot.ps1 [-Optimization O2|O3|O3LTO] [-Force]
# Exit 0 iff both binaries were (re)built and pass ELF checks.

[CmdletBinding()]
param(
    [ValidateSet("O2", "O3", "O3LTO")]
    [string]$Optimization = "O3LTO",
    [switch]$Force
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

# --- toolchain discovery (no hardcoded personal paths; standard fallbacks) ---
$ndk = $env:ANDROID_NDK_HOME
if (-not $ndk) {
    $props = Join-Path $root "SpatialStudio\local.properties"
    if (Test-Path $props) {
        $sdk = (Get-Content $props | Where-Object { $_ -match "sdk.dir" } | ForEach-Object { ($_ -split "=", 2)[1].Trim() })
        if ($sdk) { $ndk = Join-Path ($sdk.Replace("\\", "\").Replace("\:", ":")) "ndk\29.0.13599879" }
    }
}

if (-not (Test-Path $ndk)) { throw "NDK not found at $ndk (set ANDROID_NDK_HOME or fix local.properties)" }

$llvm = Join-Path $ndk "toolchains\llvm\prebuilt\windows-x86_64\bin"
$make = Join-Path $ndk "prebuilt\windows-x86_64\bin\make.exe"
$ccReal = Join-Path $llvm "clang.exe"
$ccArgs = "--target=aarch64-linux-android35"
$ar = Join-Path $llvm "llvm-ar.exe"
$objcopy = Join-Path $llvm "llvm-objcopy.exe"
$objdump = Join-Path $llvm "llvm-objdump.exe"
$strip = Join-Path $llvm "llvm-strip.exe"
$readelf = Join-Path $llvm "llvm-readelf.exe"
$gitCmd = (Get-Command git -ErrorAction Stop).Source
$gitBase = Split-Path (Split-Path $gitCmd -Parent) -Parent  # <git>/cmd/git.exe -> <git>
$gitUsrBin = Join-Path $gitBase "usr\bin"
if (-not (Test-Path (Join-Path $gitUsrBin "sh.exe"))) { throw "git usr/bin not found at $gitUsrBin (POSIX tools needed by GNU make)" }
foreach ($tool in @("sh", "sed", "awk", "grep", "cut", "tr", "cat", "printf", "env", "cp", "mkdir", "rm", "true")) {
    if (-not (Test-Path (Join-Path $gitUsrBin "$tool.exe"))) { throw "missing POSIX tool $tool in $gitUsrBin" }
}

$upstream = Join-Path $root "upstream"
$prootSrc = Join-Path $upstream "proot"
$shmemSrc = Join-Path $upstream "libandroid-shmem"
$tallocSrc = Join-Path $upstream "talloc-2.4.3"
$buildDir = Join-Path $upstream "build"
$libDir = Join-Path $buildDir "lib"
$outDir = Join-Path $buildDir "proot-$Optimization"
$shimDir = Join-Path $buildDir "shims"
$jniOut = Join-Path $root "SpatialStudio\app\build\nativeBinaries\arm64-v8a"

New-Item -ItemType Directory -Force -Path $libDir, $outDir, $shimDir, $jniOut | Out-Null

# egrep shim: GNU makefile calls `egrep`; git usr/bin has grep but no egrep.
if (-not (Test-Path (Join-Path $shimDir "egrep"))) {
    Set-Content -Path (Join-Path $shimDir "egrep") -Value '#!/bin/sh
exec grep -E "$@"' -Encoding ascii
}

$env:PATH = "$shimDir;$gitUsrBin;$llvm;$env:PATH"

# --- clones / sources ---
if (-not (Test-Path (Join-Path $prootSrc "src\GNUmakefile")) -or -not (Test-Path (Join-Path $shmemSrc "shmem.c"))) {
    & pwsh -NoProfile -File (Join-Path $root "scripts\sync-submodules.ps1")
    if ($LASTEXITCODE -ne 0) { throw "sync-submodules failed" }
}
if (-not (Test-Path (Join-Path $prootSrc "src\GNUmakefile"))) { throw "proot submodule missing at $prootSrc" }
if (-not (Test-Path (Join-Path $shmemSrc "shmem.c"))) { throw "libandroid-shmem submodule missing at $shmemSrc" }
if (-not (Test-Path (Join-Path $tallocSrc "buildtools\bin\waf"))) {
    $tallocTgz = Join-Path $buildDir "talloc-2.4.3.tar.gz"
    Invoke-WebRequest -Uri "https://www.samba.org/ftp/talloc/talloc-2.4.3.tar.gz" -OutFile $tallocTgz
    tar -xzf $tallocTgz -C $upstream
    if ($LASTEXITCODE -ne 0) { throw "failed to extract talloc tarball" }
}

# Samba's cross-answer Popen shim assumes a POSIX host with /bin/sh. On
# Windows, resolve Git-for-Windows sh through PATH instead. Keep the equivalent
# source patch in upstream/patches/talloc for supply-chain traceability.
$tallocCross = Join-Path $tallocSrc "buildtools\wafsamba\samba_cross.py"
$tallocCrossText = Get-Content $tallocCross -Raw
$posixShell = "args = ['/bin/sh', '-c',"
$pathShell = "args = ['sh', '-c',"
if ($tallocCrossText.Contains($posixShell)) {
    $tallocCrossText = $tallocCrossText.Replace($posixShell, $pathShell)
    [System.IO.File]::WriteAllText($tallocCross, $tallocCrossText.Replace("`r`n", "`n"))
}
elseif (-not $tallocCrossText.Contains($pathShell)) {
    throw "unexpected talloc samba_cross.py shell shim; review 0001-windows-cross-answer-shell.patch"
}

# --- project patches (idempotent) ---
function Apply-Patch([string]$repo, [string]$patch, [string]$probePath, [string]$probePattern) {
    & git -C $repo apply --check --reverse $patch 2>$null
    if ($LASTEXITCODE -eq 0) { return }
    # autocrlf can break patch context on Windows; fall back to content probe
    $probe = Join-Path $repo $probePath
    if ((Test-Path $probe) -and ((Get-Content $probe -Raw) -match $probePattern)) {
        return
    }
    & git -C $repo apply $patch
    if ($LASTEXITCODE -ne 0) { throw "failed to apply $patch" }
}

Apply-Patch $prootSrc (Join-Path $upstream "patches\proot\0001-bionic-process-vm.patch") `
    "src\compat\process_vm.h" "compat_process_vm_readv"
Apply-Patch $prootSrc (Join-Path $upstream "patches\proot\0002-makefile-respect-cflags.patch") `
    "src\GNUmakefile" "(?m)^CFLAGS \+= -Wall -Wextra\s*$"
Apply-Patch $prootSrc (Join-Path $upstream "patches\proot\0003-android-ashmem-string-header.patch") `
    "src\extension\ashmem_memfd\ashmem_memfd.c" "#include <string\.h>"
Apply-Patch $prootSrc (Join-Path $upstream "patches\proot\0004-libandroid-shmem-declarations.patch") `
    "src\extension\sysvipc\sysvipc_shm.c" "#include <shm\.h>"

# --- uv (python provider for talloc waf; no system python on this machine) ---
& uv --version 2>$null
if ($LASTEXITCODE -ne 0) { throw "uv not found: install it first (standard channel: https://docs.astral.sh/uv/)" }

# --- libandroid-shmem.a (BSD-3-Clause, termux/libandroid-shmem v0.7) ---
$shmemA = Join-Path $libDir "libandroid-shmem.a"
if ($Force -or -not (Test-Path $shmemA)) {
    # bionic paths.h has no _PATH_TMP (Termux gets it from libandroid-support shim).
    # Only keyed SysV shmget uses it; rare guest path, documented limitation.
    & $ccReal $ccArgs -O2 -fPIC "-I$shmemSrc" '-D_PATH_TMP="/data/local/tmp/"' -c (Join-Path $shmemSrc "shmem.c") -o (Join-Path $libDir "shmem.o")
    if ($LASTEXITCODE -ne 0) { throw "libandroid-shmem compile failed" }
    & $ar rcs $shmemA (Join-Path $libDir "shmem.o")
    if ($LASTEXITCODE -ne 0) { throw "libandroid-shmem archive failed" }
}

# --- libtalloc.a (termux recipe: waf cross-compile + manual archive) ---
$tallocA = Join-Path $libDir "libtalloc.a"
if ($Force -or -not (Test-Path $tallocA)) {
    $answers = @'
Checking uname sysname type: "Linux"
Checking uname machine type: "dontcare"
Checking uname release type: "dontcare"
Checking uname version type: "dontcare"
Checking simple C program: OK
building library support: OK
Checking for large file support: OK
Checking for -D_FILE_OFFSET_BITS=64: OK
Checking for WORDS_BIGENDIAN: OK
Checking for C99 vsnprintf: OK
Checking for HAVE_SECURE_MKSTEMP: OK
rpath library support: OK
-Wl,--version-script support: FAIL
Checking correct behavior of strtoll: OK
Checking correct behavior of strptime: OK
Checking for HAVE_IFACE_GETIFADDRS: OK
Checking for HAVE_IFACE_IFCONF: OK
Checking for HAVE_IFACE_IFREQ: OK
Checking getconf LFS_CFLAGS: OK
Checking for large file support without additional flags: OK
Checking for working strptime: OK
Checking for HAVE_SHARED_MMAP: OK
Checking for HAVE_MREMAP: OK
Checking for HAVE_INCOHERENT_MMAP: OK
Checking getconf large file support flags work: OK
'@
    $answersPath = Join-Path $buildDir "talloc-cross-answers.txt"
    [System.IO.File]::WriteAllText($answersPath, $answers.Replace("`r`n", "`n"))

    $env:CC = "$ccReal $ccArgs"
    $env:CXX = "$(Join-Path $llvm 'clang++.exe') $ccArgs"
    $env:AR = $ar
    $env:PYTHONHASHSEED = "1"
    # drop Microsoft Store python stubs (they return 9009 when spawned by waf)
    $env:PATH = (($env:PATH -split ";" | Where-Object { $_ -notmatch "WindowsApps" }) -join ";")
    # samba's cross-answers shim is adapted above to PATH-resolved `sh`.
    $tallocPrefix = Join-Path $buildDir "talloc-prefix"
    New-Item -ItemType Directory -Force -Path $tallocPrefix | Out-Null
    Push-Location $tallocSrc
    try {
        & uv run --no-project --python 3.12 python buildtools/bin/waf configure --check-c-compiler=clang --prefix=$tallocPrefix --disable-rpath --disable-python --cross-compile --cross-answers=$answersPath
        if ($LASTEXITCODE -ne 0) { throw "talloc waf configure failed" }
        & uv run --no-project --python 3.12 python buildtools/bin/waf build
        if ($LASTEXITCODE -ne 0) { throw "talloc waf build failed" }
        $objs = Get-ChildItem "bin\default" -Filter "talloc*.o" | ForEach-Object { $_.FullName }
        if (-not $objs) { throw "talloc build produced no objects in bin/default" }
        & $ar rcs $tallocA @objs
        if ($LASTEXITCODE -ne 0) { throw "talloc archive failed" }
    }
    finally {
        Pop-Location
        Remove-Item Env:CC -ErrorAction SilentlyContinue
        Remove-Item Env:CXX -ErrorAction SilentlyContinue
        Remove-Item Env:AR -ErrorAction SilentlyContinue
    }
}

# --- proot + loader ---
$cflags = switch ($Optimization) {
    "O2"    { "-O2" }
    "O3"    { "-O3" }
    "O3LTO" { "-O3 -flto=thin" }
}
$prootBin = Join-Path $outDir "libspatial_proot.so"
$loaderBin = Join-Path $outDir "libspatial_proot_loader.so"

if ($Force -or -not ((Test-Path $prootBin) -and (Test-Path $loaderBin))) {
    # full clean rebuild: this makefile has no clean target
    Get-ChildItem $prootSrc -Recurse -Filter "*.o" -ErrorAction SilentlyContinue | Remove-Item -Force
    Remove-Item (Join-Path $prootSrc "src\proot"), (Join-Path $prootSrc "src\build.h"), (Join-Path $prootSrc "src\loader\loader") -Force -ErrorAction SilentlyContinue
    # Remove feature-probe outputs only. The upstream probe sources also match
    # `.check_*` and must survive every rebuild.
    Get-ChildItem (Join-Path $prootSrc "src") -Filter ".check_*" -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Extension -in @("", ".o", ".res") } |
        Remove-Item -Force

    Push-Location (Join-Path $prootSrc "src")
    try {
        # MSYS sh eats backslashes in recipe commands: pass forward-slash paths.
        # Disable MSYS2 POSIX-path auto-conversion (would mangle "/data/app"
        # defines and -I flags).
        $env:MSYS_NO_PATHCONV = "1"
        $env:MSYS2_ARG_CONV_EXCL = "*"
        # All flags are passed explicitly (makefile `+=` appends to command-line
        # vars proved unreliable with this GNU make 4.3 on Windows).
        $ccFwd = $ccReal.Replace("\", "/")
        $libFwd = $libDir.Replace("\", "/")
        $srcFwd = (Join-Path $prootSrc "src").Replace("\", "/")
        $tallocFwd = $tallocSrc.Replace("\", "/")
        $shmemFwd = $shmemSrc.Replace("\", "/")
        $cflagsFull = "$cflags -Wall -Wextra -fstack-protector-strong -DWITH_LIBANDROID_SHMEM"
        # Preserve the string-literal quotes through GNU make and its MSYS sh
        # recipe layer. Plain quotes are consumed before clang sees them.
        $defineQuote = '\"'
        $cppflagsFull = "-D_FILE_OFFSET_BITS=64 -D_FORTIFY_SOURCE=2 -D_GNU_SOURCE -I. -I$srcFwd -I$tallocFwd -I$shmemFwd -DARG_MAX=131072 -DVERSION=${defineQuote}5.1.107.90-sd1${defineQuote} -DPROOT_UNBUNDLE_LOADER=${defineQuote}/data/app${defineQuote}"
        # Static libandroid-shmem references Android logging and ASharedMemory;
        # keep its providers after the archive for one-pass linker resolution.
        $ldflagsFull = "-L$libFwd -ltalloc -Wl,-z,noexecstack,-z,relro,-z,now,--build-id=sha1 -landroid-shmem -llog -landroid"
        $makeArgs = @(
            "CC=$ccFwd $ccArgs"
            "LD=$ccFwd $ccArgs"
            "OBJCOPY=$($objcopy.Replace('\','/'))"
            "OBJDUMP=$($objdump.Replace('\','/'))"
            "STRIP=$($strip.Replace('\','/'))"
            "CFLAGS=$cflagsFull"
            "CPPFLAGS=$cppflagsFull"
            "LDFLAGS=$ldflagsFull"
            "GIT=true"
            "PROOT_WITH_LIBANDROID_SHMEM=true"
            "PROOT_UNBUNDLE_LOADER=/data/app"
        )

        # USE_BUILD_H is discovered through `egrep` in the upstream makefile.
        # Git-for-Windows sh cannot resolve our Windows-side egrep shim, so a
        # parallel build can compile build.h consumers before the header exists.
        # Finish the feature probes and header generation serially first; the
        # subsequent parallel build then observes a complete, up-to-date file.
        & $make @makeArgs build.h
        if ($LASTEXITCODE -ne 0) { throw "proot build.h generation failed (Optimization=$Optimization)" }

        & $make @makeArgs -j4
        if ($LASTEXITCODE -ne 0) { throw "proot build failed (Optimization=$Optimization)" }
        Copy-Item "proot" $prootBin -Force
        Copy-Item "loader\loader" $loaderBin -Force
    }
    finally {
        Pop-Location
    }
}

# --- verify artifacts (AArch64 PIE ELF) ---
$hdr = (& $readelf -h $prootBin) -join "`n"
if ($LASTEXITCODE -ne 0 -or $hdr -notmatch "AArch64" -or $hdr -notmatch "DYN") {
    throw "libspatial_proot.so is not an AArch64 PIE ELF"
}
$hdrL = (& $readelf -h $loaderBin) -join "`n"
if ($LASTEXITCODE -ne 0 -or $hdrL -notmatch "AArch64") {
    throw "libspatial_proot_loader.so is not an AArch64 ELF"
}

# --- stage into app jniLibs build dir ---
Copy-Item $prootBin $jniOut -Force
Copy-Item $loaderBin $jniOut -Force

Write-Host "build-proot OK: $Optimization -> $prootBin"
