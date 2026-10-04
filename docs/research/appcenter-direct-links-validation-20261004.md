# 应用中心签名直链与本地 HTTPS 真机验证

> 日期：2026-10-04；环境：PICO Swan、PICO OS 6.2.0、Android 16/API 36、arm64-only。
> 范围：显式 Debug testing 的 NOTE 九入口供给、安装管理、启动防重与 APK 图标；Chromium 基础网页证据注明旧发布；未安装 Release。

## NOTE 九入口新发布（当前）

本轮将已有应用能力转换为本地固定版本预编译供给，通过原签名直链/完整 libalpm 路径
安装，不默认预装进 rootfs，也不提升 stable。新版本只验证本轮范围，历史功能不自动继承。

|项目|当前值|
|---|---|
|APK|Debug 1.0/code 1；SHA-256 `0a539630255413ce2feae9def4b2dfc66a22b3ac014c603ee013ed3ead93a88d`|
|发布|`note-apps-links-20261004`；schema v2；runtime `arch-arm-20260815-overlay-v1`|
|目录|177403 字节；SHA-256 `b1d807e4876111b24363ad9f1ef8b6d44db9c7a7ae44f5999324047fc9151d5e`|
|ZIP|915454300 字节，约 873 MiB；SHA-256 `f3d1eeb8a19ca8c29ec10ed7554e46b6a8d6b15254c73dd44a8bdf2faf9d4afb`|
|内容|323 包及其分离签名、仓库 DB/签名，共 648 成员；九入口对应七个应用包|
|应用|Mousepad 0.7.0-1、Chromium 153.0.8010.36-1、Thunar 4.20.10-1、GIMP 3.2.6-2、mpv 1:0.41.0-6、imv 5.0.1-2、LibreOffice fresh 26.8.0-2|

`build-mousepad.py --with-note-apps` 与 APK 共读 `candidate-apps.json`。每款严格锁定
app/desktop/package/version/profile；未知字段、命令、新版或串用入口拒绝。LibreOffice
三入口合法共包，目录不能下发 argv。发布缓存还含可选中文 LO 包及 Carlito/Caladea/Liberation 字体（当前卡片安装只选择核心包及必需依赖）；
foot/Host media 继续为 APK 能力，不进入额外下载安装列表。全套源包/DB签名保留。

失败/排查：原注册表只允许两款，LO 的 APK wrapper 也不存在，不能直接扩大服务目录。
本轮扩展固定九入口，并从已有实验证据复用受控 soffice.bin gtk3/Wayland wrapper：
跳过 oosplash 的 Android `/proc/version` 拒绝，仅退出 81 重启一次，不吞其它错误；
真实包存在才写 wrapper，卸载后清自身 wrapper。imv 的发行 desktop 带 NoDisplay=true，
已有 APK 安全覆盖提供可见入口；发行包仅声明 multimedia-photo-viewer，未附品牌图标。

真机发现 LO 事务 Completed 但 appInstalled=false：三个 desktop 是指向 `/usr/lib/libreoffice/share/xdg/` 的 guest 绝对软链接，Android File.isFile 把目标按宿主根解析。
修复为通用 guest 路径解析：绝对链接回到 guest root、相对目录链接逐段处理、最多16跳，
越界/循环拒绝；保留原 desktopId 和 pacman 所有权。主机测试覆盖绝对/相对目录链接、
目标删除、越界、循环与宿主目标；未修改 Linux 软件包或增加 LO 专属目录特判。
mpv 的测试辅助路径一度遗漏 epoch `1:`；安装/卸载/重装事务已通过，修正后再核对完整版本。

更新 APK 后第一次 Debug Provider 查询出现 60 秒 ADB 超时，未产生新事务；重启应用
（无清数据）后查询恢复，三个 LO 入口正确索引，整套离线卸载/缓存重装通过。
曾在 LO Committing 时提前发起 Mousepad remove，被事务准入拒绝，原提交未重发；
已改为顺序测试，并给 CLI 加宿主文件锁，在任何 ADB/服务操作前拒绝并发 Gate。
该观察不代替完整断线/提交中断矩阵；Provider 一次超时根因未定位。

按钮：StoreLaunches 在提交时同步占用 desktopId；同一入口返回 BUSY，发现/已安装/详情
共用 StateFlow 显示“正在启动…”并禁用按钮；完成/失败/取消释放。切页或收起提示不解除
占用，不阻断其它入口。单测覆盖同一入口跨页、不同入口、失败、排队/执行取消和租约释放。

图标：联网查阅公开上游图标/许可后，从固定 Arch ARM 包或 Chromium 固定版本源提取
SVG，转换成九款 512×512 透明 PNG。原 SVG/来源版本/成员/hash/作者/许可随 APK
`assets/store-icons` 提供，`drawable-nodpi` 避免预缩放；Fit 保留比例，卡片/详情均复用。
[GIMP 官方](https://www.gimp.org/about/linking.html)明确 Wilber 为 Aryeom Han、CC BY-SA 4.0；
[Xfce Mousepad](https://gitlab.xfce.org/apps/mousepad)、
[mpv 图标](https://github.com/mpv-player/mpv/blob/v0.41.0/etc/mpv.svg)、
[Chromium 图标](https://chromium.googlesource.com/chromium/src/+/153.0.8010.36/chrome/app/theme/chromium/product_logo.svg)、
[LibreOffice 源](https://github.com/LibreOffice/core/tree/libreoffice-26.8.0.2/sysui/desktop/icons)
均公开。foot SVG 自带 Lennard Hofmann/CC BY-SA 4.0 元数据；imv 使用项目图片查看器
vector，未知应用使用通用 vector，去掉字母占位。九 PNG 的 APK 实际字节/512px 已核对，
已查看转换后的实际图像；头显最终清晰度仍需目视。

实际安装管理：七个应用包分别完成实际 StoreController 安装→停两个服务→离线卸载→
恢复服务→缓存重装；终端始终 installed=true/installable=false，其它候选索引保留。
Thunar 首装新增11包、GIMP58、imv5、mpv55、LO40；已装 Mousepad/Chromium 也再循环。
LO remove=1（核心包），三目标入口及附带 Base/Draw/Math 等一起消失，重装一起恢复；
Calc/Impress 单独入口的实际包版本/固定 file 来源核对通过。依赖保留，不删 home 文档。
首次文件服务发送915454300字节，目录711148字节（至当时健康快照）；后续各循环 files=0，
证明共享 ZIP 复核缓存复用。ZIP 并非每款重新下载，也不是单款包体积。

真实双提交：startingDuring=true、duplicateBusy=true、startingAfter=false；只出现一个
1172×960 Mousepad Surface，PixelCopy为清晰空白文档，正常关闭后消失。
其 launchResult=Command:TimedOut，只证明等待结束；启动完成另由实际窗口/像素确认。
按钮的失败/取消释放由主机测试证明，未在头显实体连击或重做完整准备故障矩阵。

当前包的基本使用与清理（均沿统一 Wayland/PICO 既有路径，未改窗口/GPU消费者）：

|入口|本轮实际 Surface 与结果|未证明|
|---|---|---|
|Mousepad|1172×960 空白文档，真实打开/单实例双提交保护/正常关闭|中文编辑保存、头显|
|Thunar|640×517 home 目录，图标和工具栏可见；正常关闭|新建/复制/拖放完整工作流|
|GIMP|首启欢迎 800×754，关闭欢迎后主界面800×637可见；正常关闭|PNG/XCF/输入/resize；欢迎层下缘内容超出采集边界，未定位|
|Writer/Calc/Impress|三个1805×1017独立Surface；正文/表格/模板画面可见，关闭首启提示与窗口后全部消失|新版本文档保存/格式往返/演示/输入|
|imv|按NOTE结构化argv打开项目雪山JPEG，1280×720实际图像、比例正确，正常关闭|其它格式/缩放/输入；不带文件的商店打开不能证明图片功能|
|mpv|商店pseudo-gui空闲960×540窗口；正常关闭|本轮未重测实际视频/音频/性能|

GIMP 首启插件扫描耗时超出 open 命令等待，后续实窗才证明启动；日志同时有可选
PDF/脚本/AV1 组件缺 libgs.so.10/gjs/librav1e.so.0.8 的警告、xdg_foreign 未支持警告。
未为这些可选格式静默补包、改全局GPU或包装为完整审核通过。
图片 fixture 只通过既有项目测试集推送，截图/原始日志仅存项目 tmp，不提交。
最后只关闭本轮创建的空白/fixture窗口，保留应用安装、共享缓存、两个服务/USB reverse
及用户数据供手测；发布为本地 testing，没有公网 GitCode 实链或 stable 发布。

本轮相关四模块单测（含 guest 软链接回归）和 assembleDebug 通过；16 项服务器测试、11 项配置测试通过。
Debug 最终更新/16.8 秒基础 smoke 通过，rootfs READY，没有清 app/rootfs/home。
未跑完整 GPU/输入/媒体/保存矩阵或 Release，测试状态保持 candidate。

后续章节记录之前 `chromium-mousepad-links-20261004` 的浏览器样本与安装管理，
其 607 MiB/151 包、旧 APK hash 与网页 Surface 证据仅对应那个发布；不能给本轮新增版本背书。

## 问题、依据与停止线

验证 Chromium 预编译包能在项目内保留，经真实应用中心从独立 HTTPS 文件服务下载，
完成安装、列举、使用、关闭、离线卸载和缓存重装。采用候选/测试供给等级，不进入默认
rootfs 或 stable。停止线为安装管理循环和基础网页实像素；GPU、媒体、输入、头显及
完整应用审核未闭合时不提升为已验证应用。

官方 [Arch Linux ARM Chromium 包](https://archlinuxarm.org/packages/aarch64/chromium)
在本轮为 153.0.8010.36-1、aarch64、BSD-3-Clause，安装体积 460284977 字节（约439MiB）。
包来自官方 ARM 仓库的 Nanjing 镜像；版本/hash/OpenPGP 签名固定在本地签名快照中。
[Chromium Ozone 上游](https://chromium.googlesource.com/chromium/src/+/main/docs/ozone_overview.md)
说明 backend 可由 `--ozone-platform` 选择；本项目复用已有 Wayland/ANGLE OpenGLES
策略和统一 GuestAppLauncher，不增加新 wrapper、Surface 或 compositor 特判。
协议依据见 [服务设计](../../AppCenterServer/docs/plan.md#9-官方依据与未证明)。

## 前一 Chromium 样本版本与供给布局

|项目|当前值|
|---|---|
|APK|Debug 1.0/code 1、targetSdk 36、arm64；SHA-256 `c432219f51a2eb8a5efa91faca89014115a952adeedc9dade3dfd9a6e55f39cb`|
|基础环境|rootfs/overlay 20260815；runtime `arch-arm-20260815-overlay-v1`|
|候选|Chromium 153.0.8010.36-1 / `chromium-wayland-v1`；Mousepad 0.7.0-1 / `mousepad-wayland-v1`|
|发布|`chromium-mousepad-links-20261004`，schema v2|
|目录|84045字节；SHA-256 `b68a923264a4032bbd3184babfafff354aac1ef4f58ec298ab7eef7b10e3caf6`|
|ZIP|636371384字节，约607MiB；SHA-256 `73adf0b1b6a254e3a2d6d3c9b4dc6fe359eaa5b6448fae8ec25a64c6ff17b91c`|
|内容|151包、151分离签名、仓库DB/签名，共304个扁平成员；包含完整升级/共享依赖|
|Chromium 本包|125597632字节；SHA-256 `9ce0132a90ab76641e79a8fc07207fde472daab51a1a2702e982f96a35dcf228`|

- `downloads/appcenter/catalog/releases/<id>/`：目录服务只读取catalog.json/catalog.sig。
- `downloads/appcenter/packages/<id>.zip`：独立本地Python HTTPS文件夹，制品保留供手测。
- `downloads/appcenter/snapshots/releases/<id>/`：已验签原包快照；目录进程不读取。
- 本机URL/端口/路径来自gitignored TOML；两个USB reverse分别连接目录与文件进程。

`build-mousepad.py --with-chromium` 从已有固定实际基线重新求完整升级，逐包验官方签名、
PKGINFO及实际repo-add DB（名称/版本/架构/文件/SHA/嵌入签名）。签名目录绑定完整ZIP
的HTTPS URL/size/hash及成员表。客户端先验目录，再直连文件宿主、验ZIP并有界展开；
guest继续验包和项目DB签名。没有关闭包签名、镜像补包或远端argv。

前一 Chromium 样本客户端最多接受两款不重复的固定身份/version/desktop/profile；未知profile、新版、
重复应用或远端执行字段拒绝。Chromium卡片显示浏览器分类、BSD许可及PRoot沙箱禁用
限制，保持candidate/UNVERIFIED。终端为APK内置离线应用，始终不可商店安装或卸载。

## 失败、排查与修复

原实现客户端只接受一个Mousepad profile，Debug Gate也只操作Mousepad；直接发布
Chromium会被拒绝。本轮扩展APK固定候选契约和Debug app_id选择，Gate仍驱动实际
StoreController，不另造安装路径。发布工具显式选择Chromium，同时保留Mousepad。

应用中心open返回 `Command:TimedOut`；这只表示长运行命令等待结束，不能据此断言失败
或出窗成功。随后实时窗口快照和PixelCopy确认首启窗口，并在已检查截图的Accept坐标
注入一次Debug点击；之后出现 `appId=chromium` 的主窗口。

本轮Chromium GPU进程出现 `Requested GL implementation (gl=none,angle=none)` 和
初始化退出错误，同时有DRM枚举权限、缺system D-Bus和inotify访问警告。
实际浏览器窗口的 `frame_presented.path` 为 **L0**。受管flags确有Wayland、ANGLE
OpenGLES和沙箱禁用设置，不能从flags推断GPU已生效。尚未定位153版本GPU失败根因，
未改Mesa/全局环境、未强制软件renderer来通过GPU Gate；此候选不能当作GPU主路径验收。

## 已验证

首次完整下载期间服务health应用层发送字节计数（不含TCP/TLS开销）：

|进程|发送字节|证据含义|
|---|---:|---|
|catalog|253287|签名目录及签名，小元数据|
|local-files|636371384|整个ZIP由独立HTTPS文件宿主发送|

实际StoreController循环：Chromium未安装→准备/确认安装Completed→真实已安装索引→
停止两个本地服务→离线准备/确认卸载Completed→离线刷新无可安装目录→恢复服务→
缓存重装Completed。第一次计划新增10包、无升级/删除；卸载只删除Chromium，保留依赖；
重装新增1包。每步Mousepad及内置终端仍已安装，终端installable=false。
重装后文件服务bytesSent=0，证明本轮复核使用本地缓存。实际pacman local DB版本及
受管file来源与新release匹配。

应用中心打开后：首启对话框640×547；主窗口913×1018，实际PixelCopy可见新标签页，
四边完整、无全黑或明显拉伸，四角透明。再通过统一结构化guest argv在同一浏览器增加
`https://example.com`标签，窗口title为 `Example Domain - Chromium`，PixelCopy可见
实际页面和中文文本。未读取用户文件内容，不把网页中文显示当成中文输入通过。
正常关闭请求后当前Linux Surface列表为空。使用后再进行一轮离线卸载/缓存重装，
用于复核使用后的安装管理与home首启标记保留；应用中心再打开直接显示新标签页，
无首启确认。完整profile内容不读取、不入日志。

本轮主机验证：app-catalog/package-manager/runtime-supervisor/app相关单测、模块边界
和assembleDebug通过；新增多候选及错误version/profile/desktop/package/状态、重复项、
未知应用和argv拒绝回归通过。16项服务/发布/HTTP/HTTPS测试、11项配置测试、测试供给
入口路由测试、Python编译、Bash语法及Git空白检查通过。

Debug基础smoke 17.6秒通过：rootfs READY、AppStream/离线资产、arm64/SDK及Debug
probe边界正确。未传`--full`，未运行G3/G5完整矩阵；浏览器L0事实不改变其它独立Gate
的历史证据。Debug原签名直接更新，未清app数据、rootfs或Linux home。

## 未证明与限制

- Chromium实际L0/GPU初始化失败尚未修复；WebGL、视频/音频、性能、中文IME、浏览器
  文件下载、多窗/resize/Surface恢复及头显体验未做完整验收，P6.3-010保持进行中。
- Chromium既有PRoot策略使用`--no-sandbox`/`--disable-gpu-sandbox`，没有隔离能力背书。
  本轮仅基础网页候选，不能提升stable/正式浏览器支持。
- Mousepad只验证索引保留，未重验中文编辑保存或共享依赖完整功能；不继承旧版审核。
- 已证明libalpm版本/index变化和正常关闭；最终空间合成/清晰度只能由用户头显目视。
- 下载取消、低空间、真实断线/写事务失联、切版/恢复、GitCode实链、stable和长稳仍开放。
  目录预取整个ZIP，本地及设备还会保存展开成员，所需磁盘多于ZIP大小。
- 当前APK未重复7002/7003故障Gate，不把正常安装管理当成完整事务故障矩阵。
- Release未构建/安装/测试，本地testing配置/开发CA不进入Release。

## 复验、保留与清理

构建输入、启动和切版规则见 [本地测试](../../AppCenterServer/docs/local-testing.md)。
本轮保留ZIP、签名快照、两个服务、USB reverse和已安装Chromium/Mousepad供用户手测。
临时结果/截图只在项目忽略的tmp，Provider结果取回后清除设备cache副本。
USB/ADB重启后重新运行device.py；卸载前关闭所有应用窗口，普通卸载保留home。

```bash
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --app chromium --mode cycle
python3 scripts/appcenter_device_gate.py --app chromium --mode open
```

默认`--app mousepad`；install只保留安装状态，cycle实际卸载/缓存重装，open只请求启动，
必须另取实时窗口/像素。停止本地服务：`python3 AppCenterServer/scripts/service.py stop`。
公开信任随仓库分发；TLS和目录/OpenPGP私钥只留项目忽略目录，不进入Git/APK。

Release由用户准备正式`SpatialStudio/keystore/keystore.properties`后执行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

Debug/Release签名冲突需卸载重装，`--allow-data-reset`允许清app数据/rootfs/Linux home，
之后重新安装离线环境。Release强制正式签名，静态smoke主要检查dumpsys无probe receiver、
非DEBUGGABLE及安装静态项；不覆盖头显画面、键鼠/IME、网页、音频/视频或长稳。
Release不继承当前本地testing来源/CA，当前本地应用中心手测应保留Debug。
