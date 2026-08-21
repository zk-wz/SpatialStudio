# Device smoke: install, launch, drive placeholder container lifecycle (Debug only),
# collect logcat + dumpsys, assert, and emit a PASS/FAIL report.
# Usage: powershell -File scripts/smoke.ps1 [-Configuration Debug|Release] [-Serial <adb-serial>]
# Exit code 0 iff every assertion passes.

[CmdletBinding()]
param(
    [ValidateSet("Debug", "Release")]
    [string]$Configuration = "Debug",
    [string]$Serial = ""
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

$serial = if ($Serial) { $Serial } else {
    $lines = & $adb devices | Select-String "\sdevice$"
    if (-not $lines) { throw "no connected device (adb devices)" }
    if ($lines.Count -gt 1) { throw "multiple devices; pass -Serial: $($lines -join '; ')" }
    ($lines[0].ToString() -split "\s")[0]
}

$ts = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $root "tmp\smoke-$ts"
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

$script:results = New-Object System.Collections.Generic.List[object]

function Check([string]$name, [bool]$pass, [string]$detail) {
    $script:results.Add([pscustomobject]@{ Name = $name; Pass = $pass; Detail = $detail })
    Write-Host ("{0} {1}{2}" -f $(if ($pass) { "PASS" } else { "FAIL" }), $name, $(if ($detail) { "  [$detail]" } else { "" }))
}

function CheckContains([string]$name, [string]$haystack, [string]$needle) {
    Check $name ($haystack -match [regex]::Escape($needle)) "needle=$needle"
}

function CheckAbsent([string]$name, [string]$haystack, [string]$needle) {
    Check $name ($haystack -notmatch [regex]::Escape($needle)) "must-not-contain=$needle"
}

function CheckOrdered([string]$name, [string]$haystack, [string]$first, [string]$second) {
    $i1 = $haystack.IndexOf($first)
    $i2 = $haystack.IndexOf($second)
    Check $name (($i1 -ge 0) -and ($i2 -ge 0) -and ($i1 -lt $i2)) "$first before $second"
}

# 1. Install + launch
$apk = Join-Path $root "SpatialStudio\app\build\outputs\apk\$($Configuration.ToLower())\app-$($Configuration.ToLower()).apk"
if (-not (Test-Path $apk)) { throw "APK not found: $apk (run the WSL/Linux build documented in scripts/AGENTS.md)" }
# debug/release keystores differ; always start from a clean install
& $adb -s $serial uninstall com.zkwz.spatialstudio 2>&1 | Out-Null
& $adb -s $serial install -r $apk | Out-Null
& $adb -s $serial shell am start -n com.zkwz.spatialstudio/.platform.LaunchActivity | Out-Null
if ($LASTEXITCODE -ne 0) { throw "am start failed" }
& $adb -s $serial logcat -c
Start-Sleep -Seconds 2
# 2. Debug-only: drive the placeholder container lifecycle over broadcast
$actOpen = ""
if ($Configuration -eq "Debug") {
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.windowhost.DevProbeReceiver -a com.zkwz.spatialstudio.action.OPEN_TEST_WINDOW | Out-Null
    Start-Sleep -Seconds 3
    # snapshot while the placeholder window is open (framework returns from close
    # before the activity tears down, so post-close dumpsys no longer shows it)
    $actOpen = (& $adb -s $serial shell dumpsys activity activities) -join "`n"
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.windowhost.DevProbeReceiver -a com.zkwz.spatialstudio.action.CLOSE_TEST_WINDOW | Out-Null
    Start-Sleep -Seconds 2
    # 2b. Debug-only: diagnostic export through the same writeZip path as the UI button.
    #     Clean old test artifacts, broadcast, then pull the fresh zip from Downloads.
    & $adb -s $serial shell "rm -f /sdcard/Download/spatialdesktop-diagnostics-*.zip" | Out-Null
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.diag.DiagExportReceiver -a com.zkwz.spatialstudio.action.EXPORT_DIAGNOSTICS | Out-Null
    Start-Sleep -Seconds 2
    $dlName = ""
    for ($i = 0; $i -lt 10; $i++) {
        Start-Sleep -Seconds 1
        $dlName = (((& $adb -s $serial shell "ls /sdcard/Download/spatialdesktop-diagnostics-*.zip") | Select-Object -First 1) -replace "`r|`n", "")
        if ($dlName) { break }
    }
    $script:zipPath = Join-Path $outDir "export-diagnostics.zip"
    if ($dlName) { & $adb -s $serial pull $dlName $script:zipPath | Out-Null }
} else {
    Start-Sleep -Seconds 3
    # release no-op proof: the debug receivers must ignore these broadcasts
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.windowhost.DevProbeReceiver -a com.zkwz.spatialstudio.action.OPEN_TEST_WINDOW | Out-Null
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.diag.DiagExportReceiver -a com.zkwz.spatialstudio.action.EXPORT_DIAGNOSTICS | Out-Null
    Start-Sleep -Seconds 2
}
# 3. Collect evidence
$logcat = (& $adb -s $serial logcat -d) -join "`n"
$pkg = (& $adb -s $serial shell dumpsys package com.zkwz.spatialstudio) -join "`n"
$act = (& $adb -s $serial shell dumpsys activity activities) -join "`n"
$logcat | Set-Content -Path (Join-Path $outDir "logcat.txt") -Encoding UTF8
$pkg | Set-Content -Path (Join-Path $outDir "dumpsys-package.txt") -Encoding UTF8
$act | Set-Content -Path (Join-Path $outDir "dumpsys-activities.txt") -Encoding UTF8

# 4. Cold start / release baseline assertions
CheckContains "cold_start begin+end span" $logcat "app_shell app_cold_start"
CheckContains "cold_start phase begin" $logcat "phase=begin"
CheckContains "cold_start phase end" $logcat "phase=end"
CheckContains "spatial_app_ready" $logcat "spatial_app_ready"
CheckContains "native_library_loaded" $logcat "native_library_loaded"
CheckContains "native version string" $logcat "spatial_native=0.2.0"
CheckContains "ipc version" $logcat "ipc_version=6"
CheckContains "window_spec_validated launcher" $logcat "container=launcher"
CheckContains "expectedPx 1920x1080" $logcat "expectedPx=1920x1080"
CheckContains "materialBackground off recorded" $logcat "materialBackground=false"

# dumpsys package
CheckContains "targetSdk=36" $pkg "targetSdk=36"
CheckContains "arm64-v8a" $pkg "primaryCpuAbi=arm64-v8a"
CheckContains "extractNativeLibs true" $pkg "extractNativeLibs=true"
if ($Configuration -eq "Release") {
    CheckAbsent "release not debuggable" $pkg "DEBUGGABLE"
    CheckAbsent "release has no linux container" $act "LinuxContainerActivity"
    CheckAbsent "release ignores OPEN broadcast" $logcat "container_open_request"
    CheckAbsent "release ignores EXPORT broadcast" $logcat "diag_export"
    CheckAbsent "release broadcast creates no task" $act "LinuxContainerActivity"
    # probe receivers are physically absent from release (debug source sets)
    CheckAbsent "release has no runtime probe receiver" $pkg "RuntimeProbeReceiver"
    CheckAbsent "release has no dev probe receiver" $pkg "DevProbeReceiver"
    # release APK must carry the packaged rootfs asset (product gate)
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $apkZip = [System.IO.Compression.ZipFile]::OpenRead($apk)
    try {
        $assetNames = @($apkZip.Entries | ForEach-Object { $_.FullName })
        Check "release APK contains rootfs manifest" (@($assetNames | Where-Object { $_ -match "^assets/rootfs/rootfs-manifest\.json$" }).Count -eq 1) ""
        Check "release APK contains rootfs tarball" (@($assetNames | Where-Object { $_ -match "^assets/rootfs/.+\.tar\.zst$" }).Count -ge 1) ""
    } finally {
        $apkZip.Dispose()
    }
}

# 5. Debug container lifecycle + diagnostic export
if ($Configuration -eq "Debug") {
    CheckContains "container_open_request" $logcat "container_open_request"
    CheckContains "container_opened" $logcat "container_opened"
    CheckContains "activity ON_CREATE" $logcat "state=ON_CREATE"
    CheckContains "surface_created" $logcat "surface_created"
    CheckContains "surface_changed width" $logcat "width=1920,height=1080"
    CheckContains "surface_destroyed" $logcat "surface_destroyed"
    CheckContains "activity ON_DESTROY" $logcat "state=ON_DESTROY"
    CheckContains "container_close_request" $logcat "container_close_request"
    CheckContains "container_closed" $logcat "container_closed"
    CheckOrdered "open before surface create" $logcat "container_open_request" "surface_created"
    CheckOrdered "surface create before destroy" $logcat "surface_created" "surface_destroyed"
    # device fact: closeWindowContainer returns before the activity tears down
    CheckOrdered "container closed before surface destroy" $logcat "container_closed" "surface_destroyed"
    CheckContains "linux activity task present while open" $actOpen "LinuxContainerActivity"
    CheckAbsent "linux activity task gone after close" $act "LinuxContainerActivity"
    # diagnostic export content (same writeZip path as the UI button)
    CheckContains "diag_export event" $logcat "diag_export"
    $dlList = ((& $adb -s $serial shell "ls /sdcard/Download/spatialdesktop-diagnostics-*.zip") -join "`n")
    Check "downloads export file present" ($dlList -match "spatialdesktop-diagnostics-") $dlList
    Check "downloads export zip pulled" (Test-Path $script:zipPath) $script:zipPath
    if (Test-Path $script:zipPath) {
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $zip = [System.IO.Compression.ZipFile]::OpenRead($script:zipPath)
        try {
            $names = @($zip.Entries | ForEach-Object { $_.FullName })
            Check "export contains manifest.json" ($names -contains "manifest.json") ""
            Check "export contains logs" (@($names | Where-Object { $_ -match "^logs/events-" }).Count -gt 0) ""
            $manifestText = [System.IO.StreamReader]::new($zip.GetEntry("manifest.json").Open()).ReadToEnd()
            Check "manifest has device info" ($manifestText -match '"device"') ""
            $logText = [System.IO.StreamReader]::new($zip.GetEntry("logs/events-0.jsonl").Open()).ReadToEnd()
            Check "logs contain surface_created" ($logText -match "surface_created") ""
            Check "logs contain surface_destroyed" ($logText -match "surface_destroyed") ""
            $createdWin = [regex]::Match($logText, '"event":"surface_created","windowId":"(win-[^"]+)"')
            Check "same windowId across create and destroy" (
                $createdWin.Success -and ($logText -match [regex]::Escape('"event":"surface_destroyed","windowId":"' + $createdWin.Groups[1].Value + '"'))
            ) ""
        } finally {
            $zip.Dispose()
        }
    } else {
        Check "diagnostic export zip pulled" $false "zip missing"
    }
}

# 5b. Phase 2: PRoot accelerator, rootfs install, session, guest commands, stop
if ($Configuration -eq "Debug") {
    function Wait-Logcat([string]$Needle, [int]$TimeoutSec) {
        $deadline = (Get-Date).AddSeconds($TimeoutSec)
        while ((Get-Date) -lt $deadline) {
            $hay = (& $adb -s $serial logcat -d) -join "`n"
            if ($hay -match [regex]::Escape($Needle)) { return $true }
            Start-Sleep -Seconds 2
        }
        return $false
    }

    # 5b.1 PRoot accelerator banner (process_vm patch must be live)
    & $adb -s $serial logcat -c
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.PROOT_VERSION | Out-Null
    Start-Sleep -Seconds 3
    $prootBanner = (& $adb -s $serial logcat -d) -join "`n"
    CheckContains "proot accelerator banner" $prootBanner "proot_accelerator"
    CheckContains "proot process_vm enabled" $prootBanner "process_vm = yes, seccomp_filter = yes"

    # 5b.2 rootfs install (fresh install: smoke starts from a clean uninstall)
    & $adb -s $serial logcat -c
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.INSTALL_ROOTFS | Out-Null
    $installed = Wait-Logcat "rootfs_state fields=state=READY" 180
    if ($installed) {
        Check "rootfs installed to READY" $true ""
    } else {
        $lf = (& $adb -s $serial logcat -d) -join "`n"
        Check "rootfs installed to READY" $false "state not READY in 180s: $(($lf -split "`n" | Where-Object { $_ -match 'rootfs' } | Select-Object -Last 1))"
    }

    # 5b.3 session start + guest-init handshake
    & $adb -s $serial logcat -c
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
    $running = Wait-Logcat "session_state fields=state=RUNNING" 60
    Check "session reached RUNNING" $running ""

    # 5b.4 bash marker: bash + uname + true inside the guest, persistent HOME, exit 0
    & $adb -s $serial logcat -c
    & $adb -s $serial shell "am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd 'printf SPATIALDESKTOP_P2_OK; uname -m; /usr/bin/true; echo HOME=`$HOME; pwd; mkdir -p ~/.config/spatialdesktop; echo persisted-marker > ~/.config/spatialdesktop/marker; exit 0'" | Out-Null
    Start-Sleep -Seconds 5
    $cmdLog = (& $adb -s $serial logcat -d) -join "`n"
    CheckContains "guest cmd exited 0" $cmdLog "exitCode=0"
    $sessOut = (& $adb -s $serial shell "run-as com.zkwz.spatialstudio cat files/linux/runtime/session-output/session-output.log") -join "`n"
    CheckContains "guest bash marker output" $sessOut "SPATIALDESKTOP_P2_OK"
    CheckContains "guest uname aarch64" $sessOut "aarch64"
    # P1-1: persistent HOME (not /root)
    CheckContains "guest HOME is persistent dir" $sessOut "HOME=/home/spatialdesktop"
    CheckContains "guest pwd is persistent dir" $sessOut "/home/spatialdesktop"

    # 5b.5 Termux/Bionic pollution regression (device-validation §3.3 incident)
    & $adb -s $serial shell "am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd 'echo PATH=`$PATH; ldd /usr/bin/bash'" | Out-Null
    $sessOut = (& $adb -s $serial shell "run-as com.zkwz.spatialstudio cat files/linux/runtime/session-output/session-output.log") -join "`n"
    CheckContains "guest PATH is clean" $sessOut "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    CheckContains "guest ld-linux resolves" $sessOut "/usr/lib/ld-linux-aarch64.so.1"
    CheckAbsent "no termux path in guest" $sessOut "com.termux"

    # 5b.6 bounded stop + convergence (no orphan proot/guest processes)
    & $adb -s $serial logcat -c
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.STOP_SESSION | Out-Null
    $stopped = Wait-Logcat "session_state fields=state=STOPPED" 30
    Check "session stopped cleanly" $stopped ""
    Start-Sleep -Seconds 2
    $orphans = (& $adb -s $serial shell "ps -A | grep -cE 'libspatial_proot|guest-init'") -join ""
    Check "no orphan proot processes" ($orphans.Trim() -eq "0") "ps count=$orphans"

    # 5b.7 reinstall idempotency (forced) + session usable again
    & $adb -s $serial logcat -c
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.REINSTALL_ROOTFS | Out-Null
    $reinstalled = Wait-Logcat "rootfs_state fields=state=READY" 180
    Check "rootfs reinstall to READY" $reinstalled ""
    if ($reinstalled) {
        & $adb -s $serial logcat -c
        & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
        $running7 = Wait-Logcat "session_state fields=state=RUNNING" 60
        Check "session runs again after reinstall" $running7 ""
        & $adb -s $serial shell "am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd '/usr/bin/true'" | Out-Null
        Start-Sleep -Seconds 5
        $cmdLog = (& $adb -s $serial logcat -d) -join "`n"
        CheckContains "guest true after reinstall" $cmdLog "exitCode=0"
        # P1-1: home survives reinstall (marker written before reinstall)
        & $adb -s $serial shell "am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd 'cat ~/.config/spatialdesktop/marker'" | Out-Null
        Start-Sleep -Seconds 5
        $sessOut = (& $adb -s $serial shell "run-as com.zkwz.spatialstudio cat files/linux/runtime/session-output/session-output.log") -join "`n"
        CheckContains "home marker survives reinstall" $sessOut "persisted-marker"
        & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.STOP_SESSION | Out-Null
        Start-Sleep -Seconds 3
    }

    # 5b.8 failure injection: kill guest-init -> FAILED convergence -> recovery
    & $adb -s $serial logcat -c
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
    $running2 = Wait-Logcat "session_state fields=state=RUNNING" 60
    Check "session reached RUNNING for failure injection" $running2 ""
    $readyLog = (& $adb -s $serial logcat -d) -join "`n"
    $guestPidMatches = [regex]::Matches($readyLog, "guestPid=(\d+)")
    $guestPidMatch = $guestPidMatches | Select-Object -Last 1
    if ($guestPidMatch -and $guestPidMatch.Success) {
        $guestPid = $guestPidMatch.Groups[1].Value
        & $adb -s $serial logcat -c
        & $adb -s $serial shell "run-as com.zkwz.spatialstudio kill -9 $guestPid" | Out-Null
        $failed = Wait-Logcat "fields=state=FAILED" 30
        Check "guest-init kill converges to FAILED" $failed "guestPid=$guestPid"
    } else {
        Check "guest-init kill converges to FAILED" $false "guestPid not found in logcat"
    }
    & $adb -s $serial logcat -c
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
    $recovered = Wait-Logcat "session_state fields=state=RUNNING" 60
    Check "session recovers after FAILED" $recovered ""
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.STOP_SESSION | Out-Null
    Start-Sleep -Seconds 3

    # 5b.9 pending command stop: STOP during a long-running guest command
    & $adb -s $serial logcat -c
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.START_SESSION | Out-Null
    $running3 = Wait-Logcat "session_state fields=state=RUNNING" 60
    Check "session reached RUNNING for pending stop" $running3 ""
    & $adb -s $serial shell "am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd 'sleep 60'" | Out-Null
    Start-Sleep -Seconds 2
    & $adb -s $serial shell am broadcast -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.STOP_SESSION | Out-Null
    $stopped2 = Wait-Logcat "session_state fields=state=STOPPED" 30
    Check "stop with pending command converges" $stopped2 ""
    Start-Sleep -Seconds 3
    $pendingLog = (& $adb -s $serial logcat -d) -join "`n"
    CheckContains "pending command closed with session" $pendingLog "launchOutcome=SessionClosed"
    $orphans = (& $adb -s $serial shell "ps -A | grep -cE 'libspatial_proot|guest-init'") -join ""
    Check "no orphan proot processes after pending stop" ($orphans.Trim() -eq "0") "ps count=$orphans"
}
# 6. Report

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
