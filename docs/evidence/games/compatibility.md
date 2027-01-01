# Windows 游戏的编码、启动与字体

[游戏、帧率与 Wine](README.md)

## 魔女的夜宴安装路径编码失败

2026-12-02，用户在Debug应用中心手动安装魔女的夜宴2023.07.21-1。既有现场日志显示完整合集7553850312字节HTTP 200、93.6秒下载完成，随后应用合集内部标准包7071856352字节已进入本地仓库及pacman缓存，包计划进入提交阶段，但12:33:09返回7006 libarchive error。包服务stderr明确报告“Pathname can't be converted from UTF-8 to current locale”；ALPM日志未出现该次transaction started，设备当时剩余46GiB，不是下载、外层摘要、16GiB预算或存储不足的已知失败。只读目录确认Guest存在/usr/lib/locale/C.utf8/LC_CTYPE，监督器默认LANG=C.UTF-8，而包服务入口没有调用setlocale。GNU libc [locale初始化说明](https://ftp.gnu.org/old-gnu/Manuals/glibc-2.2.5/html_node/Setting-the-Locale.html)明确C进程启动默认C locale，环境变量不会自动激活库函数的字符集。因此在公共包服务进程启动时明确设置LC_CTYPE为C.UTF-8，保留其它locale类别、包路径、摘要、依赖及事务约束。本轮原生包服务、模块边界及Debug组装通过，APK内包服务与本轮编译字节一致，覆盖仅安装成功。未重试、未启动Guest、未修改或清理缓存，实际安装和运行仍待用户复验。

## 魔女的夜宴打开无响应

2026-12-02用户手动复验安装，ALPM日志12:43:32开始事务，12:48:05安装魔女的夜宴2023.07.21-1及共享入口包，事务完成及后置钩子正常；之前I01的UTF-8路径安装失败已复验通过。用户12:49点击打开，Wine预备入口237ms退出0，正式入口12:49:45.160开始，12:49:54.254退出1，未见对应游戏窗口或仍运行的Wine/QEMU进程。当前共享启动器关闭Wine错误日志，session-output没有该次退出的具体错误；确认已安装指定EXE但未证明缺失何种运行依赖或其他根因，不猜测架构或加载超时。需受控最小诊断或用户进一步证据。


用户明确授权一次最小诊断启动后，在原有Debug会话、普通用户、Wine261112-3与原prefix下，仅复制公共启动器到独立临时脚本，将WINEDEBUG从关闭改为仅错误输出，仍使用指定原EXE与相同工作目录。12:54:32启动，12:54:43退出1，没有出窗；重复905次“Got unexpected trap -1”，最后Wine报告异常处理栈溢出。临时脚本已经从设备及主机删除，未重置prefix、未修改正式启动器、未再次启动。只读确认该prefix的syswow64目录为空且运行库含i386 kernel32.dll；尚不能仅据目录认定其为退出根因。本次直接证据指向异常处理链，详见[公共转译分析](../../research/runtime/wine/integration.md#2026-12-02-32位应用启动的异常信号)。

2026-12-02用户在本地Wine261202上手动复验。Host和Guest版本记录均为261202，验证标记存在。14:09:59预备入口退出0，正式启动于14:09:59.719提交，14:10:09.351以退出码1结束，期间无新窗口，检查时无Wine或QEMU进程。正式启动期间session-output无新记录，已有trap=-1与栈溢出来自此前261112-3诊断，261202这次退出的具体原因待定位。

同日用户再次手动点击打开。Wine预备入口224ms退出0，正式启动于14:15:52.568开始，14:16:01.919以退出码1结束，约9.35秒。检查时没有Wine或QEMU进程，正式启动期间没有新会话输出。两次复验均无窗口，当前退出原因仍待Wine错误日志。

同日用户授权Agent启动一次。14:18:17.485在原Debug会话由现有结构化argv入口启动指定EXE，临时复制的受管启动器仅开启Wine错误输出。14:18:27.135以退出码1结束，耗时约9.65秒，未出窗。新增日志中未见旧版连续出现的trap=-1，仍有一次Wine virtual_setup_exception栈溢出。该次复现确认启动故障仍存在，栈溢出前的触发原因尚未确定。结束后相关进程自然退出，设备和主机临时启动器均已移除。

2026-12-02 Swan 6.3.0 Debug，用户授权继续运行排查。23:30:51.940以相同Wine261202、prefix和指定EXE启动一次，仅开启异常和模块加载追踪。23:31:12.973退出1，无对应窗口。首次异常是WOW64线程在wow64cpu.dll+0x1211触发c0000005，同一异常派发905次，末尾栈溢出。配方对应Wine 11.21 DLL的REA静态证据ev_4b9b3fe0add76574ec9b2dc679d67e9173261a132d3e5584cce3eb372dacaeda将偏移解码为IRETQ。Linux x86-64 ABI给32位用户代码段分配0x23，Wine使用该选择子，锁定QEMU初始GDT缺该描述符。此证据缩小到WoW64模式切换，候选修复的实际效果待复验。

Wine261202-1以同一Debug本地安装流程完成apply、verify及Host和Guest记版。23:38:03.907按应用配方argv启动，23:38:14.575退出1，未出窗。为区分原IRETQ故障与新失败，追加一次独立追踪。该次已无旧访问异常派发及栈溢出，QEMU在i386_tr_init_disas_context触发CODE64与HF_CS64_MASK比较断言。说明已进入兼容模式译码，锁定版本在x86-64用户态将CODE64固定为真，仍需使用实际翻译块标志。

Wine261202-2同样通过本地Debug安装的apply、verify及Host和Guest记版，通用环境261125。23:44:55.051由现有结构化argv启动入口调用一次带追踪的同版启动器，原Prefix、目标EXE及工作目录一致。23:45:06.919退出53，未出窗。追踪确认EXE与32位ntdll已加载，原QEMU断言没有重现，Wine加载32位kernel32.dll返回c0000135。只读检查确认现有Prefix没有SysWOW64的kernel32.dll，所装运行时包含i386版本。Wine 11.21加载器在该错误处结束实际进程。[Wine上游源码](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/ntdll/loader.c#L4145-L4149)

23:45:55使用独立临时Prefix和同一EXE复验。Wine自身引导更新生成SysWOW64文件并运行32位rundll32，现有用户Prefix未执行更新。游戏加载32位kernel32及内置D3D9，在真实Wayland窗口中呈现白色内容区，日志反复报道WineD3D无法创建OpenGL上下文。对自建测试窗先请求正常关闭，未退出后只结束该测试应用。

23:50:03在同一临时Prefix中仅将32位d3d9.dll切换为现有扩展包内的DXVK 3.1.1。日志记录加载native D3D9、Vulkan设备Adreno 840、Turnip 26.2.2及1920×1080 Vulkan swapchain。23:51:02首次窗口Surface取样仍白，23:51:42取样显示完整简体中文标题及开始游戏、载入进度、系统设置等菜单。窗口原生标题和菜单栏部分文本是方框。保留原游戏文件，输入、声音、存档、正式应用中心入口及Release尚未验证。[DXVK的32位DLL部署及D3D9依赖](https://github.com/doitsujin/dxvk#how-to-use)

本地专用Debug APK SHA-256 c27bebc659c7a5f25951e95035c15087cc8dc9c3d05430e677c9c3d50d87ba83，Debug构建和模块边界通过，Wine扩展由受管安装流程写入。主菜单取证后只关闭自建测试应用，确认其进程及窗口退出，删除临时Prefix、诊断启动器、日志和截图。旧Prefix的原地更新与正常入口接入等待确认。

2026-12-03，用户要求接通应用中心正常打开。头显同为Swan 6.3.0、API36、通用261125、Wine261202-2。现有默认Prefix在Wine退出后整目录备份，109228752字节gzip归档读回和摘要核对通过。调试入口的受管准备和后续阶段各执行了传入的准备命令，00:02:43至00:04:10及00:04:10至00:05:07两次Wine自身更新均退出0，生成SysWOW64的kernel32.dll。对照备份读回融合版原有两份已知存档，字节均一致。原游戏合集无需重装。

Debug APK SHA-256 bea542e48b8a7a85a8fa679ab892dee99b54232b51eeeb5ed2691f767798e7ad。组装、模块边界及保留数据覆盖安装通过，核对APK与设备受管启动器一致，编译目录对实际已安装条目声明32位DXVK D3D9，本地Wine版本仍为261202-2。通过Debug应用中心适配器调用同一StoreController.open入口一次，00:05:34.554准备阶段退出0，已部署SysWOW64中的DXVK D3D9。00:06:09.194打开游戏窗口，00:06:28.604取样为启动动画，00:06:52.399实际Linux Surface显示简体中文主菜单。启动提交至首窗约35秒，至首次确认主菜单约78秒。原生标题栏及其菜单仍有方框；游戏内容主菜单正常。输入、声音、存档读写和Release不在本次验证内。

## 魔女的夜宴窗口中文字体

2027-01-01，固件 20261230164124、API 36，自用版 Debug 2.0.0-debug，通用环境 261230、Wine 261229-1、游戏 2023.07.21-1。用户反馈标题文字再次异常。只读核对已保存的配置，标题和菜单均使用 Tahoma，代码页为 936。共享 Noto Sans CJK SC 已登记，启动器的一次性字体标记仍在，但 Tahoma 的九项回退与 [Valve Wine 简体中文默认值](https://github.com/ValveSoftware/wine/blob/957ac7cfa4f533fe995b3cccdddf9646b25f16f0/dlls/win32u/font.c#L1631-L1640)完全相同，没有 Noto。该版在[代码页和 DPI 未改变时也重写回退](https://github.com/ValveSoftware/wine/blob/957ac7cfa4f533fe995b3cccdddf9646b25f16f0/dlls/win32u/font.c#L3074-L3083)。复用游戏主包，修复放在 Wine 公共层。本次未启动游戏或采集画面，旧版实测记录如下。

2027-01-01，270101 编译已更新系统链接生成代码。静态查看 Wine 版本目录和工作台共享字库，54 个替代名均有目标字体族，抽查的中英文标题、假名、标点、方向箭头、货币与数学符号在字符表中存在。未复验实际窗口和菜单。

2026-12-03，用户报告窗口文字乱码。既有真机Surface显示标题和原生菜单中文为方框，游戏主菜单的同类文字可读。只读核对该Prefix的CaptionFont和MenuFont均为Tahoma，Wine已把共享Noto Sans CJK SC登记为可用字体。Tahoma的SystemLink只列运行时未提供的其它东亚字体，没有共享Noto。Wine 11.21通过SystemLink按文件名和字体族加载回退，受管启动准备追加共享字体到Tahoma现有列表末尾。[Wine 11.21字体链接实现](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/win32u/font.c#L1873-L1916)

Swan 6.3.0、API36、Wine261202-2原默认Prefix，Debug APK SHA-256 f3c64b50639805ab33ef1c1a7e78a879187533acdf8b3403cc330ea6c8a167c4。Debug组装、模块边界、原数据覆盖安装及受管启动器字节核对通过。应用中心的同一打开入口于00:13:05提交一次，首次字体准备约10秒，退出0。注册表读回与更新前对照，只在Tahoma原列表末尾追加一项。00:13:59.477的实际Linux Surface清楚显示窗口标题及文件、显示、文本语言、操作、帮助。00:14:32.371同一窗口内显示完整简体中文游戏主菜单，原生标题和菜单文字仍清晰。仅本地Debug范围。

---

[前篇：Wine 会话、Z 盘与融合版](wine.md)
