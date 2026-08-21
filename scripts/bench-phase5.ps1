# bench-phase5.ps1 - Phase 5 multi-window L1 frame baseline
# Usage: .\bench-phase5.ps1 [-Seconds N] [-Procs 2]
# 测量：N× guest-vk-probe dual（每进程双 toplevel，L1 dmabuf anim）逐窗口
# frame_presented duration_ms P50/P95 + uploaded_bytes 累计 + 分窗帧数。
# 输出：tmp/bench-phase5-<ts>/report.txt（按 window_id 分组）。
# 约定（scripts/AGENTS.md）：设备独占；JSONL 逐帧事件；native 字段 snake_case；
# GPU 探针经 GPU_PROBE 广播启动（单飞，多进程 = 多次广播，vk/egl 可并存）。
# 前置：会话已 RUNNING（smoke-phase5 或人工 START_SESSION 之后运行）。

param(
    [int]$Seconds = 15,
    [int]$Procs = 2
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $repo "tmp/bench-phase5-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$report = @()
$serial = (& adb devices | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] } | Select-Object -First 1)
if (-not $serial) { Write-Error "no device" }
$PKG = "com.zkwz.spatialstudio"
$RCV = "/.supervisor.RuntimeProbeReceiver"

function Broadcast($action, $extras) {
    $cmd = "am broadcast -n $PKG$RCV -a $action"
    if ($extras) { $cmd = "$cmd $extras" }
    $null = & adb -s $serial shell $cmd
    Start-Sleep -Seconds 2
}
function NativeGrep($needle) {
    # Device-side grep: pulling 4MiB JSONL into PowerShell hangs the bench.
    return (& adb -s $serial shell "run-as $PKG sh -c 'grep -F $needle files/logs/events-native-0.jsonl'")
}

$mark = (& adb -s $serial shell "run-as $PKG sh -c 'tail -n 1 files/logs/events-native-0.jsonl 2>/dev/null'").Trim()
Write-Host "bench-phase5: launching $Procs x vk dual, then ${Seconds}s sample"

# vk 单飞：第二个 GPU_PROBE 在第一个仍存活时会被拒。Procs>1 时窗口数以实际 toplevel 为准。
for ($i = 0; $i -lt $Procs; $i++) {
    Broadcast "com.zkwz.spatialstudio.action.GPU_PROBE" "--es probe vk --es mode dual"
    Write-Host "  probe $($i+1)/$Procs broadcast"
    Start-Sleep -Seconds 4
}
Start-Sleep -Seconds $Seconds

$raw = NativeGrep 'frame_presented'
$delta = ($raw | Out-String)
if ($mark) {
    $idx = $delta.LastIndexOf($mark)
    if ($idx -ge 0) { $delta = $delta.Substring($idx + $mark.Length) }
}
$rows = @()
foreach ($line in ($delta -split "`n")) {
    if ($line -notmatch '"event":"frame_presented"') { continue }
    if ($line -notmatch '"window_id":"(win-[a-f0-9-]+)"') { continue }
    $wid = $Matches[1]
    if ($line -notmatch '"duration_ms":([0-9]+)') { continue }
    $dur = [int]$Matches[1]
    $up = 0
    if ($line -match '"upload_ms":([0-9]+)') { $up = [int]$Matches[1] }
    $rows += [pscustomobject]@{ Wid = $wid; Dur = $dur; Upload = $up }
}

# 分窗统计
$groups = $rows | Group-Object Wid
$report += "bench-phase5: $Procs dual probes, ${Seconds}s window"
$report += ("windows: " + (($groups | ForEach-Object { $_.Name }) -join ", "))
foreach ($g in $groups) {
    $durs = @($g.Group | ForEach-Object { $_.Dur } | Sort-Object)
    if ($durs.Count -eq 0) { continue }
    $p50 = $durs[[int]($durs.Count * 0.5)]
    $p95 = $durs[[int]($durs.Count * 0.95)]
    $upBytes = ($g.Group | Measure-Object Upload -Sum).Sum
    $report += ("{0}: frames={1} P50={2}ms P95={3}ms upload_ms_sum={4}" -f $g.Name, $durs.Count, $p50, $p95, $upBytes)
}
if ($groups.Count -eq 0) {
    $report += "no frames captured: session running? probe launched? check guest_cmd_launch"
}

# 清理：关闭所有窗口（收敛后探针退出）
$wins = @($rows | ForEach-Object { $_.Wid } | Select-Object -Unique)
foreach ($w in $wins) {
    Broadcast "com.zkwz.spatialstudio.action.CLOSE_WINDOW" "--es window_id $w"
}
Start-Sleep -Seconds 10
$orphanVk = & adb -s $serial shell "run-as $PKG sh -c 'pidof guest-vk-probe 2>/dev/null'"
if ($orphanVk -match "\d") { $report += "WARN: guest-vk-probe orphan remains" }

$report | Set-Content (Join-Path $outDir "report.txt")
Write-Host ($report -join "`n")
exit 0
