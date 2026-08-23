# smoke-phase3.ps1 - Phase 3 e2e smoke (Wayland CPU baseline + PICO Surface)
# Usage: .\smoke-phase3.ps1 [-Configuration Debug|Release] [-LoopCount N]
# Assertion conventions per scripts/AGENTS.md (INFO+ logcat; broadcast quote rule).
# Order note: the input section runs FIRST after session start (single open
# window => unambiguous Android focus for adb input events).
param(
    [ValidateSet("Debug", "Release")]
    [string]$Configuration = "Debug",
    [int]$LoopCount = 0
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$studio = Join-Path $repo "SpatialStudio"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $repo "tmp/smoke-phase3-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$report = @()
$failures = 0
$serial = (& adb devices | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] } | Select-Object -First 1)
if (-not $serial) { Write-Error "no device" }
$PKG = "com.zkwz.spatialstudio"
$RCV = "/.supervisor.RuntimeProbeReceiver"

function CheckContains($name, $needle, $haystack) {
    $ok = ($haystack -match [regex]::Escape($needle))
    $script:report += ("{0} [{1}]" -f $name, $(if ($ok) { "PASS" } else { "FAIL" }))
    if (-not $ok) { $script:failures++ }
    return $ok
}

function CheckAbsent($name, $needle, $haystack) {
    $ok = -not ($haystack -match [regex]::Escape($needle))
    $script:report += ("{0} [{1}]" -f $name, $(if ($ok) { "PASS" } else { "FAIL" }))
    if (-not $ok) { $script:failures++ }
    return $ok
}

function NativeLog {
    return (& adb -s $serial shell "run-as $PKG cat files/logs/events-native-0.jsonl")
}

function KotlinLog {
    return (& adb -s $serial shell "run-as $PKG cat files/logs/events-0.jsonl")
}

# JSONL files accumulate across app restarts: assertions work on the DELTA
# produced since each section start, never the whole file.
function NativeDelta {
    $log = (NativeLog) -join "`n"
    $start = $script:NativeMark
    $script:NativeMark = $log.Length
    if ($log.Length -le $start) { return "" }
    return $log.Substring($start)
}

function KotlinDelta {
    $log = (KotlinLog) -join "`n"
    $start = $script:KotlinMark
    $script:KotlinMark = $log.Length
    if ($log.Length -le $start) { return "" }
    return $log.Substring($start)
}

function Broadcast($action, $extras) {
    $cmd = "am broadcast -n $PKG$RCV -a $action"
    if ($extras) { $cmd += " $extras" }
    & adb -s $serial shell $cmd | Out-Null
    Start-Sleep -Seconds 2
}

function WakeDevice {
    & adb -s $serial shell input keyevent 224 | Out-Null
    & adb -s $serial shell wm dismiss-keyguard | Out-Null
}

function RunCmd($cmd) {
    WakeDevice
    # quote rule: single quotes around the value inside the adb shell string
    & adb -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd '$cmd'" | Out-Null
}

function LastWindowId {
    $log = (NativeLog) -join "`n"
    $m = [regex]::Matches($log, "toplevel_created[^`n]*win-[a-f0-9-]+")
    if ($m.Count -eq 0) { return $null }
    return ([regex]::Match($m[$m.Count - 1].Value, "win-[a-f0-9-]+")).Value
}

function CloseWindowById($wid) {
    if ($wid) {
        Broadcast "com.zkwz.spatialstudio.action.CLOSE_WINDOW" "--es window_id $wid"
        Start-Sleep -Seconds 15
    }
}

# ---------------------------------------------------------------- install
$apkPath = Join-Path $studio "app/build/outputs/apk/$($Configuration.ToLower())/app-$($Configuration.ToLower()).apk"
$prevEAP = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$installOut = (& adb -s $serial install -r $apkPath 2>&1 | Out-String)
$ErrorActionPreference = $prevEAP
if ($installOut -match "INSTALL_FAILED") {
    # signature mismatch (debug <-> release keystores): clean reinstall
    & adb -s $serial uninstall $PKG | Out-Null
    & adb -s $serial install $apkPath | Out-Null
}
& adb -s $serial shell am force-stop $PKG | Out-Null
WakeDevice
& adb -s $serial shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 | Out-Null
Start-Sleep -Seconds 8
$script:NativeMark = ((NativeLog) -join "`n").Length
$script:KotlinMark = ((KotlinLog) -join "`n").Length

if ($Configuration -eq "Release") {
    # release: no debug broadcast entry points; static assertions only
    $dumpsys = & adb -s $serial shell dumpsys package $PKG
    CheckAbsent "release has no RuntimeProbeReceiver" "RuntimeProbeReceiver" $dumpsys | Out-Null
    CheckAbsent "release not debuggable" "DEBUGGABLE" $dumpsys | Out-Null
    $report | Set-Content (Join-Path $outDir "report.txt")
    Write-Host ($report -join "`n")
    if ($failures -gt 0) { Write-Error "smoke FAILED ($failures)" }
    Write-Host "ALL PASS"
    exit 0
}

# ------------------------------------------- rootfs precondition (debug)
# a fresh install wipes app data (signature conflict uninstall): make sure
# the rootfs is READY before driving the compositor sections
$rootfsState = ""
$rlog = (KotlinLog) -join "`n"
if ($rlog -match '"rootfs_state"[^}]*"state":"READY"') {
    $rootfsState = "READY"
}
if ($rootfsState -ne "READY") {
    Broadcast "com.zkwz.spatialstudio.action.INSTALL_ROOTFS" $null
    for ($i = 0; $i -lt 40; $i++) {
        Start-Sleep -Seconds 5
        $klog = (KotlinLog) -join "`n"
        if ($klog -match '"rootfs_state"[^}]*"state":"READY"') { $rootfsState = "READY"; break }
        if ($klog -match '"rootfs_state"[^}]*"state":"FAILED"') { break }
    }
}
# the test client is staged host-side, not by the rootfs install
Broadcast "com.zkwz.spatialstudio.action.STAGE_CLIENT" $null
Start-Sleep -Seconds 5
$script:NativeMark = ((NativeLog) -join "`n").Length
$script:KotlinMark = ((KotlinLog) -join "`n").Length
CheckContains "rootfs precondition READY" '"state":"READY"' (KotlinLog) | Out-Null

# ------------------------------------------------------------- compositor
& adb -s $serial logcat -c
Broadcast "com.zkwz.spatialstudio.action.COMPOSITOR_START" $null
Start-Sleep -Seconds 10
$nlog = NativeDelta
CheckContains "compositor_socket_bound" "compositor_socket_bound" $nlog | Out-Null
CheckContains "egl_init" "egl_init" $nlog | Out-Null
CheckContains "egl_init Adreno renderer" "Adreno (TM) 8" $nlog | Out-Null

# ----------------------------------------------------------------- session
Broadcast "com.zkwz.spatialstudio.action.START_SESSION" $null
Start-Sleep -Seconds 6
$klog = KotlinDelta
CheckContains "session_state RUNNING" '"state":"RUNNING"' $klog | Out-Null

# -------------------------------------------------------------- input
# runs FIRST: the solid window is the only one open, so adb input events
# deterministically land on it (PICO window focus churn otherwise flakes this)
RunCmd "WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-shm-client solid"
Start-Sleep -Seconds 15
& adb -s $serial shell input keyevent 29 | Out-Null
Start-Sleep -Seconds 2
& adb -s $serial shell input tap 960 540 | Out-Null
Start-Sleep -Seconds 5
$nlog = NativeDelta
CheckContains "input_event kind=key" '"kind":"key"' $nlog | Out-Null
CheckContains "input_event kind=pointer" '"kind":"pointer"' $nlog | Out-Null
CloseWindowById (LastWindowId)

# ---------------------------------------------------- checker first frame
RunCmd "WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-shm-client checker"
Start-Sleep -Seconds 18
$checkerWid = LastWindowId
Broadcast "com.zkwz.spatialstudio.action.READBACK" "--es window_id $checkerWid"
Start-Sleep -Seconds 3
$nlog = NativeDelta
CheckContains "checker toplevel_created" "toplevel_created" $nlog | Out-Null
CheckContains "checker toplevel_mapped" "toplevel_mapped" $nlog | Out-Null
# orientation: full-window draw + vertical flip => (0,0) probe = B color
CheckContains "checker orientation probe" "240, 224, 208, 255" $nlog | Out-Null
CloseWindowById $checkerWid
$nlog = NativeDelta
CheckContains "host close converges" "toplevel_closed" $nlog | Out-Null

# ---------------------------------------------------------- solid hash
RunCmd "WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-shm-client solid"
Start-Sleep -Seconds 18
$solidWid = LastWindowId
Broadcast "com.zkwz.spatialstudio.action.READBACK" "--es window_id $solidWid"
Start-Sleep -Seconds 3
$nlog = NativeDelta
# full-frame solid byte-exact hash (host-side precomputed reference)
CheckContains "solid readback hash exact" "17802141219270220581" $nlog | Out-Null
CloseWindowById $solidWid

# -------------------------------------------------------------- foot
# foot needs the pacman provision (minutes); the smoke drives it only when
# the rootfs already has it (provision flow verified separately on device)
$footCheck = (& adb -s $serial shell "run-as $PKG ls files/linux/*/rootfs/usr/bin/foot 2>/dev/null") -join "`n"
if ($footCheck -match "foot") {
    # fresh session so the guest registry has no stale foot launch entry
    Broadcast "com.zkwz.spatialstudio.action.STOP_SESSION" $null
    Start-Sleep -Seconds 6
    Broadcast "com.zkwz.spatialstudio.action.START_SESSION" $null
    Start-Sleep -Seconds 6
    $klog = KotlinDelta
    CheckContains "session_state RUNNING again" '"state":"RUNNING"' $klog | Out-Null
    Broadcast "com.zkwz.spatialstudio.action.LAUNCH_TERMINAL" $null
    Start-Sleep -Seconds 20
    $nlog = NativeDelta
    CheckContains "foot toplevel_created" "toplevel_created" $nlog | Out-Null
    $psFoot = & adb -s $serial shell "ps -A | grep foot"
    CheckContains "foot process alive" "foot" $psFoot | Out-Null
} else {
    $script:report += "foot section [SKIP: not provisioned; verified separately on device]"
}

# ------------------------------------------------- 100x open/close loop
# standalone by default (skip in smoke; run scripts/loop100.sh separately)
$loopScript = Join-Path $PSScriptRoot "loop100.sh"
if ($LoopCount -gt 0 -and (Test-Path $loopScript)) {
    $gitBash = "D:\WorkTools\Development\Git\bin\bash.exe"
    $loopOut = & $gitBash $loopScript $LoopCount 2>&1
    $loopText = $loopOut -join "`n"
    CheckContains "loop iterations sampled" "iter $LoopCount" $loopText | Out-Null
    CheckContains "loop no orphan clients" "clients=0" $loopText | Out-Null
    CheckContains "loop fd stable" "final: clients=0" $loopText | Out-Null
} elseif ($LoopCount -gt 0) {
    $script:report += "100x loop script missing [SKIP]"
} else {
    $script:report += "100x loop standalone [SKIP by default]"
}

# ---------------------------------------------------------------- report
$report | Set-Content (Join-Path $outDir "report.txt")
Write-Host ($report -join "`n")
if ($failures -gt 0) {
    Write-Host "smoke FAILED ($failures failures) - report: $outDir/report.txt"
    exit 1
}
Write-Host "ALL PASS"
exit 0
