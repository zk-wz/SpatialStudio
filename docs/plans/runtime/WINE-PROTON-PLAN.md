# Windows 应用：Proton ARM64 与 FEX

依据[运行边界](../../design/platform/runtime/execution.md#windows-应用与-proton)、[已有前缀与恢复](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)和[应用音频](../../design/desktop/objects/model.md#空间音响怎样使用)。只替换 Windows 路径，不增加 Linux x86 ELF 支持。

## 配套构建

以 [Valve Proton 11.0-3](https://github.com/ValveSoftware/Proton/tree/proton-11.0-3) 的子模块指针和 [ARM64 构建规则](https://github.com/ValveSoftware/Proton/blob/proton-11.0-3/Makefile.in)为一组，按 [FEX Windows 构建说明](https://wiki.fex-emu.com/index.php/Development:ARM64EC)在 Windows 的 SBK Docker 工作区交叉编译。维护者制作完整离线扩展，记录源码、许可证、依赖及本地改动；日常 APK 不编译或携带运行库。继续使用已随通用环境供给的 ARM64 Turnip，不另带 x86 驱动。

## Guest 适配

核实 [Wine 的处理器注册](https://github.com/ValveSoftware/wine/blob/957ac7cfa4f533fe995b3cccdddf9646b25f16f0/loader/wine.inf.in)、再次执行、同步与 Unix 库加载。对照 SRT 的信号帧、地址布局及 Android 受限调用，按公共语义修正，不按应用名称判断。保持虚拟 Z 盘、真实账号、离线初始化和受管 DLL 归属。沿公共入口部署对应位宽的 DXVK、VKD3D-Proton 和 FEX，沿现有会话进入 Smithay 和 PipeWire。清除不再用于供给的旧制作路径，保护未升级的已发布版本。

针对[首次初始化的外部信号](../../evidence/games/wine.md#proton-arm64-首次初始化)，按[空号语义](../../design/platform/runtime/execution.md#内存策略查询)修正 SRT。沿用已安装的 Wine 和游戏，通过原有确认入口复验注册表生成、准备命令退出及游戏首窗，区分每一项结果。

按[Windows 映像装载边界](../../design/platform/runtime/execution.md#windows-应用与-proton)改用目标架构的系统调用号，并让私有代码节直接读入映像。复用现有源码与工具链制作开发更新，在同一环境确认升级、原位恢复及应用启动。检查引导进程是否退出成功、两个系统目录是否就位，不能只检查注册表。

依据[显卡客户区与窗口归属](../../design/platform/runtime/execution.md#windows-应用与-proton)处理[融合版首帧停顿](../../evidence/games/wine.md#融合版首帧)。核对创建 Vulkan 表面后顶层对象是否仍存在，修正 Wine Wayland 驱动对无 GDI 画布的判断，不保留给已解绑子面发帧的实验。用原合成器从应用中心核对一个游戏窗口的实际画面、音频及普通关闭后的进程退出。

## 客户区完整性与帧时间

按[客户区与窗口归属](../../design/platform/runtime/execution.md#windows-应用与-proton)，从融合版更新说明、窗口顶边和底部按钮开始，逐层对照提交的父子面、逻辑原点、目标尺寸与最终画面。区分应用内部滚动区域、窗口装饰与画面实际缺失。通过应用中心打开同一游戏，核对控件命中、正常退出和既有非游戏窗口。单独比较游戏内容帧距、纹理交接与空间帧率，不用提高缩放、降低分辨率或修改存档换取数据。

## 交付与验证

按[补丁制作与 APK 构建](../../guides/PATCH-AND-APK-BUILD.md)核对归档、依赖、PE/ELF 架构、安装步骤、来源版本和 APK 内容。公共下载清单只在授权发布并回读后切换。先交付本地补丁与 Debug 构建，不以构建成功声称设备通过。

真机操作前与用户沟通。分别核对首次安装、从既有扩展升级、原存档和自定义 DLL、初始化中断及确认恢复、x86 D3D9、x64 D3D11、D3D12、子进程、声音与退出。首次异常即停，保留错误层次，不清数据、不换旧引擎重试。性能对照另按[容量记录](../../research/graphics/capacity/results.md)选相同场景。
