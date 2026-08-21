# Bootstrap host tools into tools/: zig, cargo-zigbuild, meson+ninja venv, winflexbison.
# Idempotent. Usage: pwsh -File scripts/fetch-tools.ps1 [-Force]
[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$tools = Join-Path $root "tools"
$downloads = Join-Path $root "downloads\tools"
New-Item -ItemType Directory -Force -Path $tools, $downloads | Out-Null

$ZIG_VERSION = "0.16.0"
$ZIG_URL = "https://ziglang.org/download/$ZIG_VERSION/zig-x86_64-windows-$ZIG_VERSION.zip"
$ZIG_SHA256 = "68659eb5f1e4eb1437a722f1dd889c5a322c9954607f5edcf337bc3684a75a7e"
$CARGO_ZIGBUILD = "0.23.0"
$BISON_ZIP_URL = "https://github.com/lexxmark/winflexbison/releases/download/v2.5.25/win_flex_bison-2.5.25.zip"
$BISON_ZIP_SHA256 = "8d324b62be33604b2c45ad1dd34ab93d722534448f55a16ca7292de32b6ac135"

function Get-Sha256([string]$Path) {
    return (Get-FileHash -Algorithm SHA256 $Path).Hash.ToLower()
}

function Get-FileRetry([string]$Url, [string]$OutFile) {
    Write-Host "downloading $Url ..."
    curl.exe --retry 5 --retry-delay 5 -C - -L -o $OutFile $Url
    if ($LASTEXITCODE -ne 0) { throw "download failed: $Url" }
}

$zigExe = Join-Path $tools "zig\zig.exe"
if ($Force -or -not (Test-Path $zigExe)) {
    $zip = Join-Path $downloads "zig-x86_64-windows-$ZIG_VERSION.zip"
    if ($Force -or -not (Test-Path $zip)) { Get-FileRetry $ZIG_URL $zip }
    $actual = Get-Sha256 $zip
    if ($actual -ne $ZIG_SHA256) { throw "zig zip SHA256 mismatch: expected $ZIG_SHA256, got $actual" }
    $stage = Join-Path $downloads "zig-extract"
    if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }
    New-Item -ItemType Directory -Force -Path $stage | Out-Null
    tar -xf $zip -C $stage
    if ($LASTEXITCODE -ne 0) { throw "zig extract failed" }
    $inner = Get-ChildItem $stage -Directory | Select-Object -First 1
    if (-not $inner) { throw "zig zip had no top-level directory" }
    $dest = Join-Path $tools "zig"
    if (Test-Path $dest) { Remove-Item -Recurse -Force $dest }
    Move-Item $inner.FullName $dest
    if (-not (Test-Path $zigExe)) { throw "zig.exe missing after extract: $zigExe" }
    Write-Host "zig $ZIG_VERSION -> $zigExe"
} else {
    Write-Host "zig already present: $zigExe"
}

$cargoHome = Join-Path $tools "cargo-home"
New-Item -ItemType Directory -Force -Path $cargoHome | Out-Null
$env:CARGO_HOME = $cargoHome
$zb = Join-Path $cargoHome "bin\cargo-zigbuild.exe"
$needZb = $Force -or -not (Test-Path $zb)
if (-not $needZb) {
    $ver = & $zb --version 2>$null
    if ($ver -notmatch "cargo-zigbuild $CARGO_ZIGBUILD") { $needZb = $true }
}
if ($needZb) {
    Write-Host "installing cargo-zigbuild $CARGO_ZIGBUILD into $cargoHome ..."
    & cargo install cargo-zigbuild --version $CARGO_ZIGBUILD --locked --force
    if ($LASTEXITCODE -ne 0) { throw "cargo install cargo-zigbuild failed" }
} else {
    Write-Host "cargo-zigbuild already $CARGO_ZIGBUILD"
}

$venv = Join-Path $tools "meson-venv"
$mesonExe = Join-Path $venv "Scripts\meson.exe"
$ninjaExe = Join-Path $venv "Scripts\ninja.exe"
if ($Force -or -not (Test-Path $mesonExe) -or -not (Test-Path $ninjaExe)) {
    if (-not (Get-Command uv -ErrorAction SilentlyContinue)) {
        throw "uv not on PATH (needed to create tools/meson-venv)"
    }
    if ($Force -and (Test-Path $venv)) { Remove-Item -Recurse -Force $venv }
    if (-not (Test-Path $venv)) {
        & uv venv $venv
        if ($LASTEXITCODE -ne 0) { throw "uv venv failed" }
    }
    $py = Join-Path $venv "Scripts\python.exe"
    & uv pip install --python $py meson ninja
    if ($LASTEXITCODE -ne 0) { throw "uv pip install meson ninja failed" }
    if (-not (Test-Path $mesonExe)) { throw "meson.exe missing after venv bootstrap" }
    Write-Host "meson/ninja -> $venv"
} else {
    Write-Host "meson/ninja already present"
}

$bisonDir = Join-Path $tools "winflexbison"
$bisonExe = Join-Path $bisonDir "win_bison.exe"
$m4 = Join-Path $bisonDir "data\m4sugar\m4sugar.m4"
if ($Force -or -not (Test-Path $bisonExe) -or -not (Test-Path $m4)) {
    $zip = Join-Path $downloads "win_flex_bison-2.5.25.zip"
    if ($Force -or -not (Test-Path $zip)) { Get-FileRetry $BISON_ZIP_URL $zip }
    $actual = Get-Sha256 $zip
    if ($actual -ne $BISON_ZIP_SHA256) { throw "winflexbison zip SHA256 mismatch: expected $BISON_ZIP_SHA256, got $actual" }
    if (Test-Path $bisonDir) { Remove-Item -Recurse -Force $bisonDir }
    New-Item -ItemType Directory -Force -Path $bisonDir | Out-Null
    tar -xf $zip -C $bisonDir
    if ($LASTEXITCODE -ne 0) { throw "winflexbison extract failed" }
    if (-not (Test-Path $bisonExe)) {
        $found = Get-ChildItem $bisonDir -Recurse -Filter win_bison.exe | Select-Object -First 1
        if (-not $found) { throw "win_bison.exe not in zip" }
        $innerRoot = $found.DirectoryName
        Get-ChildItem $innerRoot | ForEach-Object {
            Move-Item $_.FullName (Join-Path $bisonDir $_.Name) -Force
        }
    }
    if (-not (Test-Path $bisonExe) -or -not (Test-Path $m4)) {
        throw "winflexbison extract incomplete (need win_bison.exe and data/m4sugar)"
    }
    Write-Host "winflexbison -> $bisonDir"
} else {
    Write-Host "winflexbison already present"
}

Write-Host "fetch-tools done"
