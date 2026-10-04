# 应用中心签名直链与本地 HTTPS 真机验证

> 日期：2026-10-04；环境：PICO Swan、PICO OS 6.2.0、Android 16/API 36、arm64-only。
> 范围：显式 Debug testing 的 Chromium/Mousepad 安装管理与 Chromium 基础网页；未安装 Release。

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

## 当前版本与供给布局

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

客户端最多接受两款不重复的固定身份/version/desktop/profile；未知profile、新版、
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
