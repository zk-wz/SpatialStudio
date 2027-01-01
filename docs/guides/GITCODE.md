# GitCode 制品管理

制品策略遵循[制品检查规则](ARTIFACT-VALIDATION.md)：应用完整下载归档及分卷按服务随直链提供的SHA-256比较，通用补丁下载后比较 APK 固定摘要，Wine 比较所选分版清单或随附清单的分卷及整包摘要；应用不签名、不验签，内部包和已安装文件不比较哈希，旧GitCode应用包无需重传。

本指南说明最终制品的发布、分卷、凭据、直链、引用和清理。示例从仓库根目录执行，Bash 命令使用 Linux 环境；Windows 上的 Android 构建见[首次配置](../../README.zh-CN.md#首次配置)。本机参数写入不提交的 `spatialstudio.local.toml`。发布状态见[服务任务](../../AppCenterServer/docs/TODO.md)和[客户端安装与发布](../work/release.md)。

## 已发布 1.0 客户端的兼容边界（2026-12-15）

依据 `vibelab` 源码快照 `f046f73a`（Android `versionName=1.0`、`versionCode=1`）。若商店标为 1.0.0，应以该次上架的 APK 内清单核对，不能仅凭展示版本判断。以下为客户端行为，不是线上目录的实时状态。

| 内容 | 旧版读取位置 | 什么会改变用户拿到的内容 |
| --- | --- | --- |
| 基础环境补丁 | `app/src/main/assets/environment-patches/downloads.json`，从 `260815` 到 `261214`，GitCode 标签 `patches-261214` | APK 内清单指定附件地址及摘要，不追踪最新 Release |
| Wine 能力 | `app/src/main/assets/wine-patches/downloads.json`，标签 `patches-wine-261214-1` | 独立清单固定来源，不随基础环境一起升版 |
| 商店安装文件 | 内置 `appcenter/public-catalog.json` 为 `1.0.66`（`apps-2026-12-14`），也可使用已确认的本地目录 | 后续安装按生效目录中 `files` 的分片地址取件，可能引用其他 GitCode 附件 |

商店目录来自 `https://shop.v50to.cc/v1/store/catalog.json`。旧版在更新提示组件处于前台时按日检查，也支持手动检查。1.0 请求不带版本参数；新客户端用 `workbenchVersion` 指明工作台版本。无参数和旧版本请求必须继续返回兼容目录。发现差异后须由用户确认才会写入 `appcenter-ota.catalog`，下次启动会恢复。确认目录不等于自动更新已安装应用、基础环境或 Wine。

### 保护旧客户端

1. 保留已发标签、附件名、原始字节及历史目录引用的分片。删除或改名会让首次下载、重装或修复失败；同名替换还会导致摘要不匹配。新建独立标签本身不会让旧清单改指它。
2. 工作台 1.1 另行引用 [通用增量](../../environment-patches/261215/artifact.json)和 [Wine 完整包](../../environment-patches/wine-261215/artifact.json)。仅适配新工作台的条目放在新版目录。发布目录前分别检查无参数、`?workbenchVersion=1.0.0` 和 `?workbenchVersion=1.1` 的目录、安装链接和最低环境要求。
3. 旧版没有远程关闭检查的开关，也不会因服务端回滚而自动清除已经确认的目录。要修正已接受的目录，需再提供兼容目录并由用户确认，或更新客户端。

## 制品范围

GitCode上传内容限定为固定原始rootfs、应用中心完整安装合集、最终环境补丁、内置环境示例原图、完整空间环境Bundle、2D转全景模型成品及这些制品的分卷。每个附件绑定明确版本；不上传用于复建补丁的组件快照、sysroot、编译缓存、原始包集合等中间静态材料，不在有效配置和文档中保留这些材料的GitCode直链。

| 类别 | 完整逻辑制品 | Git中的消费入口 |
|---|---|---|
| 固定基础rootfs | 20260815原始tar.gz，与固定SHA-256完全一致 | versions/rootfs-artifact.json及versions/rootfs-download.json中的最终保底链接 |
| 应用中心合集 | 每款应用或套件一个含完整依赖和包数据库的 `tar.gz`，不另签名 | [恢复清单](../../AppCenterServer/bootstrap/)及[公开目录](../../AppCenterServer/docs/catalog-ota.md#130-完整目录)中的直链、大小和下载摘要 |
| 环境补丁 | 含安装计划、进度、脚本、组件和全部依赖的完整补丁归档 | environment-patches/<环境版本>/artifact.json |
| 空间环境 | 每个场景一个完整.bundle，包含模型、材质、shader、纹理、IBL及场景自身依赖 | versions/spatial-environments.json |
| 2D转全景模型 | 固定ONNX导出的图、外置权重及Apache-2.0许可证和归属一并放入ZIP | versions/photo-depth-model.json |

应用合集可由开发机恢复后经本地HTTPS文件服务供给，操作见[应用中心指南](APP-CENTER.md)。补丁由设备按APK编入的发布清单直接下载，制作及APK装配见[补丁制作与APK构建](PATCH-AND-APK-BUILD.md)。两类成品共用下述分卷与完整性契约；应用中心采用普通JSON安装响应，完整下载文件的预期摘要随服务直链返回；补丁下载摘要仍由APK固定，两者来源独立，不恢复应用签名或APK/服务环境绑定。

## 发布命名

一次Release只包含一种类别。Tag、附件名和已登记字节构成不可变发布身份；同一版本内容变化必须发布新版本或内容修订，不覆盖同名附件。

| 项目 | 应用中心合集 | 环境补丁成品 |
|---|---|---|
| 类别 | apps | patches |
| Tag | `apps-YYYY-MM-DD`，同日批次追加`-N` | `patches-<环境版本>` |
| 标题 | `应用中心合集｜客户端 <clientVersion>｜<Tag>` | `环境补丁｜环境 <环境版本>｜<Tag>` |
| 完整文件名 | `<名称>-<包版本>-<内容修订>-aarch64.tar.gz` | `environment-patch-<环境版本>.tar.zst` |
| 分卷文件名 | `<完整文件名>.part0001`，按序递增 | `<完整文件名>.part0001`，按序递增 |

日期必须有效，批次附号为无前导零的正整数，环境版本使用YYMMDD或YYMMDD-N。归档扩展名必须与实际格式一致。发布说明包含类别、Tag、日期、制作源码commit、应用或环境版本、每个附件的名称/字节数/SHA-256/固定直链、整体摘要、许可证来源及消费清单。分卷属于一个成品，不建立独立应用或补丁版本。

Wine 能力补丁同属 `patches`，标签为 `patches-wine-<版本>`，文件名为 `wine-environment-patch-<版本>.tar`。`--patch-version` 传 `wine-<版本>`，清单 `id` 保留 `wine-` 前缀，`version` 只写版本号。使用[独立选择清单](../../versions/wine-patches.json)，不随通用环境自动升版。

空间环境使用类别scenes、Tag `scenes-YYYY-MM-DD`（同日新增批次追加`-N`），场景版本使用YYMMDD或YYMMDD-N；附件为`spatial-scene-<场景ID>-<版本>.bundle`，直接分发完整原始Bundle，不改名为tar或再次解包。发布说明列出全部场景、来源与权利归属；每个场景独立记录有序parts、大小与SHA-256，核验后把固定公开直链编入APK目录。APK不包含场景负载；用户选择后按目录下载并准备本地文件，不比较摘要，完整加载后切换。

固定基础镜像使用Tag `rootfs-20260815`，附件名为`ArchLinuxARM-aarch64-42a4eeaa038994ff.tar.gz`，始终保留原始829367415字节及固定SHA-256，不转码替换。国内公共镜像候选使用固定来源记录，不比较下载摘要，失败依次换源，GitCode直链放在最后。

2D转全景模型使用Tag `models-photo-depth-da3-<ONNX提交>`和附件 `photo-depth-da3-<ONNX提交>.zip`。开发者显式运行 `bash scripts/prepare-photo-depth-model.sh` 制作成品，再用 `python3 AppCenterServer/scripts/publish-artifact.py --file <模型ZIP> --tag <模型Tag> --descriptor versions/photo-depth-model.json` 发布。发布工具完整读取公开附件并确认回执与成品一致，APK构建只读清单。设备通过图库获取模型，沿用普通资源下载的长度和传输处理，摘要作为发布记录。

## 平台限制核对

截至2026-11-03，已查阅GitCode官方[发行版操作](https://docs.gitcode.com/docs/help/home/org_project/project_manage/release_management/release_operations/)及[获取附件上传地址API](https://docs.gitcode.com/docs/apis/get-api-v-5-repos-owner-repo-releases-tag-upload-url/)，正文未明确给出Release单附件大小上限。不能将2GB、Git仓库文件限制或其他托管平台的限制写成GitCode已核实上限。

上传工具以独立参数singleFileLimitBytes记录已核实的平台上限及其依据，以partSizeBytes记录项目分卷大小。项目默认每卷最多1900000000字节，即十进制1.9GB；这是分卷策略，不是平台承诺。已知平台上限时卷大小还必须严格小于该上限；若实际限额更小则缩小卷大小重新分卷后发布，不能静默截断或覆盖已登记成品。平台上限未知时明确报告该项未核实，按项目卷大小执行并以实际上传结果确认，不声称任意大小均可发布。

## 分卷与下载清单

先完成一个逻辑归档并计算整体字节数和SHA-256，再按原始归档字节顺序切分。完整文件超过partSizeBytes或达到已核实的单附件限制时必须分卷，各卷不单独压缩、不独立解包；未分卷也使用同一清单结构的一项parts。全部卷上传后，补丁完成下载摘要比较、其它资源完成可访问性检查后，才能发布可消费清单。

| 层级 | 必需字段及约束 |
|---|---|
| 完整制品 | schemaVersion、身份与版本、fileName、format、size、sha256、parts |
| 每个卷 | index、offset、fileName、size、sha256、urls |
| index | 从1开始，连续、唯一，清单顺序就是组装顺序 |
| offset | 第一卷为0，各卷接续前卷结尾，无空洞、重叠或整数溢出 |
| size | 正整数，使用64位或更宽的安全整数处理；所有卷大小之和必须等于整体大小 |
| sha256 | 应用下载文件必须提供服务预期摘要；补丁固定于APK；其他资源可缺省 |
| urls | 同一卷内容一致的固定公开HTTPS直链列表；各卷可以有自己的备用链接 |

parts描述缺一不可的不同字节段，urls描述同一段的镜像替代，不能混同。文件名为安全basename，禁止路径分隔、父路径或从未经核实的响应文件名决定落盘位置。单卷清单必须满足offset=0且卷大小与整体相同；应用及补丁的单卷摘要与整体摘要一致。所有URL、大小、摘要和版本随Git提交；补丁由APK固定其摘要；应用元数据不签名，完整下载文件摘要由服务install响应提供，内部成员旧摘要仍忽略。

下载器按清单逐卷下载到私有.partial文件，检查HTTP响应范围和总大小；应用下载文件比较服务预期摘要，通用补丁下载后比较 APK 固定摘要，Wine 比较所选分版清单或随附清单的分卷及整包摘要；备用链接只有内容身份匹配时才能续传，不支持Range或ETag发生变化时重新下载该卷。应用已完成卷及完整缓存重新比较服务摘要；其他普通资源仍按存在和长度复用，补丁按本次选定的摘要处理，缺失、损坏、重复、错序或越界均拒绝进入安装。

全部卷下载完成后，按index顺序流式拼接到完整归档.partial，核对整体长度后原子发布；应用还需比较服务提供的整体摘要，补丁对照APK固定摘要。组装只使用有界内存，不一次将大包载入内存；不得边下载边执行补丁或安装部分合集。安全解包后按真实包数据库、依赖和受管范围安装，不验证包或数据库签名/哈希，内部pkg不建立公开下载链接。

缓存以成品及分卷身份去重，重试复用已验证卷；取消后停止后续传输，已完成安装和环境版本不回滚。进度分别报告有效字节、卷数、校验、组装与安装；峰值预算包含各卷、组装归档、解包目录和安装staging，不删除用户数据腾空间。初始化的带宽优先级及预取时机按[下载调度](PATCH-AND-APK-BUILD.md#下载调度与进度)执行。

## 准备凭据

使用具有目标仓库写入权限的账号创建 PAT，仅授予发布与附件管理需要的权限并设置有效期。本机配置字段为 `[gitcode].owner`、`repo` 和 `token_file`，格式见[配置示例](../../spatialstudio.local.example.toml)。

PAT 持久保存在 `.secrets/` 中被 Git 忽略的普通文件，文件权限为 `0600`、目录权限为 `0700`，独立安全备份。使用隐藏输入保存令牌，并检查目标仓库权限：

```bash
python3 AppCenterServer/scripts/upload-gitcode.py --set-token
python3 AppCenterServer/scripts/upload-gitcode.py --check-auth
```

更换令牌时重新执行 `--set-token`；更换目标仓库时修改本机 `[gitcode].owner/repo`。令牌正文不进入命令行参数、URL、日志、公开清单或 Git。

## 上传与登记成品

1. 在本机完成应用合集或环境补丁归档，核对身份、版本、完整依赖、许可证及归档格式。
2. 按本指南选择Tag与附件名，检查大小并完成必要分卷；明确实际上传文件及可复用的同身份同字节附件。
3. 通过GitCode Release上传最终成品或其全部卷，按官方API要求使用上传地址及必要请求头；临时上传凭据和带授权参数的临时URL不写入消费清单。
4. 填写Release标题与说明，补丁匿名完整下载后比较固定摘要；应用等其他附件只检查上传结果与可访问性。HEAD或1字节Range只用于连通性，不作为完整摘要证据。
5. 将永久公开直链及完整元数据登记到Git中的消费清单；任一卷缺失或校验失败时不发布完整可消费状态。中断上传可按相同身份续传或复用已核验附件，不覆盖既有同名字节。

补丁成品清单固定放在environment-patches/<环境版本>/artifact.json。制作脚本和说明也提交Git；APK构建直接读取该清单，不重新制作或上传补丁。补丁制作不要求其他开发者具备制作机的中间材料。

应用合集的附件回执为AppCenterServer/bootstrap/gitcode-<tag>-assets.json，所选应用全部取得成品及全部卷直链时，登记gitcode-<tag>.json恢复清单；清单允许复用多批Release中的同身份附件。本地恢复工具和客户端均须先取得全部卷并组装完整合集，再进行安全解包。运行中的目录来源由本机服务配置决定，上传本身不切换来源、不改变管理员审核，也不授权Android Release构建或设备测试。

具体上传、清单生成和分卷工具必须遵守本契约；工具未实现的字段或能力不得通过填写虚构URL、忽略分卷或放宽完整性校验交付。

最终成品上传入口为AppCenterServer/scripts/publish-artifact.py，按实际附件大小自动分卷并匿名完整核验；默认每卷1900000000字节，可用--part-bytes调整，已核实的平台上限用--single-file-limit单独提供。基础rootfs登记至versions/rootfs-artifact.json，补丁登记至配方artifact.json：

```bash
python3 AppCenterServer/scripts/publish-artifact.py --file downloads/archlinuxarm/ArchLinuxARM-aarch64-42a4eeaa038994ff.tar.gz --tag rootfs-20260815 --descriptor versions/rootfs-artifact.json
python3 AppCenterServer/scripts/publish-artifact.py --file environment-patches/261214/workspace/final/environment-patch-261214.tar --tag patches-261214 --descriptor environment-patches/261214/artifact.json --patch-version 261214
```

应用合集继续使用upload-gitcode.py的选择、干跑及批次入口，超过卷大小的合集自动上传全部分卷；回执和恢复清单保存parts。目录协议v6对单卷和多卷统一描述parts，不签名，客户端完整组装后才解包；v5旧单文件来源保持可读，旧签名忽略，实施与运行验收见服务TODO。

空间环境由准备好的完整Bundle发布；20261001固件供给先提取全部场景，再发布和生成APK固定目录。命令复用最终制品上传、分卷和匿名完整核验能力，材料留在downloads，不把本机固件或凭据提交Git：

```bash
python3 scripts/demo/extract-firmware-environments.py --all
python3 scripts/publish-spatial-environments.py --tag scenes-2026-11-04 --version 261001-1
```

更新固件时使用独立提取目录，显式提供来源标识；`--only-changed`按用户指定的版本对比比较完整Bundle摘要，未变化场景保留原目录项，仅发布变化或新增项。新增ID先在发布脚本登记固件实际中英文名；当前支持JSON及已核对的二进制场景元数据，未知编码或不闭合依赖明确停止，不转换或重制Bundle：

```bash
python3 scripts/demo/extract-firmware-environments.py --all --no-demo --apk downloads/pico-firmware-environments/261113/SpatialSystemEnv.apk --firmware 6.3.0-202611131156-RELEASE-user-swan-b18279-b4caf40c9e --output downloads/pico-firmware-environments/261113
python3 scripts/publish-spatial-environments.py --input downloads/pico-firmware-environments/261113 --only-changed --version 261113-1 --tag scenes-2026-11-15
```

单场景也可用 `publish-artifact.py` 的 `--scene-id` 和 `--scene-version` 发布。全部目标场景匿名核验后才原子生成完整目录。Debug 可从[无代码资源包](PATCH-AND-APK-BUILD.md#debug跨验证包共享缓存)只读导入，Release 使用固定目录的 HTTPS 链接。设备按[资源缓存规则](PATCH-AND-APK-BUILD.md#私有资源缓存)处理，不把场景来源摘要作为运行时门槛。

## 引用与保留范围

有效引用按成品版本、固定URL、卷序号、字节数和SHA-256登记。一个成品的所有卷共同构成下载入口；不能将仍有消费引用的某一卷判为可删除。多个配置可以复用同一成品和附件。

| 消费范围 | 核对文件 |
|---|---|
| 当前及明确支持的应用供给 | apps/defaults.json、apps/client-versions/及AppCenterServer/bootstrap/对应清单 |
| 当前APK补丁选择 | versions/environment-patches.json及选中配方的artifact.json |
| 明确保留的正式APK | versions/environment-patch-releases/对应配置及其引用的成品清单 |
| 空间环境目录 | versions/spatial-environments.json中的各场景及全部parts |
| 2D转全景模型 | versions/photo-depth-model.json及全部parts |

发布说明标注使用者及使用中或明确保留状态。保留依据是受支持版本的真实引用，不要求保留用于补丁制作的远端中间材料。清理远端附件须按下节逐项审核；修改文档或移除本地直链引用不构成远端删除授权。

## 清理不再使用的附件

只有用户明确要求清理，并指定目标仓库和范围后，才开始分析哪些上传附件未被使用；仓库或范围不明确时先确认。常规开发、上传、构建、文档维护和切换默认清单均不触发清理盘点、过期分析或定时清理。

1. 记录用户指定的仓库及清理范围，明确本次保留的客户端、应用供给和正式 APK 复建版本；多个仓库分别分析。
2. 只读枚举指定范围的 Release 和附件，与全部有效引用比对；分析期间不删除附件、不修改远端状态，也不修改消费清单以制造无引用结果。
3. 完整列出全部清理候选供用户审核，逐项包含仓库、Tag、标题、附件名、固定 URL、字节数、可核实的 SHA-256、使用情况和无引用依据，并汇总候选数量及可释放空间。保留项及归属、摘要或支持范围待确认的项目单独列明，不将其视为可删。
4. 提交清单后等待用户明确审核结果。清理请求只授权分析和列单；用户批准具体候选后，才进入删除阶段，未获批准不修改远端附件或发布状态。
5. 删除前复核获批候选的引用和附件身份，只删除仍满足条件且在批准清单中的文件；新增引用或身份变化的项目保留并报告。只有用户批准删除整个 Release，且其全部附件均满足清理条件时，才删除整个 Release。
6. 按实际删除结果更新相关入口、清单和 Release 使用者说明，核对保留版本的引用闭合，报告已删除、保留、跳过及失败项目和实际释放空间。

清理按用户审核通过的附件身份精确执行，不扩大仓库、Release 或文件范围；未获批准的候选继续保留。

## 环境图库原图

[示例清单](../../versions/environment-samples.json)将六张 2D PNG 和三张 180° JPEG 分别指向独立 GitCode 附件。原图按 photo-01.png 至 photo-06.png、panorama-01.jpg 至 panorama-03.jpg 放入项目下载目录。原图由发布工具逐张上传并匿名确认公开地址与传输长度，已有附件不覆盖，修改原图时使用新批次。APK 内保留按相同文件名主干生成的 512 像素宽缩略图。全景图来源见[许可说明](../../SpatialStudio/app/src/main/assets/panorama-samples/NOTICE.txt)。

```bash
java -Djava.awt.headless=true scripts/EnvironmentSampleThumbnails.java downloads/environment-samples/261214/*
python3 scripts/publish-environment-samples.py scenes-2026-12-14 downloads/environment-samples/261214
```

客户端按需使用独立图库下载目录，点击示例才取得原图，删除图库中的内置项只释放原图和对应下载材料。普通 APK 构建只依赖清单及缩略图。
