# 应用中心签名直链与本地 HTTPS 真机验证

> 日期：2026-10-04；环境：PICO Swan、PICO OS 6.2.0、Android 16/API 36、arm64-only。
> 范围：显式Debug testing的下载/安装管理功能切片；没有操作模拟器或安装Release。

## 问题、停止线与依据

用户取消按量计费的轻量服务器存包模式。需要证明目录进程不存/传包，实际Android客户端
取得签名HTTPS直链后，从独立本地Python文件进程下载完整依赖，安全验签/展开并继续
libalpm安装/列举/卸载。终端维持APK内置离线供给，不能因分发重构变成下载应用。
达到正常闭环和针对TLS/ZIP/签名的主机拒绝夹具后停止，不扩展GitCode上传/账号、UI或
新的应用专用窗口路径。真实GitCodeURL尚未提供，本地通过不能证明公网链路。

原应用/包准入与失败修复见[首款真机记录](appcenter-first-device-validation-20261004.md)。
技术依据及官方链接见[服务设计§9](../../AppCenterServer/docs/plan.md#9-官方依据与未证明)：
核对GitCode发行版附件接口、Python TLS/ZIP、Android域级网络信任；不从接口存在推断
具体附件匿名权限、Range、CDN或永久有效。当前包仍是官方Arch Linux ARM预编译包，
没有在服务器/头显重新编译；Mousepad为GPL-2.0-or-later候选，完整发布许可证审核未完成。

## 版本与供给布局

|项目|本轮值|
|---|---|
|APK|Debug 1.0/code 1、targetSdk 36、arm64；SHA-256 `f3967b63507864a63fd8c9afae8b513b50f7baa7b22e0c3680766b974b89d726`|
|基础环境|rootfs/overlay 20260815；runtime `arch-arm-20260815-overlay-v1`|
|候选应用|Mousepad 0.7.0-1；本地 `mousepad-wayland-v1` profile；仍为candidate|
|新发布|`mousepad-links-20261004`，schema v2；来自既有 `mousepad-20261004` 已验签快照|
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

## 失败、排查与处理

首次验证先离线卸载已装旧Mousepad，启动了旧native包服务；随后新v2 ZIP直接下载、
size/hash及成员校验均通过，但准备新来源时被GuestProvisioner拒绝。排查发现旧包服务
仍持旧release配置，不能在它驻留时直接改pacman来源。该次安装没有提交，不能记为成功。

保留换源保护：存在跟踪的旧包服务时拒绝混用配置；在Debug应用/会话重启、旧服务退出后，
才能先配置新固定源再启动native服务。本轮同签名Debug重装触发应用重启，随后新来源
安装/离线卸载/缓存重装全部通过；没有卸载APK或清除设置/rootfs/home。运行中安全切版、
写事务失联和一般恢复仍未实现完整矩阵，当前升级本地来源需先重启应用/会话。

主机恶意ZIP夹具曾复用同一目录序列却改变签名内容，先被重放保护拒绝，未到展开断言。
修正夹具为各自新序列后，未知/穿越/缺成员等真实展开拒绝测试通过；未放松产品防重放。

## 已验证

首次真实ZIP下载的进程应用层发送字节计数（不含TCP/TLS开销）：

|进程|发送字节|含义|
|---|---:|---|
|catalog|158088|两个目录及签名请求，小元数据|
|local-files|506616167|完整ZIP全部由独立HTTPS文件宿主发送|

此轮下载成功但换源准备被上述保护拒绝；重启后的完整循环复用了已验ZIP。两个事实分别
记录，不能将第一次字节观测包装为安装提交成功。目录进程没有包/ZIP/代理路由，主机测试
也证明无需文件目录即可运行。没有向旧轻量服务器上传/下载应用包。

最终实际StoreController循环：Mousepad未安装→准备/确认安装成功→实际已安装索引→
停止两个本地进程→离线准备/确认卸载成功→恢复服务→缓存复核/重装成功。最终Mousepad
已安装、包DB版本0.7.0-1，实际来源绑定新release；终端一直installed=true且installable=false。
没有保留本轮新启动的Mousepad窗口，输入保存/窗口视觉由后续用户手测。

同版Debug真机事务探针：过期generation/planHash返回7003、AwaitingConfirmation安全
取消、原tx终态可查询、外部pacman锁返回7002全部通过。基础Debug smoke 16.5秒通过，
rootfs READY、离线资产/arm64/targetSdk/Debug probe正确；未传`--full`，未跑G3/G5矩阵。
没有以基础smoke继承GPU、多窗口或应用功能审核。

主机验证：16项真实发布/HTTP/HTTPS测试、11项配置测试通过；Gradle assembleDebug、
package-manager/runtime-supervisor/app单测和模块边界检查通过。客户端夹具覆盖两个
独立服务、TLS错误CA拒绝、Range续传、缓存成员修复、HTTPS重定向及HTTP降级拒绝、
危险/缺失ZIP成员、目录签名/runtime/profile/重放拒绝；py_compile及Git空白检查通过。

原始结果留在忽略的`tmp/appcenter-links/`：server-tests-final.log、config-tests-final.log、
gradle-final.log、client-tests-final.log、traffic-first-download.log、device-cycle-final.log、
device-transactions.log、smoke.log；这里只固化独立结论，不登记设备序列号/私密路径。
实现提交：`26172c9`（服务拆分），`b7004f2`（客户端直链/有界展开）。

## 未证明与后续条目

- 真实GitCode公开附件URL尚缺：匿名权限、CDN/TLS/续传、链接失效和实际安装列入SRV-A3-003。
- 新release中文编辑/保存重开、窗口像素/输入/生命周期和头显没有重验，P6.3-002保持开放。
- 完整ZIP在确认计划前预取；精确进度/取消、设备断线/低空间/写入恢复仍属P6.1-006/007。
  本地/客户端同时保留ZIP和成员会占额外磁盘，尚无实际低空间准入Gate。
- 多应用共享依赖、stable准入、生产信任/轮换/撤回、运行中切版、LAN和长稳未闭合。
- Release未构建/安装/测试；没有将本轮Debug本地CA/目录继承到Release。
- 本地旧Artifact凭据已删，远端停服/撤销未成功确认，详见[停用记录](../../ArtifactStore/docs/retirement.md)。

## 复现、Release交接与清理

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

安装管理脚本会实际卸载/重装候选，执行前正常关闭其窗口。本轮没有数据重置，前一轮签名
换装清过原rootfs/home的历史事实仍在原报告，原个人内容没有因此恢复。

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
本地开发TLS私钥/目录签名私钥只留忽略的tmp，不是已删除的旧服务器开发者密钥。
旧`tmp/artifact-service/`、旧Drive缓存及远端配置/公开CA已删、旧入口禁用；停服尚未远端
执行，控制台只停已知项目unit，不停SSH/其它业务。当前本地方案不依赖该远端恢复。
