# 初始环境构造与进度展示

[构建、安装与分发](README.md)

当前配方为261102-1，基础环境版本为260815。选择配置、补丁目录、补丁元数据、安装计划及APK环境资产统一使用日期版本字符串；版本比较按日期及同日附号执行。版本文件格式为固定双语声明加完整日期版本，Kotlin和Python分别提供对应解析与比较实现。

初始环境使用官方固定rootfs和GitCode编译后组件，通过签名本地pacman事务及后置检查安装。progress.json声明15个操作分段，作为初始化和更新的进度输入；它不改变包事务和恢复边界。

构建以versions/environment-patches.json为必需输入，校验环境版本、配方身份、固定材料、构造脚本和完整归档摘要；只有所选配方装入APK。规则见[补丁构造与APK构建](../../guides/PATCH-AND-APK-BUILD.md)。

当前已有环境顺序迁移及版本记录提交的实施范围见安装与发布；当前进度组件不代表已有环境更新执行器已完成。

## 当前展示与交付

初始化界面已移除Debug阶段明细和耗时显示，进度位于默认收起的浅色半透明圆角面板中；基础系统阶段展开后显示实际百分比及进度条，基础组件阶段展开后显示已完成项/总项数及旋转加载指示。收起后显示旋转加载指示、“正在安装”和展开入口。红色加粗的“安装或升级期间，请勿关闭应用”及中断可能损坏环境、应用数据并导致清空重装的说明，始终位于可折叠详情之外。

用户报告面板首次出现时反复闪烁；静态检查发现面板位于多个切页分支，每次重新挂载均从隐藏状态执行入场动画。当前面板由引导根节点唯一持有，入场与退出由安装可见状态控制，切页、阶段和计数更新不重建面板；说明页依据面板实测高度预留空间。展开选择和页码保留Activity状态，进程重建不自动重放安装确认。实际闪烁修复效果仍待用户手动复验。

初始化及已有环境准备失败后提供完整清理入口：先说明全部数据删除范围及不可恢复影响，第二次确认页显示10秒倒计时，结束后才允许点击最终确认，不要求输入文字。两阶段确认绑定本次失败请求号，工作流单调时钟拒绝提前确认，取消重开重新计时；最终确认通过RESETTING状态排除安装重试竞争。系统拒绝请求时显示失败并要求重新确认，未增加自动清理行为；实际清理仅在用户确认后执行。

完整清理使用[Android ActivityManager.clearApplicationUserData](https://developer.android.com/reference/android/app/ActivityManager#clearApplicationUserData())，由系统删除本应用私有数据和私有外部存储并撤销运行时权限及URI授权；应用APK和公共共享文件不由此接口删除。[Android 16实现](https://github.com/aosp-mirror/platform_frameworks_base/blob/android16-release/services/core/java/com/android/server/am/ActivityManagerService.java)会强制停止应用，不能保证清理后自动重开。确认界面明确要求清理后从启动器重新打开应用，再进入首次安装。

2026-11-02：Debug编译、模块依赖边界及局部样式/实现静态检查通过，样式检查为0错误、0警告。本轮仅编译打包与静态检查，未运行单元测试或设备测试。全库TODO及Git空白检查通过。APK签名、442个固定载荷文件、15个分段和261102-1补丁摘要检查通过；构造脚本与安装负载未因本轮UI改动变化。

已按用户要求清除独立包com.zkwz.spatialstudio.initialization.progress（“SpatialStudio 初始化验证”）的数据、卸载旧应用并重新安装当前APK；安装后确认stopped=true、notLaunched=true，未启动应用。普通SpatialStudio未执行清理或安装操作。APK摘要为573319da4f222718ce51d36e8ac41c817ededdc260da2e60dda4a26cf11deff0，交付文件位于tmp/initialization-panel/SpatialStudio-initialization-debug.apk；首次闪烁、警告可见性、双重确认及系统清理行为待用户手动验证，未执行应用启动、失败注入或产品清理入口测试。

提交整理时将恢复弹窗的容器实现改为注入，默认使用SDK对话框，使初始化界面独立于其它工作区呈现模块；Debug Kotlin编译与模块边界检查通过，整理过程未执行设备操作。

