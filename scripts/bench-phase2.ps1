# Phase 2 performance baseline (debug): session start P50/P95 + in-session
# `/usr/bin/true` launch P50/P95. Numbers are span durationMs from logcat and
# go into docs/research/device-validation.md §12 (G0 baseline was ~101 ms per
# fresh-PRoot command; the persistent session must beat it clearly).
# Usage: pwsh -File scripts/bench-phase2.ps1 [-Starts N] [-Cmds N]
# Exit 0 iff the benchmark ran (report in tmp/bench-<ts>/report.txt).

[CmdletBinding()]
param(
    [int]$Starts = 5,
    [int]$Cmds = 20
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) {
    $lp = Join-Path $root "SpatialStudio\local.properties"
    if (Test-Path $lp) {
        foreach ($line in Get-Content $lp) {
            if ($line -match "^sdk\.dir=(.*)$") {
                $adb = Join-Path ($Matches[1].Trim() -replace '\\\\', '\' -replace '\\:', ':') "platform-tools\adb.exe"
                break
            }
        }
    }
}
if (-not $adb -or -not (Test-Path $adb)) { throw "adb not found (set PATH or configure sdk.dir in SpatialStudio/local.properties)" }
$serial = (& $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "device$" } | ForEach-Object { ($_ -split "\s+")[0] } | Select-Object -First 1)
if (-not $serial) { throw "no device attached" }

$ts = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $root "tmp\bench-$ts"
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

function Median($values) {
    $sorted = @($values | Sort-Object)
    if ($sorted.Count -eq 0) { return 0 }
    $mid = [int]([Math]::Floor($sorted.Count / 2))
    if ($sorted.Count % 2 -eq 1) { return [double]$sorted[$mid] }
    return [double](($sorted[$mid - 1] + $sorted[$mid]) / 2)
}

function P95($values) {
    $sorted = @($values | Sort-Object)
    if ($sorted.Count -eq 0) { return 0 }
    $idx = [int]([Math]::Ceiling(0.95 * $sorted.Count)) - 1
    if ($idx -lt 0) { $idx = 0 }
    return [double]$sorted[$idx]
}

# ensure rootfs ready + first session
& $adb -s $serial shell am start -n com.zkwz.spatialstudio/.platform.LaunchActivity | Out-Null
Start-Sleep -Seconds 3
& $adb -s $serial logcat -c
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.INSTALL_ROOTFS | Out-Null
$installDeadline = (Get-Date).AddSeconds(180)
$installReady = $false
while ((Get-Date) -lt $installDeadline -and -not $installReady) {
    $hay = (& $adb -s $serial logcat -d) -join "`n"
    if ($hay -match [regex]::Escape("rootfs_state fields=state=READY")) { $installReady = $true }
    Start-Sleep -Seconds 2
}
if (-not $installReady) { throw "rootfs did not reach READY in 180s (bench requires an installed rootfs)" }


$startDurations = @()
for ($i = 0; $i -lt $Starts; $i++) {
    & $adb -s $serial logcat -c
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
    $deadline = (Get-Date).AddSeconds(60)
    $dur = $null
    while ((Get-Date) -lt $deadline -and -not $dur) {
        Start-Sleep -Seconds 1
        $log = (& $adb -s $serial logcat -d) -join "`n"
        # a refused start (rootfs not ready) also emits a span end: require the
        # session to actually reach RUNNING in the same window
        $spanMatch = [regex]::Match($log, "session_start dur=(\d+).*phase=end")
        $isRunning = [regex]::IsMatch($log, [regex]::Escape("session_state fields=state=RUNNING"))
        if ($spanMatch.Success -and $isRunning) {
            $dur = [double]$spanMatch.Groups[1].Value  # durationMs 已是毫秒
        }
    }
    if ($dur) { $startDurations += $dur } else { Write-Host "WARN: start $i timed out (session not RUNNING)" }
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.STOP_SESSION | Out-Null
    Start-Sleep -Seconds 2
}

# persistent session for command latency
& $adb -s $serial logcat -c
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
$cmdDeadline = (Get-Date).AddSeconds(60)
$cmdReady = $false
while ((Get-Date) -lt $cmdDeadline -and -not $cmdReady) {
    $hay = (& $adb -s $serial logcat -d) -join "`n"
    if ($hay -match [regex]::Escape("session_state fields=state=RUNNING")) { $cmdReady = $true }
    Start-Sleep -Seconds 2
}
if (-not $cmdReady) { throw "session did not reach RUNNING before the command loop" }
$cmdDurations = @()
for ($i = 0; $i -lt $Cmds; $i++) {
    & $adb -s $serial shell "am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd '/usr/bin/true'" | Out-Null
    $deadline = (Get-Date).AddSeconds(30)
    $dur = $null
    while ((Get-Date) -lt $deadline -and -not $dur) {
        Start-Sleep -Milliseconds 100
        $log = (& $adb -s $serial logcat -d) -join "`n"
        $ms = [regex]::Matches($log, "guest_cmd_launch dur=(\d+).*phase=end")
        if ($ms.Count -gt 0) {
            $dur = [double]$ms[$ms.Count - 1].Groups[1].Value  # durationMs 已是毫秒
        }
    }
    if ($dur) { $cmdDurations += $dur } else { Write-Host "WARN: cmd $i timed out" }
}
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.STOP_SESSION | Out-Null

$report = @()
$report += "Phase 2 benchmark $(Get-Date -Format o)"
$report += "session starts: n=$($startDurations.Count) p50=$(Median $startDurations) ms p95=$(P95 $startDurations) ms"
$report += "in-session /usr/bin/true: n=$($cmdDurations.Count) p50=$(Median $cmdDurations) ms p95=$(P95 $cmdDurations) ms"
$report += "G0 baseline (fresh PRoot per command): ~101 ms"
$report += "raw starts: $($startDurations -join ',')"
$report += "raw cmds: $($cmdDurations -join ',')"
$report | Set-Content -Path (Join-Path $outDir "report.txt") -Encoding UTF8
$report | ForEach-Object { Write-Host $_ }
Write-Host "Report: $(Join-Path $outDir 'report.txt')"
