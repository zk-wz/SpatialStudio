# 当前Wine音频主循环补丁

0001适用于Wine11.21的winepulse.drv，回移Valve Wine提交[9b6b66d](https://github.com/ValveSoftware/wine/commit/9b6b66ddb893e25cba6c2234d8ca9d7487f1f997)的Pulse主循环调度；原Wine11.21源码URL、开发依赖与许可证记录于[当前输入](../../../environment-patches/wine-261112-3/inputs/runtime-sources.json)。保留原40ms缓冲、音量/PCM/padding和空render合同，不增加缓冲，不按游戏特判，不使用namespace。

构建入口为[build-winepulse.py](../../../environment-patches/wine-261112-3/build-winepulse.py)，只编译实际采用的winepulse.so，不构建观察器、不提供诊断部署或候选选择入口。native和wow64两张Unix调用表保持37项/296字节及原顺序，原结构字段保留，仅追加period成员；继续按真实错误处理内存和连接失败。

原40ms下真机180秒记录为10次欠载、恢复补零7680字节、同步计时请求0，用户确认明显改善并随后将音频视为解决。该结果不代表全场景零欠载；范围见[当前能力](../../../docs/research/wine-windows-compatibility.md#音频)。Wine及模块沿用原版权和LGPL-2.1-or-later；修改模块的来源、补丁、构建方式和原版权随成品保留，上游提供等价实现后重新核对ABI并移除此回移。
