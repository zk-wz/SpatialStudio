# Initialize git submodules at the commits recorded in this repo, then apply
# project patches from upstream/patches/. Does not commit inside submodules.
# Usage: pwsh -File scripts/sync-submodules.ps1
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot "lib\Apply-GitPatch.ps1")

Push-Location $root
try {
    if (-not (Test-Path (Join-Path $root ".git"))) {
        throw "not a git repository; run git init / clone first"
    }
    & git submodule update --init --checkout -- upstream/smithay upstream/proot upstream/libandroid-shmem
    if ($LASTEXITCODE -ne 0) { throw "git submodule update failed" }
} finally {
    Pop-Location
}

$smithay = Join-Path $root "upstream\smithay"
$patchDir = Join-Path $root "upstream\patches\smithay"
Apply-GitPatch -Repo $smithay -Patch (Join-Path $patchDir "0001-egl-load-libegl-so-on-android.patch") `
    -ProbePath "src\backend\egl\ffi.rs" -ProbePattern "libEGL\.so"
Apply-GitPatch -Repo $smithay -Patch (Join-Path $patchDir "0002-compositor-as-text-input-ime.patch") `
    -ProbePath "src\wayland\text_input\text_input_handle.rs" -ProbePattern "set_compositor_input_method"
Apply-GitPatch -Repo $smithay -Patch (Join-Path $patchDir "0003-selection-source-send.patch") `
    -ProbePath "src\wayland\selection\source.rs" -ProbePattern "SpatialDesktop: request the source"

Write-Host "submodules ready; smithay patches applied (working tree expected dirty)"
