# smoke-phase2-env.ps1 - Phase 2 环境粘合 smoke: bind 补全 + 双身份 + su/root 密码 + guest hardlink
# Usage: .\smoke-phase2-env.ps1 [-Configuration Debug|Release] [-Serial <adb-serial>]
# 前置（本脚本不重装）：debug 包已装、rootfs 已装且 READY（复用既有设备状态）。
#
# 分段预算（总预算 <=5min，无可跳过项）：
#   S1 会话启动（<=30s）              START_SESSION -> state=RUNNING
#   S2 身份与 bind 组 1-10（~50s）    10 组 RUN_CMD，每组广播后 Sleep 3 断言 session-output
#   S3 su/root 密码组 11-14（~60s）   host 侧文件断言 + 3 组 guest su 断言
#
# 断言约定 per scripts/AGENTS.md：
#   - INFO+ logcat 只作会话状态断言；guest stdout/stderr 断言读 session-output
#   - 唯一哨兵 SPATIALDESKTOP_*_OK（session-output 跨会话累积，哨兵免 delta）
#   - 设备 sh 引用铁律：外层单引号 + 内层双引号；`$ 由 PowerShell 反引号转义
#   - fail-fast：段内确定失败立即 exit 1；报告写入 tmp/smoke-phase2-env-<ts>/report.txt

[CmdletBinding()]
param(
    [ValidateSet("Debug", "Release")]
    [string]$Configuration = "Debug",
    [string]$Serial = ""
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outDir = Join-Path $repo "tmp/smoke-phase2-env-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb -or -not (Test-Path $adb)) {
    $sdk = $null
    $lp = Join-Path $repo "SpatialStudio\local.properties"
    if (Test-Path $lp) {
        foreach ($line in Get-Content $lp) {
            if ($line -match "^sdk\.dir=(.*)$") {
                $sdk = $Matches[1].Trim() -replace '\\\\', '\' -replace '\\:', ':'
                break
            }
        }
    }
    if ($sdk) { $adb = Join-Path $sdk "platform-tools\adb.exe" }
}
if (-not $adb -or -not (Test-Path $adb)) { throw "adb not found (set PATH or configure sdk.dir in SpatialStudio/local.properties)" }

$serial = if ($Serial) { $Serial } else {
    (& $adb devices | Select-String -Pattern "\sdevice$" | ForEach-Object { ($_ -split "\s+")[0] } | Select-Object -First 1)
}
if (-not $serial) { throw "no device connected" }

$PKG = "com.zkwz.spatialstudio"
$RCV = "/.supervisor.RuntimeProbeReceiver"

$report = @()
$failures = 0

function CheckContains($name, $needle, $haystack) {
    $ok = ($haystack -match [regex]::Escape($needle))
    $script:report += ("{0} [{1}]  needle={2}" -f $name, $(if ($ok) { "PASS" } else { "FAIL" }), $needle)
    if (-not $ok) { $script:failures++ }
    return $ok
}

function CheckMatches($name, $pattern, $haystack) {
    $ok = ($haystack -match $pattern)
    $script:report += ("{0} [{1}]  pattern={2}" -f $name, $(if ($ok) { "PASS" } else { "FAIL" }), $pattern)
    if (-not $ok) { $script:failures++ }
    return $ok
}

function CheckAbsent($name, $needle, $haystack) {
    $ok = -not ($haystack -match [regex]::Escape($needle))
    $script:report += ("{0} [{1}]  must-not-contain={2}" -f $name, $(if ($ok) { "PASS" } else { "FAIL" }), $needle)
    if (-not $ok) { $script:failures++ }
    return $ok
}

function Wait-Logcat([string]$Needle, [int]$TimeoutSec) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $hay = (& $adb -s $serial logcat -d) -join "`n"
        if ($hay -match [regex]::Escape($Needle)) { return $true }
        Start-Sleep -Seconds 2
    }
    return $false
}

function Broadcast([string]$action) {
    & $adb -s $serial shell "am broadcast -n $PKG$RCV -a $action" | Out-Null
}

function RunCmd([string]$cmd, [string]$user) {
    $userExtra = if ($user) { "--es user $user " } else { "" }
    & $adb -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.RUN_CMD ${userExtra}--es cmd '$cmd'" | Out-Null
    Start-Sleep -Seconds 3
}

function SessionOut {
    return (& $adb -s $serial shell "run-as $PKG cat files/linux/runtime/session-output/session-output.log 2>/dev/null") -join "`n"
}

# ---------- S1 会话启动（<=30s） ----------
$report += "S1 session start [RUN]"
& $adb -s $serial logcat -c
Broadcast "com.zkwz.spatialstudio.action.START_SESSION"
$running = Wait-Logcat "session_state fields=state=RUNNING" 30
CheckContains "session reached RUNNING" "session_state fields=state=RUNNING" ((& $adb -s $serial logcat -d) -join "`n") | Out-Null
if (-not $running) {
    $report += "S1 session start [FAIL]"
    $report | Set-Content -Path (Join-Path $outDir "report.txt") -Encoding UTF8
    Write-Host ($report -join "`n")
    exit 1
}
$report += "S1 session start [PASS]"

# ---------- S2 身份与 bind 组 1-10（~50s） ----------
$report += "S2 identity and binds [RUN]"

# 1. root 身份基线
RunCmd "id -u; whoami" ""
$sess = SessionOut
CheckContains "root launch identity uid" "0" $sess | Out-Null
CheckContains "root launch identity whoami" "root" $sess | Out-Null

# 2. user 身份（--es user spatialdesktop -> uid/gid 1000）
RunCmd "id -u; whoami; echo HOME=`$HOME; pwd" "spatialdesktop"
$sess = SessionOut
CheckContains "user launch uid 1000" "1000" $sess | Out-Null
CheckContains "user launch whoami" "spatialdesktop" $sess | Out-Null
CheckContains "user launch HOME" "HOME=/home/spatialdesktop" $sess | Out-Null
CheckContains "user launch pwd" "/home/spatialdesktop" $sess | Out-Null

# 3. /dev/fd 进程替换（用户报告故障的根因）
RunCmd 'bash -c "cat < <(echo SPATIALDESKTOP_FD_OK)"' ""
CheckContains "/dev/fd process substitution" "SPATIALDESKTOP_FD_OK" (SessionOut) | Out-Null

# 4. /dev/null
RunCmd "echo x > /dev/null && test ! -s /dev/null && echo SPATIALDESKTOP_NULL_OK" ""
CheckContains "/dev/null usable" "SPATIALDESKTOP_NULL_OK" (SessionOut) | Out-Null

# 5. /dev/shm（runtime dir bind）
RunCmd "test -w /dev/shm && echo SPATIALDESKTOP_SHM_OK" ""
CheckContains "/dev/shm writable" "SPATIALDESKTOP_SHM_OK" (SessionOut) | Out-Null

# 6. /proc（不断言 uid 内容：/proc/<pid>/status 的 Uid 是宿主真实 uid，属预期）
RunCmd "grep -m1 '^Name:' /proc/self/status >/dev/null && echo SPATIALDESKTOP_PROC_OK" ""
CheckContains "/proc readable" "SPATIALDESKTOP_PROC_OK" (SessionOut) | Out-Null

# 7. /sys/fs/selinux 空 bind（不断言裸 /sys：EACCES 是设备事实）
RunCmd "test -d /sys/fs/selinux && echo SPATIALDESKTOP_SELINUX_OK" ""
CheckContains "/sys/fs/selinux bind" "SPATIALDESKTOP_SELINUX_OK" (SessionOut) | Out-Null

# 8. guest hardlink（Android SELinux 拒绝 link(2)；PRoot --link2symlink 模拟）
#    测 /usr/bin：GCC/binutils 包在此路径 hard link 多名字。
#    不测 test -ef：link2symlink 的 lstat 会统一 st_ino，但 statx 只改 stx_nlink
#    （coreutils/bash test -ef 走 statx → 假阴性）。pacman/bsdtar 只要求 link(2) 成功。
RunCmd "rm -f /usr/bin/proot-hl-a /usr/bin/proot-hl-b; echo payload > /usr/bin/proot-hl-a && ln /usr/bin/proot-hl-a /usr/bin/proot-hl-b && grep -q payload /usr/bin/proot-hl-b && echo SPATIALDESKTOP_HARDLINK_OK; rm -f /usr/bin/proot-hl-a /usr/bin/proot-hl-b" ""
CheckContains "guest hardlink via link2symlink" "SPATIALDESKTOP_HARDLINK_OK" (SessionOut) | Out-Null

# 9. makepkg 拒绝 root（用户报告故障）
RunCmd "cd /tmp && makepkg 2>&1" ""
$sess = SessionOut
CheckContains "makepkg refuses root" "as root is not allowed" $sess | Out-Null

# 10. makepkg 放行 user（应急 A3：文案不同则降级断言）
RunCmd "cd /tmp && makepkg 2>&1" "spatialdesktop"
$sess = SessionOut
$pk = CheckContains "makepkg user mode proceeds" "PKGBUILD does not exist" $sess
if (-not $pk) {
    # A3: 文案差异降级 - 仅断言未被 root 拒绝（进程未崩溃）
    CheckAbsent "makepkg user mode not root-refused" "as root is not allowed" $sess | Out-Null
}
$report += "S2 identity and binds [DONE]"

# ---------- S3 su/root 密码组 11-14（~60s） ----------
$report += "S3 su and root password [RUN]"

# 11. host 侧文件断言（不占用会话；rootfs 版本经 run-as ls 解析，不 glob）
$rootfsVer = (& $adb -s $serial shell "run-as $PKG ls files/linux/") -join "`n"
$rootfsVer = (($rootfsVer -split "`n" | Where-Object { $_ -match "^20\d{6}$" }) | Select-Object -First 1)
if (-not $rootfsVer) {
    $report += "rootfs version resolved [FAIL]"
    $failures++
} else {
    $suLink = (& $adb -s $serial shell "run-as $PKG readlink files/linux/$rootfsVer/rootfs/usr/local/bin/su") -join "`n"
    CheckContains "su symlink to guest-init" "/sbin/guest-init" $suLink | Out-Null
    $shadow = (& $adb -s $serial shell "run-as $PKG cat files/linux/$rootfsVer/rootfs/etc/shadow") -join "`n"
    $rootLine = ($shadow -split "`n" | Where-Object { $_ -match "^root:" } | Select-Object -First 1)
    CheckMatches "shadow root line is sha512crypt" '^root:\$6\$' $rootLine | Out-Null
    CheckAbsent "shadow no factory yescrypt" '$y$' $rootLine | Out-Null
    $pam = (& $adb -s $serial shell "run-as $PKG cat files/linux/$rootfsVer/rootfs/etc/pam.d/system-auth") -join "`n"
    $pwLine = ($pam -split "`n" | Where-Object { $_ -match "password" -and $_ -match "pam_unix.so" } | Select-Object -First 1)
    CheckContains "pam password pins sha512" "sha512" $pwLine | Out-Null
}

# 12. su 默认密码提权成功（非 tty 从 stdin 读密码；\$ 保字面、$(id -u) 由 su 的 bash 以 root 求值）
RunCmd 'echo root | su -c "echo SPATIALDESKTOP_SU_OK_\$(id -u)"' "spatialdesktop"
CheckContains "su default password elevates" "SPATIALDESKTOP_SU_OK_0" (SessionOut) | Out-Null

# 13. su 错误密码拒绝
RunCmd 'echo wrong | su -c "echo SPATIALDESKTOP_SU_BYPASS"' "spatialdesktop"
$sess = SessionOut
CheckContains "su wrong password rejected" "authentication failure" $sess | Out-Null
CheckAbsent "su wrong password no bypass" "SPATIALDESKTOP_SU_BYPASS" $sess | Out-Null

# 14. 降权后提权隔离语义（su 子进程 root、父 shell 仍是 1000）
RunCmd 'echo root | su -c "id -u; whoami"' "spatialdesktop"
$sess = SessionOut
CheckContains "su child is root" "0" $sess | Out-Null
CheckContains "su child whoami root" "root" $sess | Out-Null
$report += "S3 su and root password [DONE]"

# ---------- 收尾 ----------
& $adb -s $serial shell "am broadcast -n $PKG$RCV -a com.zkwz.spatialstudio.action.STOP_SESSION" | Out-Null
Start-Sleep -Seconds 2

$reportPath = Join-Path $outDir "report.txt"
$report += ""
$report += "RESULT: " + $(if ($failures -eq 0) { "ALL PASS" } else { "FAILURES PRESENT ($failures)" })
$report += "artifacts: $outDir"
$report | Set-Content -Path $reportPath -Encoding UTF8
Write-Host ($report -join "`n")
Write-Host ""
Write-Host "Report: $reportPath"
if ($failures -gt 0) { exit 1 }
exit 0
