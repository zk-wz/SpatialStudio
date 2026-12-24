# Tabby 启动、依赖与配置（1）

[终端、编辑器与开发工具](README.md)

## Tabby普通启动失败的分层诊断

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK6.1.9，Debug客户端1.0.56与本地testing供给；Tabby实际包为1.0.238-5，官方主ELF SHA-256为1632f6728c74ab8cf81eadee8965e0c1fb806eda7d42ed10bbf1eec2adc08eef，与固定制品一致，内含Electron43.7.0、Chromium150.0.7871.250。结论：SpatialStudio选择的ANGLE OpenGLES启动后端不适配本机无DRM的KGSL环境，造成首帧之前初始化失败；不是最小化状态损坏或Tabby业务配置问题。修复APK后普通应用中心入口已通过，包内旧desktop/CLI的签名更新仍阻塞，不能合并宣称所有入口修复。

失败现场为configure_acked=true、surface_ready=true、has_buffer=false、presented=false、lifecycle=Creating；早期两次GPU子进程均报Failed to get system egl display和EGL_NOT_INITIALIZED，最终存活的是use-gl=disabled后备进程。宿主持续显示加载占位，是尚未收到客户端内容buffer，不能用显示/恢复窗口请求补造首帧。

按Chromium150.0.7871.250的[DEPS](https://raw.githubusercontent.com/chromium/chromium/150.0.7871.250/DEPS)核对ANGLE commit c5bf49e78850a5335a8fa2a7bfb53b559fbfc927；其[FunctionsEGL](https://raw.githubusercontent.com/google/angle/c5bf49e78850a5335a8fa2a7bfb53b559fbfc927/src/libANGLE/renderer/gl/egl/FunctionsEGL.cpp)在系统display初始化失败后返回上述错误。Chromium的[WaylandGLEGLUtility](https://raw.githubusercontent.com/chromium/chromium/150.0.7871.250/ui/ozone/platform/wayland/gpu/wayland_gl_egl_utility.cc)在WAYLAND_GBM构建中直接添加EGL_PLATFORM_ANGLE_NATIVE_PLATFORM_TYPE_ANGLE=EGL_PLATFORM_GBM_KHR；本设备无可用DRM render node，现有主路径是Turnip/KGSL。

临时LD_PRELOAD诊断只记录库身份、受控环境字段、display类型及真实返回码，保留errno，不额外消费EGL错误；宿主和ARM透传检查先通过。实际GPU进程使用ANGLE OpenGLES0x320E、native platform GBM0x31D7、空native display，managed EGL vendor、Turnip ICD及zink环境均存在，系统libEGL.so.1和项目libEGL_mesa.so确已加载；ANGLE eglInitialize返回false，调用方取得0x3001。此前默认/显式surfaceless对照成功并不覆盖这个参数组合，不能据其否定平台启动适配缺陷。

无窗口精确对照在同一Guest普通用户环境下使用官方包内ANGLE：GBM空显示失败0x3001，surfaceless、默认display及ANGLE Vulkan均初始化EGL1.5成功。每个子命令12秒预算，不创建toplevel或伪造GBM设备。随后仅改变后端为ANGLE Vulkan的诊断实例交出1414×959首帧，真实GPU进程加载libvulkan_freedreno.so，无use-gl=disabled或disable-gpu，支持修正共享启动配置；未改应用JS、串口黑名单、图形缓存、设备权限或沙箱范围。

产品修复将ChromiumLaunch默认和RootfsManager托管/etc配置改为use-angle=vulkan，同时修正Tabby的APK execOverride中显式遗留的gles。disable-features=Vulkan继续限制Chromium独立的原生Vulkan/Skia路径，不是关闭ANGLE Vulkan。显式用户参数及用户自有配置保留，managed旧配置在会话启动时幂等升级；新增回归覆盖该迁移与用户配置保留。Tabby包内desktop及/usr/bin/tabby仍属于已签1.0.238-5，未直接改写包文件；候选1.0.238-6及1.0.57清单已准备，但项目包签名目录缺失，签名/发布/CLI复验未完成，默认客户端仍1.0.56。

最终冻结Debug APK SHA-256为ae6aa7095dd7dec5eabda0543fdefb1b551c45f113e79d01af3fcf5349d76a2e，ZIP全量校验、覆盖安装及设备摘要一致，保留rootfs、home与原配置。实际app_center_open经StoreController普通入口启动，Tabby交出1414×959内容帧；Command:TimedOut只表示长驻命令等待超时，功能结论来自真实buffer、PixelCopy及后续输入。最终GPU进程使用use-angle=vulkan，映射libvulkan_freedreno.so，无禁用GPU参数、无诊断预加载库或软件ICD。传输仍为wl_shm/L0，不能将GPU渲染成功写成L1导入、零拷贝、性能或完整GPU Gate通过。

在该正常实例点击真实Tabby原生“−”后，Activity RESUMED→CREATED、可见性2→0，管理页显示入口恢复同WindowId/tag/generation/peer及同一taskId，尺寸保持；恢复后点击设置按钮，实际工具栏像素变化及设置hover提示通过，仅保留右上260×90控件裁图，不保存终端正文。所有临时诊断库、脚本与设备缓存已清理，普通Tabby实例保留供用户使用，其它会话和Zotero窗口未关闭。85项catalog及80项rootfs Debug JVM、Debug构建、模块边界及35项配方检查通过；厂商命令初轮12项有1项发现VSCode冻结CLI仍为gles；将回归改为分别核对已签旧版本的固定后端及新Tabby候选的GUI/CLI一致性，13项通过。旧CLI行为和待更新事实保持，不以测试调整宣称其已修复。Android Release、完整应用审核和其它窗口矩阵不在本轮范围。

## Tabby安装默认配置的真实事务

2026-10-28，用户明确要求将serial黑名单追加放入安装包，并已保存关闭原Tabby。新修订1.0.238-5仅增加声明式用户默认配置、固定助手和libalpm安装/升级后钩子，不改官方程序、JavaScript或原生依赖文件；硬件串口功能默认关闭，本地终端及SSH保留。具体供给与策略见[安装默认配置](../../../AppCenterServer/docs/validation/tabby/desktop.md#修订5的安装默认配置)，不是PRoot过滤或伪造设备结果。

正常Debug客户端1.0.50、签名供给tabby-defaults-20261028-r1已通过真实应用中心update安装，事务Completed且reindexFailed=false。APK SHA-256为b7a5a0f2bf6829037a95865c90d54f5fc6a718ee5d719bfda355dccc65a876b7，签署前后1155项非签名成员一致，沿用现有Debug证书。原rootfs/home目录inode、主程序与三份JS摘要保持；实际包版本1.0.238-5、共享入口1.0.50-1、python-yaml6.0.3-2及libyaml0.2.5-3核对，安装助手hash与版本锁一致。

没有手工追加当前配置。真实PostTransaction动作后，原config.yaml的serial黑名单恰好一项，其它黑名单与非目标配置指纹保持，一次性标记由应用UID拥有；只在忽略目录保留整体指纹和布尔断言，不导出配置/凭据正文。普通Guest UID1000进一步使用已安装生产助手，在独立临时HOME验证新配置、合并、私有权限及用户重新启用后的保留，共9项全通过；临时文件已精确清理。主机8项配置、20项厂商、35项配方及3项共享浏览器检查通过，浏览器另7项因环境跳过，不作为ARM证据。

正常应用中心入口打开同一原配置，单个2085×1350 Tabby窗口Focused、Surface有效且contentReady，启动观察未发现udevadm；修正后的被动观察按实际进程名归一化并持续覆盖后续按钮操作。用户真实“＋/配置与连接”回执待验，P6.3-039-I05仍开放，P6-026的公共性能研究不因应用默认功能取舍而完成；完整应用审核、GPU、硬件串口与Android Release不在本轮范围。证据保留于忽略目录tmp/tabby-enumeration-origin，未提交或push。

## Tabby应用补丁撤回与平台排查

2026-10-27，用户明确要求不得修改应用安装包。已撤回三份应用JS补丁及其清单，恢复原tabby-terminal1.0.238-1程序；Debug清单1.0.46保留数据覆盖，真实签名update的Completed/reindexFailed=false及原始主程序、三份JS摘要校验通过。分发只更新签名元数据为tabby-original-20261027-r1，引用原合集字节，防回退与签名校验保持。下文修订2～4的结果属于已撤回的应用层尝试，不能作为SpatialStudio底层故障已解决的证据。

同一普通Guest UID1000执行原udevadm info -e的有界debug采样，19.988秒后退出1；脱敏错误计数显示250次uevent、74次目标和16次目录访问被拒绝，最终扫描Permission denied。子进程用户/系统CPU为0.449/4.571秒，PRoot观察区间累计CPU约增加16秒，11次采样反复见statx与ptrace停点；其它会话活动未隔离，不能把全部PRoot耗时归给该命令。当前确认原扫描失败和处理成本，尚未证明具体可修复的慢路径。

RuntimeSupervisor原样绑定宿主/sys；Android侧同UID的run-as读取已知uevent同样失败，但runas_app域与实际应用进程域不同，不将该对照单独视为确切SELinux归因。访问能力受限与PRoot性能必须分开处理，不通过隐藏设备表、吞错误或改应用行为验收。本轮无新增GUI窗口，临时脚本及结果采样在项目忽略目录，设备夹具已清理；GPU、硬件串口、完整应用审核及Android Release未提升。有效版本、签名和复现入口见[平台排查](../../../AppCenterServer/docs/validation/tabby/performance.md#应用补丁撤回与平台排查)。

## Tabby默认配置等待修复与间歇失灵

2026-10-26，目标设备与本分册Debug基线相同。Tabby1.0.238-1顶部加号的固定长等待已定位：官方TerminalService.getDefaultProfile调用全量ProfilesService.getProfiles，串口provider以bindings-cpp11.0.3运行udevadm info -e；同一Guest的有界计时为22.619秒后失败，丢弃全部枚举正文。独立固定Visible对照仍需23.99秒创建shell，临时pin已撤销并取得回执，自建空白标签及其shell已关闭。不能将该等待归因于隐藏暂停或L0绘制耗时；固定官方[默认配置源码](https://raw.githubusercontent.com/Eugeny/tabby/v1.0.238/tabby-local/src/services/terminal.service.ts)和[全量发现源码](https://raw.githubusercontent.com/Eugeny/tabby/v1.0.238/tabby-core/src/services/profiles.service.ts)支持上述调用链。

1.0.238-2只让已保存配置和启用local provider中的精确默认ID直接返回；其它动态配置与失效ID保留原发现/回退，串口能力与SSH保护保持。公开JS文本补丁按完整前后hash及唯一片段应用，通用厂商构建器扩展支持opt内同等约束的文本文件；官方主ELF、原生模块及app.asar字节保持。6项生产模块选择回归、173项服务检查（7项环境跳过）、82+102项JVM、模块边界与Debug构建通过。

本轮Debug APK SHA-256为337c6488b911c353c10d01f80ce14f3bfb0f83e1c8358dde2612b233f0e638fc，客户端清单1.0.47、来源tabby-profile-20261026-r1、冻结overlay及SDK6.1.9保持。正常关闭旧Tabby后同签覆盖安装，基础smoke16.3秒通过；应用中心真实更新Completed、实际版本/来源/图标审计与设备JS摘要通过，rootfs/home和用户资料保留。详细包/合集摘要及层级依据见[供给与诊断](../../../AppCenterServer/docs/validation/tabby/performance.md#修订2部署与剩余间歇问题)。

用户第一次真实加号松开到新shell出生约106毫秒，按设备uptime与100Hz进程时钟关联，非光学显示时延；采集器误将此前聚焦点击合并出的1481毫秒已剔除。用户随后更正为设置及多次新建/关闭后再次失灵，当前整体问题未解决。剩余现场有配置选择器模态框，取消后截图从3标签跳到10标签并出现多份shell；原故障是否由弹窗、可见性/回调或其它输入状态造成尚未证明，不因取消或短暂恢复判通过。按过期布局坐标的检查不计入新建结果。

UTC04:39:40，系统明确记录另一次PACKAGE UPDATED，宿主被覆盖安装结束；随后快照无Linux窗口，不能继续使用旧窗口取证。新装APK SHA-256为ceec11948aa0caa895aa24ea84053e5e545ad7289b358fd1dd6c04118053fe72，与本轮产物不同。保留现有新构建，等待协调安装并固定环境后复现剩余序列；没有追加重启、回滚或新窗口，也未跑完整GPU/窗口矩阵或修订2 SSH/头显完整验收。当前应用仍unverified，P6.3-039-I05保持处理中，Android Release不在范围内。

### 配置与连接限定串口枚举

2026-10-26，用户明确剩余卡顿发生在新建旁的“配置与连接”。在同一宿主和已安装Tabby1.0.238-2中，以独立临时空配置创建一个诊断实例，普通用户配置保持；仅loopback CDP及有界事件/方法耗时，不采集终端、连接配置或设备枚举正文。先固定Visible完成设置与两轮新建/关闭，默认配置仍约25毫秒取得；随后同一实际按钮在原串口查询下，pointerup至selector.show为22792.2毫秒，串口provider耗时22790.4毫秒。仅对诊断实例的udevadm调用追加--subsystem-match=tty后，相同按钮为678.3毫秒；同UID独立命令618.7毫秒、退出0、无stderr。干预撤销、可见性pin撤销回执、诊断实例正常关闭及临时profile/ADB forward/截图清理通过。

当前udevadm为systemd262，匹配供给原已固定systemd262-1；[官方文档](https://www.freedesktop.org/software/systemd/man/latest/udevadm.html)定义export-db的子系统过滤自255提供。bindings-cpp11.0.3原解析器只识别tty和rfcomm串口，[Linux RFCOMM实现](https://github.com/torvalds/linux/blob/v6.12/net/bluetooth/rfcomm/tty.c)同样注册tty设备；不需要扫描无关子系统，该过滤能缩短应用调用，但不足以排除宿主权限或PRoot性能问题；该应用补丁现已撤回。修订3只改变公开linux-list.js的一行查询参数，保留原设备解析、错误、其它provider、SSH与图形路径。11项锁定模块、174项供给工具检查（7项按环境跳过）通过，1534份程序文件对比仅该依赖JS变化；最终签名供给、Debug安装和原操作复验进行中，完整GPU/窗口矩阵、实体串口和管理员审核不在此对照结论内。详见[构建与原按钮证据](../../../AppCenterServer/docs/validation/tabby/performance.md#配置与连接的全设备枚举等待)。

### 修订3部署及及时响应反馈

2026-10-27，tabby-serial-20261026-r1及清单1.0.48已完成380包/20合集/22入口供给；最终Debug APK SHA-256为31bdf4f48f95f0914b28aa853439e759bba658e5bf0bcdd34f53e77010869c92，706个非签名成员在匹配既有Debug证书重签时摘要保持。Debug构建、105项app及82项目录JVM和模块边界通过；同签保留数据安装、16.7秒基础smoke、真实app_center_update的Completed/reindexFailed=false通过。实际主ELF、默认配置及串口查询JS均与版本锁一致，正常入口取得1431×1080实际Surface；目标已有安装/来源/版本与图标校验通过。全目录audit的所有应用均已安装前提不满足，未扩大范围或把该断言记为通过。Android Release未安排。

用户确认修订3没有之前的严重卡顿，但响应仍不够及时；原选择框即使串口发现已缩至约0.7秒，仍等待发现完成才显示。修订4调整为同步展示真实已保存/最近配置、手动连接和Loading状态，再补齐真实发现；取消不等待，迟到结果不能更新新请求，搜索和选中项保留。20项锁定生产模块回归和175项供给工具检查（7项环境跳过）通过；相对修订3的1534份程序文件只有tabby-core公开JS变化，原/native模块保持。精确文本构建器另修复CRLF字节保留，15项边界检查通过。修订4供给、部署及定向按钮复验已完成，头显持续体验待确认，见下节和[选择框及时响应](../../../AppCenterServer/docs/validation/tabby/performance.md#选择框及时响应)。


### 修订4最终部署与按钮复验

2026-10-27，Tabby1.0.238-4与清单1.0.49的本地完整签名供给、HTTPS目录和真实应用中心update完成，保留数据。Debug最终APK SHA-256为6e4cbd1824fe61797a41ec3e2c4e23d67da30c9f26f5e07a1839d0a69f2d4187，基础smoke17.3秒及目标版本/来源/图标通过；设备主程序和三份公开JS与锁定产物一致。20项生产JS、175项供给工具（7项环境跳过）、105项app、82项目录及模块边界通过。

一个独立配置诊断窗口直接加载最终设备代码，自然visibility=1，无pin；实际按钮pointerup到选择器调用2.2毫秒、初始选项处理23.1毫秒，已知配置立即可用，发现约865毫秒后补齐。实际Surface标题画面和Escape取消通过；第二轮选择隔离本地配置后9.6毫秒进入启动，早于约1.14秒的发现完成，frontend/session就绪。只记录时序和布尔状态，不记录输入正文或连接配置；这些数值不是最终头显光学时延或长稳统计。

自有诊断窗口、独立profile和唯一ADB forward均精确清理，随后通过正常应用中心入口恢复原配置，实际2085×1350 Surface及顶部标签画面就绪；该时刻visibility=0，未向隐藏用户窗口注入操作。用户头显持续体验仍待确认，I05保持待验证，应用unverified；GPU、硬件串口、当前修订SSH完整回归及管理员审核未提升，Android Release不在范围内。完整制品、操作和清理说明见[最终部署](../../../AppCenterServer/docs/validation/tabby/performance.md#修订4最终部署与按钮复验)。

---

[后篇：Tabby 启动、依赖与配置（2）](tabby-2.md)
