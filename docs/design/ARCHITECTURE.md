# SpatialStudio 的四层架构

[文档首页](../README.md) · [专题设计](README.md) · [工程约定](../engineering/README.md) · [设备验证](../evidence/README.md)

把同一个编辑器从系统窗口搬进一张弧形桌面，什么该变，什么不能变？窗口的位置、承载画面的表面、输入命中方式都可以换；正在编辑的文档、持有它的进程和 Linux 窗口身份不能因此被重新创建。四层分工围绕这个边界展开。

![从两种底座、三套公共系统到两种空间形态和应用生态](../images/architecture.svg)

图中四个编号按层次划分职责，同一行的系统相互协作。分层不代表进程树或调用顺序；读源码时可以沿下面的例子跨层追踪。一个模块可能同时参与几条路径。实际的 Gradle 依赖以[模块清单](../../SpatialStudio/gradle/modules.properties)为准，Rust 部分见[工作区](../../native/Cargo.toml)。

## 第一层：应用生态（Application Ecosystem）

用户为编辑文档、浏览网页、写程序、画图或玩游戏而打开工作台。应用生态关心的是用哪个入口打开什么、在哪个环境中运行、文件属于谁。应用不需要为两种空间分别实现一套界面。

- **Linux 原生应用**通过应用中心安装，也可以由用户在终端管理。目录条目、Guest 中实际存在的 `.desktop` 文件和正在运行的窗口是三件事。不能根据窗口标题推断安装来源。
- **AppImage** 可以从本地文件导入。当前入口针对兼容的 ARM64 Type 2 文件，打包形式本身不能解决处理器架构或系统权限差异。
- **Windows 应用**按需使用 Wine 和相应的指令翻译链。Wine 不是一套新的空间桌面。能开始运行不代表菜单、输入、图形或文件保存都正常。
- 工作台的内置文件管理器、播放器等由宿主实现。它们可以共享窗口操作和文件选择界面，不必伪装成一个 Linux 进程。

从[应用配方](../../AppCenterServer/apps/README.md)追踪分发内容，从[应用审核记录](../work/apps/README.md)查具体版本与已知问题。应用中心还承担第三层的目录和安装服务，两者不要混淆。

## 第二层：两种空间呈现

### 共享空间（Spatial Window）

用户把一个个应用窗口摆在系统桌面上，和其他 PICO 应用一起使用。工作台把可独立呈现的 Linux 顶层窗口接到有边界的平面容器，处理尺寸、标题、焦点、最小化与重新承载。窗口菜单仍属于它的父窗口，不能把每个子表面都打开成系统窗口。

看[空间窗口宿主](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/SpatialWindowHost.kt)、[容器注册表](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/WindowContainerRegistry.kt)与[窗口生命周期](../engineering/window/CONTAINERS.md)。

### 沉浸空间（Spatial Shell）

工作台接管整片工作区，在一个场景中安排自由窗口、弧形穹幕或无限多轨，也负责物品、背景、透视开口与遮挡。把一个窗口纳入轨道是改变其摆放方式，不是重新启动它。系统控件、手势、应用内容必须对同一时刻的位置与遮挡有一致判断。

Spatial Shell 借鉴 Linux 桌面 Shell 对应用内容、窗口和工作区的分工。工作台保留这套分工，把平面的摆位与命中改为三维位姿、射线和遮挡关系。为什么保留模型、重新设计交互，见[设计哲学](../../PHILOSOPHY.md#start-with-a-system-that-already-works)。

看[场景控制器](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ShellSceneController.kt)、[桌面架构](desktop/shell/README.md)与[实现映射](desktop/implementation/README.md)。

**与平台术语的关系。** Spatial Window 和 Spatial Shell 是本项目的两个呈现形态。PICO 文档中的 `Shared Space` / `Full Space` 是系统空间状态，`WindowContainer` / `Stage` 是容器类型。前者以独立的 Planar WindowContainer 为主；后者在 Full Space 内使用 Stage。Full Space 也允许同一应用使用 WindowContainer，不能只看有无窗口判断所处状态。参见 PICO 的[空间容器与空间状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_了解空间容器-&-空间状态.md)。

## 第三层：两种空间共用的系统

### 空间图形系统（Spatial Graphics）

Linux 客户端提交 Wayland 表面。单个 Smithay 合成器管理窗口关系、提交与帧回调，窗口模型维护可跨容器传递的身份与几何。`xdg_toplevel` 是独立窗口的主要来源；`popup`、`subsurface` 随父窗口合成，带父关系的独立对话框则保留自己的身份与模态关系。需要 X11 的软件可由配方按需启动私有 Xwayland，会话仍接入同一个 Smithay。例如 [WPS](../../AppCenterServer/apps/wps-office/launch.md) 通过[兼容启动器](../../AppCenterServer/apps/tools/xwayland-launch.py)连接，不另建 Linux 桌面。

Linux 侧的 Vulkan 使用 Mesa Turnip / KGSL，OpenGL 经 Zink 转到 Vulkan。宿主接收缓冲区，用 Android 厂商 GPU 和 EGL 向目标 Surface 呈现。**GPU 合成不等于端到端零拷贝**。查看[缓冲导入证据](../evidence/baseline/gpu.md)时要区分 L1 的 GPU 复制、CPU 上传、跨驱动直接采样和软件诊断路径。

窗口内容以客户提交的实际图像、采样区域、逻辑位置和显示倍率为准。交接时区分直接采样同一分配、在 GPU 内复制和经 CPU 上传。只在两端能正确交换格式、布局和同步信息时使用共享路径；有文件描述符不等于图像可读。任何路径都要等生产者完成、在最后一个消费者结束后再释放，并保证窗口重建、遮挡、输入和截图与原画面一致。

共享内存窗口在同一表面上切换像素格式时，只有尺寸、GPU 内部格式和透明度含义一致才能复用原纹理。任一项变化时按新缓冲完整上传，避免把不透明窗口的属性沿用到阴影像素上或让不透明内容透出背景。对从左上角开始、按整数像素裁切的可见区，缩放采样止于可见区末行和末列的像素中心，避免混入缓冲的对齐填充。

减少一次搬运不应要求用户切换驱动、改变应用启动方式或重建环境。优先让两端共享有明确布局的图像；若只能共享线性数据，可在绘制窗口内容时直接取样。两种方式都以实际分配为单位交接，不能猜测私有句柄、通道或行距，也不能因缩放、透明边缘、局部更新而改变像素含义。仅在相同输出下能稳定减少交接和合成总成本的范围启用；不具备条件时保留已有路径，不引入第二个合成器。

由宿主分配时，只在创建交换链图像时协商。宿主提供可采样的硬件图像，Guest 在 Mesa 的 Wayland 窗口系统接口内导入并直接绘制，继续使用原交换链提交和归还。缓冲与客户端及本次分配一一对应，不按窗口名称、进程或应用选择路径。旧驱动、旧宿主或不能共同使用的布局走原分配方式；不替换系统驱动，也不另写一套 Vulkan 交换链。

共享图像分开记录客户可见尺寸和实际存储尺寸。线性缓冲末尾允许留出驱动要求的行对齐空间，预算按实际占用计，窗口几何、交换链图像、伤区和指针仍用原尺寸。放大、裁切或生成快照时，线性过滤不得把尾部预留行混入最后一行像素。

局部上传以同一个表面、同一纹理槽上一次成功接收的内容为基准，而不是只看本帧的伤区。多个缓冲轮转时要覆盖中间所有变化；首次使用、历史不足、空伤区、来源或尺寸变化时整帧更新。合成目标仍完整绘制，不能假设 Android 提供的下一块缓冲保留旧内容。

不能直接把 dma-buf 当作图像时，持续整帧变化的大缓冲可经 Android Vulkan 作为线性缓冲读取，复制到 GLES 采样的硬件图像。只复制可见像素，不把行尾当成图像；驱动预留空间超过真实分配时，按实际内存需求拆分，由同步后的 CPU 仅提供末尾不足的行。源缓冲持有到复制完成，硬件图像等上次采样结束才能重写。不能导入时继续走既有上传路径，未完成的帧不能替代已显示内容。

单层、正向且不需要额外混合的内容可在最后绘制时同时处理采样和边缘效果。对共享图像直接沿用表面树的源矩形、目标位置和显示倍率；超出目标的部分由视口裁掉，不把整张图重新拉伸到窗口。多层仍按原顺序合成，但各层可以分别共享图像。只有实际交换成功后的内容可供后续效果和冻结使用；需要独立内容图时，以同一几何从保留的图像生成，不重新读取客户当前的表面树。

共享空间的小圆角落在窗口实际承载画面的矩形上。若顶层只是全透明底板，唯一的图像子面有自己的偏移，按子面与内容区的交集收边；不能依赖应用身份，也不把菜单当作内容。底板有可见像素、多个内容层或无法确认时保留原窗口边界。圆角不参与配置窗口、命中测试和全空间布局。

源码顺序：[wayland-core](../../native/crates/wayland-core/src) 与 [window-model](../../native/crates/window-model/src) → [buffer-bridge](../../native/crates/buffer-bridge/src) → [host-renderer](../../native/crates/host-renderer/src)。Android 侧的[合成器宿主](../../SpatialStudio/compositor-host)负责对接空间窗口宿主。

### 空间交互系统（Spatial Interaction）

射线、手势、键鼠和输入法先确定用户正在操作窗口边框、桌面控件还是应用内容。内容事件要按当前显示区域换算到客户端坐标，并尊重键盘焦点和正在进行的指针捕获。开始拖动后指针可以越过其他窗口，不能因此偷换目标。输入法提交文本与按键是不同的事件；剪贴板还涉及数据类型、读取时机和所有权。

查看[宿主输入](../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/LinuxInput.kt)、[沉浸空间命中](../engineering/immersive/INPUT.md)、[Wayland 输入](../engineering/wayland/RENDER-INPUT.md)和[输入法设计](input/UNIFIED-INPUT-METHOD.md)。

### 基础服务（Spatial Services）

基础服务让不同入口使用同一份数据。目录负责解释“能打开什么”，包管理负责安装事务，文件管理负责授权范围内的路径和选择，音频服务让同一会话中的应用共享播放设施。运行环境的初始化、缓存、补丁与用户身份有独立的生命周期；切换背景场景不会更新 Linux 环境。

从 [app-catalog](../../SpatialStudio/app-catalog)、[package-manager](../../SpatialStudio/package-manager)、[file-manager](../../SpatialStudio/file-manager)、[rootfs-manager](../../SpatialStudio/rootfs-manager) 和[公共会话服务](../engineering/runtime/LAUNCH.md)进入。应用中心的[服务端工具](../../AppCenterServer/README.md)制作和提供安装内容，不远程执行用户的桌面应用。

## 第四层：两种底座

### Linux 运行底座（Spatial Runtime）

Spatial Runtime（SRT）在 Android 应用权限内装载 ARM64 Linux 程序，处理系统调用、路径、身份与文件系统视图。多进程共享一个受监督会话和持久的用户目录。SRT 不提供另一套内核，也不能凭空获得宿主不授予的设备访问权。宿主以 `libspatial_runtime.so session` 启动 `guest-init`，它接收结构化启动请求、管理后代进程，并在会话关闭时完成回收。

看[装载与系统调用](../../native/crates/spatial-runtime/src)、[宿主监督器](../../SpatialStudio/runtime-supervisor)、[客体初始化](../../native/crates/guest-init/src)和[运行时设计](platform/runtime/README.md)。

### 空间能力底座（PICO Spatial SDK）

SDK 提供系统空间状态、窗口容器、场景实体、渲染与空间输入。它知道容器和场景何时可用，不负责判断某个 Linux 客户端是否还持有未保存的文档，也不管理 Guest 包数据库。SDK 版本由[版本目录](../../SpatialStudio/gradle/libs.versions.toml)锁定；设备结果按实际固件查[验证索引](../evidence/README.md)。

## 跨层交接与回收

用户快速打开、隐藏、切换空间再关闭文档时，隐藏只暂停呈现，不丢弃窗口大小、输入原点和协议确认。达到上限而被拒绝的窗口不能因迟到的首帧再次打开。撤回尚未创建的容器要明确结束原请求；已存在的容器按本次显示代际确认挂接、失败与撤离。发出请求不等于已有画面。新一代端点不替旧端点确认，旧端点也不能让新端点消失。

一个文档正常关闭后，其余文档应可继续编辑。同一客户端可能服务多个文档，渲染器等待时间过长不能代替用户强制退出。复制未完成、已完成和失败对缓冲的使用权不同；只有最后一次使用结束后才能再写。输入可批量交接，但不能合并客户可见的协议帧。一次复制的图像可在本次授权范围内共用解码结果，系统剪贴板和历史仍分别决定是否接收；封面只交付显示所需的尺寸，不把原图带出隔离边界。

停止一个程序时，其他程序仍可查询本线程的运行条件。进程组清理、命令退出和受保护的安装子树排空各有自己的完成信号。程序注册的信号处理方式只能按整份生效；进程派生不应延长临时事务锁。安装时显示正在写入的进度，写入和权限恢复确实成功后才算完成，失败不能覆盖原有环境。

用户仍从原入口管理软件、切换输入法、操作媒体和托盘。包事务由 Guest 服务持有，依赖求解与实际提交交给 libalpm；输入桥接已有 Fcitx 引擎，不改用户词库或另开一套引擎；媒体和托盘以会话总线的实际对象为准。换实现不换协议、账户、目录或授权边界。诊断用编解码接口不接管正式媒体输出。各项在[原生实现与跨层交接计划](../plans/runtime/NATIVE-OWNERSHIP.md)中按独立行为验收。

## 跟一次编辑器会话读源码

1. **点击打开。** 应用目录将稳定入口解析为实际启动请求。监督器在当前用户会话中启动程序，启动回执只能证明进程侧的结果。若一直没有窗口，先分清是启动失败、应用复用了已有实例，还是程序尚未提交第一帧。
2. **第一帧出现。** 客户端创建顶层对象并提交缓冲区。合成器建立窗口身份，空间宿主提供显示目标；内容准备好后才有可看的画面。地址、临时容器编号和窗口标题都不能代替该身份。
3. **点进正文并打字。** 空间交互系统按实际显示几何定位窗口，把焦点和输入交给对应客户端。客户端排版后再次提交，空间图形系统负责下一帧。只移动空间位置不需要重新排版；改变应用内容尺寸则需要双方完成尺寸协商。
4. **切换到沉浸空间。** 两种呈现形态交接窗口。新显示目标接手后，旧 Surface 迟到的销毁回调不能关闭新目标。返回时用户选择带回的窗口；这和退出 Linux 会话是两种操作。
5. **关闭编辑器。** 正常关闭是发给应用的请求，应用可以先弹出保存对话框。对话框消失、一个容器被回收、最后一个应用退出和整个会话停止，都有不同的完成条件。

如果看到窗口但点不准，先查显示区域和输入坐标；如果进程在而看不到内容，先查提交与呈现；如果一次关闭影响了另一个窗口，查共享客户端与关闭范围。[工程约定](../engineering/README.md)按这些故障路径列出了下一步入口。
