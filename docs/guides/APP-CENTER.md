# 应用中心开发环境搭建

制品策略遵循[制品检查规则](ARTIFACT-VALIDATION.md)：只有补丁下载后比较APK固定摘要；普通应用制作、上传和安装不签名、不验签、不做哈希比较。旧GitCode应用包无需重传。

本指南用于从 GitCode 恢复应用安装包，并搭建 Debug 客户端使用的本地服务。GitCode 发布与维护按[制品管理指南](GITCODE.md)执行。所有命令从项目根目录的 WSL2/Linux Bash 执行，本机参数写入不提交的 `spatialstudio.local.toml`。

## 分发方式

开发机从 GitCode 下载固定版本的完整安装包；头显使用编译内置的应用清单；点击安装后向本地目录服务请求下载信息，再从独立 HTTPS 文件服务下载。每个应用或套件提供一个包含完整依赖的 `tar.gz`，LibreOffice 三个入口共用一个套件包。

```mermaid
flowchart LR
    GitCode[GitCode 安装包] -->|开发机下载| Files[本地 HTTPS 文件服务]
    Client[Debug 客户端] -->|点击安装后请求下载链接| Catalog[本地目录服务]
    Client -->|下载完整安装包| Files
```

客户端清单决定安装目标、启动方式和审核状态，目录服务提供匹配版本的下载信息。本地开发 CA 仅用于 Debug；正式分发规划见[服务设计](../../AppCenterServer/docs/plan.md)。

## Windows游戏与前置能力

植物大战僵尸融合版4.1采用正常应用下载条目，位于“全部”和“游戏”，使用游戏自带图标。应用配方的prerequisites声明Wine最低版本；客户端检查当前Wine是否满足应用要求及APK所选Wine目标。没有满足时，首次点击安装只弹出额外能力确认，确认后顺序安装Wine并提示请勿关闭，完成后关闭弹窗；再次点击安装才进行游戏包事务。系统首次初始化只安装通用补丁，不安装Wine。

Wine独立补丁由versions/wine-patches.json选择，制品命名wine-environment-patch-日期版本.tar；普通APK只编入固定下载和进度清单，不打包Wine或游戏负载。Wine与通用版本保存在同一版本文件的不同位置，各自读取、检查和更新自己的行，使用独立Host连续性记录；升级不覆盖另一条能力的版本。

游戏包不携带Wine、prefix或存档；普通卸载不清除用户数据。已有用户测试prefix保留，通用spatial-wine入口在普通用户范围使用或首次创建prefix。无性能采样入口及当前加载卡顿状态互不等同，不因为包制作完成标记性能已解决。维护与构造见[能力交付](../research/wine-capability-delivery.md)和[补丁制作](PATCH-AND-APK-BUILD.md)。

需要跨安装保留融合版进度时，保存实际Wine prefix中drive_c/users/spatialdesktop/AppData/LocalLow/LanPiaoPiao/PlantsVsZombiesRH下的playerData.json及GardenUnifiedData.json。项目本机持久备份放user-backups/pvz-fusion/，已由Git忽略，不参与临时文件、下载或构建缓存清理；每份记录来源应用包及prefix，普通版与独立验证版进度分别保留。恢复前确认目标实际使用的prefix并退出游戏，仅恢复选定存档文件，不清空Linux或Wine环境；本机路径细节以备份目录的backup.json和RESTORE.txt为准。


## 应用更新归属

应用中心每次成功安装或更新后，按真实目标包名检查标准IgnorePkg名单；未被已有规则覆盖的包追加到Guest的/etc/pacman.d/spatialstudio-ignore.conf。默认及项目pacman配置通过options中的Include读取该文件，用户已有的IgnorePkg、IgnoreGroup、通配符和注释保留；普通卸载不移除名单。

常规pacman -Syu及应用中心事务的自动系统升级跳过这些应用；应用中心只允许本次明确选择的应用及显式适配包更新，安装另一应用不得顺带修改被排除的应用。依赖不兼容时报告错误，不跳过检查。用户在终端显式指定包、修改排除规则或强制安装的行为由用户管理。此机制防止应用包被常规升级替换，不保证系统库变化后的ABI兼容性。

可在Guest终端用以下只读命令查看实际生效的包排除规则：

```bash
pacman-conf IgnorePkg
```

## 首次搭建

### 1. 启动本地服务

服务本身只需要 Python 3.11 或以上、Git 和 OpenSSL；不需要 Android 工具链、应用编译域或预先下载任何安装包。从仓库根目录执行：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
```

首次启动自动从示例创建不提交的 `spatialstudio.local.toml`，生成开发 TLS 证书。目录和文件服务即使没有应用元数据或安装包也可就绪；启动检查逐行列出缺包应用的包名及补下载命令，缺包只记警告。回环地址用于USB调试时，启动还会自动恢复Windows回环转发和头显反向端口，从头显实际请求HTTP/HTTPS健康、已有应用目录及版本直链，并对可用安装包做1字节Range检查；全部通过才报告 `device_ready=true`。设备不在线或访问失败时命令非零退出，已运行的主机服务保留，USB守护继续等待连接恢复。

默认目录地址为 `http://127.0.0.1:14221`，文件地址为 `https://127.0.0.1:14222`。本机参数按[配置指南](CONFIGURATION.md)修改；修改监听地址、端口或证书后重启服务。头显通过 USB 反向端口连接；需要大包走局域网时，调整文件服务监听地址及 `appcenter_files.device_base_url`，使用匹配主机的证书并开放端口。

USB守护与服务一起启动，约每5秒检查链路，设备离线时退避至最多30秒，重连后自动重建映射并验证实际访问；无需每次拔插后手动补端口。`status` 分别报告主机健康和头显实际可达性，不自动修复；`stop` 同时停止守护。仅部署主机服务而不连接设备时显式使用 `python3 AppCenterServer/scripts/service.py start --host-only`，该模式不证明头显可达。USB恢复状态及日志位于 `tmp/appcenter-device/`。

### 2. 查看和下载安装包

[公开清单](../../AppCenterServer/bootstrap/gitcode-app.json)固定了各包的 GitCode 直链、版本、大小、SHA-256 及匹配的客户端清单。先查看可用目标，再按包名或 appId 下载；`--package` 可重复，同套件入口只下载一个合集：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --list
python3 AppCenterServer/scripts/bootstrap-local.py --package imv
python3 AppCenterServer/scripts/bootstrap-local.py --package firefox --package mousepad
```

只有显式要求时才下载全部；不带下载目标运行脚本仅列出清单：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --all
```

指定其它公开批次时加 `--manifest AppCenterServer/bootstrap/<清单>.json`；启动缺包检查也可加同一 `--manifest`。工具支持 Range 续传，逐个下载并处理所选合集及归档成员，成功后原子公开文件，并生成该批次的本机元数据。未选择的应用可以继续缺包，每款各输出一行警告。新开发机不需要原发布者私钥，下载命令不会上传任何制品。

| 路径 | 内容 |
|---|---|
| `downloads/appcenter/bootstrap-cache/` | 所选包的下载缓存与续传文件 |
| `downloads/appcenter/packages/<releaseId>/` | 已校验的 HTTPS 安装包 |
| `downloads/appcenter/catalog/releases/<releaseId>/` | 本机目录及逐应用安装响应 |
| `.secrets/` | 持久凭据、Android签名材料与开发证书；服务状态仍在 `tmp/` |

所选包的下载缓存和 HTTPS 文件各占一份空间，上述生成目录均不进入 Git。仅复用已有缓存或其它项目内批次时，仍明确指定下载目标：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --package imv --offline
python3 AppCenterServer/scripts/bootstrap-local.py --package imv --reuse-dir "downloads/appcenter/packages/<已有发布ID>"
```

### 3. 运行期间补包

服务保持运行时，直接重复 `--package <包名>` 命令。新增目录发布与完整安装包会被后续请求自动识别，无需重启服务或重建同一来源的客户端。客户端下次点击安装即可重新请求；只有版本与底座匹配的安装包才会真正安装。切换来源 ID、地址或证书仍需更新配置并重新构建客户端。

应用未提供、所需版本不存在或下载返回 404/410 时显示“应用缺失”；无法访问目录/文件服务或服务返回错误时显示“尝试访问应用服务失败”；传输或归档格式错误单独报告，不隐藏应用条目。

### 4. 构建并连接 Debug 客户端

APK编译不读取本机发布目录及其签名或应用包，不要求启动应用服务、下载应用合集或同步发布目录的环境版本。Debug仅生成来源配置和指定下载域CA；网络下载与实际安装不验签或比较内容摘要，继续处理精确版本和兼容性。默认构建读取[当前构建输入](../../AppCenterServer/apps/defaults.json)选择客户端清单，按[补丁配置](../../versions/environment-patches.json)编入已发布的环境补丁下载清单，不制作或下载补丁成品。构建规则见[补丁制作与APK构建](PATCH-AND-APK-BUILD.md)。连接头显后执行：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain
python3 AppCenterServer/scripts/service.py start
./scripts/install-linux.sh --configuration Debug --no-launch
```

显式构建其它客户端清单时指定清单路径：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries -PappCenterSelection="AppCenterServer/apps/client-versions/<客户端版本>.json" --console=plain
```

默认保留 `--no-launch` 仅安装，应用启动、初始化和测试由用户手动完成；Agent 只有在当前会话明确获准测试时才运行测试、smoke 或启动应用。`build-linux.sh` 包含主机测试，同样受此授权边界约束。

安装完成后由用户按[真机应用指南](DEVICE-APPS.md)打开管理页，从应用中心安装应用。若设备现有 APK 与 Debug 签名不同，Agent 保留数据并报告冲突；卸载换装会清除应用数据、rootfs 和 Linux home，需有当前会话明确的数据清除授权及备份恢复安排。

## 更新供给

更换安装包、下载地址或重新生成已过期目录时，使用新的 `release_id`，再运行搭建脚本并重启服务。已安装的 APK 仍访问其固定发布 ID，需要同时保留对应目录和安装包。

GitCode 制品分类、发布命名、凭据、上传和清理统一按[GitCode 制品管理](GITCODE.md)执行。恢复入口使用[公开清单](../../AppCenterServer/bootstrap/gitcode-app.json)，合集、数据库和 APK 基线须与指定客户端清单一致。

应用编译、依赖补齐和合集发布见[本地供给操作](../../AppCenterServer/docs/local-testing.md)；只恢复开发服务时直接复用已发布安装包。

## 检查与维护

Debug 客户端显示“尝试访问应用服务失败”时，先检查完整链路；WSL或开发机重启后执行启动命令，自动恢复服务、转发和设备映射，并从头显验证实际访问：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
```

启动失败时区分 `host catalog/files` 与 `device_ready=false`：前者表示主机服务情况，后者表示头显访问未通过。设备离线或未授权时恢复USB调试连接，守护会自动重试；不需要卸载APK或重新初始化Linux。只需手动修复链路时可运行 `python3 AppCenterServer/scripts/device.py`，仅检查时加 `--check-only`。

显示“应用缺失”时，按启动警告及 `--list` 补下载对应包，并核对公开批次与 APK 要求的版本。补包不需要重启服务。TLS 配置不完整、配置无效和端口冲突仍需修正，不能用缺包警告代替有效的传输配置。

修改服务代码或制品后，按需执行：

```bash
python3 -m unittest discover -s AppCenterServer/tests
python3 AppCenterServer/scripts/verify-bundles.py
```

应用中心仅提供普通卸载；合集内容与更新规则见[合集契约](../../AppCenterServer/docs/bundle-contract.md)，搭建验证记录见[开发供给恢复记录](../../AppCenterServer/docs/bootstrap-validation.md)。

## 后续规划

应用条目与展示内容继续随 APK 固定。未来通过 OTA 更新客户端/商店版本以增加或调整条目；当前仅保留规划，不实现 OTA 通道或远端动态下发条目。
