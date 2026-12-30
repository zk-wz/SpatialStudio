# Firefox 启动、供给与标签崩溃（1）

[浏览器与网页视频](README.md)

## 滚动升级后图像库接口不匹配

2026-12-30，B3110 / PICO OS 6.4、Android 16、普通 Debug 1.3.0，261230 环境。为复核[终端断连](../runtime/sudo.md#pacman-完成事务后丢失会话)，用当前受管入口的环境项、全新临时配置和离线空白页启动 Firefox。进程返回 255，未出窗，因而没有开始双窗事务。`libmozgtk.so` 加载失败的直接原因是 `libgdk_pixbuf-2.0.so.0` 要求 `gly_pixel_density_new`，不是 Firefox 配置、网页或启动镜像。

Pacman 日志 19:27:30 显示 `gdk-pixbuf2` 从 2.44.6-2 升到 2.44.8-1。它依赖 `glycin`，未限定相应最低版本。应用中心的排除项包含受管 `glycin`，不含 `gdk-pixbuf2`；已装 2.1.5-8 的 `libglycin-2.so.0` 没有新符号。不能用系统仓库的原版 Glycin 直接替换受管的隔离解码后端，也不能用全局加载路径或忽略整个桌面栈来掩盖不匹配。

隔离对照只从头显本地 Pacman 缓存提取 `2.44.6-2` 的 GdkPixbuf 动态库，指定给本次 Firefox 进程。其余环境相同，正常进入离线空白页，采到 11 个浏览器进程。没有修改正式库、代理、全局加载路径或用户资料。配方维护者需要同步跟进[两个运行库](../../../AppCenterServer/apps/glycin/patches/README.md#配套维护-gdk-pixbuf2)，不能只升级 Firefox。

12 月 31 日 Debug 首次预检：`pacman-conf IgnorePkg` 会把行尾 `#` 与后面的词也当包名。未提交任何包变更。去掉本轮试验行，改成独立注释加紧邻的单条指令，仅成对管理，复验时检查实际排除项而非只检查文件文本。

在用户授权的 Debug 原环境先用 `pacman -U --print` 确认唯一目标，再用头显已有缓存将 `gdk-pixbuf2` 从 2.44.8-1 恢复至 2.44.6-2，保持依赖安装原因。事务成功，ALPM 一次降级、一次后置钩子，零新增、移除和升级；包目录仍为 404 项，无 `db.lck`。Glycin、GdkPixbuf、`linux-aarch64`、`sudo` 和 `systemd` 的 `pacman -Qk` 均通过。进程不加库覆盖即可加载 GTK 3 和 GdkPixbuf。

从实际 Pacman 配置读到 `glycin`、`gdk-pixbuf2`，没有注释分词。本地现有同步库 `pacman -Sup` 只打印计划，退出 0，两者都不在目标中；不刷新镜像、不执行系统更新。该回退只在这个 Debug 上操作过，不在 APK 启动时自动降级，不代表全量升级或任何其他仓库组合已验收。

正式复验：移除库路径覆盖，沿用项目浏览器入口参数及临时配置，离线空白页以 1600 像素宽出窗。实际有 11 个 Firefox 进程，并见 `glycin-host-proxy`。同开终端执行[独立包事务](../runtime/sudo.md#pacman-完成事务后丢失会话)成功；关闭两窗，未修改个人配置。此结果只覆盖该动态链接故障与启动，不含网页、扩展或媒体审查。

## Shared Firefox 标签崩溃与 Obsidian 协议回退

2026-12-10 用户报告 Shared Space 中 Firefox 显示标签崩溃提示。16:18–16:21 对 Swan 6.3.1 / Android 16 当前运行现场只读排查：已安装 Firefox157.0.1-5、Obsidian1.14.4-1；Firefox 主进程的父进程为 xdg-open，上层为 Obsidian。仅提取调用协议名，确认为 obsidian，未采集 URL 或参数正文。Firefox 主进程仍在，16:18:37 日志显示内容进程与 RDD 进程创建，后者收到退出信号；本轮未取得内容进程崩溃栈或明确的 SIGSYS 记录。

Firefox 受管 desktop、执行入口及版本对应正确，HTTP/HTTPS 默认关联仍为 Firefox，进程继承的 XDG_DATA_DIRS 也包含受管目录；但这次实际 Firefox 进程缺少原配方的五项启动环境。设备 xdg-open 的 generic 分支在找不到协议处理程序时尝试浏览器候选，其中包含原始 Firefox 入口。Obsidian 的已安装 desktop 未声明 MimeType，用户与系统的默认关联及 MIME 缓存亦没有 x-scheme-handler/obsidian，因此能够解释本次协议请求回退和绕过受管入口。该现象符合此前 Firefox 启动环境缺失的故障，但不能仅凭环境缺失确认本次内容进程的确切退出机制。

依据 [Obsidian URI 官方说明](https://help.obsidian.md/uri) 和 [MIME 关联规范](https://specifications.freedesktop.org/mime-apps/latest/)，后续修复应在 Obsidian 软件包补齐真实协议处理声明，由标准包事务更新 MIME 缓存并保留用户选择；不扩大 PRoot、宿主权限或安全校验修改。先请用户手动关闭故障 Firefox 并通过应用中心重新打开，区分正常入口是否仍存在标签崩溃；原 Obsidian 触发操作及 Firefox 实页保持待验证。此轮只读现场，未启动、重试、关闭任何窗口。

随后核对客户端1.0.60全部26款实际主包，10款已有URI关联、8款已有文件关联，QQ、微信、Moonlight、融合版暂未发现必须注册的外部协议。确认四款包缺失声明：Obsidian、Postman（厂商程序含Linux协议注册及认证回跳逻辑）、Zotero（原始10.0.7归档有MIME声明和`-url`参数）、osu!（源码支持启动URI、谱面、皮肤及回放导入，而现有desktop无占位符）。

本轮按[桌面入口与关联制作规范](../../../AppCenterServer/apps/AGENTS.md#桌面入口与文件uri-协议关联)准备客户端1.0.61测试清单及四款新包修订1.14.4-2、12.32.1-2、10.0.7-4、2026.1005-3；统一包元数据整理，保留厂商程序与既有编译载荷。测试预算为逐个正常入口/URI关联、osu文件导入各一次，同时最多一个自建应用窗口；原故障未通过不发布GitCode，不做完整应用矩阵或Release。四款内部标准pacman包已生成，实际包身份、desktop及osu shared-mime-info XML核对通过，相关11项主机测试通过。

用户明确限定本轮授权既有归档摘要流程后，四款完整合集已生成：Obsidian 629522023字节、Postman 690086703字节、Zotero 638924719字节、osu! 652289307字节；本地供给 `uri-associations-20261210-r1` 仅包含四款新版本，Debug四项包名标记，其他应用维持公开直链。真实USB HTTP/HTTPS及Range检查通过，保留数据安装的固定Debug 1.0.61核对实际APK的四项版本通过，模块边界及组装通过。Postman与Zotero经应用中心本地USB下载安装，事务回执Completed且无错误；真实包数据库及标准MIME缓存出现新版本与对应协议。osu!新版真实包数据库和协议、三种文件MIME缓存及四个扩展名已生效，但18:26另一会话覆盖APK导致本轮未取得最终事务回执和画面；不能将已安装等同完整测试通过。Obsidian旧版仍在，Debug更新入口因现有正式安装资格检查拒绝，未下载、未卸载或删除用户资料。待用户允许普通卸载重装及独占设备测试后继续四款实际功能验证；未上传GitCode，不改变已发布包及默认客户端清单。

用户随后确认旧Obsidian链接仍使Firefox标签崩溃，关闭异常Firefox后正常入口可用；只读包数据库证实仍为1.14.4-1。用户明确授权普通卸载及重装后，19:21安装当前源码的固定Debug 1.0.61测试APK，应用中心普通卸载旧包及USB安装1.14.4-2两笔事务Completed，无错误，未执行HOME或资料清除；标准MIME缓存出现四款协议。原普通Firefox现象与安装前后证据分开。

同一Guest正常XDG入口测试：`obsidian://choose-vault` 成功开出Obsidian的有效Surface（未读取用户笔记内容）；`zotero://select/library` 打开Zotero有效Surface；`osu://s/1861827` 实际画面提示需登录查看谱面信息。另以自有样本 `.osz` 经GIO打开投递到同一osu进程，应用日志显示开始导入及测试谱面成为工作谱面，真实画面正常；删除临时上传文件，不直接操作用户游戏库，已请求关闭测试窗口。Postman实际进程收到 `postman://` 参数，未回退Firefox，但60秒内无有效窗口；清理本轮自建后台进程后一次干净正常入口对照仍未出窗，日志含shader扩展报错，具体根因未确认。已停止自建Postman进程，未改保护、程序或共享GPU。Obsidian原始用户链接、Postman正常界面及账号回跳仍待验，因此保持GitCode未发布；Android Release不在范围。

## Firefox 启动延迟分段诊断

### 静默准备后的用户复验与剩余耗时

2026-11-28 用户手动等待静默准备完成后反馈应用启动明显加快。只读19:50～19:52的现有Debug日志（19:53后又有APK更新，不外推至后装版本），没有主动启动、开窗或执行测试。`runtime_warmup` 阶段均返回ok：环境871ms、Smithay1192ms、PRoot1476ms、基础供给1617ms、音频4481ms、D-Bus4532ms、密钥及全部准备5556ms（从准备编排创建计时）。D-Bus/PulseAudio仍分别等满3000ms，密钥1000ms；等待已移出本次用户启动关键路径，而未真实缩短。

| 同会话实际启动 | 命令到角色 | 角色到首buffer映射 | 映射到Host首帧 | 命令到首帧 |
|---|---:|---:|---:|---:|
| 19:51:18 首次Firefox命令 | 2.457s | 0.359s | 0.013s | 2.829s |
| 19:51:49 再次Firefox命令（首窗） | 1.784s | 0.156s | 0.012s | 1.952s |

两个应用命令前仍有D-Bus真实Ping约24～25ms及密钥查询，但不再启动常驻服务或等待其退出。第二次启动的另一个窗口在同一launch发出9.350秒后建立，不计作启动首窗或可用性样本。日志未绑定精确点击时刻；首次环境准备前置仍有目录刷新等未细分开销，首帧亦不能证明浏览器页面完全可用。两次命令到首帧样本及共享会话复用支持用户的显著提速反馈，不能直接等同原生Linux对照或正式P50/P95。脱敏阶段及launch配对保存于忽略目录 `tmp/session-output-20261128-195054/performance-data/`。

优化决策建议：已等待静默准备的通常使用场景，进一步消除3秒/1秒固定超时不能显著缩短其应用首帧；若要改善刚进入宿主即点击应用的情况，仍值得用真实服务就绪与受监管进程登记取代退出等待，但不能仅缩小超时。剩余1.8～2.5秒主要位于浏览器命令至Wayland角色，后续若确认体验目标未达再用真实启动Trace区分PRoot、动态链接、文件/字体I/O及Firefox初始化。映射至Host首帧仅12～13ms，不建议针对PICO渲染或提前伪造首帧。当前不增加浏览器常驻预热或改变安全、GPU、入口检查，待用户决定是否继续专项；本轮无运行代码、构建或安装变更。

2026-11-28 用户报告 Firefox 约6秒出窗、约9秒完全可用。只读现有头显日志，匹配18:32的一次实际Firefox启动；PICO OS6.3.0、Android16、Debug APK versionName 1.0（当日18:23安装）、Firefox 157.0.1-5。未新建窗口、启动应用、注入输入、重启会话或抓图。采样属于本轮首次进入Linux会话，非已运行会话内的重复启动或清缓存冷启动；没有精确手柄点击时间，用设备时间18:32:03为参考零点。脱敏事件保存于忽略目录 `tmp/session-output-20261128-183203/performance-data/startup-timeline.csv`，不保存命令参数、页面/输入正文或凭据。

| 事件 | 相对秒数 | 耗时与含义 |
|---|---:|---|
| 会话启动请求 | -0.201 | 参考起点之前约201ms |
| PRoot会话RUNNING | 0.245 | 会话启动请求之后约446ms |
| D-Bus命令发送与结束等待 | 0.248～3.249 | 固定等待Exit 3000ms，之后Ping约26ms成功 |
| 离线基础准备结束 | 0.371 | 会话RUNNING后约126ms，不单独等同准备耗时 |
| PulseAudio命令发送与结束等待 | 0.375～3.376 | 固定等待Exit 3000ms，与D-Bus并行大幅重叠 |
| 密钥服务启动与就绪 | 3.312～4.315 | 等待Exit 1001ms后上报真实就绪；握手完成时间未单独记录 |
| Firefox启动命令 | 4.329 | 从会话启动请求至此约4.530秒 |
| Wayland顶层角色创建 | 5.998 | Firefox命令后约1.669秒 |
| 请求、打开PICO容器 | 6.005～6.027 | 约22ms |
| Android Surface创建 | 6.113 | 容器请求后约108ms |
| Guest首buffer映射 | 6.338 | 角色创建后约340ms |
| Host首帧呈现与焦点 | 6.356～6.357 | 首buffer后18ms，内容路径L0；不等同浏览器页面加载完成或最终光学呈现 |
| 自然尺寸实际切换 | 6.492 | 2151×1210变为1566×1231 |
| Firefox命令结束等待 | 7.331 | 等待Exit 3001ms，首帧已经独立呈现 |
| 后续客户端连接 | 8.730～8.918 | 仍有初始化活动，不能凭连接或帧事件确定页面完成时间 |

该样本从会话启动请求到首帧约6.557秒，其中应用命令之前约4.530秒（69%）；应用命令至角色约1.669秒、至首buffer约2.009秒；PICO容器在真实角色空提交后开始建立，未发现多秒级出窗固定延时。源码核实 `GuestAppLauncher` 的D-Bus和PulseAudio均通过等待命令退出的3秒接口启动常驻进程；`GuestCredentialSession` 已等待实际握手和就绪应答，仍须等待一秒命令超时，才检查监督注册并返回。三个等待不能直接求和；D-Bus与音频共享约3秒关键路径，随后密钥就绪再约1秒。实际服务更早就绪的具体时刻未记录，不能承诺完整消除4秒；Firefox本身的3秒Exit等待不是首帧门槛。用户的约9秒完全可用仍需结合首个有效交互和浏览器内部初始化事件测量，不能把后续客户端连接当作可交互证明。

补充从11-27 18:57至11-28 18:32滚动日志按Firefox窗口ID、真实launch关联及命令span配对11条有完整角色/首个保留帧记录的历史样本：应用命令至角色1.669～4.886秒、中位2.620秒；角色至首帧0.112～0.758秒、中位0.301秒；命令至首帧1.847～5.644秒、中位2.800秒。其中8条应用命令距最近RUNNING事件4.084～4.190秒，印证重复的会话前置等待；其余3条距RUNNING 63.501～112.923秒，其命令至首帧分别3.473、5.644、4.292秒。记录为历史样本非严格同版本控制实验，保留帧、并发负载与浏览器冷/热状态未经独立验证；不据此计算正式P95、PRoot归因或点击端到端耗时。脱敏配对数据见本轮忽略目录 `performance-data/historical-firefox-timings.csv`。

优化候选：将常驻服务启动从一次性命令Exit等待分离，保留单会话、进程所有权及真实D-Bus Ping、音频协议可连接、密钥握手和会话身份检查，服务就绪立即解锁后继；按会话准备并并行独立服务，而非预启动Firefox。D-Bus [官方手册](https://dbus.freedesktop.org/doc/dbus-daemon.1.html)明确会话总线为每登录会话服务，并支持Unix就绪通知；[PulseAudio官方排障](https://wiki.freedesktop.org/www/Software/PulseAudio/Documentation/Users/Troubleshooting/)使用实际客户端查询确认服务。第二步测量目录刷新、离线资产准备和已运行会话重复启动，按真实变更边界优化重复工作，保留入口核验；第三步量化[PRoot的ptrace机制](https://proot-me.github.io/)与浏览器初始化、文件访问、CPU调度的实际成本，不假定PRoot或GPU占据全部余量。正常Linux登录会话通常已具备公共服务，需分别比较首次Linux会话和会话内新进程，不能凭本样本推断原生启动基准。未修改代码、未安装且无Release验证；方案待实施和定向复验。

## Firefox 缺包却显示已安装

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0；Debug客户端1.0.6，供给Firefox 157.0-1。用户报告应用中心Firefox打不开且卸载报错。本轮停止线为核实实际安装状态、修复目录判断、恢复Firefox并完成一次卸载/重装和一次实际打开；完整窗口/GPU矩阵执行零次，最多同时一个Firefox窗口。

修复前实际`/usr/bin/firefox`、`/usr/lib/firefox`、`firefox.desktop`和pacman local的Firefox记录均不存在，应用中心仍报告`appInstalled=true`。启动输出为`env: "/usr/bin/firefox": 没有那个文件或目录`，卸载`plan_remove`返回7007及`unexpected error`。这是缺包后的错误已安装状态；现有证据不证明软件何时或由哪次操作被移除，不能推断为Firefox本身崩溃或包数据库损坏。

根因为APK精选入口的`execOverride`以`/usr/bin/env`开头，目录将argv首项自动当作TryExec，在没有真实desktop时仍以通用env存在判定应用已安装。[Desktop Entry 1.5的TryExec定义](https://specifications.freedesktop.org/desktop-entry/latest/recognized-keys.html)检查的是应用执行文件；通用env的存在不能证明其后目标应用存在。通用修复要求APK精选入口有实际desktop才列为已安装，保留env与wrapper的合法启动参数、用户入口及实际包所有权规则；缺入口时恢复安装动作并拒绝旧卡片启动，不按Firefox名称特判，不删除或改写pacman数据库。

|检查|结果|
|---|---|
|主机|app-catalog 78项测试通过，含env启动入口在未安装、实际安装、卸载及旧卡片启动时的回归；Debug构建与模块边界通过|
|覆盖安装|同签名Debug覆盖，未卸载APK、清除应用数据或重装rootfs；浏览器home不作清理|
|缺包状态|修复包刷新后`appInstalled=false`，恢复可安装入口|
|恢复与卸载|通过实际StoreController恢复安装；一次卸载返回Completed且`appInstalled=false`，随后重装返回Completed且`appInstalled=true`，错误字段为空；原有其他应用条目保持|
|实际程序|`/usr/bin/firefox`与pacman local的157.0-1记录恢复|
|实际打开|应用中心打开一次，出现单个Firefox空间窗口；PixelCopy为1600×1215，浏览器栏和语言欢迎页实际可见。`Command:TimedOut`仅表示长驻进程未退出，不单独作为出图证据|

本轮证据只留在忽略的`tmp/firefox-repair/`与`tmp/spatial-device-debug/`；Provider结果及PixelCopy设备缓存已按入口清理。Firefox窗口保留给用户使用，不新增测试profile或图片探针。Firefox原有内容沙箱/共享内存保护降低的适配保持，GPU、其他网页及完整浏览器功能不因本轮打开成功而扩大验证状态。

未证明：本次头显实际点击与最终空间合成、Firefox完整功能和Release。



本轮未构建或安装Release，也未运行Release smoke。

## Firefox 供给与验收

2026-10-06，Firefox 157.0-1已部署到本地HTTPS应用中心并由管理员确认可用、百度访问成功，
客户端validation=verified，P6.3-011完成。审核适用于该版本及以下有效启动配置，
自动功能矩阵、GPU/安全/性能与Android Release分别记录。

|项目|值|
|---|---|
|来源|[Arch Linux ARM官方包](https://archlinuxarm.org/packages/aarch64/firefox)，aarch64、MPL-2.0，官方OpenPGP签名通过|
|标准包|71804732字节，SHA-256 `3087f45d5bd9dbc5df31c242ce79e03cb7cad7d84177b440a5ca92c107dec126`|
|安装体积|PKGINFO 291730943字节（约278MiB），设备实际占用未测|
|部署|note-firefox-20261006，runtime arch-arm-20260815-overlay-v1，profile firefox-wayland-v1|
|依赖集合|326包，新增Firefox/mailcap 2.1.54-3，共享入口包2.0.2-1；应用/运行库版本保持冻结|
|窗口链|复用Guest Wayland及现有窗口/输入/生命周期消费者，无新增Host呈现路径|

本地结构化启动argv：

```text
/usr/bin/env MOZ_SHM_NO_SEALS=1 MOZ_DISABLE_CONTENT_SANDBOX=1 /usr/bin/firefox
```

配置限定于Firefox，保留上游二进制及RDD/Utility默认沙箱；内容沙箱与sealing限制保持。当前PRoot信号根因修复、Utility默认音频验证与真实网页边界见[HTML5提示诊断](sandbox.md#firefox-哔哩哔哩-html5-提示诊断)，不能将本地样本通过扩大为内容沙箱全部兼容。
上游[SharedMemoryPlatform_posix.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/main/ipc/glue/SharedMemoryPlatform_posix.cpp)
提供变量影响sealing的代码依据；main源码只作机制参考，157.0精确源码对应未核实。
统一launcher提供Wayland、独立D-Bus及受管GPU环境；GPU变量存在不证明浏览器实际GPU加速。

|证据项|结果与范围|
|---|---|
|主机|供给/服务48项、app/catalog/package-manager 291项检查，Debug构建及模块边界通过|
|安装|实际StoreController签名事务新增2包、升级1包、移除0包，版本/入口匹配，其它已装应用保留|
|服务|独立HTTPS发送72102105字节，目录安装请求增加1|
|图标/描述|512×512实际绘制、11942种像素值，简介与生成字段一致|
|适配Debug|基础smoke21.5秒，rootfs/overlay READY 20260815，无签名冲突或数据清除|
|网页|用户使用临时独立profile确认百度可访问；实际Android Surface含中文正文与图片|
|收录客户端|verified及上述argv已打包并同签名覆盖安装；当前默认profile媒体验证见上方HTML5根因诊断，审核范围与GPU/安全/Release分别判断|
|渲染|捕获到L0帧；成功网页实际GPU路径、WebGL及硬解未核实|
|窗口|共享frame/圆角静态消费者检查通过；完整四角、resize和头显光学矩阵未运行|

网页Surface为1515×1151，SHA-256
`7f66063348b288e951d6e467f88aa7c9f5502edd7c9478acc27868f06b3c99f9`。
像素与日志保留项目忽略目录。默认profile和用户文档保留；临时测试profile已在无进程使用时清理。
管理员确认是当前版本可用性来源，媒体、保存、完整输入/自动矩阵及长稳没有独立通过证据。

构建、服务、安装与可选Debug复现命令见[应用中心验证](../../research/delivery/appcenter-direct-links-validation-20261004.md#复现与清理)
及[本地操作](../../../AppCenterServer/docs/local-testing.md)。应用实验按用户指定范围执行。
Android Release未安装或运行，当前实验使用Debug。

---

[后篇：Firefox 启动、供给与标签崩溃（2）](firefox-2.md)
