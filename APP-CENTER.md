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

### 1. 准备环境和本机配置

需要 Python 3.11 或以上、Git、OpenSSL 和[项目工具链](README.md#构建与验证)。除工具链与 rootfs 外，还需为下载缓存和 HTTPS 文件目录各预留一份安装包空间。

先按[本机配置指南](CONFIGURATION.md)创建配置，再检查 `appcenter`、`appcenter_files`、`appcenter_build` 三组字段。搭建脚本会生成本机目录签名密钥和开发 TLS 证书。

默认目录地址为 `http://127.0.0.1:14221`，文件地址为 `https://127.0.0.1:14222`，均通过 USB 反向端口连接开发机。需要大包走局域网时，将文件服务监听地址和 `appcenter_files.device_base_url` 改为头显可达的开发机 HTTPS 地址，并开放对应端口；目录服务可继续使用 USB。

### 2. 下载并准备本地供给

[下载清单](AppCenterServer/bootstrap/gitcode-app.json)固定了 GitCode 直链、大小、SHA-256 和匹配的客户端版本。

```bash
python3 AppCenterServer/scripts/bootstrap-local.py
```

脚本下载并校验安装包，生成本地签名目录和开发证书，成功时输出 `result=ok`。下载中断后可重跑续传。

| 路径 | 内容 |
|---|---|
| `downloads/appcenter/bootstrap-cache/` | 下载缓存与续传文件 |
| `downloads/appcenter/packages/<releaseId>/` | HTTPS 服务提供的安装包 |
| `downloads/appcenter/catalog/releases/<releaseId>/` | 本机签名目录 |
| `tmp/appcenter-keys/`、`tmp/appcenter-files/` | 本机密钥、开发证书与服务状态 |

这些生成目录均不进入 Git。已有完整合集时，可用下面的命令代替普通下载，路径替换为实际目录：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --reuse-dir "downloads/appcenter/packages/<已有发布ID>"
```

仅使用已有缓存时，改用：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --offline
```

### 3. 启动本地服务

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
```

`catalog` 和 `files` 均应显示 `ready=true`。服务运行后新增发布或修改地址、证书时，用 `restart` 重新加载：

```bash
python3 AppCenterServer/scripts/service.py restart
```

### 4. 构建并连接 Debug 客户端

默认构建读取[当前构建输入](AppCenterServer/apps/defaults.json)，锁定客户端清单及冻结guest-base；包含默认软件、APK内置入口和文件关联策略。公开下载清单仍恢复其自身声明的历史批次，不能据恢复成功推断其与当前源码默认清单匹配；构建当前版本须先准备匹配的[本地供给](AppCenterServer/docs/local-testing.md)和[初始软件快照](AppCenterServer/docs/initial-apps-validation.md)。连接头显后执行：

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

新增应用或升级后，需要构建并上传指定合集时按 [AppCenterServer 协作约定](AppCenterServer/AGENTS.md)执行，说明匹配的客户端清单、本批包名和日期Tag；应用功能审核按[根协作约定](AGENTS.md#72-应用接入与部署)执行。上传前可用 `python3 AppCenterServer/scripts/upload-gitcode.py --check-auth` 检查授权，具体批量上传命令见[本地供给操作](AppCenterServer/docs/local-testing.md#按需上传-gitcode-日期批次)。

| 维护文件 | 修改内容 |
|---|---|
| `spatialstudio.local.toml` 的 `[gitcode]` 与 `tmp/gitcode/token` | 仓库owner/repo、令牌文件路径与真实PAT；仅保留本机，PAT文件权限为0600 |
| [公开配置示例](spatialstudio.local.example.toml)与[令牌模板](AppCenterServer/bootstrap/gitcode-token.example) | 分享配置格式和占位值；不填写真实PAT |
| `AppCenterServer/apps/<应用>/app.json`、`versions/*.json`、`apps/client-versions/*.json` | 新应用、固定包版本、依赖及匹配客户端输入 |
| `AppCenterServer/bootstrap/gitcode-<tag>-assets.json`、`gitcode-<tag>.json` | 上传工具生成的公开附件记录；同一签名发布的直链齐备后生成完整恢复清单 |

新清单用 `bootstrap-local.py --manifest <完整清单>` 恢复本地服务。保留已有批次，合集的数据库和资产基线须一致；部分附件记录不能直接用于完整搭建。

## 检查与维护

Debug客户端能浏览应用列表但安装提示未连接服务器时，先恢复开发机服务，再恢复设备连接；WSL或开发机重启后服务需重新启动，USB/ADB断开后反向端口需重新建立：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
python3 AppCenterServer/scripts/service.py status
```

确认目录和文件服务均为`ready=true`后重试安装。文件服务启动会校验所有保留合集，大量安装包可能超过启动脚本的等待时间；若进程仍在校验，等待完成后检查状态，不反复重启或跳过校验。

修改服务代码或制品后，按需执行：

```bash
python3 -m unittest discover -s AppCenterServer/tests
python3 AppCenterServer/scripts/verify-bundles.py
```

应用卸载与重置的数据范围见[应用数据记录](AppCenterServer/docs/application-data.md)，搭建验证记录见[开发供给恢复记录](AppCenterServer/docs/bootstrap-validation.md)。
