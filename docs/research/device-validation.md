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
|[应用中心](appcenter-direct-links-validation-20261004.md)|签名 HTTPS 直链、本地分离服务、NOTE九入口安装管理、启动防重/内置图标、Chromium L0限制|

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
