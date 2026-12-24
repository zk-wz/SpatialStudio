# 跨模块行为与数据合同

[工程约定](README.md)

[四层架构](../design/ARCHITECTURE.md) · [产品边界](../progress/roadmap.md) · [分发规则](../guides/ARTIFACT-VALIDATION.md)

从一次启动到最后一次关闭，目录身份、进程、窗口和正在进行的事务有不同的生命周期。这里收录需要多方共同遵守的约束。术语和模块职责以四层架构为准，现场结果按对应设备记录解读。

## 应用生态与基础服务：启动和文件关联

启动命令、参数、环境、wrapper 随 APK 的本地版本化策略表发布，通过统一launcher 执行。服务端不下发任意启动指令；本地检查appId/desktopId/包身份/精确版本、runtime/backend 后选择策略。未知策略拒绝，需要用户更新 APK；不能接收服务器下发的 Exec、env 或 shell。新增启动方法或应用版本时，使用同一选择列表生成匹配APK与版本化服务目录。

版本选择列表生成当前下载入口的安装及启动注册表，受管包使用统一来源与启动路径；应用身份/版本/profile须精确匹配，保留结构化 `.desktop` 解析。发现用户手动程序可以沿现有未审路径，但不能借其入口绕过正式供给身份验证。

跨应用打开网页或文件遵循用户标准desktop/MIME选择；目标程序的APK固定环境须同时覆盖主Exec及全部Action，并由版本绑定的目标启动器传递，不能依赖调用方名称或只在应用中心注入。GIO及第三方绝对路径xdg-open必须取得一致的有效环境；不以改默认浏览器、全局导出目标沙箱配置或给每个来源应用增加例外来代替共享修复。该入口是桌面启动合同，不将同UID程序自行执行任意二进制声称为已受强制隔离。

## Linux 运行底座：会话与后台限制

普通GUI与终端在同一SRT会话内共用受监管的UID1000 D-Bus，总线在真实登记和认证Ping通过后才提供应用启动；子进程与跨应用网页调用继承同一地址，GTK wrapper不再各自创建应用私有总线。进程隔离不由D-Bus提供，保留既有宿主边界；未知创建不重复发起，旧端点仅在确认旧会话退出后清理，不删除用户profile锁来恢复单实例调用。

凭据服务及Guest依赖由初始补丁成品完整提供，环境初始化及每次共享会话准备独立加密密钥环；本机随机解锁密钥由Android Keystore封存，不要求新增Linux登录密码，不将通用密码或用户保险箱置于共享镜像。已有锁定保险箱保留原数据与真实状态，正常解锁后才复制核验并切换默认；失败不删除数据或关闭加密，见[凭据设计](../research/runtime/credential-keyring.md)与P6-036。

用户启动的单一Linux会话由runtime-supervisor在spawn前申请Android specialUse前台服务，提供可见运行通知，在确认实际进程退出后释放；拒绝启动明确失败，不绕过系统策略或自动创建第二会话。该机制处理已记录的后台子进程CPU过高导致宿主退出，与浏览器绘制性能分别验证；长时间存活与停止恢复尚未完成验收。

单会话内的多进程应用仍受Android phantom-process全设备数量限制，前台服务不豁免；历史设备在默认上限32时可清退PRoot并留下失效窗口。设备级上限 256 只用于当时获准的双应用复验，不是产品前提。APK 不自行改变系统参数；运行层独立观察SRT会话退出并报告失败，默认配置、完整恢复与后台长稳各自验收，见[并发启动证据](../evidence/browsers/chromium.md#chromium与vs-code并发启动失效)。

## 空间图形系统与两种空间：身份、焦点和关闭

空间窗口显示名属于展示元数据：app-catalog提供本地desktop命名（含NoDisplay），runtime-supervisor提供直接启动名称，Wayland提供自身app_id/title/peer；app组合层解析，spatial-window-host统一绑定独立Task名称并供运行列表消费。用户自装应用无需进入供给白名单；没有目录身份时回退自身标题/程序名。名称不得转为parent、关闭所有权或输入能力。

稳定 appId/desktopId/launchId/processId/windowId 分开；不以日志、裸指针、PID 猜父子关系。生命周期与操作处理异步、重复、乱序、generation 失效；正常关闭允许保存/取消，强制停止和卸载是不同事务。不把 Android 强停描述为可保证不损坏正在写入的 guest。正常关闭保留父窗口、呈现与输入直到guest自行销毁，不给保存交互设置强制退出倒计时。合法Wayland提交突发使用呈现节流：每客户端一秒超过600次时按根目标合并重绘，由现有调度帧呈现最新surface状态，保留完整缓冲生命周期与帧回调，不发送致命协议错误或关闭应用。计数内存及诊断频率有界，低频后自动恢复；真实协议错误与用户显式强制退出各自独立。系统X在目标OS6.2绕过finish/Back，onDestroy不能否决；保留guest/父模型/稳定WindowId，700ms后一次新容器重新承载。generation隔离旧回调，普通应用已退出则不重开。休眠/后台缺少Surface不能触发强退；恢复创建失败保留文档，用户可显示重试或明确强退。显式强退用受信任Wayland socket的pidfd确认进程退出，不发保存请求，作用范围按实际client/进程所有权确定，禁止用单窗口关闭静默终止共享Office文档。

应用原生最小化请求由共享Wayland层转到对应PICO窗口；Shared Space通过独占Android任务的系统后台入口保留Guest与原尺寸，真实可见性/生命周期驱动失焦、附属控件与渲染节流，恢复复用原tag。不得使用要求Stage的SDK隐藏接口、缩小buffer或关闭Guest代替系统最小化，验收归P6-035。

## 应用包、环境版本与恢复

应用中心成功安装后以标准IgnorePkg记录真实显式目标，默认pacman与包服务共享规则；常规系统升级及其他应用的安装跳过受保护应用，只有商店本次明确选择的目标可更新。保留用户排除规则，终端显式强制修改归用户；依赖不兼容时拒绝，不以此机制宣称系统库ABI固定。

失败进入可观察恢复态，未知结果只查询原事务；先核实锁/已装 DB/部分写入，再继续修复。保留旧发布帮助重新安装/基础恢复，不承诺 libalpm 原子回滚。home 保留与基线恢复必须用实际数据布局验证；换装签名卸载会清数据，不能把该操作写成保留 home 的升级。

同一个事务按发布身份、运行时、事务号和代际跟踪。应用完整合集与所有分卷必须先按下载元数据逐一核对，再交给固定包服务。升级和应用安装沿用本地文件仓库及 libalpm，不把服务端构建材料当成设备可执行的命令。已安装环境不因 APK 改版重置。详见[供给协作](../maintenance/DISTRIBUTION.md)和[包事务清单](../work/packages.md)。

## 图形和媒体的证据边界

Chromium/Electron共享默认使用ANGLE Vulkan直接接Turnip/KGSL，避免OpenGLES后端在Wayland GBM构建中初始化空GBM显示；其它OpenGL仍经Zink。窗口传输必须按实际L0/L1记录，不能由GPU进程成功推定导入路径或性能Gate。

Linux Vulkan 使用 Turnip KGSL，OpenGL 使用 Zink→Turnip；Host 使用 vendor GPU 输出 PICOSurface。实际 L1 GPU copy 不能写零拷贝，软件 renderer 不能静默通过 GPU Gate。Mesa 补丁只经 upstream 补丁通道，变更资产 revision 并回归。默认 Linux buffer 为 1920×1080，窗口尊重应用自然尺寸、固定窗和自由 resize；所有内容消费者落实中央透明 frame/小圆角。真实root首个空提交可显示无文字旋转占位，真实首帧按Surface端点及显示代次确认后同窗切换；占位不伪造Guest映射，不改变自然尺寸与明确parent语义。Guest GPU工作可能触发普通应用UID无法隔离的平台级GPU恢复。修订18的用户态退休监控虽能结束责任launch，实际Blender入口仍发生GMU抢占故障和平台全局恢复，因此该补丁、制品、环境过滤和产品设计全部撤销。SpatialStudio不再监控Guest GPU进度、判断应用卡死或据此关闭应用；真正的隔离等待Turnip/KGSL/固件或PICO平台提供可验证的抢占安全点、按上下文复位或独立GPU故障域。不使用统一拉伸掩盖内容问题，popup/明确 parent 留在对应父容器。合法父关系在映射后到达、更换或清除时，共享状态机须同步实际呈现及端点生命周期，不能只更新模型记录；迁移保留Linux对象和内容，旧Host端点退役不得触发应用关闭。

Linux VAAPI/V4L2/Vulkan视频解码不能直接获得Android MediaCodec。平台通过共享本地codec协议接入宿主真实硬解，首轮验证8bit AVC/HEVC，Guest应用继续沿用GPU呈现；YUV帧复制明确可观测，不标零拷贝。AV1与Main10/HDR不纳入当前支持范围，远程串流保持未验证，不通过能力伪报、隐藏警告或修改宿主保护跑通。

通用Linux硬解由P6-019分步评估：先核对固定官方Chromium的V4L2调用与GPU内存合同，再做Host到Guest单一真实出帧探针；候选为用户态VA-API后端或V4L2设备兼容，按证据选择一条。当前官方ALARM Chromium关闭VA-API，不能由安装libva驱动自动获益；设备、同步和真实buffer导入不可伪造。V4L2队列候选已通过可选libc诊断入口让原版FFmpeg标准后端出帧，普通FD与真实dma-buf/EGL消费通过功能检查；最新无抓帧60秒单样本62.46次GPU交换/秒，尚未通过影音时钟、三样本及共存性能验收。诊断入口不默认启用；公共初始stateful与真实首帧事件已通过独立标准消费；Chromium SharedImage工厂注册仍依赖当前受限的原生pixmap/GBM条件，单改RGB不能绕开，先要求合法GPU消费证据再扩展设备/FD中介。Linux V4L2在输出可直接呈现时允许解码器分配MMAP，不能统一要求GBM分配帧池；无root、不改固件/内核/SELinux/设备权限，编码未实现。Host原生4K60成绩不替代跨域性能或Chromium验收，原版4K60请求硬解实测仍为软件解码，DRM/EGL初始化失败；实际浏览器不能由系统FFmpeg动态替换接管。用户现已授权Chromium源码适配，仅解码；独立Host-backed VideoDecoder以CPU I420 VideoFrame绕过原版平台GPU导入合同，源码候选未完整编译/真机验证，当前官方供给与入口保持不变。应用专属后端不替代通用标准设备验收，见[标准硬解规划](../research/apps/linux-standard-video-decode-plan.md)。
