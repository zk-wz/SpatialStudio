# Windows x86应用的Wine运行能力

[运行时与平台兼容](README.md)

## 2026-12-28 本地 Debug 运行链

采用 [Proton 11.0-3](https://github.com/ValveSoftware/Proton/tree/proton-11.0-3) 所选的 Wine、FEX、DXVK 和 VKD3D-Proton，在 SRT 的 ARM64 环境中直接运行 Wine。FEX 通过 [ARM64EC 和 WoW64](https://wiki.fex-emu.com/index.php/Development:ARM64EC) 处理 Windows x64 和 x86 程序，不转译 Linux 用户空间。图形使用会话原生 Vulkan 与 Turnip，声音复用现有客户端。具体版本、制作及安装见[261229-1 配方](../../../environment-patches/wine-261229-1/README.md)。

这不是整套 Steam 客户端或 umu 容器。2026-12-29 的头显证据覆盖[中断恢复、x86 D3D9 和 x64 D3D11/12 接口](../../evidence/games/wine.md#proton-arm64-首次初始化)及[融合版 D3D11 主菜单、点击、输出和退出](../../evidence/games/wine.md#融合版首帧)。旧 QEMU 前缀升级、32 位游戏呈现、D3D12 实际画面和性能仍须分别验证。以下历史真机证据不外推至新链路。

## 2026-12-15 运行链与发布状态

当时由 SRT 承载 Arch Linux ARM，QEMU 用户态翻译 x86 指令，Wine WoW64 提供 Windows 兼容层，DXVK 经 Turnip/KGSL 渲染，Wayland 窗口由 Smithay 显示。已移除旧链路中的 PRoot。显示验证仍限 L1，不宣称 L2 零拷贝。基础环境与 Wine 分别安装、记版。

工作台 1.1 选择通用环境和 Wine `261215`，见 [GitCode 制品管理](../../guides/GITCODE.md)。下列版本对应 `261215` 补丁。Wine 按需安装，已满足应用最低要求的旧版不会因更新 APK 而自动替换：

- QEMU 11.1.4、Kron4ek Wine 11.23 amd64 WoW64、DXVK 3.2.1、Wine 私有 Turnip 26.3.2。
- 验证覆盖 Wayland 1.26、离线首次启动及旧前缀升级。升级时注意 `wine.inf` 的修改时间会影响前缀更新判断；旧前缀保留原有状态并更新了 5 个 DLL。新旧前缀均通过 64 位 D3D11 和 32 位 D3D9 窗口验证。

## 为什么没有沿用 Proton/umu

当时测试的容器启动路径依赖 namespace，目标设备的前提检查返回 `EINVAL`，而项目要求不依赖 namespace。因此保留可直接在客体中运行的 Wine 与 QEMU 用户态路径。这是特定启动方案的限制，不是对所有 Proton 构建的结论，也不是 FEX 的性能测试结果。

[Valve Proton 11.0 分支](https://github.com/ValveSoftware/Proton/blob/proton_11.0/.gitmodules)已列出 FEX 子模块。Proton 是面向 Steam 的兼容工具集；[FEX](https://fex-emu.com/) 是可独立使用的 ARM64 上的 x86/x86-64 翻译器。源码包含子模块不等于发行包能直接在 PICO 上运行。新版选取其配套组件交叉编译，不恢复外层容器。

## 实际入口与图形

旧版 Wine、preloader 和 wineserver 由受控 QEMU 入口执行，主程序使用 Z 盘 Windows 路径。QEMU 0001 转发明确的 KGSL 与 dma-buf 同步请求，0009 适配 TLS/LDT，见[历史对照](../../../upstream/patches/qemu/README.md)。真实 GPU 回读、D3D11 和融合版实际关卡已通过；同步补齐后用户确认旧画面回闪消失。

## 音频

私有 x86 Pulse 依赖补齐后恢复声音；[Wine 主循环补丁](../../../upstream/patches/wine/README.md)回移 Valve Wine 的 9b6b66d 调度方式，取消旧周期同步计时等待，保留原 40 ms 缓冲、音量和 PCM 合同。目标真机记录与用户听感确认断续明显改善，随后确认音频问题解决；不使用扩大缓冲的办法，不声称所有内容零欠载。

## 加载和内存限制

融合版安装包采用已被实际接受的 UnityFS None 存储布局，保留原始 PE 和逻辑资源内容；旧 QEMU 运行时关闭 ERMS 分派，未采用 Crunch 预解码或游戏逻辑修改。用户此前确认去插桩后的启动耗时无明显改善，新场景仍可能等待数秒，当前不能标记性能已解决。纹理和资源准备中的 CPU 工作与 GPU 呈现职责不同，没有证据表明全部开销都能转交 GPU。

一次宿主LOW_MEMORY退出已有记录，未把它当作已修复；后续需针对明确新问题另行授权诊断。已删除旧采样器、显式计时层与未晋升编译候选，不保留无效路线作为默认入口或构建依赖。

## 历史确认与材料

用户于2026-11-12确认普通SpatialStudio Debug的Wine261112-3和融合版4.1-1完整验证通过，该组合在客户端标verified；Release、其他Windows应用、长期稳定及完整中断矩阵不外推通过。Wine初始配置窗问题由上述TLS ABI修订解决，配置程序自然结束，未隐藏或强关窗口。完整安装、用户确认和存档恢复事实见[Wine供给记录](wine/README.md)及[安装与发布真机分册](../../evidence/baseline/upgrade/patches.md#wine独立实例干净安装及配置窗abi修订复验)。

[Wine261204](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-wine-261204)曾为当时 APK 的默认制品，沿用261202-2的QEMU WoW64模式切换与译码修复。全新安装和历史来源统一使用配方声明的来源检查。魔女的夜宴在6.3.0的本地Debug环境使用261202-2、原地更新的Prefix及32位DXVK通过主菜单和原生中文显示复验。261204的公开GitCode附件已匿名完整核验，设备全新安装由用户复验。见[冷安装记录](wine/integration.md#wine261202-2冷安装来源版本错误)及[融合版配方](../../../AppCenterServer/apps/pvz-fusion/app.json)。

