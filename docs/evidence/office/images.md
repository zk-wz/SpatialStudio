# GIMP、PNG 与文件浏览（1）

[办公、文献与桌面工具](README.md)

## Full Space打开Thunar失败的只读排查

2026-11-16，用户报告Full Space打开Thunar报错。本轮仅通过仓库ADB入口读取已有日志、会话输出、包信息与环境文件元数据并对照源码，未启动、重启或重试应用，未注入输入、截图、清数据或执行运行测试。现场Android16、固件incremental为20261113034845，rootfs20260815、通用环境261115、Thunar4.20.10-1。读取时APK为Debug1.0、targetSdk36，安装时间为23:05:17；故障发生在此前宿主进程，不能用读取时APK身份代替故障APK的精确构建身份，Release不在本轮范围。

已有日志的北京时间顺序：22:58:56执行Thunar标准入口，22:58:57～58收到同一窗口创建及尺寸更新，仅证明启动到窗口层，不代替画面验收。23:02:02会话报4006、guest control socket closed，随后前台服务停止，控制通道关闭原因未知。23:03:01新会话进入RUNNING，D-Bus与音频存活检查成功、凭据服务就绪，但23:03:05和23:03:39两次用户应用请求在公共准备阶段报4008、font_defaults_unavailable，未进入目标执行。失败事件没有目标argv，不能仅凭日志逐一绑定到Thunar；应用归属依据用户报告，不补造复现。

GuestAppLauncher.launchUserApplication把字体、语言和编解码环境置于同一个try，任一普通异常均转换为font_defaults_unavailable，且丢弃异常类型与失败环节。因此只确认公共启动准备异常，不能据错误名认定字体缺失。现场linux.fontSize为MEDIUM，字体环境函数只返回倍率；系统语言zh-Hans-CN使用的zh_CN.utf8三项完整性文件均存在，修改时间仍为11月15日。HostCodecBroker.environment在首次或关闭后重建LocalServerSocket，SpatialApplication在会话停止时关闭该桥；服务恢复后的socket重建为后续核查点，现有日志不能确认其抛错或地址占用，也未完全排除字体/语言的历史瞬时异常。

分层结论：直接失败在共享Guest启动准备、窗口呈现之前，尚无证据指向宿主权限、PRoot系统调用限制、Thunar自身或Full Space专属路径。会话输出的Thunar缩略图服务缺失警告属于此前已出窗请求，不能解释此次执行前失败。不改配方、不补删字体、不绕过启动检查；后续应先区分准备环节并记录脱敏异常类型，再据实际失败处理生命周期。原故障复验及会话断开原因保持待定位，应用审核和设备Gate不提升。

## 共享PNG拒绝缓存与元数据支持修复

2026-10-26，用户确认当前问题已解决；确认范围为本节PNG拒绝与根目录缩放额外等待，不据此补记尺寸回流原场景或应用完整审核。

2026-10-26，用户明确要求统一实施，不按应用、目录或标题特判。范围为共享image-decoder隔离解析及Host失败处理；通过有界内容摘要关联实际输入后补齐PNG元数据语义，不移除隔离、FD封印、输出/CPU/内存限制或未知颜色/动画保护。失败缓存命中仍显式返回同一拒绝，不伪造解码成功。

Host输入通过既有封印/32MiB校验后，以不移动FD偏移的pread计算SHA-256，连同kind和输出尺寸组成键；最多32项LRU，只记录确定性的无效图像、不支持特征、禁止外部资源三类拒绝，超时、进程死亡、绑定、预算、封印及未知错误仍重试原路径。隔离进程Binder协议独立使用v2正式状态字段，Guest socket维持v1；不从日志或异常文本推断控制状态。错误摘要仅经shell受限Debug入口按需读取，不写图像正文或输入路径。

预算：诊断摘要Debug一次、最终修复Debug一次；每次同签覆盖安装保留数据。原故障在单个正常文件管理器窗口复验，无窗口PNG/SVG隔离、封印、错误和像素Gate独立执行，不跑完整GPU/窗口矩阵；达到资源关联及原故障证据后停止，不扩展为其它应用专项审核。最终Debug已完成下述主机与真机针对性复验，完整GPU/窗口矩阵和Android Release均不在本轮范围。

实际请求摘要已确认：Adwaita16×16软链接角标PNG为`8abb9f80da3ad9951a1c4be95b1ecd53e163fffa133ccbb2a28aa14f6bf8dd16`，首页位置PNG为`f0bfd45a7129a8951fc33d3cde06c03fa247cc2927d6cbcca4f090dfcc29d7d3`；两者在诊断修订均返回Unsupported，前者随后命中拒绝缓存5次。资源指纹来自真实请求，经公开系统图标哈希关联，未把图像正文纳入日志或Git。

依照[PNG第三版eXIf规范](https://www.w3.org/TR/png-3/#eXIf)实现有界TIFF解析：支持II/MM字节序、主图八种Orientation，先实际变换RGBA和alpha再缩放；支持不含方向且声明sRGB的Exif子目录元数据。最多1MiB元数据、16个目录、4096个字段，检查偏移、长度、循环和主图方向；读取IDAT后的eXIf并严格校验附属块CRC。ICC/cICP、未知颜色转换、16位、APNG及SVG内嵌Exif PNG仍拒绝，不把忽略元数据当作支持。固定png0.18.1及现有依赖未升级，未新增第三方解析库或放宽原进程预算。

最终Debug沿用SDK6.1.9、客户端清单1.0.47与现有冻结Guest基线，同签覆盖安装，rootfs/home保留；本地与设备APK SHA-256一致，为`b84d14af4bb51ff0ce896b85a3505abcd2f41a1870d9dd2c79608788b581a451`。17项Rust图像测试、3项拒绝缓存JVM测试、102项app JVM测试、模块边界及Debug构建通过。真机无窗口Gate共33项通过：12项解析/像素/隔离与缓存检查、11项socket传输/包含与拒绝恢复、11项崩溃/超时/复用回收检查；其中覆盖八方向实际隔离进程像素、封印、pread不移动借入FD偏移、缓存按尺寸区分、损坏后恢复、32次请求回收及10秒空闲退出，超时约5307ms明确失败并退出。保护未降级。

最终版本从正常应用中心入口创建一轮Thunar4.20.10-1，原home位置图标及根目录/bin、/lib、/sbin三个软链接角标均显示真实图像。根目录同窗1472×967→1280×800缩放一次，复用相同只读/proc采样每5ms、6秒：1170个ppoll样本、7个running、1个readlinkat，没有futex样本，主线程3个10ms tick、PRoot1个tick。修复前相同操作三段389/338/342ms的futex等待未再出现；从本次正常应用窗口创建至最终检查没有image_decode_failed，生产拒绝缓存没有PNG条目，也未新增拒绝项，排除仅由缓存隐藏原失败的解释。宿主尺寸请求至Surface仍约129ms，此次未把普通空间窗口响应延迟或头显主观流畅性宣称为零。

原故障PNG拒绝及相关根目录额外等待按I03/I05标已解决；尺寸回流I04的头显原操作、整体Thunar审核及其它性能问题独立保持开放。输入监听未恢复；临时只读采样器、设备侧采样/捕获/请求结果精确清理，保留当前根目录窗口供用户体验。证据原件位于忽略目录`tmp/shared-png-fix/`，复现使用既有shell受限`image_decoder_gate`、`image_decoder_transport`、`image_decoder_failures`及按需`image_decoder_rejections`，不设常驻输入或图像监听。

## Thunar根目录缩放延迟与权限排查

2026-10-26，用户报告同一Thunar在根目录/缩放需要等待零点几秒，在/tmp等目录不明显；本次目标为区分权限拒绝/重试、同步元数据调用与界面布局/绘制耗时，保持原Android权限、PRoot与应用配置，不读取目录内文件正文。当前Debug及Thunar4.20.10-1沿用既有已安装供给；根目录问题不先按名称或权限假设改应用。

已完成最小普通Guest UID1000检查：对根目录项及/tmp执行stat、GIO权限/挂载点属性查询，对已标记挂载点执行Thunar图标角标路径使用的g_file_find_enclosing_mount，并对/与/tmp查询文件系统容量。20个路径合计约25.19毫秒；每次stat约0.07～0.48毫秒，属性约0.30～0.67毫秒，挂载点查找约1.72～2.53毫秒；/与/tmp文件系统信息约0.19/0.25毫秒，均成功，没有权限错误。该结果证明这批元数据操作没有单次零点几秒阻塞，不能替代Thunar实际主线程调用轨迹，也不证明Android/sys目录可读或应用没有其它访问。

已读取[官方4.20.10源码](https://archive.xfce.org/src/xfce/thunar/4.20/thunar-4.20.10.tar.bz2)，归档SHA-256为a5a32b51028dc821155e44cdec025fe70398bae193c619ae6ba8b1babf6f49f1：图标绘制读取缓存权限信息，挂载点角标会同步查找所属挂载；状态栏文件夹信息走任务。该版本GitHub镜像最高4.20.9，未将其它版本当作当前源码。原窗口已经被PRoot跟踪，未附加第二个ptrace跟踪器；使用run-as身份读取现有进程的/proc syscall/stat，每5毫秒采样一次、每组6秒，只记录系统调用编号、状态及CPU计数，不记录参数或正文。


同一存活窗口在/tmp与/下均从1472×967缩至1280×800，各一组；/tmp主线程CPU约3个10ms tick，PRoot约2 tick，约1150个样本为ppoll，无长futex等待；根目录CPU与PRoot用量相同，但有三段futex等待，分别约389、338、342毫秒。根目录这三段结束时，Host恰好分别记录kind=1 PNG的image_decode_failed，elapsedMs=379、336、339，code=-15，随后释放工作进程，requests=0、cpuMs=0。/tmp同期没有相应三段等待。两个目录缩放后宿主首个呈现分别约24.7/8.9毫秒，因此根目录额外等待没有表现为更重的Host绘制；可见性在样本后段切换过，数据只用于阻塞归因，不作为纯性能基准。

当前证据把根目录延迟定位到共享PNG解码拒绝及逐次重建隔离工作进程，而不是本次检查的目录权限/文件系统元数据调用；-15来自image_decoder::Error::Unsupported，修复前PNG解析会拒绝16位、动画、ICC/cICP/Exif及未承诺的色彩元数据，不是EACCES。每次失败都释放工作进程，使重绘再次遇到同一不可解码资源时重复付出约0.3～0.4秒的绑定/解码失败等待。后续真实请求摘要已关联到软链接角标，公共Exif修复与原场景复验见上节。

只读检查发现系统Adwaita/16x16/emblems/emblem-symbolic-link.png含sRGB与eXIf，8位RGBA、16×16，SHA-256为8abb9f80da3ad9951a1c4be95b1ecd53e163fffa133ccbb2a28aa14f6bf8dd16；IFD0只有Exif子目录指针，没有Orientation。Thunar上游绘制软链接时加载该类角标，根目录含/bin、/lib、/sbin三个软链接；后续通过正式拒绝状态与内容摘要确认实际资源。首次有界FD元数据观察未获得指纹，未扩大为读取未知文件正文；最终实施保持隔离、封印、资源预算和颜色/方向语义。

初次只读排查未改权限、应用配置或产品代码，也未重装APK、新建Linux窗口或恢复输入监听；临时探针均已清理。后续实施与最终Debug复验见上节，不能将PNG问题I03及根目录额外等待I05的解决扩展为尺寸回流、全部卡顿或完整Thunar审核完成。

## Thunar窗口宽高反复变化

2026-10-26第二次现场：用户再次维持异常并报告操作明显卡顿；只读日志再次确认640×1080与728×1086交替，逻辑512×864与582×869，尺寸请求到Surface约0.12～0.14秒，结束configure约120毫秒后发出，反向geometry提交晚约0.57秒。代码当前只在resize_settle_deadlines存在或geometry等于当前目标时阻止回流，没有将响应提交关联到已发送的resize configure序号；这是待验证的迟到响应误判缺口。已实现按实际提交configure序号识别迟到响应的公共修复，保留客户端真正自主resize；现场原协议序号未被记录，最终因果与头显原场景仍需复验。卡顿与不断重建尺寸的关联已观察到，输入延迟的独立成因未证明。

2026-10-26，用户报告当前Thunar窗口宽高持续变化。沿用移除输入监听后的Debug与既有单PRoot/Smithay；本次只读观察当前存活窗口及已有结构化日志，没有注入输入、关闭/重建窗口、安装APK或重新加入监听，新增窗口及完整矩阵均为0。

已确认真实Surface尺寸变化：一段2026-10-26T05:25:17.551658Z～05:25:47.305247Z的29.75秒记录包含31次Surface尺寸回调，初段有若干过渡尺寸，后段在640×1140和839×886之间交替，各出现8次。最后12次回调均交替这两个尺寸，间隔约0.8～1.2秒；每次存在client_geometry_resize_requested、Host resize_requested、实际Surface变化及新的Wayland configure。对应逻辑尺寸为512×912与671×709，倍率为125%；Host外沿再加两侧各24px透明frame。这证明尺寸协商链路反复触发，不能只凭事件名断定Thunar自主请求是最初原因。

采样过程首个快照703×1144，随后640×1140、839×886；后续6个快照及05:26:51Z末次查询均为839×886且Surface有效。最后实际Surface变化发生在05:25:47Z，因此本次记录同时包含异常片段及随后暂时稳定，不能写成整个观察期持续变化或已经修复。需要进一步区分客户端迟到geometry提交、Host/Wayland configure回流和此前交互触发；与触控板滚动修复的因果关系未证明。首次采样仅观察并记录，未修改产品代码，后续修复范围见下；Android Release不在范围。


修复采用项目固定Smithay0.7.0/a166cf4c的XdgToplevelSurfaceData.current_serial（实际成功commit对应的配置），每次发送resize configure保存序号。已提交配置早于最新resize时，不把geometry差异再次发送给Host；最新/更新序号的真实客户端自主resize、现有min/max与物理目标刷新保持。32位序号回绕、迟到/重复旧响应、结束resize取代中间响应、后续激活配置及正常自主geometry均有生产纯模型回归。依据为[固定Smithay源码](https://github.com/Smithay/smithay/blob/a166cf4c/src/wayland/shell/xdg/mod.rs)及[xdg-shell协议](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)的ack/commit关联；freedesktop官方站本次访问被Anubis拒绝，未更改上游。

Debug修复版SHA-256为4a800fa0943b67c0a970d724323b6281ba4b1290ac9e46f006371106a09439ff，设备base.apk一致；同签覆盖安装保留数据，SDK6.1.9、1.0.47清单、本地testing来源及冻结overlay保持。70项window-model、78项Host窗口JVM、Rust格式及模块边界通过。一次独立geometry探针真实调整到1920×1080，恰好一次自主尺寸请求，正常关闭无升级；随后从正常应用中心入口重开Thunar，串行请求640×1080、728×1086、1100×700，末次之后7次实际Surface采样均1100×700且有效，PixelCopy文件列表与工具栏完整。该轮没有自主尺寸反向请求，也没有触发迟到序号拒绝日志，因此只证明正常路径和定向缩放稳定，尚不能独自证明原迟到分支已在真机命中或实体卡顿消失。

本次完整矩阵0次、自主geometry探针1个且已关闭，之后保留重开的Thunar供用户原场景复验，最多同时1个测试窗口。没有恢复输入监听或操作正文记录；暂不把操作迟缓全部归因于尺寸循环，等待头显原缩放与点击/滚动确认。

## GIMP重装后的初始窗口尺寸

2026-10-08，当前Debug1.0.14、GIMP3.2.6-2、MEDIUM125%。用户保留的小窗口实际Surface899×614，PixelCopy已查看，工具箱和面板正常但编辑区窄。设备系统/etc/gimp/3.0/sessionrc已经是1720×976，SHA-256为f8c51790c5ef5e70cf7a0a897a2982a789d0501df96d8be571176dd3aeba5e1f；实际HOME为/home/spatialdesktop，没有GIMP3_DIRECTORY或XDG_CONFIG_HOME覆盖，个人.config/GIMP/3.2/sessionrc仍保存单窗口719×454。卸载重装保留HOME，个人会话优先使小尺寸继续生效。不是当前APK遗漏系统默认，也不是PRoot或父子关系缺陷。

GIMP3.2.6上游[系统sessionrc](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/etc/sessionrc)为单窗口800×600，2770字节，SHA-256为97fcaa1cdac0ef83feee4b4b1e8940e5c58a657d7c227c1e72acf056a652ff26；[session_init](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/app/gui/session.c)先读个人会话，不存在时读取系统默认；[官方窗口管理说明](https://docs.gimp.org/3.0/en/gimp-prefs-window-management.html)规定退出时保存位置和大小。访问日期2026-10-08。“全新配置首次启动”和“保留旧个人配置的卸载重装”必须分别判断，前者通过不能证明后者已恢复正常尺寸。

客户端RootfsManager只采用摘要匹配的原厂系统配置，将单窗口默认改为1720×976，其余工具箱、面板和记忆行为保留；个人会话与定制系统配置不自动覆盖。采用原子文件发布，启动和包安装后的公共GUI准备调用，覆盖先开终端再装GIMP的情况。窗口模型仍按自然尺寸及用户字号统一缩放和限幅，没有GIMP名称特判。该默认实现的Debug1.0.13制品SHA-256为bbc326ba4137b3dfbb7a9c6d896738149e474bdf7e0d863706fbea312fab85a2，37项rootfs-manager检查和模块边界检查通过；无个人会话的新profile首启2150×1266、调整后重开1800×1000，验证证据在tmp/gimp-size-restore/。这项默认配置仍有效，不将其宣称为旧个人配置迁移。

本次按用户要求修正实际已有尺寸：先保留个人sessionrc备份，再只把单窗口(size 719 454)改为(size 1720 976)，原子发布且保持文件权限，逐字节核对其余内容未变，包括左/右面板宽188/261和位置。同步经公共resize入口将原有GIMP窗口调整为2150×1266，使当前窗口尺寸与后续保存一致；用户窗口保持打开。此次没有产品代码或APK变更，没有删除个人配置、清数据、重装应用或修改其他应用设置。实际个人文件摘要由ed1f48026cf2405c87e0972c47ddfde0d521aef6da3eb48227a08a5c50d2ddbb变为00618b05f1c59adff00ad3d155c953d0e8d54f6dea5f87ce084ffc9d094484c5。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：宿主已支持目标尺寸 | 原窗口2150×1266实际出图 |
| PRoot | 不改：没有调用或权限兼容错误 | 实际个人配置719×454被正常读取 |
| Linux公共环境 | 不改：系统首次默认继续1720×976 | 当前系统文件及摘要确认已生效 |
| 共享平台 | 不改：使用现有resize和统一缩放 | 原窗口与启动副本均正确显示 |
| 应用自身 | 修复：按用户要求一次调整已保存的尺寸 | 个人会话覆盖默认，其余配置保持 |

动态复验一轮：先查看原窗口放大后的PixelCopy；再将修正后的实际个人sessionrc原样复制到独立临时profile，通过上游支持的GIMP3_DIRECTORY及正常GuestAppLauncher打开唯一自有测试实例，不在启动后调整它。该实例一打开实际Surface即2150×1266，PixelCopy已查看，工具箱、面板及欢迎内容正常。测试实例正常关闭，临时profile清理；再次读取实际个人配置仍是修正后的完整内容，原用户窗口仍2150×1266且有效。本轮验证的是当前保留会话文件的启动尺寸，不宣称已关闭并重开用户原窗口，也不覆盖其它个人偏好的迁移或PICO最终光学合成。

证据在tmp/gimp-current-size/result.json、windows.json、personal-sessionrc、system-sessionrc、resized-window.json、retained-start-window.json和final-windows.json；实际截图为tmp/spatial-device-debug/20261008-224451-231546-capture/（原窗口）、20261008-225101-890143-capture/（调整后的原窗口）、20261008-225146-601800-capture/（保留会话副本启动）。复查使用Debug窗口快照命令，再按实际返回的windowId调用同skill的capture；已有成功证据不重复开窗。此尺寸以当前125%字号档为准，其他字号沿用共享缩放，用户后续手动修改仍正常记忆。

```bash
python3 scripts/device_debug.py windows
```

本轮只验证Debug；Android Release不在本轮范围，默认不交接换装命令。

---

[前篇：LibreOffice 恢复与图像解码（2）](libreoffice-2.md) · [后篇：GIMP、PNG 与文件浏览（2）](images-2.md)
