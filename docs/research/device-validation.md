# 真机验证索引

> 当前目标：PICO Swan B3110、Android 16/API 36、arm64-only，PICO OS 6.2.0。
> 各分册注明实际证据固件、软件版本与范围；当前 Debug 与 Release 验收分开。

2026-10-18的[Blender应用中心下架](device-validation-phase6.md#blender应用中心下架与普通运行路径恢复)：1.0.45与无Blender testing供给通过统一核验和Debug构建；覆盖安装后应用中心状态为1.0.45，完整导出无Blender。验证没有启动Guest图形应用或触发GPU故障路径。

2026-10-16的[LibreOffice恢复弹窗诊断](device-validation-phase6.md#libreoffice恢复弹窗裁切与输入诊断)：实际恢复界面被迟到交互回调恢复旧边界而裁切，精确点击可更新复选框。共享宿主已修复临时尺寸状态，72项窗口单测及Debug构建通过；保留数据安装后扩展尺寸保持，用户确认恢复弹窗点击正常，完整Debug回归62/62通过，原故障已解决；完整办公审核开放。

2026-10-16的[播放器底栏边界裁切](device-validation-phase6.md#播放器底栏继承主窗口小圆角裁切)：Debug1.0.42保留数据部署，底栏自身只定义上方圆角，整体继承主窗口内容边界与小圆角。69项本轮检查、初始/播放/缩小下角透明区及实际视频帧通过；[固定深色浮窗](device-validation-phase6.md#播放器固定深色浮窗与初始控制栏)与前序控制保持，头显、悬停及完整像素Gate开放。

2026-10-16的[应用中心静态清单与按需下载](device-validation-phase6.md#应用中心静态清单与按需下载)：Debug1.0.39将21个官方应用及内置播放器固定编入APK，未知本地入口动态扫描；浏览零服务器请求，离线冷启动与卸载后仍保留条目，点击安装后明确反馈连接失败，恢复后Postman签名重装成功。289项主机检查及模块边界通过，用户数据保留；应用审核、头显及Release范围保持。此前[供给连接恢复](device-validation-phase6.md#postman卸载后的目录与下载连接恢复)仅说明旧版环境故障。

2026-10-15的[Discord表情诊断](device-validation-phase6.md#discord部分表情显示为空框)与[共享Emoji自动供给](device-validation-phase6.md#共享emoji字体自动供给与复验)：缺字来自Linux字体覆盖缺口；固定Noto Color Emoji2.051随APK供给，新环境初始化和已有环境会话启动自动补齐。132项主机检查、Debug保留数据升级及Vesktop1.6.7-2正常入口实际像素通过，原空框恢复彩色表情；未改图形链路及标准字体规则，头显最终合成未验。

2026-10-15的[高级说明页与管理窗口统一滚动条](device-validation-phase6.md#高级说明页与管理窗口统一滚动条)：新增PRoot架构、编号能力/限制、Guest root和联系占位说明；所有管理页面的可滚动区域及顶部横向导航共用位置滑块。Debug1.0.38保留数据部署，99项app JVM、基础smoke与中文页面/网格/分类侧栏的实际滚动淡出通过；最终APK与同轮前版的画面范围分开记录，英文运行、列表/横向溢出及头显体验未验。

2026-10-15的[Linux内容圆角抗锯齿](device-validation-phase6.md#linux内容圆角抗锯齿)：Debug清单1.0.37以最终GPU blit连续覆盖率替换整像素裁切，保留12dp透明frame与8dp半径。实际四角11档alpha、四象限颜色、重复呈现及正常终端resize/recreate通过；未清数据，头显最终观感与Release未验。

2026-10-15的[Linux窗口旋转占位](device-validation-phase6.md#linux窗口旋转占位与首帧切换)：Debug已实现首个空提交后的无文字动画及真实首帧同窗切换，当前共享诊断Debug的自然尺寸、提前退出、重建、父关系迁移及Chromium入口通过；自主resize请求排序已修正。方向与全屏保留前版证据，小几何裁剪仍待核对。占位不缩短应用初始化，不代表完整窗口Gate或头显验收。

2026-10-14的[Chromium普通简介与红字提示](device-validation-phase6.md#chromium普通简介与独立红字提示)：Debug清单1.0.32的简介改为普通浏览器介绍，独立红字使用用户原句，并复用Slack提示组件；目录文本和两款详情的实际窗口像素通过，未清数据或启动Linux应用。

2026-10-14的[搜索单行与播放器文案](device-validation-phase6.md#应用中心搜索单行与播放器文案)：Debug清单1.0.30的搜索占位文字完整一行，播放器卡片及详情改为默认播放工具的用途描述；实际管理窗口像素和目录文本通过，未清数据。

2026-10-14的[应用中心全部列表、滚动条与SVG图标](device-validation-phase6.md#应用中心全部列表滚动条与播放器svg图标)：最终Debug清单1.0.29的全部含18个下载入口及内置播放器，自装程序独立归其他应用；审核后的SVG图标、列表/分类/详情滑块和列表静止淡出取得实际窗口像素证据，未清数据，头显体验待确认。

当前固件下AVF的已验证能力与自定义Linux启动边界见[AVF可行性结论](device-validation-phase6.md#avf可行性结论)。

2026-10-14的[LibreOffice启动修复](device-validation-phase6.md#libreoffice启动链与历史配置复核)已修复Guest绝对软链接核验及启动器proc挂载误判；26.8.0-3签名升级和Debug1.0.30/1.0.32正常三入口通过，图标、模板及代表性保存操作已取证。当前共享隔离解码可用，无需恢复旧全局bwrap绕过；完整办公审核及头显验收仍开放。

2026-10-12的[VS Code视频解码现场监控](device-validation-phase6.md#vs-code-视频解码路径现场监控)确认原厂媒体库映射、当前会话无Host硬解调用及Android codec资源，运行证据指向软件解码；用户报告整体流畅但音画偶发卡顿，具体decoderName、视频独立帧率及卡顿因果未取得，不改变应用审核状态。

|文档|范围|
|---|---|
|[设备权限](device-validation-early.md)|release 应用域的 KGSL、DRM、dma_heap、ptrace、W^X 和独立 PRoot 前置|
|[Phase 1](device-validation-phase1.md)|产品骨架、density、容器生命周期和日志|
|[Phase 2](device-validation-phase2.md)|rootfs、PRoot、会话和基础恢复|
|[Phase 3](device-validation-phase3.md)|wl_shm、真实像素、方向和基本输入|
|[Phase 4](device-validation-phase4.md)|Turnip/Zink L1、L2阻断、呈现信号量复用错误与修复复验及性能限制|
|[Phase 5](device-validation-phase5.md)|多窗口、parent/popup/subsurface、关闭与可见性|
|[Phase 6](device-validation-phase6.md)|管理页中英文/持久偏好与Guest系统语言隔离、英文Search占位验证，官方供给全部与本地其他应用分类、imv中心打开策略与文件选择对话框边界、管理页单击安装/按钮间距Debug验证、显示窗口无法调回视野的头显与系统日志对照、Firefox 157.0-1本地HTTPS安装与用户网页验收、版本配方/imv 5.0.1-3局域网安装与实图、离线终端及预装foot默认尺寸、窗口集成、输入、音频、媒体、本机文件授权/映射、媒体尺寸对照、测试集上传三种复制语义、Writer/Mousepad通用容器恢复及正常/强退交互验证、系统IME编辑/光标桥修复（16项自动检查，用户已确认Writer候选可见，完整矩阵开放）|
|[Phase 6.1](device-validation-phase6.1.md)|固定来源、已安装目录和 PackageService v5|
|[Phase 6.2](device-validation-phase6.2.md)|维护使用权、会话 v7 供给保护和恢复|
|[应用中心](appcenter-direct-links-validation-20261004.md)|appId+version签名单应用完整依赖合集、本地分离服务、十四入口供给及安装管理、启动防重/内置图标、Chromium L0限制|

2026-10-09的[滚轮8单位与原版imv测试](device-validation-phase6.md#鼠标滚轮8单位与原版imv测试)：Debug1.0.15已部署公共连续距离8，原版imv5.0.1-4签名重装及二进制核对通过，无清数据；最终带图启动已请求容器但仍无有效Surface，图片缩放、实体手感及普通滚动未验，保持unverified。

2026-10-08用户换装Release清除旧Linux环境，该Release未接入下载来源；最新设备已换回Debug，基础环境READY，恢复丢失的USB转发后14下载项及Mousepad真实下载安装通过，完整用户数据和应用功能恢复仍未证明；见[换签与来源边界](device-validation-phase6.md#release换签清数据与应用中心空列表)。

2026-10-07～08的[兼容改动复核与暂时回退](device-validation-phase6.md#已测应用兼容改动复核与暂时回退)覆盖已测入口、真实bwrap/原始启动链、PRoot namespace与memfd语义、VS Code5/imv4完整签名升级及文件核验。Debug客户端1.0.7保留数据，受影响新profile为unverified；旧功能证据不授予当前保护恢复配置通过，完整隔离、GPU、头显与Release仍开放。

2026-10-08的[多应用现场与最终复验](device-validation-phase6.md#多应用启动失败的现场区分)：Debug1.0.13及Glycin8正常签名配置下，Thunar出窗并完成目录切换，Firefox显示界面但内容子进程调用99后信号31失败；VS Code原SUID隔离在当前宿主能力下受限。共享XML包含与CSS修复后的Thunar符号图标及目录后退已通过；另有PNG拒绝待定位，共享图像修复不代表全部应用可用。

应用中心只剩Firefox的来源失配、Debug构建准入及完整14入口恢复见[来源恢复](appcenter-source-repair-20261007.md)。

VS Code/imv使用说明清空及Debug客户端1.0.6覆盖安装见[说明清空验证](device-validation-phase6.md#应用使用说明清空)；实际已安装/发现字段为空、APK中英文资源和16.2秒基础smoke通过，无清数据，无Linux测试窗口；本次Release与头显详情待验。

Firefox缺包后被env错误判为已安装、启动失败与卸载7007的通用目录修复见[缺包状态修复](device-validation-phase6.md#firefox-缺包却显示已安装)；Debug 1.0.6一次卸载/重装及一次实际打开通过，无清数据，本次头显与Release待验。

Firefox哔哩哔哩“不支持HTML5”的[媒体信号修复](device-validation-phase6.md#firefox-哔哩哔哩-html5-提示诊断)与[共享内存根因](device-validation-phase6.md#firefox-共享内存崩溃根因与沙箱边界)分别记录：原只读重开被拒导致父/子判据不一致，封印适配及157.0-2签名包、实际文件核验完成；等级6沙箱下的临时因果干预曾播放21.73秒/652帧，不能替代产品结果。此前Debug1.0.13及共享库8正常入口已越过图标断言并出窗，子进程调用99被拒后信号31退出。当前Debug1.0.22按用户接受范围关闭Firefox内部沙箱，网页、H.264实播和正常关闭已通过，实测软解；详见[当前配置验证](device-validation-phase6.md#firefox关闭内部沙箱配置与视频解码验证)。临时USB FIFO已清理，恢复标准开发转发；真实完整隔离、声音/GPU、头显和Release仍未完成。

当前Debug应用中心14入口恢复，已签固定路由并存；旧新发布各12合集接口、19项服务检查与一次imv真实HTTPS下载安装通过，本轮未换装或清数据，见[来源恢复](device-validation-phase6.md#debug应用中心固定发布路由恢复)。后续实验统一Debug，不自动交接Release。

GIMP3.2.6-2当前由管理员确认正常使用，Debug1.0.13共享解析的主机10项、产品传输11项、真实GTK六种调色及实际图标、新建画布和绘画证据见[共享实现](device-validation-phase6.md#公共图像隔离实现与验证)。[新建对话框父子关系](device-validation-phase6.md#gimp-新建图像对话框的迟到父子关系)的共享迁移已部署并生效；2026-10-09确认默认策略漏报已知父关系导致先独立后合并，采用上游配置提前声明；Debug1.0.16首次直接嵌入、无独立容器及一次取消后主窗保持出图通过，I06已解决。[首次窗口尺寸](device-validation-phase6.md#gimp重装后的初始窗口尺寸)系统默认1720×976已生效；重装保留的719×454个人会话已按用户要求只修正尺寸。Debug1.0.14原窗口及该会话副本首启均2150×1266，实际像素、其余配置保留及测试清理通过，I07已解决。

2026-10-09的[应用数据清除与重置](device-validation-phase6.md#应用数据清除与重置)：Debug1.0.15保留数据部署，14入口/12软件审计、8款/10入口固定策略；221项客户端、122项服务器及11项实际Android夹具检查通过。imv取消/过期确认、重置、运行中拒绝、清除卸载/签名重装、普通卸载保留配置/文档及恢复后四象限像素通过；自有窗口和数据已清理，头显操作及Release不在已验证范围。

2026-10-09的[VS Code终端字体诊断](device-validation-phase6.md#vs-code-集成终端字体诊断)：设备恢复34条上游Fontconfig规则后等宽匹配正确，用户实际确认终端错位已解决；离线生成检查通过，新底座资产和APK尚未重建部署。其它应用验证与GPU、安全范围不变。

## Gate 状态

通用跨空间拖放已接入；鼠标系统前置实验、主机验证与未证明项见
[Phase 6](device-validation-phase6.md#跨空间拖放系统前置与实现边界)；真实Linux应用数据消费仍待验。

|Gate|已验证|未证明/限制|
|---|---|---|
|G0|独立 PRoot + Arch glibc|当前 ARM 全部异常恢复矩阵|
|G1|独立容器/Surface|最新 Release 与头显目视|
|G2|Wayland/shm 正确出图|L0 只作诊断|
|G3-A/B|Turnip/Zink L1 正确性，OS 6.2 Debug 基线回归|持续性能、Release与头显|
|G4|L2 跨驱动导入受阻|不能宣称零拷贝|
|G5|Debug 多窗口基线；通用正常关闭/模态等待/强退及共享client范围实验|Writer/Mousepad产品保存缺陷未修；系统X无法经finish/Back拦截，Linux重新承载、性能、长稳、Release未证|
|G6|未完成|可选 XWayland 不阻断 Wayland MVP|
|应用中心|OS6.2 Debug：326包/654成员、十下载入口；Firefox 157.0-1签名安装、实际网页像素与管理员确认，客户端verified及本地部署完成；imv 5.0.1-3安装/图片证据按对应发布记录|Firefox保护降级/GPU未核实、Chromium L0/GPU失败/沙箱禁用；完整自动矩阵、故障恢复、头显与APK Release独立待验|

应用可用性确认及实际检查范围见[应用中心验收](appcenter-direct-links-validation-20261004.md)。
Firefox配置、profile证据与清理见[Firefox](device-validation-phase6.md#firefox-供给与验收)。
QQ 3.2.34-53644修订3在Debug客户端1.0.28以获用户接受的QQ专用无沙箱入口完成签名更新和登录窗口出图，原始SUID沙箱秒退已解决，见[QQ](device-validation-phase6.md#qq-linux-安装验证)；审核仍为unverified，登录后功能、GPU/安全及APK Release范围独立记录。

VS Code、Moonlight、Remmina三款签名安装、入口及代表性内容范围见[三款应用](device-validation-phase6.md#vs-codemoonlight-与-remmina-vnc-安装)；clientVersion 1.0.3，仍为unverified。
Remmina 1:1.4.43-3-rdp1、FreeRDP 3.32.1与clientVersion 1.0.6的Debug签名安装、实际RDP/VNC加载、普通窗口像素及图形准备恢复见[Remmina连接诊断](device-validation-phase6.md#remmina-连接-windows-的协议与网络诊断)；头显误连Wi-Fi导致TCP超时，切换正确网络后头显及实际Guest的3389连接与RDP协商通过；Debug现场核验实际Windows画面与native键鼠事件，管理员确认本次头显键鼠可控制Windows；管理员对照确认PICO互联保持连接时RDP键鼠失效，完全断开后恢复；互联窗口消失不等于断联，底层机制与正式审核/性能/Release仍待验。
VS Code当前修订1.140.0-4及clientVersion 1.0.5的Debug签名重装、普通终端CLI和项目树实图见[终端命令入口](device-validation-phase6.md#vs-code-终端命令入口)。用户明确要求的Release构建、独立签名换装及静态smoke通过，换签已清数据并保留home/设置备份；环境恢复、Release来源/CLI与头显未验，见[Release范围](device-validation-phase6.md#vs-code-修复版本的-release-构建与安装)。
Moonlight升级前6.1.0-7启动Surface曾有亮暗/近白跳变，通用输出密度修复保留；日志显示共享L1新尺寸缓冲fence未就绪仍上传六次。该路径已修正为无可用旧图时整帧延期并有界重试，单次启动无闪屏不能证明彻底解决，见[当前日志诊断](device-validation-phase6.md#当前设备启动与缩放日志)。
Moonlight硬解：Debug客户端1.0.12、Linux包6.1.0-9已接入共享MediaCodec及私有FFmpeg；AVC/HEVC真实像素、120帧连续输出、flush/EOS和拒绝协议通过，正常入口自检实际HEVC出帧，缺失弹窗消失。管理员确认本次启动无闪屏，缩放及因果未证；AV1/Main10/HDR不开放，串流、头显及Release未验，保持unverified，见[硬解验证](device-validation-phase6.md#moonlight-硬解桥实施与验证)。
Moonlight6.1.0-9/Debug1.0.15的弹窗频闪已复验通过：A840改用已有GPU blit清屏，rev16缩放前后94/94源帧正常，实际验证层错误0，一次完整quick GPU/窗口回归通过；正常原弹窗由管理员确认不再频闪。既有共享修复保留，当前QTI HEVC自检真实出帧，详见[弹窗根因及验证](device-validation-phase6.md#moonlight-手动添加计算机弹窗闪屏)。
Moonlight6.1.0-9/Debug1.0.15的弹窗频闪已复验通过：A840改用已有GPU blit清屏，rev16缩放前后94/94源帧正常，实际验证层错误0，一次完整quick GPU/窗口回归通过；正常原弹窗由管理员确认不再频闪。既有共享修复保留，当前QTI HEVC自检真实出帧，串流未配对，详见[弹窗根因及验证](device-validation-phase6.md#moonlight-手动添加计算机弹窗闪屏)。
C源码部署及GCC/Make真机编译见[开发示例](device-validation-phase6.md#c源码测试项目与工具来源)。

共享空间显示使用同tag复用，89项app/62项window-host单测、13项真机显示专项与16.8秒基础smoke通过；
原窗口/代次/peer保留并获得Android焦点。显示改动完整矩阵55/56，popup configure/commit失败；
头显系统最小化、空间位置、媒体显示及Release未证，见[管理页](device-validation-phase6.md#spatialstudio管理页面)。

Linux软键盘入口设置的偏好/输入连接分离、19项Android连接检查、实际终端即时策略及Activity重建见[键盘设置](device-validation-phase6.md#linux软键盘入口设置)；Debug基础通过、无清数据，完整矩阵39/46且GPU供给相关7项失败，用户头显已确认图标隐藏且中文候选正常，并测试采纳简短文案及默认隐藏，候选选择/切窗/缩放扩展及Release待验。

规划及完整任务状态在 [路线图](../progress/roadmap.md) 与阶段 TODO。

Chromium哔哩哔哩全屏立即退出的共享合成器原因、通用协议修复、真实网页DOM/播放、1400×900缩放/Activity重建和PixelCopy证据见[网页全屏](device-validation-phase6.md#chromium-网页视频全屏立即退出)。当前Debug客户端1.0.6，同签名覆盖无清数据；头显和Release仍需独立验收。
Release 操作命令与数据影响见 [应用中心验证](appcenter-direct-links-validation-20261004.md)。

窗口应用名称的独立Task、晚到app_id/连续标题、PRoot程序名、自装NoDisplay入口、
重建/resize/restore与终端派生证据见[Phase 6](device-validation-phase6.md#空间窗口应用名称)。
Debug专项18项及完整56项通过；导航栏目视、实际最小化和Release仍未证明。

整体界面大150%/中125%/小100%及保存确认后重启见[Phase 6](device-validation-phase6.md#整体界面缩放与首窗尺寸上限)。
首窗外沿上限小880×600dp、中1100×750dp、大1320×900dp及重建当前尺寸见
[尺寸验证](device-validation-phase6.md#按字号放大的首窗上限)。447项JVM、63项window-model、
Debug foot三档与3000×2000 resize/重建/显示/真实像素通过；完整矩阵51/54，EGL中心像素
与关闭收敛三项失败。Debug换签清数据后rootfs/overlay、GPU与GIMP已恢复，旧home/设置
未回写；当前clientVersion1.0.6安装包补查GIMP中档正式启动/150%独立进程外沿宽1099.5/1320dp及欢迎页像素通过，管理员确认当前比例正常；平台头显三档/远近及此策略的Release仍未证明。

复制文件后多窗口无法点击的两次真实ANR及统一剪贴板修复见
[Phase 6](device-validation-phase6.md#文件剪贴板触发的-anr)。主线程coerceToText读URI触发
百MiB分配/阻塞GC；Debug改为inline文字及64KiB UTF-8限制，354项JVM、6项ClipData契约
和基础smoke17.8秒通过。原文件复制后的头显复验待验；完整矩阵仍有UNKNOWN/status0
进程退出/背景service限制，不能把本轮基础通过扩大为完整G3/G5。未清数据，Release未验。

当前配方/版本选择、imv已确认版本的单应用合集安装/缓存循环与Surface像素见
[Phase 6](device-validation-phase6.md#应用版本配方与-imv-供给)。管理员确认imv当前缩放可用，当前十一个下载入口及内置foot由管理员确认；[当前版本验收](appcenter-direct-links-validation-20261004.md#当前应用验收)与自动设备/Release证据分开维护。

- Phase 6官方供给/其他应用分类：范围及命令见[分类验证](device-validation-phase6.md#官方供给与其他应用分类)。

Chromium的官方包、无沙箱入口、共享ANGLE与浏览器窗口GPU边界见[启动与GPU实现](device-validation-phase6.md#chromium-启动配置与-gpu-实现)。用户确认全屏有效；当前 Debug 设备包为 Chromium 153.0.8010.36-1。本地1080p60 H.264 实测使用 FFmpegVideoDecoder，30秒解码约29.1帧每秒、丢102帧，浏览器窗口GPU与标准Linux硬解接口受限，见[本地视频与根因](device-validation-phase6.md#chromium-视频硬解接入条件)。

VS Code当前已接受配置：code1.140.0-6与Debug1.0.14通过应用中心安装、单窗实际项目/源码、CLI及集成终端编译运行，已收录；关闭内部沙箱限定于该配方，宿主隔离能力及Release边界保持，见[当前配置与验证](device-validation-phase6.md#vs-code-关闭内部沙箱配置的部署与验证)。

VS Code客户端1.0.15/code1.140.0-7的精确CLI修复、签名更新及正常输出为空已在Debug验证；两次出窗因采集时无Surface及Host重启未完成画面复验，不再重复开窗，见[额外提示](device-validation-phase6.md#vs-code-正常命令的额外提示)。

当前播放器默认内置、正常入口与原生4K60软硬解对照见[Phase 6播放器验证](device-validation-phase6.md#spatialstudio播放器4k60软硬解对照与默认内置)；GPU输出更新率不等于头显光学帧率。

Host-backed Linux标准硬解候选、固定Chromium构建接口及分步停止线见[标准硬解规划](linux-standard-video-decode-plan.md)；规划与实际实现分别判断。

Linux标准硬解首轮实施的真实Guest设备访问、V4L2初始化拒绝、私有4K帧交付及亮度参考见[Phase 6首轮实施](device-validation-phase6.md#linux标准硬解首轮实施与guest出帧)；物理V4L2设备受限的证据保持。[用户态队列与真实dma-buf消费](device-validation-phase6.md#用户态v4l2队列与真实dma-buf消费)证明Guest GPU出图；新增[普通libc与FFmpeg标准消费](device-validation-phase6.md#普通libc调用与ffmpeg标准后端硬解)证明原版FFmpeg诊断配置下硬解300帧，普通FD GPU检查60秒48.97fps未达4K60；完整设备/stateful、Chromium及编码仍未完成。

[无root条件下的Chromium最小接入关口](device-validation-phase6.md#无root条件下的chromium最小接入关口)记录固定官方包的运行开关、stateful初始化合同及Linux MMAP分支；自编译无窗口检查四项不满足，当前NV12仍受浏览器GL格式条件限制，不要求root或扩大设备权限。

[初始stateful硬解与SharedImage边界](device-validation-phase6.md#初始stateful硬解与sharedimage边界)记录零尺寸/SPS、真实首帧SOURCE_CHANGE、16输入槽及crop真机300帧，原版FFmpeg与实际GPU画面回归；Chromium的SharedImage注册条件不能通过单改RGB格式绕开。

[同FD播放恢复与标准控制查询](device-validation-phase6.md#同fd播放恢复与标准控制查询)记录保留映射、在途停止后关键帧恢复420帧、两段软件参考一致及只读批量控制真机检查；无窗口，不代表完整seek或Chromium可用。

[媒体FD替换与活动会话保留](device-validation-phase6.md#媒体fd替换与活动会话保留)记录dup2/dup3、满额及目标替换主机检查，实际硬解首帧后关闭源FD仍可播放/恢复420帧；只覆盖同进程libc，不代表跨进程或Chromium可用。

[原版Chromium硬解实测与链接边界](device-validation-phase6.md#原版chromium硬解实测与链接边界)记录官方二进制一致、4K60仍用软件解码、DRM/EGL初始化失败及系统FFmpeg不能动态接管；未通过浏览器硬解或GPU Gate。

[Chromium r9正常入口](device-validation-phase6.md#chromium正常入口放大修复与r9交付)记录真实QTI硬解、有界重采样及普通/全屏复验；[最新4K60对照](device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)分别记录计数与CPU，未证明独立显示帧率优势；[商城供给](device-validation-phase6.md#chromium特供版商城供给与硬解完成)维护特供版签名事务与硬解完成范围。

2026-10-11的[Chromium硬解分段诊断与性能修复](device-validation-phase6.md#chromium硬解分段诊断与性能修复)：定位IPC/逐帧分配与软件4K纹理缩放的独立成本，r8有界图像所有权池已编译，同帧PixelCopy PSNR50.37dB；空间隐藏会停止回执，最终对照固定Debug回执节奏；最终软硬解及渲染对照在对应分册维护，未完成浏览器GPU、长稳、头显或Release验收。

- [Chromium B站实际视频播放诊断](device-validation-phase6.md#chromium-b站实际视频播放诊断)：1080P60同片段网页内/全屏对照；全屏CPU纹理放大瓶颈已由r9修复，持续60fps开放。

- [Chromium正常入口放大修复与r9交付](device-validation-phase6.md#chromium正常入口放大修复与r9交付)：原用户配置、正常入口与全屏真实复验，放大回退消除，持续60fps未达。

- [Chromium r9剩余帧率与延迟分析](device-validation-phase6.md#chromium-r9剩余帧率与延迟分析)：平均硬解出帧约60fps，CPU消费和调度尾延迟仍在；脚本回调不是头显FPS，后续优化需贯通PTS。

Chromium剩余60帧差距与实际B站全屏路径的媒体/Viz/Wayland采样见[出帧延迟诊断](device-validation-phase6.md#chromium剩余出帧延迟诊断与r10采样)。

r9 Chromium修订与自编译Host播放器的4K60软硬解对照（不直接套用r13）、计数边界及停止修改范围见[最新复测](device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)。

小红书视频及整页点击卡顿为新反馈，已采到浏览器子进程主线程高CPU，具体标签归属及脚本/布局根因未确认；见[待定位范围](device-validation-phase6.md#chromium小红书视频卡顿待定位)。

[Chromium最小硬解r13](device-validation-phase6.md#chromium-最小硬解修订)：只保留Host解码器和必要编译修复，Debug商城与实际QTI/全屏验证完成；附加绘制/动画诊断已清理，首次启动一次断连未定位，回退制品保留。

2026-10-13的[Chromium与VS Code并发启动](device-validation-phase6.md#chromium与vs-code并发启动失效)已从现场确认Android数量清退PRoot，默认上限32；用户接受设备上限256，最终Debug双应用启动、菜单及正常关闭通过，数据保留；共享独立退出检测真机与79项单测通过，默认配置限制、完整恢复及长稳独立维护。

2026-10-13的[Firefox标签崩溃诊断](device-validation-phase6.md#firefox当前标签崩溃与继承过滤冲突)：当前Debug1.0.21与157.0-2仍发生调用99、信号31；同UID三项无窗口对照确认自身允许策略下仍有继承零标记拒绝，安全分流兼容方法待评估。随后按用户接受范围完成[Firefox内部沙箱关闭与解码验证](device-validation-phase6.md#firefox关闭内部沙箱配置与视频解码验证)：Debug1.0.22网页、H.264实际画面和正常关闭通过，FFmpeg RDD的hw=false，实测为软解；封印保持、数据未清，完整审核与头显待验。

用户保留Firefox窗口报告新网页无法联网；[同窗网络诊断](device-validation-phase6.md#firefox现有窗口新网页连接停滞)确认旧进程中Guest HTTPS和Firefox DNS成功，但浏览器新请求停滞。设备后续更新并重启至Debug1.0.25，新Firefox进程成功加载同一HTTPS页面；旧会话进入恢复页面，原故障原因仍待定位。

2026-10-14的[Firefox157.0.1供给与软件版本展示](device-validation-phase6.md#firefox15701供给与软件版本展示)已完成官方源码适配包、签名本地供给及Debug客户端1.0.29部署，18入口的软件版本与精确包版本分别记录。141项服务器、83项目录与99项app单测及16合集核验通过；真机签名升级、实际157.0.1版本、目录展示值、正常入口百度HTTPS实图与正常关闭通过。新版媒体、详情头显目视及完整审核未验。

2026-10-14的[Chromium启动耗时分段诊断](device-validation-phase6.md#chromium启动耗时分段诊断)使用Debug客户端1.0.29和153.0.8010.36-5；音频首次启动前置等常驻命令退出3秒，浏览器命令至首次图像提交约5秒，首次图像到Host首帧约0.19秒。窗口按真实图像提交事件打开，未发现首次开窗定时延迟；Linux默认处理器为Chromium，xdg-open新进程首帧约5.4秒、同窗转交约3.15秒，直接调用对照约2秒；实际网页像素及清理通过。完整冷/热统计、用户原链接和初始化内部归因未验。

- [Electron四款新应用接入与来源边界](device-validation-phase6.md#electron新应用接入)：Postman、Obsidian官方ARM64与Discord/Vesktop、Slack/Slacky社区包已在Debug1.0.25安装；正式商店文案与图标接入、两款社区包共升级和正常入口出图通过，账号与完整功能由用户验收。

2026-10-16的[微信部署验证](device-validation-phase6.md#微信-linux-部署验证)：[Turnip A8xx存回模式默认值遗漏](device-validation-phase6.md#a8xx-gmem存回模式默认值遗漏的因果对照)已转公共Mesa补丁与GPU修订17，最终Debug公共GPU/窗口62项和独立用例72帧通过，用户确认原公众号花屏解决，详见[产品复验](device-validation-phase6.md#公共驱动修复与修订17复验)。[初始字体扩展](device-validation-phase6.md#扩展初始中文与符号字体供给)新增中日韩与扩展符号两款，50项Debug检查及真机自动补齐、联合字形覆盖通过；保留数据覆盖安装，原昵称等待手机登录后视觉复验。主窗另一问题及审核开放，Android Release不在本轮范围。

2026-10-14补充[普通Arch桌面与空间窗口启动时序对照](device-validation-phase6.md#普通arch桌面与空间窗口启动时序对照)：上游Wayland协议、KWin与Sway都在首buffer满足后映射应用内容；SpatialStudio额外串行创建PICO/Android承载与Surface，前次整段约0.18～0.19秒。仅机制对照，无同硬件原生Arch时延或净成本证据；未新增设备实验或实现改动。


2026-10-15的[Codex官方桌面兼容核验](device-validation-phase6.md#codex官方桌面应用兼容核验)：官方ARM64包26.1007.71326修订2已签名供给并部署Debug，按用户接受配置仅关闭本应用图形沙箱，正常登录画面通过。登录未跳转已通过当前用户默认浏览器配置修复并复验；认证服务返回地区不支持，登录、命令隔离及管理员审核开放，未清用户数据。

2026-10-15的[浏览器默认关联](device-validation-phase6.md#浏览器安装后的默认关联与设置页切换)：Chromium7、Firefox4及Debug1.0.35已部署；安装钩子明确桌面用户名，修复同UID误选原始账户。真实签名升级、空配置及已有选择保留通过；Firefox设置页与Chromium原生设默认动作成功，Chromium按钮目视开放，未清用户数据。

- 2026-10-15：[DeepSeek Harness空帧修复](device-validation-phase6.md#空websocket帧发送修复与复验)：修订3及Debug1.0.38完成签名升级，数据保留；两份依赖修复后60秒58次心跳应答、零断开，实际状态区域通过，命令权限及审核仍开放。
