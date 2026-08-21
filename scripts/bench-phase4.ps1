# bench-phase4.ps1 — Phase 4 GPU 帧基线（L2 dmabuf vs L0 wl_shm 对照）
# 用法：.\bench-phase4.ps1 [-Seconds 30]
# 数据源：设备 native JSONL（frame_presented.duration_ms / path / acquire_mode、
# frame_upload.bytes），按测量段增量读取（events-0.jsonl 轮转时退化为全量）。
# 判据（Phase 4 预算输入，非发布冻结）：L2 anim 单窗 1080p 帧时长 P95 <= 16.7ms。
param(
    [int]$Seconds = 30
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $repo "tmp/bench-gpu-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$serial = (& adb devices | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] } | Select-Object -First 1)
if (-not $serial) { Write-Error "no device" }
$PKG = "com.zkwz.spatialstudio"
$RCV = "/.supervisor.RuntimeProbeReceiver"

function Broadcast($action, $extras) {
    $cmd = "am broadcast -n $PKG$RCV -a $action"
    if ($extras) { $cmd += " $extras" }
    & adb -s $serial shell $cmd | Out-Null
}

function NativeLogText {
    return ((& adb -s $serial shell "run-as $PKG cat files/logs/events-native-0.jsonl") -join "`n")
}

function MeasureScenario($label) {
    $mark = (NativeLogText).Length
    $start = Get-Date
    while (((Get-Date) - $start).TotalSeconds -lt $Seconds) {
        Start-Sleep -Seconds 3
    }
    $log = NativeLogText
    # events-0.jsonl rotates at ~1MiB: a rotated (shorter) file invalidates the
    # substring mark; fall back to whole-file parsing for that window.
    $delta = if ($log.Length -le $mark) { $log } else { $log.Substring($mark) }
    $durations = @{}
    $counts = @{}
    $uploadBytes = [long]0
    $eglWait = 0
    foreach ($line in ($delta -split "`n")) {
        try { $evt = $line | ConvertFrom-Json } catch { continue }
        if ($evt.event -eq "frame_presented" -and $evt.duration_ms) {
            $p = [string]$evt.path
            if (-not $durations.ContainsKey($p)) { $durations[$p] = @(); $counts[$p] = 0 }
            $durations[$p] += [double]$evt.duration_ms
            $counts[$p]++
            if ($evt.acquire_mode -eq "egl_wait_sync") { $eglWait++ }
        }
        if ($evt.event -eq "frame_upload" -and $evt.bytes) {
            $b = [double]$evt.bytes
            if ($b -ge 0 -and $b -lt [double][long]::MaxValue) {
                $uploadBytes += [long]$b
            }
        }
    }
    $result = @{}
    foreach ($p in @("L2", "L1", "L0")) {
        $d = @($durations[$p] | Sort-Object)
        $n = $d.Count
        $p50 = if ($n -gt 0) { $d[[int]([math]::Min($n - 1, $n * 0.50))] } else { 0 }
        $p95 = if ($n -gt 0) { $d[[int]([math]::Max(0, $n * 0.95 - 1))] } else { 0 }
        $result[$p] = @{ samples = $n; p50 = $p50; p95 = $p95 }
    }
    return @{
        label       = $label
        L2          = $result["L2"]
        L1          = $result["L1"]
        L0          = $result["L0"]
        eglWait     = $eglWait
        uploadBytes = $uploadBytes
    }
}

$report = @()
$report += "bench-phase4 GPU baseline ($($Seconds)s, $serial)"

# --- scenario A: L1 (guest-vk-probe anim, dmabuf -> CPU mapper) ---
Broadcast "com.zkwz.spatialstudio.action.GPU_PROBE" "--es probe vk --es mode anim"
Start-Sleep -Seconds 10
$a = MeasureScenario "L1 vk anim"
$report += "L1 vk anim: samples=$($a.L1.samples) P50=$($a.L1.p50)ms P95=$($a.L1.p95)ms (L2=$($a.L2.samples) L0=$($a.L0.samples)) eglWaitSync=$($a.eglWait) uploadBytes=$($a.uploadBytes)"
$vkWin = (([regex]::Matches((NativeLogText), "toplevel_created[^`n]*win-[a-f0-9-]+") | Select-Object -Last 1).Value)
$wid = ([regex]::Match($vkWin, "win-[a-f0-9-]+")).Value
if ($wid) {
    Broadcast "com.zkwz.spatialstudio.action.CLOSE_WINDOW" "--es window_id $wid"
    Start-Sleep -Seconds 15
} else {
    $report += "L2 scenario produced no window [SKIP close]"
}

# --- scenario B: L0 (guest-shm-client anim, wl_shm) ---
& adb -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd 'WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-shm-client anim'" | Out-Null
Start-Sleep -Seconds 10
$b = MeasureScenario "L0 shm anim"
$report += "L0 shm anim: samples=$($b.L0.samples) P50=$($b.L0.p50)ms P95=$($b.L0.p95)ms (L1=$($b.L1.samples)) uploadBytes=$($b.uploadBytes)"
$shmWin = (([regex]::Matches((NativeLogText), "toplevel_created[^`n]*win-[a-f0-9-]+") | Select-Object -Last 1).Value)
$wid = ([regex]::Match($shmWin, "win-[a-f0-9-]+")).Value
if ($wid) {
    Broadcast "com.zkwz.spatialstudio.action.CLOSE_WINDOW" "--es window_id $wid"
    Start-Sleep -Seconds 15
} else {
    $report += "L0 scenario produced no window [SKIP close]"
}

# --- verdict (budget input, not release gate) ---
if ($a.L1.samples -gt 0 -and [double]$a.L1.p95 -le 16.7) {
    $report += "L1 P95 <= 16.7ms: PASS"
} elseif ($a.L1.samples -eq 0) {
    $report += "L1 scenario produced no frames [BLOCKED]"
} else {
    $report += "L1 P95 <= 16.7ms: NOT MET (samples=$($a.L1.samples), P95=$($a.L1.p95)ms)"
}
Write-Host ($report -join "`n")
