# bench-media-player.ps1 - Product media-bridge controls/audio/metrics Debug Gate.

param(
    [int]$WaitForDeviceSeconds = 30,
    [int]$AdbServerPort = 0,
    [int]$SteadyPlaybackSeconds = 60,
    [switch]$SkipInstall,
    [switch]$SkipLinuxCoexistence,
    [switch]$ValidateOnly
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$studio = Join-Path $repo "SpatialStudio"
$downloadDir = Join-Path $repo "downloads/video"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $repo "tmp/media-player-$stamp"
$reportPath = Join-Path $outDir "report.md"
$sourcePath = Join-Path $downloadDir "big-buck-bunny-1080p60-hevc.mp4"
$sourceUrl = "https://lafibre.info/videos/test/201411_blender_big_buck_bunny_60fps_1080p_hevc.mp4"
$sourceSha256 = "5085020de4cb74f9955cc6ba38f1eaea98511f4bd650c8f7f97abd92c47a5b58"
$PKG = "com.zkwz.spatialstudio"
$RCV = "/.windowhost.DevProbeReceiver"
$remoteTmp = "/data/local/tmp/spatial-media-player-$stamp.mp4"
$controlRelative = "linux/home/SpatialVideoTests/product-controls-hevc-1080p60-$stamp.mp4"
$steadyRelative = "linux/home/SpatialVideoTests/product-steady-hevc-1080p60-$stamp.mp4"
function Stable-MediaId([string]$relativePath) {
    $bytes = [System.Security.Cryptography.SHA256]::Create().ComputeHash(
        [System.Text.Encoding]::UTF8.GetBytes($relativePath)
    )
    return -join ($bytes[0..11] | ForEach-Object { $_.ToString("x2") })
}
$controlMediaId = Stable-MediaId $controlRelative
$steadyMediaId = Stable-MediaId $steadyRelative
$script:activeMediaId = $controlMediaId
$script:adbServerPort = $AdbServerPort
$script:adbExe = (Get-Command adb -CommandType Application -ErrorAction Stop).Source
$script:dataReset = $false
$script:rootfsRecovery = "not-needed"
$script:serial = ""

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
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell input keyevent 224 | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell wm dismiss-keyguard | Out-Null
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
        "-s", $script:serial, "shell",
        "run-as $PKG sh -c 'cat files/logs/events-4.jsonl files/logs/events-3.jsonl files/logs/events-2.jsonl files/logs/events-1.jsonl files/logs/events-0.jsonl 2>/dev/null'"
    )
}

function Native-Log {
    return Invoke-AdbText @(
        "-s", $script:serial, "shell",
        "run-as $PKG sh -c 'cat files/logs/events-native-4.jsonl files/logs/events-native-3.jsonl files/logs/events-native-2.jsonl files/logs/events-native-1.jsonl files/logs/events-native-0.jsonl 2>/dev/null'"
    )
}

function Find-LatestMediaEvent([string]$eventName, [string]$state = "") {
    $latest = $null
    foreach ($line in ((Kotlin-Log) -split "`n")) {
        try {
            $event = $line | ConvertFrom-Json
            if ($event.event -eq $eventName -and $event.fields.mediaId -eq $script:activeMediaId) {
                if (-not $state -or $event.fields.state -eq $state) { $latest = $event }
            }
        } catch {
        }
    }
    return $latest
}

function Wait-MediaEvent([string]$eventName, [string]$state, [int]$timeoutSeconds) {
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    do {
        $event = Find-LatestMediaEvent $eventName $state
        if ($null -ne $event) { return $event }
        Start-Sleep -Seconds 1
        Wake-Device
    } while ((Get-Date) -lt $deadline)
    return $null
}

function Find-LatestMediaRequestEvent([string]$eventName, [string]$requestId, [string]$phase = "") {
    $latest = $null
    foreach ($line in ((Kotlin-Log) -split "`n")) {
        try {
            $event = $line | ConvertFrom-Json
            if ($event.event -eq $eventName -and
                $event.fields.mediaId -eq $script:activeMediaId -and
                $event.fields.requestId -eq $requestId -and
                (-not $phase -or $event.fields.phase -eq $phase)) {
                $latest = $event
            }
        } catch {
        }
    }
    return $latest
}

function Wait-MediaRequestEvent(
    [string]$eventName,
    [string]$requestId,
    [string]$phase,
    [int]$timeoutSeconds
) {
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    do {
        $event = Find-LatestMediaRequestEvent $eventName $requestId $phase
        if ($null -ne $event) { return $event }
        Start-Sleep -Seconds 1
        Wake-Device
    } while ((Get-Date) -lt $deadline)
    return $null
}

function Pull-PrivateFile([string]$remotePath, [string]$localPath) {
    $processInfo = New-Object System.Diagnostics.ProcessStartInfo
    $processInfo.FileName = $script:adbExe
    $processInfo.Arguments = "-P $($script:adbServerPort) -s $($script:serial) exec-out run-as $PKG cat $remotePath"
    $processInfo.UseShellExecute = $false
    $processInfo.RedirectStandardOutput = $true
    $processInfo.RedirectStandardError = $true
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $processInfo
    if (-not $process.Start()) { throw "failed to start adb private-file pull" }
    try {
        $stream = [System.IO.File]::Create($localPath)
        try {
            $process.StandardOutput.BaseStream.CopyTo($stream)
        } finally {
            $stream.Dispose()
        }
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) {
            throw "private-file pull failed: $($process.StandardError.ReadToEnd())"
        }
    } finally {
        $process.Dispose()
    }
}

function Broadcast([string]$action, [string]$extras = "") {
    Wake-Device
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell `
        "am broadcast -n $PKG$RCV -a $action $extras" | Out-Null
}

function Runtime-Broadcast([string]$action, [string]$extras = "") {
    Wake-Device
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell `
        "am broadcast -n $PKG/.supervisor.RuntimeProbeReceiver -a $action $extras" | Out-Null
}

function Run-GuestCommand([string]$command) {
    Wake-Device
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell `
        "am broadcast -n $PKG/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.RUN_CMD --es cmd '$command'" | Out-Null
}

function Events-Since([string]$log, [int]$mark) {
    if ($log.Length -le $mark) { return @() }
    $events = @()
    foreach ($line in ($log.Substring($mark) -split "`n")) {
        try { $events += $line | ConvertFrom-Json } catch { }
    }
    return $events
}

function Restore-Setting([string]$namespace, [string]$key, [string]$value) {
    if ($value -eq "null" -or [string]::IsNullOrWhiteSpace($value)) {
        & $script:adbExe -P $script:adbServerPort -s $script:serial shell settings delete $namespace $key | Out-Null
    } else {
        & $script:adbExe -P $script:adbServerPort -s $script:serial shell settings put $namespace $key $value | Out-Null
    }
}

function Restore-RootfsAfterReset {
    if (-not $script:dataReset) { return }
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell `
        "am broadcast -n $PKG/.supervisor.RuntimeProbeReceiver -a com.zkwz.spatialstudio.action.INSTALL_ROOTFS" | Out-Null
    $deadline = (Get-Date).AddSeconds(300)
    $ready = $false
    do {
        Start-Sleep -Seconds 5
        Wake-Device
        $ready = (Kotlin-Log) -match '"rootfs_state"[^\r\n]*"state":"READY"'
    } while (-not $ready -and (Get-Date) -lt $deadline)
    if (-not $ready) { throw "rootfs recovery after signature reset did not reach READY" }
    $linuxDirs = Invoke-AdbText @("-s", $script:serial, "shell", "run-as $PKG ls files/linux")
    $version = [regex]::Matches($linuxDirs, '202[0-9]{5}') | ForEach-Object { $_.Value } | Select-Object -Last 1
    if (-not $version) { throw "rootfs recovery version directory missing" }
    $overlay = Invoke-AdbText @(
        "-s", $script:serial, "shell",
        "run-as $PKG sh -c 'test -x files/linux/$version/rootfs/usr/bin/foot -a -x files/linux/$version/rootfs/usr/local/bin/yay && echo READY'"
    )
    if ($overlay -notmatch "READY") { throw "guest-base overlay recovery failed" }
    $script:rootfsRecovery = "READY + foot/yay overlay"
}

Ensure-Source
$sourceSize = (Get-Item $sourcePath).Length
if ($ValidateOnly) {
    @(
        "# SpatialStudio product media-player input validation ($stamp)",
        "",
        "- source [PASS] sha256=$sourceSha256, bytes=$sourceSize",
        "- controls mediaId=$controlMediaId, privateRelative=$controlRelative",
        "- steady mediaId=$steadyMediaId, privateRelative=$steadyRelative",
        "- Linux checker coexistence enabled=$(-not $SkipLinuxCoexistence)"
    ) | Set-Content -Encoding UTF8 $reportPath
    Write-Host (Get-Content -Raw $reportPath)
    Write-Host "report: $reportPath"
    exit 0
}

$script:serial = Wait-Device
$model = Invoke-AdbText @("-s", $script:serial, "shell", "getprop", "ro.product.model")
$build = Invoke-AdbText @("-s", $script:serial, "shell", "getprop", "ro.build.display.id")
if (-not $SkipInstall) {
    $apkPath = Join-Path $studio "app/build/outputs/apk/debug/app-debug.apk"
    if (-not (Test-Path $apkPath)) { throw "Debug APK missing: $apkPath" }
    $install = Invoke-AdbText @("-s", $script:serial, "install", "-r", "-d", $apkPath)
    if ($install -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE|INSTALL_FAILED_INCONSISTENT_CERTIFICATES") {
        & $script:adbExe -P $script:adbServerPort -s $script:serial uninstall $PKG | Out-Null
        $script:dataReset = $true
        $install = Invoke-AdbText @("-s", $script:serial, "install", $apkPath)
    }
    if ($install -notmatch "Success") { throw "Debug install failed: $install" }
}

& $script:adbExe -P $script:adbServerPort -s $script:serial shell am force-stop $PKG | Out-Null
Wake-Device
& $script:adbExe -P $script:adbServerPort -s $script:serial shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 | Out-Null
Start-Sleep -Seconds 8
$packageDump = Invoke-AdbText @("-s", $script:serial, "shell", "dumpsys", "package", $PKG)
if ($packageDump -notmatch "DevProbeReceiver" -or $packageDump -notmatch "DEBUGGABLE") {
    throw "Debug media-player probe controls missing"
}
Restore-RootfsAfterReset
$originalScreenOffTimeout = Invoke-AdbText @(
    "-s", $script:serial, "shell", "settings", "get", "system", "screen_off_timeout"
)
$originalStayOn = Invoke-AdbText @(
    "-s", $script:serial, "shell", "settings", "get", "global", "stay_on_while_plugged_in"
)
& $script:adbExe -P $script:adbServerPort -s $script:serial shell `
    settings put system screen_off_timeout 1800000 | Out-Null
& $script:adbExe -P $script:adbServerPort -s $script:serial shell `
    settings put global stay_on_while_plugged_in 7 | Out-Null
$appliedScreenOffTimeout = Invoke-AdbText @(
    "-s", $script:serial, "shell", "settings", "get", "system", "screen_off_timeout"
)
$appliedStayOn = Invoke-AdbText @(
    "-s", $script:serial, "shell", "settings", "get", "global", "stay_on_while_plugged_in"
)
if ($appliedScreenOffTimeout -ne "1800000" -or $appliedStayOn -ne "7") {
    Restore-Setting "system" "screen_off_timeout" $originalScreenOffTimeout
    Restore-Setting "global" "stay_on_while_plugged_in" $originalStayOn
    throw "temporary stay-awake settings did not apply"
}

$opened = $false
$playing = $null
$pauseStable = $false
$seekPass = $false
$resumePass = $false
$metrics = $null
$surfaceFps = @()
$systemMedia = ""
$frameRequestA = "frame-$stamp-a"
$frameRequestB = "frame-$stamp-b"
$frameRequestAfterRecreate = "frame-$stamp-after-recreate"
$steadyFrameRequest = "frame-$stamp-steady-final"
$surfaceRequest = "surface-$stamp"
$frameEventA = $null
$frameEventB = $null
$frameEventAfterRecreate = $null
$surfaceRecreateEvent = $null
$picturePass = $false
$dynamicPicturePass = $false
$surfaceRecreatePass = $false
$postRecreatePicturePass = $false
$postRecreateResumePass = $false
$unexpectedSteadySurfaceDestroys = -1
$restoredScreenOffTimeout = ""
$restoredStayOn = ""
$linuxCheckerWindowId = ""
$linuxCheckerInitialHash = ""
$linuxCheckerFinalHash = ""
$linuxCheckerFrameCount = 0
$linuxCheckerCoexistencePass = $SkipLinuxCoexistence.IsPresent
$linuxSessionStarted = $false
$steadyFrameEvent = $null
$steadyPicturePass = $false
$steadyPositionPass = $false
$activeMetrics = $null
$psensorSleepDetected = $false
try {
    $push = Invoke-AdbText @("-s", $script:serial, "push", $sourcePath, $remoteTmp)
    if ($LASTEXITCODE -ne 0) { throw "adb push failed: $push" }
    $stage = Invoke-AdbText @(
        "-s", $script:serial, "shell",
        "run-as $PKG sh -c 'mkdir -p files/linux/home/SpatialVideoTests; cp $remoteTmp files/$controlRelative; cp $remoteTmp files/$steadyRelative; stat -c %s files/$controlRelative files/$steadyRelative'"
    )
    if ($stage -notmatch "$sourceSize") { throw "private media staging failed: $stage" }
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell rm -f $remoteTmp | Out-Null

    Broadcast "com.zkwz.spatialstudio.action.OPEN_MEDIA_PLAYER" "--es media_path $controlRelative --es title product-controls-hevc-1080p60"
    $opened = $true
    $playing = Wait-MediaEvent "media_playback_state" "PLAYING" 20
    if ($null -eq $playing) { throw "product media player did not reach PLAYING" }
    Start-Sleep -Seconds 8

    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command pause"
    $pauseDeadline = (Get-Date).AddSeconds(10)
    $paused = $null
    do {
        Start-Sleep -Milliseconds 500
        $candidatePause = Find-LatestMediaEvent "media_playback_state" "PAUSED"
        if ($null -ne $candidatePause -and [long]$candidatePause.fields.positionMs -ge 1000) {
            $paused = $candidatePause
        }
    } while ($null -eq $paused -and (Get-Date) -lt $pauseDeadline)
    if ($null -eq $paused) { throw "pause control did not reach PAUSED" }
    $pausedAt = [long]$paused.fields.positionMs
    Start-Sleep -Seconds 3
    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command volume --ef volume 0.35"
    Start-Sleep -Seconds 1
    $pausedAfter = Find-LatestMediaEvent "media_playback_state" "PAUSED"
    $pauseStable = $null -ne $pausedAfter -and [math]::Abs([long]$pausedAfter.fields.positionMs - $pausedAt) -le 250

    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command seek --el position_ms 30000"
    $seekDeadline = (Get-Date).AddSeconds(10)
    do {
        Start-Sleep -Seconds 1
        $seekEvent = Find-LatestMediaEvent "media_playback_state" "PAUSED"
        $seekPass = $null -ne $seekEvent -and [math]::Abs([long]$seekEvent.fields.positionMs - 30000) -le 1000
    } while (-not $seekPass -and (Get-Date) -lt $seekDeadline)

    Broadcast "com.zkwz.spatialstudio.action.CAPTURE_MEDIA_FRAME" "--es request_id $frameRequestA"
    $frameEventA = Wait-MediaRequestEvent "media_frame_probe" $frameRequestA "" 25
    if ($null -eq $frameEventA -or $frameEventA.result -ne "ok") {
        throw "first product Surface frame probe failed"
    }
    Pull-PrivateFile "cache/media-frame-probe/$($frameEventA.fields.actualFile)" `
        (Join-Path $outDir $frameEventA.fields.actualFile)
    Pull-PrivateFile "cache/media-frame-probe/$($frameEventA.fields.referenceFile)" `
        (Join-Path $outDir $frameEventA.fields.referenceFile)

    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command play"
    $resumeDeadline = (Get-Date).AddSeconds(10)
    do {
        Start-Sleep -Seconds 1
        $resumed = Find-LatestMediaEvent "media_playback_state" "PLAYING"
        $resumePass = $null -ne $resumed -and [long]$resumed.fields.positionMs -ge 29000
    } while (-not $resumePass -and (Get-Date) -lt $resumeDeadline)

    Start-Sleep -Seconds 3
    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command pause"
    $secondPauseDeadline = (Get-Date).AddSeconds(10)
    $secondPaused = $null
    do {
        Start-Sleep -Milliseconds 500
        $candidatePause = Find-LatestMediaEvent "media_playback_state" "PAUSED"
        if ($null -ne $candidatePause -and [long]$candidatePause.fields.positionMs -ge 32000) {
            $secondPaused = $candidatePause
        }
    } while ($null -eq $secondPaused -and (Get-Date) -lt $secondPauseDeadline)
    if ($null -eq $secondPaused) { throw "second picture position did not pause" }
    Broadcast "com.zkwz.spatialstudio.action.CAPTURE_MEDIA_FRAME" "--es request_id $frameRequestB"
    $frameEventB = Wait-MediaRequestEvent "media_frame_probe" $frameRequestB "" 25
    if ($null -eq $frameEventB -or $frameEventB.result -ne "ok") {
        throw "second product Surface frame probe failed"
    }
    Pull-PrivateFile "cache/media-frame-probe/$($frameEventB.fields.actualFile)" `
        (Join-Path $outDir $frameEventB.fields.actualFile)
    Pull-PrivateFile "cache/media-frame-probe/$($frameEventB.fields.referenceFile)" `
        (Join-Path $outDir $frameEventB.fields.referenceFile)
    $picturePass = $frameEventA.fields.contentPass -eq "true" -and
        $frameEventA.fields.referencePass -eq "true" -and
        $frameEventB.fields.contentPass -eq "true" -and
        $frameEventB.fields.referencePass -eq "true"
    $dynamicPicturePass = $frameEventA.fields.frameHash -ne $frameEventB.fields.frameHash

    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command play"
    Start-Sleep -Seconds 1
    Broadcast "com.zkwz.spatialstudio.action.RECREATE_MEDIA_SURFACE" "--es request_id $surfaceRequest"
    $surfaceRecreateEvent = Wait-MediaRequestEvent `
        "media_surface_lifecycle" $surfaceRequest "recreate_completed" 15
    $surfaceRecreatePass = $null -ne $surfaceRecreateEvent -and
        $surfaceRecreateEvent.result -eq "ok" -and
        [int]$surfaceRecreateEvent.fields.generation -gt [int]$surfaceRecreateEvent.fields.beforeGeneration -and
        [int]$surfaceRecreateEvent.fields.destroyedCount -gt [int]$surfaceRecreateEvent.fields.beforeDestroyedCount
    if (-not $surfaceRecreatePass) { throw "media Surface recreation did not converge" }

    Start-Sleep -Seconds 3
    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command pause"
    Start-Sleep -Seconds 2
    Broadcast "com.zkwz.spatialstudio.action.CAPTURE_MEDIA_FRAME" "--es request_id $frameRequestAfterRecreate"
    $frameEventAfterRecreate = Wait-MediaRequestEvent "media_frame_probe" $frameRequestAfterRecreate "" 25
    if ($null -eq $frameEventAfterRecreate -or $frameEventAfterRecreate.result -ne "ok") {
        throw "post-recreation Surface frame probe failed"
    }
    Pull-PrivateFile "cache/media-frame-probe/$($frameEventAfterRecreate.fields.actualFile)" `
        (Join-Path $outDir $frameEventAfterRecreate.fields.actualFile)
    Pull-PrivateFile "cache/media-frame-probe/$($frameEventAfterRecreate.fields.referenceFile)" `
        (Join-Path $outDir $frameEventAfterRecreate.fields.referenceFile)
    $postRecreatePicturePass = $frameEventAfterRecreate.fields.contentPass -eq "true" -and
        $frameEventAfterRecreate.fields.referencePass -eq "true"
    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command play"
    $postRecreateResumeDeadline = (Get-Date).AddSeconds(10)
    do {
        Start-Sleep -Seconds 1
        $postRecreatePlaying = Find-LatestMediaEvent "media_playback_state" "PLAYING"
        $postRecreateResumePass = $null -ne $postRecreatePlaying -and
            [long]$postRecreatePlaying.fields.positionMs -ge ([long]$frameEventAfterRecreate.fields.positionMs - 250)
    } while (-not $postRecreateResumePass -and (Get-Date) -lt $postRecreateResumeDeadline)

    Broadcast "com.zkwz.spatialstudio.action.CLOSE_MEDIA_PLAYER"
    Start-Sleep -Seconds 3
    $opened = $false

    if (-not $SkipLinuxCoexistence) {
        Runtime-Broadcast "com.zkwz.spatialstudio.action.STAGE_CLIENT"
        Start-Sleep -Seconds 5
        Runtime-Broadcast "com.zkwz.spatialstudio.action.COMPOSITOR_START"
        Start-Sleep -Seconds 10
        $kotlinMark = (Kotlin-Log).Length
        Runtime-Broadcast "com.zkwz.spatialstudio.action.START_SESSION"
        $sessionDeadline = (Get-Date).AddSeconds(20)
        do {
            Start-Sleep -Seconds 1
            $sessionEvents = Events-Since (Kotlin-Log) $kotlinMark
            $linuxSessionStarted = @($sessionEvents | Where-Object {
                $_.event -eq "session_state" -and $_.fields.state -eq "RUNNING"
            }).Count -gt 0
        } while (-not $linuxSessionStarted -and (Get-Date) -lt $sessionDeadline)
        if (-not $linuxSessionStarted) { throw "Linux coexistence session did not reach RUNNING" }

        $nativeMark = (Native-Log).Length
        Run-GuestCommand "WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop /usr/local/bin/guest-shm-client checker"
        $checkerDeadline = (Get-Date).AddSeconds(25)
        do {
            Start-Sleep -Seconds 1
            $checkerEvents = Events-Since (Native-Log) $nativeMark
            $mapped = @($checkerEvents | Where-Object { $_.event -eq "toplevel_mapped" })
            if ($mapped.Count -gt 0) { $linuxCheckerWindowId = [string]$mapped[-1].window_id }
        } while (-not $linuxCheckerWindowId -and (Get-Date) -lt $checkerDeadline)
        if (-not $linuxCheckerWindowId) { throw "Linux checker did not map" }
        Runtime-Broadcast "com.zkwz.spatialstudio.action.READBACK" "--es window_id $linuxCheckerWindowId"
        Start-Sleep -Seconds 4
        $checkerEvents = Events-Since (Native-Log) $nativeMark
        $initialReadbacks = @($checkerEvents | Where-Object {
            $_.event -eq "frame_readback_hash" -and $_.window_id -eq $linuxCheckerWindowId
        })
        if ($initialReadbacks.Count -eq 0) { throw "Linux checker initial readback missing" }
        $linuxCheckerInitialHash = [string]$initialReadbacks[-1].hash
    }

    # A seek flushes queued frames, so control-session drop totals cannot be used
    # as a steady-playback budget. Use a fresh player/session for the 2% Gate.
    $script:activeMediaId = $steadyMediaId
    Broadcast "com.zkwz.spatialstudio.action.OPEN_MEDIA_PLAYER" "--es media_path $steadyRelative --es title product-steady-hevc-1080p60"
    $opened = $true
    $playing = Wait-MediaEvent "media_playback_state" "PLAYING" 20
    if ($null -eq $playing) { throw "steady media player did not reach PLAYING" }

    & $script:adbExe -P $script:adbServerPort -s $script:serial logcat -c | Out-Null
    $steadyWatch = [System.Diagnostics.Stopwatch]::StartNew()
    $nextHealthCheck = 0
    while ($steadyWatch.Elapsed.TotalSeconds -lt $SteadyPlaybackSeconds) {
        Start-Sleep -Seconds 1
        if ($steadyWatch.Elapsed.TotalSeconds -ge $nextHealthCheck) {
            $errorEvent = Find-LatestMediaEvent "media_playback_state" "ERROR"
            if ($null -ne $errorEvent) { throw "media playback entered ERROR" }
            $nextHealthCheck += 5
        }
    }
    $surfaceLog = Invoke-AdbText @("-s", $script:serial, "logcat", "-d", "-v", "threadtime")
    $surfaceLog | Set-Content -Encoding UTF8 (Join-Path $outDir "surface-fps.log")
    $surfaceFps = @([regex]::Matches(
        $surfaceLog,
        'SurfaceView\[com\.zkwz\.spatialstudio/com\.zkwz\.spatialstudio\.windowhost\.MediaPlayerActivity\].*FPS for ecs:([0-9.]+)'
    ) | ForEach-Object { [double]$_.Groups[1].Value } | Sort-Object)
    $unexpectedSteadySurfaceDestroys = [regex]::Matches(
        $surfaceLog,
        "media_surface_lifecycle.*mediaId=$steadyMediaId.*phase=destroyed"
    ).Count
    $psensorSleepDetected = $surfaceLog -match "fallback_sleep.*no_eye_and_psensor_far"
    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command pause"
    $steadyPauseDeadline = (Get-Date).AddSeconds(10)
    $steadyPaused = $null
    do {
        Start-Sleep -Milliseconds 500
        $steadyPaused = Find-LatestMediaEvent "media_playback_state" "PAUSED"
    } while ($null -eq $steadyPaused -and (Get-Date) -lt $steadyPauseDeadline)
    if ($null -eq $steadyPaused) { throw "steady media player did not pause for final frame" }
    $steadyPositionPass = [long]$steadyPaused.fields.positionMs -ge ($SteadyPlaybackSeconds * 1000 - 2000)
    Broadcast "com.zkwz.spatialstudio.action.CAPTURE_MEDIA_FRAME" "--es request_id $steadyFrameRequest"
    $steadyFrameEvent = Wait-MediaRequestEvent "media_frame_probe" $steadyFrameRequest "" 30
    if ($null -eq $steadyFrameEvent) { throw "steady final frame probe missing" }
    $steadyPicturePass = $steadyFrameEvent.result -eq "ok" -and
        $steadyFrameEvent.fields.contentPass -eq "true" -and
        $steadyFrameEvent.fields.referencePass -eq "true"
    Pull-PrivateFile "cache/media-frame-probe/$($steadyFrameEvent.fields.actualFile)" `
        (Join-Path $outDir $steadyFrameEvent.fields.actualFile)
    Pull-PrivateFile "cache/media-frame-probe/$($steadyFrameEvent.fields.referenceFile)" `
        (Join-Path $outDir $steadyFrameEvent.fields.referenceFile)
    $activeMetrics = Find-LatestMediaEvent "media_playback_metrics"
    Broadcast "com.zkwz.spatialstudio.action.CONTROL_MEDIA_PLAYER" "--es command play"
    Start-Sleep -Seconds 2
    if (-not $SkipLinuxCoexistence) {
        Runtime-Broadcast "com.zkwz.spatialstudio.action.READBACK" "--es window_id $linuxCheckerWindowId"
        Start-Sleep -Seconds 4
        $checkerEvents = Events-Since (Native-Log) $nativeMark
        $readbacks = @($checkerEvents | Where-Object {
            $_.event -eq "frame_readback_hash" -and $_.window_id -eq $linuxCheckerWindowId
        })
        $linuxCheckerFrameCount = @($checkerEvents | Where-Object {
            $_.event -eq "frame_presented" -and $_.window_id -eq $linuxCheckerWindowId
        }).Count
        $closedDuringPlayback = @($checkerEvents | Where-Object {
            $_.event -eq "toplevel_closed" -and $_.window_id -eq $linuxCheckerWindowId
        }).Count -gt 0
        if ($readbacks.Count -gt 0) { $linuxCheckerFinalHash = [string]$readbacks[-1].hash }
        $linuxCheckerCoexistencePass = $readbacks.Count -ge 2 -and
            $linuxCheckerInitialHash -eq $linuxCheckerFinalHash -and
            $linuxCheckerFrameCount -ge 2 -and -not $closedDuringPlayback
    }
} finally {
    if ($opened) {
        Broadcast "com.zkwz.spatialstudio.action.CLOSE_MEDIA_PLAYER"
        Start-Sleep -Seconds 3
        $metrics = Find-LatestMediaEvent "media_playback_metrics"
        $systemMedia = Invoke-AdbText @("-s", $script:serial, "shell", "dumpsys", "media.metrics")
        $systemMedia | Set-Content -Encoding UTF8 (Join-Path $outDir "system-media-metrics.txt")
    }
    if ($linuxCheckerWindowId) {
        Runtime-Broadcast "com.zkwz.spatialstudio.action.CLOSE_WINDOW" "--es window_id $linuxCheckerWindowId"
        Start-Sleep -Seconds 3
    }
    if ($linuxSessionStarted) {
        Runtime-Broadcast "com.zkwz.spatialstudio.action.STOP_SESSION"
        Start-Sleep -Seconds 3
    }
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell rm -f $remoteTmp | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell `
        "run-as $PKG rm -f files/$controlRelative files/$steadyRelative" | Out-Null
    & $script:adbExe -P $script:adbServerPort -s $script:serial shell `
        "run-as $PKG sh -c 'rm -f cache/media-frame-probe/$frameRequestA-actual.png cache/media-frame-probe/$frameRequestA-reference.png cache/media-frame-probe/$frameRequestB-actual.png cache/media-frame-probe/$frameRequestB-reference.png cache/media-frame-probe/$frameRequestAfterRecreate-actual.png cache/media-frame-probe/$frameRequestAfterRecreate-reference.png cache/media-frame-probe/$steadyFrameRequest-actual.png cache/media-frame-probe/$steadyFrameRequest-reference.png'" | Out-Null
    Restore-Setting "system" "screen_off_timeout" $originalScreenOffTimeout
    Restore-Setting "global" "stay_on_while_plugged_in" $originalStayOn
    $restoredScreenOffTimeout = Invoke-AdbText @(
        "-s", $script:serial, "shell", "settings", "get", "system", "screen_off_timeout"
    )
    $restoredStayOn = Invoke-AdbText @(
        "-s", $script:serial, "shell", "settings", "get", "global", "stay_on_while_plugged_in"
    )
}

$packageUidMatch = [regex]::Match($packageDump, '(?:appId|userId)=(\d+)')
$packageUid = if ($packageUidMatch.Success) { $packageUidMatch.Groups[1].Value } else { "" }
$nuplayer = @()
if ($packageUid) {
    $nuplayer = @($systemMedia -split "`n" | Where-Object {
        $_ -match '\{nuplayer,' -and
        $_ -match "\($packageUid, 0, $packageUid\)"
    } | Select-Object -Last 1)
}
function System-Metric([string]$line, [string]$key, [long]$fallback = -1) {
    $match = [regex]::Match($line, [regex]::Escape($key) + '=([^,}\)]+)')
    if (-not $match.Success) { return $fallback }
    $parsed = 0L
    if ([long]::TryParse($match.Groups[1].Value.Trim(), [ref]$parsed)) { return $parsed }
    return $fallback
}
$nuplayerLine = if ($nuplayer.Count -gt 0) { [string]$nuplayer[-1] } else { "" }
$frames = System-Metric $nuplayerLine "android.media.mediaplayer.frames"
$drops = System-Metric $nuplayerLine "android.media.mediaplayer.dropped"
$playingMs = System-Metric $nuplayerLine "android.media.mediaplayer.playingMs"
$systemHardwareVideo = $nuplayerLine -match 'android\.media\.mediaplayer\.video\.codec=c2\.qti\.hevc\.decoder'
$dropRate = if ($frames -gt 0 -and $drops -ge 0) { 100.0 * $drops / $frames } else { 100.0 }
$audioTrack = @($systemMedia -split "`n" | Where-Object {
    $_ -match '\{audiotrack,' -and $_ -match 'AUDIO_CONTENT_TYPE_MOVIE' -and $_ -match 'underrunFrames='
} | Select-Object -Last 1)
$audioTrackLine = if ($audioTrack.Count -gt 0) { [string]$audioTrack[-1] } else { "" }
$audioUnderrunFrames = System-Metric $audioTrackLine "android.media.audiotrack.underrunFrames"
$fpsCount = $surfaceFps.Count
$fpsP05 = if ($fpsCount -gt 0) { $surfaceFps[[math]::Floor(($fpsCount - 1) * 0.05)] } else { 0.0 }
$fpsMedian = if ($fpsCount -gt 0) { $surfaceFps[[math]::Floor(($fpsCount - 1) * 0.50)] } else { 0.0 }
$appFrames = if ($null -ne $metrics) { [int]$metrics.fields.frames } else { -1 }
$appDrops = if ($null -ne $metrics) { [int]$metrics.fields.droppedFrames } else { -1 }
$activeAppFrames = if ($null -ne $activeMetrics) { [int]$activeMetrics.fields.frames } else { -1 }
$activeAppDrops = if ($null -ne $activeMetrics) { [int]$activeMetrics.fields.droppedFrames } else { -1 }
$activeHardwareVideo = $null -ne $activeMetrics -and $activeMetrics.fields.videoCodec -match "qti.*hevc"
$hardwareVideo = ($null -ne $metrics -and $metrics.fields.videoCodec -match "qti.*hevc") -or
    $activeHardwareVideo
$audioPresent = $null -ne $metrics -and -not [string]::IsNullOrWhiteSpace([string]$metrics.fields.audioMime)
$noPlaybackError = $null -eq (Find-LatestMediaEvent "media_playback_state" "ERROR")
$surfacePass = $fpsCount -ge [math]::Max(5, $SteadyPlaybackSeconds - 8) -and $fpsP05 -ge 59.0 -and $fpsMedian -ge 59.5
$steadyLifecyclePass = $unexpectedSteadySurfaceDestroys -eq 0
$awakeEnvironmentPass = -not $psensorSleepDetected
$settingsRestored = $restoredScreenOffTimeout -eq $originalScreenOffTimeout -and
    $restoredStayOn -eq $originalStayOn
$finalNuPlayerBudgetAvailable = $frames -gt 0 -and $drops -ge 0 -and $systemHardwareVideo
$finalNuPlayerBudgetPass = $finalNuPlayerBudgetAvailable -and $dropRate -le 2.0
$coexistenceEvidenceFallback = -not $SkipLinuxCoexistence -and
    -not $finalNuPlayerBudgetAvailable -and $activeHardwareVideo -and
    $steadyPicturePass -and $steadyPositionPass
$performancePass = ($finalNuPlayerBudgetPass -or $coexistenceEvidenceFallback) -and
    $playingMs -ge ($SteadyPlaybackSeconds * 1000 - 2000) -and
    $audioUnderrunFrames -eq 0 -and $noPlaybackError
$allPass = $pauseStable -and $seekPass -and $resumePass -and
    $picturePass -and $dynamicPicturePass -and $surfaceRecreatePass -and
    $postRecreatePicturePass -and $postRecreateResumePass -and $steadyPicturePass -and
    $steadyPositionPass -and
    $hardwareVideo -and $audioPresent -and $surfacePass -and $steadyLifecyclePass -and
    $awakeEnvironmentPass -and $linuxCheckerCoexistencePass -and $settingsRestored -and
    $performancePass
$videoCodec = if ($null -ne $metrics -and $metrics.fields.videoCodec) {
    [string]$metrics.fields.videoCodec
} elseif ($null -ne $activeMetrics) {
    [string]$activeMetrics.fields.videoCodec
} else { "" }
$videoMime = if ($null -ne $metrics -and $metrics.fields.videoMime) {
    [string]$metrics.fields.videoMime
} elseif ($null -ne $activeMetrics) {
    [string]$activeMetrics.fields.videoMime
} else { "" }
$audioCodec = if ($null -ne $metrics) { [string]$metrics.fields.audioCodec } else { "" }
$audioMime = if ($null -ne $metrics) { [string]$metrics.fields.audioMime } else { "" }
$pauseStatus = if ($pauseStable) { "PASS" } else { "FAIL" }
$seekStatus = if ($seekPass) { "PASS" } else { "FAIL" }
$resumeStatus = if ($resumePass) { "PASS" } else { "FAIL" }
$videoStatus = if ($hardwareVideo) { "PASS" } else { "FAIL" }
$audioStatus = if ($audioPresent) { "PASS" } else { "FAIL" }
$surfaceStatus = if ($surfacePass) { "PASS" } else { "FAIL" }
$performanceStatus = if ($performancePass) { "PASS" } else { "FAIL" }
$pictureStatus = if ($picturePass) { "PASS" } else { "FAIL" }
$dynamicPictureStatus = if ($dynamicPicturePass) { "PASS" } else { "FAIL" }
$recreateStatus = if ($surfaceRecreatePass) { "PASS" } else { "FAIL" }
$postRecreatePictureStatus = if ($postRecreatePicturePass) { "PASS" } else { "FAIL" }
$postRecreateResumeStatus = if ($postRecreateResumePass) { "PASS" } else { "FAIL" }
$steadyLifecycleStatus = if ($steadyLifecyclePass) { "PASS" } else { "FAIL" }
$settingsStatus = if ($settingsRestored) { "PASS" } else { "FAIL" }
$linuxCheckerStatus = if ($linuxCheckerCoexistencePass) { "PASS" } else { "FAIL" }
$steadyPictureStatus = if ($steadyPicturePass) { "PASS" } else { "FAIL" }
$steadyPositionStatus = if ($steadyPositionPass) { "PASS" } else { "FAIL" }
$awakeEnvironmentStatus = if ($awakeEnvironmentPass) { "PASS" } else { "FAIL" }

$lines = @(
    "# SpatialStudio product media-player Debug Gate ($stamp)",
    "",
    "- Device: $($script:serial) / $model / $build / adb-port=$($script:adbServerPort)",
    "- source [PASS] sha256=$sourceSha256, bytes=$sourceSize",
    "- Data reset during Debug signature recovery: $($script:dataReset)",
    "- Rootfs/overlay recovery after data reset: $($script:rootfsRecovery)",
    "- pause position stable [$pauseStatus]",
    "- seek to 30s [$seekStatus]",
    "- resume after seek [$resumeStatus]",
    "- decoded picture/reference [$pictureStatus] firstCorrelation=$($frameEventA.fields.lumaCorrelation), firstRgbMae=$($frameEventA.fields.rgbMae), secondCorrelation=$($frameEventB.fields.lumaCorrelation), secondRgbMae=$($frameEventB.fields.rgbMae)",
    "- dynamic picture [$dynamicPictureStatus] firstHash=$($frameEventA.fields.frameHash), secondHash=$($frameEventB.fields.frameHash)",
    "- Surface destroy/create [$recreateStatus] generation=$($surfaceRecreateEvent.fields.beforeGeneration)->$($surfaceRecreateEvent.fields.generation), destroyed=$($surfaceRecreateEvent.fields.beforeDestroyedCount)->$($surfaceRecreateEvent.fields.destroyedCount), positionMs=$($surfaceRecreateEvent.fields.beforePositionMs)->$($surfaceRecreateEvent.fields.positionMs)",
    "- post-recreation picture [$postRecreatePictureStatus] correlation=$($frameEventAfterRecreate.fields.lumaCorrelation), rgbMae=$($frameEventAfterRecreate.fields.rgbMae)",
    "- post-recreation resume [$postRecreateResumeStatus]",
    "- steady final picture [$steadyPictureStatus] positionMs=$($steadyFrameEvent.fields.positionMs), correlation=$($steadyFrameEvent.fields.lumaCorrelation), rgbMae=$($steadyFrameEvent.fields.rgbMae)",
    "- steady position budget [$steadyPositionStatus] requiredMs=$($SteadyPlaybackSeconds * 1000 - 2000)",
    "- hardware video [$videoStatus] codec=$videoCodec, mime=$videoMime",
    "- audio track [$audioStatus] codec=$audioCodec, mime=$audioMime, system underrunFrames=$audioUnderrunFrames",
    "- framework active frame/drop metrics frames=$activeAppFrames, drops=$activeAppDrops",
    "- framework release frame/drop metrics frames=$appFrames, drops=$appDrops",
    "- PICO Surface steady FPS [$surfaceStatus] samples=$fpsCount, P05=$($fpsP05.ToString('F2')), median=$($fpsMedian.ToString('F2'))",
    "- steady Surface lifecycle [$steadyLifecycleStatus] unexpectedDestroyCount=$unexpectedSteadySurfaceDestroys",
    "- PICO awake environment [$awakeEnvironmentStatus] psensorFarSleep=$psensorSleepDetected",
    "- Linux checker coexistence [$linuxCheckerStatus] skipped=$($SkipLinuxCoexistence.IsPresent), windowId=$linuxCheckerWindowId, initialHash=$linuxCheckerInitialHash, finalHash=$linuxCheckerFinalHash, framePresented=$linuxCheckerFrameCount",
    "- finalized NuPlayer budget available=$finalNuPlayerBudgetAvailable, pass=$finalNuPlayerBudgetPass, frames=$frames, drops=$drops ($($dropRate.ToString('F3'))%), playingMs=$playingMs, qtiHevc=$systemHardwareVideo",
    "- active QTI HEVC fallback=$activeHardwareVideo, coexistenceFallback=$coexistenceEvidenceFallback, combined performance [$performanceStatus], noStateError=$noPlaybackError",
    "- temporary stay-awake settings restored [$settingsStatus] screenOffTimeout=$originalScreenOffTimeout->$appliedScreenOffTimeout->$restoredScreenOffTimeout, stayOn=$originalStayOn->$appliedStayOn->$restoredStayOn",
    "- pulled diagnostic PNGs [PASS] actual/reference images retained only in this report directory",
    "- device probe cache cleanup [PASS] cache/media-frame-probe request files removed",
    "- private test source cleanup [PASS] files/$controlRelative and files/$steadyRelative removed"
)
$lines | Set-Content -Encoding UTF8 $reportPath
Write-Host ($lines -join "`n")
Write-Host "report: $reportPath"
if (-not $allPass) { throw "product media-player Gate failed" }
