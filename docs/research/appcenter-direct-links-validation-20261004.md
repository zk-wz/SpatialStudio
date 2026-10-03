# 应用中心签名直链与本地 HTTPS 真机验证

> 日期：2026-10-04；环境：PICO Swan、PICO OS 6.2.0、Android 16/API 36、arm64-only。
> 范围：显式Debug testing的下载/安装管理功能切片；没有操作模拟器或安装Release。

## 验证范围与依据

验证目录进程只发签名元数据，实际 Android 客户端直连独立本地 Python HTTPS 文件服务，
下载完整依赖、验签/有界展开并通过 libalpm 安装、列举和卸载。终端始终内置离线。
技术依据见 [服务设计](../../AppCenterServer/docs/plan.md#9-官方依据与未证明)。
应用包来自官方 Arch Linux ARM 预编译包，Mousepad 为 GPL-2.0-or-later 候选。
当前 APK 和供给版本的完整应用功能/许可证审核未完成。

## 版本与供给布局

|项目|当前值|
|---|---|
|APK|Debug 1.0/code 1、targetSdk 36、arm64；SHA-256 `37ea86e24834db4d95211371ed1fe75793744e90b2f2d97de7b460a4d9b9489b`|
|基础环境|rootfs/overlay 20260815；runtime `arch-arm-20260815-overlay-v1`|
|候选应用|Mousepad 0.7.0-1；本地 `mousepad-wayland-v1` profile；仍为candidate|
|发布|`mousepad-links-20261004`，schema v2；输入快照 `mousepad-20261004`|
|目录|78660字节；SHA-256 `70e822f91e9c51f2f5b5cc98ac18c7ce4e845e5845f087e626d9325cd41aba8d`|
|ZIP|506616167字节，约483MiB；SHA-256 `42ecd406d586e72d5660320244e6c573be12120261e785f3a1f4f96704e790f8`|
|ZIP内容|141包、141分离签名、仓库DB/签名，284个扁平成员；不是Mousepad本体大小|

- `downloads/appcenter/catalog/releases/<id>/`：只含catalog.json/catalog.sig，目录服务数据。
- `downloads/appcenter/packages/<id>.zip`：独立本地HTTPS文件夹。
- `downloads/appcenter/snapshots/`：离线原始快照，目录进程不读取。
- 本机端口/URL/路径均来自gitignored TOML；参考值目录HTTP 14221、文件HTTPS 14222。
  真机由统一ADB配置创建两个USB reverse；本轮链接为
  `https://127.0.0.1:14222/files/mousepad-links-20261004.zip`，不是开发机file://路径。

目录签名固定URL/format/size/SHA及成员表。APK仅在Debug回环域信任生成的本地开发CA，
保留TLS链/hostname校验，未加入TrustAll或Release测试信任。Host直连后先验完整ZIP、
再按签名表有界展开；guest仅使用已校验file仓库，继续验官方包和项目DB OpenPGP签名。
不通过文件宿主增加新的目录信任根，不接受远端argv/shell。

## 当前运行约束

运行中的 native PackageService 持有固定 release 配置，换源必须先重启应用/会话，
不能修改其配置后继续提交。保护拒绝有真机验证，重启后安装管理循环通过；无需卸载
APK 或清 rootfs/home。运行中切版、写事务失联及一般恢复矩阵仍待完成。

PackageService 以受控 `gpg-agent --daemon` 启动，固定 argv 核对活跃实例，避免后台
GPG 继承输出管道阻塞 EOF。受管 ELF 通过临时文件/fsync/原子 rename 更新，禁止截断
运行 inode；兼容 shim 只作用于受管路径。ARM 正常 GPG/GPU 准备及 rev-8 marker 已通过，
原始 keyring 再升级、异常子树与失联矩阵尚未闭合。

## 已验证

完整 ZIP 下载采样的进程应用层发送字节计数（不含TCP/TLS开销）：

|进程|发送字节|含义|
|---|---:|---|
|catalog|158088|两个目录及签名请求，小元数据|
|local-files|506616167|完整ZIP全部由独立HTTPS文件宿主发送|

该统计只证明 ZIP 下载路径，安装提交由实际事务结果单独验证；目录进程不承载 ZIP。

签名 schema v2/PackageService v5 安装管理基线：Mousepad未安装→准备/确认安装成功→实际已安装索引→
停止两个本地进程→离线准备/确认卸载成功→恢复服务→缓存复核/重装成功。最终Mousepad
已安装、包DB版本0.7.0-1，实际来源绑定新release；终端一直installed=true且installable=false。
应用窗口、输入与保存由用户手动验收。

PackageService v5 真机事务基线：过期generation/planHash返回7003、AwaitingConfirmation安全
取消、原tx终态可查询、外部pacman锁返回7002全部通过。当前 APK 的基础 Debug smoke 16.2 秒通过，
rootfs READY、离线资产/arm64/targetSdk/Debug probe正确；未传`--full`，未跑G3/G5矩阵。
没有以基础smoke继承GPU、多窗口或应用功能审核。

主机验证：16 项真实发布/HTTP/HTTPS 测试、11 项配置测试和 TODO 检查器 10 项测试通过。
客户端夹具覆盖两个
独立服务、TLS错误CA拒绝、Range续传、缓存成员修复、HTTPS重定向及HTTP降级拒绝、
危险/缺失ZIP成员、目录签名/runtime/profile/重放拒绝；py_compile及Git空白检查通过。

当前 APK 回归：app-catalog/package-manager/runtime-supervisor/app 单测、模块边界及
assembleDebug 通过；目录缺失不外部回退、候选状态、真实 desktop 列举有回归覆盖。
设备 install 模式核对已安装 Mousepad、固定 file 来源、版本与内置终端，保留供手测。
本次设备只运行上述 install 模式和基础 smoke，未重复完整安装循环/事务故障或 full GPU/window 矩阵，未清数据。原始日志留项目忽略目录。

## 未证明与后续条目

- 真实GitCode公开附件URL尚缺：匿名权限、CDN/TLS/续传、链接失效和实际安装列入SRV-A3-003。
- 新release中文编辑/保存重开、窗口像素/输入/生命周期和头显没有重验，P6.3-002保持开放。
- 完整ZIP在确认计划前预取；精确进度/取消、设备断线/低空间/写入恢复仍属P6.1-006/007。
  本地/客户端同时保留ZIP和成员会占额外磁盘，尚无实际低空间准入Gate。
- 多应用共享依赖、stable准入、生产信任/轮换/撤回、运行中切版、LAN和长稳未闭合。
- Release未构建/安装/测试；没有将本轮Debug本地CA/目录继承到Release。

## 复验与 Release

完整配置/发布/双进程说明见[本地测试](../../AppCenterServer/docs/local-testing.md)。本轮保留
当前两个本地进程和USB reverse，Mousepad已安装供用户手测；USB/ADB重启后重跑device.py。
公开Debug复现入口（完整build-linux.sh含更多通用Gate，本轮执行的是上述相关Gradle检查）：

```bash
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
scripts/test-package-transactions-linux.sh
python3 scripts/appcenter_device_gate.py
```

默认 cycle 会实际卸载/缓存重装候选，需先关闭应用窗口；只安装与核对可用 `--mode install`。

Release仍由用户执行，先准备正式`SpatialStudio/keystore/keystore.properties`：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

Debug/Release签名不同需卸载重装；`--allow-data-reset`允许清应用数据/rootfs/home，之后
重新安装离线环境。Release静态smoke主要检查dumpsys无probe receiver、非DEBUGGABLE及
安装静态项，不覆盖头显画面、键鼠/IME、编辑保存、音频或长稳；本地testing配置/开发CA
不进入Release，当前手测应保留Debug。不能用这些静态项宣称新来源正式发布已完成。

本地停止两个进程：`python3 AppCenterServer/scripts/service.py stop`；只管理元数据可加
`--role catalog`。当前ZIP/快照是保留的测试输入，不提交Git；不删除以免影响用户手测。
本地 TLS 私钥和目录签名私钥只存项目忽略目录，不提交 Git。
