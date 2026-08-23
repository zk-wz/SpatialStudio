# bench-video-playback.ps1 - MPV 1080p playback evidence matrix (Debug only)
#
# Sections / budgets:
#   source download + hash       90s (idempotent cache under downloads/video)
#   Debug install + app start    90s
#   rootfs/session/GPU setup     8 min worst case (network provision only if absent)
#   MPV install                  5 min worst case (skipped when already installed)
#   playback matrix              Samples * (H.264 1080p60 30s + HEVC 720p30 10s)
#   evidence collection/report   60s
# Total target: <= 10 min with a provisioned device. Long package provision is fail-fast.
# Optional: -ValidateOnly performs only source/hash/script validation without ADB.

param(
    [int]$Samples = 3,
    [int]$WaitForDeviceSeconds = 30,
    [int]$AdbServerPort = 0,
    [switch]$SkipInstall,
    [switch]$ValidateOnly,
    [switch]$SkipLegacyVideo
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$studio = Join-Path $repo "SpatialStudio"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $repo "tmp/video-playback-$stamp"
$downloadDir = Join-Path $repo "downloads/video"
$assetLua = Join-Path $PSScriptRoot "assets/video-benchmark.lua"
$reportPath = Join-Path $outDir "report.md"
$PKG = "com.zkwz.spatialstudio"
$RCV = "/.supervisor.RuntimeProbeReceiver"
$script:report = New-Object System.Collections.Generic.List[string]
$script:failures = 0
$script:dataReset = $false
$script:adbServerPort = $AdbServerPort
$script:adbExe = (Get-Command adb -CommandType Application -ErrorAction Stop).Source

New-Item -ItemType Directory -Force -Path $outDir, $downloadDir | Out-Null

$sources = @(
    @{
        Label = "h264-1080p60"
        File = "big-buck-bunny-1080p60-h264.mp4"
        Url = "https://raw.githubusercontent.com/chthomos/video-media-samples/997cb58f16bc3433652506910734be75bc64d768/big-buck-bunny-1080p-60fps-30sec.mp4"
        Sha256 = "badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6"
        Seconds = 30
        ExpectedWidth = 1920
        ExpectedHeight = 1080
        ExpectedFps = 60
    },
    @{
        Label = "hevc-720p30-control"
        File = "sample-720p30-hevc.mp4"
        Url = "https://cdn.truefilesize.com/mp4/sample-h265.mp4"
        Sha256 = "f110da4f156dde1c5fcf38895109568660b6464aa9c33d3c042d2470e2a9c364"
        Seconds = 10
        ExpectedWidth = 1280
        ExpectedHeight = 720
        ExpectedFps = 30
    }
)

function Add-Result([string]$name, [bool]$ok, [string]$detail) {
    $status = if ($ok) { "PASS" } else { "FAIL" }
    $script:report.Add("- $name [$status] $detail")
    if (-not $ok) { $script:failures++ }
}

function Invoke-AdbText([string[]]$arguments) {
    return ((& $script:adbExe -P $script:adbServerPort @arguments 2>&1 | Out-String).Trim())
}

function Ensure-Source($source) {
    $path = Join-Path $downloadDir $source.File
    $valid = $false
    if (Test-Path $path) {
        $actual = (Get-FileHash -Algorithm SHA256 $path).Hash.ToLowerInvariant()
        $valid = $actual -eq $source.Sha256
    }
    if (-not $valid) {
        $part = "$path.part"
        Remove-Item -Force -ErrorAction SilentlyContinue $part
        Invoke-WebRequest -UseBasicParsing -Uri $source.Url -OutFile $part
        $actual = (Get-FileHash -Algorithm SHA256 $part).Hash.ToLowerInvariant()
        if ($actual -ne $source.Sha256) {
            Remove-Item -Force -ErrorAction SilentlyContinue $part
            throw "SHA-256 mismatch for $($source.File): $actual"
        }
        Move-Item -Force $part $path
    }
    $source.Path = $path
    $source.Size = (Get-Item $path).Length
    Add-Result "source $($source.Label)" $true "sha256=$($source.Sha256), bytes=$($source.Size)"
}

function Wait-Device {
    $deadline = (Get-Date).AddSeconds($WaitForDeviceSeconds)
    do {
        $ports = if ($AdbServerPort -gt 0) { @($AdbServerPort) } else { @(5037, 5038) }
        $transports = @()
        foreach ($port in $ports) {
            $lines = & $script:adbExe -P $port devices
            $serials = @($lines | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] })
            foreach ($candidate in $serials) {
                $transports += @{ Port = $port; Serial = $candidate }
            }
        }
        if ($transports.Count -eq 1) {
            $script:adbServerPort = $transports[0].Port
            return $transports[0].Serial
        }
        if ($transports.Count -gt 1) { throw "multiple adb transports; select one server with -AdbServerPort" }
        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)
    throw "no adb device after $WaitForDeviceSeconds seconds"
}

function Broadcast([string]$action, [string]$extras) {
    $cmd = "am broadcast -n $PKG$RCV -a $action"
    if ($extras) { $cmd += " $extras" }
    & $script:adbExe -P $script:adbServerPort -s $serial shell $cmd | Out-Null
}

function Wake-Device {
    & $script:adbExe -P $script:adbServerPort -s $serial shell input keyevent 224 | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $serial shell wm dismiss-keyguard | Out-Null
}

function Kotlin-Log {
    return Invoke-AdbText @("-s", $serial, "shell", "run-as $PKG sh -c 'cat files/logs/events-4.jsonl files/logs/events-3.jsonl files/logs/events-2.jsonl files/logs/events-1.jsonl files/logs/events-0.jsonl 2>/dev/null'")
}

function Native-Log {
    return Invoke-AdbText @("-s", $serial, "shell", "run-as $PKG sh -c 'cat files/logs/events-native-2.jsonl files/logs/events-native-1.jsonl files/logs/events-native-0.jsonl 2>/dev/null'")
}

function Session-Output {
    return Invoke-AdbText @("-s", $serial, "shell", "run-as $PKG sh -c 'cat files/linux/runtime/session-output/session-output.log.1 files/linux/runtime/session-output/session-output.log.0 files/linux/runtime/session-output/session-output.log 2>/dev/null'")
}

function Wait-LogPattern([scriptblock]$reader, [string]$pattern, [int]$timeoutSeconds) {
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    do {
        $text = & $reader
        if ($text -match $pattern) { return $text }
        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)
    return $null
}

function Stage-GuestFile([string]$localPath, [string]$guestName) {
    $remoteTmp = "/data/local/tmp/spatial-video-$stamp-$guestName"
    $push = Invoke-AdbText @("-s", $serial, "push", $localPath, $remoteTmp)
    if ($LASTEXITCODE -ne 0) { throw "adb push failed: $push" }
    & $script:adbExe -P $script:adbServerPort -s $serial shell "run-as $PKG mkdir -p files/linux/home/SpatialVideoTests" | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $serial shell "run-as $PKG cp $remoteTmp files/linux/home/SpatialVideoTests/$guestName" | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $serial shell "rm -f $remoteTmp" | Out-Null
}

function Device-EpochMillis {
    $value = Invoke-AdbText @("-s", $serial, "shell", "date", "+%s%3N")
    return [long]($value -replace "[^0-9]", "")
}

function Percentile([double[]]$values, [double]$fraction) {
    if ($null -eq $values -or $values.Count -eq 0) { return 0.0 }
    $sorted = @($values | Sort-Object)
    $index = [int][math]::Ceiling($sorted.Count * $fraction) - 1
    $index = [math]::Max(0, [math]::Min($sorted.Count - 1, $index))
    return [double]$sorted[$index]
}

function Max-ProcessCpu([string[]]$samples, [string]$processPattern) {
    $maximum = 0.0
    foreach ($sample in $samples) {
        foreach ($line in ($sample -split "`n")) {
            if ($line -notmatch $processPattern) { continue }
            $fields = @($line.Trim() -split "\s+")
            if ($fields.Count -le 8) { continue }
            $value = 0.0
            if (-not [double]::TryParse($fields[8], [ref]$value)) { continue }
            if ($value -gt $maximum) { $maximum = $value }
        }
    }
    return $maximum
}

function Parse-Metrics([string]$text, [string]$runId) {
    $metrics = @()
    foreach ($match in [regex]::Matches($text, "SPATIAL_VIDEO_METRIC\s+(\{[^\r\n]+\})")) {
        try {
            $metric = $match.Groups[1].Value | ConvertFrom-Json
            if ($metric.run_id -eq $runId) { $metrics += $metric }
        } catch {
        }
    }
    return @($metrics)
}

function Measure-NativeWindow([long]$startMs, [long]$endMs, [string]$nativeText) {
    $events = @()
    foreach ($line in ($nativeText -split "`n")) {
        try {
            $event = $line | ConvertFrom-Json
            $wall = [long]$event.timestampWall
            if ($wall -ge $startMs -and $wall -le ($endMs + 3000)) { $events += $event }
        } catch {
        }
    }
    $created = @($events | Where-Object { $_.event -eq "toplevel_created" -and $_.window_id } | Select-Object -Last 1)
    $windowId = if ($created.Count -gt 0) { [string]$created[0].window_id } else { "" }
    $frames = @($events | Where-Object {
        $_.event -eq "frame_presented" -and (!$windowId -or $_.window_id -eq $windowId)
    } | Sort-Object { [long]$_.timestampWall })
    $durations = @($frames | ForEach-Object { [double]$_.duration_ms })
    $intervals = @()
    for ($i = 1; $i -lt $frames.Count; $i++) {
        $intervals += ([long]$frames[$i].timestampWall - [long]$frames[$i - 1].timestampWall)
    }
    $elapsed = if ($frames.Count -gt 1) {
        ([long]$frames[-1].timestampWall - [long]$frames[0].timestampWall) / 1000.0
    } else { 0.0 }
    $fps = if ($elapsed -gt 0) { ($frames.Count - 1) / $elapsed } else { 0.0 }
    $paths = @($frames | ForEach-Object { [string]$_.path } | Sort-Object -Unique)
    return @{
        WindowId = $windowId
        FrameCount = $frames.Count
        PresentFps = $fps
        RenderP50Ms = Percentile $durations 0.50
        RenderP95Ms = Percentile $durations 0.95
        IntervalP95Ms = Percentile $intervals 0.95
        Paths = ($paths -join ",")
    }
}

function Capture-Screenshot([string]$runId, [int]$index) {
    $remote = "/sdcard/Download/$runId-$index.png"
    $local = Join-Path $outDir "$runId-$index.png"
    & $script:adbExe -P $script:adbServerPort -s $serial shell screencap -p $remote | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $serial pull $remote $local | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $serial shell rm -f $remote | Out-Null
}

function Run-Playback($scenario, [int]$sampleNumber) {
    $runId = "$($scenario.Label)-$sampleNumber-$stamp"
    $guestPath = "/home/spatialdesktop/SpatialVideoTests/$($scenario.File)"
    if ($scenario.Legacy) { $guestPath = "/home/spatialdesktop/wizdomiot.mp4" }
    $startMs = Device-EpochMillis
    Wake-Device
    $command = "SPATIAL_VIDEO_RUN_ID=$runId SPATIAL_VIDEO_WARMUP_SECONDS=2 WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop XDG_SESSION_TYPE=wayland PULSE_SERVER=unix:/run/spatialdesktop/pulse.sock VK_DRIVER_FILES=/opt/spatial-gpu/share/vulkan/icd.d/spatial_freedreno.json __EGL_VENDOR_LIBRARY_FILENAMES=/opt/spatial-gpu/share/glvnd/egl_vendor.d/50_spatial.json MESA_LOADER_DRIVER_OVERRIDE=zink /usr/local/bin/mpv --script=/home/spatialdesktop/SpatialVideoTests/video-benchmark.lua --osc=no --osd-level=0 --keep-open=no --framedrop=vo --video-sync=audio --length=$($scenario.Seconds) $guestPath"
    & $script:adbExe -P $script:adbServerPort -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.RUN_CMD --es user spatialdesktop --es cmd '$command'" | Out-Null

    $cpuSamples = New-Object System.Collections.Generic.List[string]
    $deadline = (Get-Date).AddSeconds([int]$scenario.Seconds + 35)
    $captured = 0
    $metrics = @()
    do {
        Start-Sleep -Seconds 2
        Wake-Device
        $session = Session-Output
        $metrics = Parse-Metrics $session $runId
        $cpuSamples.Add((Invoke-AdbText @("-s", $serial, "shell", "top -b -n 1 | grep -E 'mpv|libspatial_proot.so'")))
        if ($captured -lt 2 -and $metrics.Count -ge (3 + 4 * $captured)) {
            Capture-Screenshot $runId $captured
            $captured++
        }
        if (@($metrics | Where-Object { $_.kind -eq "end_file" -or $_.kind -eq "shutdown" }).Count -gt 0) { break }
    } while ((Get-Date) -lt $deadline)
    $endMs = Device-EpochMillis
    $session = Session-Output
    $metrics = Parse-Metrics $session $runId
    $nativeText = Native-Log
    $native = Measure-NativeWindow $startMs $endMs $nativeText
    $final = @($metrics | Where-Object { $_.kind -eq "end_file" -or $_.kind -eq "shutdown" } | Select-Object -Last 1)
    if ($final.Count -eq 0) { $final = @($metrics | Select-Object -Last 1) }
    $result = if ($final.Count -gt 0) { $final[0] } else { $null }
    $maxAbsAv = 0.0
    foreach ($metric in $metrics) {
        $abs = [math]::Abs([double]$metric.avsync)
        if ($abs -gt $maxAbsAv) { $maxAbsAv = $abs }
    }
    $drops = if ($result) { [int]$result.max_frame_drop_count } else { 0 }
    $decoderDrops = if ($result) { [int]$result.max_decoder_frame_drop_count } else { 0 }
    $played = if ($result) { [double]$result.time_pos } else { 0.0 }
    $fps = if ($result) { [double]$result.container_fps } else { 0.0 }
    $expectedFrames = $played * $fps
    $dropRate = if ($expectedFrames -gt 0) { 100.0 * $drops / $expectedFrames } else { 100.0 }
    $firstMetric = $session.IndexOf("`"run_id`":`"$runId`"")
    $runOutput = if ($firstMetric -ge 0) { $session.Substring($firstMetric) } else { "" }
    $underruns = ([regex]::Matches($runOutput, "Audio device underrun detected")).Count
    $maxMpvCpu = Max-ProcessCpu $cpuSamples "\bmpv\b"
    $maxProotCpu = Max-ProcessCpu $cpuSamples "libspatial_proot\.so"
    $cpuPath = Join-Path $outDir "$runId-cpu.txt"
    $cpuSamples | Set-Content -Encoding UTF8 $cpuPath

    $params = if ($result) { $result.video_params } else { $null }
    $width = if ($params -and $params.w) { [int]$params.w } else { 0 }
    $height = if ($params -and $params.h) { [int]$params.h } else { 0 }
    $metadataOk = $result -and $width -eq [int]$scenario.ExpectedWidth -and $height -eq [int]$scenario.ExpectedHeight
    $pathOk = $native.FrameCount -gt 0 -and $native.Paths -match "L0"
    $performanceOk = $dropRate -le 2.0 -and $maxAbsAv -le 0.050 -and $underruns -eq 0
    Add-Result "$runId metadata" $metadataOk "video=$width x $height, codec=$($result.video_codec), fps=$fps, vo=$($result.current_vo), hwdec=$($result.hwdec)"
    Add-Result "$runId managed L0 path" $pathOk "window=$($native.WindowId), paths=$($native.Paths), hostFrames=$($native.FrameCount)"
    Add-Result "$runId playback budget" $performanceOk ("VO drops={0} ({1:N2}%), decoderDrops={2}, max|A-V|={3:N3}s, underruns={4}" -f $drops, $dropRate, $decoderDrops, $maxAbsAv, $underruns)
    $script:report.Add(("  - host present={0:N2} fps, interval P95={1:N2}ms, render P50/P95={2:N2}/{3:N2}ms" -f $native.PresentFps, $native.IntervalP95Ms, $native.RenderP50Ms, $native.RenderP95Ms))
    $script:report.Add(("  - sampled CPU max: mpv={0:N1}%, PRoot={1:N1}%; estimated RGBA upload={2:N1} MiB/s" -f $maxMpvCpu, $maxProotCpu, ($native.PresentFps * $width * $height * 4 / 1MB)))
    return @{
        RunId = $runId
        DropRate = $dropRate
        MaxAbsAv = $maxAbsAv
        Underruns = $underruns
        Native = $native
        Result = $result
    }
}

function Run-DecodeOnly($scenario) {
    $runId = "decode-$($scenario.Label)-$stamp"
    $guestPath = "/home/spatialdesktop/SpatialVideoTests/$($scenario.File)"
    if ($scenario.Legacy) { $guestPath = "/home/spatialdesktop/wizdomiot.mp4" }
    $command = "SPATIAL_VIDEO_RUN_ID=$runId /usr/local/bin/mpv --script=/home/spatialdesktop/SpatialVideoTests/video-benchmark.lua --vo=null --ao=null --audio=no --untimed --framedrop=no --osc=no --osd-level=0 --keep-open=no --length=$($scenario.Seconds) $guestPath"
    & $script:adbExe -P $script:adbServerPort -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.RUN_CMD --es user spatialdesktop --es cmd '$command'" | Out-Null

    $deadline = (Get-Date).AddSeconds([int]$scenario.Seconds + 30)
    $metrics = @()
    do {
        Start-Sleep -Milliseconds 500
        $metrics = Parse-Metrics (Session-Output) $runId
        if (@($metrics | Where-Object { $_.kind -eq "end_file" -or $_.kind -eq "shutdown" }).Count -gt 0) { break }
    } while ((Get-Date) -lt $deadline)

    $loaded = @($metrics | Where-Object { $_.kind -eq "file_loaded" } | Select-Object -First 1)
    $final = @($metrics | Where-Object { $_.kind -eq "end_file" -or $_.kind -eq "shutdown" } | Select-Object -Last 1)
    $elapsed = if ($loaded.Count -gt 0 -and $final.Count -gt 0) {
        [double]$final[0].monotonic_seconds - [double]$loaded[0].monotonic_seconds
    } else { 0.0 }
    $fps = if ($final.Count -gt 0) { [double]$final[0].container_fps } else { 0.0 }
    $decodeFps = if ($elapsed -gt 0) { [double]$scenario.Seconds * $fps / $elapsed } else { 0.0 }
    $headroom = if ([double]$scenario.ExpectedFps -gt 0) { $decodeFps / [double]$scenario.ExpectedFps } else { 0.0 }
    $decodeOk = $final.Count -gt 0 -and $headroom -ge 1.20
    Add-Result "$runId CPU decode headroom" $decodeOk ("decoded={0:N1} fps, target={1} fps, headroom={2:N2}x, wall={3:N3}s" -f $decodeFps, $scenario.ExpectedFps, $headroom, $elapsed)
    return @{
        RunId = $runId
        DecodeFps = $decodeFps
        Headroom = $headroom
        Elapsed = $elapsed
    }
}

# Source acquisition and immutable input validation.
foreach ($source in $sources) { Ensure-Source $source }
Add-Result "Lua metric asset" (Test-Path $assetLua) $assetLua
if ($ValidateOnly) {
    $script:report.Insert(0, "# SpatialStudio video test input validation ($stamp)")
    $script:report | Set-Content -Encoding UTF8 $reportPath
    Write-Host ($script:report -join "`n")
    Write-Host "report: $reportPath"
    if ($script:failures -gt 0) { throw "validation failed" }
    exit 0
}

$serial = Wait-Device
Wake-Device
$model = Invoke-AdbText @("-s", $serial, "shell", "getprop", "ro.product.model")
$build = Invoke-AdbText @("-s", $serial, "shell", "getprop", "ro.build.display.id")
$script:report.Insert(0, "# SpatialStudio MPV 1080p Debug device report ($stamp)")
$script:report.Insert(1, "")
$script:report.Insert(2, "- Device: $serial / $model / $build")

if (-not $SkipInstall) {
    $apkPath = Join-Path $studio "app/build/outputs/apk/debug/app-debug.apk"
    if (-not (Test-Path $apkPath)) { throw "Debug APK missing: $apkPath" }
    $install = Invoke-AdbText @("-s", $serial, "install", "-r", "-d", $apkPath)
    if ($install -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE|INSTALL_FAILED_INCONSISTENT_CERTIFICATES") {
        & $script:adbExe -P $script:adbServerPort -s $serial uninstall $PKG | Out-Null
        $script:dataReset = $true
        $install = Invoke-AdbText @("-s", $serial, "install", $apkPath)
    }
    if ($install -notmatch "Success") { throw "Debug install failed: $install" }
}

& $script:adbExe -P $script:adbServerPort -s $serial shell am force-stop $PKG | Out-Null
Wake-Device
& $script:adbExe -P $script:adbServerPort -s $serial shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 | Out-Null
Start-Sleep -Seconds 8
$dumpsys = Invoke-AdbText @("-s", $serial, "shell", "dumpsys", "package", $PKG)
Add-Result "Debug receiver present" ($dumpsys -match "RuntimeProbeReceiver") ""
Add-Result "Debuggable APK" ($dumpsys -match "DEBUGGABLE") ""

$rootfsList = Invoke-AdbText @("-s", $serial, "shell", "run-as $PKG ls files/linux 2>/dev/null")
if ($rootfsList -notmatch "202[0-9]{5}") {
    Broadcast "com.zkwz.spatialstudio.action.INSTALL_ROOTFS" ""
    $ready = Wait-LogPattern ${function:Kotlin-Log} '"rootfs_state"[^\r\n]*"state":"READY"' 300
    Add-Result "rootfs READY" ($null -ne $ready) "installed after missing rootfs"
    if ($null -eq $ready) { throw "rootfs installation did not reach READY" }
} else {
    Add-Result "rootfs present" $true ($rootfsList -replace "`r|`n", ",")
}

# A clean session prevents unrelated windows from polluting the frame window.
Broadcast "com.zkwz.spatialstudio.action.COMPOSITOR_STOP" ""
Broadcast "com.zkwz.spatialstudio.action.STOP_SESSION" ""
Start-Sleep -Seconds 4
Broadcast "com.zkwz.spatialstudio.action.START_SESSION" ""
$running = Wait-LogPattern {
    Invoke-AdbText @("-s", $serial, "shell", "run-as $PKG cat files/linux/runtime/supervisor-state.json 2>/dev/null")
} '"state"\s*:\s*"RUNNING"' 30
Add-Result "session RUNNING" ($null -ne $running) "supervisor-state.json"
if ($null -eq $running) { throw "guest session did not reach RUNNING" }
Broadcast "com.zkwz.spatialstudio.action.COMPOSITOR_START" ""
Broadcast "com.zkwz.spatialstudio.action.GPU_PROVISION" ""
$gpu = Wait-LogPattern {
    Invoke-AdbText @("-s", $serial, "shell", "run-as $PKG sh -c 'cat files/linux/20*/rootfs/usr/local/share/spatialdesktop/gpu-provision-v1 2>/dev/null'")
} 'gpu-rev-3-fdless-kopper' 420
Add-Result "GPU provision" ($null -ne $gpu) "Turnip/Zink marker gpu-rev-3-fdless-kopper"
if ($null -eq $gpu) { throw "GPU provision marker is missing" }

# Install mpv only when absent. Packages and signatures remain under the
# existing project-managed pacman configuration. Retries preserve pacman's
# package cache and absorb transient mainland mirror/DNS failures.
$mpvMarker = "SPATIAL_VIDEO_MPV_READY_$stamp"
$mpvCmd = "if test -x /usr/bin/mpv; then echo $mpvMarker; exit 0; fi; n=1; while test `$n -le 3; do /usr/bin/pacman -S --needed --noconfirm --noprogressbar mpv && echo $mpvMarker && exit 0; n=`$((n+1)); sleep 10; done; exit 1"
& $script:adbExe -P $script:adbServerPort -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd '$mpvCmd'" | Out-Null
$mpvReady = Wait-LogPattern ${function:Session-Output} $mpvMarker 300
Add-Result "guest mpv ready" ($null -ne $mpvReady) ""
if ($null -eq $mpvReady) { throw "guest mpv install failed after three retries" }

Stage-GuestFile $assetLua "video-benchmark.lua"
foreach ($source in $sources) { Stage-GuestFile $source.Path $source.File }

# Host AudioTrack bridge starts with the compositor; this starts the guest
# PulseAudio sidecar. An already-running daemon exits harmlessly.
$pulseCmd = "XDG_RUNTIME_DIR=/run/spatialdesktop /usr/bin/pulseaudio -n --daemonize=no --exit-idle-time=-1 -F /etc/spatialdesktop/pulse.pa"
& $script:adbExe -P $script:adbServerPort -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.RUN_CMD --es user spatialdesktop --es cmd '$pulseCmd'" | Out-Null
Start-Sleep -Seconds 3

$matrix = New-Object System.Collections.Generic.List[hashtable]
foreach ($source in $sources) { $matrix.Add($source) }
if (-not $SkipLegacyVideo) {
    $legacy = Invoke-AdbText @("-s", $serial, "shell", "run-as $PKG test -f files/linux/home/wizdomiot.mp4; echo `$?")
    if ($legacy -match "(^|\s)0(\s|$)") {
        $matrix.Add(@{
            Label = "legacy-wizdomiot-hevc1080p60"
            File = "wizdomiot.mp4"
            Seconds = 45
            ExpectedWidth = 1920
            ExpectedHeight = 1080
            ExpectedFps = 60
            Legacy = $true
        })
        $script:report.Add("- Legacy video [FOUND] /home/spatialdesktop/wizdomiot.mp4")
    } else {
        $script:report.Add("- Legacy video [SKIP] wizdomiot.mp4 is not present in guest home")
    }
}

$results = @()
foreach ($scenario in $matrix) {
    $count = if ($scenario.Legacy) { 1 } else { $Samples }
    for ($sample = 1; $sample -le $count; $sample++) {
        $results += Run-Playback $scenario $sample
        Start-Sleep -Seconds 3
    }
}
foreach ($scenario in $matrix) {
    $results += Run-DecodeOnly $scenario
}

$nativeFinal = Native-Log
$sessionFinal = Session-Output
$kotlinFinal = Kotlin-Log
$nativeFinal | Set-Content -Encoding UTF8 (Join-Path $outDir "native.jsonl")
$sessionFinal | Set-Content -Encoding UTF8 (Join-Path $outDir "session-output.log")
$kotlinFinal | Set-Content -Encoding UTF8 (Join-Path $outDir "kotlin.jsonl")
$battery = Invoke-AdbText @("-s", $serial, "shell", "dumpsys battery")
$battery | Set-Content -Encoding UTF8 (Join-Path $outDir "battery.txt")

$script:report.Add("")
$script:report.Add("## Verdict")
$script:report.Add("")
$script:report.Add("- Performance stop line: VO drops <= 2%, max|A-V| <= 0.050s, audio underruns = 0.")
$script:report.Add("- Expected L0 path: Turnip/Vulkan rendering, Mesa software WSI wl_shm present, then Host GLES upload.")
$script:report.Add("- ADB screencaps are best-effort evidence. Numeric checks do not prove headset-visible stripe absence, audio quality, or spatial-window clarity.")
$script:report.Add("- Data reset during Debug signature recovery: $($script:dataReset)")
$script:report.Add("")
$script:report.Add("Artifacts: native.jsonl, kotlin.jsonl, session-output.log, per-run CPU samples and up to two PNG screenshots per run.")
$script:report.Add("")
$script:report.Add("Failures: $($script:failures)")
$script:report | Set-Content -Encoding UTF8 $reportPath
Write-Host ($script:report -join "`n")
Write-Host "report: $reportPath"
if ($script:failures -gt 0) { throw "video playback matrix did not meet $($script:failures) assertions" }
