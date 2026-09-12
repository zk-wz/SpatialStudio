# 真机验证 Phase 6.1：AppStream 应用商店

> 真机：PICO Swan B3110，serial `PB331XPGL6150029G`。
> 日期：2026-09-12。
> 本文件只记录事实；产品范围见 `docs/progress/phases/phase-6.1.md`。

## §A 本轮结论

设备已授权。Debug 因签名冲突卸载重装，**应用数据 / rootfs / Linux home 已清除**后干净安装。
overlay 含 AppStream，sync db 为空。首次联网 `pacman` 同步 **没有 404**。

商店 UI 在修掉 Android 缺少 JDK StAX 的崩溃后可以离线浏览。发现页默认「已验证」
（GIMP / Mousepad / Thunar），「全部应用」出现未验证卡片。

三款代表应用已在商店 UI 完成安装→打开→关闭→卸载（Mousepad 打开曾走 Debug argv，卸载走商店；Thunar/GIMP 打开也走商店「打开」）。
头显目视、Release、完整 Debug smoke、事务故障注入未证。不得把 Phase 6.1 标成完成。

## §B 已验证（主机，此前）

|项|证据|
|---|---|
|AppStream 供给|`archlinux-appstream-data 20260910-1`；overlay SHA `0d72504f2b05f89e7073e2d660fe47538304b37b2fc562550a2bd1e3102e0352`|
|解析/合并|`:app-catalog:test` 通过；本轮补 Woodstox 后仍通过|
|陈旧 sync db 删除|overlay 内 `var/lib/pacman/sync/` 仅空目录|

## §C 已验证（真机 2026-09-12）

设备：`PB331XPGL6150029G device`。安装：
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
- 头显目视、滚动舒适度、JXL 图标观感、Release、完整 Debug smoke、事务故障注入。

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

不要无故 `--allow-data-reset`。下一步：头显目视与 Release smoke。

## §G Release 交接（agent 不代跑）

```bash
cd SpatialStudio
GRADLE_USER_HOME=/home/zkwz/projects/SpatialDesktop/tools/gradle-home ./gradlew assembleRelease
cd ..
bash scripts/install-linux.sh --configuration Release --allow-data-reset
bash scripts/smoke-device-linux.sh --configuration Release
```

Release 强制正式 keystore。Debug↔Release 换装会清 app 数据、rootfs 与 Linux home。
当前 Release smoke 不证明商店交互或头显体验。

## §H 续跑（2026-09-12 晚）

设备仍为 `PB331XPGL6150029G`。未再清数据。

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
