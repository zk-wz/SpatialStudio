# 编辑器安装、终端与字体（2）

[终端、编辑器与开发工具](README.md)

## VS Code 正常命令的额外提示

用户报告Debug1.0.14、code1.140.0-6下运行`code .`显示`/proc/version`权限错误，以及use-gl、use-angle、disable-features未知参数提示。已直接核对锁定官方Deb中的shell入口与cli.js：前者只为检测WSL读取宿主受限文件，后者选项表缺少三项实际传给Chromium的字符串选项；正常GUI入口绕过CLI解析，因此不显示这组提示。权限拒绝不是PRoot文件翻译错误，CLI提示也不证明Electron拒绝了参数。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：使用真实uname信息代替受限文件 | 普通应用UID不能读取宿主内核版本文件 |
| PRoot | 不改：不全局伪造内核版本或权限 | 此读取只服务于应用自身WSL检测 |
| Linux公共环境 | 不改：包与依赖不缺失 | 原CLI已能启动、显示并运行终端 |
| 共享平台 | 不改：保持既有显示参数及窗口路径 | 误报来自CLI参数表，不是GPU执行错误 |
| 应用自身 | 修复：替代WSL信息来源并补齐选项类型 | 已定位两个具体CLI文本片段 |

参数传递链为用户`code .`→受管`/usr/bin/code`补默认参数→微软shell脚本→Electron以ELECTRON_RUN_AS_NODE运行cli.js→CLI以原始argv启动Electron GUI→Chromium解释显示开关。use-gl=angle选择ANGLE，use-angle=gles选择其OpenGL ES后端，disable-features=Vulkan禁用Chromium的Vulkan功能；最后一项不关闭Guest Zink→Turnip底层Vulkan。

候选code1.140.0-7仅对两个厂商文本文件作锁定修订：WSL检测改为`uname -r -v | grep -qi Microsoft`，保持确认、root保护和远程CLI流程；cli.js已知参数表补齐三个string选项，继续保留原始argv转发、未知参数及空值提示。补丁与原始/结果文件SHA256均锁定，主ELF保持3000558521bd2a69d27f7635a2f7ab19496202ebe2c129ba06074fd760b38e3b；不使用stderr过滤或全局/proc版本替身。

2026-10-09主机11项厂商入口/补丁检查及25项配方检查通过。完整签名发布vscode-cli-clean-r7-20261008包含368包、12合集和14下载入口；相对修订6仅code及共享入口包变化，其余366包和签名字节保持。新包仅改变两项文本，其余2601个文件字节保持。设备Debug客户端1.0.15的数据已与清单匹配，本轮未重复安装APK或清数据；实际应用中心签名更新为Completed、reindexFailed=false，已安装code1.140.0-7及入口包2.0.5-10。安装期间观测过本地包文件缺失和无事务的遗留数据库锁；确认包服务Idle、无pacman进程且无恢复标记后仅清理该孤立锁，正常签名更新通过，未以该恢复宣称公共包管理缺陷已修。

真实虚拟普通UID1000执行版本、帮助、code .和复用源码命令，均退出0；版本/帮助stderr为0，正常启动与源码命令stdout/stderr均为0字节。故意未知参数仍输出一条116字节提示。设备三个文件摘要与版本锁一致，WSL检查使用真实uname，原内核权限及三项未知参数提示已消失。原沙箱降级仍按用户此前接受的配置执行，未增加保护降级或显示开关。

本轮完整矩阵0次，先执行一次CLI启动；进程重启打断画面采集后仅补一次源码窗口，不重复版本/帮助检查，最多同时一个VS Code测试窗口。两次均有1500×1000的原生与Host出窗请求，采集时当前进程均无Linux Surface；Android前台为PICO互联StreamingGameActivity，期间Host进程两次重启。当前证据不能确定重启与串流、并发诊断或应用自身的因果关系，不把无提示、进程或逻辑出窗当作实际画面通过。达到两次停止线后不再追加开窗，图形画面与头显复验待合适设备状态下完成；旧修订6的项目/集成终端证据仅适用于其记录范围。

## VS Code 视频解码路径现场监控

2026-10-12用户在已打开的VS Code内播放测试视频，报告整体流畅但画面和音频偶发卡顿。本轮只读监控现有窗口、进程、日志、库映射及Android媒体资源，不开测试窗口、不改变启动参数、不重启应用、不替换媒体库。设备固件20260929123621，已安装APK为DEBUGGABLE、targetSdk36；实际包数据库确认code1.140.0-7。当前VS Code窗口Surface1800×1125有效，窗口peer为5049，Host为13763；用户播放期间出现包含Media和VideoFrameCompo线程的媒体renderer10702。

当前播放没有使用共享Android硬解桥，运行证据指向软件解码：媒体renderer10702和GPU进程5524实际映射libffmpeg.so的SHA256均为24cba20c9c2b0ed6ef059313a22f22ff912e1dacf19ef845d198d03fe0934888，与原厂供给库一致；当前会话s-5a9d67db-0107-41f0-8b6d-bcd6a4187e90没有guest_codec_open等codec事件。可读的Android媒体资源管理器快照没有上述进程、当前Host或项目包的codec资源；两个Guest进程分别有32/19个可读FD链接，均无video/DRM/KGSL设备。GPU进程曾加载libva，但加载库不等于成功建立硬解会话。没有直接取得Electron内嵌媒体的decoderName或视频codec属性，不将具体FFmpegVideoDecoder、VPx等名称写成已实测；不以CPU负载或画面流畅程度单独判断软硬解。

同一播放区间，媒体renderer在30秒墙钟内累计47秒CPU时间；Host窗口实际走L0，30秒附近样本包含517次frame_presented，Host渲染P50/P95/最大为6.687/21.825/32.656毫秒。这是窗口提交和Host渲染耗时，包含视频及界面更新，不能称为视频独立帧率、解码吞吐或头显光学FPS；软件解码、页面软件绘制与音频偶发卡顿的具体因果仍待定位。当前应用没有现成远程媒体调试端口，本轮未为读取帧率重启或改造用户应用。

用户进一步确认：视频暂停或关闭后拖动页面分割线仍卡顿，视频解码不是该故障的必要触发条件。当前主程序请求ANGLE/gles，但GPU进程5524实际参数包含--use-gl=disabled及--type=gpu-process，与本次启动EGL初始化失败、后续L0输出一致；普通窗口Host GPU呈现不能证明应用自身在GPU绘制。窗口受管scale=1.25、整数输出buffer_scale=2，未取得应用实际DPR，不将输出整数密度直接等同客户端绘制密度。固定VS Code源码的[Sash鼠标移动](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/base/browser/ui/sash/sash.ts)、[SplitView尺寸布局](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/base/browser/ui/splitview/splitview.ts)和[编辑器组布局](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/workbench/browser/parts/editor/editorGroupView.ts)说明拖动持续触发布局及编辑器更新；当前软件绘制是首要优化候选，但没有拖拽专属主线程/栅格化trace，尚不能认定唯一瓶颈或按名称修改输入。UTC11:42:21前60秒没有有效抓取态pointer_motion样本，13次窗口提交的Host P95约4.923毫秒不作为拖拽性能证据；输入排队、PRoot和应用布局责任仍待分段定位。优先评估[共享GPU候选](../../research/apps/electron-performance-adaptation.md#候选一原厂-electron-的-wayland-egl-gpu-路径)，不把视频硬解或降低全局清晰度当作分割线修复。

预检回读另发现较早一轮VS Code2322在UTC11:21:30.742939报告Fatal Wayland communication error，约13毫秒后共享会话报告guest control socket closed；随后恢复的当前Host和会话分别核对，不将旧故障归为本次持续播放崩溃。监控还记录到派生进程退出，未取得它们异常崩溃的证据；应用崩溃根因、音频缓冲及长稳未证。原始有界脱敏证据位于忽略目录tmp/spatial-device-debug/的electron-monitor样本、baseline-summary.json、decoder-evidence.json与splitter-evidence.json，不保存视频、文件正文、输入正文或原始命令行。监控进程只采集现存状态，Android Release不在范围。

## VS Code 集成终端字体诊断

2026-10-27用户报告宽体字复现并要求修正安装流程及补装当前环境。最终Debug（客户端清单1.0.46）、PICO OS6.2.0/Android16/API36、rootfs20260815已完成一次性Fontconfig标准规则迁移，34条链接及目标全部有效；普通UID1000的中英文匹配、实际字宽及VS Code1.140.0-7集成终端画面通过，`P6.3-024-I05`恢复已解决。APK SHA-256为`f6a04def6a567dbf716ca45ff6a940f202039d81af408aede970aa81e4007f38`，同签覆盖安装，dataReset=false；rootfs状态（含原安装时间）及rootfs/home目录inode前后一致。

根因是当前仍使用SHA-256为`9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`的旧冻结guest-base，归档的`etc/fonts/conf.d`只有README。10月9日已修设备及离线构建脚本，但冻结输入未包含此项调整，重新安装会复现；未取得VS Code主动删除规则的证据。此次修复前fontconfig2:2.18.3-2、DejaVu2.37+18+g9b5d1b2f-8、文泉驿0.2.0_beta-12的字体文件齐全，`zh_CN.UTF-8`的`monospace`及`Droid Sans Mono`误选比例字体Noto Sans CJK SC，C/en_US环境回退Adwaita Mono；显式DejaVu及Liberation等宽字体正常。

rootfs-manager新增`FontconfigDefaults`，在新安装READY前和已有环境会话启动前，由`ensureFontEnvironment`补齐包hook原本应生成的链接。从已安装的`usr/share/fontconfig/conf.default`读取清单，验证源、guest绝对/相对链接和祖先目录后，只创建缺少的`/etc/fonts/conf.d/<名称>`→`/usr/share/fontconfig/conf.default/<名称>`；已有规则、用户覆盖及禁用链接均保留。完成后原子写入`etc/fonts/.spatialstudio-defaults-v1`，之后不因用户主动删除某规则而重新启用。源缺失、目录重定向或标记无效则安装/启动失败，不吞错误。此项补偿属于离线环境初始化，后续包更新继续由正常hook管理，不改冻结归档及hash，不增加应用字体特例。机制对照设备已安装包的`40-fontconfig-config`及[Fontconfig配置手册](https://man.archlinux.org/man/fonts-conf.5.en)。

rootfs-manager59项、runtime-supervisor84项JVM测试及模块边界、Debug构建通过。新增覆盖旧布局补齐、已有guest绝对链接、保留自定义和禁用规则、完成后不重启用户禁用项、中断续补、源缺失/逃逸/目录重定向/标记链接拒绝，以及新安装READY前供给和失败阻断。新rootfs路径由实际RootfsManager安装状态机的假提取器测试覆盖；本轮没有清数据重新安装真机rootfs。

最终Debug在已有rootfs首次启动时自动生成34条规则，无手动推字体或执行fc-cache。C.UTF-8及en_US.UTF-8的`monospace`/`Droid Sans Mono`返回DejaVu Sans Mono，zh_CN.UTF-8返回文泉驿等宽微米黑。文泉驿该匹配的`spacing`字段为空，故不依赖该字段单独判等宽；通过FreeType在16px测量i/W/M/0/9，三种语言及三种字体请求的九组结果均为10px，原比例字体对照有不同字宽。默认终端字体设置下，独立VS Code测试profile实际输出的i/W/数字列尾对齐、中文正常，1500×1000 Surface截图SHA-256为`a8b7a9de492f3ab262d5a281d4a51592b26ab124474cf8f17d42d9109d0cb606`；未指定fontFamily、调整letterSpacing或更改用户现有profile来掩盖问题。原用户profile的现场设置及最终头显观感未单独验收，不扩大到应用整体、GPU或性能通过。

本轮完整矩阵0次，测试开闭1轮，同时测试窗口最多1个。安装后直接启动后台Service被Android拒绝，先从正常宿主入口进入前台后完成验证；初次仅按spacing元数据的诊断断言不适用文泉驿，改为实际glyph advance后通过；测试profile首启登录引导拦截快捷键，检查Surface后在同一窗口关闭引导，集成终端正常。测试窗口已正常关闭，自有profile、设备暂存和探针脚本已清理。忽略目录`tmp/vscode-font-20261027/`保留构建日志、before/after状态、`verified.json`、`gui-result.json`及`terminal.png`脱敏证据；不保存用户输入或文件正文。Android Release不在本轮范围。

10月9日的前次诊断也曾确认34条标准规则缺失，普通中文环境把monospace错误匹配到比例字体文泉驿微黑；设备调用原装hook补齐后，用户确认终端错位消失。离线delta只有基线ALPM数据库、没有ARM shell，宿主x86无法执行chroot安装hook；当时在构建脚本中补运行上游纯Bash规则生成步骤，未重建冻结资产。此历史修复范围不能替代上述当前Debug初始化及升级复验。

---

[前篇：编辑器安装、终端与字体（1）](vscode.md) · [后篇：VS Code Remote SSH 与扩展](extensions.md)
