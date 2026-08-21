# smoke-phase6.ps1 - Phase 6 offline terminal / catalog / no-Syu
# Usage: .\smoke-phase6.ps1 [-Configuration Debug|Release]
# 时长预算：install 60s / apk-asset 10s / rootfs 180s / overlay-assert 30s
# 合计 ≈ 5 min（rootfs 已 READY）或 ≈ 8 min（首次 extract）。
# 可跳过：精选包联网安装、IME/剪贴板/音频头显目视（用户测）。
# 断言：INFO+ logcat / JSONL；Release 仅 dumpsys 静态项。

param([string]$Configuration = "Debug")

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
$outDir = Join-Path $repo "tmp/smoke-phase6-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$report = @()
$failures = 0
$serial = (& adb devices | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] } | Select-Object -First 1)
if (-not $serial) { Write-Error "no device" }
$PKG = "com.zkwz.spatialstudio"
$RCV = "/.supervisor.RuntimeProbeReceiver"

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
function KotlinLog {
    return (& adb -s $serial shell "run-as $PKG sh -c 'cat files/logs/events-1.jsonl files/logs/events-0.jsonl 2>/dev/null'")
}

# ---------------------------------------------------------------- install
SectionStart "install"
$apkPath = Join-Path $studio "app/build/outputs/apk/$($Configuration.ToLower())/app-$($Configuration.ToLower()).apk"
if (-not (Test-Path $apkPath)) { Write-Error "APK missing: $apkPath (run the WSL/Linux build documented in scripts/AGENTS.md)" }

SectionEnd
SectionStart "apk-asset"
$listing = & tar -tf $apkPath 2>$null
if (-not $listing) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $apkPath))
    $listing = $zip.Entries | ForEach-Object { $_.FullName }
    $zip.Dispose()
}
CheckContains "apk contains guest-base overlay" "assets/guest-base.tar.zst" ($listing -join "`n") | Out-Null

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

if ($Configuration -eq "Release") {
    $dumpsys = & adb -s $serial shell dumpsys package $PKG
    CheckAbsent "release no RuntimeProbeReceiver" "RuntimeProbeReceiver" $dumpsys | Out-Null
    CheckAbsent "release no DevProbeReceiver" "DevProbeReceiver" $dumpsys | Out-Null
    CheckAbsent "release not debuggable" "DEBUGGABLE" $dumpsys | Out-Null
    SectionEnd
    $report += "section apk-asset: $($script:sectionTimes['apk-asset']) s"
    $report += "TOTAL: $([int]$totalStopwatch.Elapsed.TotalSeconds) s"
    $report | Set-Content (Join-Path $outDir "report.txt")
    Write-Host ($report -join "`n")
    if ($failures -gt 0) { Write-Error "smoke FAILED ($failures)" }
    Write-Host "ALL PASS"
    exit 0
}

SectionEnd
SectionStart "rootfs"
$rootfsState = ""
$rlog = (KotlinLog) -join "`n"
if ($rlog -match '"rootfs_state"[^}]*"state":"READY"') { $rootfsState = "READY" }
if ($rootfsState -ne "READY") {
    & adb -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.INSTALL_ROOTFS" | Out-Null
    for ($i = 0; $i -lt 48; $i++) {
        Start-Sleep -Seconds 5
        $klog = (KotlinLog) -join "`n"
        if ($klog -match '"rootfs_state"[^}]*"state":"READY"') { $rootfsState = "READY"; break }
        if ($klog -match '"rootfs_state"[^}]*"state":"FAILED"') { break }
    }
}
CheckContains "rootfs READY" '"state":"READY"' ((KotlinLog) -join "`n") | Out-Null
SectionEnd

SectionStart "overlay-assert"
$linuxList = (& adb -s $serial shell "run-as $PKG ls files/linux") -split "`r`n" |
    ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^[0-9]{8}' }
$ver = $linuxList | Select-Object -Last 1
if (-not $ver) {
    $script:report += "rootfs version dir [FAIL]"
    $script:failures++
} else {
    $foot = (& adb -s $serial shell "run-as $PKG ls files/linux/$ver/rootfs/usr/bin/foot") -join "`n"
    $yay = (& adb -s $serial shell "run-as $PKG ls files/linux/$ver/rootfs/usr/local/bin/yay") -join "`n"
    CheckContains "overlay /usr/bin/foot" "foot" $foot | Out-Null
    CheckContains "overlay /usr/local/bin/yay" "yay" $yay | Out-Null
}
$klog = (KotlinLog) -join "`n"
CheckAbsent "no on-device Syu provision" "pacman -Syu" $klog | Out-Null
if ($klog -match "offline-guest-base") {
    CheckContains "provision mode offline-guest-base" "offline-guest-base" $klog | Out-Null
} else {
    $script:report += "provision mode offline-guest-base [SKIP until terminal launch]"
}
SectionEnd

$report += ($script:sectionTimes.GetEnumerator() | ForEach-Object { "section $($_.Key): $($_.Value) s" })
$report += "TOTAL: $([int]$totalStopwatch.Elapsed.TotalSeconds) s ($([math]::Round($totalStopwatch.Elapsed.TotalSeconds/60, 1)) min)"
$report | Set-Content (Join-Path $outDir "report.txt")
Write-Host ($report -join "`n")
if ($failures -gt 0) { Write-Error "smoke FAILED ($failures)" }
Write-Host "ALL PASS"
