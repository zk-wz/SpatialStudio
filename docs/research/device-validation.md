# 真机验证索引

> 当前目标：PICO Swan B3110、Android 16/API 36、arm64-only，PICO OS 6.2.0。
> 各分册注明实际证据固件、软件版本与范围；当前 Debug 与 Release 验收分开。

|文档|范围|
|---|---|
|[设备权限](device-validation-early.md)|release 应用域的 KGSL、DRM、dma_heap、ptrace、W^X 和独立 PRoot 前置|
|[Phase 1](device-validation-phase1.md)|产品骨架、density、容器生命周期和日志|
|[Phase 2](device-validation-phase2.md)|rootfs、PRoot、会话和基础恢复|
|[Phase 3](device-validation-phase3.md)|wl_shm、真实像素、方向和基本输入|
|[Phase 4](device-validation-phase4.md)|Turnip/Zink L1、L2 阻断及性能限制|
|[Phase 5](device-validation-phase5.md)|多窗口、parent/popup/subsurface、关闭与可见性|
|[Phase 6](device-validation-phase6.md)|管理页中英文/持久偏好与Guest系统语言隔离、英文Search占位验证，官方供给全部与本地其他应用分类、imv中心打开策略与文件选择对话框边界、管理页单击安装/按钮间距Debug验证、显示窗口无法调回视野的头显与系统日志对照、Firefox 157.0-1本地HTTPS安装与用户网页验收、版本配方/imv 5.0.1-3局域网安装与实图、离线终端及预装foot默认尺寸、窗口集成、输入、音频、媒体、本机文件授权/映射、媒体尺寸对照、测试集上传三种复制语义、Writer/Mousepad通用容器恢复及正常/强退交互验证、系统IME编辑/光标桥修复（16项自动检查，用户已确认Writer候选可见，完整矩阵开放）|
|[Phase 6.1](device-validation-phase6.1.md)|固定来源、已安装目录和 PackageService v5|
|[Phase 6.2](device-validation-phase6.2.md)|维护使用权、会话 v7 供给保护和恢复|
|[应用中心](appcenter-direct-links-validation-20261004.md)|appId+version签名单应用完整依赖合集、本地分离服务、十四入口供给及安装管理、启动防重/内置图标、Chromium L0限制|

应用中心只剩Firefox的来源失配、Debug构建准入及完整14入口恢复见[来源恢复](appcenter-source-repair-20261007.md)。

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
QQ 3.2.34-53644 ARM64安装及管理员可用性确认见[QQ](device-validation-phase6.md#qq-linux-安装验证)；verified、本地HTTPS供给与社交分类，GPU/安全及APK Release范围独立记录。

VS Code、Moonlight、Remmina三款签名安装、入口及代表性内容范围见[三款应用](device-validation-phase6.md#vs-codemoonlight-与-remmina-vnc-安装)；clientVersion 1.0.3，仍为unverified。
Remmina 1:1.4.43-3-rdp1、FreeRDP 3.32.1与clientVersion 1.0.6的Debug签名安装、实际RDP/VNC加载、普通窗口像素及图形准备恢复见[Remmina连接诊断](device-validation-phase6.md#remmina-连接-windows-的协议与网络诊断)；头显误连Wi-Fi导致TCP超时，切换正确网络后头显及实际Guest的3389连接与RDP协商通过；Debug现场核验实际Windows画面与native键鼠事件，管理员确认本次头显键鼠可控制Windows；管理员对照确认PICO互联保持连接时RDP键鼠失效，完全断开后恢复；互联窗口消失不等于断联，底层机制与正式审核/性能/Release仍待验。
VS Code当前修订1.140.0-4及clientVersion 1.0.5的Debug签名重装、普通终端CLI和项目树实图见[终端命令入口](device-validation-phase6.md#vs-code-终端命令入口)。用户明确要求的Release构建、独立签名换装及静态smoke通过，换签已清数据并保留home/设置备份；环境恢复、Release来源/CLI与头显未验，见[Release范围](device-validation-phase6.md#vs-code-修复版本的-release-构建与安装)。
Moonlight6.1.0-9/Debug1.0.15的弹窗频闪已复验通过：A840改用已有GPU blit清屏，rev16缩放前后94/94源帧正常，实际验证层错误0，一次完整quick GPU/窗口回归通过；正常原弹窗由管理员确认不再频闪。既有共享修复保留，当前QTI HEVC自检真实出帧，串流未配对，详见[弹窗根因及验证](device-validation-phase6.md#moonlight-手动添加计算机弹窗闪屏)。
C源码部署及GCC/Make真机编译见[开发示例](device-validation-phase6.md#c源码测试项目与工具来源)。

共享空间显示使用同tag复用，89项app/62项window-host单测、13项真机显示专项与16.8秒基础smoke通过；
原窗口/代次/peer保留并获得Android焦点。显示改动完整矩阵55/56，popup configure/commit失败；
头显系统最小化、空间位置、媒体显示及Release未证，见[管理页](device-validation-phase6.md#spatialstudio管理页面)。

Linux软键盘入口设置的偏好/输入连接分离、19项Android连接检查、实际终端即时策略及Activity重建见[键盘设置](device-validation-phase6.md#linux软键盘入口设置)；Debug基础通过、无清数据，完整矩阵39/46且GPU供给相关7项失败，用户头显已确认图标隐藏且中文候选正常，并测试采纳简短文案及默认隐藏，候选选择/切窗/缩放扩展及Release待验。

规划及完整任务状态在 [路线图](../progress/roadmap.md) 与阶段 TODO。
Release 操作命令与数据影响见 [应用中心验证](appcenter-direct-links-validation-20261004.md)。

窗口应用名称的独立Task、晚到app_id/连续标题、PRoot程序名、自装NoDisplay入口、
重建/resize/restore与终端派生证据见[Phase 6](device-validation-phase6.md#空间窗口应用名称)。
Debug专项18项及完整56项通过；导航栏目视、实际最小化和Release仍未证明。

整体界面大150%/中125%/小100%及保存确认后重启见[Phase 6](device-validation-phase6.md#整体界面缩放与首窗尺寸上限)。
首窗外沿上限小880×600dp、中1100×750dp、大1320×900dp及重建当前尺寸见
[尺寸验证](device-validation-phase6.md#按字号放大的首窗上限)。447项JVM、63项window-model、
Debug foot三档与3000×2000 resize/重建/显示/真实像素通过；完整矩阵51/54，EGL中心像素
与关闭收敛三项失败。Debug换签清数据后rootfs/overlay、GPU与GIMP已恢复，旧home/设置
未回写；当前clientVersion1.0.6安装包补查GIMP中档正式启动/150%独立进程外沿宽1099.5/1320dp及欢迎页像素通过，管理员确认当前比例正常；头显三档/远近、GIMP画布布局及此策略的Release仍未证明。

复制文件后多窗口无法点击的两次真实ANR及统一剪贴板修复见
[Phase 6](device-validation-phase6.md#文件剪贴板触发的-anr)。主线程coerceToText读URI触发
百MiB分配/阻塞GC；Debug改为inline文字及64KiB UTF-8限制，354项JVM、6项ClipData契约
和基础smoke17.8秒通过。原文件复制后的头显复验待验；完整矩阵仍有UNKNOWN/status0
进程退出/背景service限制，不能把本轮基础通过扩大为完整G3/G5。未清数据，Release未验。

当前配方/版本选择、imv已确认版本的单应用合集安装/缓存循环与Surface像素见
[Phase 6](device-validation-phase6.md#应用版本配方与-imv-供给)。管理员确认imv当前缩放可用，当前十一个下载入口及内置foot由管理员确认；[当前版本验收](appcenter-direct-links-validation-20261004.md#当前应用验收)与自动设备/Release证据分开维护。

GIMP 3.2.6-2画布滚轮的GTK3连续增量/步长、平台分数增量下限与配置绕行边界见
[滚轮诊断](device-validation-phase6.md#gimp-画布滚轮消费与配置边界)。源码机制及实际输入已核对；
画布位移、配置效果、共享回归及Release未证明，没有修改应用配置或审核状态。

- Phase 6官方供给/其他应用分类：范围及命令见[分类验证](device-validation-phase6.md#官方供给与其他应用分类)。
