# Chromium 启动、沙箱与图形（2）

[浏览器与网页视频](README.md)

## Chromium启动耗时分段诊断

2026-10-14，用户报告点击应用中心Chromium或点击超链接后等待出窗很久，要求区分应用启动、设备容器延迟与定时开窗。本轮只分析并采样，不修改运行代码、启动参数、PRoot、GPU、应用供给或设备系统设置；Debug客户端现场为1.0.29、Chromium实际安装153.0.8010.36-5，PRoot会话已RUNNING约160秒，浏览器首次启动前没有存量Chromium窗口，PulseAudio尚未在本会话注册。完整矩阵0次，正常app_center_open入口1轮，确认链接来源后补1轮浏览器未运行时的xdg-open及同窗口的已运行转交/直接调用对照；两组串行、最大1个自建窗口，不重启或关闭用户窗口。

下表从同一设备日志的事件时间计算；零点为ADB诊断请求前取得的设备时间，入口首段包括ADB调度，不能视为精确手柄点击计时。Surface轮询直到12.37秒才观察到目标，这包含采样工具开销；真正Host首帧由frame_presented日志定位在9.407秒，不能用轮询完成时间夸大产品延迟。

| 事件 | 相对请求秒数 | 说明 |
|---|---:|---|
| 音频启动命令发送 | 1.172 | 之前有入口解析与离线环境准备；各项占比未细分 |
| 音频等待结束 | 4.173 | 常驻命令等待Exit，精确3000ms后TimedOut |
| Chromium启动命令发送 | 4.180 | 在音频等待后才执行 |
| Wayland顶层角色创建 | 7.082 | 尚无首块图像，不能称窗口内容已就绪 |
| 首次图像提交触发容器请求 | 9.219～9.220 | native container_size_requested与Host请求相邻 |
| 容器打开调用返回 | 9.260 | open请求span约38ms；不等同头显最终合成 |
| Android Surface创建/attach | 9.369～9.370 | 首次图像后约150ms |
| Host首帧呈现 | 9.407 | 首次图像后约187ms |

事实：Chromium命令已发出后约2.90秒创建Wayland顶层角色，再约2.14秒提交可呈现图像；应用命令至首图合计约5.04秒。此时序支持延迟主要在前置音频与应用初始化，未显示拿到可呈现图像后又长时间等待设备容器。不能据此拆出PRoot、动态链接、字体/资源读取、浏览器服务或软件渲染的成本，也不能宣称5秒不可优化。本轮是已有会话内的新浏览器进程，不是清系统文件缓存的冷启动基准，没有P50/P95或重启首会话统计。采样后Android宿主PID发生变化且测试窗口消失，PixelCopy未取得该目标；未重开凑截图，窗口内容、头显出窗时刻和最终合成未直接目视证明。已有首帧/Surface日志属于对应证据，不能代替最终像素。

代码责任链为StoreController.open→resolveInstalledLauncher→prepareStoreLaunch→GuestAppLauncher→RuntimeSupervisor；首次开窗来自wayland-core handlers.rs的真实buffer commit→on_window_request→CompositorHost主线程post→SpatialWindowHost.openLinuxWindow，无定时开窗。当前等待首图是为了应用自然尺寸、父子关系及首次配置，并非等待整个浏览器或网页加载完成。自然尺寸调整后的500ms settle只约束后续resize处理，不延后此处容器请求；SpatialWindowHost的postDelayed用于已有容器恢复，非首次启动。

GuestAppLauncher的launchArgvResult统一等命令Exit最多3000ms，超时不杀进程；ensureAudioSidecar先同步调用此接口，PulseAudio使用--daemonize=no，因此首次音频启动会占用3秒前置预算。已注册音频时直接返回，本项不是每次点击都必然发生；服务真实就绪时间尚未测量，优化节省量不能直接承诺完整3秒。Chromium自身同样等Exit3秒，但窗口事件独立派发，此等待主要控制请求反馈和starting状态，不额外串联在首帧后。当前Started仅证明fork取得PID，并非exec成功或Pulse socket可用，不能直接以Started取代实际服务就绪验证。

每次应用中心点击重新刷新本地desktop/包目录，ensureProvisioned也重复读取APK中的guest程序字节并与安装目标全量比较，检查应用默认配置和marker；已存在的keyring与GPU marker只是本地检查，本轮没有下载、重装或密钥初始化记录。重复准备应按APK资产版本、rootfs版本和会话生命周期缓存，执行前仍验证实际入口身份及关键文件；不能跳过签名校验或把失效入口当成功。应用内部通过xdg-open或desktop Exec打开链接通常直接进入Guest默认浏览器，不经过StoreController的上述Host点击准备；同实例同profile能否复用、默认浏览器是否正确、是否丢失激活请求须核对实际链接来源。用户已确认链接来自Linux应用；实际xdg-mime查询http/https的默认处理器均为chromium.desktop。补测xdg-open调用已完成，下列对照不经过StoreController；从自有Guest脚本中的时间开始计算，排除Debug launcher准备脚本时的音频等待。仍未直接操作用户VS Code/QQ里的原链接，不能把音频3秒等待归为全部超链接慢的原因。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：本轮不调整固件或资源限制 | 首图到Host首帧约0.19秒，无多秒容器瓶颈证据 |
| PRoot | 待查：分离启动文件访问与系统调用跟踪成本 | 会话已运行，浏览器命令至首图约5秒 |
| Linux公共环境 | 修复：用实际音频服务就绪代替等待命令退出 | 首次音频前置精确等满3000ms，未实施 |
| 共享平台 | 修复：按版本和生命周期复用准备结果 | 每次点击重复目录刷新与程序字节比较，未实施 |
| 应用自身 | 待查：采集初始化与同实例转交的内部阶段 | 首图仍需约2秒，已运行直接转交也约2秒 |

Linux链接补测使用同一个浏览器配置和公开百度HTTPS测试地址，未操作用户页面或恢复提示。Debug客户端仍为1.0.29，正常产品环境的Guest脚本直接调用/usr/bin/xdg-open；浏览器未运行时，脚本调用至Wayland角色创建约3.406秒、首图提交约5.226秒、Surface约5.373秒、Host首帧约5.403秒。实际PixelCopy已查看，百度页面正常，右上角显示此前宿主重启留下的未正常关闭恢复提示，未点击恢复、清数据或更换profile。

浏览器已运行时再次xdg-open，同一windowId与peerPid保持，无新toplevel_created/container_open，脚本结束时原浏览器窗口仍存活；转交命令exit=0的实际Guest日志耗时约3.151秒，之后同窗帧更新约3.280秒。为了区分默认处理器查找与浏览器转交，再在同窗直接执行/usr/bin/chromium加同一公开URL，exit=0约2.014秒、随后帧约2.371秒，仍无新容器。两次是顺序单样本、环境负载未严格控制，因此只能支持默认应用路径和新浏览器调用本身都有成本，不把约1.14秒差值视为xdg查找的精确因果耗时或保证收益；Host frame_presented不直接证明具体网页已完成加载或头显焦点成功。Chromium调用诊断同时记录大量stack_trace_posix文件打开警告，初次还有GPU初始化退出错误，属于进一步归因候选，不能按错误数推导耗时占比或通过隐藏日志代替修复。

链接对照结束正常关闭唯一自建窗口，窗口清单确认无Chromium，最初xdg-open命令正常exit=0；精确移除14个自有查询/计时脚本与输出，没有清用户配置、浏览记录或系统缓存。冷/热链接元数据与清理回执保存在忽略目录，不保存用户URL或正文。本轮给出诊断与候选，不修改运行实现或宣称优化已通过复验。

优化优先级：先消除音频前置固定退出等待，保持失败可观测和音频能力；再按代次缓存重复离线准备，保持入口和维护互斥语义；最后在固定配置下对浏览器启动做有界CPU/文件访问归因。常驻预热浏览器可能降低重复链接的冷启成本，但占内存/CPU并改变进程寿命，尚未作为产品默认。提前显示占位只能改善等待反馈，不能缩短首帧计算；已按后续需求在真实首个空提交时实现旋转占位，并保留自然尺寸和明确父子关系，见[旋转占位](../home/windows-3.md#linux窗口旋转占位与首帧切换)。

2026-10-14联网读取PICO官方中国大陆中文索引与生命周期页失败，全球中文及中国大陆英文索引也失败；全球英文[llms索引](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)可读，声明PICO OS6.1语料，实际目标设备为OS6.2。由索引进入生命周期与打开/关闭WindowContainer页面均不可读，本轮不宣称新的官方容器时序保证，不更改PICO接口；以上耗时依据真机日志和当前实现。忽略目录tmp/chromium-startup-20261014保存脱敏事件、版本和测量脚本，无页面正文、输入正文、链接参数或凭据。无Android Release验证，问题P6.3-010-I11保持待定位。

## Chromium 启动时路径解析栈溢出

2026-12-16，Swan 6.3.2，Android 16 BQ2A.260122.002-BP2A.250705.008，SpatialStudio Debug 1.0，Chromium 特供版 153.0.8010.36-8。用户点击后没有窗口。14:15:10、14:16:08、14:16:42 的三次 /usr/bin/chromium 启动均在约 3 秒结束退出等待，约 5.2 秒收到进程退出信号 11，未见对应顶层窗口创建。会话的 stack_trace_posix 警告在历史成功启动中也出现过。

获准单次诊断后，经 scripts/adb-linux.sh 和 RuntimeProbeService 的 LAUNCH_ARGV 在现有会话以普通用户运行一次包内启动器，沿用地址监控库。临时 Python 父进程只跟踪本次子进程和线程，限时 25 秒。主线程首个 SIGSEGV 为 SEGV_MAPERR，PC 0x40000154e8 位于 libspatial_runtime.so，SP 0x75d2ac9b00，故障地址 0x75d2ac9b60。对照本机 Debug 的 LLVM 反汇编，map_name 入口预留 0x60、0x3000 和 0xf0 字节，故障指令 str x0, [sp, #0x60]。分配前栈指针 0x75d2accc50 位于两侧有保护页的 16 KiB 可写区 [0x75d2acb000, 0x75d2acf000)，写入落在下界以下 5280 字节。vfs.h 中该函数包含三个 PATH_MAX 数组。

直接故障是路径解析耗尽当前栈。结合 dispatch.c 对 SIGSYS 的 SA_ONSTACK 处理，优先核对客户备用信号栈，尚未取得注册调用或版本对照，不能确定引入故障的提交。已传递原信号并停止跟踪，确认本次浏览器进程退出，删除临时诊断输出。诊断期间没有重启会话、清除资料或改动产品。

后续按[调度栈使用](../../design/platform/runtime/lifetime.md#调度栈使用)将内部文件操作等分派到固定 128 KiB 工作栈，空闲栈最多缓存八个。ARM64 反汇编已核对保存、切换和恢复 SP，64 KiB 与 16 KiB 备用栈文件访问用例已编译。Debug 组装及模块边界检查通过，保留数据安装后，用户手动复验确认 Chromium 特供版启动成功。Go 小栈、并发及派生进程专项仍待验证，Release 不在本轮范围。

---

[前篇：Chromium 启动、沙箱与图形（1）](chromium.md) · [后篇：Chromium 硬解接入与播放（1）](decoding.md)
