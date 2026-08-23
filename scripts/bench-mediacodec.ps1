# bench-mediacodec.ps1 - Debug-only QTI decoder to PICO Surface Gate.

param(
    [int]$WaitForDeviceSeconds = 30,
    [int]$AdbServerPort = 0,
    [ValidateSet("avc-1080p60", "hevc-1080p60")]
    [string]$Scenario = "avc-1080p60",
    [switch]$SkipInstall,
    [switch]$ValidateOnly
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$studio = Join-Path $repo "SpatialStudio"
$downloadDir = Join-Path $repo "downloads/video"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $repo "tmp/mediacodec-gate-$stamp"
$reportPath = Join-Path $outDir "report.md"
$source = if ($Scenario -eq "hevc-1080p60") {
    @{
        File = "big-buck-bunny-1080p60-hevc.mp4"
        Url = "https://lafibre.info/videos/test/201411_blender_big_buck_bunny_60fps_1080p_hevc.mp4"
        Sha256 = "5085020de4cb74f9955cc6ba38f1eaea98511f4bd650c8f7f97abd92c47a5b58"
        MaxDurationUs = 60000000
        PlaybackDeadlineSeconds = 85
    }
} else {
    @{
        File = "big-buck-bunny-1080p60-h264.mp4"
        Url = "https://raw.githubusercontent.com/chthomos/video-media-samples/997cb58f16bc3433652506910734be75bc64d768/big-buck-bunny-1080p-60fps-30sec.mp4"
        Sha256 = "badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6"
        MaxDurationUs = 0
        PlaybackDeadlineSeconds = 55
    }
}
$sourcePath = Join-Path $downloadDir $source.File
$sourceUrl = $source.Url
$sourceSha256 = $source.Sha256
$PKG = "com.zkwz.spatialstudio"
$RCV = "/.windowhost.DevProbeReceiver"
$runId = "mediacodec-$Scenario-$stamp"
$remoteTmp = "/data/local/tmp/spatial-mediacodec-$stamp.mp4"
$privateRelative = "media-gate/$Scenario.mp4"
$script:adbServerPort = $AdbServerPort
$script:adbExe = (Get-Command adb -CommandType Application -ErrorAction Stop).Source
$script:dataReset = $false
$script:rootfsRecovery = "not-needed"

New-Item -ItemType Directory -Force -Path $downloadDir, $outDir | Out-Null

function Invoke-AdbText([string[]]$arguments) {
    return ((& $script:adbExe -P $script:adbServerPort @arguments 2>&1 | Out-String).Trim())
}

function Wait-Device {
    $deadline = (Get-Date).AddSeconds($WaitForDeviceSeconds)
    do {
        $ports = if ($AdbServerPort -gt 0) { @($AdbServerPort) } else { @(5037, 5038) }
        $transports = @()
        foreach ($port in $ports) {
            $lines = & $script:adbExe -P $port devices
            $serials = @($lines | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] })
            foreach ($candidate in $serials) { $transports += @{ Port = $port; Serial = $candidate } }
        }
        if ($transports.Count -eq 1) {
            $script:adbServerPort = $transports[0].Port
            return $transports[0].Serial
        }
        if ($transports.Count -gt 1) { throw "multiple adb transports; pass -AdbServerPort" }
        Start-Sleep -Seconds 2
    } while ((Get-Date) -lt $deadline)
    throw "no adb device after $WaitForDeviceSeconds seconds"
}

function Wake-Device {
    & $script:adbExe -P $script:adbServerPort -s $serial shell input keyevent 224 | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $serial shell wm dismiss-keyguard | Out-Null
}

function Ensure-Source {
    $valid = $false
    if (Test-Path $sourcePath) {
        $valid = (Get-FileHash -Algorithm SHA256 $sourcePath).Hash.ToLowerInvariant() -eq $sourceSha256
    }
    if (-not $valid) {
        $part = "$sourcePath.part"
        Remove-Item -Force -ErrorAction SilentlyContinue $part
        Invoke-WebRequest -UseBasicParsing -Uri $sourceUrl -OutFile $part
        $actual = (Get-FileHash -Algorithm SHA256 $part).Hash.ToLowerInvariant()
        if ($actual -ne $sourceSha256) {
            Remove-Item -Force -ErrorAction SilentlyContinue $part
            throw "SHA-256 mismatch: $actual"
        }
        Move-Item -Force $part $sourcePath
    }
}

function Kotlin-Log {
    return Invoke-AdbText @(
        "-s", $serial, "shell",
        "run-as $PKG sh -c 'cat files/logs/events-4.jsonl files/logs/events-3.jsonl files/logs/events-2.jsonl files/logs/events-1.jsonl files/logs/events-0.jsonl 2>/dev/null'"
    )
}

function Find-ProbeResult([string]$text) {
    foreach ($line in ($text -split "`n")) {
        try {
            $event = $line | ConvertFrom-Json
            if ($event.event -eq "media_codec_probe_result" -and $event.fields.runId -eq $runId) {
                return $event
            }
        } catch {
        }
    }
    return $null
}

Ensure-Source
$sourceSize = (Get-Item $sourcePath).Length
if ($ValidateOnly) {
    @(
        "# SpatialStudio MediaCodec Gate input validation ($stamp)",
        "",
        "- scenario=$Scenario",
        "- source [PASS] sha256=$sourceSha256, bytes=$sourceSize"
    ) | Set-Content -Encoding UTF8 $reportPath
    Write-Host (Get-Content -Raw $reportPath)
    Write-Host "report: $reportPath"
    exit 0
}

$serial = Wait-Device
$model = Invoke-AdbText @("-s", $serial, "shell", "getprop", "ro.product.model")
$build = Invoke-AdbText @("-s", $serial, "shell", "getprop", "ro.build.display.id")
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
$packageDump = Invoke-AdbText @("-s", $serial, "shell", "dumpsys", "package", $PKG)
if ($packageDump -notmatch "DevProbeReceiver" -or $packageDump -notmatch "DEBUGGABLE") {
    throw "Debug MediaCodec probe components missing"
}

if ($script:dataReset) {
    & $script:adbExe -P $script:adbServerPort -s $serial shell `
        "am broadcast -n $PKG/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.INSTALL_ROOTFS" | Out-Null
    $rootfsDeadline = (Get-Date).AddSeconds(300)
    $rootfsReady = $false
    do {
        Start-Sleep -Seconds 5
        Wake-Device
        $rootfsReady = (Kotlin-Log) -match '"rootfs_state"[^\r\n]*"state":"READY"'
    } while (-not $rootfsReady -and (Get-Date) -lt $rootfsDeadline)
    if (-not $rootfsReady) { throw "rootfs recovery after signature reset did not reach READY" }
    $linuxDirs = Invoke-AdbText @("-s", $serial, "shell", "run-as $PKG ls files/linux")
    $version = [regex]::Matches($linuxDirs, '202[0-9]{5}') | ForEach-Object { $_.Value } | Select-Object -Last 1
    if (-not $version) { throw "rootfs recovery version directory missing" }
    $overlay = Invoke-AdbText @(
        "-s", $serial, "shell",
        "run-as $PKG sh -c 'test -x files/linux/$version/rootfs/usr/bin/foot -a -x files/linux/$version/rootfs/usr/local/bin/yay && echo READY'"
    )
    if ($overlay -notmatch "READY") { throw "guest-base overlay recovery failed" }
    $script:rootfsRecovery = "READY + foot/yay overlay"
}

$result = $null
$probeOpened = $false
try {
    $push = Invoke-AdbText @("-s", $serial, "push", $sourcePath, $remoteTmp)
    if ($LASTEXITCODE -ne 0) { throw "adb push failed: $push" }
    $stage = Invoke-AdbText @(
        "-s", $serial, "shell",
        "run-as $PKG sh -c 'mkdir -p files/media-gate; cp $remoteTmp files/$privateRelative; stat -c %s files/$privateRelative'"
    )
    if ($stage -notmatch "$sourceSize") { throw "private media staging failed: $stage" }
    & $script:adbExe -P $script:adbServerPort -s $serial shell rm -f $remoteTmp | Out-Null

    Wake-Device
    & $script:adbExe -P $script:adbServerPort -s $serial shell `
        "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.OPEN_MEDIA_CODEC_PROBE --es media_path $privateRelative --es run_id $runId --el max_duration_us $($source.MaxDurationUs)" | Out-Null
    $probeOpened = $true

    $deadline = (Get-Date).AddSeconds($source.PlaybackDeadlineSeconds)
    do {
        Start-Sleep -Seconds 2
        Wake-Device
        $result = Find-ProbeResult (Kotlin-Log)
    } while ($null -eq $result -and (Get-Date) -lt $deadline)
} finally {
    if ($probeOpened) {
        & $script:adbExe -P $script:adbServerPort -s $serial shell `
            "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.CLOSE_MEDIA_CODEC_PROBE" | Out-Null
    }
    & $script:adbExe -P $script:adbServerPort -s $serial shell rm -f $remoteTmp | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $serial shell `
        "run-as $PKG rm -f files/$privateRelative" | Out-Null
}

$lines = New-Object System.Collections.Generic.List[string]
$lines.Add("# SpatialStudio Host MediaCodec 1080p60 Debug Gate ($stamp)")
$lines.Add("")
$lines.Add("- Device: $serial / $model / $build / adb-port=$($script:adbServerPort)")
$lines.Add("- scenario=$Scenario")
$lines.Add("- source [PASS] sha256=$sourceSha256, bytes=$sourceSize")
$lines.Add("- Debug components [PASS] MediaCodecProbeActivity + DevProbeReceiver")
$lines.Add("- Data reset during Debug signature recovery: $($script:dataReset)")
$lines.Add("- Rootfs/overlay recovery after data reset: $($script:rootfsRecovery)")
if ($null -eq $result) {
    $lines.Add("- MediaCodec Gate [FAIL] no result within $($source.PlaybackDeadlineSeconds) seconds")
} else {
    $f = $result.fields
    $ok = $result.result -eq "ok"
    $status = if ($ok) { "PASS" } else { "FAIL" }
    $lines.Add("- MediaCodec Gate [$status] decoder=$($f.decoder), hardware=$($f.hardware), video=$($f.width)x$($f.height)@$($f.declaredFps)")
    $lines.Add("  - source/test duration=$($f.sourceDurationUs)/$($f.testedDurationUs) us")
    $lines.Add("  - input/output/rendered=$($f.inputFrames)/$($f.outputFrames)/$($f.renderedFrames), dropped=$($f.droppedFrames)")
    $lines.Add("  - actual=$($f.actualFps) fps, interval P95=$($f.intervalP95Ms) ms, first frame=$($f.firstFrameMs) ms")
}
$lines | Set-Content -Encoding UTF8 $reportPath
Write-Host ($lines -join "`n")
Write-Host "report: $reportPath"
if ($null -eq $result -or $result.result -ne "ok") { throw "MediaCodec Gate failed" }
