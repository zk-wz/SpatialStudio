# Phase 2 recovery smoke (debug): force-stop convergence.
# 1. Session RUNNING -> force-stop -> restart -> supervisor_recovery + rootfs READY
#    + no orphan proot -> session usable again.
# 2. Install interrupted by force-stop -> restart -> staging cleaned -> ABSENT
#    -> reinstall succeeds.
# Usage: pwsh -File scripts/smoke-phase2-recovery.ps1
# Exit 0 iff every assertion passes.

[CmdletBinding()]
param()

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
$outDir = Join-Path $root "tmp\smoke-recovery-$ts"
New-Item -ItemType Directory -Path $outDir -Force | Out-Null
$script:results = New-Object System.Collections.Generic.List[object]

function Check([string]$name, [bool]$pass, [string]$detail) {
    $script:results.Add([pscustomobject]@{ Name = $name; Pass = $pass; Detail = $detail })
    Write-Host ("{0} {1}{2}" -f $(if ($pass) { "PASS" } else { "FAIL" }), $name, $(if ($detail) { "  [$detail]" } else { "" }))
}

function CheckContains([string]$name, [string]$haystack, [string]$needle) {
    Check $name ($haystack -match [regex]::Escape($needle)) "needle=$needle"
}

function Wait-Logcat([string]$Needle, [int]$TimeoutSec) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $hay = (& $adb -s $serial logcat -d) -join "`n"
        if ($hay -match [regex]::Escape($Needle)) { return $true }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Start-App {
    & $adb -s $serial shell am start -n com.zkwz.spatialstudio/.platform.LaunchActivity | Out-Null
    Start-Sleep -Seconds 4
}

$apk = Join-Path $root "SpatialStudio\app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $apk)) { throw "debug APK missing: run build first" }
& $adb -s $serial uninstall com.zkwz.spatialstudio 2>&1 | Out-Null
& $adb -s $serial install -r $apk | Out-Null

# 0. baseline: install rootfs + session
& $adb -s $serial logcat -c
Start-App
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.INSTALL_ROOTFS | Out-Null
$ready = Wait-Logcat "rootfs_state fields=state=READY" 180
Check "baseline rootfs READY" $ready ""
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
$running = Wait-Logcat "session_state fields=state=RUNNING" 60
Check "baseline session RUNNING" $running ""

# 1. force-stop while running -> restart -> converge
& $adb -s $serial shell am force-stop com.zkwz.spatialstudio | Out-Null
Start-Sleep -Seconds 2
$procs = (& $adb -s $serial shell "ps -A | grep -cE 'libspatial_proot|guest-init'") -join ""
Check "force-stop killed session processes" ($procs.Trim() -eq "0") "ps count=$procs"

& $adb -s $serial logcat -c
Start-App
$recovered = Wait-Logcat "supervisor_recovery" 30
Check "supervisor_recovery event" $recovered ""
$lf = (& $adb -s $serial logcat -d) -join "`n"
if ($lf -match [regex]::Escape("rootfs_state fields=state=READY")) {
    Check "rootfs still READY after restart (FR-005)" $true ""
} else {
    Check "rootfs still READY after restart (FR-005)" $false "state not READY"
}

# session usable again after recovery
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
$running2 = Wait-Logcat "session_state fields=state=RUNNING" 60
Check "session restarts after recovery" $running2 ""
if ($running2) {
    & $adb -s $serial shell "am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd '/usr/bin/true'" | Out-Null
    Start-Sleep -Seconds 5
    $cmdLog = (& $adb -s $serial logcat -d) -join "`n"
    CheckContains "guest true after recovery" $cmdLog "exitCode=0"
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.STOP_SESSION | Out-Null
    Start-Sleep -Seconds 3
}

# 2. interrupted REINSTALL -> restart -> previous version restored (READY)
& $adb -s $serial logcat -c
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.REINSTALL_ROOTFS | Out-Null
Start-Sleep -Seconds 5
& $adb -s $serial shell am force-stop com.zkwz.spatialstudio | Out-Null
Start-Sleep -Seconds 2
& $adb -s $serial logcat -c
Start-App
$restoredPrev = Wait-Logcat "reason=previous_version_restored" 30
Check "interrupted reinstall restores previous version" $restoredPrev ""
$lf = (& $adb -s $serial logcat -d) -join "`n"
if ($lf -match [regex]::Escape("rootfs_state fields=state=READY")) {
    Check "rootfs READY after interrupted reinstall" $true ""
} else {
    Check "rootfs READY after interrupted reinstall" $false "state not READY"
}
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
$running3 = Wait-Logcat "session_state fields=state=RUNNING" 60
Check "session usable after interrupted reinstall" $running3 ""
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.STOP_SESSION | Out-Null
Start-Sleep -Seconds 3

# 3. interrupted switch (parked backup + INSTALLING state) -> backup restored
& $adb -s $serial shell am force-stop com.zkwz.spatialstudio | Out-Null
Start-Sleep -Seconds 1
& $adb -s $serial shell "run-as com.zkwz.spatialstudio sh -c 'cd files/linux; echo {\"schemaVersion\":1,\"state\":\"INSTALLING\",\"rootfsVersion\":\"99999999\",\"installedAt\":1} > rootfs-state.json; mkdir -p backup-99999999; echo old > backup-99999999/marker.txt'" | Out-Null
& $adb -s $serial logcat -c
Start-App
$restoredBackup = Wait-Logcat "reason=backup_restored" 30
Check "backup restored after interrupted switch" $restoredBackup ""
$lsLinux = (& $adb -s $serial shell "run-as com.zkwz.spatialstudio ls files/linux") -join "`n"
Check "backup dir cleaned after restore" ($lsLinux -notmatch "backup-99999999") ""
$marker = (& $adb -s $serial shell "run-as com.zkwz.spatialstudio cat files/linux/99999999/rootfs/marker.txt") -join ""
Check "restored backup content present" ($marker.Trim() -eq "old") ""
# real rootfs reinstall (fake version != manifest version -> full install)
& $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.INSTALL_ROOTFS | Out-Null
$ready2 = Wait-Logcat "rootfs_state fields=state=READY" 180
Check "reinstall succeeds after backup restore" $ready2 ""

# report
$reportPath = Join-Path $outDir "report.txt"
$allPass = @($script:results | Where-Object { -not $_.Pass }).Count -eq 0
$lines = $script:results | ForEach-Object { "{0} {1} {2}" -f $(if ($_.Pass) { "PASS" } else { "FAIL" }), $_.Name, $_.Detail }
$lines += ""
$lines += "RESULT: " + $(if ($allPass) { "ALL PASS" } else { "FAILURES PRESENT" })
$lines += "artifacts: $outDir"
$lines | Set-Content -Path $reportPath -Encoding UTF8
Write-Host ""
Write-Host "Report: $reportPath"
if (-not $allPass) { exit 1 }
exit 0
