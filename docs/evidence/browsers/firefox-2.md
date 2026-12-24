# Firefox 启动、供给与标签崩溃（2）

[浏览器与网页视频](README.md)

## Firefox当前标签崩溃与继承过滤冲突

2026-10-13，Debug客户端1.0.21、Firefox157.0-2、glibc2.43、PRoot现有0001～0008补丁，目标Android16/API36、PICO OS6.2.0。应用中心实际启动日志05:11:12.781UTC，主程序及Wayland窗口已创建，标题为Tab crash reporter；随后内容及媒体子进程反复调用99、data=0、SIGSYS-blocked=0，退出信号31。Linux会话保持RUNNING，父程序TracerPid仍对应存活PRoot，设备实效子进程上限256。本次故障已与前次数量清退PRoot区分，不是尚未发送启动命令。当前libxul.so摘要508a1b6ed393310da65cc291b23e4c52253c85d0998a775a0113cecaab5fb86c，与已签157.0-2构建payload一致。

固定[Firefox157 SandboxFilter.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/linux/SandboxFilter.cpp)对set_robust_list明确Allow；本轮直接联网取得文件SHA256为5e0d66aeed0fa8551ada38d27c99f073dd7ba72133f2b0f1676b9bce69b062eb，与配方官方源码树一致。其[Trap分发](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/chromium/sandbox/linux/seccomp-bpf/trap.cc)只把正数RET_DATA视为自身回调编号，零标记不是有效回调编号；不能把零标记直接解释为Firefox拒绝此调用。Android16的[Bionic调用表](https://raw.githubusercontent.com/aosp-mirror/platform_bionic/android16-release/libc/SYSCALLS.TXT)及[应用附加允许表](https://raw.githubusercontent.com/aosp-mirror/platform_bionic/android16-release/libc/SECCOMP_ALLOWLIST_APP.TXT)均未包含该接口，但这些上游表独自不能证明目标固件行为，下面以同UID会话实际对照为依据。

最小ARM64静态程序通过现有Debug诊断入口，在同一PRoot及普通Guest UID内运行一次，无GUI、额外会话或安装事务。三个子进程串行使用自身robust_list_head；程序只记录返回值、errno、信号编号和标记，不访问用户资料。独立诊断处理器把真实拒绝返回为ENOSYS，不冒充内核成功，不注入Firefox或产品配置。预定停止线是区分继承过滤与自身过滤，三项完成后停止。

| 对照 | 实际结果 | 判断范围 |
|---|---|---|
| 未加应用过滤器 | 调用失败，errno38，诊断处理器次数0 | 现有PRoot将宿主拒绝转成ENOSYS |
| 添加允许全部调用的过滤器 | 调用失败，处理器收到99、data0，次数1 | 自身允许仍触发继承拒绝，排除该测试策略自身拒绝 |
| 添加显式TRAP85过滤器 | 调用失败，处理器收到99、data85，次数1 | 自身拒绝仍按真实标记交付 |

三项子进程均正常结束，ROBUST_ORIGIN_COMPLETE failed=0。AArch64调用99为set_robust_list；未测宿主内核在其它UID或无继承过滤器时的能力，因此不能写成内核缺少该功能。现有PRoot加速过滤器使用RET_TRACE；对照自身过滤器为ALLOW，故观察到的RET_TRAP来自更早继承规则。真实应用日志与固定允许策略共同指向该宿主限制和PRoot分流兼容冲突；仍未直接转储Firefox每个线程的实际BPF，也未通过产品修复证明所有网页、媒体或其它后续限制已消失。

具体共享机制位于tracee/event.c的SIGSYS分支：guest_seccomp_may_apply为真时，零标记也保守交付给客户端；tracee/seccomp.c现有宿主兼容路径对set_robust_list返回ENOSYS，仅在没有客户端过滤风险时采用。这项保护避免吞掉真实客户端TRAP0，却不能辨别客户端Allow、宿主TRAP0的组合。不能因本次宿主来源已证，就把所有data0改为吞掉；[Linux过滤器规则](https://docs.kernel.org/userspace-api/seccomp_filter.html)规定按动作优先级组合，RET_DATA不携带过滤器身份，同优先级使用较新规则的数据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：记录当前UID对调用99的真实拒绝 | 允许全部调用的独立策略仍收到继承TRAP0 |
| PRoot | 待查：实现按完整客户端策略识别继承拒绝 | 当前仅记录存在过滤器，不能区分来源 |
| Linux公共环境 | 不改：保留glibc与现有依赖 | 固定程序摘要一致，未证缺包导致本次退出 |
| 共享平台 | 不改：不重启会话或更改开窗串行策略 | 会话、PRoot、宿主及其它浏览器仍存活 |
| 应用自身 | 不改：保留现有沙箱与封印检查 | Firefox允许99，未证其规则遗漏 |

建议优先评估共享PRoot的安全兼容修复：保存并准确评估成功安装的客户端过滤规则，覆盖架构、原始参数、过滤叠加、线程同步、fork及exec继承。只有完整客户端策略允许该原始调用且能证明拒绝来自继承宿主规则时，才使用已有宿主失败转换，返回真实不支持的ENOSYS；客户端TRAP0、带编号TRAP、ERRNO、KILL等拒绝必须保留，未知来源仍保守失败。规则快照必须与实际安装字节一致，解决并发修改和TSYNC的观察边界，不能只靠已知调用编号、过滤器存在位或应用名特判。此为候选方法，未实现、未证明足以恢复完整Firefox；不要求为本次分析扩展系统固件或替代架构。

原默认保护配置网页不可用。用户已明确要求Firefox与其它浏览器一样关闭内部沙箱，当前已按Firefox专属启动身份部署内容、RDD、Utility、Socket及GMP配置；共享内存封印及接收检查保持。该接受范围不授予真实namespace能力或完整安全隔离，既有来源诊断保留，当前部署与视频类型见[关闭沙箱部署](sandbox-2.md#firefox关闭内部沙箱配置与视频解码验证)。

本轮零次新建应用窗口、一次无窗口三项对照。采集现有Firefox Surface时目标已不在当前快照，未重新打开、未取得新的PixelCopy证据，不用早先的有效Surface状态补写本次画面通过。用户窗口和其它应用未由Agent关闭或重启；未换装APK、重装Firefox、修改用户profile、关闭保护或调整系统配置，Release不在范围。原始证据保存于忽略目录tmp/spatial-device-debug/20261013-141209-126553-collect及tmp/firefox-current-diagnosis的结果与来源摘要；临时诊断源码、二进制和设备目录已精确删除。

## Firefox现有窗口新网页连接停滞

2026-10-13用户报告Firefox突然不能联网，Chromium仍正常，并保留Firefox窗口。首次检查时设备Android16/PICO OS6.2.0，运行中的Debug客户端为1.0.22，Firefox157.0-2使用firefox-wayland-unsandboxed-v3；进程14721由存活PRoot31647跟踪，五个Firefox内部沙箱关闭变量在主进程及Socket子进程14870均生效，Android原有隔离仍在。最小验证复用用户原Firefox窗口win-7479c176-0967-4287-876f-372ea77ba6f2，只在该窗口临时增加诊断标签，未由诊断操作重启、换装或改动用户profile。

原哔哩哔哩首页Surface可见且轮播图改变；这些像素不能证明新网络请求成功。在同窗新标签访问https://www.baidu.com/，地址栏持续显示加载状态，页面停留New Tab，超过一分钟未取得新内容；Firefox控制台SearchSuggestionController另有HTTP request timeout，但该错误不单独证明百度主请求失败点。相同Guest会话、相同Android应用UID的curl访问百度返回HTTP 200；Android Wi-Fi显示VALIDATED，默认及IPv4 curl均成功，IPv6单独请求报无法解析该域名。当前Firefox about:networking的DNS Lookup返回百度IPv4地址182.61.200.108及182.61.200.110，HTTPS RR显示NS_ERROR_UNKNOWN_HOST；nsHostResolver短时日志同时显示原生A记录解析成功、TRR未启用。HTTP和Sockets表在采样时为空，Socket进程存活且只见2个socket FD，未直接证明套接字创建调用失败。现有profile未见用户自定义network.proxy、network.trr或network.http偏好；当前浏览器运行时状态仍可能不同于磁盘配置。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保持现有网络权限与Wi-Fi设置 | 同UID Guest curl HTTPS返回200 |
| PRoot | 待查：仅在取得具体socket调用差异时修复 | Firefox未见有效连接，curl共用PRoot成功 |
| Linux公共环境 | 不改：当前DNS及TLS基线可工作 | Guest curl成功，Firefox A记录已解析 |
| 共享平台 | 待查：区分窗口生命周期与浏览器网络 | 页面停滞时Surface有效，后因不可见分离 |
| 应用自身 | 待查：定位连接调度及Socket进程 | Firefox DNS成功但HTTP/Socket列表为空 |

首次诊断未取得Firefox主请求具体失败的系统调用或网络错误码。随后设备上的SpatialStudio更新并重启至Debug1.0.25，原进程和窗口已不存在；Firefox157.0-2从应用中心重新打开为新窗口win-4a22214f-0901-478d-826b-7e9dd96c46fd，原用户会话显示“Restore Session”恢复页，未点击“Start New Session”或“Restore Session”。仅在新标签访问同一https://www.baidu.com/，浏览器成功显示百度首页和当前热搜内容，随后关闭自建标签并保留恢复页窗口。此结果证明新进程当前可联网，不能证明旧进程停滞的根因已修复，也不能区分进程重启和客户端更新的影响；问题保持待定位，不修改产品代码。原窗口消失前曾因PICO可见性变为0而Surface分离，当时Firefox主进程及Socket子进程仍存活，未取得浏览器崩溃证据。首次诊断的短时nsHostResolver/nsSocketTransport日志及其临时文件已在进程结束后清理；忽略目录tmp/spatial-device-debug/20261013-151310-506302-capture、20261013-151857-150346-capture、20261013-152036-465816-capture、20261013-154657-018776-windows、20261013-222343-920413-capture、20261013-222525-690609-capture及20261013-222611-896849-capture保存画面/窗口证据，不进入Git。本轮未执行Android Release验证。

## Firefox157.0.1供给与软件版本展示

2026-10-14按用户要求保持Firefox当前正式软件版本，并核对其它应用的官方版本身份。取证时设备Firefox的application.ini为Version=157.0，pacman已安装包为157.0-2；1.0.29是SpatialStudio客户端清单版本，从未作为Firefox包版本。上游Arch Linux ARM已提供157.0.1-1，Mozilla正式源码及发布说明为157.0.1；来源为[Arch Linux ARM包页](https://archlinuxarm.org/packages/aarch64/firefox)、[Mozilla发布说明](https://www.firefox.com/en-US/firefox/157.0.1/releasenotes/)及[固定官方源码](https://archive.mozilla.org/pub/firefox/releases/157.0.1/source/firefox-157.0.1.source.tar.xz)。不把更新版本写成旧网络停滞的根因修复；用户已确认当前联网正常，原故障原因未明。

157.0.1源码SHA256为483bedee9059df2479e4531c443b1073c6ebaed3570bda0c164eb562ee241c4c，现有封印补丁在应用前后均通过检查，完整源码编译与Mozilla打包通过。上游157.0.1-1包的Arch Linux ARM签名通过，usr/lib/firefox之外的成员、文件内容及链接与固定157.0-1基包完全相同；新适配包仍用固定基包和冻结依赖，替换完整Firefox程序资源树。项目签名包157.0.1-2包含Version=157.0.1，包SHA256为960211e2119679b9d3eb16d7321e55138073c24de104c642a451162b74c323ef；属于官方源码加项目共享内存补丁的适配包，不是未经修改的官方二进制。仅Firefox专属五项内部沙箱配置沿用用户已接受范围，Android宿主边界与封印检查保持。

客户端清单1.0.29保留1.0.28的其它应用版本，仅Firefox升级为157.0.1-2，共享入口包为1.0.29-1。固定本地testing来源firefox-157001-20261013-r1包含372包、16合集及18入口，目录SHA256为f0659fe29aa7da9413f6eb5fe27a37156dc56d9ec05e8741b76ed8f7f0abf020；16合集的签名目录、大小/hash、成员、gzip CRC及统一DB核验通过，总计9667368947字节。源码供给区分上游构建基包与最终适配包版本；显式厂商更新要求可验签的历史来源及相同base/overlay/runtime/架构，依赖仍由原冻结成员和锁定签名核对。目录与HTTPS服务最终均就绪；HTTPS重载时校验历史合集超过启动脚本短时等待预算，没有重新启动或跳过校验。

应用中心此前显示完整pacman包版本，包含epoch和发行包/项目修订；没有使用SpatialStudio客户端版本替代软件版本。现在display.softwareVersions按经核实的精确包版本映射实际上游软件版本，APK中的presentation携带映射，CatalogStore解析，StoreMerger按实际已安装版本或未安装供给版本选择，详情页显示softwareVersion；原version字段继续绑定下载、事务、审核与数据策略。未知版本或非匹配入口保持实际包版本，不能借用新版或其它包的映射。社区客户端采用其真实客户端软件版本，平台播放器采用项目自有版本；下表只描述当前固定供给，不代表这些应用都是各自上游最新发行。

| 应用 | 软件版本 | 精确安装包版本 | 版本归属 |
|---|---|---|---|
| Firefox | 157.0.1 | 157.0.1-2 | Mozilla官方源码，项目适配 |
| Chromium | 153.0.8010.36 | 153.0.8010.36-5 | Chromium官方源码，项目适配 |
| VS Code | 1.140.0 | 1.140.0-7 | Microsoft官方ARM64 payload |
| QQ | 3.2.34-53644 | 5:3.2.34_53644-3 | 腾讯官方ARM64 payload |
| Mousepad | 0.7.0 | 0.7.0-1 | Arch Linux ARM官方包 |
| Thunar | 4.20.10 | 4.20.10-1 | Arch Linux ARM官方包 |
| GIMP | 3.2.6 | 3.2.6-2 | Arch Linux ARM官方包 |
| mpv | 0.41.0 | 1:0.41.0-6 | Arch Linux ARM官方包 |
| imv | 5.0.1 | 5.0.1-4 | 官方源码，项目适配 |
| LibreOffice三入口 | 26.8.0 | 26.8.0-2 | Arch Linux ARM官方包 |
| Moonlight | 6.1.0 | 6.1.0-9 | 官方主程序及项目媒体适配 |
| Remmina | 1.4.43 | 1:1.4.43-3 | Arch Linux ARM官方包 |
| Postman | 12.32.1 | 12.32.1-1 | 官方ARM64 payload |
| Obsidian | 1.14.4 | 1.14.4-1 | 官方ARM64 payload |
| Discord卡片 | 1.6.7 | 1.6.7-2 | Vesktop社区客户端，不是Discord官方客户端版本 |
| Slack卡片 | 1.0.0 | 1.0.0-2 | Slacky社区客户端，不是Slack官方客户端版本 |
| SpatialStudio播放器 | 1.0.0 | 无Guest安装包 | 项目自有Host应用 |

服务器141项、app-catalog 83项和app 99项单测通过，Debug assembleDebug及模块边界通过。最终APK内部注册表明确Firefox包版本157.0.1-2、软件版本157.0.1及客户端1.0.29；APK SHA256为1de5c5f08e13271889f74c8d20a259f6a85a8f6f37b86fa31816ff8f62f9714d。设备重连后先确认无Linux窗口，再同签名覆盖安装该固定APK并恢复本地服务反向端口；未卸载、重置或清除home。app_center_refresh返回clientVersion=1.0.29且catalogAvailable=true，app_center_update沿用正常签名安装路径，事务Completed、error=null；设备application.ini为Version=157.0.1，pacman本地记录firefox-157.0.1-2，安装与目录条目均返回softwareVersion=157.0.1。

本轮完整矩阵0次，仅从app_center_open正常入口创建1个Firefox测试窗口，截图1600×1215显示新标签页，点击其百度入口后实际Surface显示HTTPS百度首页，地址栏、页面正文和动态内容正常；正常请求关闭后Firefox窗口已移除，另有QQ窗口保留未操作。启动结果仍为Command:TimedOut，与此前浏览器长驻命令的超时行为一致，实际窗口出图、点击导航和关闭成功，不能以命令超时单独判断启动失败。设备回执及实际像素验证了当前正常访问；旧网络停滞根因仍未定位，不宣称升级修复该根因。详情UI消费的软件版本已由真机目录状态核对，头显详情目视、新版媒体解码与完整审核未验；旧157.0-2的H.264软解证据不代替新版实播。Android Release不在范围。忽略目录tmp/firefox-upgrade-20261013保存构建、签名、合集、固定APK及部署回执，实际Surface取证在tmp/spatial-device-debug，不进入Git。

## Firefox文件关联入口绕过启动环境

2026-10-27，用户报告当前Firefox“Tab crash reporter”窗口，怀疑点击JPG触发，同时图片/视频默认打开方式落到Firefox。本轮先处理此问题；没有重启SpatialStudio或PRoot，没有换装APK、清除Firefox profile、崩溃记录或会话恢复资料，也未关闭用户Tabby。

当前失败窗口确为Firefox157.0.1-4；其主进程环境没有APK精选入口已声明的五项MOZ_DISABLE_*配置，原厂`firefox.desktop`的主入口和三个Action均直接执行`/usr/lib/firefox/firefox`。同段日志反复出现`syscall=99 data=0 SIGSYS-blocked=0`；这是已定位的宿主继承过滤冲突重新暴露于未带既有配置的文件启动路径，不是本轮取得的新minidump栈，也不将所有Firefox崩溃归为此因。原先的配置只在应用中心execOverride生效；Thunar/GIO遵循标准desktop，绕过了该入口。

改为从同一版本清单的结构化启动环境生成标准desktop覆盖：绑定真实包名/精确版本和原始desktop，保留本地化字段、MIME和文件占位符，主入口及全部Action统一带声明环境，D-Bus激活不能绕过配置。目录复用现有APK管理的XDG数据路径；不改pacman包载荷或用户desktop，不向整个Linux会话导出Firefox配置。安装前、会话准备和包事务后更新；包卸载或版本不匹配时只撤销自身覆盖。依据[Desktop Exec规范](https://specifications.freedesktop.org/desktop-entry/latest/exec-variables.html)及[Firefox157沙箱入口](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/linux/Sandbox.cpp)，沿用用户已接受的Firefox内部沙箱范围，不新增共享内存或宿主权限降级。

原用户mimeapps.list仅明确配置网页、部分协议，没有图片/视频项；imv和Mousepad尚未安装。Firefox原厂desktop声明JPEG/PNG/WebP、WebM/Ogg等多类媒体能力，缺省时桌面系统会选择已安装的候选，并非用户配置中把所有媒体显式写为Firefox。MP4不在该Firefox文件的声明中，因此不能由“全都”推断所有具体MIME都已实测选到Firefox。新增清单级defaultHandlers，从目标desktop实际MimeType推导图片→imv、受支持视频→内置播放器、文本→Mousepad、目录→Thunar、网页→Firefox；系统`/etc/xdg/mimeapps.list`仅补缺，用户及系统已有明确选择优先，不按扩展名冒充解码能力。当前播放器仍声明MP4/M4V/MKV/WebM/MOV，其他容器没有扩大支持结论。标准优先级见[MIME默认应用规范](https://specifications.freedesktop.org/mime-apps/latest/default.html)。

已通过现有Debug StoreController执行imv5.0.1-4及Mousepad0.7.0-1的真实签名安装，随后以本轮生产JVM模块、同一APK生成策略和设备实际包元数据生成并补充标准配置。补配中曾把缺失文件读取的错误输出误作原配置，导致GIO忽略格式错误文件；已仅移除该次引入的错误行，校验配置格式并复验，同时加入拒绝畸形系统配置的回归。仅以`xdg-mime`输出判断会漏掉此问题：两者对错误和配置位置的行为不同，最终以GIO和真实Thunar操作共同取证。

正常关闭原崩溃窗口后，标准GIO desktop入口创建的新Firefox主进程实际带齐五项既有配置，4032×2268测试JPEG加载完成，Surface截图显示完整雪山图，不再是崩溃页。首次误用尚未上传的测试路径只显示找不到文件页，按测试集指南补传后在同一窗口刷新并取得实图，没有清profile。随后在Thunar选中该JPG并激活，默认启动imv并显示同一图，未打开Firefox；调试按键回执延迟曾造成同次激活额外创建图片窗，已按本轮精确窗口与测试文件清理，没有据此重复应用矩阵。

视频同一Thunar窗口的菜单显示“用SpatialStudio播放器打开”，激活后对应30秒1080p60样片真实完成播放，记录为LIBMPV_ANDROID、MEDIACODEC、ANDROID_OPENGL_SURFACE，1746次Surface更新、playingMs30190、errors0、droppedFrames0；播放器窗口随后已关闭，未为截图重复创建，未新增该轮视频像素或完整媒体Gate结论。最终GIO与xdg-mime的JPEG/PNG、MP4/WebM默认一致，文本为Mousepad、目录为Thunar，用户Firefox网页默认保留。

源码与安装代码已同步，当前环境通过真实包事务与生产模块生成的配置生效，用户MIME配置SHA保持；本节记录热补配置和原故障操作，未替换正在使用的正常APK。此前宿主缺少bison的构建阻塞已在后续授权安装中解除，完整Debug构建、最终空白安装及正常文件入口结果见[全新初始化验证](../distribution/startup.md#全新初始化的默认程序验证)。测试窗、临时查询脚本和视频链接已清理，官方JPG素材保留。没有Android Release验证。

---

[前篇：Firefox 启动、供给与标签崩溃（1）](firefox.md) · [后篇：Firefox 视频、共享内存与隔离边界（1）](sandbox.md)
