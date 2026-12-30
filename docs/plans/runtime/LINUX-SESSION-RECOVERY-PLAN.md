# Linux 会话异常退出恢复实施 Plan

[Linux 会话与 Windows 兼容](README.md)

依据[Spatial Shell 异常与恢复合同](../../design/desktop/shell/lifecycle.md#linux-会话异常退出后的恢复)和[头显现场记录](../../evidence/baseline/proot.md#系统清理-proot-后的重新打开)，区分 SRT 正常停止与系统清理后的重新打开。

1. 按[会话收尾](../../design/platform/runtime/lifetime.md#会话收尾)由 guest-init 在受保护事务结束后回收后代。异常退出时由监督器确认原会话退出，下一次打开复用原环境并等待新握手。
2. 硬解每次创建监听使用新地址，关闭时退役监听及其连接，迟到的 accept 归旧监听关闭。启动环境失败记录缩放、语言或硬解准备项和异常类型，应用中心显示准备阶段的已有提示。
3. 执行静态检查、Debug 编译和保留数据仅安装。用户手测 Full 中从应用中心打开融合版和一个轻量应用。若系统清理再发生，只重新打开一个应用，核对旧会话客体回收、新会话握手和窗口出图。后续诊断只需核对该次 ActivityManager 与应用事件。保持 Release 和性能验收待独立验证。

## 终端更新断连

按[终端更新与启动镜像](../../design/platform/runtime/lifetime.md#终端更新与启动镜像)核对[同秒错误](../../evidence/runtime/sudo.md#pacman-完成事务后丢失会话)。对比空会话单独运行镜像工具与经真实终端、Pacman 独立数据库、临时包和临时镜像的离线链路，核对进程根、子进程数、系统清退事件、后续命令及清理。保持设备限制、真实包数据库、启动文件和用户配置不变。实测无法确认原故障原因时保留证据界限。

检查设备所装内核、预设、启动镜像和模块数据库的各自归属。按 [ALPM 钩子优先级](https://man.archlinux.org/man/alpm-hooks.5.en#OVERRIDING_HOOKS)验证只影响启动准备的方案，对照现有自定义配置和其他后置任务；单独检查异常退出时的状态记录。只安装 Debug，旧环境不主动重跑任何曾失败的写入。

按[图像库配套升级](../../design/platform/runtime/lifetime.md#图像库配套升级)处理[实际的动态链接错误](../../evidence/browsers/firefox.md#滚动升级后图像库接口不匹配)。用现有的 Pacman 选项准备流程兼顾已有环境和全新初始化，覆盖项目旧修订、无项目代理、切版和重复准备，核对默认升级、用户显式操作和既有排除不混淆。在获准的 Debug 上仅从设备缓存用正式本地事务恢复 GdkPixbuf，复测浏览器及隔离双窗对照，不下载或重装环境。

## 头显设置引导

依据[子进程限制的用户操作指引](../../design/desktop/shell/lifecycle.md#子进程限制的用户操作指引)，在现有高级页提供中英文完整步骤，在「设置 → 通用」提供 Android 原生设置按钮。使用 Android 公共 Intent，将设置操作留给系统界面。以本机实际启动结果和固件设置层级确定教程，再执行样式、模块边界与 Debug 构建检查。头显验收覆盖高级页步骤、通用页按钮、原生页的手动切换及返回动作。商城审核独立于本轮功能交付。

启动提醒按[同一节](../../design/desktop/shell/lifecycle.md#子进程限制的用户操作指引)实现。先按 Android 16 的读取优先级核对全局设置、持久系统属性和默认值，确认应用域的属性读权限。按[应用入口属性](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#54-应用入口属性与启动提示)从已解析的应用入口按配置和 desktopId 触发后台读取。启动协调按应用消耗一次查询，超时结果丢弃，管理页逐个展示已得出的建议。核对离线目录、窗口缩放、等待文案、JNI 导出和模块边界，Debug 仅安装后由用户核验。

应用上架属性按[应用属性协作说明](../../../AppCenterServer/apps/APP-ATTRIBUTES.md)维护。启动反馈及编译产物验收见[应用中心实施 Plan](../distribution/APP-CENTER-INSTALL-REQUIREMENTS-PLAN.md#10-应用配方guest-适配与客户端启动反馈)。

