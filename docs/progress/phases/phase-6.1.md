# Phase 6.1：基于 AppStream 的用户应用商店

> 状态：实施中（2026-10-03）。S0～S5 主机落地。S6 Debug：三款代表应用已走完商店安装/打开/关闭/卸载；历史 APK 的 PICO OS 6.2.0 Swan Debug 完整 G3/G5 smoke 已通过，当前 v5 APK 尚未跑真机完整 smoke。事务断线恢复和故障入口已实现并通过主机测试；PICO x86_64 Emulator 无法运行 ptrace PRoot，故障注入与长事务切页专项仍未证。头显目视、Release 也未证，不得标完成。
> 顺序：Phase 6 → **Phase 6.1** → Phase 6.2 → Phase 7（可选）→ Phase 8 → Phase 9。
> 小数编号用于保留原有阶段和历史证据编号；本阶段不是 Phase 6 内部的 6A～6F 任务。
> 用户已确认：发现页默认展示已验证应用，提供“全部应用”筛选查看未验证项。

## 1. 目标与完成定义

把现有调试性质的应用中心升级为普通用户可以使用的应用商店。用户不用打开终端，便能通过图标、名称、简介、分类与搜索找到应用，理解兼容状态，完成安装、打开、正常关闭、卸载，并在专门的已安装页面管理应用。

必须以 **`archlinux-appstream-data` 包**提供的应用元数据和图标为主要发现数据源；项目精选清单只补充兼容证据、推荐顺序和经过审核的启动覆盖，不能继续用少量手写卡片替代 AppStream 集成。

完成同时意味着：真实数据接入、可响应的 UI、完整包事务反馈、已安装状态收敛、故障恢复、Debug 真机闭环和 Release 用户交接。漂亮的静态卡片、包安装命令返回成功、窗口只出现一次都不等于完成。

### 1.1 本阶段范围

|必须实现|不纳入本阶段|
|---|---|
|发现、搜索、分类、详情、已安装、运行中、下载与更新入口|账户、付费、评分评论、下载排行榜、云同步|
|AppStream 名称/简介/描述/图标与 ARM 包可用性的合并|AUR、Flatpak、任意第三方仓库、PKGBUILD 执行|
|安装/卸载/更新计划、实时阶段反馈、失败重试与恢复状态|重新实现 pacman/libalpm 依赖求解|
|离线查看最近目录、已安装应用离线打开|依靠联网搜索引擎为应用生成简介或图标|
|设置入口及既有运行时管理功能的可达性|统一设置的数据模型和环绕窗口布局，交给 Phase 6.2|

### 1.2 前置条件与交接关系

- Phase 6 保留其输入、音频、媒体、通用呈现和已有基础事务 Gate；不能通过新增阶段把它标成完成。
- 开始实现前确认 Phase 6 的目录/launcher/包服务接口基线可用；若仍有依赖阻断，先修阻断，不复制另一套服务。
- 本阶段负责商店的产品化、AppStream 与事务体验缺口；Phase 8 负责正式打包、升级恢复及供应链的最终审计；Phase 9 扩大性能/长稳验收。
- 先读根约定、[当前进度](../progress.md)、[Phase 6](phase-6.md)、[应用管理研究](../../research/application-management-and-terminal.md)及涉及模块的 `AGENTS.md`；应用接入按 `$spatial-app-deployment`。

## 2. 现状与必须补齐的差距

以下是 2026-09-11 的代码核查，不是新真机结论。实施时先确认路径和接口是否已变化。

|现有入口|现状|本阶段处理|
|---|---|---|
|`SpatialStudio/app/src/main/java/com/zkwz/spatialstudio/content/AppCenter.kt`|五个页面入口、文本式应用卡片、安装确认和运行时工具混在同一文件|拆分页面、公共卡片、状态持有者和动作调度；支持真实图标、搜索、详情与完整状态|
|`SpatialStudio/app-catalog/.../CatalogStore.kt`|合并 builtin/curated/discovered/user；发现页是尚未安装的 curated 子集|接入 AppStream；发现页安装后仍保留卡片并显示“打开”；已安装状态以包归属和有效 launcher 为准|
|同上及 `DesktopEntryParser`|已有 `.desktop` 和结构化 Exec 基础|保留安全解析；补测覆盖/隐藏、包归属、多入口、多语言和外部变更|
|`SpatialStudio/package-manager/.../PackageClient.kt`|协议 v1，已有 list/search/plan/commit/recovery；`PkgInfo` 字段有限，commit 返回终态|补足结构化包详情、架构/文件归属、可重连事务事件及安全取消；不能由 UI 猜进度|
|`native/package-service/package-service.c`|guest libalpm 服务基础|核实真实实现后增量补足协议与状态机；不解析 pacman 输出|
|`AppGraph`、`GuestAppLauncher`|已有应用生命周期、共享音频、GPU 前置条件和依赖注入|复用统一入口，避免卡片/详情/已安装页各自实现启动逻辑|

重点纠正：`remember { catalog.refresh() }` 不是响应式目录订阅；数据更新后必须通知所有页面。不能仅凭二进制名可解析、条目来自用户或 manifest 默认值就判定“已安装/已验证”。

## 3. 官方依据与数据供给 Gate

### 3.1 本轮查阅结果

访问日期均为 2026-09-11。网页版本只证明当日页面信息；实际供给以构建锁定和设备仓库为准。

|来源|本轮能证明的内容|不能据此推导|
|---|---|---|
|[Arch Linux ARM 包页](https://archlinuxarm.org/packages/any/archlinux-appstream-data)|列有 extra/any 包；页面版本 20260722-1，安装体积约 23MiB，标注 GPL|目标 rootfs 的 sync db 一定是同版本；全部条目有 ARM 包或能在 PICO 运行|
|[Arch 包页](https://archlinux.org/packages/extra/any/archlinux-appstream-data/)|页面版本 20260821-1，属于面向软件中心的应用数据库|Arch 与 Arch Linux ARM 的仓库和版本一致|
|[Arch 包文件清单](https://archlinux.org/packages/extra/any/archlinux-appstream-data/files/)|现代目录为 `usr/share/swcatalog/xml` 和 `icons/<origin>/<size>`；有 core/extra/multilib 数据及多种尺寸 PNG|把 multilib 当成本项目 ARM 软件源；用列表替代实际 ARM 包内容核验|
|[AppStream Catalog XML 上游规范源码](https://github.com/ximion/appstream/blob/main/docs/xml/catalog-xmldata.xml)|XML/gzip、component、origin、pkgname、多包关系等规范|元数据是可信启动指令，或规范页面中的示例版本就是当前格式版本|
|[AppStream 图标缓存规范源码](https://github.com/ximion/appstream/blob/main/docs/xml/catalog-iconcache.xml)|cached 图标按目录位置、origin、size/scale 关联|不同 origin 的同名图标可以混用|
|[Desktop Entry 规范](https://specifications.freedesktop.org/desktop-entry/latest/)|既有解析器与启动语义的后续核对入口|AppStream component ID 等于 desktop ID 或 Wayland app_id|

AppStream 网页正文入口本轮返回访问错误，已改读同项目官方 GitHub 规范源码；不把搜索摘要作为实现依据。网页文件清单写 PNG，实际 ARM 包 cached 图标全是 JXL，以包内文件为准。

### 3.2 实施前的数据核查（S0，阻塞后续数据接入）

2026-09-12 已在项目构建域完成；可复现缓存位于 gitignored 的 `downloads/appstream/`。摘要如下，完整结论见 §3.4。

1. 从配置的大陆 ALARM 仓取得 `archlinux-appstream-data 20260910-1` any；GPL；无依赖；签名与 SHA-256 已记录。
2. 路径为 `/usr/share/swcatalog/xml/{core,extra,multilib}.xml.gz` 与 `icons/<origin>/{48,64,128}x{…}/`；catalog version 1.0。core 空；multilib 仅 Steam（无 ARM，排除）；extra 是商店数据源。
3. 代表样本已覆盖 LibreOffice 多入口、Thunar+bulk rename 同包、GIMP、Mousepad、mpv、foot、Chromium、缺中文（Acme）、缺 ARM（Blender）、重复 ID（`org.gnu.emacs` × emacs/emacs-nox）、已安装但目录缺项（imv）。
4. 测试夹具：`SpatialStudio/app-catalog/src/test/resources/appstream/{extra-fixture.xml.gz,xxe.xml.gz,arm-sync-names-v1.txt}` 及四枚 128px JXL。恶意 DTD 为自制，不引入用户文件。
5. 供给满足产品接入：有 ARM 包、desktop-application 全带 pkgname、无 merge、描述均小于 64KiB。不换 x86 源。完成 6.1 离线首启必须把该包打进 guest-base overlay；S0 核验本身不改 overlay。

### 3.3 供给与更新策略

- 完成 6.1 时 guest-base overlay 必须带入经验证的该数据包（`PACKAGES` 增加 `archlinux-appstream-data`），使干净 rootfs 首启无需额外联网即可浏览目录。规划轮「本次不修改 overlay」只约束 2026-09-11 设计，不约束实施。
- 不把发现列表中的应用一起预装。数据包与应用程序的安装是两回事。
- overlay 打 tar 前删除 `/var/lib/pacman/sync/*.db*`（保留 local），并写出 `/usr/local/share/spatialdesktop/arm-sync-names-v1.txt` 供离线 ARM 过滤。真正安装仍走实时 ALPM；浏览/搜索不刷新仓库。
- 数据包更新走同一受控 ALPM 完整升级事务（刷新 + sysupgrade + 目标包）；禁止 partial upgrade 与单独 `-Sy pkg`。
- 目录使用上次成功 generation；若数据包暂不可用，仍显示已安装入口和明确的“应用目录暂不可用”，不能悄悄以精选 JSON 冒充完整商店。
- 新 metadata 发布前确认目录与图标来自同一包版本；正在写事务时保留旧快照，事务结束后后台重建并原子切换。
- 包许可证为 GPL；图标/描述随上游 AppStream 再分发，Phase 8 Notices/SBOM 收录包版本、hash 与来源。不在 overlay 内把 JXL 转 PNG（会破坏 pacman 校验）。

### 3.4 S0 可审查结论（2026-09-12）

|项|结论|
|---|---|
|包|`archlinux-appstream-data 20260910-1` any，GPL，无依赖；packager Arch Linux ARM Build System；安装约 21MiB（`.PKGINFO` size 21694881），解压约 29MiB / 3849 文件|
|来源|`http://mirrors.nju.edu.cn/archlinuxarm/aarch64/extra/`（项目配置的大陆镜像）|
|SHA-256|`d9f52029397c249e913d5ea08f9fdfe6e9cf5a644593813f8dd5e47b0c090941`（`downloads/appstream/SHA256SUMS`）|
|签名|同目录 `.pkg.tar.xz.sig`；核验走 ALARM keyring，不关签名|
|XML|origin `archlinux-arch-{core,extra,multilib}`；version `1.0`。extra：1587 组件，**1378 desktop-application，全部有 pkgname**，无 merge、无非零 priority、无超 64KiB 描述。core 0 组件。multilib 仅 Steam|
|ARM 交集|ALARM core/extra/alarm 同步库 13287 包。1254 个 desktop 组件的全部 pkgname 在 ARM（aarch64 或 any）；124 个缺（blender、vscode/`code`、discord、steam 等）。缺包条目不提供安装|
|中文|desktop 中 582 有 zh 名称、618 有 zh 简介；缺则显示原文。`xml:lang` 用连字符（`zh-CN`），回退 `zh_CN` → `zh-CN` → `zh` → 无 lang|
|图标|cached **全部为 JXL**，不是 PNG。1378 个 desktop 都有 cached 图标，1206 有 128px。Android 16 `ImageDecoder` 不保证 JXL；在 `:app` 用 `io.github.awxkee:jxl-coder`（Apache-2.0）解码，catalog 只给路径|
|身份|禁止只按 component ID。`org.gnu.emacs` 两个组件分别对应 `emacs-nox` 与 `emacs`。LibreOffice 一个包多个 desktop；Thunar 与 bulk-rename 同包两个组件。imv 不在 AppStream，只能靠已安装 `.desktop` 出现|
|解析子集|只展示 `desktop-application` 且全部 pkgname ∈ ARM 索引；跳过 addon/font/service/multilib。当前供给无 merge，未知 merge 不按解析顺序覆盖|
|离线过滤|产品 overlay 不得携带构建日 sync db（mtime 陷阱 / 镜像滚动后 404）。目录用 `arm-sync-names-v1.txt`；写事务先 unlink sync 再 `alpm_db_update(..., 1)`，商店安装 = 完整 sysupgrade + 目标包|
|停止线|未触发。有 ARM 数据包、主字段可用。缺 ARM 包的组件停安装动作，不换 x86 源、不把商店应用预装进 overlay|

主机测试夹具不提交完整 extra.xml.gz（约 8MiB gzip）；`extra-fixture.xml.gz` 含 Acme/Chromium/Emacs 双包/foot/mpv/LibreOffice 三件/GIMP/Mousepad/Thunar+bulk-rename/addon/Blender，足以覆盖 S1/S2。

## 4. 架构与数据模型

```mermaid
flowchart LR
    AS[AppStream 包内元数据与图标] --> Parser[有界解析与图标引用解析]
    DB[ARM ALPM 包快照] --> Merge[目录合并与搜索索引]
    DE[已安装 Desktop Entries] --> Merge
    CV[项目兼容证据与用户偏好] --> Merge
    Parser --> Merge
    Merge --> UI[发现 / 已安装 / 详情 / 搜索]
    UI --> Tx[PackageClient → guest PackageService]
    Tx --> DB
    UI --> Launch[GuestAppLauncher]
```

### 4.1 责任分配

- `:app-catalog` 保持纯 JVM：解析 AppStream、目录模型、合并优先级、查询排序、图标引用与缓存键。文件访问经显式 provider；不引入 Android/PICO 或执行包事务。
- `:package-manager` 与 guest 服务：包可用性/架构/版本/安装/归属、计划、事务、锁、进度、取消与恢复；Android 不加载 glibc libalpm。
- `:app`：页面、UI 状态持有者、Android 图标解码/缓存适配与依赖注入；Compose 只消费可观察快照。宿主存储实现通过接口注入纯目录模块。
- `:runtime-supervisor`：服务生命周期和统一 launch；`spatial-window-host` 保留显示、输入及容器职责。
- 优先复用现有库和索引实现；不引入 PackageKit/polkit、整套商店程序或为了 XML 接入完整桌面服务。

### 4.2 最小模型（下列名称为拟新增设计，不是现有 API）

|模型|至少包含|关键规则|
|---|---|---|
|`StoreComponent`|componentId、origin、metadataVersion、localized name/summary/description、categories、keywords、iconRefs、packageNames、launchableDesktopIds、homepage、license|packageNames/desktopIds 都是集合；名称不是身份|
|`PackageAvailability`|repo、name、architecture、availableVersion、installedVersion、installedReason、generation、availabilityReason|实际 ARM ALPM 是安装权威；元数据包架构 any 不证明组件有 ARM 二进制|
|`InstalledLauncher`|既有 appId/desktopId、包归属集合、argv template、来源、有效性、隐藏/覆盖状态|未映射 AppStream 也能出现在已安装；有效 launcher 不等于已验证|
|`CompatibilityRecord`|稳定关联 ID、验证包版本/运行时组合、backend、状态、证据引用、已知限制|缺失或未知枚举默认未验证；版本超出证明范围显示“新版本待验证”|
|`StoreItemSnapshot`|展示字段、installed/launchable/installable、兼容状态、动作及禁用原因、关联 generation|不让单一布尔 installed 同时代表包存在、入口存在和可启动|
|`CatalogGeneration`|rootfs generation、metadata hash、local/sync db generation、desktop generation、locale、compatibility manifest version|跨 rootfs 切换不沿用旧路径和旧安装状态|

### 4.3 合并与过滤规则

1. 商店“全部应用”只展示 `desktop-application` 且可明确关联当前 ARM 官方仓库包的条目；字体、驱动、库、服务不混入。无包/架构不适用的条目只保留诊断原因，不提供安装按钮。
2. 精选视图是上述集合中当前兼容证据有效的应用。全部应用里的未验证项可显示与显式安装；已知不兼容、需未启用 XWayland 的项显示原因并禁用相应动作，不猜测 backend。
3. 关联优先使用显式 desktop launchable ID 与包文件归属，再用有版本的审核映射；禁止按显示名、字符串包含或删掉后缀碰运气。冲突进入可诊断未关联状态。
4. 一个包多个桌面入口：发现可按 AppStream 组件展示；已安装保留各可启动入口，套件可分组但不能丢失 Writer/Calc/Impress。卸载必须列出共享包影响的全部入口。
5. AppStream 负责商店描述；已安装名称尊重有效用户 desktop 覆盖。用户显示偏好高于默认展示，不能覆盖兼容证据；已审核的运行能力/argv 覆盖仍由现有 launcher 契约决定。
6. component ID、desktop ID、业务 appId、Wayland app_id、package name 分开存储。保留旧 appId 的用户配置关联；变更 ID 时使用显式迁移表。
7. builtin 终端、用户自定义和 AppStream 缺项的已安装应用保留；rootfs/可执行文件未就绪时显示禁用原因，不能宣称已可打开。
8. 处理 AppStream priority/merge 的实际子集；未知 merge 不能随解析顺序覆盖。S0 若发现当前供给用到了未支持语义，必须补实现或阻止新 generation 发布。

### 4.4 搜索与本地化

- 发现和已安装各自拥有搜索框；占位词分别为“搜索应用”和“搜索已安装应用”，切页保留各自输入及滚动位置。
- 搜索名称、本地化名称、英文名、summary、keywords 和精确包名；不以长描述低质量匹配淹没名称结果。
- 规范化大小写、空白及 Unicode；中文支持子串/分词的明确实现，首版不要求拼音、云端联想或模糊语义搜索。
- 排序依次为名称/包名精确匹配、名称前缀、名称包含、关键词、简介；同分按名称与稳定 ID 排序。兼容筛选保持显式，不因搜索自动扩大范围。
- locale 依次尝试完整 locale、同语言合理回退、无语言默认值；缺中文显示原文，不生成未经来源支持的译文。
- 输入防抖建议 200ms；只有已提交的 IME 文本参与检索，取消旧请求，按 queryId/generation 丢弃迟到结果。清空立即恢复列表。
- 空结果同时显示当前分类/验证筛选和“清除筛选”；精选无结果时提供显式“在全部应用中搜索”。

### 4.5 图标、描述和缓存

- 首选组件的 cached 图标；路径从同一 metadata 根 + origin + size/scale + 文件名解析，不能硬编码 extra 或复用其它 origin 的同名文件。
- 已安装入口可回退到有效 desktop `Icon` 的受控主题查找，再回退到应用名首字/统一应用图标。64dp 卡片图标在 density=2 时优先使用 128px 源。
- 首版远程图标与截图不自动请求；cached/已安装本地图标足够构成商店，缺图标不阻止条目展示。
- host 解码器按 MIME/魔数处理实际格式；PNG 必须覆盖，SVG 等格式仅在安全解码和测试后支持，否则显示占位，禁止 WebView 执行内容。
- 描述只渲染安全的段落、列表、有限强调；禁用脚本、任意 HTML/外部实体。外链仅允许经校验的 HTTPS/HTTP 网页并由用户点击打开。
- 初始资源保护预算：单图文件 2MiB、源尺寸不超过 4096×4096、解码缩略最大 256px；图标内存缓存 32MiB、派生磁盘缓存 128MiB；这些是待测上限，不是实测成绩。
- XML 采用流式解析，禁 DTD/外部实体；解压总量初始上限 256MiB、组件数 50000、单描述 64KiB、嵌套深度 32。S0 用真实样本校准，超限保留旧目录并报错，不能无限提额。
- 路径规范化后必须留在允许的 guest 数据根内；符号链接按 guest 根语义解析并再次检查，不能随 Android 宿主绝对链接逃逸。包写入中拒绝读取变化的文件集。
- 缓存键包含 metadata generation/origin/icon size/locale；缓存错误可重建，不影响用户 home。不在 Compose 重组中读文件、解 gzip 或解码图片。

## 5. UI 设计

### 5.1 统一视觉规则

- 复用 `PicoTheme` 和现有毛玻璃主窗口。正文区采用低透明度的浅色或深色内容底板，随主题选择高对比文字；不使用背景透出后难读的灰字。
- 默认以现有 880×600dp 主窗口作为线框基准，最小布局另测；间距以 8dp 为步长，外边距 24dp、区块间距 24dp、卡片内边距 16dp。
- 标题 26～28sp、卡片名 18～20sp、正文 16sp、次要信息不低于 14sp；交互命中区至少 48×48dp。字号是设计初值，头显目视后可调整。
- 一屏一个主要动作；卡片标题/空白区打开详情，独立按钮执行“安装/打开”。有焦点、悬停、按下、禁用和正在处理状态，不只用颜色表达兼容性。
- 商店卡片圆角与 Linux 内容窗口的中央小圆角属于不同 UI 层，不能把卡片样式常量传播到 Linux renderer。

### 5.2 页面结构

```text
┌ 应用中心                                      [搜索应用…] [设置] ┐
│ 发现      │ [已验证 ▾] [全部分类 ▾]                               │
│ 已安装    │ 为你的工作空间添加应用                               │
│ 运行中    │ ┌ 图标  应用名称 ─────┐ ┌ 图标  应用名称 ─────┐       │
│ 下载与更新│ │ 两行以内的用途简介  │ │ 两行以内的用途简介  │       │
│           │ │ 已验证      [安装] │ │ 待验证      [安装] │       │
│           │ └───────────────────┘ └───────────────────┘       │
│           │       可滚动的应用列表；不做巨幅营销横幅               │
└───────────┴────────────────────────────────────────────────────┘
```

线框中的“待验证”卡片只会出现在切换到“全部应用”之后。初次进入发现默认为已验证；用户显式切换后在当前页面会话保留，下次冷启动仍回已验证。

- 左侧导航建议宽 144dp，内容区自适应；默认两列卡片，内容宽不足 560dp 时改一列，宽屏可三列。列表用惰性布局和稳定 key。
- “已安装”可作为冷启动默认页，延续现有习惯；发现页默认验证筛选与冷启动页不是同一设置。
- 底部仅在存在事务时出现紧凑状态条，例如“正在下载应用 · 38% [查看]”；进入任何页面都可看到同一事务状态。
- 设置按钮在本阶段打开收拢后的既有管理入口；Phase 6.2 替换为统一设置路由，不能留下失效齿轮或仅显示“敬请期待”。

### 5.3 发现与详情

- 卡片显示图标、应用名、最多两行简介、兼容标签和单一动作。普通卡片不显示 JVM 枚举、协议版本、pid、GPU 实现名等调试信息。
- 分类首版为全部、办公、开发、图像、影音、工具、教育与其它；对多分类组件采用稳定映射，不复制成多张重复卡片。
- 安装完成后卡片留在原位，按钮变“打开”，并显示“已安装”；不能安装后从搜索结果消失。
- 详情页在同一内容区导航，返回恢复原查询、筛选与滚动位置。上部为 80dp 图标、名称、简述和主动作，下部为描述、兼容范围、版本/来源/许可证及展开的高级信息。
- 已验证标记可点击查看具体验证版本、功能范围和已知问题；不能暗示所有功能/未来版本已验证。没有评分和下载量数据时不画虚假星级或人气数字。

### 5.4 已安装页面

- 专页显示所有有效、未隐藏的 GUI 启动入口及内置终端，支持搜索、分类、兼容状态筛选；不能直接平铺 `pacman -Q` 的库包。
- 默认卡片含图标、名称、简述、运行实例数和“打开”，次级菜单提供详情、卸载、隐藏/管理自定义项；终端和项目必需组件禁用破坏性卸载并解释原因。
- 点击打开沿用每次新 launch 的既有策略。若应用自身单实例复用，由真实窗口事件更新反馈，不制造假实例。
- 包已经安装但有效 launcher 缺失时显示“安装完成，未找到可启动入口”，给出详情/刷新/诊断入口，不能把安装按钮反复当重试。
- 用户通过终端安装/卸载、修改 `.desktop`，或 rootfs 恢复后，重新进入页面及外部事务结束时异步核验 generation；支持手动刷新，不高频扫描全 rootfs。
- 运行中保留实例/窗口列表和正常关闭入口，供 Phase 6.2 的“选择已有窗口”复用；媒体 Host 能力单独标来源，不伪装为可卸载的 pacman 应用。

### 5.5 完整页面状态

|状态|用户看到什么|可执行动作|
|---|---|---|
|首次加载|有限骨架卡片，已缓存部分可先展示|切页/返回|
|目录缺失|“应用目录暂不可用”；已安装独立可用|重试配置/查看原因|
|离线且有缓存|旧目录及更新时间；已安装可打开|本地搜索；安装时说明需网络|
|搜索无结果|显示当前查询范围|清筛选/切换全部应用|
|rootfs 未就绪|清晰的 Linux 环境准备页，说明体积/进度|按既有安装契约启动或重试|
|事务进行中|全局状态条与该应用按钮进度|查看详情；仅安全阶段可取消|
|安装失败|简短原因、恢复动作和诊断编号|重试/进入恢复；不自动启动|
|安装成功|卡片显示“打开”，已安装页同步增加入口|打开/查看详情|
|外部 pacman 占锁|“其它安装任务正在进行”|等待/刷新，不删锁|

## 6. 包事务产品契约

### 6.1 计划与确认

1. 点击安装仅创建计划。计划必须列出目标应用、依赖、完整升级范围、下载量、空间变化与峰值估计、受影响应用、需重启会话及签名要求。
2. 详细依赖列表可折叠，但“还需更新 N 个软件包”和会话中断影响必须直接可见。未知空间数据写“正在计算/未知”，不能显示 0 误导。
3. 确认时校验 txId、rootfs/db generation、planHash；任何变化返回重新确认。元数据中的包名仅用于请求求解，不作为授权 shell 文本。
4. 不允许 partial upgrade，不在背景静默 Syu。刷新后失败遵循已有 `RecoveryRequired`，阻止继续写入并保留修复入口。

### 6.2 进度与中断

- 目标状态：Resolving → AwaitingConfirmation → Downloading → Verifying → Committing → Reindexing → Completed；失败区分 Failed、Cancelled 与 RecoveryRequired。
- 事务 service 持有状态；页面退出、Activity 重建或客户端连接超时不取消提交。UI 重连按 txId 取得快照与后续事件。
- 协议变更须增加版本并显式拒绝不支持的 client/helper 组合；消息/字符串/数组有上限，requestId 与响应一致，连接在异常路径释放。
- 下载有总量时显示字节进度；验签/提交无真实百分比时显示阶段和包计数，不做匀速假进度。
- 计划前和下载安全点允许取消；正在修改包数据库/执行 hook 时不得强杀进程。取消请求若只能稍后处理，显示“将在安全阶段停止”，由服务返回最终状态。
- 网络失败重试不得重复提交；提交完成但目录重建失败显示“安装已完成，列表更新失败”，只重建目录，不再次安装。
- 同 rootfs 单写事务；终端外部锁必须尊重。UI 的检查更新不得与安装竞争刷新数据库。

### 6.3 卸载

- 从已安装页/详情发起；计划展示关联入口、反向依赖及将删除的包。一个包提供多个应用时明确列出，不能声称只删一个卡片。
- 存在相关运行窗口或依赖正在使用时，引导正常关闭；未保存确认由应用处理，不直接 TERM/KILL 来完成卸载。
- 默认保留 Linux home/配置；隐藏条目、移除自定义启动器、卸载包和清除用户数据是四个不同操作。
- 项目必需 runtime/终端/商店元数据等保护范围由模块显式策略定义；阻止破坏启动与恢复能力的事务，不能只在前端禁用按钮。

## 7. 实施顺序与每步交付

每行是一条可独立审查的工作单元；相关主机测试通过后按主题本地提交，不 push。发现前置缺口先修补并记录，不在 UI 中绕开。

|步骤|输入与工作|完成证据|
|---|---|---|
|S0 供给核验|执行 §3.2；冻结数据包与许可、字段、ARM 交集|可复现摘要、版本/hash、代表样本和明确停止线|
|S1 解析与模型|纯 JVM AppStream 子集、边界/语言/ID/图标引用、旧目录迁移|真实小夹具与恶意夹具测试通过；没有 Android/执行依赖|
|S2 合并与订阅|ARM 包快照、desktop 归属、兼容记录、generation 原子发布、搜索索引|升级/卸载/外部变化后同一快照正确；多入口不丢失|
|S3 事务缺口|扩展现有 helper/client 的详情、事件、取消、重连、恢复|故障注入覆盖；UI 不依赖终端文本和假百分比|
|S4 图标与 UI|实现发现/搜索/详情/已安装/运行中/事务状态；提取公共组件|无主线程 I/O；真实图标和简介；全部状态可查看|
|S5 全流程接线|统一动作调度；实际安装/关闭/卸载、同屏状态更新|完成普通用户全旅程；返回/换页/重建不中断事务|
|S6 Debug 与交接|真机像素、实际应用操作、异常与共存；写证据和用户命令|本节矩阵通过，未证明项清楚，Phase 8/9 获得输入|

## 8. 验证矩阵与初始预算

### 8.1 主机测试

- 解析：多语言、无名称/无图标、错误 gzip、XXE、路径穿越/符号链接、重复 ID/priority/merge、超大尺寸/描述、未知 component 类型。
- 合并：缺 ARM 包、一个组件多个包、一个包多个 desktop、用户 Hidden 覆盖、外部升级/卸载、rootfs generation 切换、验证版本漂移。
- 查询：中文/英文/包名、稳定排序、全部/已验证筛选、旧请求迟到、locale 切换、清空恢复；UI 恢复查询与滚动位置。
- 事务：计划过期、镜像失败、签名失败、空间不足、外部 lock、安全取消、hook/commit 不可强杀、连接断开后重连、安装成功但重建失败。
- 响应归属：已补 v/requestId/commit event tx 校验及断线恢复期间阻止新 plan 的并发主机
  测试；这些不替代 §8.2 的实际 PackageService 和页面生命周期验证。
- 事务身份：随机 128-bit tx 与随机源失败拒绝 plan 的主机边界已证；helper 缓存输入
  变化必须重编并核对 APK 字节，不能把仅有 AArch64 缓存校验写成源码编译证据。
- 事务所有权：app 11 项主机异步回归覆盖取消、双确认、迟到回执与 commit 成功后收尾失败；
  列表重试不重发 commit。实际长事务与 Activity 重建仍须按 §8.2 验证。
- 未知终态核实：app 回归扩至 16 项，保留原 tx、只读检查且仅匹配明确终态收敛；服务
  重启持久化、真实修复和 Android PRoot 交互仍未证，不能通过接纳其它 tx 解锁。
- 消息边界：package-manager 27 项测试覆盖正文 byte 限制、LF/UTF-8 与 get_tx 必需字段；
  已扩至 62 项，覆盖 parser 前 32 层结构、异常摘要及 v5 列表/计划/详情分页完整性。真实 libalpm
  生产输出的 2000 包 list/search 各 16 页通过；generation/epoch 漂移拒绝部分结果。
  2000 项升级和各 1000 项安装/卸载计划快照完整输出；取消后释放，未完成分页不确认。
  1000 条完整转义 desktop 路径 9 页通过，通用 reply 超限关闭而不发送部分正文；
  本地 files 缺失/特殊文件、损坏 framing 与 getter 缓存计数不符拒绝空/旧结果；
  合法空包保留，真实宿主 358 个 files 样本与新增 14 个故障/兼容案例通过。commit 64 MiB/100000 事件的客户端连接预算
  已实现，超限只查询原 tx；每条响应共享单调截止点、慢速 byte 不续期。
  最终截止点 APK 的空间阻断经保留数据换装解阻，默认 smoke 29.7 秒通过；
  多页和恢复共享总预算，连接/写入迟到结果拒绝；5 项 Android socket 实验通过，
  连接先设置剩余内核超时；外部数据库变化后重载缓存、短读锁/旧计划失效、
  拿锁后再检查与空 no-op 终态已有 35 条真实 libalpm 集成响应验证。
  服务输入普通连接 5 秒/最多 32 帧、control 一批 200 ms 共享预算已实现；
  22 项 socket 主机及 Android 原生测试、10 项生产连接集成通过，超长尾部拒绝执行。
  请求字段/转义已改为完整 v5 schema 解析，坏请求先于拿锁/清 tx 拒绝；
  65 项边界 + 4000 语料的主机/原生实验及 16 项状态保留回归通过。
  新 APK 默认安装空间失败如实保留，局部备份/恢复后的最终已装 APK smoke 14.7 秒通过。
  local desc 最小诊断 15 案已证缺失/空/身份不符、非法/重复目录可被包装为成功
  列表；已增加受锁的 framing/身份及目录-cache 对应验证，23 项结构/34 项 RPC
  与宿主 writer 通过，缺版本文件不自动补写（分册 §AE/§AF）。
  整次调用硬截止、其它 metadata 语义损坏和 ARM 扫描/锁成本仍待补，
  主机分页不替代真实 PRoot Gate。
- UI：确认页完整包名/版本清单已实现，LazyColumn 按需渲染；真实滚动/重建与小窗口目视未证。
  真实状态驱动的按钮/确认/错误；键盘和 IME 搜索，焦点顺序、长名称、大字号、小窗口及屏幕阅读标签。

### 8.2 Debug 真机与用户旅程

1. 干净 rootfs：离线浏览已供给的目录/图标，再在大陆无 VPN 网络下安装一款本轮正式选择的候选应用，验签与完整升级不关闭。
2. 默认发现只显示证据有效条目；切到全部可看到未验证项，已知不兼容/X11-only 原因明确。不能把测试配方成功自动转为精选。
3. 至少三款覆盖办公、图像/文本、工具的应用完成发现→详情→安装→已安装→打开→正常关闭→卸载；应用版本与具体验证范围写入记录。
4. 图标缺失/离线/包下载失败/空间不足/外部锁/事务中切页和 Activity 重建分别验证；已安装和发现状态最终一致。
5. 在 Linux 窗口运行且另有 PICO 窗口/高质量环境共存时搜索、滚动、安装；安装不阻塞输入或触发全局抢焦点。
6. 自动 Surface 像素只证明所采集画面；图标识别、文字对比、手柄/鼠标命中、阅读舒适度和空间最终显示由头显目视单列。

建议初始功能预算：缓存首屏 P95 ≤1s、10000 组件本地查询 P95 ≤150ms（不含 200ms 防抖）、热图标首屏 ≤500ms；事务终态到新目录可用 ≤2s。S0/S2 记录设备、数据规模、冷/热及样本数，至少五次；超过预算先定位瓶颈，不通过缩小真实数据集或隐藏内容宣布达标。Phase 9 冻结最终发布预算。

### 8.3 命令与证据交接

实施轮从仓库根的 WSL Bash 运行既有基础入口：

```bash
bash scripts/build-linux.sh
bash scripts/install-linux.sh --configuration Debug --allow-data-reset
bash scripts/smoke-device-linux.sh --configuration Debug --full --quick
```

这些命令是现有基础 Gate，**没有自动覆盖本阶段商店旅程**。实施时为 §8.1/8.2 增加对应测试/可复现操作，并在报告中给实际入口；禁止引用尚未实现的脚本当已验证。

Release 交给用户。构建环境激活后，从 `SpatialStudio/` 使用项目 wrapper 和项目 Gradle 缓存执行 `assembleRelease`；实施交接必须按当时仓库实际环境给出完整命令并确认正式 keystore。安装与静态 smoke：

```bash
bash scripts/install-linux.sh --configuration Release --allow-data-reset
bash scripts/smoke-device-linux.sh --configuration Release
```

`--allow-data-reset` 在签名冲突时会卸载重装，清除 app 数据、rootfs 和 Linux home；换装前用户应备份，换装后重新验证 rootfs/overlay。当前 Release smoke 主要断言 targetSdk/ABI、无 RuntimeProbeReceiver/DevProbeReceiver/BackgroundVideoBenchmarkService、非 DEBUGGABLE，不证明商店交互、完整发布安全或目视体验。

真机分册见 [`docs/research/device-validation-phase6.1.md`](../../research/device-validation-phase6.1.md)。
三款商店旅程与最终 Debug G3/G5 smoke 已有真机证据；头显、Release、故障注入与长事务
切页专项仍按未证明处理，不能由 APK 构建或模拟器结果替代。

## 9. 退出清单与停止线

- [x] 正式消费固定的 `archlinux-appstream-data`（主机：解析/合并/overlay 锁定）。真机图标/简介显示未证。
- [x] 默认已验证/全部应用筛选、搜索分类详情和独立已安装页面（主机 UI 已接线）。离线真机未证。
- [x] AppStream/desktop/包/实例身份在主机合并测试中不混淆；兼容默认未越级。外部变更真机未证。
- [x] 三款代表应用商店全旅程（安装→打开→关闭→卸载）和最终 Debug 完整 G3/G5 smoke 已在真机跑通。事务故障注入、头显目视未证。
- [ ] 图标/元数据资源有界，主线程无 I/O，长事务不随页面关闭而被取消。事务在 Application scope，页签/筛选/查询/详情使用 `rememberSaveable`；真实长事务切页/Activity 重建仍未专项测。
- [ ] 精选升级遵守应用共同契约，许可证/依赖成本有记录；Release 命令和目视未证明项已交接。
- [ ] 与 Phase 6.2 的设置路由、应用选择器数据、已有窗口列表接口稳定；文档与代码按主题提交。§AG/§AH 已审核并修复 StoreController 入口 OR 首项匹配；目录 48 项与指定模拟器已装 APK smoke 15.1 秒通过，§AI 已补明确窗口来源/生命周期投影与媒体拒绝清理，窗口 47 项/app 24 项、最终 smoke 15.3 秒通过；合法媒体 UI 点击仍未证。§AJ 已统一导航并保留设置返回详情/页签，app 30 项、最终 smoke 14.7 秒与 6 项键盘 UI 断言通过；§AK 已保留逐次启动结果并提供独立失败提示，runtime-supervisor 13 项/app 37 项、最终 smoke 14.8 秒与 5 项失败提示 UI 断言通过；§AL 已补已登记请求的幂等进程状态机，runtime-supervisor 20 项/app 37 项、真实 guest-init 主机 5 类序列和最终 smoke 15.2 秒通过。下一步明确连接身份与 launch 生命周期共同证据，launchId→WindowId 和真实 Activity 恢复仍未证，现有注册表不等于显示端点迁移接口。

数据源不满足要求、事务恢复不可靠或元数据驱动了任意执行时停止上线；先保留可用的已安装/运行管理，不用“完成 UI”掩盖底层阻断。
