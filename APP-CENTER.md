# 应用中心开发环境搭建

本指南用于从 GitCode 恢复应用安装包，并搭建 Debug 客户端使用的本地服务。所有命令从项目根目录的 WSL2/Linux Bash 执行，本机参数写入 `spatialstudio.local.toml`。

## 分发方式

开发机从 GitCode 下载固定版本的完整安装包；头显使用编译内置的应用清单；点击安装后向本地目录服务请求签名下载信息，再从独立 HTTPS 文件服务下载。每个应用或套件提供一个包含完整依赖的 `tar.gz`，LibreOffice 三个入口共用一个套件包。

```mermaid
flowchart LR
    GitCode[GitCode 安装包] -->|开发机下载| Files[本地 HTTPS 文件服务]
    Client[Debug 客户端] -->|点击安装后请求签名链接| Catalog[本地签名目录服务]
    Client -->|下载完整安装包| Files
```

客户端清单决定安装目标、启动方式和审核状态，目录服务提供匹配版本的签名下载信息。本地开发 CA 仅用于 Debug；正式分发规划见[服务设计](AppCenterServer/docs/plan.md)。

## 首次搭建

### 1. 启动本地服务

服务本身只需要 Python 3.11 或以上、Git 和 OpenSSL；不需要 Android 工具链、应用编译域或预先下载任何安装包。从仓库根目录执行：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
```

首次启动自动从示例创建不提交的 `spatialstudio.local.toml`，生成本机目录信任与开发 TLS 证书。目录和文件服务即使没有应用元数据或安装包也会显示 `ready=true`；启动检查逐行列出缺包应用的包名及补下载命令，缺包只记警告，不阻止服务启动。

默认目录地址为 `http://127.0.0.1:14221`，文件地址为 `https://127.0.0.1:14222`。本机参数按[配置指南](CONFIGURATION.md)修改；修改监听地址、端口或证书后重启服务。头显通过 USB 反向端口连接；需要大包走局域网时，调整文件服务监听地址及 `appcenter_files.device_base_url`，使用匹配主机的证书并开放端口。

### 2. 查看和下载安装包

[公开清单](AppCenterServer/bootstrap/gitcode-app.json)固定了各包的 GitCode 直链、版本、大小、SHA-256 及匹配的客户端清单。先查看可用目标，再按包名或 appId 下载；`--package` 可重复，同套件入口只下载一个合集：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --list
python3 AppCenterServer/scripts/bootstrap-local.py --package imv
python3 AppCenterServer/scripts/bootstrap-local.py --package firefox --package mousepad
```

只有显式要求时才下载全部；不带下载目标运行脚本仅列出清单：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --all
```

指定其它公开批次时加 `--manifest AppCenterServer/bootstrap/<清单>.json`；启动缺包检查也可加同一 `--manifest`。工具支持 Range 续传，逐个校验所选合集的整体及成员，成功后原子公开文件，并生成该批次的本机签名元数据。未选择的应用可以继续缺包，每款各输出一行警告。新开发机不需要原发布者私钥，下载命令不会上传任何制品。

| 路径 | 内容 |
|---|---|
| `downloads/appcenter/bootstrap-cache/` | 所选包的下载缓存与续传文件 |
| `downloads/appcenter/packages/<releaseId>/` | 已校验的 HTTPS 安装包 |
| `downloads/appcenter/catalog/releases/<releaseId>/` | 本机签名目录及逐应用安装响应 |
| `.secrets/` | 持久凭据、签名密钥与开发证书；服务状态仍在 `tmp/` |

所选包的下载缓存和 HTTPS 文件各占一份空间，上述生成目录均不进入 Git。仅复用已有缓存或其它项目内批次时，仍明确指定下载目标：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --package imv --offline
python3 AppCenterServer/scripts/bootstrap-local.py --package imv --reuse-dir "downloads/appcenter/packages/<已有发布ID>"
```

### 3. 运行期间补包

服务保持运行时，直接重复 `--package <包名>` 命令。新增签名发布与完整安装包会被后续请求自动识别，无需重启服务或重建同一来源的客户端。客户端下次点击安装即可重新请求；只有版本、底座和签名匹配的安装包才会真正安装。切换来源 ID、地址或证书仍需更新配置并重新构建客户端。

应用未提供、所需版本不存在或下载返回 404/410 时显示“应用缺失”；无法访问目录/文件服务或服务返回错误时显示“尝试访问应用服务失败”；签名和完整性错误保持独立校验失败，不隐藏应用条目。

### 4. 构建并连接 Debug 客户端

本地供给未发布、缺包或与 APK 清单不匹配只输出构建警告，不阻止 Debug 客户端生成；实际安装时仍严格校验。默认构建读取[当前构建输入](AppCenterServer/apps/defaults.json)，锁定客户端清单及冻结guest-base；包含默认软件、APK内置入口和文件关联策略。默认公开恢复清单与当前默认客户端匹配；显式选择历史批次时，仍须核对它与所用APK的版本及入口契约；当前客户端的初始软件快照及冻结底座仍是 APK 自身的构建输入，详见[初始软件快照](AppCenterServer/docs/initial-apps-validation.md)。连接头显后执行：

```bash
./scripts/build-linux.sh --skip-bootstrap
python3 AppCenterServer/scripts/device.py
./scripts/install-linux.sh --configuration Debug
./scripts/smoke-device-linux.sh --configuration Debug
```

已签供给固定的 `overlayAssetSha256` 必须与guest-base一致，不能重建后继续混用旧合集。默认冻结目录为 `downloads/guest-base/frozen/<guestBaseSnapshotSha256>/`，必须包含原 `guest-base.tar.zst`、`guest-base-manifest.json` 与 `build-in-wsl.sh`；这些平台产物需从匹配的既有构建备份恢复，应用合集不包含完整底座。显式构建历史清单时，同时选择该清单及匹配底座：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug testDebugUnitTest checkModuleBoundaries -PappCenterSelection="AppCenterServer/apps/client-versions/<客户端版本>.json" -PguestBaseSnapshot="downloads/guest-base/frozen/<overlayAssetSha256>" --console=plain
```

完成后按[真机应用指南](DEVICE-APPS.md)打开管理页，从应用中心安装应用。若设备现有 APK 与 Debug 签名不同，卸载换装会清除应用数据、rootfs 和 Linux home，需要先备份并重新安装环境。

## 更新供给

更换安装包、下载地址或重新生成已过期目录时，使用新的 `release_id`，再运行搭建脚本并重启服务。已安装的 APK 仍访问其固定发布 ID，需要同时保留对应目录和安装包。

更新 GitCode 批次时，同步[下载清单](AppCenterServer/bootstrap/gitcode-app.json)中的固定直链、大小、hash 和客户端 `selection`，保持合集数据库与 APK 基线一致。指定其它客户端清单时，须先生成匹配的本地供给，不能仅按版本号大小选择。

应用编译、依赖补齐和合集发布见[本地供给操作](AppCenterServer/docs/local-testing.md)；只恢复开发服务时直接复用已发布安装包。

### GitCode 批次维护


令牌丢失时登录GitCode，依次进入头像→个人设置→访问令牌→新建访问令牌，为目标仓库选择Release及附件上传所需权限并设置有效期；保存后完整令牌只显示一次。遗失且无法确认保管情况的旧令牌在新令牌验证成功后撤销。官方说明见[个人访问令牌](https://docs.gitcode.com/docs/help/home/user_center/security_management/user_pat/)。

在本机项目根目录执行隐藏输入命令，粘贴新PAT并回车；正文不回显、不进入命令历史，以0600原子保存到`.secrets/gitcode/token`，不上传任何文件：

```bash
python3 AppCenterServer/scripts/upload-gitcode.py --set-token
python3 AppCenterServer/scripts/upload-gitcode.py --check-auth
```

`.secrets/`是持久凭据目录，禁止按临时文件清理，必须独立安全备份；令牌、目录签名私钥、项目OpenPGP密钥环和开发TLS均放在这里，进程PID与日志仍放tmp。公钥不能还原私钥：缺原签名私钥时只能恢复备份，或明确执行密钥轮换及客户端/仓库信任迁移；不得换钥后冒充原签名。已经验签的旧包可直接上传，不需要重签。

新增应用或升级后，需要构建并上传指定合集时按 [AppCenterServer 协作约定](AppCenterServer/AGENTS.md)执行，说明匹配的客户端清单、本批包名和日期Tag；应用功能审核按[根协作约定](AGENTS.md#72-应用接入与部署)执行。上传前可用 `python3 AppCenterServer/scripts/upload-gitcode.py --check-auth` 检查授权，具体批量上传命令见[本地供给操作](AppCenterServer/docs/local-testing.md#按需上传-gitcode-日期批次)。

| 维护文件 | 修改内容 |
|---|---|
| `spatialstudio.local.toml` 的 `[gitcode]` 与 `.secrets/gitcode/token` | 仓库owner/repo、令牌文件路径与真实PAT；仅保留本机，PAT文件权限为0600 |
| [公开配置示例](spatialstudio.local.example.toml)与[令牌模板](AppCenterServer/bootstrap/gitcode-token.example) | 分享配置格式和占位值；不填写真实PAT |
| `AppCenterServer/apps/<应用>/app.json`、`versions/*.json`、`apps/client-versions/*.json` | 新应用、固定包版本、依赖及匹配客户端输入 |
| `AppCenterServer/bootstrap/gitcode-<tag>-assets.json`、`gitcode-<tag>.json` | 上传工具生成的公开附件记录；同一签名发布的直链齐备后生成完整恢复清单 |

新清单用 `bootstrap-local.py --manifest <完整清单> --package <包名>` 按需恢复；下载全部显式加 `--all`。保留已有批次，合集的数据库和资产基线须一致；部分附件记录不能直接用于完整搭建。

## 检查与维护

Debug 客户端显示“尝试访问应用服务失败”时，检查开发机服务和设备映射；WSL 或开发机重启后重新启动服务，USB/ADB 断开后重新建立映射：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
python3 AppCenterServer/scripts/service.py status
```

显示“应用缺失”时，按启动警告及 `--list` 补下载对应包，并核对公开批次与 APK 要求的版本。补包不需要重启服务。TLS 或签名密钥不完整、配置无效和端口冲突仍需修正，不能用缺包警告代替有效的传输与信任配置。

修改服务代码或制品后，按需执行：

```bash
python3 -m unittest discover -s AppCenterServer/tests
python3 AppCenterServer/scripts/verify-bundles.py
```

应用中心仅提供普通卸载；合集内容与更新规则见[合集契约](AppCenterServer/docs/bundle-contract.md)，搭建验证记录见[开发供给恢复记录](AppCenterServer/docs/bootstrap-validation.md)。

## 后续规划

应用条目与展示内容继续随 APK 固定。未来通过 OTA 更新客户端/商店版本以增加或调整条目；当前仅保留规划，不实现 OTA 通道或远端动态下发条目。
