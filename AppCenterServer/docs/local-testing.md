# 本地应用供给与直链部署

客户端与服务发布共同读取apps/client-versions/<客户端版本>.json，配方格式见
[应用供给](../apps/README.md)。本地收录由目录服务与独立HTTPS文件服务共同提供。

## 启动与按需恢复开发供给

服务只需要 Python 3.11+、Git 和 OpenSSL，不要求预先提供应用元数据或安装包。首次 `service.py start` 自动创建被 Git 忽略的本机配置、目录信任及开发 TLS；缺包逐应用输出包名和补下载命令，每款一行，仅记警告。目录与文件服务均可空仓启动。

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/bootstrap-local.py --list
python3 AppCenterServer/scripts/bootstrap-local.py --package imv
```

GitCode 仅供开发机恢复安装包，运行中的客户端仍访问本机 HTTPS 来源。`--package` 接受 `--list` 中的包名或该清单 appId，可重复；`--all` 显式下载全部，不带目标只列出清单。可叠加 `--manifest <公开清单>`、`--offline` 或 `--reuse-dir <项目内目录>`；未选择的包不下载、不核验、不阻塞服务。

下载逐个执行 Range 续传、整体 SHA-256 和成员校验，成功后原子公开完整包；以本机 RSA-3072 目录密钥签署完整批次的元数据，内部包/数据库原签名保持。运行中的两个服务自动识别新增的签名发布与安装包，补下载后客户端重试即可，无需重启。修改端口、来源 ID、地址或证书仍需重启服务并重建相应客户端。

公开清单固定批次及 selection，源码默认客户端由 apps/defaults.json 选择。APK编译不读取本机发布目录及签名或应用包，不要求目录环境版本与源码同步；服务可在需要安装应用时单独准备。网络下载与实际安装必须匹配APK固定版本、启动契约及环境版本并通过完整性和签名检查。下载恢复使用本机目录信任，构建资产按 APK 补丁配置准备。验证见[恢复记录](bootstrap-validation.md)。

## 配置与版本

GitCode 的制品范围、Tag、标题、凭据、上传、复用和清理统一见[GitCode 制品管理](../../docs/guides/GITCODE.md)。本指南负责本地合集构造、签名目录及 HTTPS 服务部署。

本机配置读取被Git忽略的spatialstudio.local.toml：

- appcenter：目录监听、设备元数据URL、release_id、data_dir和公开验证密钥。
- appcenter_files：HTTPS文件监听、设备可达URL、目录、TLS证书与私钥。
- appcenter_build：验签输入source_release、目录签名密钥与包签名目录。

完整依赖合集、内部标准包、冻结输入及私钥仅进入项目忽略目录。元数据服务只读取已签JSON与公钥。
发布release_id及已签文件不可覆盖；源数据改变时使用新release，保留有效制品的原始来源回执。

目录服务启动时加载同一公开信任下最多64个已签发布，各自固定路由继续可用；release_id只决定/v1/testing/别名。新增批次并重启服务不使保留的旧客户端404；目录与对应HTTPS合集须共同保留，未知ID或版本仍拒绝。坏签名、符号链接或数量超限导致启动失败，先修正公开目录，不跳过验签。

当前安装实验统一使用Debug APK与testing来源；releaseId是应用供给版本，不是Android Release。只有用户当轮明确要求才安排Android Release专项。

新制品先用build-release.py的`--release-id <新ID>`构建并完成签名发布；需要真正安装时准备与APK匹配的供给；开发构建与空仓服务不以其齐备为前提。

|身份|用途|维护方式|
|---|---|---|
|clientVersion|客户端应用清单与设置显示|文件名与字段一致，各版清单独立|
|package version|实际可安装包|源码/编译内容改变提升修订号|
|recipeVersion|选择供给锁文件|源码配方版本与包版本不同时明确填写|
|launchProfileId|APK启动契约与服务身份匹配|实质启动适配变化维护新profile并确认受影响应用|
|releaseId|不可变签名目录、URL及依赖集合|目录内容或包文件改变时发布新ID|
|runtime/rootfsVersion/environmentVersion|来源记录|不作APK/目录/合集的版本准入；真实依赖交包管理器|

## 按修改类型维护

|修改内容|Linux制品处理|服务发布|客户端处理|审核|
|---|---|---|---|---|
|summary/description/usage、全部列表顺序|复用|无需新release|生成、构建并部署APK|保持|
|validation确认状态|复用|无需新release|生成、构建并部署APK|按管理员确认记录|
|启动argv/环境/profile|核验并更新配方回执，二进制未变可复用|profile身份等签名字段变化时新release|生成、构建并部署APK|实质变化重新确认|
|新应用/包版本/源码补丁/编译参数|验签或构建并核验|冻结匹配依赖，新release|生成、构建并部署APK|未确认时unverified|
|共享入口规则包|提升规则包修订并签名|新release|同步清单及APK|评估受影响入口|
|文件直链URL/来源配置|复用已签字节|新release并签署元数据|匹配配置、构建并部署APK|链接检查不授予功能确认|
|开发TLS证书|包保持|文件服务加载匹配证书|更新精确下载域信任并部署Debug|应用审核保持|

新应用先添加逐款待验收任务和unverified清单。下载清单最多32入口，共包套件逐入口计数；
依赖包数量与应用数量分别维护，扩大容量需独立修改协议与消费者。

## 新应用供给与部署顺序

以下命令从集成仓库根目录执行，参数与机器信息使用本机配置。

1. 维护app.json、版本锁及客户端清单，核对来源、签名、许可、架构、图标与desktop规则。
2. binary模式及声明newPackage的独立源码包先在受支持输入上运行该款build.sh，生成签名标准包及锁定官方依赖。
   repository/source新包不在冻结输入时，配置新的release_id，以实际受支持安装基线冻结依赖；
   混合清单的binary制品须已就绪：

```bash
python3 AppCenterServer/scripts/build-release.py --prepare-inputs \
  --baseline <项目内pacman基线.tar> \
  --selection AppCenterServer/apps/client-versions/<客户端版本>.json
```

3. 将生成的<release>-inputs设为appcenter_build.source_release，生成选择清单中的应用内部标准包和完整依赖tar.gz合集：

为现有应用补齐协议等可选运行组件时，可在repository版本锁中固定新增官方依赖，使用`--prepare-inputs --from-release <已签快照> --selection <客户端清单>`追加输入；已有包和签名字节保持。此方式不升级厂商主包；最终发布如包含已维护的新厂商主包，仍需显式`--update-binary <包名>`。

```bash
AppCenterServer/apps/<应用>/build.sh <配方版本>
```

binary制品发布可直接扩充已验签输入快照，仅允许增加版本/hash已锁定的新包，
不改变现有包与签名字节。

共享入口包的审查或身份数据变化必须提升entryPolicy.version。构建入口同时对照所有已发布快照，不能仅对照较旧输入而复用已发布版本；否则设备同名缓存可能与新签名冲突。

仅升级厂商主包、冻结依赖保持不变时，在发布命令中显式加`--update-binary <包名>`。
所选配方和制品必须使用新包版本与新文件名；不能覆盖已签字节或改变冻结依赖。
旧输入仍作为构建来源保存，发布目录使用新release ID。该选项不适用于依赖更新。

显式update-binary的厂商包不依赖其它应用的源码编译输出：其构建来源必须能追溯到已签快照，并保持相同基础镜像版本、日期环境版本、runtime和架构；发布仍逐项核对配方锁定依赖的版本、包与签名字节。源码应用继续要求原构建输入兼容，不能套用厂商包的规则；源码模式可从锁定上游基包或已签适配包生成发布，最终身份始终为packageVersion。

启动profile改变但包及依赖不变时，对每个改变的入口显式传入`--update-launch-profile <appId>`。只允许已签快照中存在且appId、desktopId、packageName不变的入口；profile必须实际改变，未知、重复、未选择的入口或未显式指定的repository/source身份变化均拒绝。包身份/签名、环境版本及依赖快照校验照常执行，新发布保留旧快照而不改写其签名内容。

复用制品须核验输入快照签名、基础镜像版本、日期环境版本、runtime、架构及应用/依赖版本；允许增包及数据型共享入口规则包变化。构建回执保存结构化配方、版本输入和依赖身份，不以本地产物或本地快照的哈希判断兼容；依赖改变需重新评估构建，同一发布不可覆盖。

4. 首次配置文件服务时生成匹配下载主机SAN的TLS证书；已有证书需核对可达主机：

```bash
python3 AppCenterServer/scripts/init-local-files.py
```

5. 内部标准包就绪后生成新的统一冻结数据库，重新封装每款完整依赖合集，再签署schema v5目录；HTTPS文件目录只发布tar.gz：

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
客户端来源绑定release与基线；换源前安全结束旧会话/受管包服务，保护中的写事务须等待明确收敛。
Android构建在本机准备rootfs和guest-base，不要求恢复既有冻结底座。默认应用由已有合集或公开下载自动生成离线仓库；在线应用供给仍按实际安装协议检查兼容性。

8. 回环调试使用启动时自动恢复的USB链路，安装客户端后检查实际可达性：

```bash
python3 AppCenterServer/scripts/service.py status
```

目录和文件服务使用独立origin；配置为回环时，service.py start/restart自动恢复USB reverse并从头显验证健康、已有签名目录/版本直链和可用合集的1字节HTTPS Range，失败非零退出。启动的单实例USB守护每5秒检查，离线时退避至最多30秒，重连后重建并复查；status只检查实际可达性，stop停止守护。独立主机部署使用--host-only，LAN来源不自动操作设备。

LAN下WSL NAT转发和防火墙按配置限制来源。Windows adb的reverse连接Windows回环，不能直接指向WSL；系统localhost转发不可用时，在本机配置windows.network.loopback_relay_executable为tools/appcenter-windows-relay/loopback.exe，并设置loopback_relay_control_port为0自动分配，或指定不与服务端口重叠的控制端口。device.py按需用全局Zig构建回环透传工具，将device_base_url中的设备端口映射到配置的服务端口，二者可以不同；服务须监听0.0.0.0，实际WSL地址从路由探测，不写入仓库。工具最多16连接、空闲30秒关闭，不读取HTTP正文或改变TLS；不通过重启全局ADB或清除其它映射修复。守护状态和日志位于tmp/appcenter-device/，临时公开CA在检查后清理。
开发CA仅在Debug的精确下载域受信，TLS链、SAN和主机名校验保持；Release使用自身信任配置。

## 应用确认与检查

接入检查核对应用ID/精确版本请求、实际签名事务、列表更新和代表性启动内容；
缓存重装、离线卸载或故障矩阵按相关任务选择。管理员确认指定版本可用并完成供给与客户端部署后，
清单标记verified，逐款应用任务完成。功能证据、自动矩阵、GPU/安全/性能和APK Release分别记录。
状态确认和展示编辑只更新客户端，不重签未变目录。必要适配保留，临时测试文件清理，home文档保留。
用户停止应用补测后完成已授权部署及记录。

主机供给/服务检查：

```bash
python3 -m unittest discover -s AppCenterServer/tests -v
```

验证字段分别定义：客户端validation管理审核；制品及目录validationStatus=candidate为当前协议字段；
channel=testing是当前分发配置。这些协议字段不撤销管理员确认，也不授予自动功能结果。

## 后续正式文件分发

用户明确安排远端文件宿主时，校验逐合集HTTPS URL、size/hash、Range及重定向，
签署新release并更新匹配客户端。外部存储保持与目录服务分离，目录不代理包。
当前GitCode制品用于开发环境恢复；本地目录保持返回本地HTTPS链接。将公网文件源直接供客户端使用属于后续正式分发配置，不随开发恢复执行。

## 制品检查与后续公网链接导入

每款build.sh输出`workspace/<配方版本>/bundles/<应用名>-<包版本>-<内容修订>-aarch64.tar.gz`与
`bundle-artifact.json`。内部`output/`标准包和`artifact.json`仅作构建输入，不能上传作为应用中心直链。
发布目录`downloads/appcenter/packages/<release>/`只含选中应用的合集，不含分离pkg、sig或DB；
合集内含`bundle.json`、签名DB、主包、相对固定APK基线的完整递归依赖、基线升级/GPU/入口包和包签名。
清单中的套件入口共用一个合集；未审核应用的合集仍可生成，审核状态不变。

公网映射JSON为`{ "<合集文件名>": "https://公开下载URL" }`，与本次发布合集集合准确一致。
将本机release_id设置为新ID后，可从同一冻结快照按相同客户端清单重新签署新链接：

```bash
python3 AppCenterServer/scripts/publish-links.py \
  --from-release downloads/appcenter/snapshots/releases/<冻结快照> \
  --selection AppCenterServer/apps/client-versions/<客户端版本>.json \
  --signing-key <项目内私钥路径> --links <项目内忽略目录的链接JSON>
```

导入前检查匿名访问、TLS、重定向、Range、size和完整hash；同版本相同内容修订不能覆盖不同字节。
客户端仅支持schema v5，不保留逐依赖公网下载回退。

完整制品核验（目录签名、每个合集size/hash、内部成员与gzip CRC、应用版本和统一DB）：

```bash
python3 AppCenterServer/scripts/verify-bundles.py
python3 AppCenterServer/scripts/verify-bundles.py --release-id <新发布ID>
```

切换本机来源前，可用--release-id核验指定已发布目录。

指定应用子集的上传与恢复清单生成见[GitCode 制品管理](../../docs/guides/GITCODE.md#上传与登记成品)。

## 应用下载摘要

安装响应中的`sha256`及每个分卷的`sha256`对应本地实际下载文件；客户端下载完成或复用缓存后，先比较再解包，不匹配停止安装。新打包发布直接生成并保留摘要。已有本地目录可运行`python3 AppCenterServer/scripts/refresh-local-download-hashes.py`补全当前配置目录的下载摘要，该命令不改安装包和链接，不上传或操作设备。正式GitCode供给使用同一字段和客户端流程，预期摘要跟随服务元数据，不固化到APK。
