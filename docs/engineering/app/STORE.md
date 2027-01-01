# 目录、启动与包事务

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/app/AGENTS.md)

## 分类与身份

Vim、GCC、SSH、Make 等终端命令由 rootfs/guest-base 提供，用户在终端自行管理，不作为应用中心的下载或仅包管理条目，不为其编写专门展示、分类、图标或禁用打开规则。

「全部」汇总官方可下载入口、显式注册的内置应用与 `localLaunchers`。平台内置终端归开发，列于「全部」末尾；Shared 首页无固定终端入口。未收录且未注册的有效本地 desktop 只归「其他应用」，由实际 desktop 解析启动，不借用同包其它入口的分类或审核。身份按精确 desktopId 和真实包判断，不由名称、安装方式或是否预装推断，离线保持收录身份。详见[目录模块](../../../SpatialStudio/app-catalog/AGENTS.md)。

imv 与普通图形应用一致，已安装且入口有效时允许中心“打开”，未安装时提供安装操作；卡片和详情一致，文件关联启动独立，不把文件选择对话框列为独立文件管理器。

## 列表与详情

首次默认「全部」，其余按具体分类显示，包括办公、图像、影音、工具、社交、开发、游戏。官方入口至少归属一个具体分类，「全部」不计入归属。社交位于开发上方。分类条目为带主题矢量图标的透明圆角行；仅选中项显示浅色底和深色文字/图标，用选中语义表达状态，不使用前缀箭头。

应用中心两列至五列，标题右侧“已安装”、固定 240dp 搜索框及刷新整体靠右，剩余空白放在标题后，不拉伸搜索框。

应用中心搜索框左侧“已安装”使用标准 Switch，与当前分类/搜索叠加并按真实 installed 字段过滤；状态由 Application 级 StoreController 仅在内存保存，切页与 Activity 重建保留，新 Application 默认关闭，不写偏好或 SavedState。

没有首份目录时提示联网获取应用；安装资格由目录快照决定。详情左侧独立圆形返回栏，右侧顶行图标与等高的名称/summary/分类标签、右端主操作；正文顺序为简介、非空说明、含版本的详细信息、卸载。卡片仅显示简短功能简介与操作状态，不拼验证提醒；usageInstructions 空白时标题和正文均隐藏。文本由 AppCenterServer 各款 app.json 的 display 生成，APK 文案随版本发布，生效目录可提供更新展示信息。

1.3.0 起下载入口优先解码生效目录的 Base64 PNG，内置功能保留 APK drawable，本地未知应用的 desktop Icon 由 catalog 有界查找、`StoreIconDecoder` 异步解码 JXL/PNG。

应用中心按入口及生效目录加载图标；网格按视口懒组合，图标按显示像素分档后台解码并共用缓存，Full 卡片只用真实点击及自绘反馈；只有内置应用按 APK 资源名、绘制结果和至少 512×512 像素的源尺寸验收。下载入口用 OTA 缩略图，检查是否退回通用占位图。目录制图素材保存在 AppCenterServer/icons，来源和许可见 assets/store-icons，Fit 保持比例，未知应用用通用图形。Debug open_twice 仅核验实际启动占用/重复拒绝/终态释放，不代表窗口出图。

Debug icon_audit 核验完整 installedItems、实际资源解码/绘制与本地图标消费；不得仅用资源文件存在或少数隐藏 ID 当完整列表已验证。未知本地入口不套用 APK 供给图标，使用实际 desktop 图标。

## 离线浏览与更新

管理页不提供独立下载更新标签；目录 OTA 手动检查由 Shared 和 Full 的应用中心列表顶部或设置关于页的应用中心版本行进入，按[目录更新设计](../../design/platform/APP-CENTER-OTA.md)处理检查、冷却和确认，不启动系统升级事务。

应用中心浏览和搜索离线使用本地生效目录及本地入口，首次离线展示内置和本机入口；显式检查 OTA 时核对响应正文摘要，有变化且用户确认才替换。目录检查与安装供给、包事务分别处理。下载应用沿既有来源、归档摘要和事务合同执行；网络不可达、目标不存在及 JSON/归档解析失败分别报告，不因安装失败移除卡片。目录显示版本不作安装准入，新增校验必须先取得用户明确确认。

默认使用公开 GitCode 直链。仅 Debug 编译配置 `appcenter.debug_packages` 标记的合集使用本地服务；同包入口共享标记，检查与恢复 OTA 仍保留标记合集的本地入口及版本。按[供给指南](../../guides/APP-CENTER.md)区分本地与公开来源。

## 点击与启动反馈

普通用户终端/GUI 应用只能走 `GuestAppLauncher.launchTerminal/launchApp`；共享音频前置条件由 launcher 统一保证，app/debug 调用方不得自行启动音频服务。root 命令与命名明确的 diagnostic probe 入口不属于用户应用。

StoreController 打开卡片时在 IO dispatcher 经 CatalogStore 重新解析已安装入口，失效/不可用显示错误；不得用 appId OR desktopId 首项匹配或执行未安装发现项。

StoreController.open 返回每次独立的 `Deferred<StoreLaunchResult>`，准备失败与命令结果分开；最新点击独占启动提示，不覆盖包事务状态。TimedOut 不证明 Started/存活，正常退出不证明窗口或单实例复用；调用方取消等待不能声称已取消 guest 进程。 L0 终端不依赖 keyring 成功或 GPU 供给，GUI 在 keyring/GPU 失败时明确停止。

同一 desktopId 在提交时同步占用启动资格；发现、已安装与详情共享 startingApps，完成、失败或取消后恢复按钮，收起提示或切页不解除占用。不同入口可以独立启动。

商店点击提交时同步取得 supervisor 运行时使用权，覆盖排队→目录重解析→会话/供给 →最终 launch；StoreLaunches 的完成回调释放，执行前取消也不得泄漏。内置终端作为应用中心开发分类的一项，走同一准备链与 Application 启动反馈。维护拒绝独立反馈，不排队重放。终端后的后台 GPU 供给也在使用权内检查 RUNNING，不为延迟任务重新启动已停止会话；现有窗口生命周期/正常关闭 Gate 仍独立。

首页最近文件统一经 StoreController.openGuestPath 调用 GIO 默认应用解析，遵循现有 MIME 与标准 desktop 配置；不按扩展名写死应用，不以浏览器回退替代类型识别或打开失败。文件和应用卡片共用按内容测量的单行布局，遵循[Shared 首页设计](../../design/desktop/experience/first-run.md#20-shared-space-入口与首页)。

事件反馈位于窗口底部单行覆盖层。普通启动结果显示 3.5 秒，应用专属启动提示显示 5 秒，首页和应用中心从点击计时，文件打开从解析出处理器计时，包事务普通终态显示 4.5 秒。安装和卸载单击执行，取消及恢复操作保留可达。展示计时与后台任务独立，旧请求的计时只清理自己的提示。

## 安装、取消与卸载

下载按[制品检查规则](../../guides/ARTIFACT-VALIDATION.md)检查完整归档和分卷，不把目录版本当作安装条件。安装前置要求按[最低版本设计](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md)处理。

下载应用安装目标由 本次选定的目录及 APK 注册策略给出主包与共享入口包；共享入口包受卸载保护，应用删除不删除全局 NoDisplay 规则。

`StoreTransactions` 持有异步事务状态并按本次 requestToken 忽略迟到回调；安装与卸载成功准备后直接提交，不提供二次确认；包/窗口保护与服务事务所有权不得绕过。提交前取消必须通知服务，解析期取消保留所有权到计划返回。计划准备完成后先下载实际所需的标准包，下载取消由下载任务退出后释放计划；释放失败保留计划供重试。只有通过下载/校验后才标记提交，标记与取消请求原子竞争。

commit 取消回执不替代最终终态；成功后列表更新失败单列 Completed+reindexFailed，只重试恢复/索引，不得重发 commit。

应用中心只提供固定包服务的普通卸载，不实现清除应用数据、重置或卸载后额外删除 HOME 目录；已取消的数据清理策略不得重新进入配方、生成配置、产品 UI 或 Debug 操作入口。

## 冲突与恢复

包事务 7002 进入 StoreTransactions 持有的锁修复确认，只有用户确认才调用固定 repair_lock；进行中阻止重复操作，安装确认后尝试修复数据库并重新计划一次，非安装操作成功仅报告释放，不自动重发 commit。取消不改锁，安装修复失败不循环，后端仍保护实际占用及 7006 恢复态。

未知提交保留原 tx，RecoveryRequired 的检查只读 get_tx，不启动/重启 service；只有匹配原 tx 的非 busy 明确终态可收敛。无原 tx、异 tx、仍 busy 或修复态继续阻止新 plan。

应用中心失败按阶段提供重试、重连、重新计划、重下载、重试收尾与刷新列表，不统一弹修复。提交前 7001 可重新准备，未知提交只查原 tx；7007 已安装收尾失败只调用原 tx 收尾 RPC，7009 显示冲突而非空间。重下载前明确确认只清本次失败下载及其私有分卷；失败及收尾/刷新警告持久到处理或关闭，普通成功/取消沿原计时。Completed+reindexFailed 的刷新按钮不能放在 inFlight 条件内；退出/重试继续按 request 所有权处理，不删除用户数据或重建数据库。

## Debug 供给与入口

Debug 本地来源由 validated TOML 生成 assets，仅放行回环 HTTP；Release 不含测试来源/候选安装。StoreController 把生效目录转换为纯目录模型，下载与事务由 Application scope 持有；卸载不依赖服务在线，运行中应用先关闭窗口。Debug Provider 的 app_center_* 仅驱动这些实际入口，不另写测试包事务。

Debug 直链测试的 CA/XML 资源由公开本地证书生成，只信任配置的精确 HTTPS 下载域；Release 不合并该资源或 testing 配置。安装包从 artifact HTTPS 链接直接下载，目录服务不代理。

Debug app_center_* 可显式选择 APK candidate-apps.json 中的应用入口，仍调用实际 StoreController；分类/许可证来自本地策略，summary、description、version 和 usageInstructions 与实际目录快照一起输出供设备核对。

Debug `app_center_update`只更新精确匹配的已安装官方入口，经过 StoreController 原有单应用供给、计划、提交及恢复流程，不执行全系统升级；`app_center_install`对已安装入口明确报错，不能无事务等待终态。两者不证明应用功能通过，也不作为 Release IPC。
