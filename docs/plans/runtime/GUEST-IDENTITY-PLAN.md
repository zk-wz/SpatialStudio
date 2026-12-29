# Guest 用户身份重构 Plan

[Linux 会话与 Windows 兼容](README.md)

依据[Guest 用户身份](../../design/platform/GUEST-IDENTITY.md)，先统一账户解析与密码哈希生成、首次初始化表单及账户文件供给，再纵向迁移启动身份、Host 文件映射、应用配方和安装脚本。重建受影响的软件包及合集和初始环境补丁，保留 GitCode 原始制品，使用本地 Debug 供给。静态检查及构建后，按本轮授权清除测试应用数据并进行一次首次安装、终端账户查询和必要应用事务验证；未完成项保留待验证。

## 终端提权和受限下载

按[线程注册与附加过滤器](../../design/platform/runtime/lifetime.md#线程注册与附加过滤器)判断 pacman 下载子进程建线程时的 SIGSYS。先在独立 Guest 子进程用 getppid 区分允许和 EPERM，再对 99 比较原链、附加规则及模拟标记层。核对客户处理器收到的调用号、零标记、异值、同值和 KILL 的退出信号。同层数下只要允许与拒绝不可区分，就不按标记扩大回退。

只识别按架构和调用号固定分支的过滤器，也要保证两种安装入口交给内核的是所分析的字节。检查后转交原指针存在并发改写窗口；改用快照重发又会改变已有策略可见的参数和指令地址。层数不能识别各线程不同的同深度规则，安装成功、TSYNC、clone、fork 和 exec 后的归属也不能从层数恢复。因此不在 SRT 接管规则安装或改变未知规则的处理，另在下载端限定兼容范围。

用仅在设备回环提供的空仓库对照 `localhost` 与需要解析线程的 `localhost.localdomain`。普通账号执行 sudo 和 root 直接执行共用选项但分开建立临时包库、缓存和日志，使用 `-Syu --print`，不发起真实升级。分开验证下载账号、目录内外写入和新线程。依照[线程注册边界](../../design/platform/runtime/lifetime.md#线程注册与附加过滤器)，复用 guest-init 现有监听端点，按内核提供的对端 PID 核对调用线程，不从主线程推断；附加过滤和信号处理器对照须维持不变。已安装环境内只调整终端下载选项，不修改镜像、信任级别和保留包策略。

实机仅对 pacman 的附加系统调用过滤采用兼容配置，保留 alpm 身份和 Landlock；[正反例与未覆盖范围](../../evidence/runtime/sudo.md#pacman-的受限下载)。

根据用户连续执行 sudo su 时报告的 /run/sudo/ts 属主错误，按[终端文件身份和重复认证](../../design/platform/runtime/identity.md#终端文件身份和重复认证)修正旧系统运行目录映射，已完成[原目录与终端缓存复验](../../evidence/runtime/sudo.md#sudo-旧时间戳目录与终端缓存)，覆盖连续认证、失效及不同终端隔离。

按[受管文件身份与原生 sudo](../../design/platform/runtime/identity.md#受管文件身份与原生-sudo)处理[认证前退出](../../evidence/runtime/sudo.md#原生-sudo-在认证前退出)。2026-12-22 已接入包记录、SRT 执行身份和会话 PTY 归属，通过[真机交互验证](../../evidence/runtime/sudo.md#原生-sudo-交互认证)后制作 261215 → 261222 通用补丁，已在隔离目录复验本地成品。已公开发布、匿名回读并更新通用清单，Debug 覆盖安装后已读回目标版本。[升级后功能复核](../../evidence/runtime/sudo.md#原生-sudo-升级后功能复核)确认设备已到 261222。按[终端文件身份和重复认证](../../design/platform/runtime/identity.md#终端文件身份和重复认证)先区分目标身份和调用者，再统一文件元数据与访问语义，最后在隔离目录对照普通用户、sudo、sudoedit 及直接 su。更新 APK 内 SRT 与 guest-init 后，[Debug 隔离复验](../../evidence/runtime/sudo.md#sudo-文件权限与重复认证复验)通过 sudo su 单次认证、sudoedit 写回及文件写权限检查。设置页交互过程和首次安装待验。

## 2026-11-26 实施结果

- 已完成身份数据唯一来源、首次创建弹框、独立盐的密码哈希、设备组、subuid/subgid、动态 HOME 绑定、应用/终端环境、Host 文件/媒体路径和应用目录改造。首次输入校验采用用户明确指定的英文字母和数字及二次密码一致，账户重名与系统组冲突按创建操作失败处理。保留既有文件、包和路径规则。
- Firefox 157.0.1-5、Chromium 153.0.8010.36-8、Tabby 1.0.238-7、融合版 4.1-2 已生成完整合集；初始补丁 261125 内置新 Firefox 和 261115 Mesa。26 个本地合集清单均未携带旧受影响包版本。测试目录 guest-identity-261125-r1，客户端 1.0.58，26/26 合集、28/28 入口匹配。历史 GitCode 字节未改且没有上传，新补丁直链为待发布地址。
- 模块边界及 Debug 构建通过；rootfs-manager、file-manager、app-catalog、benchmark-kit、media-bridge 的相关 JVM 测试通过；浏览器及用户默认值 Python 测试通过（浏览器有 7 项因环境跳过）；设备测试集动态路径传输单项通过。完整测试集脚本中已有下载摘要断言与当前脚本行为不一致，未变更该独立规则。独立宿主 benchmark 模拟器使用其历史测试夹具，不在本次真机账户重构回归范围。
- 用户授权后仅在最终 APK 安装完成时清除主应用数据一次，使用本地资源缓存和 Debug 测试身份入口创建临时账户。目标设备 Android API 36，build 6.3.0；实际 UID 1000 唯一性、HOME/USER/LOGNAME/cwd、wheel/video/render/input/audio、预装 Firefox 关联和四款新包事务均通过。融合版首次状态等待因进程重建中断，删除本轮合成快捷方式并刷新后重试成功；Wine 旧补丁正常校验复用。标准 usermod/groupmod 返回 0，前台重新启动会话后 renamed42 的身份、HOME 及迁移的 Tabby 配置通过；后台 foreground service 启动拒绝未作为账户失败。详情见[真机证据](../../evidence/runtime/identity.md#guest-用户身份重构)。
- 尚未执行首次弹框的实际头显文本输入与交互 su 密码验证；不将单独的 Debug 后端身份创建和哈希规格测试写成 UI/认证真机验收，不执行 Release。当前设备保留本轮随机密码的测试用户，不是正式用户账户。

## 2026-11-26 制品正式发布与 Debug 链接交付

用户明确授权上传四个新应用合集和完整环境补丁。GitCode [apps-2026-11-26](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2026-11-26) 四个附件均上传成功并通过匿名Range/长度检查，随直链的SHA-256来自对应完整本地归档；[patches-261125](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-261125) 完成匿名完整下载SHA-256核对，1423032320字节，固定描述符更新。其余22个公开合集不重传，复用其真实原链接与摘要；osu摘要取既有公开制品回执并核对实际缓存。

生成[批次附件回执](../../../AppCenterServer/bootstrap/gitcode-apps-2026-11-26-assets.json)、[完整恢复清单](../../../AppCenterServer/bootstrap/gitcode-apps-2026-11-26.json)，默认gitcode-app.json切换至该完整清单。由本地已验证公开归档建立独立testing目录 apps-2026-11-26，26/26合集完整摘要校验、28/28入口及全量bootstrap-local --all --offline通过，头显HTTP/HTTPS目录、安装直链及Range检查通过。APK实际ZIP内配置为releaseId apps-2026-11-26、客户端1.0.58、四个新包版本、补丁261125的完整公开描述符。

首次完整构建受同时期Full Space透视代码接口不一致阻断，未改动该代码；工作区更新后重试，Kotlin daemon异常由Gradle自动回退编译，最终Debug及模块边界通过。APK 209442593字节，SHA-256 95e9654747927e1dbc852297f9dd41c4daa516e1e3025e7ae8dddb95e14490e4；保留数据仅安装成功。未启动应用、未清数据、未执行本轮动态业务回归或Android Release。先前已完成的用户身份真机测试不改写为本次新APK运行验收。

## 初始化前提醒

按[首次使用](../../design/platform/GUEST-IDENTITY.md#首次使用)和[环境传输](../../design/platform/runtime/lifetime.md#shared-space-环境传输与恢复)，先在单次请求中分离下载和解包，再把前台提醒移至创建用户之前，提交账户后继续介绍。保留三秒倒计时、用户名与两次密码匹配，覆盖空密码。沿用透明引导窗，用[确定式圆环](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_progressindicator.md)和完成标记显示两个安装阶段，按真实字节采样网速。静态检查及 Debug 构建后清除应用数据，卸载重装。手测下载先完成、先提交账户、返回再继续、断网续传、前后台切换、分卷与缓存、失败重试、两个对勾和既有环境重播。

## 2026-11-27 首次引导账户独立页

依据[首次使用设计](../../design/platform/GUEST-IDENTITY.md#首次使用)，账户表单与欢迎、介绍和就绪共用横向翻页。密码只在非持久化输入状态中。用户手动验证页面、返回、错误状态、密码掩码及提交后继续初始化。

已实现同窗横向切页、返回与重试路由，共用 SpatialUI TextField、Button 及原引导主按钮样式；保留原校验、密码掩码、内存状态及环境安装调用。核对[PICO 中文 TextField](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)和[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)，沿用已锁定 SDK 6.1.9。定向样式检查 0 错误/0 警告，差异静态检查、Debug 构建及模块边界 316 项任务通过，保留数据仅安装成功。未启动应用、未清除数据、未运行动态测试，首次页面翻页、视觉及输入交用户手测。

## 最终页等待状态

依据[首次使用设计](../../design/platform/GUEST-IDENTITY.md#首次使用)，让进度区与各页内容共用纵向布局。账户和介绍页保留紧凑进度，最后一页仍在准备时，标题、说明与放大的进度区作为一组居中。翻页复用同一进度及网速采样。静态检查与 Debug 编译后保留数据安装，手测介绍结束时的间距、网速连续性和完成切换。

用户截图中基础系统为 83%，主文案已显示组件下载 0 / 1357 MiB。基础系统解包与组件预取并行，主文案误用了后台传输状态。按当前节点区分主任务与后台网速，保留预取并行。待手测基础系统解包时不显示组件下载量，打勾后再显示组件实际进度。

前台与预取共用五秒滑动平均，按实际采样间隔每秒更新。网络等待使用系统回调，不等读取超时。编译采样边界用例，手测间歇到包、连续停滞、断网与续传；不改来源选择和重试。

2026-11-27 已补齐最终页中英文等待标题及说明，定向样式、Debug 构建和模块边界检查通过，保留数据仅安装。部署前确认该次初始化 rootfs READY、进度 24/24 DONE，不作为本次排版的验收证据。

## 2026-12-04 首次使用的文件访问询问

依据[首次使用设计](../../design/platform/GUEST-IDENTITY.md#首次使用)，移除欢迎页的独立授权按钮和缓存状态对开始按钮的前置限制。在真实首次安装时，由开始操作复用同一系统授权页面，返回后重新读取权限并进入账户页；授权页面不可用也进入账户页。基础环境与补丁成功提交后，复用现有下载器释放未授权首装所用的私有传输归档。交付按 Debug 编译、静态检查及保留数据仅安装执行。手动验收覆盖允许、直接返回、已有权限及安装后的缓存行为。[Android 所有文件访问](https://developer.android.com/training/data-storage/manage-all-files) · [Activity Result API](https://developer.android.com/training/basics/intents/result) · [PICO WindowContainer](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)

当前锁定 SDK 6.2.8 的空间窗口 Activity 支持 AndroidX Activity Result Registry，返回后查询系统的实际权限。定向样式检查 0 错误及 0 警告，Debug 编译、模块边界检查及保留数据仅安装通过。实际授权返回、首次安装和缓存释放待用户手测。

## 首次文件与麦克风授权

按[首次使用](../../design/platform/GUEST-IDENTITY.md#首次使用)将授权从欢迎页移到首次初始化完成后的首页。先由引导传递一次提示，再在首页显示中英文说明，确认后复用系统请求。手测首页先显示、暂不授权、部分或全部已授权和重播跳过。

依据[首次使用](../../design/platform/GUEST-IDENTITY.md#首次使用)和[麦克风](../../design/desktop/experience/continuity.md#linux-应用麦克风)，先串行处理文件授权返回和录音请求，设置读取同一系统权限，再将前台会话接入现有 PipeWire 1.6.9。按 [Android 运行时权限](https://developer.android.com/training/permissions/requesting)、[AudioRecord](https://developer.android.com/reference/android/media/AudioRecord) 和 [PipeWire 流接口](https://docs.pipewire.org/page_streams.html) 使用系统录音和共享音源。手测覆盖授权、拒绝、返回、已有环境设置、ChatGPT 听写、停止及退出后麦克风释放和播放共存。

## 普通应用网络接口发现

依照[设计](../../design/platform/GUEST-IDENTITY.md#普通应用网络接口发现)，先用普通 UID 确认 RTM_GETADDR、接口标志、UDP 及被拒绝的订阅范围，再为受管 Chromium 系列启动提供只读地址观察器，通过[Android 网络回调](https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback)触发更新。按 [Chromium 地址跟踪](https://chromium.googlesource.com/chromium/src/+/main/net/base/address_tracker_linux.cc)的读取顺序提供地址与链路状态，保留 PRoot 原始错误和其它客户端路径。静态检查、Debug 编译部署后分别核对零候选 demo 与实际语音。证据见[本机对照](../../evidence/development/chatgpt.md#webrtc-本机对照)。

已实现并完成 Debug 安装。默认 Chromium 页面从双方零候选恢复到双方各选中一对，双向回显成功。实际语音按用户决定交手测，[结果及未测范围](../../evidence/development/chatgpt.md#webrtc-默认接口修订)。

## 2026-12-13 设备枚举中的身份映射

依据 [statx 文件身份映射](../../design/platform/GUEST-IDENTITY.md#statx-文件身份映射)，先用独立追踪器测量等待，再减少宿主身份重复读取与无用的路径缓冲区清零。以原生、加速、纯 ptrace 和 SIGSYS 兼容回归核对身份、硬链接和拒绝结果，在同一设备对照目录查询、全量设备查询和 tty 查询。路径解析结果改变或吞掉权限错误的方案不进入产品。

0016 已完成 Debug 构建、安装和[专项回归](../../evidence/tracing/enumeration.md#proot-目录属性查询与-tabby-复验)。身份与拒绝行为通过，未证明枚举稳定提速。

## 公共路径解析

按[路径解析与绑定选择](../../design/platform/GUEST-IDENTITY.md#路径解析与绑定选择)，对照 [Termux PRoot](https://github.com/termux/proot/tree/master/src/path) 和本地锁定源码，先核对前缀方向、根、尾斜杠和嵌套绑定，再消除普通分量的重复拼接。通过主机路径对照和 Debug 的三种枚举核对结果与耗时，区分解析局部收益与整个枚举耗时。父链和属性不跨调用复用。

0017 已完成主机对照、Debug 构建、覆盖安装及[公共路径验证](../../evidence/tracing/batch.md#proot-公共路径拼接对照)。局部字符串工作减少，仍未证明完整扫描稳定提速。

## 追踪事件的临时对象

按[追踪事件的临时对象](../../design/platform/GUEST-IDENTITY.md#追踪事件的临时对象)，先测固定次数的 FD 查询与打开关闭在增加休眠线程时的表现，核对 [talloc 官方 API](https://talloc.samba.org/talloc/doc/html/group__talloc.html) 和锁定 2.4.3 的子节点释放实现，再复用每个任务的空容器。用生命周期、目录绑定、身份专项和真机同负载对照。不能以容器复用推断追踪次数下降。

0018 已完成主机和 Debug 真机[追踪事件对照](../../evidence/tracing/batch.md#追踪事件容器与设备目录替换对照)。复用容器减少了主机分配成本，完整扫描仍慢。两种缩短属性路径解析的实验分别在目录替换、链接改向时产生差异，未采用。

