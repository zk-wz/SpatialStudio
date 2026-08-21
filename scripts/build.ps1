# Command-line build: clean + assemble + unit tests + module boundary check + ELF verification.
# Usage: powershell -File scripts/build.ps1 [-Configuration Debug|Release|Both]
# Env overrides: SD_JAVA_HOME (JDK), PATH (adb).

[CmdletBinding()]
param(
    [ValidateSet("Debug", "Release", "Both")]
    [string]$Configuration = "Both"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

$javaHome = if ($env:SD_JAVA_HOME) { $env:SD_JAVA_HOME } else { "D:\WorkTools\Development\AndroidStudio2025\jbr" }
if (-not (Test-Path (Join-Path $javaHome "bin\java.exe"))) { throw "JAVA_HOME invalid: $javaHome" }
$env:JAVA_HOME = $javaHome
# Gradle copies native/target into the APK. Keep Cargo's producer in that same
# project-local directory even when Cursor/CI injects a temp CARGO_TARGET_DIR.
$env:CARGO_TARGET_DIR = Join-Path $root "native\target"

# NDK + adb derivation: env override > local.properties sdk.dir > error.
# No machine-specific hardcoded paths (project rule: all ops in-project).
function Get-SdkDir {
    $lp = Join-Path $root "SpatialStudio\local.properties"
    if (Test-Path $lp) {
        foreach ($line in Get-Content $lp) {
            if ($line -match "^sdk\.dir=(.*)$") { return ($Matches[1].Trim() -replace '\\\\', '\' -replace '\\:', ':') }
        }
    }
    return $null
}
function Get-NdkReadelf {
    if ($env:ANDROID_NDK_HOME) {
        $p = Join-Path $env:ANDROID_NDK_HOME "toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
        if (Test-Path $p) { return $p }
    }
    $sdk = Get-SdkDir
    if ($sdk) {
        $p = Join-Path $sdk "ndk\29.0.13599879\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
        if (Test-Path $p) { return $p }
    }
    throw "llvm-readelf not found (set ANDROID_NDK_HOME or configure sdk.dir in SpatialStudio/local.properties)"
}

$tasks = @("clean")
if ($Configuration -in @("Debug", "Both")) { $tasks += "assembleDebug" }
if ($Configuration -in @("Release", "Both")) { $tasks += "assembleRelease" }
$tasks += @("test", "testDebugUnitTest", "checkModuleBoundaries")

$gradlew = Join-Path $root "SpatialStudio\gradlew.bat"
$projectDir = Join-Path $root "SpatialStudio"
& $gradlew -p $projectDir @tasks --console=plain
if ($LASTEXITCODE -ne 0) { throw "gradlew failed with exit code $LASTEXITCODE" }

# ELF verification of the shipped native library
$readelf = Get-NdkReadelf
$so = Join-Path $root "native\target\aarch64-linux-android\release\libspatial_native.so"
if (-not (Test-Path $so)) { throw "missing native artifact: $so" }

$headerText = (& $readelf -h $so) -join "`n"
if ($headerText -notmatch "Machine:\s+AArch64") { throw "ELF Machine is not AArch64" }
$loadText = (& $readelf -l $so) -join "`n"
$loads = ($loadText -split "`n") | Where-Object { $_ -match "^\s*LOAD" }
if (-not $loads) { throw "no LOAD segments found" }
foreach ($l in $loads) {
    if ($l -notmatch "0x4000\s*$") { throw "LOAD segment alignment != 0x4000: $($l.Trim())" }
}
& pwsh -NoProfile -File (Join-Path $root "scripts\verify-jni-exports.ps1") -Library $so
if ($LASTEXITCODE -ne 0) { throw "JNI export verification failed" }

# Rust quality gates: formatting, workspace tests, cargo-ndk version pin.
$nativeDir = Join-Path $root "native"
Push-Location $nativeDir
try {
    & cargo fmt --all -- --check
    & cargo test --workspace --exclude wayland-core --exclude host-renderer --exclude native-bridge --exclude guest-shm-client --exclude guest-window-probe
    if ($LASTEXITCODE -ne 0) { throw "cargo test --workspace failed (host)" }
    $ndkVersion = (& cargo ndk --version) -join " "
    if ($ndkVersion -notmatch "cargo-ndk 4\.1\.2") { throw "cargo-ndk must be 4.1.2, found: $ndkVersion" }
} finally {
    Pop-Location
}

Write-Host "BUILD OK: Configuration=$Configuration, libspatial_native.so verified (AArch64, LOAD align 0x4000), rust gates green"
