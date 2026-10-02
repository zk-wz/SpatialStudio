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
bash scripts/install-linux.sh --configuration Release --allow-data-reset
bash scripts/smoke-device-linux.sh --configuration Release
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
