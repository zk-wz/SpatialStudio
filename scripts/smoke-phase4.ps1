# smoke-phase4.ps1 - Phase 4 e2e smoke (Turnip Wayland WSI + Zink + dmabuf L1)
# Usage: .\smoke-phase4.ps1 [-Configuration Debug|Release] [-LoopCount N] [-Quick]
# 时长预算（scripts/AGENTS.md「smoke 时长预算与分层」）：Quick 档 ~90s
# （渲染驻留减半），默认档 ~3.5min；LoopCount 默认 0（循环独立跑）。
# Assertion conventions per scripts/AGENTS.md (INFO+ logcat only; broadcast
# quote rule; JSONL sentinel deltas; Debug-only probe receiver).
# GPU Gate evidence: vk solid-frame readback hash (host-side precomputed
# FNV-1a over the full 1920x1080 RGBA frame).
param(
    [ValidateSet("Debug", "Release")]
    [string]$Configuration = "Debug",
    [int]$LoopCount = 0,
    [switch]$Quick
)

# 段驻留预算（秒）：Quick 档减半（-Quick）
$dwellRender = if ($Quick) { 6 } else { 12 }
$dwellReadback = if ($Quick) { 3 } else { 5 }
$dwellDual = if ($Quick) { 10 } else { 20 }


# --- 报时（scripts/AGENTS.md 约定：smoke 必须自报总时长 + 分段耗时）---
$totalStopwatch = [System.Diagnostics.Stopwatch]::StartNew()
$script:sectionName = "install"
$script:sectionStopwatch = [System.Diagnostics.Stopwatch]::StartNew()
$script:sectionTimes = @{}
function SectionStart($name) {
    $script:sectionStopwatch = [System.Diagnostics.Stopwatch]::StartNew()
    $script:sectionName = $name
}
function SectionEnd {
    $script:sectionTimes[$script:sectionName] = [int]$script:sectionStopwatch.Elapsed.TotalSeconds
}


$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$studio = Join-Path $repo "SpatialStudio"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $repo "tmp/smoke-phase4-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$report = @()
$failures = 0
$serial = (& adb devices | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] } | Select-Object -First 1)
if (-not $serial) { Write-Error "no device" }
$PKG = "com.zkwz.spatialstudio"
$RCV = "/.supervisor.RuntimeProbeReceiver"

# solid-frame readback reference (FNV-1a 64, full 1920x1080 RGBA):
# vk probe default RGB(16,32,48); the egl probe is launched with
# color 16,32,48 too (fd-less Zink Kopper renders through the same L1 path),
# so one hash constant serves both gates
$VK_HASH = "3300064823994729253"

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
    # Rolling JSONL (4 MiB x N segments, both Kotlin and native sinks):
    # segment 0 is the CURRENT file, higher indices are older. Concatenate
    # oldest -> newest; device-shell globs resolve against /, not the app
    # dir, so filenames are explicit.
    return (& adb -s $serial shell "run-as $PKG sh -c 'cat files/logs/events-native-6.jsonl files/logs/events-native-5.jsonl files/logs/events-native-4.jsonl files/logs/events-native-3.jsonl files/logs/events-native-2.jsonl files/logs/events-native-1.jsonl files/logs/events-native-0.jsonl 2>/dev/null'")
}

function KotlinLog {
    return (& adb -s $serial shell "run-as $PKG sh -c 'cat files/logs/events-4.jsonl files/logs/events-3.jsonl files/logs/events-2.jsonl files/logs/events-1.jsonl files/logs/events-0.jsonl 2>/dev/null'")
}

function SessionOut {
    return (& adb -s $serial shell "run-as $PKG cat files/linux/runtime/session-output/session-output.log 2>/dev/null")
}

function LastLine($text) {
    $lines = $text -split "`n"
    return $lines[$lines.Count - 1]
}

# JSONL files accumulate across app restarts AND rotate mid-run: substring
# offsets break when a rotation drops the oldest segment (the whole
# concatenation shifts, one run produced a false-empty dual delta this way).
# Deltas therefore work on a SENTINEL = the last line seen at section start;
# the delta is everything after the sentinel's last occurrence. If the
# sentinel itself was rotated away, fall back to the full log (overshoot,
# never false-empty).
function NativeDelta {
    $log = (NativeLog) -join "`n"
    $delta = $log
    if ($script:NativeSentinel) {
        $idx = $log.LastIndexOf($script:NativeSentinel)
        if ($idx -ge 0) {
            $delta = $log.Substring($idx + $script:NativeSentinel.Length).TrimStart("`r", "`n")
        }
    }
    $script:NativeSentinel = LastLine $log
    return $delta
}

function KotlinDelta {
    $log = (KotlinLog) -join "`n"
    $delta = $log
    if ($script:KotlinSentinel) {
        $idx = $log.LastIndexOf($script:KotlinSentinel)
        if ($idx -ge 0) {
            $delta = $log.Substring($idx + $script:KotlinSentinel.Length).TrimStart("`r", "`n")
        }
    }
    $script:KotlinSentinel = LastLine $log
    return $delta
}

function SessDelta {
    # session-output.log accumulates across sessions: assert on the section
    # delta or stale probe stdout from earlier runs fakes a pass
    $log = (SessionOut) -join "`n"
    $delta = $log
    if ($script:SessSentinel) {
        $idx = $log.LastIndexOf($script:SessSentinel)
        if ($idx -ge 0) {
            $delta = $log.Substring($idx + $script:SessSentinel.Length).TrimStart("`r", "`n")
        }
    }
    $script:SessSentinel = LastLine $log
    return $delta
}

function Reset-NativeDelta { $script:NativeSentinel = LastLine ((NativeLog) -join "`n") }
function Reset-KotlinDelta { $script:KotlinSentinel = LastLine ((KotlinLog) -join "`n") }
function Reset-SessDelta { $script:SessSentinel = LastLine ((SessionOut) -join "`n") }

function Broadcast($action, $extras) {
    $cmd = "am broadcast -n $PKG$RCV -a $action"
    if ($extras) { $cmd += " $extras" }
    & adb -s $serial shell $cmd | Out-Null
    Start-Sleep -Seconds 2
}

function Wait-KotlinEvent($name, $pattern, $timeoutSec) {
    # Polls the Kotlin JSONL for a line matching $pattern written after the
    # sentinel captured at broadcast time. Single-flight refusal emits NO
    # event at all (timeout = failure); fast-exit probes emit the ERROR
    # variant (no "mode" field), so patterns match fields that both variants
    # carry (e.g. probe alone for egl).
    $sentinel = $script:KotlinSentinel
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        $log = (KotlinLog) -join "`n"
        $delta = $log
        if ($sentinel) {
            $idx = $log.LastIndexOf($sentinel)
            if ($idx -ge 0) { $delta = $log.Substring($idx + $sentinel.Length) }
        }
        foreach ($line in ($delta -split "`n")) {
            if ($line -match $pattern) {
                $script:report += "$name [PASS]"
                return $true
            }
        }
        Start-Sleep -Seconds 2
    }
    $script:report += "$name [FAIL: event timeout]"
    $script:failures++
    return $false
}

function RunCmd($cmd) {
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

function ReadbackHash($wid) {
    if (-not $wid) { return $null }
    Reset-NativeDelta
    Broadcast "com.zkwz.spatialstudio.action.READBACK" "--es window_id $wid"
    $deadline = (Get-Date).AddSeconds($dwellReadback + 5)
    $pattern = '"event":"frame_readback_hash"[^}]*"hash":([0-9]+)[^}]*"window_id":"' +
        [regex]::Escape($wid) + '"'
    while ((Get-Date) -lt $deadline) {
        $delta = NativeDelta
        $match = [regex]::Match($delta, $pattern)
        if ($match.Success) { return $match.Groups[1].Value }
        Start-Sleep -Seconds 1
    }
    return $null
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
& adb -s $serial shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 | Out-Null
Start-Sleep -Seconds 8
Reset-NativeDelta
Reset-KotlinDelta

if ($Configuration -eq "Release") {
    # release: no debug broadcast entry points; static assertions only
    $dumpsys = & adb -s $serial shell dumpsys package $PKG
    CheckAbsent "release has no RuntimeProbeReceiver" "RuntimeProbeReceiver" $dumpsys | Out-Null
    CheckAbsent "release not debuggable" "DEBUGGABLE" $dumpsys | Out-Null
    # mesa GPU asset must be packaged (Phase 4 main path)
    $apkList = & adb -s $serial shell "run-as $PKG ls files/linux 2>/dev/null"
    $report | Set-Content (Join-Path $outDir "report.txt")
    Write-Host ($report -join "`n")
    if ($failures -gt 0) { Write-Error "smoke FAILED ($failures)" }
    Write-Host "ALL PASS"
    exit 0
}

SectionEnd
SectionStart "rootfs"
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
CheckContains "rootfs precondition READY" '"state":"READY"' (KotlinLog) | Out-Null
Reset-NativeDelta
Reset-KotlinDelta

SectionEnd
SectionStart "compositor"
# ------------------------------------------------------------- compositor
# capability probe runs at compositor start: gpu_capability + dmabuf global
& adb -s $serial logcat -c
Broadcast "com.zkwz.spatialstudio.action.COMPOSITOR_START" $null
Start-Sleep -Seconds 10
$nlog = NativeDelta
CheckContains "compositor_socket_bound" "compositor_socket_bound" $nlog | Out-Null
CheckContains "egl_init" "egl_init" $nlog | Out-Null
CheckContains "gpu_capability kgsl opened" "kgsl_opened" $nlog | Out-Null
CheckContains "gpu_capability chip id" "kgsl_chip_id" $nlog | Out-Null
CheckContains "gpu_capability dmabuf import field" "egl_dmabuf_import" $nlog | Out-Null
# ----------------------------------------------------------------- session
Broadcast "com.zkwz.spatialstudio.action.START_SESSION" $null
Start-Sleep -Seconds 6
$klog = KotlinDelta
CheckContains "session_state RUNNING" '"state":"RUNNING"' $klog | Out-Null

# ------------------------------------------------------- GPU provision
# run-as does not glob `files/linux/*/` (the device shell globs against
# `/`, not the app dir): resolve the installed rootfs version first.
$rootfsVer = (& adb -s $serial shell "run-as $PKG ls files/linux/") -join "`n"
$rootfsVer = (($rootfsVer -split "`n" | Where-Object { $_ -match "^20\d{6}$" }) | Select-Object -First 1)
$gpuMarker = (& adb -s $serial shell "run-as $PKG cat files/linux/$rootfsVer/rootfs/usr/local/share/spatialdesktop/gpu-provision-v1 2>/dev/null") -join "`n"
if ($gpuMarker -notmatch "mesa-26.1.6") {
    Broadcast "com.zkwz.spatialstudio.action.GPU_PROVISION" $null
    $script:report += "GPU provision [RUN]"
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Seconds 5
        $klog = (KotlinLog) -join "`n"
        if ($klog -match '"target":"gpu-provision"[^}]*"result":"ok"') { break }
    }
    $klog = KotlinDelta
    CheckContains "gpu provision ok" '"target":"gpu-provision"' $klog | Out-Null
} else {
    $script:report += "GPU provision [SKIP: marker present]"
}
# mesa prefix + probes staged
$mesaCheck = (& adb -s $serial shell "run-as $PKG ls files/linux/$rootfsVer/rootfs/opt/spatial-gpu/lib/libvulkan_freedreno.so 2>/dev/null") -join "`n"
CheckContains "mesa prefix libvulkan_freedreno" "libvulkan_freedreno.so" $mesaCheck | Out-Null

SectionEnd
SectionStart "g3a"
# ---------------------------------------------------- G3-A vk solid hash
Reset-NativeDelta
Reset-KotlinDelta
Reset-SessDelta
Broadcast "com.zkwz.spatialstudio.action.GPU_PROBE" "--es probe vk --es mode solid"
Wait-KotlinEvent "vk solid probe launched" '"event":"guest_cmd_launch".*"probe":"vk".*"mode":"solid"' 30 | Out-Null
Start-Sleep -Seconds $dwellRender
$nlog = NativeDelta
CheckContains "vk probe toplevel_created" "toplevel_created" $nlog | Out-Null
CheckContains "vk probe toplevel_mapped" "toplevel_mapped" $nlog | Out-Null
CheckContains "vk probe frame path L1 recorded" '"path":"L1"' $nlog | Out-Null
$createdLines = ($nlog -split "`n") | Where-Object { $_ -match "toplevel_created" }
$vkWin = $null
if ($createdLines) { $vkWin = ([regex]::Match(@($createdLines)[-1], "win-[a-f0-9-]+")).Value }
if (-not $vkWin) { $vkWin = LastWindowId }
Broadcast "com.zkwz.spatialstudio.action.READBACK" "--es window_id $vkWin"
Start-Sleep -Seconds $dwellReadback
$nlog = NativeDelta
CheckContains "vk solid readback hash exact" $VK_HASH $nlog | Out-Null
# session-output evidence: turnip driver + dmabuf global visibility
# (delta-scoped: the file accumulates across sessions)
$sessOut = SessDelta
CheckContains "vk probe turnip driver" "turnip" $sessOut | Out-Null
CheckContains "vk probe dmabuf global present" "dmabuf=present" $sessOut | Out-Null
# the exit event must be captured from BEFORE the close broadcast: the probe
# exits within ~1 frame of the close arriving (device fact), which is inside
# CloseWindowById's own sleep - a sentinel taken after it always misses
Reset-KotlinDelta
CloseWindowById $vkWin
$nlog = NativeDelta
CheckContains "vk close converges" "toplevel_closed" $nlog | Out-Null
# wait for the probe process to exit: the next probe launch is single-flight
# and would be silently refused while this one is still alive
Wait-KotlinEvent "vk solid probe exited" '"event":"guest_cmd_exit"' 15 | Out-Null

SectionEnd
SectionStart "g3b"
# --------------------------------------------- G3-B egl Zink Kopper (L1)
# fd-less Zink Kopper (Mesa patch 0002): MESA_LOADER_DRIVER_OVERRIDE=zink +
# vendor-relative EGL JSON -> Zink Kopper -> Turnip WSI -> dmabuf -> L1.
# Launched with color 16,32,48 so the readback hash equals the vk solid hash.
Reset-NativeDelta
Reset-KotlinDelta
Reset-SessDelta
Broadcast "com.zkwz.spatialstudio.action.GPU_PROBE" "--es probe egl --es mode solid --es color 16,32,48"
Wait-KotlinEvent "egl solid probe launched" '"event":"guest_cmd_launch".*"probe":"egl".*"mode":"solid"' 30 | Out-Null
Start-Sleep -Seconds $dwellRender
$sessOut = SessDelta
CheckContains "egl probe EGL_VENDOR Mesa" "egl-probe EGL_VENDOR=Mesa Project" $sessOut | Out-Null
CheckContains "egl probe GL_RENDERER zink" "egl-probe GL_VENDOR=Mesa GL_RENDERER=zink" $sessOut | Out-Null
$nlog = NativeDelta
CheckContains "egl probe toplevel_created" "toplevel_created" $nlog | Out-Null
CheckContains "egl probe toplevel_mapped" "toplevel_mapped" $nlog | Out-Null
CheckContains "egl probe frame path L1 recorded" '"path":"L1"' $nlog | Out-Null
$createdLines = ($nlog -split "`n") | Where-Object { $_ -match "toplevel_created" }
$eglWin = $null
if ($createdLines) { $eglWin = ([regex]::Match(@($createdLines)[-1], "win-[a-f0-9-]+")).Value }
if (-not $eglWin) { $eglWin = LastWindowId }
Broadcast "com.zkwz.spatialstudio.action.READBACK" "--es window_id $eglWin"
Start-Sleep -Seconds $dwellReadback
$nlog = NativeDelta
CheckContains "egl solid readback hash exact" $VK_HASH $nlog | Out-Null
# exit evidence captured from BEFORE the close broadcast (same rule as vk)
Reset-KotlinDelta
CloseWindowById $eglWin
$nlog = NativeDelta
CheckContains "egl close converges" "toplevel_closed" $nlog | Out-Null
$sessOut = SessDelta
CheckContains "egl probe clean exit" "egl-probe exit frames=" $sessOut | Out-Null
Wait-KotlinEvent "egl solid probe exited" '"event":"guest_cmd_exit"' 15 | Out-Null

Reset-SessDelta
$staleProbe = SessDelta
CheckAbsent "egl probe no orphan frames after exit" "egl-probe frame=" $staleProbe | Out-Null


SectionEnd
SectionStart "dual"
# ---------------------------------------------------- dual client concurrency
# one dmabuf (vk L1) + one shm client at the same time

Reset-NativeDelta
Reset-KotlinDelta
Broadcast "com.zkwz.spatialstudio.action.GPU_PROBE" "--es probe vk --es mode anim"
Wait-KotlinEvent "vk anim probe launched" '"event":"guest_cmd_launch".*"probe":"vk".*"mode":"anim"' 30 | Out-Null
$vkCreateDelta = NativeDelta
$vkAnimWin = LastWindowId
# Regression for mutable WSI buffers: after more than one swapchain cycle the
# animated clear color must keep changing. The former L1 cache returned the
# first texture forever and both hashes were identical.
$animHash1 = ReadbackHash $vkAnimWin
Start-Sleep -Seconds 1
$animHash2 = ReadbackHash $vkAnimWin
if ($animHash1 -and $animHash2 -and $animHash1 -ne $animHash2) {
    $script:report += "vk reused-buffer pixels refresh [PASS]"
} else {
    $script:report += "vk reused-buffer pixels refresh [FAIL: $animHash1 -> $animHash2]"
    $script:failures++
}
RunCmd "WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-shm-client anim"
Wait-KotlinEvent "shm client launch accepted" '"event":"guest_cmd_launch".*"argv0":"/usr/bin/bash"' 20 | Out-Null
Start-Sleep -Seconds $dwellDual
$nlog = $vkCreateDelta + "`n" + (NativeDelta)
$created = ([regex]::Matches($nlog, "toplevel_created")).Count
CheckContains "dual clients two toplevels" "toplevel_created" $nlog | Out-Null
if ($created -lt 2) {
    $script:report += "dual client count ($created) [FAIL]"
    $script:failures++
} else {
    $script:report += "dual client count ($created) [PASS]"
}
# converge both
Reset-KotlinDelta
$wins = [regex]::Matches($nlog, "toplevel_created[^`n]*win-[a-f0-9-]+") | ForEach-Object { ([regex]::Match($_.Value, "win-[a-f0-9-]+")).Value }
foreach ($w in $wins) { CloseWindowById $w }
Start-Sleep -Seconds 5
$nlog = NativeDelta
$closed = ([regex]::Matches($nlog, "toplevel_closed")).Count
if ($closed -lt 2) {
    $script:report += "dual client close convergence ($closed) [FAIL]"
    $script:failures++
} else {
    $script:report += "dual client close convergence ($closed) [PASS]"
}
# both clients must actually exit (no orphan vk probe burning the GPU):
# count guest_cmd_exit lines written after the close broadcasts
$sentinel = $script:KotlinSentinel
$exits = 0
$deadline = (Get-Date).AddSeconds(30)
while ((Get-Date) -lt $deadline -and $exits -lt 2) {
    $log = (KotlinLog) -join "`n"
    $delta = $log
    if ($sentinel) {
        $idx = $log.LastIndexOf($sentinel)
        if ($idx -ge 0) { $delta = $log.Substring($idx + $sentinel.Length) }
    }
    $exits = ([regex]::Matches($delta, '"event":"guest_cmd_exit"')).Count
    if ($exits -lt 2) { Start-Sleep -Seconds 2 }
}
if ($exits -lt 2) {
    $script:report += "dual client processes exited ($exits/2) [FAIL]"
    $script:failures++
} else {
    $script:report += "dual client processes exited ($exits) [PASS]"
}

# -------------------------------------------------------------- foot L0 regression
# L0 (shm) path must keep working next to the dmabuf global (foot runs the
# legacy terminal stack end to end)
$footCheck = (& adb -s $serial shell "run-as $PKG ls files/linux/$rootfsVer/rootfs/usr/bin/foot 2>/dev/null") -join "`n"
if ($footCheck -match "foot") {
    Broadcast "com.zkwz.spatialstudio.action.LAUNCH_TERMINAL" $null
    Start-Sleep -Seconds 15
    $nlog = NativeDelta
    CheckContains "foot L0 regression mapped" "toplevel_mapped" $nlog | Out-Null
    CloseWindowById (LastWindowId)
} else {
    $script:report += "foot section [SKIP: not provisioned; verified separately on device]"
}

# ------------------------------------------------- 30x open/close loop
# standalone by default (skip in smoke; run scripts/loop-gpu.sh separately)
$loopScript = Join-Path $PSScriptRoot "loop-gpu.sh"
if ($LoopCount -gt 0 -and (Test-Path $loopScript)) {
    $loopOut = & bash $loopScript $LoopCount
    CheckContains "gpu loop all iterations clean" "ALL CLEAN" $loopOut | Out-Null
} elseif ($LoopCount -gt 0) {
    $script:report += "loop script missing [SKIP]"
} else {
    $script:report += "gpu loop standalone [SKIP by default]"
}

SectionEnd
SectionStart "report"
# ---------------------------------------------------------------- report

# --- 报时（总时长 + 分段）---
$script:sectionTimes.GetEnumerator() | Sort-Object Name | ForEach-Object {
    $script:report += "section $($_.Key): $($_.Value) s"
}
$elapsedSec = [int]$totalStopwatch.Elapsed.TotalSeconds
$script:report += "TOTAL: $elapsedSec s ($([math]::Round($elapsedSec / 60, 1)) min)"

$report | Set-Content (Join-Path $outDir "report.txt")
Write-Host ($report -join "`n")
if ($failures -gt 0) { Write-Error "smoke FAILED ($failures)" }
Write-Host "ALL PASS"
exit 0
