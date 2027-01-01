# Windows 应用：Proton ARM64 与 FEX

依据[运行边界](../../design/platform/runtime/execution.md#windows-应用与-proton)、[已有前缀与恢复](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)和[应用音频](../../design/desktop/objects/model.md#空间音响怎样使用)。只替换 Windows 路径，不增加 Linux x86 ELF 支持。

## Windows 网卡枚举

按[普通应用网络接口发现](../../design/platform/GUEST-IDENTITY.md#普通应用网络接口发现)处理[邮箱启动等待](../../../AppCenterServer/docs/validation/netease-mailmaster.md#自用版首次启动)。270101 修复 nsiproxy 获取接口失败时的异常退出路径，APK 的受管入口复用网卡观察库，覆盖升级、首次启动、已有前缀和子进程。对照现有 Android 真机记录，检查地址获取、变化订阅与错误传递，保留系统对网络配置的限制。交付时检查 ARM64 库、下载清单和安装来源。邮箱主窗口、网络切换、收发信由用户另行确认。

## Windows 字体兼容

按[受管前缀设计](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)，基于 261229-1 复制独立的 270101 配方。针对[标题栏回归](../../evidence/games/compatibility.md#魔女的夜宴窗口中文字体)，在 Wine 默认链接中补齐简体中文、标点和符号，用 GDI 和 DirectWrite 共同支持的字体族替代处理缺失的中英文字体。固定开源字库来源，随运行库带上许可。沿用原 FEX、DXVK、VKD3D-Proton 与原有升级协议。核对归档、字体族和源码修改，首装、原位升级、标题栏与菜单、英文、等宽文本及常见符号由用户复验。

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

## 首页更新与旧运行库清理

按[升级和前缀约定](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)，在首页完成授权和应用中心目录流程后复用详情页的版本判断和确认。沿用完整补丁和 APK 受管启动器，安装复核后关闭本会话的 Wine，提交版本，原位更新已初始化的前缀并移除历史运行库。按[补丁发布要求](../../guides/PATCH-AND-APK-BUILD.md#制作与发布补丁)上传 GitCode，匿名回读核对后把 Debug 和正式版的目标统一更新为 261229-1。仅构建并覆盖安装自用 Debug，保留设备已有的 261215 及未首次启动状态，交由用户确认弹窗、更新与首次启动。已有前缀和运行中应用的升级另行验收。

## Wine 分版更新及弹窗

依据[独立更新](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#wine-独立更新)和[管理弹窗](../../design/desktop/experience/spaces.md#管理弹窗)，在 OTA 服务分离 Wine 的读写路径，复用现有清单生成和补丁下载校验。按工作台版本隔离私有清单和检查时间，确认后使用同一份清单完成安装、切换和清理。首页在目录提示结束后再提示 Wine。将手动检查移至关于页，两个版本行复用刷新按钮，统一管理弹窗和进度层级。

2027-01-01 已生成 270101 本地清单，未部署或上传。服务本地验证覆盖未发布、按工作台版本隔离、上传凭证、分卷或整包摘要缺失及重启回读。16 项客户端专项测试通过，覆盖手动冷却、自动检查间隔和确认期间的目标版本保持。普通与自用 Debug 构建及模块边界检查通过。共享空间自用版已验证关于页的应用中心和 Wine 更新入口、服务不可用提示及邮箱详情页。待服务上线后验证真机更新确认、下载、切换、历史目录清理和 Full 空间显示。

## DirectWrite 字体路径

依据[Windows 应用运行边界](../../design/platform/runtime/execution.md#windows-应用与-proton)，对照网易邮箱大师的网页窗口异常，用相同前缀和 32 位 DirectWrite 枚举确认缺失的字体族。在公共准备阶段补齐仅登记文件名的运行库字体，覆盖已初始化、首次准备以及切换版本。通过自用版应用中心实际打开邮箱，确认添加邮箱界面保持可见。不登录账号。

2027-01-01 [真机复验](../../../AppCenterServer/docs/validation/netease-mailmaster.md#添加邮箱窗口闪退)通过。保留原 Wine 270101 和邮箱安装，覆盖自用版后两次从应用中心进入添加邮箱表单，最终包点击后 20 秒仍正常显示。登录、收发信与附件未测。

## 分层窗口黑边

依据[Windows 窗口透明度](../../design/platform/runtime/execution.md#windows-窗口透明度)，先对照真机窗口属性、Wine 提交的缓冲与工作台 Surface 边缘透明度，确定发生偏差的层。用单个独立窗口复现对应的 Windows 调用和颜色值，区分半透明阴影、全透明区域和不透明黑色。只修改确认存在偏差的公共路径，在相同设备对照原版和候选版本。保留已发布运行库及用户现有窗口，候选仅作本地测试。

真机隔离环境中，Wine 分层窗口的每像素透明度经 Wayland 共享内存仍然有效，工作台输出却为不透明。按[公共图形系统设计](../../design/ARCHITECTURE.md#空间图形系统spatial-graphics)修正 Smithay 的 GLES 纹理复用条件。同一窗口同尺寸依次提交 XRGB、ARGB、XRGB 并与实际邮箱窗口对照。整窗调光单独记录，避免将其与边缘像素的透明度混为一谈。

首轮修正缓存后，欢迎页和表单右侧、底部仍残留一像素暗线。依据同一[图形系统设计](../../design/ARCHITECTURE.md#空间图形系统spatial-graphics)，将已有的末行采样边界扩展到源矩形的末列和末行，仅作用于本次绘制，保留共享图像已有的可见行上限。复验时还要确认最外侧像素与阴影连续。

2027-01-01 [共享空间真机复验](../../../AppCenterServer/docs/validation/netease-mailmaster.md#分层窗口边缘黑带)通过，最终自用版仅由 APK 携带公共合成修复，保留 Wine 270101 和邮箱原安装。普通和自用 Debug 构建、模块边界、JNI 导出与修改文件格式检查通过。未发布或上传。
