# Shared helper: apply a git patch if it is not already in the tree.
# Usage: . $PSScriptRoot/Apply-GitPatch.ps1 ; Apply-GitPatch -Repo $dir -Patch $file -ProbePath $rel -ProbePattern $re

function Apply-GitPatch {
    param(
        [Parameter(Mandatory = $true)][string]$Repo,
        [Parameter(Mandatory = $true)][string]$Patch,
        [Parameter(Mandatory = $true)][string]$ProbePath,
        [Parameter(Mandatory = $true)][string]$ProbePattern
    )
    if (-not (Test-Path $Patch)) { throw "patch missing: $Patch" }
    if (-not (Test-Path $Repo)) { throw "repo missing: $Repo" }
    & git -C $Repo apply --check --reverse $Patch 2>$null
    if ($LASTEXITCODE -eq 0) { return }
    $probe = Join-Path $Repo $ProbePath
    if ((Test-Path $probe) -and ((Get-Content $probe -Raw) -match $ProbePattern)) {
        return
    }
    & git -C $Repo apply --check $Patch 2>$null
    if ($LASTEXITCODE -eq 0) {
        & git -C $Repo apply $Patch
        if ($LASTEXITCODE -ne 0) { throw "failed to apply $Patch" }
        return
    }
    throw "failed to apply $Patch (not reversed, probe missed, forward apply rejected)"
}
