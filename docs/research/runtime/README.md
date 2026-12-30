# 运行时与平台兼容

[研究目录](../README.md)

## 当前实现

- [技术路线](technical-route-analysis.md)和 [SRT 设计](../../design/platform/runtime/README.md)：共享空间和沉浸空间共用一个 Linux 会话、一个 Smithay 合成器。实测范围见[运行时记录](../../evidence/runtime/README.md)。
- [目录、包管理与终端](application-management-and-terminal.md) · [桌面集成](desktop-integration.md) · [凭据密钥环](credential-keyring.md)
- [Windows x86 应用兼容](wine-windows-compatibility.md)：同一 SRT 会话按需运行 Wine。[公开目标](../../../versions/wine-patches.json)仍使用 QEMU；显式选择[本地开发配方](../../../environment-patches/wine-261229-1/README.md)的 Debug 使用 ARM64 Wine 与 FEX。
- X11 软件由配方按需启动私有 Xwayland，例如 [WPS](../../../AppCenterServer/apps/wps-office/launch.md) 通过 [xwayland-satellite 启动器](../../../AppCenterServer/apps/tools/xwayland-launch.py)接入当前 Wayland 会话，不要求全桌面切换到 X11。

## 原始方案与比较依据

- [早期 PRoot 性能路线评估](proot-runtime-options.md)保留当时的系统调用与调度对照。其数据不能推算当前 SRT 的开销。
- [Wayland、X11 与 XWayland 兼容性论证](x11-wayland-compatibility.md)记录 2026-08-14 的选型，包括当时设想的进程适配器，不是现行启动步骤。
- [Wine 独立能力与融合版供给记录](wine/README.md)按各次发布的配方和测试环境解读。
