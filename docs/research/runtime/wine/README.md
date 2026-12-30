# Wine独立能力与融合版应用供给

[运行时与平台兼容](../README.md)

下列“当前成品”和操作步骤指对应记录撰写时的版本。现行安装看[前置要求与自动续装](../../../guides/APP-CENTER.md)，运行链看[ARM64 Wine 与历史 QEMU 对照](../wine-windows-compatibility.md)，下发目标以 [Wine 清单](../../../../versions/wine-patches.json)为准。

## [能力、供给与初始化](setup.md)

- [能力及版本](setup.md#能力及版本)
- [当前成品](setup.md#当前成品)
- [应用中心行为](setup.md#应用中心行为)
- [检查及剩余项](setup.md#检查及剩余项)
- [Wine261112入口目标版本错误](setup.md#wine261112入口目标版本错误)
- [授权清空独立实例后的实机验证](setup.md#授权清空独立实例后的实机验证)
- [首次Wine配置窗不结束与INT80 ABI候选](setup.md#首次wine配置窗不结束与int80-abi候选)

## [恢复、版本与实际应用](integration.md)

- [2026-12-02 首次Wine配置中断后重开失败](integration.md#2026-12-02-首次wine配置中断后重开失败)
- [普通Debug交用户完整测试](integration.md#普通debug交用户完整测试)
- [用户完整验证确认与存档恢复](integration.md#用户完整验证确认与存档恢复)
- [2026-11-15 应用中心目录与APK环境版本不匹配](integration.md#2026-11-15-应用中心目录与apk环境版本不匹配)
- [融合版等比缩放及固定渲染分辨率](integration.md#融合版等比缩放及固定渲染分辨率)
- [Shared Space 单次外框缩放实测](integration.md#shared-space-单次外框缩放实测)
- [融合版 1080p 启动默认值](integration.md#融合版-1080p-启动默认值)
- [Full 切换期间融合版首窗丢失](integration.md#full-切换期间融合版首窗丢失)
- [Shared 融合版画面缩在左上角](integration.md#shared-融合版画面缩在左上角)
- [2026-12-02 32位应用启动的异常信号](integration.md#2026-12-02-32位应用启动的异常信号)
- [Wine261202-2冷安装来源版本错误](integration.md#wine261202-2冷安装来源版本错误)

## [已发布 Wine 的 QEMU 接口适配记录](qemu.md)

- [GPU 接口与最初验证范围](qemu.md#gpu-接口与最初验证范围)
- [INT80、TLS 与 LDT](qemu.md#x86-64代码中的i386-int80-tls与ldt-abi)
- [同步信号帧的 trap 编号](qemu.md#同步-x86-信号帧保留真实-trap-编号)
- [兼容模式代码段](qemu.md#linux-x86-64兼容模式代码段)
