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
|[Phase 6](device-validation-phase6.md)|客户端1.0.4全部优先顺序、imv/Vim中心打开拒绝与文件选择对话框边界、管理页单击安装/按钮间距Debug验证、显示窗口无法调回视野的头显与系统日志对照、Firefox 157.0-1本地HTTPS安装与用户网页验收、版本配方/imv 5.0.1-3局域网安装与实图、离线终端及预装foot默认尺寸、窗口集成、输入、音频、媒体、本机文件授权/映射、媒体尺寸对照、测试集上传三种复制语义、Writer/Mousepad通用容器恢复及正常/强退交互验证、系统IME编辑/光标桥修复（16项自动检查，用户已确认Writer候选可见，完整矩阵开放）|
|[Phase 6.1](device-validation-phase6.1.md)|固定来源、已安装目录和 PackageService v5|
|[Phase 6.2](device-validation-phase6.2.md)|维护使用权、会话 v7 供给保护和恢复|
|[应用中心](appcenter-direct-links-validation-20261004.md)|appId+version签名标准包直链、本地分离服务、十入口供给及安装管理、启动防重/内置图标、Chromium L0限制|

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
|应用中心|OS6.2 Debug 新APK/324包：完整30个desktopId审查、16个覆盖，真机22→11项全部实际图标；七包循环/离线用户图标及覆盖通过；17.6秒smoke，无清数据|Chromium L0/GPU失败、完整功能/头显、GitCode、stable、故障恢复、Release|

规划及完整任务状态在 [路线图](../progress/roadmap.md) 与阶段 TODO。
Release 操作命令与数据影响见 [应用中心验证](appcenter-direct-links-validation-20261004.md)。

窗口应用名称的独立Task、晚到app_id/连续标题、PRoot程序名、自装NoDisplay入口、
重建/resize/restore与终端派生证据见[Phase 6](device-validation-phase6.md#空间窗口应用名称)。
Debug专项18项及完整56项通过；导航栏目视、实际最小化和Release仍未证明。

整体界面大150%/中125%/小100%、保存确认后立即重启及主窗口880×600dp首窗上限见
[Phase 6](device-validation-phase6.md#整体界面缩放与首窗尺寸上限)。2026-10-06最终Debug
351项JVM、61项window-model、7项StopBarrier及基础smoke18.2秒通过；真机取消/重复确认、
Linux/后台/媒体退出、主界面重建、125%保留及新窗口出图通过。前序工具包倍率/手动resize
证据保留；完整矩阵此前EGL/进程退出失败、头显弹窗/三档/远近及Release仍开放。

复制文件后多窗口无法点击的两次真实ANR及统一剪贴板修复见
[Phase 6](device-validation-phase6.md#文件剪贴板触发的-anr)。主线程coerceToText读URI触发
百MiB分配/阻塞GC；Debug改为inline文字及64KiB UTF-8限制，354项JVM、6项ClipData契约
和基础smoke17.8秒通过。原文件复制后的头显复验待验；完整矩阵仍有UNKNOWN/status0
进程退出/背景service限制，不能把本轮基础通过扩大为完整G3/G5。未清数据，Release未验。

当前配方/版本选择、imv已确认版本的LAN安装/缓存循环与Surface像素见
[Phase 6](device-validation-phase6.md#应用版本配方与-imv-供给)。管理员确认imv当前缩放可用，当前十个下载入口及内置foot通过验证；[当前版本验收](appcenter-direct-links-validation-20261004.md#当前应用验收)与自动设备/Release证据分开维护。
