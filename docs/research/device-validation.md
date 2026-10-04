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
|[Phase 6](device-validation-phase6.md)|离线终端、窗口集成、输入、音频与媒体|
|[Phase 6.1](device-validation-phase6.1.md)|固定来源、已安装目录和 PackageService v5|
|[Phase 6.2](device-validation-phase6.2.md)|维护使用权、会话 v7 供给保护和恢复|
|[应用中心](appcenter-direct-links-validation-20261004.md)|签名 HTTPS 直链、本地分离服务、NOTE九入口安装管理、启动防重/内置图标、Chromium L0限制|

## Gate 状态

|Gate|已验证|未证明/限制|
|---|---|---|
|G0|独立 PRoot + Arch glibc|当前 ARM 全部异常恢复矩阵|
|G1|独立容器/Surface|最新 Release 与头显目视|
|G2|Wayland/shm 正确出图|L0 只作诊断|
|G3-A/B|Turnip/Zink L1 正确性，OS 6.2 Debug 基线回归|最新 APK 的完整矩阵、持续性能|
|G4|L2 跨驱动导入受阻|不能宣称零拷贝|
|G5|Debug 多窗口基线|保存取消、性能、长稳、Release|
|G6|未完成|可选 XWayland 不阻断 Wayland MVP|
|应用中心|OS6.2 Debug 新APK/324包：完整30个desktopId审查、16个覆盖，真机22→11项全部实际图标；七包循环/离线用户图标及覆盖通过；17.6秒smoke，无清数据|Chromium L0/GPU失败、完整功能/头显、GitCode、stable、故障恢复、Release|

规划及完整任务状态在 [路线图](../progress/roadmap.md) 与阶段 TODO。
Release 操作命令与数据影响见 [应用中心验证](appcenter-direct-links-validation-20261004.md)。
