# smoke-phase5.ps1 - Phase 5 spatial multi-window smoke (G5 matrix)
# Usage: .\smoke-phase5.ps1 [-Configuration Debug|Release] [-Quick] [-LoopCount N]
# 时长预算（scripts/AGENTS.md「smoke 时长预算与分层」）：
#   install 60s / orient 30s / multi 45s / two-proc 45s / parent 45s /
#   popup 55s / subsurface 45s / visibility 40s / cap 35s / loop(N=10) 40s
#   合计 ≈ 7.5 min（-Quick 把渲染驻留减半）；LoopCount 默认 10，Gate 全量 100 单跑。
# 断言约定：只用 logcat INFO+；JSONL 段内增量（sentinel）；事件顺序按真机实测。
# 真机实测事实（2026-08-16 本阶段验证，勿回退）：
#   - 该设备显示管线对 GL framebuffer 垂直翻转：orient 探针 readback
#     hash=12731708847954479909、pixel_00=[0,0,255,255]（buffer 底行为
#     readback 首行）即正确朝向；headset 目视四象限 左上红=正确。
#   - subsurface 探针 z-order：pixel_overlap(物理200,200)=[255,255,0,255]（黄=sub1 在上）。
#   - popup 流程：probe 必须先 ack 后 commit（smithay 先发 xdg_popup.configure）；
#     INPUT_INJECT 必须 motion 先行（按键事件不带坐标，dismiss 用 last_pointer）。
#     静态 popup 只出一帧：configure 后不要 Reset-NativeDelta 再等 frame_presented。
#     元素顺序必须 popup 在前，否则 hash 停在裸 orient（全屏 toplevel 盖住 popup）。
#   - visibility pin（SET_VISIBILITY 走 nativePinVisibility）：PICO 容器状态
#     观察器会持续上报真实状态，未 pin 的调试覆盖会被立即纠正。
#   - 窗口上限：SET_MAX_WINDOWS 1 + multi 探针 = 1 toplevel_created +
#     1 window_rejected（warn, reason=window_cap_reached）。

param(
    [string]$Configuration = "Debug",
    [switch]$Quick,
    [int]$LoopCount = 10
)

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
$outDir = Join-Path $repo "tmp/smoke-phase5-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$report = @()
$failures = 0
$serial = (& adb devices | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] } | Select-Object -First 1)
if (-not $serial) { Write-Error "no device" }
$PKG = "com.zkwz.spatialstudio"
$RCV = "/.supervisor.RuntimeProbeReceiver"

# 渲染驻留档：Quick 减半
$launchDwell = if ($Quick) { 6 } else { 12 }
$readbackDwell = if ($Quick) { 4 } else { 6 }

# 设备实测的确定性常量
$ORIENT_HASH = "12731708847954479909"
$ORIENT_PIXEL00 = '"pixel_00":"Some([0, 0, 255, 255])"'
$SUB_OVERLAP = '"pixel_overlap":"Some([255, 255, 0, 255])"'

function CheckContains($name, $needle, $haystack) {
    $ok = ($haystack -match [regex]::Escape($needle))
    if ($ok) { $script:report += "$name [PASS]" } else { $script:report += "$name [FAIL]"; $script:failures++ }
    return $ok
}
function CheckAbsent($name, $needle, $haystack) {
    $ok = -not ($haystack -match [regex]::Escape($needle))
    if ($ok) { $script:report += "$name [PASS]" } else { $script:report += "$name [FAIL]"; $script:failures++ }
    return $ok
}
function CheckMatches($name, $pattern, $haystack) {
    $ok = ($haystack -match $pattern)
    if ($ok) { $script:report += "$name [PASS]" } else { $script:report += "$name [FAIL]"; $script:failures++ }
    return $ok
}
function NativeLog {
    # Newest two segments only. Concatenating yesterday's rotated 4MiB×N
    # files (~20MB) makes adb/PowerShell truncate, so FrameCount freezes and
    # Readback matches stale hashes (popup 2-fail root cause this run).
    return (& adb -s $serial shell "run-as $PKG sh -c 'cat files/logs/events-native-1.jsonl files/logs/events-native-0.jsonl 2>/dev/null'")
}
function KotlinLog {
    return (& adb -s $serial shell "run-as $PKG sh -c 'cat files/logs/events-1.jsonl files/logs/events-0.jsonl 2>/dev/null'")
}
function NativeLogNewest {
    return (& adb -s $serial shell "run-as $PKG sh -c 'cat files/logs/events-native-0.jsonl 2>/dev/null'")
}
function KotlinLogNewest {
    return (& adb -s $serial shell "run-as $PKG sh -c 'cat files/logs/events-0.jsonl 2>/dev/null'")
}
function LastLine($text) {
    $lines = $text -split "`n"
    return $lines[$lines.Count - 1]
}
function NativeDelta {
    $log = (NativeLog) -join "`n"
    $sentinel = $script:NativeSentinel
    if (-not $sentinel) { return $log }
    $idx = $log.LastIndexOf($sentinel)
    # Rotation drops the sentinel. Full-history fallback made WaitNative
    # match a dead window's toplevel_created (33/36 FAIL root cause).
    # Newest segment is the post-rotation delta.
    if ($idx -lt 0) { return ((NativeLogNewest) -join "`n") }
    return $log.Substring($idx + $sentinel.Length)
}
function KotlinDelta {
    $log = (KotlinLog) -join "`n"
    $sentinel = $script:KotlinSentinel
    if (-not $sentinel) { return $log }
    $idx = $log.LastIndexOf($sentinel)
    if ($idx -lt 0) { return ((KotlinLogNewest) -join "`n") }
    return $log.Substring($idx + $sentinel.Length)
}
function Reset-NativeDelta { $script:NativeSentinel = LastLine ((NativeLog) -join "`n") }
function Reset-KotlinDelta { $script:KotlinSentinel = LastLine ((KotlinLog) -join "`n") }

function Broadcast($action, $extras) {
    $cmd = "am broadcast -n $PKG$RCV -a $action"
    if ($extras) { $cmd = "$cmd $extras" }
    $null = & adb -s $serial shell $cmd
    Start-Sleep -Seconds 2
}

function RunCmd($cmd) {
    & adb -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd '$cmd'" | Out-Null
}

function InjectInput($wid, $kind, $x, $y, $button) {
    $cmd = "am broadcast -n $PKG/.windowhost.DevProbeReceiver -a com.zkwz.spatialstudio.action.INPUT_INJECT --es window_id $wid --ei kind $kind --ef x $x --ef y $y"
    if ($button) { $cmd = "$cmd --ei button $button" }
    $null = & adb -s $serial shell $cmd
    Start-Sleep -Seconds 1
}

function Readback($wid) {
    $script:ReadbackHash = $null
    $script:ReadbackLine = $null
    Broadcast "com.zkwz.spatialstudio.action.READBACK" "--es window_id $wid"
    $deadline = (Get-Date).AddSeconds($readbackDwell + 8)
    while ((Get-Date) -lt $deadline) {
        $log = (NativeLog) -join "`n"
        # 仅匹配目标窗口的 hash 事件（历史事件可能来自其它窗口）
        $pat = '"event":"frame_readback_hash"[^}]*"hash":([0-9]+)[^}]*"window_id":"' + [regex]::Escape($wid) + '"'
        $m = [regex]::Matches($log, $pat)
        if ($m.Count -gt 0) {
            $last = $m[$m.Count - 1]
            $script:ReadbackHash = $last.Groups[1].Value
            # pixel fields live after the hash key
            $idx = $log.LastIndexOf('"hash":' + $script:ReadbackHash)
            $script:ReadbackLine = $log.Substring($idx)
            return $true
        }
        Start-Sleep -Seconds 1
    }
    $script:report += "readback hash for $wid [FAIL]"
    $script:failures++
    return $false
}

function WaitNative($pattern, $timeoutSec) {
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        $delta = NativeDelta
        if ($delta -match $pattern) { return $true }
        Start-Sleep -Seconds 1
    }
    return $false
}

function WindowIdsInDelta($text) {
    return [regex]::Matches($text, '"window_id":"(win-[a-f0-9-]+)"') | ForEach-Object { $_.Groups[1].Value }
}

function FrameCount {
    $log = (NativeLogNewest) -join "`n"
    return ([regex]::Matches($log, '"event":"frame_presented"')).Count
}

function LaunchProbe($mode) {
    # probe 启动必须轮询 guest_cmd_launch（单飞拒发无事件 → 超时即失败）。
    # 上一个探针进程的退出有 ~1s 滞后：RUN_CMD 重试吸收单飞竞争。
    $sentinel = LastLine ((KotlinLog) -join "`n")
    for ($attempt = 0; $attempt -lt 3; $attempt++) {
        RunCmd "WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-window-probe $mode"
        $deadline = (Get-Date).AddSeconds($launchDwell + 8)
        while ((Get-Date) -lt $deadline) {
            $log = (KotlinLog) -join "`n"
            $idx = if ($sentinel) { $log.LastIndexOf($sentinel) } else { 0 }
            if ($idx -lt 0) { $idx = 0 } else { $idx += $sentinel.Length }
            $delta = $log.Substring($idx)
            if ($delta -match '"event":"guest_cmd_launch"') {
                if (WaitNative 'toplevel_created' $launchDwell) { return $true }
                break
            }
            Start-Sleep -Seconds 1
        }
    }
    $script:report += "probe $mode launch [FAIL]"
    $script:failures++
    return $false
}

function Ensure-ProbeStaged {
    $probeHost = Join-Path $repo "SpatialStudio/app/build/nativeBinaries/arm64-v8a/guest-window-probe"
    if (-not (Test-Path $probeHost)) {
        throw "guest-window-probe missing; run ./scripts/build-linux.sh before the device smoke"
    }
    $versions = (& adb -s $serial shell "run-as $PKG ls files/linux") -split "`r`n" |
        ForEach-Object { $_.Trim() } | Where-Object { $_ -match "^[0-9]{8}" }
    $ver = $versions | Select-Object -Last 1
    & adb -s $serial push $probeHost /data/local/tmp/guest-window-probe | Out-Null
    $null = & adb -s $serial shell "run-as $PKG cp /data/local/tmp/guest-window-probe files/linux/$ver/rootfs/usr/local/bin/guest-window-probe && run-as $PKG chmod 755 files/linux/$ver/rootfs/usr/local/bin/guest-window-probe"
}

function CloseAndConverge($wid, $expectGuest, $timeoutSec) {
    # 多窗同时关闭时事件可能落在哨兵之前：按 window_id 匹配全日志
    if (-not $wid) { return $false }
    Broadcast "com.zkwz.spatialstudio.action.CLOSE_WINDOW" "--es window_id $wid"
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    $closed = $false
    while ((Get-Date) -lt $deadline) {
        $log = (NativeLog) -join "`n"
        if ($log -match ('"event":"toplevel_closed"[^}]*"window_id":"' + [regex]::Escape($wid) + '"')) {
            $closed = $true
            break
        }
        Start-Sleep -Seconds 1
    }
    if (-not $closed) { return $false }
    $convDeadline = (Get-Date).AddSeconds(10)
    while ((Get-Date) -lt $convDeadline) {
        $log = (NativeLog) -join "`n"
        if ($log -match ('"event":"close_ticket_closed"[^}]*"window_id":"' + [regex]::Escape($wid) + '"')) {
            # RUN_CMD 单飞：guest 进程退出约 1s 滞后，下一发 LaunchProbe 会被拒。
            Start-Sleep -Seconds 1
            return $true
        }
        Start-Sleep -Seconds 1
    }
    return $false
}

# ---------------------------------------------------------------- install
$apkPath = Join-Path $studio "app/build/outputs/apk/$($Configuration.ToLower())/app-$($Configuration.ToLower()).apk"
$prevEAP = $ErrorActionPreference
$ErrorActionPreference = "Continue"
$installOut = (& adb -s $serial install -r $apkPath 2>&1 | Out-String)
$ErrorActionPreference = $prevEAP
if ($installOut -match "INSTALL_FAILED") {
    & adb -s $serial uninstall $PKG | Out-Null
    & adb -s $serial install $apkPath | Out-Null
}
& adb -s $serial shell am force-stop $PKG | Out-Null
& adb -s $serial shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 | Out-Null
Start-Sleep -Seconds 8
Reset-NativeDelta
Reset-KotlinDelta

if ($Configuration -eq "Release") {
    $dumpsys = & adb -s $serial shell dumpsys package $PKG
    CheckAbsent "release no RuntimeProbeReceiver" "RuntimeProbeReceiver" $dumpsys | Out-Null
    CheckAbsent "release no DevProbeReceiver" "DevProbeReceiver" $dumpsys | Out-Null
    CheckAbsent "release not debuggable" "DEBUGGABLE" $dumpsys | Out-Null
    $report | Set-Content (Join-Path $outDir "report.txt")
    Write-Host ($report -join "`n")
    if ($failures -gt 0) { Write-Error "smoke FAILED ($failures)" }
    Write-Host "ALL PASS"
    exit 0
}

SectionEnd
SectionStart "bootstrap"
# ------------------------------------------------------------- bootstrap
# rootfs READY + compositor + session; probe binary staged into the guest
$rootfsState = ""
$rlog = (KotlinLog) -join "`n"
if ($rlog -match '"rootfs_state"[^}]*"state":"READY"') { $rootfsState = "READY" }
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
& adb -s $serial logcat -c
Broadcast "com.zkwz.spatialstudio.action.COMPOSITOR_START" $null
Start-Sleep -Seconds 10
$nlog = NativeDelta
CheckContains "compositor_socket_bound" "compositor_socket_bound" $nlog | Out-Null
CheckContains "egl_init" "egl_init" $nlog | Out-Null
Broadcast "com.zkwz.spatialstudio.action.START_SESSION" $null
Start-Sleep -Seconds 8
# Session start restages guest-bin from APK assets; push the host-built
# probe AFTER that so smoke picks up local probe fixes without a full APK.
Ensure-ProbeStaged
Broadcast "com.zkwz.spatialstudio.action.SET_MAX_WINDOWS" "--ei max 8"
Reset-NativeDelta
Reset-KotlinDelta

SectionEnd
SectionStart "orient"
# ---------------------------------------------------------------- orient
# 方向门：非对称四象限（左上红/右上绿/左下蓝/右下白）。
# 该设备显示管线垂直翻转 → 正确朝向的 readback 首行 = buffer 底行：
# pixel_00 = 蓝，hash = 12731708847954479909（真机实测值）。
Reset-NativeDelta
if (LaunchProbe "orient") {
    $wid = (WindowIdsInDelta (NativeDelta) | Select-Object -First 1)
    Start-Sleep -Seconds 3
    if (Readback $wid) {
        CheckContains "orient readback hash" "`"hash`":$ORIENT_HASH" $script:ReadbackLine | Out-Null
        CheckContains "orient pixel_00 buffer bottom row" $ORIENT_PIXEL00 $script:ReadbackLine | Out-Null
    }
    $null = CloseAndConverge $wid $true 10
} else {
    $script:report += "orient probe launch [FAIL]"; $script:failures++
}

SectionEnd
SectionStart "multi"
# ---------------------------------------------------------------- multi
# 单进程双 toplevel：2 容器 + 独立渲染 + 双窗收敛
Reset-NativeDelta
Reset-KotlinDelta
if (LaunchProbe "multi") {
    Start-Sleep -Seconds 2
    $delta = NativeDelta
    CheckMatches "multi two toplevels created" '(?s)"event":"toplevel_created".*"event":"toplevel_created"' $delta | Out-Null
    CheckMatches "multi both mapped" '(?s)"event":"toplevel_mapped".*"event":"toplevel_mapped"' $delta | Out-Null
    $kdelta = KotlinDelta
    $k = [regex]::Matches($kdelta, '"event":"container_open_request"')
    if ($k.Count -ge 2) { $script:report += "multi two containers opened [PASS]" }
    else { $script:report += "multi two containers opened [FAIL]"; $script:failures++ }
    CheckMatches "multi window titles (probe-win-a)" '"event":"window_title".*"title":"probe-win-a"' $kdelta | Out-Null
    CheckMatches "multi window titles (probe-win-b)" '"event":"window_title".*"title":"probe-win-b"' $kdelta | Out-Null
    $wins = WindowIdsInDelta $delta | Select-Object -Unique
    $allConverged = $true
    foreach ($w in $wins) {
        if (-not (CloseAndConverge $w $true 10)) { $allConverged = $false }
    }
    if ($allConverged -and (([regex]::Matches((NativeDelta), '"event":"close_ticket_closed"')).Count -ge 2)) {
        $script:report += "multi both close tickets converge [PASS]"
    } else { $script:report += "multi both close tickets converge [FAIL]"; $script:failures++ }
    CheckAbsent "multi no escalation" '"stage":"term_sent"' (NativeDelta) | Out-Null
} else {
    $script:report += "multi probe launch [FAIL]"; $script:failures++
}

SectionEnd
SectionStart "two-proc"
# 两个进程各一窗：RUN_CMD 探针 + GPU_PROBE vk anim（不同启动通道，可并存）；关前者，后者继续出帧
Reset-NativeDelta
if (LaunchProbe "orient") {
    $w1 = (WindowIdsInDelta (NativeDelta) | Select-Object -First 1)
    Reset-NativeDelta
    Broadcast "com.zkwz.spatialstudio.action.GPU_PROBE" "--es probe vk --es mode anim"
    Start-Sleep -Seconds 8
    $w2 = (WindowIdsInDelta (NativeDelta) | Select-Object -First 1)
    if ($w2 -and $w2 -ne $w1) {
        # Headset-off: observer reports Hidden and stops pacing. Pin the
        # GPU window focused so isolation is measured against a live L1 client.
        Broadcast "com.zkwz.spatialstudio.action.SET_VISIBILITY" "--es window_id $w2 --ei level 2"
        Start-Sleep -Seconds 2
        Reset-NativeDelta
        $null = CloseAndConverge $w1 $true 10
        $after = NativeDelta
        $closedCount = [regex]::Matches($after, '"event":"toplevel_closed"').Count
        if ($closedCount -eq 1) { $script:report += "two-proc isolation (only first window closed) [PASS]" }
        else { $script:report += "two-proc isolation (only first window closed) [FAIL]"; $script:failures++ }
        Start-Sleep -Seconds 2
        CheckMatches "two-proc second window keeps frames" 'frame_presented[^}]*L1' (NativeDelta) | Out-Null
        $null = CloseAndConverge $w2 $true 10
    } else {
        $script:report += "two-proc second process window [FAIL]"; $script:failures++
    }
} else {
    $script:report += "two-proc first probe launch [FAIL]"; $script:failures++
}

SectionEnd
SectionStart "parent"
# ---------------------------------------------------------------- parent
# dialog: set_parent + title；关父 → 级联（子以 Guest 发起收敛，无 escalation）
Reset-NativeDelta
Reset-KotlinDelta
if (LaunchProbe "parent") {
    Start-Sleep -Seconds 2
    $delta = NativeDelta
    CheckMatches "parent both toplevels created" '(?s)"event":"toplevel_created".*"event":"toplevel_created"' $delta | Out-Null
    $wins = WindowIdsInDelta $delta | Select-Object -Unique
    $parentWin = $wins | Select-Object -First 1
    $kdelta = KotlinDelta
    CheckMatches "parent window_parent upcall" ("`"event`":`"window_parent`"[^}]*`"parentId`":`"$parentWin`"") $kdelta | Out-Null
    if (CloseAndConverge $parentWin $true 10) {
        $after = NativeDelta
        $closed = [regex]::Matches($after, '"event":"toplevel_closed"').Count
        if ($closed -ge 2) { $script:report += "parent cascade closes both windows [PASS]" }
        else { $script:report += "parent cascade closes both windows [FAIL]"; $script:failures++ }
        $tickets = [regex]::Matches($after, '"event":"close_ticket_closed"').Count
        if ($tickets -ge 2) { $script:report += "parent cascade both tickets converge [PASS]" }
        else { $script:report += "parent cascade both tickets converge [FAIL]"; $script:failures++ }
    } else { $script:report += "parent close convergence [FAIL]"; $script:failures++ }
    CheckAbsent "parent no escalation" '"stage":"term_sent"' (NativeDelta) | Out-Null
} else {
    $script:report += "parent probe launch [FAIL]"; $script:failures++
}

SectionEnd
SectionStart "popup"
# ---------------------------------------------------------------- popup
# popup: motion+press(100,100) -> grab + 渲染；press(900,900) -> 外点 dismiss
Reset-NativeDelta
if (LaunchProbe "popup") {
    $wid = (WindowIdsInDelta (NativeDelta) | Select-Object -First 1)
    Start-Sleep -Seconds 2
    InjectInput $wid 0 100 100 $null   # motion first: press carries no coords
    InjectInput $wid 1 100 100 272
    # Static popup presents once. Do NOT Reset-NativeDelta after configure:
    # that dropped the only frame_presented (popup_configured → frame 3ms later)
    # and the 8s wait then timed out on a window that had already gone idle.
    Start-Sleep -Seconds 3
    CheckMatches "popup configured" '"event":"popup_configured"' (NativeDelta) | Out-Null
    $popupDelta = NativeDelta
    if ($popupDelta -match '"event":"frame_presented"') { $script:report += "popup commit rendered [PASS]" }
    else { $script:report += "popup commit rendered [FAIL]"; $script:failures++ }
    if (Readback $wid) {
        if ($script:ReadbackHash -ne $ORIENT_HASH) { $script:report += "popup rendered (hash differs) [PASS]" }
        else { $script:report += "popup rendered (hash differs) [FAIL]"; $script:failures++ }
    }
    # outside press dismisses
    InjectInput $wid 0 900 900 $null
    InjectInput $wid 1 900 900 272
    Start-Sleep -Seconds 4
    CheckMatches "popup dismissed outside press" '"event":"popup_dismissed"[^}]*"reason":"outside_press"' (NativeDelta) | Out-Null
    if (Readback $wid) {
        if ($script:ReadbackHash -eq $ORIENT_HASH) { $script:report += "popup dismissed (base restored) [PASS]" }
        else { $script:report += "popup dismissed (base restored) [FAIL]"; $script:failures++ }
    }
    $null = CloseAndConverge $wid $true 10
} else {
    $script:report += "popup probe launch [FAIL]"; $script:failures++
}

SectionEnd
SectionStart "subsurface"
# ---------------------------------------------------------------- subsurface
# sub1(黄 200x200@50,50) 在 sub2(青 300x300@150,150) 之上 + sub2 damage 动画
Reset-NativeDelta
$framesBefore = FrameCount
if (LaunchProbe "subsurface") {
    Start-Sleep -Seconds 4
    $wid = (WindowIdsInDelta (NativeDelta) | Select-Object -First 1)
    $framesAnim = FrameCount
    if ($framesAnim -gt $framesBefore + 5) { $script:report += "subsurface anim frames flowing [PASS]" }
    else { $script:report += "subsurface anim frames flowing [FAIL]"; $script:failures++ }
    if (Readback $wid) {
        CheckContains "subsurface z-order sub1 above sub2" $SUB_OVERLAP $script:ReadbackLine | Out-Null
    }
    $null = CloseAndConverge $wid $true 10
} else {
    $script:report += "subsurface probe launch [FAIL]"; $script:failures++
}

SectionEnd
SectionStart "visibility"
# ---------------------------------------------------------------- visibility
# visibility pin 0 -> 出帧停摆；unpin -> 恢复
Reset-NativeDelta
$framesBefore = FrameCount
if (LaunchProbe "subsurface") {
    Start-Sleep -Seconds 3
    $wid = (WindowIdsInDelta (NativeDelta) | Select-Object -First 1)
    # Force presenting first: without a sighted headset the observer reports
    # Hidden, so unpin would restore Hidden and the resume assertion flakes.
    Broadcast "com.zkwz.spatialstudio.action.SET_VISIBILITY" "--es window_id $wid --ei level 2"
    Start-Sleep -Seconds 2
    Broadcast "com.zkwz.spatialstudio.action.SET_VISIBILITY" "--es window_id $wid --ei level 0"
    Start-Sleep -Seconds 2
    CheckMatches "visibility pin event" '"event":"window_visibility_pin"[^}]*"visibility_level":0' (NativeDelta) | Out-Null
    $framesPinned = FrameCount
    Start-Sleep -Seconds 2
    $framesAfter = FrameCount
    if (($framesAfter - $framesPinned) -le 2) { $script:report += "hidden window frame stall [PASS]" }
    else { $script:report += "hidden window frame stall [FAIL]"; $script:failures++ }
    Broadcast "com.zkwz.spatialstudio.action.UNPIN_VISIBILITY" "--es window_id $wid"
    Broadcast "com.zkwz.spatialstudio.action.SET_VISIBILITY" "--es window_id $wid --ei level 2"
    Start-Sleep -Seconds 4
    $framesResumed = FrameCount
    if (($framesResumed - $framesAfter) -ge 8) { $script:report += "unpin resumes frames [PASS]" }
    else { $script:report += "unpin resumes frames [FAIL]"; $script:failures++ }
    $null = CloseAndConverge $wid $true 10
} else {
    $script:report += "visibility probe launch [FAIL]"; $script:failures++
}

SectionEnd
SectionStart "cap"
# ---------------------------------------------------------------- cap
# 窗口上限：cap=1 + multi = 1 接受 + 1 拒绝；恢复 cap=8
Reset-NativeDelta
Broadcast "com.zkwz.spatialstudio.action.SET_MAX_WINDOWS" "--ei max 1"
if (LaunchProbe "multi") {
    Start-Sleep -Seconds 2
    $delta = NativeDelta
    $created = [regex]::Matches($delta, '"event":"toplevel_created"').Count
    if ($created -eq 1) { $script:report += "cap accepts exactly one toplevel [PASS]" }
    else { $script:report += "cap accepts exactly one toplevel [FAIL]"; $script:failures++ }
    CheckMatches "cap rejects second toplevel" '"event":"window_rejected"[^}]*"reason":"window_cap_reached"' $delta | Out-Null
    $wid = (WindowIdsInDelta $delta | Select-Object -First 1)
    $null = CloseAndConverge $wid $true 10
} else {
    $script:report += "cap multi probe launch [FAIL]"; $script:failures++
}
Broadcast "com.zkwz.spatialstudio.action.SET_MAX_WINDOWS" "--ei max 8"

SectionEnd
SectionStart "loop"
# ---------------------------------------------------------------- loop
# multi 开闭循环（默认 10，Gate 全量 -LoopCount 100）
$fdSample = $null
$appPid = (& adb -s $serial shell pidof $PKG) -replace "`r|`n", ""
if ($appPid) {
    $fdSample = (& adb -s $serial shell "run-as $PKG sh -c 'ls /proc/$appPid/fd 2>/dev/null | wc -l'") -replace "`r|`n", ""
}
$loopOk = $true
for ($i = 0; $i -lt $LoopCount; $i++) {
    Reset-NativeDelta
    if (-not (LaunchProbe "multi")) { $loopOk = $false; break }
    Start-Sleep -Seconds 1
    $wins = WindowIdsInDelta (NativeDelta) | Select-Object -Unique
    foreach ($w in $wins) {
        if (-not (CloseAndConverge $w $true 10)) { $loopOk = $false }
    }
}
if ($loopOk) { $script:report += "loop $LoopCount open-close cycles converge [PASS]" }
else { $script:report += "loop $LoopCount open-close cycles converge [FAIL]"; $script:failures++ }
if ($fdSample -and $appPid) {
    $fdAfter = (& adb -s $serial shell "run-as $PKG sh -c 'ls /proc/$appPid/fd 2>/dev/null | wc -l'") -replace "`r|`n", ""
    $delta = [int]$fdAfter - [int]$fdSample
    if ($delta -le 60) { $script:report += "loop fd plateau (app +$delta) [PASS]" }
    else { $script:report += "loop fd plateau (app +$delta) [FAIL]"; $script:failures++ }
}

SectionEnd

$totalSec = [int]$totalStopwatch.Elapsed.TotalSeconds
$report | Set-Content (Join-Path $outDir "report.txt")
Write-Host ($report -join "`n")
foreach ($k in $script:sectionTimes.Keys) {
    Write-Host "section ${k}: $($script:sectionTimes[$k]) s"
}
Write-Host "TOTAL: $totalSec s ($([int]($totalSec / 60)) min)"
if ($failures -gt 0) { Write-Error "smoke FAILED ($failures)" }
Write-Host "ALL PASS"
exit 0
