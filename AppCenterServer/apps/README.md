# 应用供给

应用分发使用服务提供的 SHA-256 校验完整下载归档及分卷。客户端下载或复用完整缓存后、解包前比较摘要。包和数据库使用标准 pacman 格式。详见[分发检查规则](../docs/distribution-policy.md)。

本目录保存每款应用的供给配方和每版应用中心的应用清单，作为安装包与客户端规则的共同输入。

公共运行库有一对必须共同维护的包：[`glycin` 与 `gdk-pixbuf2`](glycin/patches/README.md#配套维护-gdk-pixbuf2)。更新仓库快照、GTK 依赖或图像解码时同时复核，两者均不是单独的应用卡片。

APK 内置 Host 应用使用 `mode=builtin` 配方提供名称、图标、分类与后端，客户端版本清单通过 `builtinApps` 选择收录与审核状态。安装状态来自 APK 注册。[内置元数据](../docs/plan.md#apk内置应用元数据)

```text
apps/
  client-versions/<客户端版本>.json   # 支持应用、安装包版本与入口显示规则
  tools/                            # 配方校验、构建与客户端资源生成
  <应用>/
    app.json                        # 应用身份、描述、启动和安装/卸载规则
    AGENTS.md                       # 有专属改动时概述原因并链接细节；否则不创建
    launch.md                       # 复杂启动/套件契约需要时提供
    versions/<版本文件名>.json        # 来源URL/hash、包版本、构建与补丁锁
    build.sh <配方版本>               # 生成具名版本tar.gz与bundle-artifact.json，标准pkg仅作内部输入
    check-source.py                 # 需要补丁时检查上游关键特征
    compile.sh                      # 源码编译命令
    patches/README.md               # 修改理由及上游替代条件
    patches/*.patch                 # 指定版本可应用的补丁
    workspace/<配方版本>/            # 下载、源码、sysroot、编译与制品；不入Git
```

## 供给方式

- **现成包**：使用固定版本已编译包，核对来源、许可证和包元信息。
- **现成包加启动配置**：不改变二进制，配方中声明启动参数、环境和必要的受控包装。
- **源码编译**：固定源码版本与hash，确认补丁是否仍必要，在冻结依赖上编译并封装标准包。

Arch现成包使用 `repository`，厂商ARM64 Deb或固定tar.gz/tar.xz使用 `binary` 重封装并锁定官方运行依赖，源码编译使用 `source`。内置应用使用 `builtin`，
核对客户端离线资产，不进入下载名单。对外输出每应用或套件一个完整依赖tar.gz；其内容采用标准 pacman 格式。客户端下载合集并安全解包后交统一包服务。
配方 extraPackages 纳入冻结供给，installExtraPackages 从中声明必需的可选运行组件（如协议插件或 Qt Wayland backend），
与主包、共享入口包共同生成APK固定安装目标，完整递归依赖、GPU运行包、APK基线升级包和仓库数据库一并进入同一tar.gz；本地解包后在同一个包事务中安装，卸载目标仍为主包。
任意源码压缩包或AppImage不能直接冒充安装包；缺少标准封装的软件需要先补足封装和依赖求解。

Linux 桌面入口、文件类型和自定义 URI 协议统一按[桌面入口与关联制作规范](AGENTS.md#desktop-entries-and-file-or-uri-associations)随标准包交付，由 Guest XDG/MIME 机制管理。

没有上游pacman基包的源码应用可声明`build.newPackage`，固定简介、HTTPS来源与依赖，由公共构建器生成标准包元信息，资源树仍逐项核验AArch64与链接边界。`build.executor=linux-host`仅用于此类独立源码包，构建脚本及`build.lockedFiles`中的辅助脚本和锁文件按Git版本维护，不设置本地固定哈希门禁；Arch 构建域和基包由配方版本锁选择。

源码模式的`build.replace`替换单个AArch64 ELF；包含配套资源的完整程序可用`build.replaceTree`声明包内目录与workspace构建目录的映射，整体替换该目录以避免混用不同构建的库和资源。资源树只允许普通文件、目录及指向树内有效目标的相对链接，ELF必须为AArch64，越界路径、绝对链接和特殊文件均拒绝；原包目录之外的入口、图标、依赖及许可保持。

版本锁可用`installExtraPackages`固定该配方版本的附加安装目标，覆盖app.json中的默认目标并同步生成管理声明；目标须来自已声明供给。维护新版本的可选组件时，旧版本仍固定自己的安装目标，不能让新配方改变已上传合集的客户端契约。

新repository应用可从版本锁中的`package`追加官方主包，版本锁可用`dependencies`追加现有冻结输入缺少的官方运行包，逐项固定name、version、architecture、filename、HTTPS source、size、及 license 等版本锁信息。各版本供给使用对应的包字节，扩充输入与发布均核对包身份，完整依赖闭包由实际libalpm求解验证。

厂商Deb不执行维护脚本。需要补齐命令入口时，版本锁的`build.commandEntries`声明
`path`（`usr/bin/<命令>`）、包内可执行`target`及其`sha256`；无`arguments`时生成相对链接，
声明默认选项时生成保留argv的包装入口。已有payload不能被覆盖，用户显式选项优先，
`--`后的文件参数不参与选项识别。入口由pacman随主包安装、升级与卸载，变更须提升包修订。

厂商tar.gz/tar.xz使用对应的`source.format`、`archiveRoot`及`build.installDirectory=usr/lib/<包名>`固定资源树映射，`build.desktopId`绑定唯一客户端入口和包内命令。核验归档及主AArch64 ELF摘要，拒绝其它根、重复成员、越界路径、目录链接写入、外部链接及特殊文件；不执行AppImage、安装器或下载脚本，原厂资源树与原生模块保持。依赖及包事务与Deb供给相同，原生模块的架构和运行限制由应用验证记录说明。

binary模式的必要CLI文本修订使用版本锁`patches`引用JSON精确补丁，包含schemaVersion=1及files列表；每个文件声明path、远程原始输入beforeSha256和唯一old/new片段；本地修改结果不作固定哈希比较。构建器核验全部目标后写入，拒绝主ELF、二进制、越界、重复与漂移；补丁理由和适用检查随配方维护，其余payload保持，修订须提升包版本。

带WebBrowser分类的浏览器新包统一携带默认浏览器安装后策略，版本锁中的browserDefaults声明公共安装策略版本；构建拒绝遗漏该策略的新浏览器包。标准包事务在安装或升级完成后，以普通Guest用户检查明确的XDG默认项，仅补充缺失的网页关联；用户已有选择保留，浏览器设置页仍可更改默认值。仅安装策略变化时，repackFrom可按精确包身份复用载荷，源码、补丁和编译输入必须一致；新包及完整合集提升修订，不覆盖历史制品。

## 客户端版本清单

每个 `client-versions/<客户端版本>.json` 是一份独立输入，`clientVersion` 与文件名一致。
`apps` 中每个应用入口明确 `appId`、`recipe` 和支持的安装包 `version`；如源码/配方版本
不同于安装包版本，另填 `recipeVersion`。同一套件的多个入口分别列出，共用一个安装包。

`validation`默认`unverified`；管理员确认该入口的指定版本后填写`verified`，生成客户端验证状态。
升级包或实质改变启动适配、相关运行环境时重新确认受影响范围；文案和无关增包保持审核。
指定版本完成本地供给与客户端部署并经管理员确认后完成应用收录。自动矩阵、平台Gate及APK发布分别记证。
当前channel为testing，制品及目录candidate是协议字段，客户端validation是独立审核状态。
下载清单最多32入口，套件逐入口计数；包及依赖数量分别统计。

`entryPolicy` 保存本版本的辅助入口隐藏和内置入口显示规则，每条规则也明确所属包和版本。
生成时检查应用版本与配方一致；发布时检查入口版本与冻结安装包或内置配方一致。
客户端生成与服务端发布必须选择同一清单，不维护全局应用名单。

`runtimeRecipes`固定公共运行库的recipe、version及packageName；配方不能声明client、launch或display入口，且包身份不得与应用重复。构建与发布将这些库纳入统一仓库及各应用的依赖合集，不为库生成应用中心卡片或独立下载链接。源码及编译内容变化必须提升包修订，仍使用同一客户端清单核对供给。

## 应用属性

可在编译期确定的应用入口和窗口属性统一在 `app.json` 的每条 `display.attributes` 下设置。包含分类、启动命令与后端、窗口缩放、返回行为、中心打开资格、启动文案、高开销提醒、社区来源、安装前置和默认文件关联。开关、参数及保留独立的配置见[应用属性协作说明](APP-ATTRIBUTES.md)。

首页、应用中心、详情和文件打开从对应入口读取等待文案与高开销标记。文案和客户端行为随 APK 分发。变更同时影响包内入口或依赖时，更新版本锁和该包的完整依赖合集。

## 应用展示文本

编辑对应应用的 `app.json` 中的 `display`，每个入口有一条记录：

```json
{
  "desktopId": "org.xfce.mousepad.desktop",
  "summary": "轻量级文本编辑器",
  "description": "Mousepad 适合查看和编辑纯文本，提供查找、替换和自动缩进等常用功能，可用于笔记和配置文件编辑。",
  "descriptionSources": ["https://docs.xfce.org/apps/mousepad/start"],
  "softwareVersions": {"0.7.0-1": "0.7.0"},
  "usageInstructions": ""
}
```

summary用于列表卡片及详情顶部，只写简短功能，不加入测试状态、版本或验证提醒。
description是详情的功能介绍，通常2～3句、约60～140字，参考官网或上游文档归纳；标题、副标题和简介使用正式面向用户的功能文案，不写测试状态、审核安排或来源辩解。社区客户端在 `display[].attributes.communityClient` 填写 `true`，由详情页在简介下方独立显示柔和红色的“该应用为社区客户端”，不把该提示塞入名称、summary或description。应用名、图标标识和各语言文案在同一条 `display` 记录维护。内置图标引用 APK drawable，下载入口的 `iconResource` 指向 [目录素材](../icons/) 中同名 PNG，具体见[应用属性](APP-ATTRIBUTES.md)。许可、来源和适配边界写入配方及验证记录。
descriptionSources仅保存参考URL，不编入客户端。详情依次展示简介、非空使用说明、
含版本的详细信息和卸载操作。
usageInstructions是支持换行的纯文本，默认必须为空字符串；只有用户明确指定了该应用的说明内容时才按指定内容准备或修改文案及其翻译。接入、构建、测试、审核或部署不构成填写授权，不得自行把测试文件路径、测试步骤、启动方式或适配记录写成使用说明。留空时详情不显示“使用说明”标题或正文，删除说明时同步清理翻译。
内置终端同样提供展示记录，套件的各入口分别填写。修改后重新生成并编译客户端即可生效，
无需重编Linux软件包或重新发布链接。安装身份与升级比较使用客户端清单和实际已安装的精确包版本；可选softwareVersions按精确包版本映射经核实的上游软件版本，供详情展示。已安装项按本机包版本查映射，未安装项按供给包版本查映射；未知版本保留实际包版本，不猜测或套用新版映射。此展示字段不参与二进制构建输入，不能改变安装或审核身份。社区客户端的版本属于实际Vesktop、Slacky等上游客户端，不冒充Discord、Slack官方客户端版本；平台自有应用使用项目版本。
entryPolicy.visibleEntries只引用平台内置配方的入口；未收录本地应用由客户端从实际desktop发现并归其他应用，不额外填写官方展示规则。
版本升级应保留手动编写的文案。

生成客户端资源：

```bash
python3 AppCenterServer/apps/tools/generate_client.py \
  --selection AppCenterServer/apps/client-versions/<客户端版本>.json \
  --output <项目内输出目录>
```

输出 `package-manager/candidate-apps.json` 和 `app-catalog/curated-catalog.json`，分别提供
客户端固定安装身份/版本和本地启动规则。APK构建把生成资源纳入对应模块，不在编译APK时
下载或编译Linux应用。版本清单是构建输入，应用中心客户端不接受服务端下发执行命令。

## 维护应用版本

在应用目录添加版本锁。用 `python3 AppCenterServer/apps/tools/recipe_path.py AppCenterServer/apps/mpv '1:0.41.0-6'` 可得到 [版本锁路径](mpv/versions/1_0.41.0-6.json)。文件名只用英文字母、数字、点、短横线和下划线，具体映射见[清单与版本锁](../docs/plan.md#客户端版本清单与资源生成)。`build.sh <版本>` 和清单使用原始版本号。
先核对补丁理由、上游相关函数/配置及检查工具，再运行 `git apply --check`。
上游已提供对应能力时移除不必要的补丁；源码漂移时只调整必要位置，不忽略失败。
同一上游版本修改补丁或编译选项也提升包修订号，不覆盖已发布安装包。

构建必须明确运行架构、许可证、依赖/冲突、工具版本、包及补丁hash。
发布使用完整构建产物。
完整依赖合集存放于 HTTPS 文件服务。应用服务返回对应包版本的直链、长度和摘要。管理员确认版本和功能后填写 `validation`。

详细字段和操作见 [功能设计](../docs/plan.md) 与 [本地操作](../docs/local-testing.md)。

应用专属AGENTS只解释该应用为何需要修改、修改边界和详细说明位置；
源码补丁链接patches/README.md，简单命令链接app.json，复杂启动契约在应用内launch.md。
通用目录、构建、发布和版本维护规则统一见本项目AGENTS，不在每款应用重复。

## 客户端归属、全部列表与分类

生成配置用于SpatialStudio管理页中的应用中心子模块，主窗口导航与OTA不由本项目实现。
clientVersion供设置显示应用中心版本。recommendationOrder只维护供给及平台内置入口顺序。
“全部”汇总应用中心官方可下载入口及显式注册的内置应用（含SpatialStudio播放器）；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，并列于“全部”末尾。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。


## 卸载与合集更新

应用中心只提供普通卸载，不维护数据清理路径或重置能力。卸载执行固定包服务的标准事务，不额外删除用户数据。Linux包及完整依赖合集仅在实际内容变化时更新，文案、分类和客户端操作按钮调整不触发包重建，详细规则见[合集契约](../docs/bundle-contract.md)。

APK可通过localLaunchers显式注册仅打开的本地入口，包含精确desktopId、本地化名称/简介、版本和分类，不包含argv、安装源或包事务。只有实际有效且无包所有权的本地desktop才授予OPEN，仍按标准Guest入口启动；文件缺失时保留不可用卡片，不提供安装或卸载，也不转授verified。注册项进入全部及指定分类，未注册本地入口仍归其他应用。游戏使用标准Game类别，界面显示“游戏”。

在 `display[].attributes.installationRequirements` 声明最低环境或组件版本。客户端引导用户安装需要的补丁，重检满足后继续安装。Windows 游戏使用 `windows` 配方和完整合集，Wine 通过独立能力补丁供给。
