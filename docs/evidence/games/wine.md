# Wine 会话、Z 盘与融合版

[游戏、帧率与 Wine](README.md)

## 融合版客户区右侧和底部裁切

2026-12-29，PICO OS 6.4.0、Android 16、普通 Debug，通用环境 261222，原有 Proton ARM64 前缀，应用中心融合版 4.1-2。用户截图仅显示退出袋的一部分，右侧和底部缺失。通过应用中心串行各开一个共享窗口，不改前缀、存档、游戏分辨率或系统缩放。启动调用在出图前已返回 `Command:TimedOut`，以下按实际窗口、像素回读、合成帧和进程退出判定。

游戏提交 1920×1080 客户区和 1928×1114 外框。旧窗口以空间显示目标作为固定窗口绘制上限，放大后的内容被右下边界截断。按[固定窗口的显示与指针约定](../../design/platform/runtime/execution.md)区分完整内容尺寸和空间显示尺寸后，显示目标仍约 2150×1243，实际菜单能同时看到右侧的「更新公告」「设置」、完整的「退出」和底边文字。公告面板内的滚动区域与窗口外沿是两处不同边界。没有改写游戏内容。

同一菜单各取约 16 秒稳定区间。原包取得 1027 帧，62.50 帧/秒，合成耗时中位和第 95 百分位为 4.435、6.680 毫秒；修正尺寸、未启用 Vulkan 复制的对照包取得 968 帧，62.52 帧/秒，4.123、6.119 毫秒。两者帧间隔中位和第 95 百分位均为 16、18 毫秒，均未见超过 33 毫秒的间隔。窗口与游戏进程均已退出。只说明工作台实际提交的菜单帧，不是关卡中的游戏引擎帧率，也不是头显刷新率。

## Proton ARM64 首次初始化

2026-12-29，PICO OS 6.4.0（20261221031107，Android 16，内核 6.12.58），普通 Debug 主 APK，通用环境 261222，本地 Wine 261228。应用中心在头显下载融合版 4.1-2 的九卷共 920870250 字节，安装后可打开。原来没有默认前缀；首次打开报 4013，准备命令退出 78。会话先记录外部 SIGSYS（374，标记 0），随后配置 Wayland 驱动的 Wine 子进程退出 -31。留下初始化中标记，未生成注册表，没有游戏进程或窗口。这不是 Wayland 提交失败。

[固定版 Valve Wine](https://github.com/ValveSoftware/wine/blob/957ac7cfa4f533fe995b3cccdddf9646b25f16f0/dlls/ntdll/unix/uffd_tmp_defs.h#L6-L10) 将非 x86-64 的 `__NR_userfaultfd` 一律定义为 374。同批 ARM64 `virtual.o` 反汇编确认 `virtual_init` 向 `syscall` 传入 374。ARM64 的该接口实际为 282，374 在[未分配区间](../../design/platform/runtime/execution.md#内存策略查询)。[Wine 的可选内核写跟踪](https://github.com/ValveSoftware/wine/blob/957ac7cfa4f533fe995b3cccdddf9646b25f16f0/dlls/ntdll/unix/virtual.c#L414-L437)在系统调用返回错误时保留普通写跟踪。SRT 恢复空号的 Linux 错误语义，不把 374 改派至 282，也不改头显权限。

修订版普通 Debug 保留数据覆盖安装，设备与导出 APK 摘要一致。原 SRT 入口启动的普通 UID 1000 进程调用 295、374、402，均返回 -1，错误号为 38，进程正常退出。用户同意原位恢复后执行受管准备命令，创建注册表和目录，不再收到 374 信号。接下来 `wineboot.exe --update` 退出 1，准备命令退出 78，两个系统目录仍为空，未启动游戏。没有新增 Android 崩溃记录。

同一前缀和会话内，引导和命令解释器均在加载 `ntdll.dll` 时报告 `.text`、`.hexpthk` 最终保护失败，随后栈溢出。目标 PE 的重定位表包含代码节内地址。数据分区未标记 `noexec`。同 UID 对同一文件页做三组读写转只读可执行的对照，不执行页内代码：未改动的私有文件映射成功，向私有映射写回相同字节后失败（EACCES），直接读入匿名页后成功。结果与[内核对已修改文件映射的独立检查](https://github.com/torvalds/linux/blob/v6.12/security/selinux/hooks.c#L3870-L3885)一致，未取得指明具体规则的拒绝日志。另测 282 的仅用户态请求返回有效句柄，随即关闭；这不代表写跟踪的全部特性可用。

在原会话用临时目录隔离候选核心和测试前缀，复用已安装的其余运行库。[装载修正](../../../upstream/patches/wine/0004-arm64-virtual-memory.patch)后，ARM64 目标文件传入 282。版本命令返回 Windows 10.0.19045，退出 0。另用受管准备入口执行原位更新，`system32` 和 `syswow64` 分别有 811、853 个条目。离线编译的无窗口 x64 程序加载 `libarm64ecfex.dll`，D3D11、D3D12 创建设备均返回 S_OK；x86 程序加载 `libwow64fex.dll`，D3D9 取得硬件适配器能力。两者识别 Adreno 840、Turnip 26.3.2，退出 0。已回收临时程序、前缀和服务套接字。该验证不含交换链呈现、声音或游戏。

同一普通 Debug 经应用中心从 261228 更新至 261229。设备端、Host 已提交记录和应用详情一致。对中断的默认前缀执行受管原位恢复，准备命令退出 0；两个系统目录分别有 811、853 个条目，转译模块、图形部署和字体配置就位，初始化中标记已消失。未清空前缀或重装游戏。

## 融合版首帧

同一头显、通用环境和 Wine 261229。应用中心打开融合版 4.1-2，Unity 2022.3.62f1c1 识别 D3D11 和 Adreno 840。初始顶层窗口在附着内容前被客户销毁，随后创建 5 个 dma-buf；超过 210 秒没有第二个顶层窗口或已呈现的游戏帧。Windows 枚举显示游戏主窗口仍有可见标志。播放流未静音但输出峰值为零，不能算有声。

在相同入口环境下只汇总协议和线程事件。先销毁顶层角色、父面及子面关联，随后客户区提交 `attach → frame → commit`。8 秒和 18 秒两次记录均为 54 次显示同步、54 次回调完成及另一次未完成的绘图请求。主线程停在无限等待。两轮均在原生角色及已登记窗口为空后经产品停止入口回收，无新增崩溃。固定版 Smithay 在解绑时把同步位重置为真，提交仍要等待不存在的父事务；合成器也没有为这类子面安排绘图许可。

实验版合成器允许已解绑子面独立提交并按原节拍回调。无窗口协议对照通过同步等待、解绑、按序通知、重绑后再次等待及销毁；融合版开始计算帧率，但 78 秒内仍无可见游戏窗口。该方案只在画面不可见时继续绘制，不解决窗口丢失，未保留。

[Valve Wine 创建 Vulkan 表面](https://github.com/ValveSoftware/wine/blob/957ac7cfa4f533fe995b3cccdddf9646b25f16f0/dlls/win32u/vulkan.c#L2252-L2262)后设置像素格式。[窗口更新](https://github.com/ValveSoftware/wine/blob/957ac7cfa4f533fe995b3cccdddf9646b25f16f0/dlls/win32u/window.c#L2146-L2171)可以在客户区由显卡绘制时撤掉 GDI 画布。[Wayland 驱动](https://github.com/ValveSoftware/wine/blob/957ac7cfa4f533fe995b3cccdddf9646b25f16f0/dlls/winewayland.drv/window.c#L455-L482)此前遇到空画布就销毁父面，连同仍可见的顶层窗口一起拆除，与现场切换序列相符。

2026-12-29，同一头显和通用环境，普通 Debug 主 APK（SHA-256 前 12 位 `621a7a56790a`），使用原来的合成器和[修正后的 Wine Wayland 驱动](../../../upstream/patches/wine/0005-wayland-client-parent.patch)。在已安装游戏详情确认更新，头显从本地 HTTPS 收到 194099200 字节，应用中心、Guest 和 Host 均确认 Wine 261229-1。首次正常打开在原前缀完成升级，准备命令退出 0，未重新初始化。再次打开不再进入升级。

两次均从应用中心打开融合版 4.1-2，每次仅一个窗口。`Command:TimedOut` 表示等待常驻命令退出超时，未据此重启。实际窗口为 2151×1243，启动黑帧后显示中文更新说明和主菜单，出现 dma-buf L1 纹理更新和呈现事件。同一进程加载 ARM64EC FEX、D3D11、DXGI、Wine Wayland、Vulkan 及 Turnip。ALSA 通过 PipeWire 播放，唯一输出流未静音，输出监视端 145920 个样本峰值 9613，麦克风未启用。未验证佩戴听感、关卡或帧率。

首次从宿主关闭窗口，关闭记录为 `client_disconnect`，启动器收到信号 15。第二次只向已核对的游戏窗口点击「确定」，实帧切换到主菜单；点击游戏「退出」后启动器返回 0，无关闭升级。两次均无剩余游戏窗口、Wine 进程或新增崩溃记录。保留已安装游戏和当前前缀，清理本次旧开发运行库及传输缓存。

## Wine当前能力验证

2026-11-12，当前维护链路为QEMU/Wine/DXVK/Turnip，普通Debug的Wine261112-3及融合版4.1-1经用户完整验证通过；GPU同步、原缓冲下的音频主循环和TLS配置修订均为当前采用内容。未采用的执行/纹理/编译候选及历史采样工具不进入维护树；启动与场景加载性能、LOW_MEMORY及完整矩阵仍开放。事实与复现范围见[当前能力](../../research/runtime/wine-windows-compatibility.md)和[干净安装及配置修订](../baseline/upgrade/patches.md#wine独立实例干净安装及配置窗abi修订复验)。

## Wine 虚拟 Z 盘

2026-12-13，Swan 6.3.0、Android 16/API 36、系统构建 20261204022939、通用 261125、原 Wine 261204。用户报告 VS Code 打开主目录后全系统逐渐变慢，[原枚举](../development/extensions.md#vs-code-主目录文件枚举)曾经从受管前缀穿过 dosdevices/z: 进入 /sys。此次在单 PRoot 中使用受管 Wine 11.21 的独立临时副本和新前缀，沿用 QEMU、WoW64 和设备原有库。测试只在临时目录写入自有文件。

直接把 Z 盘路径转换成 / 时，主机混合大小写能访问，设备两种位数的小程序均能启动，GetLogicalDrives、GetDriveType、QueryDosDevice、GetDiskFreeSpaceEx 和 C 盘访问成功，但混合大小写的 Z 盘路径找不到 /opt。核对 [QEMU 10.0.13 的 -L 路径选择](https://gitlab.com/qemu-project/qemu/-/blob/v10.0.13/util/path.c)发现其优先命中 x86 运行库中的 /。调整为从 Guest 安装目录 /opt 向上一级取根，Windows 侧保留 DOS 名称查找，winepath 返回 Unix 路径时消去内部前缀。两种位数的 PE 均从 Z 盘启动并退出 0，混合大小写的路径判断后成功写文件，dir 列出 Guest 的 opt、home 和 run，winepath 正反向转换得到 /opt/spatial-wine 和对应 Z 盘路径。直接对 z: 执行 find -L 只返回一个普通文件。已清理头显临时运行库、前缀和测试程序。

最终 [Wine 261213](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-wine-261213) 为 219422720 字节。主机把安装脚本的系统和主目录定位到隔离目录，260815 与 261204 两个来源均通过 apply 和 verify，默认链接、旧前缀、非根自定义目标、已移除和同名普通文件按预期处理。GitCode 发布与匿名完整下载复核通过。已安装游戏的最低版本低于原 Wine，使用一次性 Debug 入口请求 261213，原有能力确认、下载、安装和账本提交完成，通用仍为 261125。随后移除临时入口，Debug 1.0.64 组装、模块边界、保留数据覆盖安装通过。旧运行库保留，不调整应用最低要求。

最终 Debug 中，原默认前缀 z: 为 23 字节普通文件，c: 仍可访问。直接在前缀运行 find -L dosdevices 返回 1992 项，0.10 秒退出 0，Z 盘后代为零。直接从主目录启动原 npm 发现参数的 rg --files --hidden --no-ignore --follow，保留原有非 Wine 过滤项，不传 Wine 排除项。1.46 秒返回 21 项，Z 盘后代和循环均为零。退出码 2，1052 条均为原有路径不存在错误，与加排除时一致。未清理用户文件，未测长时间切换焦点及其它卡顿来源。已安装的 VS Code 修订 9 仍保留其专用规则，上述两次命令均未经过该规则。未进行 Release 验收。

补充图形检查未通过。Debug 1.0.64 中魔女的夜宴只登记为已安装本地入口，应用中心打开返回 Command:TimedOut，后续实际生成 2151×1265 窗口，有标题栏和菜单，正文持续白色。该 desktop 的参数未指定 32 位 DXVK，进程映射为 Wine 内置 i386 D3D9。关闭后按原配方参数通过诊断入口单独复验，映射确认程序、SysWOW64 D3D9、261213 Vulkan 和 Wayland 库，容器登记成功但无可用 Surface，不能确认主菜单。两次启动路径不同，尚不能把显示问题归因于盘符或 DXVK。已关闭测试容器，第二次按映射核实后仅终止残留的测试游戏进程，确认 QEMU 测试进程退出，默认 Z 盘仍为普通文件。

## 融合版缩放后尺寸交替

2026-12-13，Swan 6.3.0、Debug 1.0.64、Wine 261213，用户报告在 Shared 使用放大镜或直接调节外框后，游戏窗口持续瞬间改变大小。只读原窗口和 Surface 日志，窗口应用 ID 为 plantsvszombiesrh.exe，Surface 有效且已有内容。01:42:50.217 至 01:42:50.251（UTC+8）同窗输出 1796×1038 → 2003×1157 → 1796×1038，三次渲染预算均为 2151×1243。现场未主动操作用户窗口。

旧路径在 Android 最新输出尺寸变化时，按最新输出倍率反算上一次提交的物理正文，再将结果用于 Surface 布局。该反馈路径可以把旧帧按不同尺度反复解释。修订后由合成器同帧提供渲染与输出两套正文矩形，Shared 固定窗口直接使用渲染矩形投影，截图和 Full 仍使用输出矩形。Debug 组装、模块边界和 WindowResizePolicyTest 七项通过。上述数据来自修复前，修复后真机缩放待验。

## 融合版 Wine 重新加载后无声

2026-12-13，Swan 6.3.0、Android 16/API 36、Debug 1.0.64、通用 261125，用户反馈 Firefox 有声但融合版无声。扬声器媒体音量 8/15，未静音。Wine 261213 默认前缀已选 ALSA，游戏当前日志显示 FMOD 无法初始化设备并进入无声模式，PipeWire 没有播放流。实际游戏 QEMU 参数中仅保留运行库、旧 Pulse 路径和 Unix 模块目录，缺失由 APK 提供的 amd64 libasound.so.2 所在目录。Wine 加载器重设了最初入口传入的搜索路径。

首次保留游戏运行并另起测试前缀时，01:59:50 系统以 LOW_MEMORY 结束 SpatialStudio，游戏及第一次对照中断。额外进程增加内存占用，未能量化各项贡献。随后串行测试，复用临时前缀和同一个无窗口 64 位程序，原版加载 winealsa 返回 c0000135，waveOutGetNumDevs 为零；只在 Wine 两个重新加载脚本中补回共享组件的私有库目录后，驱动加载成功，枚举、打开、写入及回收播放缓冲均成功，32 位播放程序也退出 0。已移除设备临时运行库和前缀。

[Wine 261213-1](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-wine-261213-1) 完整归档 219381760 字节，隔离目录首次和 261213 来源均通过 apply、verify，GitCode 发布和匿名完整下载复核通过。临时 Debug 入口仅请求既有能力工作流，确认从 261213 升级，Host 与 Guest 记版均完成。移除入口后，最终 Debug 组装、模块边界和保留数据安装通过。应用最低要求未变，未进行 Release 验收。

从应用中心重开融合版 4.1-2，启动调用先返回 Command:TimedOut，随后真实窗口显示图鉴。原前缀 Z 盘仍为 23 字节普通文件。游戏进程映射 winealsa.so、libasound.so.2、ALSA PipeWire PCM 插件和 libpipewire，当前日志没有 FMOD 初始化失败。PipeWire 唯一输出流与 spatial sink 均 running 且未静音，麦克风源 suspended。只在输出监视端统计 48 kHz 双声道 S16 峰值，加载黑屏期为零，图鉴画面 96256 个样本峰值为 7084，未保存音频。Android AudioFlinger 对应 UID 轨道 active、未静音且服务帧计数前进。证实游戏输出非静音，实际佩戴听感由用户确认。保留当前游戏会话。

---

[前篇：osu! 安装、帧率与实际输出](osu.md) · [后篇：Windows 游戏的编码、启动与字体](compatibility.md)
