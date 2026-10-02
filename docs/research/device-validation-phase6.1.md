# 真机验证 Phase 6.1：AppStream 应用商店

> 真机：PICO Swan B3110（两台设备，序列号不入库）。
> 日期：2026-09-12；Emulator 与另一台 Swan 真机补充：2026-10-02。
> 本文件只记录事实；产品范围见 `docs/progress/phases/phase-6.1.md`。

## §A 本轮结论

设备已授权。Debug 因签名冲突卸载重装，**应用数据 / rootfs / Linux home 已清除**后干净安装。
overlay 含 AppStream，sync db 为空。首次联网 `pacman` 同步 **没有 404**。

商店 UI 在修掉 Android 缺少 JDK StAX 的崩溃后可以离线浏览。发现页默认「已验证」
（GIMP / Mousepad / Thunar），「全部应用」出现未验证卡片。

三款代表应用已在商店 UI 完成安装→打开→关闭→卸载（Mousepad 打开曾走 Debug argv，卸载走商店；Thunar/GIMP 打开也走商店「打开」）。
截至 2026-10-02，最终 Debug APK 已在 PICO OS 6.2.0 Swan 通过完整 G3/G5 smoke。
头显目视、Release、事务故障注入与长事务切页专项未证。不得把 Phase 6.1 标成完成。

## §B 已验证（主机，此前）

|项|证据|
|---|---|
|AppStream 供给|`archlinux-appstream-data 20260910-1`；overlay SHA `0d72504f2b05f89e7073e2d660fe47538304b37b2fc562550a2bd1e3102e0352`|
|解析/合并|`:app-catalog:test` 通过；本轮补 Woodstox 后仍通过|
|陈旧 sync db 删除|overlay 内 `var/lib/pacman/sync/` 仅空目录|

## §C 已验证（真机 2026-09-12）

设备：PICO Swan B3110（2026-09-12 历史验证设备）。安装：
`bash scripts/install-linux.sh --configuration Debug --allow-data-reset`
因签名冲突卸载重装，数据已清。

|项|证据|
|---|---|
|干净 overlay|`files/linux/20260815/rootfs/usr/share/swcatalog/xml/extra.xml.gz` 8 051 882 字节；`archlinux-appstream-data-20260910-1`；`arm-sync-names-v1.txt`；`sync/` 无 `*.db*`|
|StAX 崩溃与修复|未带 Woodstox 时冷启动 `NoClassDefFoundError: javax.xml.stream.XMLInputFactory`（`AppStreamParser.xmlFactory`）。钉 `woodstox-core 6.5.1` + 显式 `WstxInputFactory` 后进程存活，目录可渲染|
|默认已安装|冷启动导航 `> 已安装`；卡片含 Foot / Vim / 内置终端|
|发现默认已验证|`> 已验证`；可见 GNU 图像处理程序、Mousepad、Thunar，动作「安装」|
|全部应用|`> 全部应用` 出现 2048 / AbiWord 等「待验证」卡片|
|首装 pacman 无 404|启动终端触发 GPU provision：`Synchronizing package databases...` `core/extra/alarm/aur downloading...` 后 `Starting full system upgrade` 65 包、下载 427.88 MiB。session-output **零次 404 / failed to retrieve**|

## §D 未证明 / 失败

- 提交成功后立刻再计划，第一次常 `7001 Connection reset by peer`（package-service 被 restage 打断）。关闭错误条后重试可成功。源码已在 commit 后 `ensurePackageService()`，未再真机复验。
- `core.db.sig` 可选签名 404 会被跳过，不是陈旧 sync db 的包 404。
- 可选插件缺失：`libgspell-1.so.3`、`libxfce4kbd-private-3.so.0`。不阻断 Mousepad 主窗。
- 头显目视、滚动舒适度、JXL 图标观感、Release、事务故障注入与长事务切页专项。

## §E 本轮代码修复

- `AppStreamParser` 使用 Woodstox，不再走 Android 上不存在的 JDK `XMLInputFactory.newFactory()`。
- `StoreController.refreshCatalog` 捕获异常；`AppCenter` 在 rootfs 状态变化时刷新目录。
- `ensurePackageReady` 先 `compositor.start` + `ensureProvisioned` 再启动 package-service。
- `PackageClient` 改用无超时 `LocalSocket.connect` + 重试（PICO `connect(address, timeout)` 抛 `UnsupportedOperationException("socket")`）。
- `package-service`：真实宿主 uid（`/proc/self/status`）对照 `SO_PEERCRED`；curl `fetch_cb`；计划 JSON 缓冲；PRoot 下关闭 libalpm sandbox。
- Glycin 走绝对路径 `/usr/bin/bwrap`。PRoot 不能 `unshare`。provision 用允许列表 shim 替换该二进制，并写入 32 位 hex `/etc/machine-id`。事务成功后再 stage，避免 pacman 装回真实 bwrap。

## §F 授权后 / 续跑命令

```bash
python3 .agents/skills/spatial-device-debug/scripts/device_debug.py preflight
python3 .agents/skills/spatial-device-debug/scripts/device_debug.py windows
bash scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad
```

不要无故 `--allow-data-reset`。下一步：事务故障注入、长事务切页专项、头显目视与 Release smoke。

## §G Release 交接（agent 不代跑）

```bash
cd SpatialStudio
GRADLE_USER_HOME=../tools/gradle-home ./gradlew assembleRelease
cd ..
bash scripts/install-linux.sh --configuration Release --allow-data-reset --serial <指定模拟器>
bash scripts/smoke-device-linux.sh --configuration Release --serial <指定模拟器>
```

Release 强制正式 keystore。Debug↔Release 换装会清 app 数据、rootfs 与 Linux home。
当前 Release smoke 不证明商店交互或头显体验。

## §H 续跑（2026-09-12 晚）

设备仍为同一台 2026-09-12 历史验证设备。未再清数据。

|项|证据|
|---|---|
|local db|`mousepad-0.7.0-1` 在 `var/lib/pacman/local`|
|7001 socket|`PackageClient` 无超时 connect 后计划可返回（「新增 58 · 升级 7」）|
|commit|ALPM 日志跑完 post-transaction hooks（含 mkinitcpio）。Host 多次 `7006`（先是 external downloader，后是 unexpected error / recovery）|
|machine-id|空文件会导致 dconf 拒绝 session bus。现为 `1319df79762743189550f7fb36bba1d3`（33 字节）|
|bwrap|真实 ELF `/usr/bin/bwrap`（glycin 依赖）在 PRoot 里 `unshare` 失败，GTK `ensure_surface_for_gicon` 断言退出。shim 880 字节脚本替换该路径|
|打开|`bash scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad` → 新 WindowContainer。`appId=org.xfce.mousepad` `640×517` `surfaceValid=true`|
|像素|`tmp/spatial-device-debug/20260912-201325-200246-capture/frame.png` SHA-256 `8d65d0ac69d5da34ead238e72ac69a50efe2afbac13db75c75ce59cb56917d6d`：标题「未命名  —  Mousepad」，菜单中文，空编辑区与状态栏|
|关闭|`CLOSE_WINDOW` 后 `windows: []`|
|APK 再装|Debug 增量安装（未清数据）。`ACTION_PROVISION` 把 `/usr/bin/bwrap` 重写成 shim（20:19），保留已有 machine-id。再次启动同样出窗 `win-b282a7fc-6732-426e-8fde-3524ea332739`，关闭后窗口列表为空|

## §I 商店全旅程（2026-09-12 续）

未清数据。导航从左侧栏改到内容区顶部标签（PICO 窗口左缘吞掉 `input tap`）。

|应用|包|商店操作|窗口|像素|
|---|---|---|---|---|
|Mousepad|`mousepad-0.7.0-1` 已卸载（商店「卸载 … 已完成」，desktop/`/usr/bin/mousepad` 均消失）|安装在此前完成；打开曾走 `LAUNCH_ARGV`|`org.xfce.mousepad` 640×517|`20260912-201325-200246-capture/frame.png` SHA `8d65d0ac69d5da34ead238e72ac69a50efe2afbac13db75c75ce59cb56917d6d`|
|Thunar|`thunar-4.20.9-1`|发现→详情→安装（新增 11 · 3 MiB）→打开→关闭→卸载（删除 1）|`appId=thunar` 640×517 `win-9986a0da-714c-4bd8-9d24-64b72f0ef10b`|`20260912-212645-134110-capture/frame.png` SHA `5a9bfa5bfeb83cdb81dd5ad10c09bfc8e223e04143653bb84454e5feac1f8c88`：中文菜单，侧栏「主文件夹 / 最近 / 回收站」，状态「8 个项目」|
|GIMP|`gimp-3.2.6-1`|发现→详情→安装（新增 61 · 71 MiB / 安装 416 MiB）→打开→关闭→卸载|`appId=gimp` 800×754 `win-3316b46b-793e-40dc-9032-3f02fa84a30a`|`20260912-213403-776861-capture/frame.png` SHA `aac0dd707a2693d25b8a76d092abe5da2f5a6872b04ad8c56e09a430f8929076`：GIMP 3.2 欢迎对话框，中文|

卸载后 local db 与 `/usr/bin`、`/usr/local/bin` 包装均消失。Host 包装只在真实二进制存在时写入，避免未安装卡片显示「打开」。

## §J PICO OS 6.1 Emulator 回归（2026-10-02，非真机 Gate）

本节只验证 Windows AVD、WSL ADB、APK 安装、离线 rootfs 与应用中心命令链，不继承为
Swan 真机 GPU、空间输入、性能或头显体验证据。

### 失败现象与排查

- 当前源码首次构建、安装和默认 Debug smoke 可完成，但发现页显示
  `应用目录暂不可用：catalog unavailable`。
- app-private rootfs 已为 READY，`foot`/`yay` 存在，实际没有
  `usr/share/swcatalog/`；APK 内 `guest-base-manifest.json` 也没有
  `archlinux-appstream-data`。这排除了 Compose 渲染和 AppStream parser，定位到旧 overlay。
- `scripts/guest-base/build-in-wsl.sh` 已把 AppStream 包加入配方，但
  `downloads/guest-base/guest-base.tar.zst` 只按“文件是否存在”复用；Gradle 即使发现配方
  输入变化，包装脚本仍会把旧缓存复制进 APK。
- 覆盖安装后尝试强制重装 rootfs 又被空间 Gate 正确拒绝：需要约 3.12 GB，模拟器当时
  只有约 2.29 GB。为了验证新 APK，清除了本轮首次安装刚生成的 app 测试数据；旧 rootfs
  与空 Linux home 被删除，随后均由新 APK 恢复。

### 修复

- `cca5d04`：guest-base manifest 新增配方 SHA 与 rootfs 资产 SHA；下载缓存同时核验这两个
  身份、overlay SHA 和必需包，任一不符即重建。
- Linux 总构建要求 APK 含 guest-base manifest，并校验 AppStream 包与两项 SHA；默认
  Debug smoke 进一步检查已安装 rootfs 的 `extra.xml.gz`，避免再把 foot/yay 存在误判为
  overlay 完整。

### 已验证

|项|证据|
|---|---|
|overlay 重建|`archlinux-appstream-data 20260910-1`；27,978 entries；SHA-256 `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`；重复 fetch 命中缓存|
|主机构建|`scripts/build-linux.sh --skip-bootstrap`：Gradle 512 tasks、Rust/JNI/arm64-only/资产 Gate 全部通过|
|最终 Debug APK|834,615,677 bytes；SHA-256 `94bae665414a1c06e6763383cb6ea9a2af3b4cfbe45ddf7fd3c02edd71bf70f0`|
|模拟器 smoke|`tmp/smoke-device-20261002-181103/report.md`：targetSdk 36、arm64-only、rootfs READY、AppStream 元数据与“设备侧未运行 pacman -Syu”均 PASS；没有数据重置|
|应用中心像素/UI|`tmp/emulator-validation/catalog-screen.png` SHA-256 `abc993c2647928989e188701704f38d14a6e6dce057890fa6f173061eab24761`；可见 GIMP、Mousepad、Thunar 与批量重命名卡片，错误文案消失|

### 未证明

- 本轮没有运行 `--full` GPU/窗口矩阵；AVD 不能证明 Turnip/KGSL、L1、最终空间输入、性能、
  温控或头显视觉。
- 没有在模拟器执行商店下载安装事务、Linux 应用出窗或旧 overlay 原位升级恢复；这些不改变
  §I 已有的 Debug 真机代表应用结论，也不补齐头显、Release 与事务故障注入。

## §K PICO OS 6.2.0 Swan 最终 Debug 全矩阵（2026-10-02）

本轮使用 PICO Swan B3110、Android 16/API 36、PICO OS 6.2.0。安装最终 Debug APK
（834,615,677 bytes，SHA-256
`94bae665414a1c06e6763383cb6ea9a2af3b4cfbe45ddf7fd3c02edd71bf70f0`）时没有签名冲突，
未卸载应用、未清除 app 数据/rootfs/Linux home。

### 失败现象与排查

- 首轮 `--full --quick --loop-count 3` 的 rootfs、Smithay 与全部 G5 窗口项通过，但 GPU
  marker、Turnip/Zink 资产及三个 GPU 探针失败。报告：
  `tmp/smoke-device-20261002-194744/report.md`。
- 这是该安装的首次 GPU 供给。完整签名 rolling upgrade 下载 448.70 MiB、处理 82 个包，
  pacman 命令实际运行 325.9 秒；smoke 只等 180 秒便继续启动 GPU 与窗口探针，造成与仍在
  运行的包事务并发。事务稍后正常返回 0，写入
  `gpu-rev-6-mesa-26.2.2-kgsl-poll` marker，Turnip 库存在且 pacman lock 已释放。
- 因而这是 Gate 等待边界的假失败，不是 PICO OS 6.2.0、Turnip 或 Zink 回归。首轮失败及
  后续成功都保留，未删除失败证据。

### 修复

- `scripts/smoke_device.py` 的 GPU 供给等待改为 1800 秒，覆盖产品侧 pacman 900 秒与 Mesa
  解包 600 秒的上限，并继续以结构化 `target=gpu-provision` 完成事件和最终 marker 为后置
  条件；事务完成前不再启动探针。
- `python3 -m py_compile scripts/smoke_device.py` 与
  `python3 scripts/test_mesa_upgrade.py`（3 tests）通过。

### 已验证

|项|证据|
|---|---|
|最终完整 smoke|`tmp/smoke-device-20261002-195536/report.md`，135.6 秒，零失败；增量安装且未清数据|
|运行时基础|targetSdk 36、arm64-only、rootfs `20260815` READY、AppStream 元数据、Smithay socket 与单 PRoot session 均通过|
|G3|marker 修订匹配；Turnip/Zink 资产存在；Vulkan/Turnip 与 EGL/Zink 均为 L1，中心像素 `[16,32,48,255]`，实际驱动精确匹配 Mesa 26.2.2|
|G5|方向 hash/像素、自主 geometry resize 且无反馈循环、单进程双 toplevel、显式 parent 单容器、popup、subsurface、stubborn close escalation 与三次开闭循环全部通过|
|应用中心结构|`tmp/physical-validation-20261002/catalog-ui.xml` SHA-256 `ff242bf840a1069bcf8f4cc406d2978fe524f319f15422884086c836be51af1f`；自动化树含发现/已安装/运行中/下载与更新/设置、分类与搜索，并列出 GIMP、Mousepad、Thunar；收尾 Linux Surface 为 0|

### 未证明 / 未解决

- 修改等待上限后没有再次清空 rootfs 重放首次 GPU 供给；本轮已观察的 325.9 秒完成事件落在
  新 1800 秒边界内，且最终 marker 与全矩阵通过，但“干净 rootfs 修复后复跑”仍单列未证。
- 头显未佩戴时 PICO OS 6.2.0 拒绝系统 `screencap`（`Capturing failed`）；UI 自动化树只证明
  控件结构，不能代替应用中心实际像素、JXL 图标观感或头显目视。
- 本轮没有重复三款商店安装旅程，也没有覆盖网络失败、签名失败、空间不足、外部锁、事务中
  切页/Activity 重建。§I 的既有商店旅程证据仍有效，但不能替代这些故障注入。
- Release 仍由用户执行 §G 命令；当前 Debug 全绿不证明无 probe、非 DEBUGGABLE、正式签名
  或发布态商店体验。

## §L 第二个 PICO OS 6.1 Emulator：事务恢复实施与运行边界（2026-10-02，非真机 Gate）

本轮按用户要求只使用新启动的 PICO x86_64 AVD，不连接 Swan。该实例初始没有安装
SpatialStudio，`adbd` 为 `uid=2000(shell)`，Android 16/API 36，host kernel 为 x86_64，
应用 ABI 仍选择 arm64-v8a 并由 `libhoudini.so` 加载。

### 失败现象、排查与停止线

- 最新 Debug APK 干净安装成功，没有签名冲突或旧 app 数据可清。默认 smoke 把 rootfs 和
  overlay 首次恢复到 `20260815`，AppStream 文件存在，未在设备侧运行 `pacman -Syu`。
- PackageService 故障 Gate 在 `runtime_session` 前置停止：PRoot 启动后 5 秒没有收到
  guest-init hello，session-output 显示 arm64 PIE 被 shell 当文本解析：
  `libspatial_proot.so[1]: syntax error: unexpected '('`。
- AVD 声明 `ro.dalvik.vm.native.bridge=libhoudini.so` 与
  `ro.vendor.enable.native.bridge.exec64=1`，但应用子进程的 arm64 ELF 没有自动进入 native
  bridge。另一组最小实验恢复镜像自带的 `arm64_exe/arm64_dyn` binfmt 后，PRoot `-V` 可运行，
  进入实际 ptrace/rootfs 路径仍崩溃；显式双层 Houdini 则挂起。因此停止在“该 x86_64 AVD
  不能承载 arm64 ptrace PRoot 会话”，没有为通过 Gate 引入 x86 客体、假 PackageService 或
  产品 Houdini 依赖。
- `test-package-transactions-linux.sh` 现把前置失败单列为
  `停在 runtime_session；未执行事务断言`，不再把未运行的 7002/7003/cancel 项逐项伪报为
  业务失败。最终 APK 报告：`tmp/package-transaction-20261002-232300/report.md`。

### 已验证

|项|证据|
|---|---|
|最终 Debug APK 安装|覆盖/首次安装均成功；最新一次没有数据重置。834766057 bytes，SHA-256 `dd883200f5ca0f0c08c5f37eb94b6efc928d8bc1b2acb1f701f23c63a7eb1b94`|
|默认 smoke|`tmp/smoke-device-20261002-232237/report.md`，18.4 秒，targetSdk 36、arm64-only、Debug probes、rootfs READY、AppStream 与离线约束全部通过|
|目录 UI|Activity 在 PICO 私有 VirtualDisplay 上创建且保持 resumed；UI 树可见应用中心、发现/已安装/运行中/下载与更新/设置、搜索和代表应用。该 VirtualDisplay 声明 `touch NONE`，标准 `adb input` 不能代替 PICO 输入|
|主机协议测试|PackageClient 覆盖 commit 断线后同 tx 的 Completed/Failed/RecoveryRequired/Cancelled 收敛，以及拒绝接纳其它 tx；当时 PackageService 入口仅校验已有 AArch64 产物，不能证明本轮 C 源码已重编，已在 §N 补正|

### 实施修复

- PackageService 终态保留原 tx 与 `Completed|Failed|RecoveryRequired|Cancelled`，直到下一次
  plan 开始；客户端 commit 连接断开后按原 tx 有界轮询 `get_tx`，只在匹配的明确终态收敛。
- Debug 故障入口覆盖 stale generation/planHash、AwaitingConfirmation 取消、取消终态查询和
  外部 pacman lock；脚本只删除自身创建的 lock。
- 应用中心页签、筛选、查询和详情改用 `rememberSaveable`；包事务仍由 Application 级
  `StoreController.tx` 持有。模拟器因无 PICO 输入注入且不能启动 PRoot，本轮没有把编译通过
  写成“长事务切页已验证”。

### 未证明

- 7002/7003、安全取消、终态重连和长事务切页/Activity 重建尚未在可运行 PRoot 的设备上执行。
  本轮用户禁止真机 adb，因此保持未证明，不用既有真机记录替代。
- AVD 不能证明 Linux 应用出窗、Turnip/KGSL、空间输入、性能、头显观感或 Release。

## §M PackageClient 响应归属校验（2026-10-02，主机与 Emulator）

### 缺口与修复

对照 Phase 6.1 §6.2 的 requestId 契约检查发现：客户端只校验终态版本，未校验响应
`id`；event 在版本校验前已分发，也未检查请求类型与 `tx`。这可能让其它请求的响应或
事务事件污染当前操作。服务现有 v2 输出已携带这些字段；本轮客户端在解析/分发前统一
校验版本和 requestId，event 额外要求当前操作为 commit 且 tx 匹配。校验失败关闭连接；
commit 的未知结果仍按原 tx 查询，禁止重发提交。

### 已验证

- `:package-manager:testDebugUnitTest`：PackageClient 10 项测试、零失败。包含四种终态恢复、
  异 tx 拒绝、空/缺失/错误 requestId、错误 event 版本/tx、非 commit 收到 event、合法
  stale 错误直返和异常连接关闭。可控并发测试阻塞恢复查询，证明新 plan 在旧 commit
  恢复完成前不会发送，随后按 `commit → get_tx → plan_remove` 顺序执行。
- `:app:assembleDebug` 通过。APK SHA-256：
  `b13c1a87585c0c5950fa3dc41ecc6ccb02a345bf0a55047f418b8f62bca8c7c6`。
- 按用户限定在同一 x86_64 AVD 覆盖安装最终 Debug，未清 app/rootfs/home；默认 smoke
  18.5 秒通过，rootfs/overlay `20260815` 保持 READY。
  报告：`tmp/smoke-device-20261002-232638/report.md`。

### 未证明与下一步

这些主机 socket 夹具证明客户端边界；默认 smoke 证明安装、资产和 Debug 入口。
§L 的 arm64 ptrace PRoot 阻断仍在，本轮未重复运行已知无法到达断言的事务 Gate。
实际 PackageService 故障、真实长事务切页/Activity 重建、头显和 Release 仍未证；
Release 用户命令与静态断言边界沿用 §G，不将模拟器 smoke 等同本阶段退出条件。

## §N 事务身份与 PackageService 构建缓存（2026-10-02）

### 问题、依据与停止线

服务原来用 `tx-<time(NULL)>`：同一秒的多个 plan 会重用 tx，破坏按身份恢复/取消的前提。
另外，Gradle 虽跟踪源码输入，Bash helper 却只在缓存二进制不存在时编译；因此源码变化后
重新执行任务仍可能打包旧 helper。此前 §L 的 `package-service ready` 不能证明 C 源码
已重编；本轮修正文档并以实际编译与 APK 字节核对补证。

设计依据为 Linux man-pages 6.19 的 [getrandom(2)](https://man7.org/linux/man-pages/man2/getrandom.2.html)
（2026-10-02 读取）：接口不依赖路径/FD；必须检查返回值和短读。采用 16-byte 内核随机
身份，处理 EINTR/短读，非阻塞随机源失败时拒绝 plan，不使用时间/PID 回退。目标证据是
主机异常边界、实际 AArch64 重编和 APK 一致；Android PRoot 执行仍受 §L 阻断，不越级。

### 修复与已验证

- `tx-` 加 32 位十六进制，client 仍只比较不透明字符串；随机源失败清除待用身份、释放
  ALPM 事务并返回 7007。独立头文件供服务和主机边界测试使用，未新增运行时库。
- 构建缓存绑定 C/头文件与构建脚本 SHA；缺少或不匹配 stamp 必须重编，AArch64 校验
  后才记 stamp。主机验证：相同输入保持 binary mtime，故意不匹配 stamp 后出现实际
  `PACKAGE-SERVICE-OK` 编译输出且 mtime 更新；重编产物仍与测试 APK 一致。
- `bash scripts/test-package-identity-linux.sh` 通过，使用项目 Zig：短读、EINTR、EAGAIN、
  零字节失败均覆盖，连续 4096 个 tx 无重复。该测试纳入 Linux 主机总 Gate；随机采样
  不宣称数学上绝无碰撞，也不替代 Android 上随机 syscall/PRoot 兼容验证。
- 实际 AArch64 编译、PackageClient 单测与 Debug APK 构建通过。APK 内 helper 与
  `tools/package-service/package-service` 逐字节一致：helper SHA-256
  `a9ffa31bf37fdd68fcd4711599d8080ce2b660566d512a47ce2e313b43cd6ea6`；APK SHA-256
  `bd15ecca87054bb26f2083629826eee83a4bbd44f9bae8a6afabdcc0d4c00b4d`。
- 仅在用户指定 AVD 覆盖安装 Debug，默认 smoke 18.8 秒通过，未清除 app/rootfs/home；
  rootfs/overlay `20260815` READY。报告 `tmp/smoke-device-20261002-233212/report.md`。

### 未解决与未证明

首次重编时 Arch 构建域更新 curl，包提取权限与 post-transaction hook 报 `Illegal instruction`；
随后 C 编译和 ELF 检查成功，二次强制重编也成功。构建日志保留在
`tmp/package-identity-build.log`，本轮未将 hook 告警解释为整个构建域健康已证。
实际 PackageService 故障 Gate、随机源失败在 Android PRoot 中的行为、长事务切页、
头显与 Release 仍未证。Release 命令和清数据/静态检查边界沿用 §G。

## §O 商店事务取消、迟到回调与提交后列表恢复（2026-10-02）

### 失败风险、排查与修复

代码检查发现：AwaitingConfirmation 的取消和 Planning 的取消仅清空 UI；服务保留的
plan 没有取消，迟到 plan 结果又能填回 UI。confirm 在 coroutine 内才切 phase，连续
确认可能发送两次 commit；取消回调复制旧快照也可能覆盖随后完成的事务。commit 成功
后的目录刷新异常没有收敛处理，UI 可能永久保持处理中，用户又无法区分已安装和未完成。
这些为代码路径缺口，当前 AVD 无法运行真实 PRoot，因此不称为本轮设备复现。

事务逻辑提取为 app 内部 `StoreTransactions`，沿用 Application scope、既有 PackageClient
和正式结构化操作，无模拟 service。每次操作分配本地 requestToken，回调只更新仍属于
该操作的状态；确认使用原子状态切换，计划取消期间保有所有权，取得 tx 后调用服务。
commit 进行时取消回执仅记录请求，最终 Completed/Cancelled/RecoveryRequired 由 commit
结果确定。未知结果保持 RecoveryRequired 并阻止新 plan，不能以失败重试重新提交。

提交成功后先进入 Reindexing；shim/service 恢复或 catalog 刷新失败仍显示 Completed，
单列“包事务已完成，列表更新失败”，提供“重试更新列表”，只重试这些收尾操作。
同时服务准备链现在检查 session/keyring 返回值，任何失败不能继续进入计划。

状态原子语义对照项目锁定的 kotlinx.coroutines 1.8.1
[StateFlow 源码](https://github.com/Kotlin/kotlinx.coroutines/blob/1.8.1/kotlinx-coroutines-core/common/src/flow/StateFlow.kt)
（2026-10-02 读取）；CAS/update 按 equals 比较，更新函数无外部副作用，requestToken
随快照保留以避免旧操作影响新操作。未升级依赖或改变 package-schema。

### 已验证

- `:app:testDebugUnitTest`：StoreTransactions 11 项、零失败；确认取消调用服务、Planning
  取消等待 tx 且阻止替换、准备期取消不发 plan、双确认只 commit 一次、取消回执等待
  commit 终态、迟到取消不覆盖完成、目录失败只重试收尾、未知结果阻止新计划、取消失败
  保留待确认计划、旧事件不污染终态/新计划、Reindexing 期间阻止新事务。
- `:package-manager:testDebugUnitTest` 10 项仍通过，`:app:assembleDebug` 通过；APK SHA-256
  `900630a78b6569c44e6a7670fd5116898025b438c22b9f32f2d774a0b29a598e`。
- 仅在用户指定 AVD 覆盖安装最终 Debug，默认 smoke 20.0 秒通过，未清除 app/rootfs/home；
  rootfs/overlay `20260815` READY。报告 `tmp/smoke-device-20261002-234003/report.md`。

### 未证明与下一步

主机测试使用可控异步回执验证状态所有权；默认 smoke 只验证部署和资产。
真实安全点取消、长事务切页/Activity 重建、列表失败按钮的实际交互和恢复，以及头显与
Release 仍未证。§L 的 PRoot 阻断未改变，本轮没有用 fake device service 替代真实 Gate。
Release 继续由用户执行 §G 命令，签名冲突清数据和静态检查/目视范围沿用该节。

## §P 未知事务的只读终态核实（2026-10-02）

### 缺口与修复

§O 的未知结果会进入 RecoveryRequired 阻止新 plan，但 fail 同时清除 plan，UI 也没有
状态查询入口。因此即使服务仍保留原事务的明确终态，用户也无法再核实；这为代码检查
确认的缺口，不称为模拟器实际提交复现。

未知 commit/7006 保留原 plan 的 tx 和本地已提交标识，增加“检查事务状态”按钮。
操作只调用已有 `get_tx`，不启动/重启服务、不重发 commit、不删除锁或数据库；并发点击
只发送一次查询。只有原 tx 匹配、busy=false 且明确 Completed/Failed/Cancelled 才收敛。
Completed 必须还与本次已提交标识一致，随后只执行列表收尾；Failed/Cancelled 解除
本次所有权。服务 busy、RecoveryRequired、非终态、tx 不匹配或原 plan 回执丢失时继续
阻止新计划，向用户解释未能确认结果。

### 已验证

- StoreTransactions 主机回归扩至 16 项、零失败；新增同 tx Completed 不重提交、异 tx/
  busy 的终态/服务修复态不解锁、同 tx Failed/Cancelled 解锁、无原 tx 不接纳他人结果、
  并发查询单飞和查询失败保留原 tx。PackageClient 10 项仍通过。
- `:app:assembleDebug` 通过；最终 APK SHA-256
  `a03acdd30c3446624756eb5deab0b1685c4cbfbd7ebb66ccdd630e85136f9672`。
- 仅在用户指定 AVD 覆盖安装，默认 Debug smoke 18.7 秒通过，未清 app/rootfs/home，
  rootfs/overlay `20260815` READY。报告 `tmp/smoke-device-20261002-234541/report.md`。

### 未解决与未证明

本轮仅增加终态核实入口；真实数据库修复、服务重启后的事务持久化以及丢失 plan 回执后
的重新识别仍未实现/未证。未知身份不能靠当前服务出现了另一个成功事务来解除阻塞。
主机异步回执测试不等于 Android PRoot 恢复，按钮实体交互、长事务切页/Activity 重建、
头显与 Release 仍未证。§L 的 Emulator PRoot 阻断未改变；用户 Release 命令、签名冲突
清数据和静态/目视边界继续见 §G。

## §Q PackageClient 响应字节边界与快照必需字段（2026-10-02）

### 缺口、依据与修复

客户端原先使用无长度上限的 BufferedReader.readLine，并接受 EOF 前未换行的文本。
get_tx 的 busy/cancelRequested/generation 缺失时又默认 false/0；因此缺少 busy 的
Completed 快照可能被当作已完成。对照服务 `MAX_LINE=65536` 与 phase 输出核验后，
客户端改为固定字节缓冲，正文最多 65534 UTF-8 bytes，必须以 LF 结束，严格拒绝非法
UTF-8。快照必需字段、类型、非负 generation、已知 phase 和 tx 长度均校验；保留
Resolving 尚未分配 tx 的合法状态，不能为了严格校验而拒绝实际求解期间的查询。

编码依据为官方 [CharsetDecoder API](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/charset/CharsetDecoder.html)
（2026-10-02 读取）：本轮显式选择 REPORT 将非法编码报告为异常，不用替换字符修补输入。
协议 v2 没有新增字段；本轮明确既有缓冲边界并落实必需字段，不升级依赖或改变服务。

### 已验证

- package-manager 27 项主机测试全绿：Client 11、Codec 10、ResponseReader 6。涵盖恰好
  上限/超出一 byte、多字节中文按 bytes 超限、非法 UTF-8、缺 LF EOF、多行分离和连接
  关闭；快照缺字段、错误类型、未知 phase/负 generation 被拒绝，合法 Resolving 被接受。
- app 事务控制器 16 项回归保持通过，`:app:assembleDebug` 通过；APK SHA-256
  `cfe41be94a6bf931da36691f0c987bc3b61abbb9d4b166612d021d522e074ddf`。
- 仅用户指定 AVD 覆盖安装最终 Debug，默认 smoke 18.8 秒通过，未清 app/rootfs/home；
  rootfs/overlay `20260815` READY。报告 `tmp/smoke-device-20261002-235037/report.md`。

### 未证明

本轮证明客户端单行读取与 get_tx 字段边界；未证明整个协议的总事件预算、JSON 嵌套
预算或所有数组的语义上限，也未修改服务大型列表的输出分帧/截断行为。
§L 的真实 PRoot Gate 阻断仍在，Android 服务异常消息注入、长事务页面生命周期、
头显及 Release 均未证。Release 用户命令与换装/静态/目视范围继续见 §G。

## §R JSON 解析前结构深度与异常摘要（2026-10-02）

### 缺口、依据与修复

§Q 的字节限长仍可容纳上万层小数组。主机 JSON-java 20240303 的
[JSONTokener 源码](https://github.com/stleary/JSON-java/blob/20240303/src/main/java/org/json/JSONTokener.java)
通过 JSONObject/JSONArray 递归处理结构；不能把主机的深度异常处理等同 Android。
官方 [Android JSONTokener API](https://developer.android.com/reference/org/json/JSONTokener)
说明其历史宽松语法包括单引号、注释和非标准分隔符，syntaxError 又可能包含整条输入。
Android 16 源码页本轮读取失败，使用上述官方 API 与锁定主机源码作有界依据，不声明已
检查目标固件 JSON parser 实现。

客户端在 JSONObject 前增加非递归结构检查，固定 32-char 栈，根对象计第 1 层。
双引号字符串及转义中的括号不计深度；拒绝超深、括号不配对、部分/多根结构，以及可能
混淆 scanner 与 parser 的单引号/注释等宽松形式。该检查只处理结构边界；后续常规语法
仍交给 JSON parser，不声称实现完整的严格 JSON 校验器。
JSONException 的返回/日志 detail 固定为 `invalid package JSON`，不转存异常正文。

### 已验证

- package-manager 33 项主机测试全绿（JsonBounds 6、Client 11、Codec 10、Reader 6），
  app 事务控制器 16 项保持通过；`:app:assembleDebug` 通过。
- 深度恰好 32 层可解析；超 1 层及 10000 层消息在 parser 前拒绝（仍小于正文 byte
  上限）。字符串括号/引号/backslash、中文与 Unicode escape、单引号/注释绕过、
  不完整和多根结构覆盖；Client 集成测试确认深消息关闭连接并返回 7001，非法语法
  摘要不含输入中的私有标记。
- 最终 APK SHA-256 `90cd779da5e283921c010e243c7eb01f45141632f25b3b608a6aa9cd8a3d7ea0`；
  仅用户指定 AVD 覆盖安装 Debug，默认 smoke 19.9 秒通过，无 app/rootfs/home 数据重置，
  rootfs/overlay `20260815` READY。报告 `tmp/smoke-device-20261002-235654/report.md`。

### 未证明

未做 Android parser 异常消息的设备注入；固定 scanner 的主机测试不等于已运行目标固件
parser Gate。协议总事件预算、所有数组语义上限和服务大型列表分帧仍未完成。
§L 的 PRoot 阻断、真实长事务/Activity 生命周期、头显与 Release 未证项继续保留。
Release 用户命令与换装/静态/目视范围仍见 §G。

## §S v3 完整包列表分页（2026-10-03）

### 失败现象、排查与修复

检查 §R 剩余服务输出边界时发现 emit_pkg_list 使用固定缓冲，却在空间不足时结束遍历并
返回 ok：包数多时客户端得到不完整目录。单纯拒绝超长不能满足完整包快照，因此本轮
明确问题为“列表与搜索能否完整返回，并拒绝跨服务实例拼接”；停止线为生产 libalpm
输出的大型夹具、客户端整批归属和 Debug 安装链通过，实际 Android PRoot 仍另列 Gate。

依据官方 [libalpm databases API](https://man.archlinux.org/man/libalpm_databases.3.en)
（2026-10-03 读取），pkgcache 提供数据库包列表，search 返回搜索结果；数据库保持包对象
所有权。保持已有锁定依赖，分页时仅释放搜索结果 list 节点，不释放数据库包对象。

package-schema 升至 v3（会话 IPC 仍为 6），同步更新 helper/client；v2 保留为历史协议，
不静默兼容旧的截断响应。list/search 每页最多 128 项，以 offset/nextOffset 推进，后续
页绑定首页 generation 与随机服务实例 epoch。客户端整批持有互斥锁，最终完成才发布，
不返回部分结果；限制总量 100000 项，拒绝空页续页、游标错误及身份变化。
服务输出检查 snprintf 容量，reply 继续处理短写/EINTR；随机源失败时拒绝启动服务。

真实 libalpm 夹具初次加载失败，原因是目录版本缺少 pkgrel；改为 1.0-1 后加载 2000 包。
长中文描述又暴露 json_str 按 byte 截断会切断 codepoint，已改为完整 UTF-8 codepoint
复制。描述字段仍有既有长度上限，完整列表不意味着无限长度元数据。

### 已验证

- `bash scripts/test-package-pages-linux.sh`：项目 Arch 构建域链接真实 libalpm，调用
  生产 C 输出；2000 包 list/search 各 16 页，无漏项或重复，空搜索终页正确，长中文
  UTF-8 可解析，每行正文不超 65534 bytes；旧 generation/epoch 返回 7003，v2 返回
  7001。合成免签名数据库只用于主机测试，不改产品 Required 签名策略。
- package-manager 38 项、app 21 项主机测试通过（含事务控制器 16 项）；
  `:runtime-supervisor-api:test`、`:app:assembleDebug` 通过。客户端测试覆盖整批 300 包、
  搜索重复 query、游标与 epoch/generation 校验及失败不发布部分结果。
- helper AArch64 重编并与 APK asset 逐字节核对，SHA-256
  `69383bc498a90ab8899d6561a8ab42a8111953882eceead5599116ba4b8a54df`；
  Debug APK SHA-256 `9e6249e48bc9afb512fc73a02071e05dc2289df3fe17341a07e22c84cf594714`。
- 仅用户指定 AVD 覆盖安装 Debug，默认 smoke 21.3 秒通过，rootfs/overlay
  `20260815` READY，未清 app/rootfs/home；报告
  `tmp/smoke-device-20261003-001203/report.md`。
- 新脚本 Bash 语法、Python 编译与 git diff whitespace 检查通过。分页测试加入完整
  build-linux 的 assembleDebug 后，确保 Arch 编译前置条件已准备；本轮未重跑全工程 Gate。

### 未证明与下一步

本轮主机生产输出测试不等于 Android/arm64 PRoot 事务验证；§L 的模拟器阻断仍在。
服务 generation 只反映已观察更新，不完整侦测外部 pacman 改库；短写/EINTR 分支未做
专门故障注入。协议总事件预算、plan/detail 等其它数组/输出边界仍需继续审查。
真实取消/重连/7002/7003、长事务切页与 Activity 重建、头显及 Release 仍未证。

Debug 复现：先 `bash scripts/build-linux.sh --skip-bootstrap`，再以用户指定模拟器序列号
运行 `bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`
（含安装）。Release 用户命令沿用 §G；正式 keystore 必需，签名冲突换装会清 app、rootfs
和 Linux home，需重新安装验证。Release smoke 仅断言无 probe receiver、非 DEBUGGABLE
等静态项，不覆盖商店交互、空间窗口观感、输入或头显体验。

夹具/输出清理：删除项目 `tmp/package-pages-test/` 和对应构建/smoke 临时报告；生产源码、
协议及回归测试保留。未新增设备服务、临时 APK 或数据库修复动作。

## §T v4 完整计划快照分页（2026-10-03）

### 失败现象、依据、排查与修复

继续检查 §S 剩余输出时，prepare_plan 的 adds/upgrades/removes 使用固定数组，调用
append_plan_item 后忽略失败；因此大计划可能丢操作项，却仍返回 tx/hash 供用户确认。
问题和成功线明确为“所有操作项完整可见、跨页身份不漂移、失败不发布可提交计划”；
本轮不以单纯拒绝大型正常计划替代完整返回，也不调整依赖求解或签名策略。

对照官方 [libalpm transaction API](https://man.archlinux.org/man/libalpm_trans.3.en)
（2026-10-03 读取，页面标示 pacman 7.1.0.r9.g54d9411-2）：prepare 与 commit 分开，事务
可在未 commit 时 release，加入的部分包对象会随 release 释放。因此快照在 release 前
复制序列化条目，后续分页不持有 alpm_pkg_t，也不重新求解/刷新或保留数据库写锁。
产品依赖仍按既有 sysroot 构建，网页版本不是本轮依赖升级声明。

package-schema 升至 v4，保留 v2/v3 历史文本，宿主/client/helper 同步升级，会话 IPC
仍为 6。plan 返回首页；只读 get_plan_page 绑定 tx/generation/planHash；各页最多 128
项（三数组合计），总量上限 100000，始终携带完整计划总项数与字节总计。客户端整批
持有互斥锁，校验元数据、游标及末页总项数后才发布 PkgPlan。取消、终态和新 plan 释放
快照；旧快照返回 7003。复制/分配失败、条目超量、负字节或累加溢出拒绝 plan 并释放
事务，不返回可确认身份。简介长度仍沿用既有字段预算。

确认页原先只有操作数量；本轮补充“查看完整计划”，按新增/升级/删除分组展示所有包名
和版本，使用有高度上限的 LazyColumn 按需渲染，并可收起；展开状态绑定 tx。空计划
显示无更改，未出现升级项时不再提示“还需更新 0 个”。没有更改 PICO 窗口或输入 API。

真实 libalpm 夹具首次得到零升级：sync tar 路径仍是旧版本，即使 desc 写新版本也不够；
改为新版本目录后又报 invalid/corrupted package，日志定位到 local 缺少 files 元数据。
补齐 files、filename/size/checksum 测试元数据后正常 prepare；较长中文行超过 local
解析器行缓冲产生 warning，缩至仍足以覆盖生产 UTF-8 截断的长度。所有修正在合成夹具，
没有关闭产品校验、伪造服务响应、下载归档或 commit 测试包。

### 已验证

- `bash scripts/test-package-pages-linux.sh` 链接真实 libalpm 和生产 C：完整系统升级
  prepare_plan 产生 2000 项（16 页），安装/卸载实际 prepared transaction 各产生
  1000 项（8 页），release 后生产快照仍完整输出；每行不超 65534 bytes。
  各页 tx/generation/hash/字节总计不变，无漏项/重复；非法 offset、旧 tx/hash/generation
  拒绝，生产 cancel 清空快照，取消前的后续页返回 7003，空计划终页正确。
  安装/卸载的大夹具直接调用 ALPM prepare→生产 capture/emitter，未宣称通过产品目标
  请求数量入口（该入口仍有既有 16 个显式目标限制）。真实依赖/批量系统升级可超过它。
- package-manager 42 项、app 21 项主机测试全绿（含 app 事务控制器 16 项），
  `:runtime-supervisor-api:test` 与 `:app:assembleDebug` 通过。新增覆盖三个 plan 入口
  的 300 项混合操作合并、元数据漂移、漏末页/游标跳项、服务错误不发布部分计划、
  空计划、旧 v2/v3 拒绝，以及分页必需字段/类型/项数上限。
- AArch64 helper 重编并与 APK asset 逐字节一致，SHA-256
  `ab563ea5778a1ffefcf20439261b53e6586f01ffa27794ef71d5637d336ad36f`；
  Debug APK SHA-256 `a55773dbbb47a85cf5678f820ba2f3f04c95c94b223c00c315630fb8a605854b`。
- 仅用户指定 AVD 覆盖安装 Debug，最终确认清单版默认 smoke 22.6 秒通过；没有签名冲突或
  app/rootfs/home 数据重置，rootfs/overlay `20260815` READY。报告
  `tmp/smoke-device-20261003-003147/report.md`。
- Bash 语法、Python 编译与 git diff whitespace 检查通过；未重跑无关全工程 Gate。

### 未证明、下一步与复现

本轮证明主机生产准备/序列化与客户端完整确认边界；不等于真实 Android/arm64 PRoot
事务 Gate。§L 模拟器执行阻断仍在，未实际 commit 上述大夹具，不证明产品网络下载、
签名/依赖故障、升级落盘或 ARM 页面长事务。确认清单只证明编译和回归，尚未在真实
计划上验证滚动、包尾项可见、页面重建与小窗口布局，不能把 smoke 当 UI 目视证明。外部 pacman 改库的完整侦测、总事件预算、
详情 desktopFiles 和通用 reply 输出溢出仍待继续审查；头显/Release 继续未证。

Debug：`bash scripts/build-linux.sh --skip-bootstrap` 后，使用用户指定模拟器执行
`bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`（含安装）。
Release 构建/安装/smoke 命令继续见 §G，要求正式 keystore；签名冲突卸载换装清 app、
rootfs 与 Linux home，需重新安装验证。Release 静态检查只断言无 probe receiver、
非 DEBUGGABLE 等，不覆盖商店交互、头显显示、焦点、输入或长稳体验。
清理仍为项目 `tmp/package-pages-test/` 和本轮临时报告；回归测试、生产快照和 v4 契约保留。

## §U v5 完整详情路径、formatter 与整数边界（2026-10-03）

### 缺口、依据与修复

继续检查 §T 剩余输出：desktopFiles 原先用 1024-byte 数组并提前结束遍历，返回成功却
漏掉路径；snprintf 的所需长度还可能超过剩余容量，使偏移越界。json_str 的小数组又
会截断长路径并丢弃合法控制字符。通用 reply 忽略 vsnprintf 返回值，超限时发送缺 LF
的部分正文。成功线明确为“完整路径、分页快照一致、转义后消息不超预算、超限不发送
成功片段”，不是仅扩大数组或拒绝正常的大文件列表。

官方 [libalpm package API](https://man.archlinux.org/man/libalpm_packages.3.en) 说明文件
列表来自 libalpm 内部结构，数据库包的对象归数据库所有；本轮只读取，不释放/修改它。
[libalpm options API](https://man.archlinux.org/man/libalpm_options.3.en) 定义 dbpath
为本地与 sync 数据库目录。上述页面标示 pacman 7.1.0.r9.g54d9411-2，2026-10-03 读取；
产品继续沿用已有依赖，不宣称升级 pacman。Open Group 页面返回 403，改读上游
[Linux man-pages printf 文档](https://man7.org/linux/man-pages/man3/printf.3.html)，核对
snprintf 所需长度可能大于实际写入量。GitLab be_local 源码页本轮不可达，不声明已检查
其内部实现；下面 getter 失败行为来自真实 libalpm 主机实验，不能扩大为所有版本的事实。

package-schema 升至 v5，保留历史 v2/v3/v4，会话 IPC 仍为 6。get_details 首页 offset=0，
后续绑定 generation/epoch，并重复 name；包元数据与 totalFiles 必须相同，游标按直属
.desktop 文件项推进。每页最多 128 项，转义后字节不足可提前换页，总量上限 100000；
客户端完整合并到 totalFiles 才发布 PkgInfo，失败不返回部分路径。
文件名独立完整编码，保留引号、backslash、UTF-8 与合法控制字符转义；basename 预算
为 255 bytes，前缀实际 23 bytes。最初客户端边界错算为 277，恰好上限测试失败后已改为
根据前缀长度计算 278。超长、NUL、跨目录或非 .desktop 路径被拒绝，不截断成其它路径。

通用 formatter 在发送前检查所需长度，正文上限 65534 bytes；超限/格式化失败关闭连接，
event fd 不再继续发送，事务仍按原 tx 恢复而不因此取消。故障夹具又发现 extract_int
用 atoi 把 nextOffset:null 变成 0；改为严格的 32-bit 整数解析，拒绝 null/字符串、小数、
指数、前导零、正号与溢出。这是整数边界检查，不宣称服务已实现完整严格 JSON parser。

### 元数据读取失败实验

删除 local 合成包的 files 后，getter 返回空结构且 alpm_errno=0；随后 prepare 拒绝该
包，即使恢复文件，当前已污染的缓存仍不能 prepare，重新打开 handle 才恢复。不能依据
错误日志正文或 getter 的空结构认定“这个包没有 desktop”。
因此 local 包在 getter 前检查必要的 `dbpath/local/name-version/files` 可读且为普通
文件，完成读取检查后才加载缓存。缺失、目录、FIFO 或 I/O 失败返回 7007，特殊文件以
非阻塞打开并拒绝；不解析数据库正文、不解析日志、不修改数据库、不自动重启服务。
该路径布局由本轮真实 libalpm 夹具验证，目标 ARM/PRoot 尚未执行此检查；已有缓存污染、
可读文件的语义损坏、读取之间的外部改库竞态仍不算解决。

### 已验证

- `bash scripts/test-package-pages-linux.sh`：真实 libalpm 生产详情输出中 1000 条路径
  恰好完整返回（9 页），覆盖 255-byte 引号/backslash 文件名、中文与制表符；确实存在
  少于 128 项就提前续页的字节预算分支。无关路径/子目录过滤，空详情、旧 epoch/
  generation、越界 offset 正确；缺失/目录/FIFO 元数据各返回 7007，恢复正常文件后
  同一 handle 的 2000 项系统升级 prepare 成功，未污染 getter 缓存。
- 通用 reply 的 65534-byte 正文+LF 可解析；超一 byte 和超过 C 缓冲的响应关闭连接，
  peer 读到 EOF、没有任何正文，event fd 清空。整数边界覆盖 INT_MIN/INT_MAX 与
  null/字符串/小数/指数/溢出/非 JSON 数字；原列表/搜索和大型计划全套保持通过。
- package-manager 46 项、app 21 项主机测试全绿，`:runtime-supervisor-api:test` 与
  `:app:assembleDebug` 通过。客户端新增 300 路径合并、元数据漂移/漏末页/游标错误不
  发布、无路径与旧协议拒绝；Codec 覆盖必需分页字段、128 项和 basename UTF-8 byte
  边界、NUL/目录拒绝。
- helper AArch64 重编，APK asset 与产物逐字节一致，SHA-256
  `f1c1e7cb04a19dd30948bcc196a03eeb1429edac3a8b2782a2bef018aad269b8`；Debug APK
  SHA-256 `3fdeb8ec4f0aef126b4b572f1100e8157dbc633fecfd7c93747e2b3b24e8ff92`。
- 仅用户指定 AVD 覆盖安装 Debug，默认 smoke 24.9 秒通过，rootfs/overlay
  `20260815` READY，没有 app/rootfs/home 数据重置；报告
  `tmp/smoke-device-20261003-005927/report.md`。Bash 语法、Python 编译和 whitespace
  检查通过，未重跑无关全工程 Gate。

### 未证明与下一步

§L 的模拟器 arm64 ptrace PRoot 阻断仍在，v5 的 Android 真实事务、详情路径与本地元数据
读取尚未验证；历史 Swan 全矩阵与代表应用旅程不能写成当前 v5 APK 的 Gate。计划清单
滚动/重建、小窗口、头显与 Release 未证。总事件预算、已有缓存污染/语义损坏与外部
改库完整侦测继续开放；本轮没有使用临时服务或假的设备消息替代实际 Gate。

Debug 复现：`bash scripts/build-linux.sh --skip-bootstrap`，再使用用户指定模拟器执行
`bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`（含安装）。
Release 构建/安装/smoke 仍见 §G，正式 keystore 必需；签名冲突卸载换装清 app、rootfs
与 Linux home，需重装验证。Release 静态断言只有无 probe receiver、非 DEBUGGABLE 等，
不会覆盖商店交互、头显观感、输入或长稳体验。
夹具/临时实现脚本可删除项目 `tmp/package-pages-test/` 与本轮临时 Python；生产代码、
v5 契约和回归测试保留。数据库特殊文件已在测试内恢复，未部署到模拟器。

## §V commit 连接累计事件预算与原 tx 恢复（2026-10-03）

### 缺口、依据与修复

§U 后客户端每行有长度上限，但 commit 的事件循环没有累计限制，持续小事件可能无限
解析并调用 UI callback。问题与成功线为“单连接消费有界，超限不投递更多事件且保持
原事务所有权”，不通过取消事务或重发写请求来让测试通过。
官方 [Java 17 InputStream API](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/io/InputStream.html)
（2026-10-03 读取）定义 read 的 byte/EOF 语义及阻塞行为；本轮在固定行缓冲外累计实际
消费字节，包括 UTF-8 与 LF，不用字符串长度或 available 推断总量。

commit 单连接累计预算为 64 MiB，event 最多投递 100000 条；终态也计入 byte 预算，
事件数恰好达上限仍允许预算内终态。非 commit 连接单行累计预算为 65535 bytes。
达到预算后继续读取会失败；预算恰好结束时不为了探测 EOF 再阻塞读取。超限返回客户端
7001、finally 关闭连接，commit 进入既有原 tx 查询路径，不自动 cancel 或 recommit。
协议消息仍为 v5；新增的是客户端连接资源策略，不升级服务/schema 或改变错误码。
内部构造参数允许测试用较小预算，正式入口固定上述值，不依赖本机环境覆盖。

### 已验证

- package-manager 52 项、app 21 项主机测试通过，`:app:assembleDebug` 通过。新增 6 项
  测试覆盖跨行 UTF-8+LF 累计、持续小行预算截止、事件上限恰好接收终态、超限 callback
  停止、Completed/Failed/Cancelled 原 tx 收敛、byte 超限在 callback 前失败，以及
  终态最后 LF 恰好到界/少一 byte 进入恢复。测试请求序列只有 commit/get_tx，不重发
  commit；连接关闭数量与投递计数符合预期。既有异 tx 拒绝与恢复单飞测试保持全绿。
- 最终 Debug APK SHA-256
  `3c8d3780d44cd054cec44d6ec6a00a4db0102418bbb480683d62c890f89950cd`。
  本轮不改 native helper，不宣称重新验证服务事件产出或数据库事务。
- 仅用户指定 AVD 覆盖安装 Debug，默认 smoke 24.1 秒通过，rootfs/overlay
  `20260815` READY，未清 app/rootfs/home；报告
  `tmp/smoke-device-20261003-013050/report.md`。git diff whitespace 检查通过。

### 未证明、下一步与复现

预算是累计消费/解析 byte 上限，不是严格 kernel 收包量上限；BufferedInputStream 可以
预取固定缓冲。64 MiB/100000 为初始保护值，未用真实 ARM 大型长事务校准。独立分页/
恢复连接不累计到此 commit 连接预算，也未加总事务的绝对时间截止；持续慢速输入仍需
结合后续绝对耗时策略处理，不能把 socket 空闲超时当总耗时。

§L 的模拟器 PRoot 阻断仍在，设备事件洪泛/超限恢复、实际事务、页面/头显交互与
Release 未证；历史 Swan Gate 不继承给当前 APK。下一步核对绝对耗时和慢速读取边界，
之后再处理元数据语义损坏与外部改库侦测。
Debug 复现：`bash scripts/build-linux.sh --skip-bootstrap` 后使用用户指定模拟器执行
`bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`（含安装）。
Release 用户构建/安装/smoke 命令沿用 §G；正式 keystore 必需，签名冲突卸载换装会清
app/rootfs/Linux home，需重装验证。Release 只有无 probe receiver/非 DEBUGGABLE 等
静态断言，不覆盖商店真实交互、头显观感或长稳体验。临时日志/报告位于项目 tmp，
没有新增临时设备服务或下载。

## §W 单调时钟响应截止点与慢速读取（2026-10-03）

### 缺口、依据与修复

§V 限制累计字节/事件，却不阻止在空闲超时前持续送少量 bytes。旧客户端仅设置固定
socket timeout；每次 read 都可能重新等待完整时限。成功线为“响应阶段共享固定截止点，
慢速输入不能续期，超时仍按原 tx 恢复”，不把中断写事务当作完成手段。

官方 [Java System.nanoTime API](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/System.html#nanoTime())
（2026-10-03 读取）要求用两次时钟值的差测量耗时，不把它当墙钟，也避免直接相加比较
造成回绕错误。[Android LocalSocket API](https://developer.android.com/reference/android/net/LocalSocket#setSoTimeout(int))
提供 setSoTimeout；该 API 页没有详述固件内部的读取超时行为，本轮不凭主机假设声明
其在目标系统已生效，也没有新增 PICO 专用 socket 行为。

新增 PackageReadDeadline，在请求写入/flush 完成后开始，固定 duration 减单调时钟
elapsed。普通响应 120 秒、plan 180 秒、commit 15 分钟、get_tx/cancel 5 秒，沿用已有
时长常量。BufferedInputStream 补充输入前把 socket timeout 缩到剩余时长，向上取整
毫秒且至少 1；每次消费 byte、读取后和 JSON/业务解析后再检查截止点，防止预取 bytes
或迟到 LF 绕过。进度事件不重置时钟。超时以客户端 7001 关闭连接，commit 只按原 tx
查询，不自动取消或重复提交。v5 wire schema 不变，新增的是客户端响应资源策略。

### 已验证

- package-manager 58 项、app 21 项主机测试全绿，`:app:assembleDebug` 通过。新增
  Deadline 4 项覆盖 timeout 10→7→4→1 ms 缩减、非零取整、3 ms/byte 的持续输入在
  原截止点失败、预取事件/迟到 LF 拒绝、截止前响应和 Long 单调时间回绕；Client 新增
  2 项覆盖事件 callback 后时间推进到截止点，只投递一次事件并关闭/查询原 tx，以及
  迟到只读终态返回超时并关闭。使用注入时钟推进，不等待真实 15 分钟。
- 最终 Debug APK SHA-256
  `948b63ec3da5eefa3827c0e9c6b39bc4f211cdc337f5dcfa84316904e1485953`。
  本轮不改 native helper；主机测试并不证明固件 socket timeout 生效。
- 最终 APK 仅向用户指定 AVD 安装，失败 `INSTALL_FAILED_INSUFFICIENT_STORAGE`，报告
  `tmp/smoke-device-20261003-013522/report.md`。/data 可用空间约 1.4 GiB，系统
  `pm trim-caches 2G` 后约 1.6 GiB，但重试仍失败，报告
  `tmp/smoke-device-20261003-013659/report.md`。检查时临时 root ADB，结束已恢复
  非 root；没有卸载其它应用或清 app/rootfs/home，缓存只包含可再生成内容。
  最终 APK 未安装成功、未完成 smoke，不继承先前候选版/历史 APK 的结果。
- whitespace 检查通过；提交说明明确最终设备 smoke 被安装空间阻断。

### 未证明与下一步

该截止点只覆盖每条响应阶段，不包含 connect/请求写入、多页整体或恢复轮询总耗时；
同步 callback 本身也不能被该检查强制抢占。对阻塞 read 的及时返回依赖平台 socket
超时实际执行，未做 Android 慢速 Unix socket 注入。真实 ARM 长事务上的初始时长与
字节/事件预算未校准。§L 的模拟器 PRoot 阻断、真实事务、清单滚动/重建、小窗口、头显
和 Release 未证继续保留；历史 Swan Gate 不继承给当前 APK。下一步核对多页/恢复的
整体耗时与连接/写入边界，再推进外部数据库变化与语义损坏的检查。

Debug：`bash scripts/build-linux.sh --skip-bootstrap` 后，使用用户指定模拟器执行
`bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`（含安装）。
Release 用户命令沿用 §G，要求正式 keystore；签名冲突卸载换装清 app/rootfs/Linux home，
需重新安装验证。Release 静态断言只有无 probe receiver、非 DEBUGGABLE 等，不覆盖
商店交互、头显显示、输入和长稳体验。本轮没有临时设备服务、下载或数据库更改。

## §X 最终 APK 安装空间解阻与保留数据换装（2026-10-03）

### 失败、排查与处理

复核 §W 的同一最终 Debug APK 安装失败：指定 AVD 的 /data 可用约 1.5 GiB，系统
缓存清理不能提供足够的覆盖安装工作空间。只读检查没有发现大体积残留 install session
或项目临时 APK；guest pacman/cache 很小，现有 APK 约 796 MiB，已提取 native 约
36 MiB。没有删其它已安装软件、rootfs 或 Linux home，也没有改安装低空间阈值。

当前模拟器的 `pm help` 明确说明 `uninstall -k` 保留 data/cache 目录。因此同签名
Debug 换装使用 `pm uninstall -k com.zkwz.spatialstudio` 释放旧 APK 代码，再执行现有
默认 Debug smoke 安装同一最终 APK。该手动操作仅针对用户指定 AVD；不写成正式脚本
自动重试策略，不扩大既有签名冲突清数据授权。同签名保留数据的做法不能用于绕过
Debug↔Release 签名冲突，后者仍按 §G 卸载重装并重装 rootfs。

### 已验证

- 保留数据卸载返回 Success，随后默认 smoke 20.5 秒通过，报告
  `tmp/smoke-device-20261003-013928/report.md`：targetSdk 36、arm64-only、Debug
  probes、rootfs READY、AppStream 资产及离线供给约束通过。
- 设备实际安装 base.apk SHA-256 与 §W 最终 APK 一致：
  `948b63ec3da5eefa3827c0e9c6b39bc4f211cdc337f5dcfa84316904e1485953`。
  不是沿用之前候选 APK 的 smoke。主机 58 项 package-manager、21 项 app 测试证据仍
  为 §W，不因安装重跑而声明增加测试或验证真实事件超时。
- run-as 读取现有 rootfs state：版本 `20260815`、READY、原 installedAt 保留；
  Linux home 仍约 32 KiB，rootfs 约 3.17 GiB。证明未执行重新安装/数据重置，未声明
  所有 home 文件逐字节比较。新 app 进程运行，ADB 已恢复非 root shell 身份。

### 未证明与复现

本轮解决最终 APK 安装工作空间，不改变 §L 的 arm64 ptrace PRoot 阻断；默认 smoke
不验证实际 PackageService、慢速 LocalSocket 输入、终态恢复、图形/头显或 Release。
剩余任务仍是连接/写请求、多页与恢复的总耗时边界，以及实际事务/页面交互 Gate。
如果其它占用继续增长，保留数据换装也可能空间不足，不能把这次结果当成自动通用修复。

Debug 构建：`bash scripts/build-linux.sh --skip-bootstrap`；以用户指定模拟器执行
`bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`。
确实空间不足且拟换装同签名 APK 时，可先执行
`bash scripts/adb-linux.sh -s <指定模拟器> shell pm uninstall -k com.zkwz.spatialstudio`，
随即运行上述 smoke，结束核对 rootfs/home。Release 用户命令仍见 §G，需要正式
keystore；签名冲突换装会清 app/rootfs/home，需重新安装验证。Release 静态断言不覆盖
头显目视、空间输入、商店交互或长期稳定性。只读检查与本机输出留在项目 tmp，未入库
任何本机路径、设备序列号或其它应用枚举内容。

## §Y 分页/恢复共享预算与迟到连接、写入拒绝（2026-10-03）

### 缺口、依据与修复

§W 的单连接截止点仍允许每个分页 RPC 重新获得完整预算；恢复 loop 又使用
nanoTime+duration 相加，查询可能超过剩余总时长。对照官方
[System.nanoTime API](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/System.html#nanoTime())
（2026-10-03 读取）继续使用 elapsed 差值，不用绝对值相加比较。成功线为“多页与恢复
不能通过新连接续期，迟到结果不能发布”，不宣称协作式检查能硬抢占平台阻塞 I/O。

PackageReadDeadline 增加保留原 start/duration 的连接视图；每个读取视图还保留本次
RPC 的读取上限。列表/搜索/详情持有 mutex 后共享 120 秒，plan 共享 180 秒；所有
后续页沿用预算，不返回部分列表/详情或确认计划。RPC 在 connect 前建立/检查预算，
connect 参数缩至剩余时间（不超过已有 8 秒连接参数）；连接返回后、写入/flush 后、
输入/解析后都检查，迟到连接立即关闭且不发送请求，迟到写入不读取/发布响应。

commit 恢复使用独立共享单调预算（生产 15 分钟），get_tx 单次读取仍不超过 5 秒与
剩余时间，delay 也按剩余时长缩短；迟到 Completed 不能变成成功。超限不取消或重发
commit。协议 v5 不变，无 native helper/签名/依赖变动。首次编译发现 lockedRpc 的旧
位置参数调用错位，改为命名 parse 参数后重新测试通过；不是忽略编译错误。

### 已验证

- package-manager 62 项、app 21 项主机测试通过，`:app:assembleDebug` 通过。
  新增 4 项：列表/搜索/详情/plan 各跨两页累计过期拒绝最终结果；恢复两次查询
  400+400 ms 在 1000 ms 预算内成功、600+600 ms 的迟到终态拒绝；迟到 connect/
  write 均关闭连接且不读取响应；连接视图保持原起点并同时遵守短 RPC 读取 ceiling。
  注入时钟模拟累计时间，既有超限原 tx 恢复、页身份/完整性、单连接滴流全部保持全绿。
- 最终 APK SHA-256 `869f4ca12269be78980a777702c637a7f2efffe664188e6a611875d57a4d2ff4`，
  设备实际 base.apk hash 一致。仅用户指定 AVD 验证；因可用空间仍约 1.5 GiB，沿用
  §X 同签名 `pm uninstall -k` 保留数据换装，默认 smoke 21.0 秒通过，报告
  `tmp/smoke-device-20261003-014432/report.md`。rootfs `20260815` READY、原 installedAt
  不变，未清 rootfs/home，没有操作其它应用或其它设备。
- whitespace 检查通过；未重跑无关全工程 Gate。

### 未证明与下一步

共享预算是协作式截止检查；底层 untimed connect、阻塞 write/flush 和同步 callback
若不返回，不能强制在截止点中断。Android/PICO timeout 与滴流 socket 注入未执行，
实际 ARM 大事务上的 120/180 秒与恢复时限也未校准。mutex 等待不计入该预算，分页
合并/最终复制等 CPU 段也没有硬抢占。不得以模拟时钟测试声称已证明整个调用硬耗时。
§L 的 PRoot 阻断与真实事务/页面/头显/Release 未证继续保留。后续核对底层连接/写入
的可中断实现，再推进外部数据库更新和可读元数据语义损坏，避免把超时完善当成阶段完成。

Debug：`bash scripts/build-linux.sh --skip-bootstrap` 后使用用户指定模拟器执行
`bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`；同签名
空间不足的保留数据换装见 §X。Release 构建/安装/smoke 沿用 §G，正式 keystore 必需；
Debug↔Release 签名冲突卸载换装会清 app/rootfs/home，需重新安装验证。Release 静态
断言只有无 probe receiver/非 DEBUGGABLE 等，不证明商店交互、头显输入/显示或长稳。

## §Z Android socket 内核超时与连接重试预算（2026-10-03）

### 缺口、依据与修复

§Y 的 untimed connect 返回后才能检查截止点，连接队列满时缺少内核等待上限。
成功线是验证真实 Android AF_UNIX 的满队列连接、对端不读/不写是否返回，并让
生产连接重试使用剩余单调预算；不据此声称整次 RPC 硬截止或真实包事务已证。

2026-10-03 读取 Android 16 release 分支的官方
[LocalSocket.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/java/android/net/LocalSocket.java) 与
[LocalSocketImpl.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/java/android/net/LocalSocketImpl.java)：
timed connect 直接抛 UnsupportedOperationException；SO_TIMEOUT 同时设置内核
SO_RCVTIMEO/SO_SNDTIMEO，但 setter 不创建 FD，getInputStream 会先创建 FD，取流
不消费输入。对照 [Linux socket(7)](https://man7.org/linux/man-pages/man7/socket.7.html)
（man-pages 6.19），超时限制 socket I/O syscall，包括 connect；部分进展可返回部分
字节，不能等同完整 write 的总时限。官方源码不替代当前固件行为，后者另行实验。

AndroidPackageConnectionFactory 改用 PackageReadDeadline，先取 inputStream 创建 FD，
再设置剩余 SO_TIMEOUT 后普通 connect；返回检查预算，失败关闭 candidate，重试
sleep 缩到剩余时长。未使用不支持的 timed overload，未增加 watchdog 或改变 v5 schema。

### 已验证

- 用户指定 PICO OS 6.1 x86_64 AVD 先做 3 项直接 socket 实验：100 ms 配置下，
  满队列 connect 103 ms、read 102 ms、1 MiB 不读对端 write 205 ms 返回 IOException。
  写入超过一次 timeout，说明不能把内核 timeout 当作完整写入硬上限。
- 最终 package-manager Android instrumentation 5 项通过：生产 factory 成功连接
  文件系统 socket 并读取字节；满 accept 队列使用生产 factory 约 103 ms 返回；
  缺失 endpoint 的 200 ms 重试预算约 200 ms 返回；静默读约 100 ms；不读对端写约
  209 ms。真实 Android socket，没有模拟 PackageService 或绕过 PRoot。
  记录为 `tmp/socket-timeout-production-result.txt` 与对应 timings 文件。
- package-manager 62 项、app 21 项 JVM 测试全绿，Debug/AndroidTest 构建与模块边界
  检查通过。测试依赖沿用已锁定 AndroidX JUnit/Espresso，仅进入测试 APK。
- 最终 Debug APK SHA-256 `6874c128de58ae3c5de79ea4a496543bc271668dd4e92d32315eb864221b2721`，
  设备 base.apk hash 一致。空间不足沿用 §X 同签名 `pm uninstall -k` 保留数据换装；
  默认 smoke 22.0 秒通过，`tmp/smoke-device-20261003-015349/report.md`。
  rootfs `20260815` READY、原 installedAt 不变、home 32 KiB 保留，无签名冲突数据重置。
  只操作用户指定 AVD 和项目应用/测试 APK，没有操作其它模拟器、真机或其它用户应用。
- 实验后卸载独立测试 APK；socket 均关闭，文件系统 socket 路径 finally 删除。
  官方源码下载只用于核查，结论记录后删除项目 tmp 中的源码/base64 临时文件。

### 未证明与下一步

上述结果证明当前 AVD 的停滞模式与生产连接路径，不证明 Swan 固件相同行为。
SO_SNDTIMEO 是 syscall 超时；native write 多次 syscall/部分进展可能累计超过一次
设置值。CPU/callback、mutex 等待、滴流写入与整次 RPC 硬截止仍未证明；不能把本轮
实验包装为整体硬 Gate 完成。§L PRoot 阻断、真实事务/页面重建/头显/Release 未证
继续保留。下一步审查可读 metadata 的语义损坏与外部数据库更新侦测。

复现：构建 `:package-manager:assembleDebugAndroidTest`，经 `scripts/adb-linux.sh`
向用户指定 AVD 安装测试 APK；执行 `shell am instrument -w -r
com.zkwz.spatialstudio.pkgman.test/androidx.test.runner.AndroidJUnitRunner`，核对 `OK (5 tests)`，
结束卸载测试包。所有设备命令显式指定用户所选 serial，机器信息只保留于忽略的 tmp。
Debug：`bash scripts/build-linux.sh --skip-bootstrap`，随后
`bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`（包含安装）；
同签名空间不足的保留数据换装见 §X。Release 用户构建/安装/smoke 命令见 §G，正式
keystore 必需；签名冲突清除 app/rootfs/home，需重装验证。Release 静态断言无 probe
receiver/非 DEBUGGABLE 等，不覆盖头显目视、空间输入、商店交互或长稳。

## §AA files 元数据结构损坏与缓存计数校验（2026-10-03）

### 失败现象、排查依据与停止线

§U 的普通文件/读取检查不能识别可读但损坏的元数据。先扩充真实 libalpm 夹具再执行
生产 handle_line：错误 `%FILE%` header、未知 section、含 NUL 的正文均返回成功空
desktopFiles；缺少行/section 终止符和重复 FILES section 也返回成功。主机红测确实
失败在 metadata-0 的 `ok=true`，记录为 `tmp/package-metadata-red.log`，未隐藏失败。

2026-10-03 读取 pacman 7.1.0 与当前构建版本 `7.1.0.r9.g54d9411-2` 对应的官方
[be_local.c](https://gitlab.archlinux.org/pacman/pacman/-/blob/54d9411/lib/libalpm/be_local.c)，
核对 local_db_read/write 的 FILES/BACKUP 分节、1024-byte reader buffer、空行终止。
两个版本该文件一致；官方 [backup.c](https://gitlab.archlinux.org/pacman/pacman/-/blob/v7.1.0/lib/libalpm/backup.c)
允许 backup 无 hash，不能擅自强制 tab/hash 格式。
writer 在无 files/backup 时输出空文件；空文件不能一律判损坏。
local DB validate 主要检查数据库版本，并不证明每个 files 正文有效。

成功线是拒绝能明确识别的 framing 损坏，并保留合法空包/backup-only/文件名控制字节；
不自建包数据解析器，不宣称完整元数据修复或外部 pacman 更新 Gate 已证。
新校验只验证结构与行数，实际路径仍由 libalpm getter 提供，不修改数据库。

### 修复与已验证

- 新增 local-files-metadata.h 流式固定缓冲检查：只接受独立 FILES/BACKUP section，
  拒绝重复/未知 section、NUL、超出上游 reader 能力的行、缺少 LF/空行终止。
  section 内普通百分号文本仍是文件名，tab/CR 不被清除；backup 行内容仍交给 libalpm。
  合法空文件与空 FILES section 接受。比对预检的完整文件行数与 getter count，不相同
  返回既有 7007，而不是输出已缓存的部分/旧列表。v5 wire 不变。
- 真实主机 libalpm 验证新增 14 个案例：6 种 framing 损坏、合法空文件/空 section/
  backup-only/组合 section、已缓存列表后的计数变动、合法百分号/tab/CR 字节，
  1022-byte 行正文接受而 1023-byte 行正文拒绝。宿主实际生成的 358 个包 files 全部
  通过预检，证明本轮宿主样本兼容；不据此宣称所有未来数据库格式均兼容。
- `bash scripts/test-package-pages-linux.sh` 通过，原 2000 包列表/搜索各 16 页、2000 项
  升级、各 1000 项安装/卸载计划、1000 条转义 desktop 路径 9 页与其它消息边界保持绿。
  `test-package-identity-linux.sh` 通过；package-manager 62 项、app 21 项 JVM 测试
  零失败，模块边界与 Debug 构建通过。证据为 `tmp/package-metadata-final.log` 等。
- helper 已按输入 hash 实际重编为 AArch64；APK 内 `assets/guest-bin/package-service`
  与本轮产物逐字节一致，SHA-256 `91bdf4e741ec9f2af5875d2e43ff6c5569a3628c8589cdcad8a301f1c0818733`。
  最终 APK SHA-256 `4b4d0a998ef476f06a913ea9a55e90506aff76fb95c9bac3e520defe5db5c6f8`，
  安装后的 base.apk hash 一致。此项证明构建供给，不能证明 ARM helper 实际运行。
- 仅用户指定 AVD 安装验证，沿用 §X 同签名 `pm uninstall -k` 保留数据换装；默认
  Debug smoke 21.0 秒通过，报告 `tmp/smoke-device-20261003-020622/report.md`。
  rootfs `20260815` READY、原 installedAt 不变、home 32 KiB 保留；无签名冲突重置，
  未操作其它设备或其它用户应用。默认 smoke 不启动真实 PackageService。

### 未证明、下一步与清理

§L x86_64 AVD 的 ARM ptrace PRoot 阻断继续存在，不能跑真实元数据/包事务 Gate。
结构合法但内容错误、已被清空的首次读取、同计数路径替换、backup/desc 的其它语义
损坏和预检与 getter 间的并发变化均未解决。缓存 count 不符会拒绝结果，但没有自动
重载 libalpm cache；外部修改后相同计数的旧路径仍可能返回。下一步需明确数据库变更
侦测与缓存重载的边界，包括分页和已确认计划失效；不能把本轮 framing 修复称作该 Gate。
实际 ARM 读取成本、故障恢复和头显/Release 继续未证，Phase 6.1 不标完成。

临时夹具/主机 test binary 位于项目 tmp/package-pages-test，结论固化后清除；官方源文件
只为按需核查下载到项目 tmp，记录结论后删除，不复制动态上游正文进 Git。
复现主机测试用上述脚本；Debug 构建 `bash scripts/build-linux.sh --skip-bootstrap`，
安装与 smoke 为 `bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`。
同签名空间不足保留数据换装见 §X。Release 用户构建/安装/smoke 见 §G，正式 keystore
必需；Debug↔Release 签名冲突换装清 app/rootfs/home，需重装验证。Release 静态检查
无 probe receiver/非 DEBUGGABLE，不覆盖商店交互、头显输入/显示或长稳。

## §AB 外部数据库变化、缓存重载与旧计划失效（2026-10-03）

### 缺口、依据与修复

§AA 仅以文件行数识别缓存漂移，无法检测相同行数/大小的路径替换、desc 或 sync 变更。
本轮真实 libalpm 夹具先读取缓存，再改变文件并保留行数/大小、恢复 mtime：未重载前
getter 仍返回 first.desktop；sync archive 已替换时，旧 getter 仍为 2.0-1。生产处理器
重载后分别返回 other.desktop 与 3.0-1，证明修复针对真实 cache 行为。

2026-10-03 查阅 pacman `7.1.0.r9.g54d9411-2` 对应的官方
[db.c](https://gitlab.archlinux.org/pacman/pacman/-/blob/54d9411/lib/libalpm/db.c)、
[handle.c](https://gitlab.archlinux.org/pacman/pacman/-/blob/54d9411/lib/libalpm/handle.c)
与公开 alpm.h：用公共 initialize/options/repository API 重建 handle，列表 setter 复制
所需内容，不调用私有 cache API。对照 [stat(2)](https://man7.org/linux/man-pages/man2/stat.2.html)
比较 inode/size/mtime/ctime 等；stat 本身不能证明并发原子快照，因此数据读取每个 RPC
短持 ALPM lock，响应后释放，不跨页或 UI 确认等待持锁。
也评估 [inotify(7)](https://man7.org/linux/man-pages/man7/inotify.7.html) 的非递归、别名与
overflow 边界，本轮未引入依赖 PRoot 尚未验证 watch 语义的增量监控路径。

成功线：正常遵守 ALPM lock 的外部更新可让缓存重新读取，旧页/计划/迟到提交不能
继续使用旧数据库；失败不得发布旧缓存、删外部锁或抹掉已知终态。停止线：不声称
绕过锁的并发编辑、完整 metadata 语义检查或 ARM 事务/性能 Gate 已完成。

- database-state.h 保存排序后的精确文件状态记录，不使用可能碰撞的目录 hash。
  观察 db 根身份、local/sync 目录、local 条目及包目录的 desc/files、sync 条目；忽略
  atime 与 db.lck 引起的根目录时间/nlink 变化。最多 300256 条，错误/OOM 拒绝结果。
  db/local 必须存在且为目录，避免重载把被移走的 local DB 创建成成功空库。
- idle 数据 RPC 比较基线，变化后提升 generation、用公共 API 重建 handle，并在第二次
  扫描一致后换入。保留签名策略、repository/server/usage、cachedirs/gpgdir/logfile、
  sandbox/checkspace 及所有已设置 callbacks/context；以后新增 load_handle 配置也必须
  同步重载。读锁由原 handle 持有，换入新 handle 后仍直到响应结束才释放原锁。
- Awaiting 计划释放快照，保留原 tx 的 Failed 终态；旧 list/search/details 页面与
  get_plan_page/commit 返回 7003。prepare/commit 取得 ALPM lock 后再检查，迟到变化
  在应用目标前拒绝。已知 Completed/Failed 不因后续外部变更消失，busy control 不重载。
- 新读锁不能被不读响应的 peer 无限保留：对照
  [send(2)](https://man7.org/linux/man-pages/man2/send.2.html)、
  [poll(2)](https://man7.org/linux/man-pages/man2/poll.2.html)，回复使用 MSG_DONTWAIT/
  MSG_NOSIGNAL 与单调 5 秒发送预算，部分进展/EINTR 不续期；失败关闭该连接。
  event peer 丢失不取消真实事务；此预算只覆盖回复发送，不是整个 RPC 的硬时限。

### 实验失败与额外修复

新增 fork 夹具首次未 fflush 导致继承输出缓冲污染 JSONL；移除包后的尾页请求又漏传
generation/epoch，正确收到 7001。两处都是测试错误，修正后重跑，不改变协议去放行。

空计划确认实验暴露产品缺陷：日志 `transaction not prepared`，服务错误返回 7006，
记录于 `tmp/package-database-final-proof.log`。官方
[trans.c](https://gitlab.archlinux.org/pacman/pacman/-/blob/54d9411/lib/libalpm/trans.c)
在无 add/remove 的 prepare 直接返回成功，但 commit 先要求 STATE_PREPARED。
服务现在仍核对身份、拿锁再查数据库与重新 prepare；无目标时按 no-op 完成并释放锁，
不调用 libalpm commit、不写包也不制造进度。该修复不是接纳错误状态冒充提交成功。

### 已验证

- `bash scripts/test-package-pages-linux.sh` 全绿；新增真实数据库集成共 35 条 RPC 响应，
  覆盖同计数/大小/恢复 mtime 后的路径变化、atomic desc、sync cache 替换、包目录换版/
  删除/新增、三类旧分页、旧计划/提交、commit 拿锁后的迟到变化、原 Failed tx 保留。
  签名/仓库/服务器/usage、缓存/gpg/log、sandbox/checkspace 与 callbacks/context 均有断言。
- 真实 fork + 小 send buffer：另一 libalpm 进程在父进程读响应尚未发送完时，不能取得
  db.lck。外部锁读请求返回 7002 且不删锁，已知终态仍可读；sync 非目录/local 被移走
  返回 7007，恢复后可读，没有重建丢失的 local DB。
- 非读取 peer 的整个 handler 约 6181 ms 返回并释放锁（含扫描与 5 秒发送预算），
  后续 RPC 成功。不能把 5 秒发送预算当作整体 5 秒时限。空 no-op 丢最终响应后仍可
  get_tx 查询原 Completed，随后外部改库/重载仍保留；没有下载、安装或删除实际包。
- 原 2000 包 list/search、2000 upgrade/各 1000 add/remove 计划、1000 desktop 路径、
  358 份宿主 metadata 与 14 个 framing 案例保持绿；identity 测试通过。
  package-manager 62 项、app 21 项 JVM 测试零失败，模块边界与 Debug 构建通过。
  主机证据：`tmp/package-database-final-green.log`。
- AArch64 helper 已按新输入实际重编。APK 内 helper 与本轮产物一致，SHA-256
  `79af0559958f55f1102063582d508618b713688c555fcd65d0537c56c48bc327`。
  最终 APK SHA-256 `7e530661c19009241a5faf275a242aed9069f2a08aa8097f02f3a1146f4a3f22`，
  设备 base.apk hash 一致。只操作用户指定 AVD，沿用 §X 同签名保留数据换装；默认
  Debug smoke 29.7 秒通过，`tmp/smoke-device-20261003-023754/report.md`。
  rootfs `20260815` READY、原 installedAt 不变、home 32 KiB 保留；没有签名冲突重置，
  没有操作其它设备/应用。供给和默认 smoke 不证明 PRoot 内 helper 的实际执行。

### 未证明、下一步与清理

扫描是 O(数据库条目数)，每页都扫描并短持写锁；宿主样本只能证明正确性，ARM PRoot
时延、与办公共存的开销及大数据库资源预算未校准。单调 send/poll 受调度影响，也未
做 ARM 滴流/信号故障矩阵。没有 body hash，保持全部观测字段不变的内容修改或绕锁
并发修改不受原子性保证；损坏 desc 被 libalpm 忽略、其它正文语义损坏仍需专项处理。
§L 的 ARM ptrace PRoot 阻断、真实包提交/恢复、长事务切页/重建、头显与 Release 未证
继续保留；本轮不将 Phase 6.1 标完成。下一步补服务端输入/连接停滞边界与 local desc
损坏检查，再在可运行 arm64 PRoot 的授权环境回归真实事务。

结论固化后清除项目 tmp 中的源文件下载与 package-pages-test 临时夹具/binary；保留
日志摘要，主机复现用上述脚本。Debug 构建 `bash scripts/build-linux.sh --skip-bootstrap`，
安装/smoke 为 `bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>`。
同签名空间不足保留数据换装见 §X。Release 用户构建/安装/smoke 命令见 §G，正式
keystore 必需；签名冲突换装清 app/rootfs/home，需重新安装。Release 静态断言无 probe
receiver/非 DEBUGGABLE，不覆盖商店交互、头显输入/显示和长稳。


## §AC 服务端请求 framing 与连接停滞边界（2026-10-03）

### 问题、依据与停止线

§AB 已限制回复发送，但普通连接仍无限等待请求；旧超长缓冲重置会把尾部当作新请求。
busy control 的 SO_RCVTIMEO 每次 read 重新计时，滴流输入可持续占用事务安全点。
成功线：沉默/滴流/信号中断不能续期，超长、原始 NUL、非法 UTF-8 和部分 EOF 不进入
业务；下一正常连接可处理，丢 peer 不取消事务。停止线：不扩为业务硬抢占、不声称
完整 JSON 语法检查或 ARM PRoot/真实包事务 Gate 已证。

2026-10-03 查阅 Linux man-pages
[recv(2)](https://man7.org/linux/man-pages/man2/recv.2.html)、
[poll(2)](https://man7.org/linux/man-pages/man2/poll.2.html) 与
[RFC 3629 / STD 63](https://www.rfc-editor.org/rfc/rfc3629)：MSG_DONTWAIT 按调用生效，
流式输入可短读/EOF，poll 受调度与 EINTR 影响；UTF-8 拒绝过长编码、surrogate 和
超过 U+10FFFF 的值。模拟器交叉构建采用项目 NDK 29，遵循官方
[其它构建系统](https://developer.android.com/ndk/guides/other_build_systems)
（页面更新 2026-03-06）的 x86_64-linux-android35 clang target。

### 修复与测试失败排查

- request-frame.h 统一接收：正文 65534 bytes + LF，保留 LF 后已接收帧；遇非法帧
  关闭连接，不清空缓冲继续执行尾部。recv(MSG_DONTWAIT) + poll 使用单调共享预算，
  不改变原 FD flags，POLLHUP 后仍接收最后字节。
- 普通连接共享 5 秒输入预算，最多 32 帧；control 每批最多 8 peers 共享 200 ms。
  字节/帧/peer 进展不续期。接纳的业务可执行到结束，随后输入检查才拒绝超时帧；
  不能把输入预算写成整次 RPC 的硬截止，也不因 event peer 丢失取消事务。
- 首次生产 control 集成测试错误地沿用构建域 PRoot -0：SO_PEERCRED 被改为 0，
  host-bound /proc/self/status 为真实 UID，peer 校验拒绝，时限断言失败。确认后保留
  产品鉴权，测试改在同 Arch 域的非 fake-root PRoot 执行；getuid 与真实 UID 一致，
  control 滴流约 201 ms 后退出，后续良好 peer 成功。
- 更早一次父测试断言失败且 fork 子进程尚在时，PRoot wrapper 返回 0；旧管线继续
  只验证其它输出，出现假绿。现在 verify 还必须读取本轮重写的服务测试报告，断言
  10 项生产 socket 测试完成标记，不能只凭 wrapper exit code。失败日志保留在
  tmp/package-request-service-host.log 与 tmp/package-request-service-verified.log。

### 已验证

- bash scripts/test-package-requests-linux.sh：22 项真实 socket 测试通过，覆盖沉默、
  30 ms 滴流、信号中断、中文/emoji 与非法编码、原始 NUL、尺寸边界、半关闭/部分
  EOF、分片 UTF-8、缓存多帧及预算过期后拒绝缓存帧；三种 150 ms 实验均约 150 ms。
  identity 回归通过。主机记录 tmp/package-request-host-final.log。
- bash scripts/test-package-pages-linux.sh：10 项生产 serve_client/pump_control 集成
  通过，含闲置回复后约 5005 ms 退出、后续连接、35 帧只执行 32 帧、超长尾部拒绝、
  无 LF/NUL/非法编码拒绝、control 滴流后续连接与部分 EOF 后同批良好 peer。
  使用真实 libalpm、真实 socket，不下载/安装/删除包；busy/tx/event fd 保持断言
  仅是控制状态测试，不宣称真实下载事务执行。原 35 条数据库 RPC 及分页/metadata
  回归全绿，证据 tmp/package-request-service-final.log。
- 同一 request-frame-test.c 用 NDK 编译后，只在用户指定 PICO OS 6.1 Android 16
  x86_64 AVD 的原生 shell 进程执行；22 项通过，三种预算约 150 ms。
  tmp/package-request-emulator-test.log 是真实 Bionic syscall 证据，不能写成
  ARM glibc/PRoot PackageService 已执行。
- helper 按新头文件输入实际重编；package-manager 62 项、app 21 项 JVM 测试
  零失败，模块边界与 Debug 构建通过。tmp/package-request-debug-build.log。
  APK 内 helper 与产物一致，SHA-256
  5d0becad6df6f45bed39cdf46a514d497210e441bf5d23e40de8c5e5e440e3e1。
  APK SHA-256 9749e916869499d66c4a8c5449bec1eadeceafea35afb55696584674b0e03220。
  设备 base.apk hash 一致；仅操作用户指定 AVD，沿用 §X 同签名保留数据换装，
  默认 Debug smoke 29.7 秒通过，tmp/smoke-device-20261003-030513/report.md。
  rootfs 20260815 READY、原 installedAt 不变、home 32 KiB 保留；没有签名冲突重置，
  没有操作其它设备/应用。这只证明供给与默认 smoke，不证明 guest helper 实际运行。

### 未证明、下一步与清理

保持 §L 的 ARM ptrace PRoot 阻断，真实事务/故障注入、长事务切页与 Activity 重建、
头显、Release 未证；Phase 6.1 不标完成。请求帧检查不等于完整 JSON parser；escaped
NUL、字段定位/重复键及其它 JSON 语义需专项审查。local desc 损坏和 ARM 扫描/读锁
成本仍开放。下一步补上述输入语义与 local desc 检查，再在授权 ARM 环境回归真实事务。

已删除指定模拟器 /data/local/tmp/spatialstudio-request-test 独立测试目录及项目
临时夹具/交叉测试 binary；保留回归源码/脚本与日志，可用上述主机脚本复现。
Debug 构建：bash scripts/build-linux.sh --skip-bootstrap；安装并验证：
bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>。
同签名空间不足的保留数据换装见 §X。Release 由用户按 §G 正式 keystore 构建，
安装和 smoke 也须显式 --serial <指定模拟器>；签名冲突换装清 app/rootfs/home，需重装
rootfs/overlay。Release 静态项为无 probe receiver、非 DEBUGGABLE 等；不覆盖头显
商店交互、输入/显示和长稳。本轮 agent 未安装或测试 Release。


## §AD 请求字段语义与无效输入的事务保留（2026-10-03）

### 问题、依据与停止线

§AC 的 framing 不检查字段语义。旧 extract_string/extract_int 用 strstr 查找字段，
json_unescape_into 只去掉反斜线且允许截断；packages 抽取最多 16 项后直接返回成功。
用上一提交的真实生产 C 最小实验，根对象没有 op、只有 meta.op=cancel 时，合成控制状态的原 tx
进入 Cancelled；17 个包目标被成功接纳为 16 个，证明风险，不只是代码推断。
日志 tmp/package-json-before-proof.log。未进行真实安装/删除包事务。

2026-10-03 查阅 [RFC 8259 / STD 90](https://www.rfc-editor.org/rfc/rfc8259)
（2017-12）：JSON 的 object/string/number 语法、重复名称互操作风险、surrogate/Unicode
和实现资源限制。也检查官方 [jsmn](https://github.com/zserge/jsmn/blob/master/jsmn.h)
及 [cJSON](https://github.com/DaveGamble/cJSON) 的职责与接口；tokenizer/通用树解析仍需
业务类型、身份、整数 lexeme 和资源预算审核。本轮不新增运行库或 vendor 上游源码，
只实现 v5 已声明的平面、已知类型请求 schema，不把任意 JSON 值转成业务请求。

成功线：完整解析/类型/字段/目标校验发生在拿锁和清 tx 前；坏请求不能改变已知
事务，合法转义不改变身份/目标。停止线：不扩为通用 JSON parser、不称 ARM PRoot
或真实取消/下载事务已通过，也不改变原 client 的 v5 正常请求字段。

### 修复与失败排查

- package-request.h 使用 caller-owned 有界结构，无递归/全局当前请求；最多 11 个
  已知字段，packages 是唯一数组且 1～16 项。解码后重复 key、未知/无关字段、嵌套值、
  缺标点/尾随正文/注释、错误类型及过长输入均拒绝。禁止截断多余包目标。
- 解码 JSON 标准 escapes 与成对 surrogate，拒绝 U+0000、原始控制字节、非法 escape/
  UTF-8/孤立 surrogate；字段按解码后 byte 限制，包名保持 ASCII 及 63-byte 实际预算。
  v/offset/generation 只接受 int32 整数 lexeme，保留小数/指数/overflow 拒绝规则。
- handle_line 先 parse + 校验 op 所需字段/长度/目标，再拿锁/分发；无效请求返回
  7001 且 id 为空，不信任尚未完整验证的身份。合法 id 非空/最多 79 bytes/无控制字节，
  全部 id formatter 缓冲扩至 512，最坏转义不再截断；不改变 JSON 业务响应字段。
- 首次新测试误断言不存在的 code 字段（实际协议为 errorCode），测试失败退出；
  修正夹具后完整管线重跑。旧版取消实验起初只检查 cancel_requested，却忽略了
  无 ALPM handle 的模拟控制状态会立即 clear 到 Cancelled；改为断言真实 phase 变化，
  没有修改产品去满足测试。

### 已验证

- bash scripts/test-package-requests-linux.sh：原 22 项 socket 回归、65 项请求 parser
  语法/Unicode/整数/字符串/数组边界通过。固定 seed 的 4000 项语料由 Python JSON
  parser 独立判定重复 key、类型与字符/尺寸可接纳性，C 接受/拒绝结果全部一致。
  tmp/package-json-host-final.log。语料检查 framing/parser，不冒充全部业务 op 回归。
- 相同 C 源码与相同语料经项目 NDK 29 x86_64-linux-android35 编译，仅在用户指定
  Android 16/PICO OS 6.1 AVD 的原生进程执行：65 + 4000 项通过。
  tmp/package-json-emulator-final.log；不是 ARM glibc/PRoot 服务执行证明。
- bash scripts/test-package-pages-linux.sh：新增 16 项生产状态断言通过，坏嵌套/重复/
  malformed packages/NUL/缺字段/无关字段/控制 id/非 ASCII 包名/offset 等不改变
  tx/hash/plan_generation/targets/phase/busy/cancel/event fd；最大 79 个 quote 的
  合法 id 完整回传。保留原 10 项生产连接测试、35 条真实数据库 RPC 和分页/metadata
  矩阵全绿。tmp/package-json-integration-final.log，未下载/安装/删除真实包。
- ARM helper 真实重编；APK helper 与产物一致，SHA-256
  f1f87f40b3712a56dda99f1c02de54a8dc933625163b5a6e70b82f55af6cf864。
  APK SHA-256 674b3dfd7c1208e5c1e553a002d7b029cf3ba8f2591383546d09f5980fae4c26。
  package-manager 62 / app 21 项 JVM 测试零失败，模块边界与 Debug 构建通过，
  tmp/package-json-debug-build.log。

### 安装空间失败与恢复

本轮同签名 pm uninstall -k 后，默认安装仍返回 INSTALL_FAILED_INSUFFICIENT_STORAGE，
13.1 秒失败：tmp/smoke-device-20261003-031846/report.md。-f 和指定 internal volume
均未解阻；不改默认脚本去忽略失败、不清其它应用/系统缓存、不清 app/rootfs/home。
临时 adb root 仅作本应用私有数据只读检查；root shell 安装出现 binder transaction
failure，该路线放弃，已恢复非 root adbd。只读检查证明本应用缓存不足以腾挪。

最终把 rootfs 的一个普通 firmware 文件（63571696 bytes）临时备份到项目忽略的 tmp，
先比对设备/备份 SHA 和尺寸再腾挪；非 root adbd 独立安装成功。启动前恢复内容与
mode/UID/GID/mtime/SELinux 标签并逐项检查，文件 ctime 不保证原值。数据重置未发生。
这是一轮局部空间恢复实验，不作为通用安装入口，不引入设备私有路径或文件副本入库。
tmp/package-json-space-recovery.log 的 restored PASS 与 tmp/package-json-relocation-install.log
的 Success 保留；可调用 CLI 依据为 Android 16 官方
[PackageManagerShellCommand](https://github.com/aosp-mirror/platform_frameworks_base/blob/android16-release/services/core/java/com/android/server/pm/PackageManagerShellCommand.java)
与指定设备 pm help（-f/--force-uuid），不得把失败 flag 当成已解决空间问题。

已安装 APK SHA 与本轮产物一致；未重复安装的 Debug smoke 15.4 秒通过，
tmp/package-json-installed-smoke-report.md。实际调用生产 ensure_rootfs 探针，验证
rootfs READY、AppStream 元数据、targetSdk/ABI、Debug receivers；未跑 --full。
原 rootfs installedAt、home 32 KiB 保留。不能写成原默认安装脚本已通过。
局部备份已在启动前恢复，并已删除项目备份；非 root adbd 已恢复。

### 未证明、下一步与清理

Phase 6.1 S6 继续开放：§L ARM ptrace PRoot 阻断、真实包事务/故障注入、长事务切页与
Activity 重建、ARM 数据库成本、头显和 Release 未证。新解析只验证 v5 请求 schema，
不宣称支持通用/未来扩展 JSON；新增字段需同步协议、client、parser 与验证。下一步
检查 local desc 损坏是否被 libalpm 包装为成功缺项，再在授权 ARM 环境回归事务。

已清除指定模拟器 JSON binary/语料目录、项目临时旧版探针/备份与
package-pages-test 夹具，保留回归源码/脚本和证据日志。Debug 正式复现：
bash scripts/build-linux.sh --skip-bootstrap；
bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>。
当前小磁盘需先有足够安装空间；失败不能自动清 app 数据。Release 由用户按 §G 的
正式 keystore 构建/安装/smoke，设备命令显式 --serial <指定模拟器>；签名冲突换装会
清 app/rootfs/home，需重装 rootfs/overlay。Release 静态项无 probe receiver/非 DEBUGGABLE，
不覆盖头显商店交互、输入/显示和长稳；agent 未装/测 Release。


## §AE local desc 损坏的最小复现与修复边界（2026-10-03，尚未修复）

### 问题、依据与停止线

§AD 下一步是确认 local desc 损坏是否被 libalpm 包装成成功缺项。本轮仅链接当前
生产 C 与真实 libalpm 做主机最小实验，没有更改产品，没有重装 APK，也没有操作其它
设备。实现修复前的成功线：确认 getter/cache 的真实行为、允许的最小合法 desc、
数据库目录被忽略的情况，并确定不能靠 errno/日志代替正式状态。停止线：不把
诊断成功写成修复或 ARM PRoot Gate，不新增完整 pacman metadata 解析器。

主机 pacman 7.1.0 / libalpm 16.0.1（项目现有构建域）。2026-10-03 读取官方固定
commit 54d9411 的
[be_local.c](https://gitlab.archlinux.org/pacman/pacman/-/blob/54d9411/lib/libalpm/be_local.c)，
源文件 SHA-256 52fc17e6a34209ca93c65413f8f8b1cda863c943154626ccb60fbc6d705bb1bc。
浏览工具无法访问该页时，改用项目 tmp 中 Python HTTPS 读取同 commit 官方 raw URL，
确认源码正文后再分析；未以缓存摘要代替当前源码。

- local_db_populate 从目录名提取包名/版本。目录名非法、重复同名包或 BASE 读取失败
  会记录日志并 continue；其余 metadata 错误主要按 warning-only 处理。
- DESC getter 采用 lazy load；NAME/VERSION 与目录推导值不符只记错误，不改变推导的
  身份。未知 section 上游允许跳过，不能因为本服务不认识而一律判坏。
- writer 总是输出 NAME/VERSION，其它如 DESC/ARCH 为可选；行缓冲 1024 bytes。
  “简介为空”不等于损坏，不能强制所有可选字段非空，也不能读取 ERROR 日志当 IPC。

### 已验证与失败排查

临时 probe 每案例独立进程/handle，创建隔离 local 数据库、ALPM_DB_VERSION=9 与
一个包，建立生产数据库状态基线；通过 handle_line + socketpair 调 list_installed 和
get_details。15 个案例、30 条真实生产响应完成；未进行安装/下载/删除实际包。
输出 tmp/package-desc-results.json 与 tmp/package-desc-experiment.log。

|案例|已安装列表|详情|意义|
|---|---|---|---|
|完整正常 desc|成功 1 包|成功|正向对照|
|仅 NAME/VERSION|成功 1 包|成功、空简介|最小身份合法，其它字段不可强制必需|
|desc 缺失|成功 1 包|7007|列表仍发布缺 metadata 的记录|
|desc 空文件|成功 1 包|成功、空简介|空文件与合法空简介未区分|
|NAME 不一致|成功 1 包|成功|日志指出 mismatch，输出仍用目录推导身份|
|VERSION 不一致|成功 1 包|成功|同上，不能靠 getter 身份发现内容不一致|
|只有 %DESC% 和 LF|成功 1 包|成功，简介为 %DESC%|截断 EOF 可被包装为错误文本|
|重复 NAME|成功 1 包|成功|重复 metadata 身份未被服务拒绝|
|仅未知 section|成功 1 包|成功、空简介|身份字段缺失没有阻止成功|
|chmod 000 的 desc|成功 1 包|成功|fake-root 夹具仍能读，不能据此证明真实权限拒绝|
|desc 含 NUL|成功 1 包|成功|未拒绝此损坏 framing|
|10000-byte value 行|成功 1 包|成功|服务成功处理，不能据 formatter 输出证明原正文完整|
|非法包目录名|成功 0 包|7001 unknown package|目录被 libalpm 忽略，成功空列表不是完整性证明|
|同名两个版本目录|成功 1 包|成功|重复目录被忽略，不能只看 cache count 成功|
|desc 是目录|成功 1 包|7007|非普通 metadata 仍未阻止成功列表|

第一次重复运行时，chmod 000 文件使 Python 重写夹具失败；改为每案删除并新建自身
隔离目录后重跑，15 案全部完成。该失败不是产品修复；mode 000 的 getter 结果只适用
此 fake-root 夹具，Android SELinux/真实 UID 下不可读仍未证明。

### 下一步实施与未证明

已证明当前产品存在缺口，**尚未修复**。实现顺序：

1. 用普通文件/nonblocking 读取约束检查 desc framing，拒绝 NUL、部分行/section、
   重复身份与不一致 NAME/VERSION；支持上游可选/未知字段，不替代 libalpm 输出。
2. 核对 local 包目录与公共 libalpm cache 身份的一一对应，避免非法/重复目录被
   continue 后发布成功空/不完整列表；不能用日志或仅总数相等代替身份对应。
3. 检查需覆盖启动已有损坏、外部变更重载与提交前拿锁后的复查；异常返回 7007，
   不输出旧 cache、不写/删 metadata，保留已知 tx 终态。单独测正常空库、最小
   合法 desc、真实宿主 writer 样本、恢复后可读、外部锁与 stale plan 兼容。
4. 内容扫描放在基线建立/重载的受锁路径并记录预算，避免每页无条件全库重读；
   相同 stat 字段下绕锁篡改、ARM 扫描成本、其它 metadata 语义仍不得宣称覆盖。

§L ARM ptrace PRoot 阻断、真实事务/故障注入、长事务切页/Activity 重建、头显与
Release 未证不变；Phase 6.1 仍开放。本轮 APK 沿用 §AD，未重复构建/安装/设备 smoke。
本次一次性 probe、官方源码下载、隔离数据库及 binary 已删除，保留输出记录；上述
案例与生产调用步骤是后续永久回归的输入，不把已删除 probe 写成现存脚本入口。
Debug 构建/安装/smoke 仍为 bash scripts/build-linux.sh --skip-bootstrap 与
bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>；当前
小磁盘安装限制见 §AD。Release 由用户按 §G 正式 keystore 命令且显式指定模拟器；
签名冲突换装清 app/rootfs/home，需重装 rootfs/overlay。静态无 probe/非 DEBUGGABLE
检查不覆盖头显商店交互、目视及长稳，agent 未装/测 Release。

## §AF local desc 完整性修复（2026-10-03）

### 问题、实现与依据

§AE 的成功缺项问题已修复。首次数据访问与外部变化后的 handle 重载在 ALPM lock 下
预检全部 desc，再调用 lazy getter；普通文件检查使用 openat/O_NOFOLLOW/O_NONBLOCK
与 fstat，FIFO/目录/符号链接不能进入 getter。校验 framing、唯一 NAME/VERSION、
目录名及公共 cache 的每包身份和总数；合法最小 desc、可选/未知 section 保留。
不是完整 pacman 值解析器，不解析日志。每行正文最多 1022 bytes、64 sections、
每 desc 2 MiB、整库 128 MiB/100000 包；已验证且 stat 未变的基线不逐页重读正文。

依据沿用 §AE 固定上游 be_local.c，并读取同 commit 的
[trans.c](https://gitlab.archlinux.org/pacman/pacman/-/blob/54d9411/lib/libalpm/trans.c)：
alpm_trans_init 拿锁但不加载包 cache，可在 getter 前预检。
[open](https://man7.org/linux/man-pages/man2/open.2.html) 与
[fstat](https://man7.org/linux/man-pages/man2/fstat.2.html) 的文件类型检查不等于普通
文件 I/O 硬截止。重载失败返回 7007；旧 Awaiting plan 失效并保留原 tx Failed，
已知 Completed 仍可查询。临时审核锁不覆盖整次 RPC，prepare/commit 原有拿锁后
复查继续有效，不宣称对绕锁写入具有原子性。

新增回归真实发现：空库缺 ALPM_DB_VERSION 时，alpm_initialize 会先补写文件，
原实验得到 7003 而非预期 7007。修复为初始化/重载前检查非空普通版本文件；
初次缺失使 helper 初始化失败，运行中丢失返回 7007，均不承担自动修复。
失败与修复记录为 tmp/package-integrity-identity-proof.log、
tmp/package-integrity-identity-final.log。

### 验证与安装排查

- scripts/test-package-pages-linux.sh 完整通过：23 项 framing、34 项生产 RPC 与
  真实宿主 writer；包含启动损坏、恢复、特殊文件、非法/重复目录、相同包数但 cache
  版本不符、版本文件不被重建。既有分页、35 条外部数据库响应、10 项生产 socket、
  16 项请求状态保留回归通过。记录 tmp/package-integrity-all-green.log。
- 指定 x86_64 Emulator 的 Android 原生 framing 23 项通过；只证明原生文件读取，
  不证明 glibc/libalpm 审核或 ARM PRoot 事务。记录 tmp/package-integrity-android.log。
- package-manager 62 项、app 21 项 JVM 测试无失败；模块边界与 Debug assemble 通过。
  最终 helper 已重编，APK 内字节一致；记录 tmp/package-integrity-build-final.log。
- 最终 APK SHA-256：e7bc5adca3bfec885788a7a2190e43655cf02b9e2066d9fa697bb10e85cb9c98；
  helper：f912a62879d7804fff9ffe70334cf78eb59de85996578af584fe56805ef3508d。

默认安装空间失败；同签名保留数据卸载后，临时备份约 63 MB 单个 firmware 文件仍
不足，失败后已恢复。扩大为本应用 rootfs 内七个普通 firmware 文件，逐个校验本地
备份 hash/尺寸后临时移出，普通 adbd 安装成功；启动前全部恢复 hash/尺寸/mode/
UID/GID/mtime/SELinux，ctime 不保留，adbd 恢复非 root。未清除 rootfs/home、未操作
其它 app 或设备。记录 tmp/package-integrity-multi-recovery.log 与对应 record.json。

最终已安装 APK smoke（不重复安装）14.7 秒通过：安装包 hash、targetSdk/ABI、Debug
receiver、实际 rootfs probe READY/AppStream、原 installedAt 与 home 32 KiB 保留。
报告 tmp/package-integrity-final-installed-smoke-report.md；中途旧 APK 的 smoke 不作为
最终代码证据。清理原生测试目录、临时 binary/夹具、上游下载和已核实恢复的备份，保留日志。

### 未证明与后续

§L 的 ARM ptrace PRoot 停止线不变；真实事务/故障注入、长事务切页与 Activity 重建、
ARM 扫描/读锁成本、其它 metadata 值语义、绕锁且保持 stat 的篡改、头显与 Release
均未证明。下一步回到 S6 与 Phase 6.2 的设置路由/应用选择器/已有窗口接口交接审核，
不以继续扩展 metadata 测试替代真实事务 Gate。

Debug 复现：bash scripts/build-linux.sh --skip-bootstrap；
bash scripts/install-linux.sh --configuration Debug --serial <指定模拟器>；
bash scripts/smoke-device-linux.sh --configuration Debug --serial <指定模拟器>。
需足够安装空间；本轮是独立安装后 smoke，不声称默认含安装 smoke 通过。
Release 由用户按 §G 正式 keystore 构建、安装与 smoke；签名冲突卸载会清除 app 数据、
rootfs/home，需重装验证。Release 静态断言无 probe receiver/非 DEBUGGABLE，不覆盖
商店操作、头显输入/显示与长稳；agent 未安装或测试 Release。
