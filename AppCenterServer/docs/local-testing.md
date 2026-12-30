# 本地应用供给与直链部署

[客户端清单](../apps/client-versions/)选择配方与版本，格式见[应用供给](../apps/README.md)。本地调试由目录服务和独立 HTTPS 文件服务共同提供。

## 启动与按需恢复开发供给

主机服务需要 Python 3.11+、Git 和 OpenSSL，首次 `service.py start` 自动创建被 Git 忽略的本机配置和开发 TLS。头显使用回环 URL 时，同一条命令恢复项目 USB 反向转发和必要的 Windows 到 WSL 回环转发，并启动断线守护。USB 部署以 `device_ready=true` 为准。设备离线时主机服务保留，守护在重连后恢复访问。

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/bootstrap-local.py --list
python3 AppCenterServer/scripts/bootstrap-local.py --package imv
```

启动和状态命令按实际下载 URL 检查本地合集及分卷的文件和大小，并按 `apps/defaults.json` 报告入口版本差异。缺包逐应用警告，双服务可以空仓启动。仅在主机上部署时显式使用 `--host-only`。

GitCode 仅供开发机恢复安装包，运行中的客户端仍访问本机 HTTPS 来源。`--package` 接受 `--list` 中的包名或该清单 appId，可重复；`--all` 显式下载全部，不带目标只列出清单。可叠加 `--manifest <公开清单>`、`--offline` 或 `--reuse-dir <项目内目录>`；未选择的包不下载、不核验、不阻塞服务。

下载支持 Range 续传，完整归档按发布清单比较 SHA-256。目录服务识别新增发布，补充文件后客户端可重新安装。端口、地址或证书变更时重启服务，并为对应来源构建客户端。

测试 [Wine 261229-1](../../environment-patches/wine-261229-1/README.md) 时，文件服务从 `appcenter_files.data_dir/wine-261229-1/` 提供 `/patches/wine-261229-1/wine-environment-patch-261229-1.tar`。通过 `-PlocalWine` 为 Debug 指定该 HTTPS 来源，不改变普通应用包、应用目录或正式 Wine 的来源。无需将 Wine 归档加入应用列表。

[`apps/defaults.json`](../apps/defaults.json) 指定默认客户端清单。只有显式标记的 Debug 合集使用本地入口和下载服务。工作台 1.3.0 的公开下载、图标和启动参数来自[已确认的 OTA 目录](catalog-ota.md#130-完整目录)。完整归档和分卷均在解包前比较服务提供的 SHA-256。[供给验证](releases/bootstrap-validation.md)

## 配置与版本

本指南负责本地合集、JSON 应用目录和 HTTPS 文件服务。[GitCode 制品管理](../../docs/guides/GITCODE.md)

本机配置读取被Git忽略的spatialstudio.local.toml：

- `appcenter`：目录监听地址、设备可达 URL、`release_id`、`data_dir` 和指定的 Debug 合集。
- appcenter_files：HTTPS文件监听、设备可达URL、目录、TLS证书与私钥。
- appcenter_build 配置构建来源和发布目录。

完整依赖合集、内部标准包和冻结输入写入项目忽略目录。目录服务读取普通 JSON。每个 `release_id` 固定发布目录，内容变化时发布新 ID。

目录服务为各发布保留独立路由。配置的 release_id 决定 /v1/testing/ 别名。部署时确保目录记录与 HTTPS 文件路径对应。未知应用、发布或版本返回明确错误。

当前安装实验统一使用Debug APK与testing来源；releaseId是应用供给版本，不是Android Release。只有用户当轮明确要求才安排Android Release专项。

用 build-release.py 的 `--release-id <新ID>` 构建并发布完整合集。Debug 编译与 APK 安装使用客户端清单，其目录和归档在测试安装应用前准备。

|身份|用途|维护方式|
|---|---|---|
|clientVersion|客户端应用清单与设置显示|文件名与字段一致，各版清单独立|
|package version|实际可安装包|源码/编译内容改变提升修订号|
|recipeVersion|选择供给锁文件|源码配方版本与包版本不同时明确填写|
|launchProfileId|APK启动契约与服务身份匹配|实质启动适配变化维护新profile并确认受影响应用|
|releaseId|固定发布目录、URL 及依赖集合|目录内容或包文件改变时发布新 ID|
|runtime/rootfsVersion/environmentVersion|来源记录|不作APK/目录/合集的版本准入；真实依赖交包管理器|

## 按修改类型维护

|修改内容|Linux制品处理|服务发布|客户端处理|审核|
|---|---|---|---|---|
|名称、图标、语言、文案、客户端行为、推荐顺序|使用对应包版本的已有合集|沿已发布链接供给|重新生成并构建 APK|按受影响范围记录|
|validation确认状态|复用|无需新release|生成、构建并部署APK|按管理员确认记录|
|启动 argv、环境或启动标识|核对是否影响包内启动器，按实际包内容选用制品|供给身份或包内容变化时发布新目录|重新生成并构建 APK|受影响入口重新确认|
|新应用、包版本、源码补丁、编译参数|按版本锁准备并核对包|冻结相应依赖，发布新 ID|重新生成并构建 APK|未确认时状态为 unverified|
|共享入口规则包|提升规则包修订|发布新 ID|同步清单及 APK|评估受影响入口|
|文件直链 URL 或来源配置|使用固定制品字节|为新的链接信息发布目录|来源配置变更时重新构建 APK|复核链接和摘要|
|开发TLS证书|包保持|文件服务加载匹配证书|更新精确下载域信任并部署Debug|应用审核保持|

新应用先添加逐款待验收任务和unverified清单。下载清单最多32入口，共包套件逐入口计数；
依赖包数量与应用数量分别维护，扩大容量需独立修改协议与消费者。

## 新应用供给与部署顺序

以下命令从集成仓库根目录执行，参数与机器信息使用本机配置。

1. 按[应用属性](../apps/APP-ATTRIBUTES.md)填写配方、版本锁及发布清单，核对来源、许可、架构、图标与 desktop 身份。
2. binary 模式及声明 newPackage 的独立源码包从锁定输入运行该款 build.sh，生成标准 pacman 包并准备官方依赖。
   repository/source新包不在冻结输入时，配置新的release_id，以实际受支持安装基线冻结依赖；
   混合清单的binary制品须已就绪：

```bash
python3 AppCenterServer/scripts/build-release.py --prepare-inputs \
  --baseline <项目内pacman基线.tar> \
  --selection AppCenterServer/apps/client-versions/<客户端版本>.json
```

3. 将生成的<release>-inputs设为appcenter_build.source_release，生成选择清单中的应用内部标准包和完整依赖tar.gz合集：

为应用添加运行组件时，在 repository 版本锁中固定依赖。使用 `--prepare-inputs --from-release <发布ID> --selection <客户端清单>` 准备输入。更新厂商主包时显式填写 `--update-binary <包名>`。

```bash
AppCenterServer/apps/<应用>/build.sh <配方版本>
```

binary 制品按源码、版本锁和发布输入生成标准包。
同一个版本标识对应确定的软件包字节。

共享入口规则发生实际内容变更时提升 entryPolicy.version。核对版本与已发布规则包的对应关系。

仅升级厂商主包、冻结依赖保持不变时，在发布命令中显式加`--update-binary <包名>`。
所选配方和制品使用新的包版本与文件名，依赖取冻结集合。
发布使用新 release ID。依赖升级按对应的包和合集更新流程处理。

显式 update-binary 使用可追溯的构建输入，按版本锁核对包身份和依赖。源码配方使用自身版本锁、上游基包及固定构建输入。发布身份为 packageVersion。

发布输入中的启动 profile 有变化时，逐入口传入 `--update-launch-profile <appId>`。保持 appId、desktopId 和 packageName 对应，按工具规则核对版本、布局及依赖。

构建回执记录结构化配方、版本、依赖身份和本地构建输入。依赖变化时按影响范围核对制品并使用新发布标识。

4. 首次配置文件服务时生成匹配下载主机SAN的TLS证书；已有证书需核对可达主机：

```bash
python3 AppCenterServer/scripts/init-local-files.py
```

5. 标准 pacman 包就绪后生成统一数据库，为各应用或套件封装完整依赖合集，并生成发布 JSON。HTTPS 文件目录提供完整归档或有序分卷。

```bash
python3 AppCenterServer/scripts/build-release.py \
  --selection AppCenterServer/apps/client-versions/<客户端版本>.json
```

6. 本机配置绑定该release和文件目录，启动两个进程；运行中新增不可变目录或补包会自动识别：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
```

完整本地部署使用catalog/files两个进程。单独部署只读目录服务使用--role catalog，
它的data_dir不含包，不需要appcenter_files或TLS/发布私钥。

7. 从同一选择列表生成并构建客户端，部署到设备。独立生成资源命令：

```bash
python3 AppCenterServer/apps/tools/generate_client.py \
  --selection AppCenterServer/apps/client-versions/<客户端版本>.json \
  --output <项目内输出目录>
```

输出package-manager/candidate-apps.json和app-catalog/curated-catalog.json。
集成Gradle使用-PappCenterSelection=<仓库相对清单路径>生成资源；APK编译不下载或编译Linux软件。
切换供给前，等待进行中的包事务完成，再按受控流程结束受管包服务。
Android构建在本机准备rootfs和guest-base，不要求恢复既有冻结底座。默认应用由已有合集或公开下载自动生成离线仓库；在线应用供给仍按实际安装协议检查兼容性。

8. 回环调试使用启动时自动恢复的USB链路，安装客户端后检查实际可达性：

```bash
python3 AppCenterServer/scripts/service.py status
```

目录与文件服务使用独立 origin。回环配置由 service.py 管理 USB reverse，核对目录和文件的 HTTPS 可达性及 Range 响应。离线设备重连后恢复映射。独立主机部署使用 --host-only。

LAN下WSL NAT转发和防火墙按配置限制来源。Windows adb的reverse连接Windows回环，不能直接指向WSL；系统localhost转发不可用时，在本机配置windows.network.loopback_relay_executable为tools/appcenter-windows-relay/loopback.exe，并设置loopback_relay_control_port为0自动分配，或指定不与服务端口重叠的控制端口。device.py按需用全局Zig构建回环透传工具，将device_base_url中的设备端口映射到配置的服务端口，二者可以不同；服务须监听0.0.0.0，实际WSL地址从路由探测，不写入仓库。工具最多16连接、空闲30秒关闭，不读取HTTP正文或改变TLS；不通过重启全局ADB或清除其它映射修复。守护状态和日志位于tmp/appcenter-device/，临时公开CA在检查后清理。
开发CA仅在Debug的精确下载域受信，TLS链、SAN和主机名校验保持；Release使用自身信任配置。

## 应用确认与检查

接入检查核对实际应用 ID、版本、下载、包事务、列表更新和代表性启动内容。
缓存重装、离线卸载或故障矩阵按相关任务选择。管理员确认指定版本可用并完成供给与客户端部署后，
清单标记verified，逐款应用任务完成。功能证据、自动矩阵、GPU/安全/性能和APK Release分别记录。
审核状态和纯展示编辑随 APK 发布。验证结束后清理本次探针文件及临时数据。
用户停止应用补测后完成已授权部署及记录。

主机供给/服务检查：

```bash
python3 -m unittest discover -s AppCenterServer/tests -v
```

验证字段分别定义：客户端validation管理审核；制品及目录validationStatus=candidate为当前协议字段；
channel=testing是当前分发配置。这些协议字段不撤销管理员确认，也不授予自动功能结果。

## 后续正式文件分发

用户明确安排远端文件宿主时，校验逐合集HTTPS URL、size/hash、Range及重定向，
发布新 release 并核对客户端来源配置。外部存储直接提供下载，目录返回链接、长度和摘要。
当前GitCode制品用于开发环境恢复；本地目录保持返回本地HTTPS链接。将公网文件源直接供客户端使用属于后续正式分发配置，不随开发恢复执行。

## 制品检查与后续公网链接导入

每款build.sh输出`workspace/<配方版本>/bundles/<应用名>-<包版本>-<内容修订>-aarch64.tar.gz`与
`bundle-artifact.json`。内部`output/`标准包和`artifact.json`仅作构建输入，不能上传作为应用中心直链。
发布目录`downloads/appcenter/packages/<release>/`只含选中应用的合集，不含分离pkg、sig或DB；
合集包括 `bundle.json`、统一仓库数据库、目标包及本次设备环境需要的依赖和升级包。
清单中的套件入口共用一个合集；未审核应用的合集仍可生成，审核状态不变。

单独发布一个应用时，使用客户端清单选择新包版本，入口审查内容变化时同步提升 `entryPolicy.version` 和构建日期。用应用的 `build.sh <版本>` 完成构建，选择该版本工作区中本次生成的 `bundle-input/<快照目录>`。本机配置使用新的 `release_id`。以下命令基于实际仓库重建共享入口包，重新求解依赖，只发布所选包的合集和应用入口，保留原冻结快照。

```bash
python3 AppCenterServer/scripts/publish-links.py --from-release "AppCenterServer/apps/<配方>/workspace/<版本>/bundle-input/<快照目录>" --selection "AppCenterServer/apps/client-versions/<客户端版本>.json" --package "<软件包名>"
```

批量修订时，将所有目标包的对应版本和依赖放在同一冻结仓库，并核对客户端选中的包名、版本和 profile。对每个目标重复传入 `--package`，一次审查共享入口并求解各自依赖。发布工具和上传工具均可指定相同的 `--release-id`，使用独立目录保持现有服务选择。调试时可通过不可变路径 `/v1/releases/<release-id>/catalog` 读取新目录。未指定该参数时使用本机选定批次。逐包核查见[正式发布技能](../../.agents/skills/spatialstudio-app-release/SKILL.md)。

后续 GitCode 上传使用相同的清单和包名，指定 `--selected-only` 生成独立恢复清单。上传成品和 OTA 上架分别执行。仅 USB 调试时将包名写入本机 `appcenter.debug_packages`，重新编译 Debug APK 并重启本地服务。

公网映射JSON为`{ "<合集文件名>": "https://公开下载URL" }`，与本次发布合集集合准确一致。
以新 release_id 和同一份客户端清单生成链接记录。

```bash
python3 AppCenterServer/scripts/publish-links.py \
  --from-release downloads/appcenter/snapshots/releases/<冻结快照> \
  --selection AppCenterServer/apps/client-versions/<客户端版本>.json \
  --links <项目内忽略目录的链接JSON>
```

导入前检查匿名访问、TLS、重定向、Range、size和完整hash；同版本相同内容修订不能覆盖不同字节。
客户端下载对应应用的完整合集或有序分卷。

应用制品核对使用归档结构、长度、外层归档摘要及包身份。各卷顺序和摘要以发布元数据为准。

```bash
python3 AppCenterServer/scripts/verify-bundles.py
python3 AppCenterServer/scripts/verify-bundles.py --release-id <新发布ID>
```

切换本机来源前，可用--release-id核验指定已发布目录。

GitCode 分卷中间文件保存在 `downloads/appcenter/gitcode-volumes/<release-id>/`，与本地直链目录分开。中断后先核对该批次已存在的附件，保持同一选择、包集合、批次标签和卷大小，使用 `--resume` 补传缺失附件。指定应用子集的上传与恢复清单生成见[GitCode 制品管理](../../docs/guides/GITCODE.md#上传与登记成品)。

## 应用下载摘要

安装响应中的`sha256`及每个分卷的`sha256`对应本地实际下载文件；客户端下载完成或复用缓存后，先比较再解包，不匹配停止安装。新打包发布直接生成并保留摘要。已有本地目录可运行`python3 AppCenterServer/scripts/refresh-local-download-hashes.py`补全当前配置目录的下载摘要，该命令不改安装包和链接，不上传或操作设备。正式GitCode供给使用同一字段和客户端流程，预期摘要跟随服务元数据，不固化到APK。
