<#
.SYNOPSIS
Verifies Kotlin `external fun` declarations against libspatial_native.so.

.DESCRIPTION
The Android build can compile while a newly added JNI method is absent from
the packaged native library. This script derives the expected simple JNI
symbols from the two bridge classes and fails before APK packaging.
#>
[CmdletBinding()]
param(
    [string]$Library = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

if (-not $Library) {
    $Library = Join-Path $root "native\target\aarch64-linux-android\release\libspatial_native.so"
}
if (-not (Test-Path $Library)) {
    throw "native library missing: $Library"
}

function Get-SdkDir {
    $localProperties = Join-Path $root "SpatialStudio\local.properties"
    if (Test-Path $localProperties) {
        foreach ($line in Get-Content $localProperties) {
            if ($line -match "^sdk\.dir=(.*)$") {
                return ($Matches[1].Trim() -replace '\\\\', '\' -replace '\\:', ':')
            }
        }
    }
    return $null
}

$readelf = $null
if ($env:ANDROID_NDK_HOME) {
    $candidate = Join-Path $env:ANDROID_NDK_HOME "toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
    if (Test-Path $candidate) { $readelf = $candidate }
}
if (-not $readelf) {
    $sdk = Get-SdkDir
    if ($sdk) {
        $candidate = Join-Path $sdk "ndk\29.0.13599879\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
        if (Test-Path $candidate) { $readelf = $candidate }
    }
}
if (-not $readelf) {
    throw "llvm-readelf not found (set ANDROID_NDK_HOME or configure sdk.dir)"
}

$contracts = @(
    @{
        Source = Join-Path $root "SpatialStudio\app\src\main\java\com\zkwz\spatialstudio\NativeBridge.kt"
        Prefix = "Java_com_zkwz_spatialstudio_NativeBridge_"
    },
    @{
        Source = Join-Path $root "SpatialStudio\compositor-host\src\main\kotlin\com\zkwz\spatialstudio\compositor\CompositorNative.kt"
        Prefix = "Java_com_zkwz_spatialstudio_compositor_CompositorNative_"
    }
)

$expected = [System.Collections.Generic.List[string]]::new()
foreach ($contract in $contracts) {
    if (-not (Test-Path $contract.Source)) {
        throw "JNI contract source missing: $($contract.Source)"
    }
    $sourceText = Get-Content $contract.Source -Raw
    foreach ($match in [regex]::Matches($sourceText, 'external\s+fun\s+(native[A-Za-z0-9_]+)\s*\(')) {
        $expected.Add($contract.Prefix + $match.Groups[1].Value)
    }
}
if ($expected.Count -eq 0) {
    throw "no Kotlin external methods found"
}

$symbols = (& $readelf --dyn-syms --wide $Library) -join "`n"
if ($LASTEXITCODE -ne 0) {
    throw "llvm-readelf failed for $Library"
}

$missing = @(
    $expected |
        Sort-Object -Unique |
        Where-Object { $symbols -notmatch "(?m)\b$([regex]::Escape($_))\b" }
)
if ($missing.Count -gt 0) {
    throw "JNI exports missing from $Library`n  $($missing -join "`n  ")"
}

Write-Host "JNI EXPORTS OK: $($expected.Count) Kotlin native methods found in $Library"
