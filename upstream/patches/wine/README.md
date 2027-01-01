# Valve Wine 适配与历史音频记录

[Wine 270101](../../../environment-patches/wine-270101/README.md) 沿用 [261229-1](../../../environment-patches/wine-261229-1/README.md) 的前五个补丁并新增 0006 与 0007，Debug 和正式版共用这套 ARM64 Wine 与 FEX。旧版使用 [Wine 261215 与 QEMU](../../../docs/research/runtime/wine/qemu.md)。

[0001](0001-proton-virtual-z-root.patch) 保留虚拟 Z 盘，[0002](0002-winebus-shared-device-filter.patch) 在不构建 SDL 后端时提供 winebus 共用的设备过滤逻辑。[0003](0003-arm64-prefix-bootstrap.patch) 仅在原位更新旧前缀的引导过程中，让 Wine 标记的 AMD64 内建模块按 ARM64 查找。普通应用和自定义 DLL 不使用此规则。音频后端选择见[会话服务](../../../docs/engineering/runtime/LAUNCH.md)。

[0004](0004-arm64-virtual-memory.patch) 使用目标系统头文件的 `userfaultfd` 编号，对私有 PE 可执行节走 Wine 现有的读取路径，避免在重定位后向已写过的文件映射申请执行权限。显式共享节和最终保护不变。见[头显对照](../../../docs/evidence/games/wine.md#proton-arm64-首次初始化)。

[0005](0005-wayland-client-parent.patch) 在显卡接管可见顶层客户区时保留 Wayland 父面。缺少 GDI 画布并不表示窗口不可见。子窗口、隐藏与销毁仍走原驱动路径。见[融合版首帧](../../../docs/evidence/games/wine.md#融合版首帧)。

[0006](0006-nsiproxy-interface-query.patch) 在 if_nameindex 失败时结束网卡枚举，释放互斥锁并报告错误。接口查询和地址转换分支共用该实现。上游支持接口列表不可用时复核并撤下。见[自用版首次启动](../../../AppCenterServer/docs/validation/netease-mailmaster.md#自用版首次启动)。

[0007](0007-win32u-font-links.patch) 在 Tahoma、Microsoft Sans Serif 和 Lucida Sans Unicode 的五套区域链接末尾加入 Noto 简体中文、DejaVu Sans、Noto Sans Symbols 2 与 Noto Sans Math。更新代码页或再次初始化时适用。上游不再重置字体链接或具备等效回退后复核。见[标题栏回归](../../../docs/evidence/games/compatibility.md#魔女的夜宴窗口中文字体)。

## Wine 11.21 的适配和验证范围

历史补丁 0001 为 Wine 11.21 的 winepulse.drv 回移 Valve Wine 提交 [9b6b66d](https://github.com/ValveSoftware/wine/commit/9b6b66ddb893e25cba6c2234d8ca9d7487f1f997) 的 Pulse 主循环调度；源码、开发依赖与许可证记录于 [261214-1 输入](../../../environment-patches/wine-261214-1/inputs/runtime-sources.json)。保留原 40 ms 缓冲、音量、PCM、padding 和空 render 合同，不按游戏特判，不使用 namespace。

该版制作入口为 `build-winepulse.py`（Git `fbfab35`），只编译采用的 winepulse.so。native 和 wow64 两张 Unix 调用表保持 37 项、296 字节及原顺序，原结构字段保留，仅追加 period 成员；继续按真实错误处理内存和连接失败。

原 40 ms 下真机 180 秒记录为 10 次欠载、恢复补零 7680 字节、同步计时请求 0，用户确认明显改善并随后将音频视为解决。该结果不代表全场景零欠载；范围见[历史音频](../../../docs/research/runtime/wine-windows-compatibility.md#音频)。Wine 及模块沿用原版权和 LGPL-2.1-or-later；旧修改及来源随已发布成品保留。当前 Valve Wine 已包含相应调度，不再回移。
