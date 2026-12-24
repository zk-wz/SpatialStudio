# Full截图与独立贴图实施Plan

[首页、导航与工具](README.md)

依据[空间Shell截图设计](../../design/desktop/shell/presentation.md#full-screenshot)、[现有截图使用约定](../../guides/desktop/DEVICE-APPS.md#截图编辑与空间贴图)及P6-021。用户要求Full支持F1截图及悬浮；静态确认Shared已有WindowScreenshot与独立贴图，Full只实现图片窗口呈现，未接截图编辑或全局贴图快捷键。本轮直接补齐，不新增Stage、Guest会话或额外的交付批次。

1. 为WindowScreenshot接入可注入的已提交内容抓帧，保留原Shared PixelCopy路径与原尺寸/PNG/数量检查；Full Linux读取当前内容Surface并按已提交viewport裁切，Host读取原GPU输出。只有用户显式截图/导出才读回，不改变生产显示路线。
2. Full每个实际窗口拥有一份截图呈现端点，截图状态驱动原ModelPanel模态附件，编辑、尺寸、控制栏、提示和保存复用既有业务。Full编辑器及弹层使用附件局部像素，源窗输入释放并隔离；真实焦点切换、尺寸变化及退役遵守原取消/保稿规则，截图期间持有原驻留保护。
3. 物理键及附件键盘经统一快捷键入口，F1/F3/Shift+F3共用既有按压所有权及录入隔离；贴图按原HOST_IMAGE路由创建，复制/保存复用原导出事务，25%～100%滚轮/双指缩放复用原限制。独立贴图保留稳定ID和原缓存所有权，不随源关闭。
4. 完成Debug组装、窗口规格源码编译、模块边界、样式/放置源码/TODO/差异静态检查与保留数据仅安装。没有本轮Agent测试授权，不执行单元测试、启动、输入注入、截图或设备运行检查，Release不在范围。

资料与边界：BOM仍为SpatialStudio/gradle/libs.versions.toml中的6.1.9，项目未提供.pico-env.json，不查询未对齐知识图谱。官方[中文llms入口](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)于2026-11-17直接HTTPS读取，语料分组已为6.2，不能视为项目已升级；实际AttachmentPanel合同核对[6.1.9 SpatialView](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-spatial-view.html)，Surface抓帧核对[Android PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)。复用既有Full输出/窗口呈现机制，不把单窗抓帧写成完整光学合成证据。

交付状态：2026-11-18已完成实现；Debug组装、窗口规格源码编译及模块边界317任务通过，定向样式0错误/0警告、放置源码0违规、244项TODO与差异静态通过；已保留数据仅安装，未启动应用或执行任何运行测试。APK为100034222字节，SHA-256为7b2a1e6fe055a2521243deb478775b2daad56fba9916dae70830c77896e4a3e5。运行未验证，见[交付记录](../../evidence/tools/pin.md#full截图与独立贴图静态交付)。待用户手测：Linux/文件管理器/播放器各聚焦F1，吸附与拖框正确；工具栏/尺寸/气泡位置、文字/画笔/撤销、复制与保存可用；F3贴图、剪贴板贴图及Shift+F3；贴图缩放/复制/保存/Esc和关闭源窗后的独立寿命；切窗/缩放/Back取消不误关源窗，重进截图及Shared原行为保持。达到这些证据才更新P6-021运行验收。

## 新建贴图默认置顶

2026-11-18用户要求F3贴图默认置顶。按[有效设计](../../design/desktop/shell/presentation.md#full-screenshot)，在共用openScreenshotPin注册稳定WindowId后、打开任何呈现前，以原WindowMetadata事务写入ShellWindowOptions.pinned=true；截图导出与剪贴板F3共用，Full首个ModelWindow直接读取默认属性。只创建时写入，取消置顶后恢复/模式切换不重复覆盖，仍复用公共层序/羽化/命中与置顶按钮，不引入按图片类型的持续特判或新增校验。Debug组装/模块边界和静态检查后保留数据仅安装，运行待用户手测：新建贴图置顶按钮已选中、切换普通窗后仍遵循置顶规则、取消置顶后恢复/重进Full保持取消。

## 复制提示尺寸与位置修订

2026-11-18用户报告Full“图片已复制”提示特别大且位置错误。静态确认截图结束后的独立提示使用固定0.4米宽和BOTTOM窗外定位，导致文字测量结果整体放大、源窗底外偏移；Shared原提示按自然像素和窗内16dp定位。修复Full端点为原ModelPanel的widthM=null及Bottom/BottomCenter内锚点，偏移-16dp，并消费源窗实际内容密度，保留自然文字测量及1800ms寿命。官方[6.1.9对齐合同](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment-content-alignment/index.html)及现有WorkspaceSnackbar同一定位机制复用；不更改Shared或新增校验。原故障未自行复现，实际大小/位置待用户复验。

本次补充交付：2026-11-18 Debug组装及模块边界315任务、样式0错误/0警告、放置0违规、244项TODO与差异静态通过，已保留数据仅安装；未启动或运行测试，默认置顶及原提示故障均待用户手测，见[交付证据](../../evidence/tools/pin.md#full贴图默认置顶与复制提示修订)。

## 截图导出贴图初始放到源窗右侧

2026-11-18用户要求触发截图并点“悬浮”后出现在源应用右边，避免压住主窗口。按[设计](../../design/desktop/shell/presentation.md#full-screenshot)，编辑器PIN导出传稳定source WindowId，共用openScreenshotPin在Full向原呈现端点取得一次初始位置记忆；源ModelWindow用当前实际宽度、内容栅格像素/物理比、新窗归一化宽度及32dp间距计算局部X偏移，再沿原ShellPose组合计算中心位置与scale，保留Stage reference；朝向按下节最新修订复用普通新窗规则。记忆在新窗首次创建前写入，不新建位姿driver、附件绑定或后续跟随。非编辑剪贴板F3与Shared原定位保持，默认置顶与PNG/尺寸/数量检查保持，无新增校验。

实施/验证：完善窗口呈现接口、源几何推导及创建链，Debug组装/窗口规格源码/模块边界和放置/TODO/差异静态检查后保留数据仅安装；没有Agent测试授权，不运行单测、应用或设备实验。复用已有完整姿态组合及[6.1.9 rotateVector](https://developer.picoxr.com/spatial-api/6.1.9/spatialfoundation/foundation/com.pico.spatial.core.math/-quat/rotate-vector.html)，不升级SDK；[既有初始位置证据](../../research/workspace/full-stage-initial-placement.md)没有覆盖本次相邻放置。待用户手测：窄/宽截图悬浮均在源右侧且不重叠，源旋转/缩放后仍按局部右边；首帧无正前方跳位、贴图置顶保持、源移动/关闭不带动贴图，普通剪贴板F3和Shared原行为保持。

右侧初始位置交付：Debug/窗口规格源码/模块边界317任务、放置0违规及244项TODO/差异静态通过，已保留数据仅安装，无启动或运行测试；实际首帧与旋转/缩放源窗待用户复验，见[记录](../../evidence/tools/pin.md#full截图贴图源窗右侧初始位置静态交付)。

## 右侧贴图朝向改用普通新窗规则

2026-11-18用户确认上轮右侧位置正确，并纠正不得继承源应用朝向。中心位置、宽度比例、原32dp间距与scale计算保持，仅旋转改调用scene.spatialFacing，以贴图实际中心和当前观察者为输入，复用普通placeAt所用ModelSpatialDrag.facing及原fallback规则；不直接复制源窗旋转，也不使用纯yaw或持续朝头跟随。有效设计同步，不新增校验。Debug组装/模块边界和源码/TODO静态后保留数据仅安装，实际右侧位置、朝向与间距待用户复验。

朝向修订交付：Debug/模块边界315任务、放置0违规及244项TODO/差异静态通过，已保留数据仅安装；未启动或运行测试，用户已确认旧右侧位置，新朝向与间距观感待手动复验，见[记录](../../evidence/tools/pin.md#full右侧截图贴图普通新窗朝向修订)。

## 框选后操作栏与截图本体选中

2026-11-18用户补充框选完成、操作栏显示时也出现本体无法点击选中，并非只在保存窗口。实施遵循[截图正文设计](../../design/desktop/shell/presentation.md#full-screenshot)和[公共修订Plan](../desktop/FULL-MODAL-OWNER-FOCUS-PLAN.md#截图画框后操作栏出现时的本体选中)：主截图面声明本体输入替代，共用源窗原正文命中，移除截图面自己的竞争碰撞；鼠标/空间输入在同owner内交付当前已提交的截图栅格，操作栏保留局部命中，深层保存模态保持仅选中。恢复/取消/退役不保留旧编辑目标，不触及Guest正文、数据或其它校验。Debug/规格源码编译与模块边界、文档静态后仅安装，不运行测试；待用户复验框选/编辑/操作栏显示、切窗后点截图正文、标注/拖框、保存/取消及结束截图后原内容恢复。

本体选中修订交付：Debug/规格源码编译与模块边界317任务、244项TODO及差异静态通过，保留数据仅安装成功；未运行单测或设备测试，框选完成后点本体选中待用户复验，见[记录](../../evidence/tools/pin.md#full截图框选后本体选中修订)。

## Full无选中窗口的全局贴图快捷键

2026-11-18用户实测剪贴板有图片时，鼠标最近点击空白/无窗口选中则F3不出贴图，并认为F1框选后的无响应同源。事实是用户操作与结果，原生事件是否已到Activity尚无Agent动态证据。静态确认Stage接收View仅在选中Linux窗时申请焦点，且已有全局ScreenshotShortcutKeys未提供编辑稿导出回调，局部编辑仍按focused查找；本轮修复接收与命令所有权两层，不能只补focused为空的业务分支。

按[有效设计](../../design/desktop/shell/presentation.md#full-screenshot)：原Stage非编辑键接收端在无编辑/无选中业务窗时可持有焦点；指针Up/Cancel及窗口真实获焦后同步，真实编辑器/截图文字/快捷键录入保留焦点，生命周期退出退役。统一快捷键先处理贴图/关闭全部，贴图使用当前截图稿或最近实际编辑稿，没稿时才原剪贴板贴图；最近操作只存稳定WindowId，不复制图像/文本，源取消/退役时核对真实编辑器。保留F1源检查、配置与长按/Up所有权，不引入系统外拦截或新权限。

实施顺序：记录反馈；完善接收端与终态焦点交接；为WindowScreenshot复用导出入口并登记实际编辑/点击所有者，接入工作区全局pin回调；静态核对Editor和录入隔离、重复投递与取消路径；Debug/规格源码编译、模块边界和TODO/差异检查后保留数据仅安装。未获Agent测试授权，不运行主机/设备测试、启动或输入注入。用户手测：有剪贴板图片→点空白→F3；F1框选→不重选源窗→F3；切到另一窗/点空白后稿件来源确定；Shift+F3、自定义快捷键、长按与释放不连开；Host文字/截图文字和普通Guest输入不受抢焦点影响。原故障待复验。

键盘入口补充：View焦点恢复在指针终态分发后投递一次到现有主线程队列，让本次点击的编辑会话先建立；不以定时器反复抢焦点。Android View与窗口焦点分别核对，原截图失焦清理的重复调用去除，实际终态语义保持。

全局F3交付：最终Debug组装、窗口规格源码编译及模块边界317任务、定向样式0错误/0警告、244项TODO与差异静态通过，已保留数据仅安装；未启动应用或执行单元/设备测试。空白F3及原截图无响应均待用户复验，见[交付](../../evidence/tools/pin.md#full空白点击后f3与截图稿全局路由修订)。

## 关闭截图后恢复源窗焦点

用户反馈 Full 按 F1 打开并关闭截图后，直接再按 F1 无响应，观察到焦点没有回到源窗。源码可确认取消只清编辑状态，截图模态等待 Compose 退役，没有在关闭事务中交接焦点。实际原生焦点回调顺序待头显复验。

按[截图设计](../../design/desktop/shell/presentation.md#full-screenshot)，由共同结束入口通知 Full 同步退役当前截图附件及子附件，再沿工作区现有焦点路由归还源窗。退役只处理当前呈现实例，编辑画面以截图代际区分连续打开。用户取消与复制/保存完成走交接，贴图保留新窗焦点，切窗触发的清理和生命周期退役只清理本次会话。保存取消继续保留编辑稿，已有键盘去重和截图准入检查保持。

静态检查、Debug 构建与保留数据仅安装后，由用户复验 F1 打开后用 Esc、鼠标取消或 Back 关闭并直接再次按 F1。还需检查框选前后、保存取消、关闭已失焦的旧稿及 F3 贴图后的焦点。

实现与交付已完成，Debug、规格源码编译、模块边界、定向样式和 TODO 静态检查通过，已保留数据仅安装。运行结果待用户复验。见[交付记录](../../evidence/tools/pin.md#full关闭截图后恢复源窗焦点)。


## 框选后直接按 F3 与贴图接缝对齐

用户复验确认 Full 中 F1 后拖动框选，F3 每次都要额外点一下才响应。另报告贴图相对主窗偏后，接缝不齐。静态检查发现截图正文是独立 SDK 附件原生窗口，触摸流由截图 FrameLayout 自行消费，现有 Stage 焦点申请和 Compose 预览不能保证该原生树有键盘接收者。贴图原先改了朝向却保留按源窗横轴算出的中心，倾角会把内侧边缘推离接缝。

按[截图设计](../../design/desktop/shell/presentation.md#full-screenshot)实现。截图根在所属原生窗获得焦点时承担非编辑键盘接收，框选松手沿同一焦点交接，继续用场景分发和原按键去重。接缝由源右边缘中点沿源窗横轴留 32dp，采用贴图实际半宽及普通新窗旋转后的横轴回推中心。新窗首帧位置和独立寿命沿现有路径。

完成 Debug、规格源码编译、模块边界和样式/放置/TODO 静态检查后仅安装。由用户手测 F1 拖框松手后直接按 F3、不同旋转和距离下的主窗接缝、截图文字编辑及取消后重新按 F1。

Debug、窗口规格源码编译、模块边界、定向样式、放置和 TODO 静态检查通过，已保留数据仅安装。原操作及头显接缝待复验。见[交付记录](../../evidence/tools/pin.md#full框选后f3与贴图接缝修订)。

## 两种空间的贴图等比放大与固定分辨率

2026-11-18 用户报告 Shared 和 Full 的独立贴图随外框单轴拉伸产生大片空白，要求窗口能复用比例锁定以及互斥的分辨率属性，内容所有者可更新比例。按[窗口等比放大与渲染分辨率设计](../../design/desktop/shell/presentation.md#window-aspect-and-render-resolution)，先以稳定窗口元数据注册属性，再接入 Shared 的原生等比限制及对应透明框、Full 的拖角与布局目标、Host 渲染像素和空间尺寸换算，最后检查恢复和初始摆放。贴图采用原图比例及固定分辨率。

查阅 PICO 官方中文窗口尺寸指南和项目 BOM 6.1.9 的 WindowContainer、ContainerResizeRestriction、WindowContainerParamsUpdater 接口。Shared 外框由系统合成，应用决定使用的内容源像素。Full 可分别控制目标像素和物理大小。完成静态检查、Debug 构建和仅安装后，由用户在两种模式复验宽图、高图的外部拖角、常规窗口回归及固定原图观感。

交付状态：Shared 使用原生等比限制和独立内容视口，固定模式保持贴图的原始 View 布局像素及位图，系统将其合成到新尺寸。Full 将窗口比例传入拖缩及布局，用受附件上限约束的固定栅格显示贴图，再由真实帧完成物理尺寸提交。最终 Debug 组装、模块边界、规格源码编译、差异及 TODO 静态通过，已保留数据仅安装。运行待用户手测，见[交付记录](../../evidence/tools/pin.md#shared-与-full-贴图等比放大及固定分辨率)。

