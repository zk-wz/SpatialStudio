# SpatialDesktop 功能路线图

> 规划版本：2026-10-04 功能规划；目标：PICO Swan / Android 16 API 36 / arm64-only。
> 当前已知目标固件：PICO OS 6.2.0；工程冻结 SDK 版本由项目版本清单管理。
> 唯一 Android 工程：`SpatialStudio/`；独立分发项目：`AppCenterServer/`。

## 1. 本轮决策与任务入口

优先完成可靠的安装管理、运行、输入和恢复，再逐款提供经过审核的应用。
本文只定义功能和验证范围。

- 客户端阶段唯一 TODO：[phases/](phases/)，条目有稳定 ID、状态、依赖、验收、日期附注与证据。
- 服务器独立设计：[AppCenterServer/docs/plan.md](../../AppCenterServer/docs/plan.md)。
- 服务器唯一 TODO：[AppCenterServer/docs/TODO.md](../../AppCenterServer/docs/TODO.md)。
- 当前工作与下一项：[progress.md](progress.md)；维护格式：[todo-format.md](todo-format.md)。

## 2. 产品与首个功能闭环

AVF在当前固件与不修改可信启动链的条件下，暂不作为替代PRoot运行自定义Arch Linux的产品路线；能力和签名阻断见[AVF可行性结论](../research/device-validation-phase6.md#avf可行性结论)。

在单 APK 内运行独立 Arch Linux ARM/PRoot/Smithay。Android/PICO 负责空间窗口、输入与
最终显示，Linux 应用负责文档与用户空间；每个真实顶层窗口进入统一空间窗口模型。
不启动完整桌面、systemd/Xorg，不为每个应用或窗口启动另一套 Linux 会话。

当前本地部署持续运行两个独立进程：目录服务只发签名元数据/HTTPS直链，安装包由本地
Python HTTPS文件服务提供。客户端直接请求链接，目录服务器不保存、代理或转发包。
管理员确认指定版本及有效适配后完成本地应用收录；远端存储在用户安排时独立接入。

GitCode Release当前只作为开发机恢复安装包的公共来源，直链/大小/hash清单和恢复脚本随Git分发，大包和本机私钥不入Git。脚本生成本机信任和只含内网文件origin的签名目录；客户端仍查询本地目录并下载本地HTTPS合集，不将公开GitCode链接作为当前运行来源。远程目录、正式公网客户端来源及Android Release供给属于后续范围，开发恢复不触发这些部署。

首款应用闭环：取得可信目录→以应用ID+版本请求唯一合集直链→完整下载/校验/安全解包→
绑定固定file仓库→libalpm准备完整升级/安装计划→本地复核/验签提交→按APK本地策略
启动→代表性功能→正常关闭→卸载。当前channel为testing，应用审核状态由客户端validation
管理；已确认版本在同一服务收录。Android Release来源与正式签名在APK发布任务维护。
终端是APK内置离线应用，不进入下载安装目录，foot/terminfo受保护；额外应用逐款审核。

本地供给完整审查base/overlay/全部依赖desktop（含软链接），记录官方/内置、辅助隐藏、上游隐藏及未收录本地应用；未匹配入口作为本地应用归其他应用。签名共享入口包只隐藏明确辅助/重复入口，官方/内置主入口配APK图标；本地应用使用实际desktop图标或通用图形，用户覆盖保持可发现。
当前schema v4按应用ID与版本返回唯一完整依赖tar.gz直链，客户端校验并本地解包后安装；
包与 DB 签名保留，安装/启动/卸载与说明固定在客户端。目录和文件使用独立origin，按配置走USB reverse或LAN；
本地 CA 仅 Debug 指定下载域受信，guest 只读已校验 file 缓存。APK 注册表由版本选择列表
生成并固定身份/版本/profile，LibreOffice 三入口共包。切版须重启当前会话。
SpatialStudio主窗口为管理页，包含首页、应用中心、窗口管理、下载更新、高级，设置位于最右；高级页介绍PRoot架构、编号能力与限制、Guest root操作及联系渠道，未配置的邮箱和仓库链接显示占位文字；
顶部为透明黑色加粗文字标签，以细下划线标明选中；主窗口所有可滚动内容区与导航共用位置滑块样式，滚动时显示、停止后淡出，内容未溢出时隐藏。
官方应用列表由APK编译清单固定展示，浏览和刷新不访问服务器；用户自装应用动态扫描。点击安装后才请求并验证签名供给，连接失败保留卡片并显示服务连接失败，签名和版本校验仍为实际下载安装前提。

内置Host播放器保持独立GPU视频路径，通过SpatialActivityDelegate承载Spatial UI；文件浏览和画面/字幕/声音设置共用一个固定360×400dp官方SpatialPopup，锚定底栏上方12dp并始终向物理右侧外凸24dp；初始与播放使用同一几何，缩放只重算位置。默认隐藏点文件，绝对定位进度条支持空白起拖和越界保持，深色半透明底栏自身仅定义上方圆角，整体按共享内容边界和小圆角裁切，无源时常驻、播放时渐隐；浮窗使用同一色系，内容可滚动。控制协议v3携带解码、字幕开关与音频偏移，解码切换由同一owner线程停旧建新并恢复会话；实际解码指标、Android纹理帧和头显合成分别验收，见P6-020。

应用中心仅为管理页的子模块：左侧搜索与全部/办公/图像/影音/工具/社交/开发/其他应用，右侧应用卡片。“全部”汇总应用中心所有官方可下载入口及显式注册的内置应用（含SpatialStudio播放器）；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，不计入“全部”。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。

全部列表优先Thunar文件管理器、Firefox浏览器，QQ、Moonlight、VNC等低频/进阶应用后置；imv与普通GUI应用一致，允许中心直接打开并保留文件关联与窗口身份。Vim、GCC、SSH、Make等终端命令由rootfs/guest-base提供，用户在终端自行管理，不作为应用中心的下载或仅包管理条目；不为其编写专门展示、分类、图标或禁用打开规则。未被官方供给收录的有效本地desktop入口统一归“其他应用”，由实际desktop解析启动，不借用同包其它入口的分类或审核。

分类导航默认全部，透明小圆角条目配主题图标；选中项使用浅色背景及深色文字/图标。
未收录本机入口独立归其他应用，内部审核状态不作为用户筛选。窗口管理列出全部活跃应用窗口，
关闭走既有正常关闭意图，强退仍需确认。下载更新为OTA占位“待解锁”。
设置采用左右两栏：左侧按常规/文件/关于显示分组标题与语言/文字大小/键盘/本机文件访问/应用版本，
右侧显示选中项。文字大小默认中；大150%、中125%、小100%纵向各占一行，
重启按钮单独置于下方，说明整体缩放范围、生效与保存条件。
键盘设置允许显示或隐藏点击Linux应用时的软键盘入口，缺省隐藏；偏好持久保存并即时对现有、新建与重建窗口生效，关闭仍保留系统IME输入连接、中文组合、选区和光标锚点，不修改系统键盘配置。PICO图标与物理键盘候选的最终显示需头显独立验收。
文件访问显示功能、系统授权状态，已授权后逐行标注共享存储、设备文件系统和外接存储入口
的路径及用途；应用版本分别显示SpatialStudio主程序与clientVersion配置版本。
管理页卡片和按钮采用半透明中性/浅色圆角风格。详情左侧独立圆形返回，右侧顶行图标、
名称/简短描述/分类与主操作；下方依次简介、非空使用说明、含版本的详细信息、卸载。
卸载直接执行libalpm保护事务，完成后留在详情；安装保留确认。事件提示位于底部单行覆盖层，
启动结果3.5秒、事务终态4.5秒自动隐藏，必要确认/恢复操作保持可达。
启动忙碌和静态图标保持，安装事务确认/取消在管理页各标签都可操作。
管理页文案通过独立Android资源Context与app.language偏好切换中文/英文，缺省所有zh脚本和地区中文，其余英文；用户选择持久化，可恢复跟随系统，切换不关闭Linux窗口。应用中心固定展示文案按稳定desktopId与语言维护；Linux GUI/终端每次启动独立读取Android系统语言，按需生成glibc UTF-8 locale并传递LANG/LANGUAGE/LC_MESSAGES，子进程继承；运行中应用需重新打开，应用自身翻译包及其保存的语言偏好仍决定实际界面。

Linux界面设置为小100%/中125%/大150%，兼容值EXTRA_LARGE读取为大；
文字、图标、按钮、侧栏及自然窗口按统一倍率呈现。普通启动快照
由同UID Wayland peer消费，逻辑geometry与Host物理像素显式转换；使用足够密度的client
buffer，popup、输入与IME锚点复用同一变换。支持分数缩放的client通过wp_fractional_scale_v1及既有viewporter消费真实窗口倍率，避免把125%/150%固定渲染为整数200%；旧client继续使用整数高密度buffer，不修改其兼容路径。首窗外沿上限以小档880×600dp为基准，中125%为1100×750dp，大150%为1320×900dp。
Host按运行时Spatial density传递小档内容预算及单侧透明frame；Wayland先按窗口倍率
放大外沿上限，再扣除固定frame，保持各档可用逻辑布局空间。管理主窗口仍为880×600dp；
之后仍允许手动放大，不把首窗上限当永久max；应用最小尺寸和固定窗口优先，异常超限可观测。
不修改用户HOME、文档格式、Android密度、系统IME或PICO外框，不按应用名拉伸旧bitmap。
文字大小页面提供独立重启按钮：保存成功且用户确认所有工作已保存后，在既有包/运行时维护互斥内
允许结束活跃Linux窗口及后台任务，确认会话退出并清理所有内容窗口后重建主窗口。
普通停止要求空窗口，正常关闭保留保存等待；重启保留rootfs/home，
不自动重开应用，失败需重新确认。偏好读取规则见[应用管理设计](../research/application-management-and-terminal.md)。
预取仍在确认前，下载取消/空间准入/完整中断恢复和逐款完整审核仍开放。

功能 MVP 包含受控安装/卸载/更新、本地策略启动、多个真实窗口、保存/文件访问、键鼠/IME、
剪贴板/音频与会话恢复。目录只正式提供本项目审核的版本；包库不作为全部 GUI 应用列表。
手动添加与高级终端可保留，但未审程序不提升为普通商店应用；yay/AUR 不进入正式供给。

本机文件访问覆盖普通 Android 文件管理器的直接路径权限范围，不限 Download。
Linux `/mnt/android` 映射 Android 根目录，`/mnt/shared` 指向本机主共享存储；Linux 自身
rootfs/home 保持独立。设置提供“所有文件访问”系统授权入口，授权状态从系统读取，
不复制或同步文件，不以 guest 假 root 绕过 DAC/SELinux。拒绝授权仍可使用 Linux 私有文件；
受限目录返回实际权限错误，系统只读目录不承诺写入，USB/SAF-only provider 需分别验证。
所有 guest 共享 APK 的真实 UID 和文件访问权限，该映射不是应用间的沙箱。

Chromium应用中心入口显式使用`--no-sandbox`，当前固件未编译user/PID namespace。浏览器内部隔离关闭，Guest共享SpatialStudio宿主UID和授权文件范围，Android应用隔离仍有效；此配置由管理员接受，适用范围仅为Chromium。正常启动、GPU、网页媒体及全屏以最终Debug实机结果判断；其他应用的保护合同分别维护。

Firefox157.0-2按用户接受配置仅在专属入口关闭内容、RDD、Utility、Socket及GMP内部沙箱，保留Android宿主隔离、共享内存封印和接收检查；该产品降级不授予真实namespace能力，网页可用性、视频实际解码类型与安全/GPU范围独立验证，见[Firefox配置](../research/device-validation-phase6.md#firefox关闭内部沙箱配置与视频解码验证)。

共享图像解码隔离由P6-017维护：宿主缺少user/PID namespace时，不能用PRoot假成功或直接执行替代原隔离。采用新后端前须明确文件及元数据、网络/IPC、进程信号、继承FD和封印保护，验证原过滤器在PRoot内保持真实拒绝，模拟前检查应用原始过滤规则，不能从陷阱标记猜来源；原namespace路线在当前固件标受限并结束该范围尝试。已实施的Android隔离PNG/SVG候选仅维护明确合同及自身缺陷，不自动扩展格式或隔离架构，不增加Linux会话，不继承普通Guest文件权限。当前共享实现与保护证据见[隔离证据](../research/device-validation-phase6.md#公共图像隔离实现与验证)。
依据为 2026-10-05 核对的 [Android 所有文件访问](https://developer.android.com/training/data-storage/manage-all-files)、
[权限设置 Intent](https://developer.android.com/reference/android/provider/Settings#ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
与 [PRoot 路径映射](https://proot-me.github.io/)；冻结 Termux PRoot commit 见版本清单。
产品 UID 的 Debug Gate 已验证授权/撤销、system/etc 可读及 data/system 拒绝、跨三个共享
目录的双向读写/编辑/复制/移动/删除、绝对存储软链接和重启保留；文件管理器头显交互、
外接卷和 Release 仍需分别验收，范围见 [Phase 6 真机证据](../research/device-validation-phase6.md)。
撤销广泛访问不等于取消 APK 自身的文件权限；任务归 P6-005。

首批应用：foot、Mousepad、Thunar、GIMP、LibreOffice Writer/Calc/Impress、mpv、imv、
Chromium、Evince、Geany、File Roller。其它常用应用逐款排队；Blender因已证平台级GPU恢复风险从应用中心下架，不进入官方可下载入口或本地应用列表，只保留有明确风险提示的命令行安装、卸载和启动方法，等待Turnip/KGSL/固件或PICO平台修复后重新审核。应用可用性由管理员确认具体版本；自动设备矩阵、性能和正式Release发布Gate分别维护。首批功能可先交付，完整阶段及发布Gate不能因此自动标完成。

## 3. 已完成底座与真实限制

事实权威：[真机验证索引](../research/device-validation.md) 和对应分册。各通过结论只适用于已验证的版本、固件和范围；新版本及新来源须实际验收。

|范围|已验证|尚未证明或限制|
|---|---|---|
|Phase 1～3|独立工程/日志、PRoot/rootfs、Wayland 到 Host 真实出图基线完成|新版本功能仍须回归，L0 只作诊断|
|Phase 4|G3-A Vulkan 与 G3-B Zink 正确性在 L1 通过；Mesa 26.2.2 已有 Debug 回归|G4=L2 在该设备固件链路闭死，不能包装零拷贝；60fps 性能未闭合|
|Phase 5|G5 Debug 多窗口/父子/popup/关闭基线完成|Release、干净多窗性能与最终头显仍有待验项|
|现有包管理|libalpm helper/IPC v5 分页、事务保护与大量主机回归已实现|新固定来源正常事务及ARM7002/7003已证；写入中断、重启持久化与完整恢复未闭合|
|现有应用|十下载入口及内置foot获管理员确认，Firefox完成本地收录|自动功能矩阵、GPU/安全/性能及APK Release按范围独立待验|
|运行时维护|lease、v7 供给保护、子树回执、rev-8 配方有主机/宿主验证|真实ARM正常rev8供给已证；原始keyring再升级、异常监管者/保存退出尚未证|
|最新设备安装|最新Debug直链版已装，基础smoke通过，本轮未清数据；数据保留|完整矩阵和手动反馈待验|
|新分发服务器|只发签名直链的本地目录与独立HTTPS文件服务、单应用完整依赖tar.gz直链及Debug真机安装管理|完整切版/元数据恢复及故障矩阵待验；远端存储/目录为按需扩展|

## 4. 架构与不可退回的约定

|模块|责任|
|---|---|
|app-shell|调用已有操作入口、持有用户任务/确认，不执行 shell/包事务|
|app-catalog|APK固定官方应用列表及已安装desktop/包关系；用户自装入口动态扫描，安装时才请求签名供给|
|package-manager / guest PackageService|libalpm 求解/下载/验签/提交/卸载，tx/锁/恢复，版本化 IPC|
|runtime-supervisor / rootfs-manager|单会话、结构化启动、供给使用权、原子基线安装/恢复|
|spatial-window-host|PICO 容器与 Surface/input 生命周期；稳定 WindowId 与 generation|
|wayland-core / window-model|真实 toplevel/parent/popup 模型、合成与窗口语义|
|buffer-bridge / host-renderer|L1 实际路径、格式/fence/damage/节流/错误可观测|
|input-bridge|键鼠、焦点、IME、剪贴板及坐标变换|
|codec-bridge|带peer UID及预算校验的Host MediaCodec硬解协议；Guest后端消费实际YUV输出，不负责窗口和软件解码|
|xwayland-bridge|可选具体 X11 应用兼容，不污染 Wayland 主线|
|diagnostics|限量脱敏日志、能力/版本/错误码与诊断|
|AppCenterServer|离线签名直链发布、只读目录、元数据保留/撤回；独立HTTPS文件进程承担本地包供给|

Linux Vulkan 使用 Turnip KGSL，OpenGL 使用 Zink→Turnip；Host 使用 vendor GPU 输出 PICO
Surface。实际 L1 GPU copy 不能写零拷贝，软件 renderer 不能静默通过 GPU Gate。Mesa 补丁
只经 upstream 补丁通道，变更资产 revision 并回归。默认 Linux buffer 为 1920×1080，
窗口尊重应用自然尺寸、固定窗和自由 resize；所有内容消费者落实中央透明 frame/小圆角。真实root首个空提交可显示无文字旋转占位，真实首帧按Surface端点及显示代次确认后同窗切换；占位不伪造Guest映射，不改变自然尺寸与明确parent语义。
Guest GPU工作可能触发普通应用UID无法隔离的平台级GPU恢复。修订18的用户态退休监控虽能结束责任launch，实际Blender入口仍发生GMU抢占故障和平台全局恢复，因此该补丁、制品、环境过滤和产品设计全部撤销。SpatialStudio不再监控Guest GPU进度、判断应用卡死或据此关闭应用；真正的隔离等待Turnip/KGSL/固件或PICO平台提供可验证的抢占安全点、按上下文复位或独立GPU故障域。
不使用统一拉伸掩盖内容问题，popup/明确 parent 留在对应父容器。合法父关系在映射后到达、更换或清除时，共享状态机须同步实际呈现及端点生命周期，不能只更新模型记录；迁移保留Linux对象和内容，旧Host端点退役不得触发应用关闭。

Linux VAAPI/V4L2/Vulkan视频解码不能直接获得Android MediaCodec。平台通过共享本地codec协议接入宿主真实硬解，首轮验证8bit AVC/HEVC，Guest应用继续沿用GPU呈现；YUV帧复制明确可观测，不标零拷贝。AV1与Main10/HDR不纳入当前支持范围，远程串流保持未验证，不通过能力伪报、隐藏警告或修改宿主保护跑通。

通用Linux硬解由P6-019分步评估：先核对固定官方Chromium的V4L2调用与GPU内存合同，再做Host到Guest单一真实出帧探针；候选为用户态VA-API后端或V4L2设备兼容，按证据选择一条。当前官方ALARM Chromium关闭VA-API，不能由安装libva驱动自动获益；设备、同步和真实buffer导入不可伪造。V4L2队列候选已通过可选libc诊断入口让原版FFmpeg标准后端出帧，普通FD与真实dma-buf/EGL消费通过功能检查；最新无抓帧60秒单样本62.46次GPU交换/秒，尚未通过影音时钟、三样本及共存性能验收。诊断入口不默认启用；公共初始stateful与真实首帧事件已通过独立标准消费；Chromium SharedImage工厂注册仍依赖当前受限的原生pixmap/GBM条件，单改RGB不能绕开，先要求合法GPU消费证据再扩展设备/FD中介。Linux V4L2在输出可直接呈现时允许解码器分配MMAP，不能统一要求GBM分配帧池；无root、不改固件/内核/SELinux/设备权限，编码未实现。Host原生4K60成绩不替代跨域性能或Chromium验收，原版4K60请求硬解实测仍为软件解码，DRM/EGL初始化失败；实际浏览器不能由系统FFmpeg动态替换接管。用户现已授权Chromium源码适配，仅解码；独立Host-backed VideoDecoder以CPU I420 VideoFrame绕过原版平台GPU导入合同，源码候选未完整编译/真机验证，当前官方供给与入口保持不变。应用专属后端不替代通用标准设备验收，见[标准硬解规划](../research/linux-standard-video-decode-plan.md)。


稳定 appId/desktopId/launchId/processId/windowId 分开；不以日志、裸指针、PID 猜父子关系。
生命周期与操作处理异步、重复、乱序、generation 失效；正常关闭允许保存/取消，强制停止
和卸载是不同事务。不把 Android 强停描述为可保证不损坏正在写入的 guest。
正常关闭保留父窗口、呈现与输入直到guest自行销毁，不给保存交互设置强制退出倒计时。
系统X在目标OS6.2绕过finish/Back，onDestroy不能否决；保留guest/父模型/稳定WindowId，
700ms后一次新容器重新承载。generation隔离旧回调，普通应用已退出则不重开。休眠/后台
缺少Surface不能触发强退；恢复创建失败保留文档，用户可显示重试或明确强退。显式强退
用受信任Wayland socket的pidfd确认进程退出，不发保存请求，
作用范围按实际client/进程所有权确定，禁止用单窗口关闭静默终止共享Office文档。

空间窗口显示名属于展示元数据：app-catalog提供本地desktop命名（含NoDisplay），
runtime-supervisor提供直接启动名称，Wayland提供自身app_id/title/peer；app组合层解析，
spatial-window-host统一绑定独立Task名称并供运行列表消费。用户自装应用无需进入供给白名单；
没有目录身份时回退自身标题/程序名。名称不得转为parent、关闭所有权或输入能力。

## 5. 包管理与启动方案

### 5.1 固定版本而非设备滚动拼装

继续使用现有 guest libalpm，而不是自行实现包解压/依赖管理。发布对象是匹配同一 runtime
的包/仓库 DB/签名集合，覆盖 APK base/overlay 的已安装受管包和受支持应用；共享依赖只存
一份。普通 ARM 二进制可直接审入，改过的软件在独立构建机编译，不在服务器或头显编译。

客户端一次事务绑定 releaseId、runtimeId、目录 hash、tx、generation 与 planHash；所有
页完整后才确认。HTTPS包链接由签名目录授权；来源身份为固定release/runtime/hash，而非
要求文件域名与目录相同。不向文件宿主传开发者密钥或账户token。刷新后的完整系统升级加目标包在同一已审集合内求解，避免 partial upgrade。
目录/包/数据库分层验签，不关闭签名，不自动混入官网、其它镜像或未知来源的“缺包”。

失败进入可观察恢复态，未知结果只查询原事务；先核实锁/已装 DB/部分写入，再继续修复。
保留旧发布帮助重新安装/基础恢复，不承诺 libalpm 原子回滚。home 保留与基线恢复必须用
实际数据布局验证；换装签名卸载会清数据，不能把该操作写成保留 home 的升级。

统一来源覆盖 PackageService、keyring/GPU 供给、准备启动时的依赖，不能只改一个 URL。
用户指定官方 rootfs 的固定 URL/hash 基线不变；服务可以提供匹配升级集合，不能悄悄把
APK 变成每次启动下载 rootfs。终端混入外源/未审包须识别并阻止商店继续混合更新。

### 5.2 客户端固定启动策略

采用用户选择：启动命令、参数、环境、wrapper 随 APK 的本地版本化策略表发布，通过统一
launcher 执行。服务器仅声明已审 app/package/version 与 `launchProfileId`；本地检查
appId/desktopId/包身份/精确版本、runtime/backend 后选择策略。未知策略拒绝，需要用户
更新 APK；不能接收服务器下发的 Exec、env 或 shell。新增启动方法或应用版本时，使用
同一选择列表生成匹配 APK 与签名服务目录。

版本选择列表生成当前下载入口的安装及启动注册表，GuestProvisioner/GuestAppLauncher
负责受管包来源和统一启动；应用身份/版本/profile须精确匹配，保留结构化 `.desktop` 解析。
发现用户手动程序可以沿现有未审路径，但不能借其入口绕过正式供给身份验证。

### 5.3 安全与来源依据

2026-10-03 核对 [pacman.conf(5)](https://man.archlinux.org/man/pacman.conf.5.en) 的仓库、架构、
签名及 [repo-add(8)](https://man.archlinux.org/man/repo-add.8.en) 的包数据库/签名能力。
固定版本集合、签名策略与本地profile映射已有主机与Debug真机切片；更多升级起点、
故障恢复、信任轮换、平台Gate及APK发布分别验收；应用可用性按管理员确认维护。
AppImage/Flatpak 不作为首版主线；具体高价值应用需要时另做兼容与开销实验。

## 6. 阶段规划

|阶段|主题|状态/退出重点|唯一 TODO|
|---|---|---|---|
|1|工程/日志|既有底座完成；全局宿主维护与 SDK 6.1.9 的 Debug 编译/缓存清理通过，设备运行独立验收|[Phase 1](phases/phase-1.md)|
|2|PRoot/rootfs|底座完成，恢复扩展单独验收|[Phase 2](phases/phase-2.md)|
|3|Wayland/Surface|出图正确性完成|[Phase 3](phases/phase-3.md)|
|4|GPU/L1|G3 正确性完成，L2 阻断保留|[Phase 4](phases/phase-4.md)|
|5|统一多窗口|G5 Debug 基线完成|[Phase 5](phases/phase-5.md)|
|6|应用可用底座|输入/音频/窗口/当前 Debug 回归与通用性能仍开放|[Phase 6](phases/phase-6.md)|
|6.1|固定来源包管理/启动|签名目录、完整计划、恢复、profile、首款服务闭环|[Phase 6.1](phases/phase-6.1.md)|
|6.2|维护/退出/恢复|ARM 供给保护、正常保存关闭、安全停止、home 保留恢复|[Phase 6.2](phases/phase-6.2.md)|
|6.3|逐款应用供给|30 款独立 TODO，先 P0/P1，再 P2；各版本独立验收|[Phase 6.3](phases/phase-6.3.md)|
|7|可选 XWayland|高价值具体应用驱动，G6 才能称通过|[Phase 7](phases/phase-7.md)|
|8|发布/升级/供应链|正式签名、版本、许可证/源码、恢复、用户 Release 反馈|[Phase 8](phases/phase-8.md)|
|9|性能/长稳/持续应用|真实共存/热/输入/下载与发布验收，延期布局能力保留未证|[Phase 9](phases/phase-9.md)|

执行默认顺序依然是 1→9，明确的并行切片如下：服务器 A0～A2 与客户端 P6.1-001～008
主机工作可以先行；A2 必须包含 SRV-A2-004 的当前 WSL 持续部署和 SRV-A2-005 的真机
目录/候选包访问，不能把开发机 localhost 或测试服务器当作设备可达证明。客户端
P6.1-012 接入显式本地 endpoint，未来远端只替换受控环境配置。P6.2 对 ARM 故障的验证是包供给安全前置，先做相关子项再服务联调。
Phase 6.3 首款应用用于 P6.1 首款 Gate，故先完成对应底层 P6.1-008，再测试应用，最后
关闭 P6.1-009；不能把 Phase 6.1 整体完成作为首款应用的前置制造循环。余下应用按共享
底座依赖逐款加入，兼容失败先修共享功能，不继续堆应用专用特判。

## 7. Gate 与发布范围

|Gate|当前事实/责任|
|---|---|
|G0|独立 PRoot+glibc 基线通过，最新版本再回归|
|G1|多 PICO 容器/独立 Surface 基线通过|
|G2|Wayland/shm 产品出图正确性基线通过|
|G3-A/G3-B|Vulkan 与 Zink 路径正确性在 L1 通过；连续性能 Gate 单独开放|
|G4|目标链路 L2 闭死，维持 L1，不能标 L2 通过|
|G5|Debug 多窗口基线通过；最终版本回归/Release 按实际证据|
|G6|可选 XWayland，尚未通过，不阻塞 Wayland-only MVP|
|新来源 Gate|P6.1-009 + SRV-A3，真实固定来源安装/使用/卸载与故障矩阵|
|应用审核 Gate|Phase 6.3供给与客户端部署、指定版本/适配的管理员确认、证据和限制；自动矩阵独立记录|
|发布 Gate|Phase 8 正式签名/来源/恢复/安全/许可 + Phase 9 当前冻结范围性能/用户验收|

功能 MVP 不等于完整 Phase 6 已完成；首批供给不等于全部应用条目完成；主机服务通过不等于
真机兼容。Agent 日常使用 Debug，用户测试正式 Release。只做静态 dumpsys 的 Release
smoke 不能证明空间光学画面、真实输入、音画同步或文档保存，交接需提供命令和人工项。

设备 Gate 仅使用配置选定的 Debug 真机；用户手动反馈决定后续应用功能验收。Release 由用户执行。

## 8. 官方资料与需进一步实证的边界

2026-10-03 通过官方中文 [llms.txt](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)
确认语料覆盖 PICO OS 6.1，按需读取
[WindowContainer 生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)。
该资料定义生命周期与可见/焦点概念，不替代当前 OS 6.2.0 的设备证据。
新增空间接口时必须核对匹配版本官方资料并执行最小真机验证。

## 应用供给构建输入

AppCenterServer/apps 为每包或套件维护版本化配方、源码/仓库锁、补丁理由与检查和一键生成脚本。
每款 workspace 不入Git，内置foot不作为下载安装项。client-versions/<客户端版本>.json逐应用锁定版本，同时生成 APK 本地安装/启动
注册表和签名分发目录；服务器不下发命令，不保存安装包。本地应用收录使用独立LAN HTTPS文件宿主；
管理员确认后更新客户端审核状态与逐款TODO，远端存储按用户安排扩展。具体实现规则见
[供给规范](../../AppCenterServer/apps/README.md)，服务工作引用SRV-A1-006，逐款应用只在Phase6.3验收。

### 单应用安装合集

应用中心每个应用或套件只提供一个包含应用名、版本和内容修订的tar.gz，包含完整递归依赖、APK基线升级/GPU运行包、共享入口包、签名数据库及原始包签名。客户端校验一个下载制品并安全解包，再交固定本地file仓库与PackageService求解完整升级/安装。依赖不提供独立公网下载，不从镜像补缺；同release各合集使用同一数据库字节，套件入口共用缓存。

### Linux会话宿主运行状态

用户启动的单一Linux会话由runtime-supervisor在spawn前申请Android specialUse前台服务，提供可见运行通知，在确认实际进程退出后释放；拒绝启动明确失败，不绕过系统策略或自动创建第二会话。该机制处理已记录的后台子进程CPU过高导致宿主退出，与浏览器绘制性能分别验证；长时间存活与停止恢复尚未完成验收。

单会话内的多进程应用仍受Android phantom-process全设备数量限制，前台服务不豁免；当前固件默认32可清退PRoot并留下失效窗口。用户已接受设备级上限256作为本轮双应用复验配置，APK不自行改变系统参数；运行层独立观察PRoot退出并报告失败，默认配置、完整恢复与后台长稳各自验收，见[并发启动证据](../research/device-validation-phase6.md#chromium与vs-code并发启动失效)。
