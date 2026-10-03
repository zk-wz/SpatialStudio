# 本地 testing 应用中心

本轮交付首款 Mousepad 0.7.0-1 ARM 测试候选。它不是已审核应用，不切换 stable。
终端由 APK 内 guest-base 离线提供，不进入服务的可安装目录，foot/foot-terminfo 禁止卸载。

普通 ARM 软件沿用 Arch Linux ARM 的已编译包，构建的是固定分发集合，不重新编译未修改
的软件源码。独立 Arch 构建域用实际 pacman local 基线进行完整升级求解，补足 GPU provision
的明确目标；不使用按名称递归推算的包列表。本轮集合含141个包，包/签名/DB合计506566493
字节（约483MiB），包含共享库、GTK和基础包升级，不能作为 Mousepad 本体大小。

## 构建与信任

```bash
python3 AppCenterServer/scripts/build-mousepad.py \
  --baseline tmp/appcenter-first/device-pacman-local.tar \
  --signing-key tmp/appcenter-first/private/catalog-private.pem \
  --gnupg-home tmp/appcenter-first/private/gnupg
```

输入必须在仓库内，私钥为0600，不入Git；现有 release ID 禁止覆盖。baseline 需与实际受支持
APK对应；本轮基线捕获文件被忽略，不把设备机器枚举内容写进Git。发布工具生成不可变
`downloads/appcenter/server/releases/<releaseId>/catalog.json`、`catalog.sig` 和 `repo/`。
官方包的 OpenPGP 分离签名逐个验证，并嵌入 repo-add 数据库；实际DB与清单的名称/版本/
架构/文件名/SHA/签名逐项比对。目录签名使用 Android 标准支持的 RSA-3072/SHA-256，签
准确字节；仓库DB由独立项目OpenPGP密钥签名。两种公钥随APK固定，服务器不提供新信任。

公开信任位于 `trust/`，可以Git分发；私钥、发布包和服务日志在忽略目录。开发者制品密钥
不会进入本服务、APK或guest。首轮只证明当前固定集合，不提供密钥轮换和生产发布工具。

## 启动、停止与真机访问

从参考配置生成/维护被忽略的 `spatialstudio.local.toml` 的 `[appcenter]`，不要提交本机配置。
端口、监听地址、设备URL、发布ID与数据/公钥路径均由 validated TOML 读取。

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/device.py
# 停止仅结束本项目匹配的服务进程：
python3 AppCenterServer/scripts/service.py stop
```

服务持续运行于当前仓库的 WSL/Linux 文件系统，不依赖单测进程。状态与日志在
`tmp/appcenter-service/`。首轮通过选定真机的 ADB reverse 把回环端口转到WSL，不修改
Windows防火墙或网络模式；USB断开/ADB重启后重跑 device.py。该入口拒绝模拟器。
Debug的域级网络配置只允许回环HTTP；内容仍验签。此链路不是LAN/TLS/远端生产验证。

已实现：GET/HEAD `/healthz`、`/v1/testing/catalog`、`/v1/testing/catalog.sig`、
`/v1/releases/<id>/catalog`、`catalog.sig` 和 `repo/<file>`。不提供stable通道、上传、
目录枚举或远端命令；文件仅限已验证清单项。GET/HEAD支持Range/If-Range/ETag/304/416。
启动验签并全量核对文件hash，拒绝符号链接与逃逸；下载限8并发、连接30秒，流式读取。

## 客户端初步接线与范围

Debug构建任务只生成公开信任与本地配置，Release没有测试来源。客户端校验schema、
签名、发布ID、runtime/base/overlay hash、架构、序列/过期、固定本地profile/版本及边界。
服务器不能提供exec/argv/env/shell。单个文件最多1GiB，集合最多4GiB、2048文件；正文1MiB。

客户端先把整个签名集合下载至app私有rootfs、每个文件校验SHA并支持.part续传，再由
libalpm产生完整计划并确认。该初步实现会在确认前预取集合；精确下载调度/取消和完整恢复
仍属开放任务。guest只注册固定file仓库，包和DB签名均Required，没有外部镜像回退。
GPU受管pacman也使用同一固定仓库；终端不因缺少分发服务而要求下载安装。

安装/卸载沿用v5事务和同一StoreController；安装后按实际.desktop和pacman所有权重新
列举应用，离线仍保留已安装列表；卸载无需服务在线，不清理home个人文件。运行中应用
需要先关闭窗口；系统组件不能卸载。本轮验证结果见[真机证据](../../docs/research/appcenter-first-device-validation-20261004.md)，不能据主机测试宣称应用
输入、保存、空间窗口像素或Release审核通过。

## 校验与资料

```bash
python3 -m unittest discover -s AppCenterServer/tests -v
python3 scripts/test_project_config.py
# Debug 真机安装管理循环（先关闭 Mousepad 窗口）：
python3 scripts/appcenter_device_gate.py
```

10项真实HTTP/验签/hash/路径测试与配置负向验证通过。目录/包/DB真实集合比对通过。
资料：[pacman.conf 7.1](https://man.archlinux.org/man/pacman.conf.5.en)、
[repo-add](https://man.archlinux.org/man/repo-add.8.en)、
[Android域级网络配置](https://developer.android.com/privacy-and-security/security-config)、
[Android Signature标准算法](https://developer.android.com/reference/java/security/Signature)。
生产TLS、stable审核/切版、配额/保留、发布中断与磁盘满故障矩阵尚未闭合。
