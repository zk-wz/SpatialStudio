# ChatGPT 后端、登录与麦克风

[终端、编辑器与开发工具](README.md)

## ChatGPT 常驻后端启动失败

2026-12-13，Swan Android 16 增量 20261204022939，Next Debug，ChatGPT 26.1209.32027-1。用户反馈点击无窗口。当地时间 20:27:23.680 宿主收到启动，24.431 创建七参数配置进程，26.020 创建常驻 app-server，26.074 报 SIGSEGV，握手日志耗时 58 毫秒，26.089 报主程序启动失败。26.177 宿主有窗口请求，不能证明窗口可见。Next 和会话仍然存活，最近一次 LOW_MEMORY 为 20:24:37。另见 TLS 连接重置，未证明与段错误有关。

授权后在无网络权限的 Runtime Lab 使用独立目录，直接启动及随包 Node 创建后端均能握手，PRoot 对照也通过。离屏 Electron 在带故障定位和原版 SRT 上均到登录页，握手分别为 539 和 437 毫秒。Next 现有会话用随包 Node、空白 HOME、18 参数和独立管道复现 SIGSEGV。另以实验加载器配合同一 Next 系统目录复现，记录故障 PC 和 LR 均为 0x268，父线程刚恢复信号掩码。对应 arm64 程序的 clone 标志 0x4111，父帧共 5728 字节，子栈顶距父帧底仅 5712 字节，父帧底保存返回地址。扩大 Rust 线程栈未消除故障。

对照修复只在有独立子栈及信号处理表的 CLONE_VM | CLONE_VFORK 路径为 SIGSYS 分派配置临时备用栈，父线程恢复后回收。相同空白 HOME 握手成功。模块边界、Next Debug 编译及保留数据安装通过。最终 Next 会话再做一次无窗口握手，返回有效结果且退出码 0。应用中心目录 1.0.65，使用已装 ChatGPT，未重新下载。通过 Debug app_center_open 调用应用中心控制器一次，20:42:31.069 启动，34.827 创建常驻后端，35.060 报握手成功（229 毫秒），35.222 主程序完成初始化。启动结果曾报 Command:TimedOut，20:43:06.943 才请求容器，07.344 撤下加载层，07.548 系统记录首帧显示。窗口 OPEN、Surface 有效、内容就绪，实际 1090×760 画面为 ChatGPT 登录页，未见组织设置报错。此次无窗口崩溃已消除，约 36 秒延迟仍归 I04。未操作登录或验证联网、低内存回收和 Release。保留登录页，已清理临时目录、截图和诊断库，恢复 Runtime Lab 原安装包。

## Next 启动 ChatGPT 期间低内存退出

2026-12-13，Swan Android 16 增量 20261204022939，Next Debug，ChatGPT 26.1209.32027-1。用户报告点击启动后疑似闪退。仅通过 scripts/adb-linux.sh 读取既有 Android 退出记录、系统事件、宿主与桌面端日志。以下均为头显当地时间。未启动、重试、开窗或改配置。

20:23:00 起已有多次 lowmemorykiller 回收，20:24:32.802 和 32.823 系统仍因严重内存压力终止其他进程。20:24:34.691 Next 记录 ChatGPT 启动，35.926 系统报告交换空间偏低和 61% 抖动，36.377 桌面端记录本地后端启动。37.357 lowmemorykiller 明确以严重内存压力终止前台 Next 主进程，37.645 会话监管者向 ChatGPT 子进程发送终止信号，37.801 Android 退出记录为 LOW_MEMORY。距启动请求到宿主被杀约 2.67 秒。20:11:02 另有一次 Next LOW_MEMORY 记录，未确定当次负载。

启动可能增加已有内存压力。系统退出记录中的 180 MB RSS 仅对应 Next 主进程，缺少同期各 Guest 进程与共享图形内存增量，无法判定主要占用者或内存泄漏。未见本次退出由此前程序头地址错误造成的证据。

## ChatGPT 组织设置读取失败

2026-12-13，Swan Android 16 增量 20261204022939，SpatialStudio Next Debug，Spatial Runtime，ChatGPT 26.1209.32027-1。用户打开应用看到「无法加载组织设置」。桌面端 UTC 12:07:06.683 和 12:07:16.335 启动本地 codex，分别在 29 和 28 毫秒后报告 phase=policy-read、reason=protocol、retrying=false。包内启动逻辑要求本地后端输出符合要求的 JSON 并正常退出，空输出会进入该错误分支。

经用户授权在既有会话用 scripts/adb-linux.sh 及 RuntimeProbeService 以普通用户无窗口调用一次随包 codex 的 app-server --print-startup-config，沿用桌面启动参数，30 秒上限。19 毫秒后子进程返回 -11（SIGSEGV），标准输出为空，无可解析的组织设置。未见外层 SIGSYS 诊断。只取退出状态和错误类别，未保存设置正文。已清理临时脚本和结果。未重启应用、改账号或网络，未测试 Release。已定位独立后端崩溃，原 GUI 两次未保留子进程退出信号。当前无证据归因于网络，后端自身与 SRT 的责任需同版对照及崩溃位置区分。

### Codex 静态 ELF 程序头地址对照

2026-12-13，同台 Swan Android 16 增量 20261204022939，独立 Runtime Lab Debug，无网络权限、无窗口。使用 ChatGPT 26.1209.32027-1 配方工作目录内同一份 ARM64 静态 codex。通过 scripts/adb-linux.sh 和 instrumentation，在专用空白目录中按原厂七参数运行启动配置读取，普通用户 1000，记录退出状态及响应结构，不保存配置正文。未接入 Next 用户目录或登录信息。

| 运行方式 | 耗时 | 子进程结果 |
|---|---:|---|
| 当前 SRT | 108 ms | 139，标准输出为空 |
| 项目 PRoot | 303 ms | 0，返回 appServerVersion 和 configRequirements.requirements |
| 临时 SRT 信号定位 | 104 ms | SIGSEGV，未映射地址 0x40，指令地址 0xdf10720 |
| 移除定位处理器，仅修正程序头地址的临时 SRT | 105 ms | 0，返回上述启动结构，标准错误为空 |

程序为 ET_EXEC，没有 PT_PHDR。首个 PT_LOAD 的文件偏移为 0，虚拟地址为 0x400000，e_phoff 为 0x40。当前 [加载器](../../../SpatialStudio/spatial-runtime/src/loader.c) 以加载偏移加 e_phoff 初始化 AT_PHDR，本例加载偏移为零，未能从 PT_PHDR 覆盖。崩溃指令在遍历程序头时从 0x40 读取首项类型，尚未完成本地启动。[Linux 6.12 ELF 装载实现](https://github.com/torvalds/linux/blob/v6.12/fs/binfmt_elf.c#L1110-L1119)按覆盖 e_phoff 的可加载段计算地址。临时构建使用已重定位的段虚拟地址加 e_phoff 减段文件偏移，得到 0x400040。单项改动恢复启动，已定位 SRT 加载问题。各组单次耗时只用于区分启动阶段。

已清理专用目录、临时诊断代码和实验库，重新构建无探针实验包并保留数据恢复原 Runtime Lab APK 及库路径。未修改产品加载器或安装 Next，尚未复验用户账户下的组织设置、登录和联网，未测 Release。

2026-12-13 后续交付已将实验通过的地址换算合入 SRT 共用加载器。Next Debug 重新编译运行时、模块边界检查和保留数据覆盖安装成功，未自动启动。应用中心入口、真实账号的组织设置读取和联网结果待用户复验。

## ChatGPT 麦克风请求失败

2026-12-12 Swan，Android 16，固件增量 20261204022939，Debug，用户在 ChatGPT 26.1209.32027-1 点击语音后提示检查网络，旧版也有同一现象。只读包元数据、应用日志阶段名和宿主权限状态，21:52:24.412 显示应用内部 permission_ready，24.689 请求设备及 get_user_media_requested，24.824 启动失败。未取得具体错误码。原宿主未声明 RECORD_AUDIO，AppOps 为 ignore，原 PipeWire 只有播放出口。没有证据证明该次错误源于网络。

同日加入[首次授权与系统输入设置](../../design/desktop/experience/continuity.md#linux-应用麦克风)，沿用单会话 PipeWire 与 ALSA 默认插件，Android 前台持有授权时连接私有套接字，源运行时采集 48 kHz 单声道 S16LE。静态核对合并清单、音频组件和调试供给，Debug 组装及保留数据仅安装成功。未启动或录音。首次授权、已有环境从设置授权、ChatGPT 实际听写、停止与撤权释放待用户测试。未覆盖只使用 PulseAudio 的应用和 Release。

同日用户授权后复验，听写提示缺少麦克风，开始语音提示检查网络。22:26 只读 Android 授权、AppOps、进程、描述符及已有日志。RECORD_AUDIO 已授权且限前台，PipeWire、策略与麦克风进程存在，麦克风助手仅持有监听套接字。22:23:50.936 宿主 microphone 记录 IOException，此后未见录音开始。22:25:00.844 听写发起 get_user_media_requested，22:25:01.129 失败，实时语音没有足够日志区分设备与连接失败。未录音或读取聊天正文。

[Android 16 LocalSocket](https://android.googlesource.com/platform/frameworks/base/+/android-16.0.0_r1/core/java/android/net/LocalSocket.java) 在 connect 中创建描述符，提前设置发送缓冲会触发 [LocalSocketImpl](https://android.googlesource.com/platform/frameworks/base/+/android-16.0.0_r1/core/java/android/net/LocalSocketImpl.java) 的 socket not created 异常。已改为连接后设置，诊断区分连接、缓冲和采集。普通应用 UID 无权直接访问 /dev/snd。[Chromium ALSA](https://chromium.googlesource.com/chromium/src/+/main/media/audio/alsa/audio_manager_alsa.cc) 通过物理声卡枚举输入，另支持指定虚拟 PCM。受管 Chromium 和 Electron 缺省使用 --alsa-input-device=default，经现有 ALSA 默认插件进入 PipeWire，保留显式输入设备。已确认新版 ChatGPT ELF 含该开关字符串，未证明运行时选用了该后端。模块边界、启动规则测试源码编译、Debug 打包及保留数据安装通过，未启动，听写与实时语音分别待用户复验。

同日用户确认听写成功，实时语音仍提示检查网络。只读已有日志，北京时间 22:32:22 至 22:32:29 听写从 first_audio 走到 completed。22:32:35.544 Chromium 报 mDNS responder manager failed to start，22:32:36.951 至 22:33:12.295 宿主再次采集，期间 22:32:37 至 22:32:50 语音 QualityMonitor 连续 14 次报告 no candidate-pair found!。启动时另有 NETLINK bind 权限错误 13。[Chromium 地址跟踪](https://chromium.googlesource.com/chromium/src/+/main/net/base/address_tracker_linux.cc#240)订阅失败会提前返回，[WebRTC 网络枚举](https://chromium.googlesource.com/chromium/src/+/main/services/network/p2p/socket_manager.cc#330)另查默认地址。尚无本地与远端候选统计或 ICE 状态，无法确定是接口枚举、信令还是传输受阻。未启动应用、采集音频或执行联网测试。

进一步核对同版 webview.asar，QualityMonitor 从 getStats 读取 transport.selectedCandidatePairId 并查找对应记录，任一缺失都会输出上述错误，无法由此推断本地候选数。Android 事件日志在 22:32:04.651 及 22:33:09 至 22:33:14 记录应用进程被 SELinux 拒绝绑定 netlink_route_socket，首条和 Chromium 地址跟踪错误对齐。报 mDNS 错误的是另一个进程，未见其直接报 NETLINK bind 失败。22:32:17 的 TLS 连接关闭早于听写成功，未能关联语音请求。[Blink](https://chromium.googlesource.com/chromium/src/+/main/third_party/blink/renderer/platform/p2p/ipc_network_manager.cc#113)要求默认地址在过滤后的接口列表内，[WebRTC](https://webrtc.googlesource.com/src/+/refs/heads/main/p2p/client/basic_port_allocator.cc)仍可尝试通配地址。下一步需区分远端应答未应用、没有候选、候选连通性检查未通过。只需阶段、状态和计数，不记录地址或会话描述正文。

同日 23:07，用户授权复用已打开的 ChatGPT 主窗，Debug Provider 按输入框波形按钮坐标投递一次单击，未新开或关闭窗口。按 network.mojom.NetworkService 持有的套接字与内核 UDP、TCP 表关联，约每 0.4 秒统计一次，覆盖点击前至录音结束后。初次采样时间字段解析有误，点击前已纠正，未重复点击。23:07:15 mDNS 初始化失败，18.180 宿主开始录音，19 至 30 秒共 12 次 QualityMonitor 未查到选中连接，47.511 宿主回到 idle。期间观察到已连接的 UDP 443 和 TCP 443，未观察到该进程持有未连接的 UDP 套接字。[Chromium P2P UDP](https://chromium.googlesource.com/chromium/src/+/main/services/network/p2p/socket_udp.cc#250) 通常通过 Listen、RecvFrom 和 SendTo 工作。采样无法覆盖短命套接字或其他进程，不能由此断言 UDP 被网络拦截。23:03 至 23:04 启动时另有 TLS 重置和 durable WebSocket 重连错误，未和本次语音建立因果关联。

同版 webview.asar 的质量监控启动前会等待麦克风准备和协商结果。常规分支等待 setRemoteDescription 成功，快速连接分支等待候选胜出。日志未显示实际分支。优先查首次接口列表通知及 ICE 端口分配，[Blink 网络管理器](https://chromium.googlesource.com/chromium/src/+/main/third_party/blink/renderer/platform/p2p/filtering_network_manager.cc#78)在首次接口更新前等待通知。无原始 ICE 状态或获选传输记录，尚未确定最终根因。已清理本轮窗口捕获和请求缓存，保留用户窗口，无配置改动，未覆盖 Release。

### WebRTC 本机对照

2026-12-12 23:18 至 23:19，同台 Swan 固件增量 20261204022939，Debug 共享 Guest，Chromium 153.0.8010.36-8。用户要求最小 demo。通过项目 ADB 与 launch-guest-app-linux.sh 启动临时 Python 服务和独立浏览器配置，先后各一个窗口。本机 UDP 回显均通过。页面建立两个 RTCPeerConnection、只收音频的收发器及数据通道，互换 SDP 和候选，每组最多等 10 秒，未请求麦克风。基线与对照均出现 NETLINK 绑定和 mDNS 初始化失败，均收到接口列表通知，日志没有列表长度。

| Chromium 配置 | 无 STUN | 仅本机 STUN |
|---|---|---|
| 默认 | 两端均 gathering/new，候选和配对均 0 | 两端仍为 0，服务端未收到请求 |
| 仅增加 --allow-loopback-in-peer-connection | 两端仍为 0 | 收到 3 次请求，两端各 1 个本地候选、1 个远端候选、1 对已选连接，complete/connected，数据回显成功 |

默认 Chromium 在本地独立复现 ICE 候选收集停滞。提供回环接口和本机 STUN 足以恢复本地连接。回环对照不能替代真实网卡，不能证明外网连通、ChatGPT 的内置 Electron 走完全相同的分支或 NETLINK 为唯一原因。已确认两次浏览器退出并清除临时脚本、报告与独立配置目录。未修改产品、用户窗口及默认配置，Release 未验。

### WebRTC 默认接口修订

2026-12-12 23:25 至 23:37，Swan Android 16 固件增量 20261204022939，Debug。经项目 ADB 入口以 Guest UID 1000 无窗口测得 getifaddrs、if_nameindex、NETLINK_ROUTE bind（含组 0）、RTM_GETLINK 均返回 EACCES。RTM_GETADDR 得到 9 条地址记录，两个非回环 IPv4 均可本机收发 UDP，SIOCGIFFLAGS 和 SIOCGIFINDEX 返回有效信息。受管只读订阅适配后按 Chromium 顺序读得 9 条地址、4 个接口，触发通知文件属性变化后收到更新，普通 bind 仍返回 13。未切换真实网络。

[实现](../../design/platform/GUEST-IDENTITY.md#普通应用网络接口发现)经 Debug 组装、模块边界、保留数据安装。安装后后台启动服务被系统拒绝，经工作台正常入口启动再打开一个临时独立配置的 Chromium 153.0.8010.36-8 窗口。默认 RTCPeerConnection，不带回环参数，不配 STUN，不申请麦克风。两端均产生 host UDP 候选，状态 complete/connected，getStats 各 2 个本地、1 个远端、1 个候选对、1 个选中记录，数据通道双向回显成功。仅关闭自有 demo，清除临时配置、脚本、探针及捕获。浏览器栈符号化出现打开适配库路径失败的警告，实际互通已确认。

应用中心打开原 ChatGPT 26.1209.32027-1，进程映射中确认适配库已加载。窗口按钮点击投递后未见本次录音开始，窗口随后进入后台，用户选择稍后自行验证。未确认实际语音通话、外网 UDP 或 Release，不能将本机数据通道的成功计作语音通过。

---

[前篇：Codex、DeepSeek Harness 与应用入口](agents.md) · [后篇：ChatGPT 加载与拖选延迟](latency.md)
