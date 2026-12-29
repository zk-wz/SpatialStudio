# 应用中心开发环境搭建

制品策略遵循[制品检查规则](ARTIFACT-VALIDATION.md)：应用完整下载归档及分卷按服务随直链提供的SHA-256比较，缓存复用也在解包前比较；补丁下载后比较APK固定摘要。应用不签名、不验签，内部包及已安装文件不作摘要比较，旧GitCode应用包无需重传。

本指南说明公开 GitCode 供给及指定应用的 Debug 本地服务。GitCode 发布与维护按[制品管理指南](GITCODE.md)执行。所有命令从项目根目录的 WSL2/Linux Bash 执行，本机参数写入不提交的 `spatialstudio.local.toml`。

## 本地应用

“全部”和搜索包含第三方应用，“其他应用”可单独筛选未收录的本地入口。Shared Space 和 Full Space 共用同一份列表。新增、修改或删除 `~/.local/share/applications`、`/usr/local/share/applications`、`/usr/share/applications` 下的 `.desktop` 入口后会自动刷新，无需重启或检查在线更新。仅将可执行文件放进 `~/Applications` 不会生成入口。

### AppImage

在应用中心列表顶栏点击刷新按钮左侧的圆圈加号，打开「自行安装」，在弹窗中选择「安装 AppImage 应用」，再从 Android 文件管理器或 Linux 文件管理器选择 `.AppImage`。支持原生 ARM64、Type 2（SquashFS）、带可执行 `AppRun` 和根目录 `.desktop` 的文件。只安装可信来源的软件，安装不会运行包内代码；首次打开时程序拥有当前 Linux 用户的文件访问权限。无需打开跨系统文件互传。

安装只复制所选文件，原件保留。私有副本位于 `~/Applications/<桌面 ID>.AppImage`，安装入口位于 `~/.local/share/applications`。在「应用中心 → 全部」打开；选择相同桌面 ID 的新版文件可更新，详情页可卸载。不会覆盖同名的非托管入口或文件，也不删除应用自己的文档和设置。

第三方启动器安装的 AppImage 仍由原启动器更新、卸载；它写入的桌面入口自动出现在列表里。普通启动从原文件按需解包，复用 `~/.cache/spatialstudio/appimage` 下的当前版本。原文件被移除或替换后，在下次解包、安装或卸载时回收未使用的旧版本。此流程不依赖 GitCode、在线目录或 pacman。

## 启动等待提示

首页、应用中心、详情及 SpatialStudio 文件打开使用同一应用入口的启动反馈。`display[].attributes.launchNotice` 开启时显示五秒等待文案，然后按实际启动结果反馈。高开销应用首次启动时后台检查子进程限制。配置见[应用属性协作说明](../../AppCenterServer/apps/APP-ATTRIBUTES.md)。

## 分发方式

工作台 1.3.0 起从已应用的 OTA 目录取得 GitCode 下载信息、图标和启动命令；只在标记的 Debug 合集安装时向本地目录服务请求下载信息，再从电脑文件服务下载。每个应用或套件提供一个包含完整依赖的 `tar.gz`，LibreOffice 三个入口共用一个套件包。

```mermaid
flowchart LR
    Client[应用中心] -->|默认直接下载| GitCode[GitCode 安装包]
    Client -->|按日或手动检查目录，确认后生效| OTA[OTA 目录服务]
    Client -->|仅标记合集请求链接| Catalog[本地目录服务]
    Client -->|仅标记合集 USB 下载| Files[本地 HTTPS 文件服务]
```

客户端及生效 OTA 目录决定供给目标，APK 保留版本审核状态和通用执行能力。本地开发 CA 仅用于标记合集的 Debug 供给；正式分发见[服务设计](../../AppCenterServer/docs/plan.md)。

## Windows游戏与前置能力

植物大战僵尸融合版4.1位于“全部”和“游戏”。应用配方的client条目可声明minimumSystemVersion最低通用环境版本，并通过prerequisites声明组件及minVersion；两者都编入APK，缺省不限制该项。当前普通应用均未声明最低系统版本，融合版要求Wine至少261112-3，不随APK最新补丁目标自动提高。

点击安装时，无要求或当前已达到最低版本就直接下载安装。系统版本不足时弹窗引导“升级并安装”，组件不足时引导“安装扩展并继续”；确认后展示真实进度，完成后重新检测全部要求并自动继续原应用安装，无需再次点击卡片。取消或升级失败时不会开始应用包安装。系统首次初始化仍只安装通用补丁，不安装Wine。

当前APK没有能满足要求的实际补丁路径时，弹窗提示前往PICO商城安装最新SpatialStudio；按钮打开设备商城，按提示搜索SpatialStudio。无法打开时显示手动前往说明。应用服务不下发最低要求，更新APK不要求重制目录或原应用合集。[完整设计](../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md)已实现并完成静态检查、Debug编译与保留数据仅安装，真实升级、商城跳转及自动续装仍待用户手测。

Wine独立补丁由versions/wine-patches.json选择，制品命名wine-environment-patch-日期版本.tar；普通APK只编入固定下载和进度清单，不打包Wine或游戏负载。Wine与通用版本保存在同一版本文件的不同位置，各自读取、检查和更新自己的行，使用独立Host连续性记录；升级不覆盖另一条能力的版本。

在依赖 Wine 的已安装应用详情中选择「检查 Wine 更新」。已满足当前 APK 目标时不重复下载。升级前先退出 Windows 应用，确认后才安装；取消不会修改环境，完成后不会自动打开应用。下一次启动在原前缀更新系统组件，保留存档和自定义 DLL。若提示 4013，可确认让 Wine 原位重新初始化，无需清空前缀或重装游戏。

游戏包不携带Wine、prefix或存档；普通卸载不清除用户数据。已有用户测试prefix保留，通用spatial-wine入口在普通用户范围使用或首次创建prefix。无性能采样入口及当前加载卡顿状态互不等同，不因为包制作完成标记性能已解决。维护与构造见[能力交付](../research/runtime/wine/README.md)和[补丁制作](PATCH-AND-APK-BUILD.md)。

需要跨安装保留融合版进度时，在实际 Wine 前缀的 `drive_c/users/` 下找到游戏使用的用户目录，保存其中 `AppData/LocalLow/LanPiaoPiao/PlantsVsZombiesRH/` 下的 `playerData.json` 和 `GardenUnifiedData.json`。项目本机持久备份放user-backups/pvz-fusion/，已由Git忽略，不参与临时文件、下载或构建缓存清理；每份记录来源应用包及prefix，普通版与独立验证版进度分别保留。恢复前确认目标实际使用的prefix并退出游戏，仅恢复选定存档文件，不清空Linux或Wine环境；本机路径细节以备份目录的backup.json和RESTORE.txt为准。


## 安装被占用与修复

包数据库锁阻止安装并返回7002时，应用中心询问是否修复。取消不改环境；点击“修复”后按pacman默认方法尝试释放未被使用的db.lck，保留正在使用的锁，不终止安装进程、不清空数据库。成功提示“安装锁已释放，请重新执行原操作”，之后重新点击安装；失败弹窗会区分实际占用、占用信息读取失败、删除权限不足、锁被替换、包服务连接及事务恢复；按对应提示处理，不因无关socket/匿名FD的权限误报占用。已有未知提交和7006恢复流程独立处理，不因释放锁而报告应用安装成功。实际解锁交互待用户手测，见[故障与交付记录](../evidence/distribution/transactions.md#应用中心7002遗留锁与确认修复)。

## 其他安装失败的处理

网络/下载读取失败提供重试，包服务提交前连接失败提供重新连接，计划过期提供重新生成计划；这些动作不弹统一修复框。已确认下载/归档失败可点击重新下载，确认只清本次失败安装包与私有分卷后重新准备，其他下载、安装数据与用户文件保留。空间不足提示释放空间，不自动清理；来源404、格式或依赖冲突按实际错误处理，冲突用7009而非空间7005，不能靠清缓存绕过包约束。

应用已安装但升级排除等收尾未完成时，通知明确标已安装，使用“重试收尾”只补原事务规则写入；记录丢失或服务重启时不猜测原目标，也不重新安装。安装成功但列表未更新时使用“刷新列表”。失败和待收尾/待刷新信息保留到处理或关闭，正常成功及取消保持计时收起；用户可关闭已知收尾失败提示，但这不代表收尾已经完成。

提交结果未知时先检查原事务状态，不重新提交；7006展示实际恢复原因，不提供清数据库、回滚或重装环境的通用按钮。扩展失败显示网络/空间/环境记录/步骤原因及失败进度，版本记录异常不自动覆盖。当前上述处理已实施，实际运行须用户手测，不把静态编译当作每种故障都已验证。

## 应用更新归属

应用中心每次成功安装或更新后，按真实目标包名检查标准IgnorePkg名单；未被已有规则覆盖的包追加到Guest的/etc/pacman.d/spatialstudio-ignore.conf。默认及项目pacman配置通过options中的Include读取该文件，用户已有的IgnorePkg、IgnoreGroup、通配符和注释保留；普通卸载不移除名单。

常规pacman -Syu及应用中心事务的自动系统升级跳过这些应用；应用中心只允许本次明确选择的应用及显式适配包更新，安装另一应用不得顺带修改被排除的应用。依赖不兼容时报告错误，不跳过检查。用户在终端显式指定包、修改排除规则或强制安装的行为由用户管理。此机制防止应用包被常规升级替换，不保证系统库变化后的ABI兼容性。

可在Guest终端用以下只读命令查看实际生效的包排除规则：

```bash
pacman-conf IgnorePkg
```

## 下载来源与定向 USB 调试

普通 Debug 与正式 APK 均使用编入的公开 GitCode 归档信息或已经确认的 OTA 目录，安装直接读取直链，不请求本地目录。仅测试指定应用时，在不提交的 `spatialstudio.local.toml` 的 `[appcenter]` 中填写真实包名，例如 `debug_packages = ["firefox"]`，重新编译 Debug APK 后只有该合集依赖下述本地服务。共包应用使用同一标记；其他应用继续使用 GitCode。每日自动检查保留，手动检查请点击应用中心搜索框右侧的刷新图标。确认更新或离线恢复时保留标记包的测试入口和版本。调试结束清空列表重新编译，即恢复纯公开供给。使用未发布的新应用配方时，本机 SBK Debug 可在同节设置 `debug_selection` 为仓库相对清单路径，仅在测试包列表非空时生效。显式 `-PappCenterSelection` 优先。

## 首次搭建本地调试服务

### 1. 启动本地服务

主机服务需要 Python 3.11 或以上、Git 和 OpenSSL。为头显启动或恢复应用中心时，从仓库根目录执行这一条命令。

```bash
python3 AppCenterServer/scripts/service.py start
```

首次启动自动从示例创建不提交的 `spatialstudio.local.toml` 并生成开发 TLS 证书。启动和状态命令按目录的实际下载地址核对本地合集或分卷的文件和大小，报告缺包及默认客户端清单的版本差异。目录和文件服务可以空仓启动。回环地址用于 USB 调试时，启动一并恢复 Windows 回环转发和头显反向端口，从头显请求 HTTP/HTTPS 健康接口、实际目录和版本直链，并对可用合集执行一次单字节 Range。USB 部署以 `device_ready=true` 为准。设备离线或访问失败时启动命令返回非零，主机服务和 USB 守护继续运行。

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

服务保持运行时，直接重复 `--package <包名>` 命令。新增目录发布与完整安装包会被后续请求自动识别，无需重启服务或重建同一来源的客户端。客户端下次点击安装即可重新请求；真实依赖和安装结果由包管理器处理，不作APK与目录/合集的版本绑定。切换来源 ID、地址或证书仍需更新配置并重新构建客户端。

应用未提供、所需版本不存在或下载返回 404/410 时显示“应用缺失”；无法访问目录/文件服务或服务返回错误时显示“尝试访问应用服务失败”；传输或归档格式错误单独报告，不隐藏应用条目。

### 4. 构建并连接 Debug 客户端

APK编译不读取本机发布目录及其签名或应用包，不要求启动应用服务、下载应用合集或同步发布目录的环境版本。Debug仅生成来源配置和指定下载域CA；应用下载完成和缓存复用后、解包前比较服务返回的归档SHA-256，不比较目录或内部包摘要、不验签，继续处理真实依赖版本与兼容性。默认构建读取[当前构建输入](../../AppCenterServer/apps/defaults.json)选择客户端清单，按[补丁配置](../../versions/environment-patches.json)编入已发布的环境补丁下载清单，不制作或下载补丁成品。构建规则见[补丁制作与APK构建](PATCH-AND-APK-BUILD.md)。连接头显后执行：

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

安装命令保留 `--no-launch` 时不会启动应用。需要执行主机测试时，再选择 `build-linux.sh`。

安装后按[真机应用指南](desktop/DEVICE-APPS.md)打开管理页，从应用中心安装软件。遇到签名冲突先保留并备份数据；卸载换装会清除应用数据、rootfs 和 Linux 主目录。

## 更新供给

更换安装包、下载地址或重新生成已过期目录时，使用新的 `release_id`，再运行搭建脚本并重启服务。已安装的 APK 仍访问其固定发布 ID，需要同时保留对应目录和安装包。

GitCode 制品分类、发布命名、凭据、上传和清理统一按[GitCode 制品管理](GITCODE.md)执行。恢复入口使用[公开清单](../../AppCenterServer/bootstrap/gitcode-app.json)，按清单中的直链恢复合集，不要求当前APK基线或固定客户端版本一致。

应用编译、依赖补齐和合集发布见[本地供给操作](../../AppCenterServer/docs/local-testing.md)；只恢复开发服务时直接复用已发布安装包。

## 检查与维护

Debug 客户端显示“尝试访问应用服务失败”时，先检查完整链路；WSL或开发机重启后执行启动命令，自动恢复服务、转发和设备映射，并从头显验证实际访问：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
```

启动失败时区分 `host catalog/files` 与 `device_ready=false`：前者表示主机服务情况，后者表示头显访问未通过。设备离线或未授权时恢复USB调试连接，守护会自动重试；不需要卸载APK或重新初始化Linux。只需手动修复链路时可运行 `python3 AppCenterServer/scripts/device.py`，仅检查时加 `--check-only`。

显示“应用缺失”时，按启动警告及 `--list` 补下载对应包，并核对公开批次与 APK 要求的版本。补包不需要重启服务。TLS 配置不完整、配置无效和端口冲突仍需修正，不能用缺包警告代替有效的传输配置。

客户端按应用身份和供给版本取得下载响应，检查实际 JSON、下载布局、长度与归档摘要。下载问题按响应、文件或归档错误排查。安装依赖和事务结果由包管理器报告。系统与组件最低版本在应用配方配置。[应用中心校验边界](ARTIFACT-VALIDATION.md#应用完整下载文件)

修改服务代码或制品后，按需执行：

```bash
python3 -m unittest discover -s AppCenterServer/tests
python3 AppCenterServer/scripts/verify-bundles.py
```

应用中心仅提供普通卸载；合集内容与更新规则见[合集契约](../../AppCenterServer/docs/bundle-contract.md)，搭建验证记录见[开发供给恢复记录](../../AppCenterServer/docs/releases/bootstrap-validation.md)。

## 目录更新和应用更新

工作台按客户端版本获取[应用中心目录](../design/platform/APP-CENTER-OTA.md)，确认后替换列表，不会自动升级已安装的软件。打开应用中心，点击右上角的刷新按钮可手动检查。已安装应用出现「可更新」时，详情页会展示当前和可用版本，按提示操作。自行导入的 AppImage 和第三方启动器管理的应用不走目录更新。
