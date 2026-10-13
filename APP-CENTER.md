# 应用中心架构与开发环境搭建

本指南说明应用中心的分发架构，以及开发者从 GitCode 恢复本地应用供给的方法。所有命令从仓库根目录的 WSL2/Linux Bash 执行；本机地址、端口、证书和密钥路径只写入不提交的 `spatialstudio.local.toml`。

当前开发阶段运行两个本地服务：应用中心目录服务返回签名元数据和内网下载链接，独立 HTTPS 文件服务保存完整安装包。GitCode 仅用于开发机取得大文件；头显安装应用时使用本地 HTTPS 服务。当前任务不部署远程目录服务器，也不接入 Android Release 分发。

## 公共约定

当前APK构建、安装及供给实验统一使用Debug；本地目录和开发CA不用于Android Release。目录中的releaseId标识不可变应用供给快照，不表示APK构建类型。只有用户当轮明确要求才安排Android Release专项，不在完成Debug任务后自动交接换装命令。

- 每个应用或套件只对应一个带应用名、版本和内容修订的 `tar.gz`，其中包含主包、相对固定 APK 基线的完整依赖及升级包、GPU 运行包、共享入口规则、包数据库和签名。LibreOffice 三个入口共用一个套件包，内置终端不下载。
- 客户端安装时先取得应用 ID 与版本对应的签名链接，下载一个合集，核对整体大小和 SHA-256，再安全解包、核对成员和包签名，最后用本地包服务安装。缺少成员时拒绝安装，不到外部镜像补下载。
- 服务端提供应用身份、版本和下载信息；安装目标、启动命令、描述、顺序及管理员审核状态由 APK 内的客户端清单维护。服务端不下发安装脚本或启动命令。
- Git 跟踪构建代码、配方、客户端清单、公开信任及 GitCode 下载清单。安装包、下载缓存、生成的目录、开发证书和私钥均保留在项目内的忽略目录。

## 规划架构与当前架构

两种部署共用同一套签名目录与单应用合集协议，区别是目录和文件服务部署在哪里、客户端使用哪组来源配置。未来是否将公开文件源直接用于客户端，由正式发布任务另行决定。

| 职责 | 规划的正式分发 | 当前开发调试 |
|---|---|---|
| 应用供给 | 管理端冻结版本、依赖和 APK 基线，生成完整合集及签名目录 | 复用已上传的固定合集，或在开发机维护配方并生成新合集 |
| 目录服务 | 独立 HTTPS 服务，只提供小量签名元数据与下载链接 | 开发机运行本地目录进程；默认通过 USB 反向端口供头显访问 |
| 文件服务 | 独立文件宿主，提供公开 HTTPS 链接，不经目录服务代理大文件 | 开发机运行独立 HTTPS 文件进程，按配置提供内网链接 |
| GitCode | 可作为制品存储来源；实际客户端用途由正式发布配置确定 | 开发机下载大文件的公共来源，不写入当前目录响应 |
| 客户端信任 | 正式目录公钥和 HTTPS 信任，正式签名 APK | 本机生成的目录公钥和仅供 Debug 下载域使用的开发 TLS 证书 |
| 验收 | 公网、正式签名、头显体验分别验证 | 本地服务与 Debug 按各自任务验证；搭建成功不等于应用功能验收 |

当前开发流程：

```mermaid
flowchart LR
    GitCode[GitCode Release 完整合集] -->|开发机依次下载并校验| HTTPS[本地 HTTPS 文件服务]
    Manifest[Git 跟踪的直链与 hash 清单] --> Bootstrap[本地搭建脚本]
    Bootstrap --> HTTPS
    Bootstrap --> Catalog[本地签名目录服务]
    Headset[Debug 客户端] -->|查询应用及安装链接| Catalog
    Catalog -->|签名元数据与内网直链| Headset
    Headset -->|下载一个 tar.gz| HTTPS
    Headset --> Install[本地校验、解包与签名安装]
```

## 首次搭建

### 1. 准备环境和本机配置

需要 Python 3.11 或以上、Git、OpenSSL 和项目 Linux 工具链。除 Android 工具链与 rootfs 外，还需为合集缓存和 HTTPS 文件目录各预留一份安装包空间。工具链准备见 [README](README.md#构建与验证)，设备与网络配置见 [CONFIGURATION](CONFIGURATION.md)。

首次创建配置；已有配置时直接编辑，不执行复制覆盖：

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
./scripts/config-linux.sh validate
```

参考配置中的 `appcenter`、`appcenter_files`、`appcenter_build` 三组字段用于本地搭建。初次使用的目录公钥为 `tmp/appcenter-keys/catalog-public.der`，私钥为 `tmp/appcenter-keys/catalog-private.pem`；脚本自动生成本机密钥，不需要原开发者的目录私钥、包签名私钥或冻结构建仓库。

默认目录地址为 `http://127.0.0.1:14221`，文件地址为 `https://127.0.0.1:14222`，两者由 USB 反向端口映射到开发机。希望大包走局域网时，修改文件服务监听地址和 `appcenter_files.device_base_url` 为头显可达的开发机 HTTPS 地址，并开放相应端口；开发证书按该主机生成。目录服务仍可使用默认 USB 通道。公网目录及纯无线目录的 HTTPS 部署不在本搭建脚本范围内。

### 2. 下载并准备本地供给

[下载清单](AppCenterServer/bootstrap/gitcode-app.json)保存每个文件的 GitCode 直链、固定大小、SHA-256、匹配客户端版本、包签名公开信任和目录模板。清单来自[已上传的 Release](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/app)，不在运行时抓取“最新附件”替代锁定文件。

```bash
python3 AppCenterServer/scripts/bootstrap-local.py
```

脚本依次下载所有合集，支持重跑续传；完整文件校验通过后才进入公开文件目录。它会核验全部成员、gzip 完整性、应用及入口版本、统一包数据库和客户端附加运行包，再生成只包含本地文件地址的签名目录、各应用安装响应和开发 TLS 证书。包内原有包签名与数据库签名保持不变，客户端仍使用项目公开包签名信任验证它们。

脚本成功输出 `result=ok`、本地 `releaseId`、合集数量、入口数量和所用 `selection`。首次搭建后的主要目录为：

| 路径 | 内容 | Git 跟踪 |
|---|---|---|
| `AppCenterServer/bootstrap/gitcode-app.json` | 公开直链、hash、版本与目录模板 | 是 |
| `downloads/appcenter/bootstrap-cache/<SHA-256>/` | 完整下载缓存及 `.part` 续传文件 | 否 |
| `downloads/appcenter/packages/<releaseId>/` | 对外提供 HTTPS 链接的完整合集 | 否 |
| `downloads/appcenter/catalog/releases/<releaseId>/` | 本机签名目录及逐应用安装链接响应 | 否 |
| `tmp/appcenter-keys/` | 本机目录签名密钥与公开验证密钥 | 否 |
| `tmp/appcenter-files/` | 开发 TLS 证书、私钥及服务运行状态 | 否 |

已有项目内完整合集时，可以按大小/hash核验后复用，避免重复联网；将路径改为实际合集目录：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --reuse-dir "downloads/appcenter/packages/<已有发布ID>"
```

完全使用缓存或已有合集时，可以禁止联网：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py --offline
```

不同网络地址或制品内容必须使用新的 `release_id`，不能覆盖已签发布。既有目录过期也应使用新 ID 重新生成；缓存仍按内容 hash 复用。下载中断时重跑原命令，失败不发布未经校验的文件；缓存损坏、符号链接或不匹配的旧目录会明确报错。

### 3. 启动本地服务

首次启动两个进程：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
```

服务已经运行、但新增了发布目录或变更了地址/证书时，用以下命令重新加载，替代 `start`：

```bash
python3 AppCenterServer/scripts/service.py restart
```

目录服务会验签并加载公开目录中最多32个不可变发布；切换本机release_id只改变/v1/testing/别名，仍保留发布的固定版本路由继续可用。APK继续访问自己的固定ID，目录与对应HTTPS合集共同保留；不通过改成“最新”或绕过版本校验恢复下载。

`catalog` 和 `files` 均应显示 `ready=true`。目录进程只读取已签元数据与公钥；HTTPS 文件进程只提供合集，不需要目录私钥。搭建脚本不会自动切换正在运行的服务。

### 4. 构建并连接 Debug 客户端

默认 Gradle 客户端选择来自下载清单的 `selection`。指定其它清单时，该清单必须与本地目录和包内容匹配；不能仅取版本号最大的清单。下例明确使用已上传批次的客户端清单：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json :app:assembleDebug --console=plain)
python3 AppCenterServer/scripts/device.py
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
```

Debug 构建会拒绝未发布目录、签名/应用版本/profile 或 APK 基线不匹配的来源。安装后先按 [DEVICE-APPS](DEVICE-APPS.md)准备离线 Linux 环境，再进入应用中心。客户端查询本地目录，点击安装后请求匹配应用版本的内网链接，并从本地 HTTPS 文件服务下载一个合集。来源切换前正常停止受管 Linux 会话与包服务。

Debug 与 Release 换签卸载重装会清除应用数据、rootfs 和 Linux home，须先备份并重新安装环境；同 Debug 签名覆盖安装保留数据。本指南不执行 Release 构建或安装，基础 smoke 也不替代头显交互和应用功能验收。

## 更新下载批次与维护配方

更新公共制品时，先核对新的 GitCode 附件、固定大小和 hash，并确认全部合集采用同一包数据库及 APK 基线，再更新下载清单和匹配客户端选择。附加安装依赖由配方版本锁定，维护新版本不会改变旧批次的安装目标。下载清单中的 Remmina 与后续补齐 RDP 的新批次是独立制品，不能替换文件名或混用成员。

需要重新编译应用、补齐依赖或发布新合集时，使用 [AppCenterServer 本地操作](AppCenterServer/docs/local-testing.md)中的配方构建流程。仅从 GitCode 恢复开发服务时，不需要重新构建 Linux 应用或修改包签名。

GitCode 的 Release 附件可以通过[官方 Release API](https://docs.gitcode.com/en/docs/repos/release/)查询。维护时选取实际附件的公开 `browser_download_url`，不要使用源码归档链接、账户 token 或会过期的中转地址作为固定下载清单。

## 检查与验证范围

```bash
python3 -m unittest discover -s AppCenterServer/tests
python3 AppCenterServer/scripts/verify-bundles.py
python3 .agents/skills/spatial-todo-maintenance/scripts/check_todos.py
```

完整制品核验只证明目录签名、固定制品和内部成员一致；服务就绪只证明本地进程可访问。当前批次的审核状态、应用限制和具体真机证据见 [应用中心验证](docs/research/appcenter-direct-links-validation-20261004.md)，新开发者搭建范围见 [开发供给恢复记录](AppCenterServer/docs/bootstrap-validation.md)。


## 应用数据管理

普通“卸载”保留个人数据。已核实清理方式的已安装应用另有“卸载并清除应用数据”和“重置应用”，两项均先提示配置、缓存、个人资料会删除，确认才执行。重置保留安装包，下次启动使用初始配置；默认目录之外的文档、图片、下载和自定义数据保留。套件共享配置会同时重置各入口，未核实应用不显示按钮。配方字段、逐款路径与未启用原因见[应用数据记录](AppCenterServer/docs/application-data.md)。
