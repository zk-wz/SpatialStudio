# bench-phase3.ps1 — Phase 3 L0 (wl_shm CPU) 帧基线
# 用法：.\bench-phase3.ps1 [-Seconds 30] [-Mode anim|damage]
# 数据源：设备 native JSONL（frame_presented.duration_ms / frame_upload.bytes），
# 明确标注这是 L0 CPU 数据，仅作 Phase 4 GPU 对照基线。
param(
    [int]$Seconds = 30,
    [ValidateSet("anim", "damage")]
    [string]$Mode = "anim"
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $repo "tmp/bench-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$serial = (& adb devices | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] } | Select-Object -First 1)
if (-not $serial) { Write-Error "no device" }
$PKG = "com.zkwz.spatialstudio"
$RCV = ".supervisor.RuntimeProbeReceiver"

& adb -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd 'WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-shm-client $Mode'" | Out-Null

$start = Get-Date
$samples = @()
$uploadBytes = [long]0
$uploadEvents = 0
while (((Get-Date) - $start).TotalSeconds -lt $Seconds) {
    Start-Sleep -Seconds 3
    $log = & adb -s $serial shell "run-as $PKG cat files/logs/events-native-0.jsonl"
    $lines = $log -split "`n"
    foreach ($line in $lines) {
        try {
            $evt = $line | ConvertFrom-Json
        } catch { continue }
        if ($evt.event -eq "frame_presented" -and $evt.duration_ms) {
            $samples += [double]$evt.duration_ms
        }
        if ($evt.event -eq "frame_upload" -and $evt.bytes) {
            $uploadBytes += [long]$evt.bytes
            $uploadEvents++
        }
    }
}

# dedupe: the log accumulates; drop samples before the measurement start
# (windowId + timestampMono 过滤不可靠时，取后半段样本)
$half = [math]::Max(0, $samples.Count - 600)
$samples = $samples[$half..($samples.Count - 1)]
$sorted = $samples | Sort-Object
$p50 = if ($sorted.Count -gt 0) { $sorted[[int]($sorted.Count * 0.50)] } else { 0 }
$p95 = if ($sorted.Count -gt 0) { $sorted[[int]($sorted.Count * 0.95) - 1] } else { 0 }
$r = @(
    "bench-phase3 L0 baseline ($Mode, ${Seconds}s, $($serial))"
    "samples: $($samples.Count)"
    "frame_presented.duration_ms P50: $p50"
    "frame_presented.duration_ms P95: $p95"
    "frame_upload events: $uploadEvents"
    "frame_upload bytes: $uploadBytes"
    "note: wl_shm CPU path only; Phase 4 GPU baseline comparison target"
)
$r | Set-Content (Join-Path $outDir "report.txt")
Write-Host ($r -join "`n")
