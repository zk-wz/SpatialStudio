# Windows x86应用的Wine运行能力

当前已采用链路为固定Arch Linux ARM/单PRoot与Smithay → QEMU10.0.13 → Wine11.21 → DXVK3.1.1/Turnip26.2.2 → Wayland空间窗口。不是Valve Proton/umu容器运行时，不使用namespace，不启用Box64、Hangover、LTO或诊断插桩候选；未采用的代码不属于当前维护树。

## 运行边界

用户已明确禁止namespace，原容器前提检查返回EINVAL，当前能力沿QEMU用户态执行合同接入，不通过伪造调用成功或改变宿主保护解决。原Android/PRoot保护保持，Guest GPU走Turnip/KGSL；显示仍为已验证L1路径，不宣称L2零拷贝。Wine能力与通用初始化分别安装和记版。

## 实际入口与图形

Wine/preloader/wineserver均由受控QEMU入口执行，保留原始加载合同。主程序使用Z盘Windows路径，避免Unix入口把数据目录解释错误。公开图形修订只保留[QEMU0001](../../upstream/patches/qemu/0001-linux-user-forward-known-lp64-gpu-ioctls.patch)的明确KGSL和dma-buf同步请求，以及[0009](../../upstream/patches/qemu/0009-linux-user-x86-64-int80-tls-compat.patch)的TLS/LDT ABI。真实GPU回读、D3D11与融合版实际关卡已通过；同步补齐后用户确认旧画面回闪消失。

## 音频

私有x86 Pulse依赖补齐后恢复声音；[Wine主循环补丁](../../upstream/patches/wine/0001-winepulse-pa-mainloop-timers.patch)回移Valve Wine的9b6b66d调度方式，取消旧周期同步计时等待，保留原40ms缓冲、音量和PCM合同。目标真机记录与用户听感确认断续明显改善，随后确认音频问题解决；不使用扩大缓冲的办法，不声称所有内容零欠载。来源、构建与接口见[补丁说明](../../upstream/patches/wine/README.md)。

## 加载和内存限制

融合版当前安装包采用已被实际接受的UnityFS None存储布局，保留原始PE和逻辑资源内容；运行时关闭ERMS分派，未采用Crunch预解码或游戏逻辑修改。用户此前确认去插桩后的启动耗时无明显改善，新场景仍可能等待数秒，当前不能标记性能已解决。纹理/资源准备中的CPU工作与GPU呈现职责不同，没有证据表明全部开销都能转交GPU。

一次宿主LOW_MEMORY退出已有记录，未把它当作已修复；后续需针对明确新问题另行授权诊断。已删除旧采样器、显式计时层与未晋升编译候选，不保留无效路线作为默认入口或构建依赖。

## 当前确认与材料

用户于2026-11-12确认普通SpatialStudio Debug的Wine261112-3和融合版4.1-1完整验证通过，该组合在客户端标verified；Release、其他Windows应用、长期稳定及完整中断矩阵不外推通过。Wine初始配置窗问题由上述TLS ABI修订解决，配置程序自然结束，未隐藏或强关窗口。完整安装、用户确认和存档恢复事实见[Wine供给记录](wine-capability-delivery.md)及[Phase8真机分册](device-validation-phase8.md#wine独立实例干净安装及配置窗abi修订复验)。

[Wine261204](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-wine-261204)为APK默认发布制品，沿用261202-2的QEMU WoW64模式切换与译码修复。全新安装和历史来源统一使用配方声明的来源检查。魔女的夜宴在6.3.0的本地Debug环境使用261202-2、原地更新的Prefix及32位DXVK通过主菜单和原生中文显示复验。261204的公开GitCode附件已匿名完整核验，设备全新安装由用户复验。见[冷安装记录](wine-capability-delivery.md#wine261202-2冷安装来源版本错误)及[融合版配方](../../AppCenterServer/apps/pvz-fusion/app.json)。
