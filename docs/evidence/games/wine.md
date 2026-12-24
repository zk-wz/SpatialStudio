# Wine 会话、Z 盘与融合版

[游戏、帧率与 Wine](README.md)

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
