# Linux 复制同步一体机系统剪贴板实施 Plan

目标及范围：[Linux 复制与系统剪贴板](../design/SPATIAL-SHELL.md#linux-复制与系统剪贴板)。用户报告 Linux 内所复制内容无法在一体机其他应用粘贴；本轮仅实施 Linux→Android 系统剪贴板同步，保留原 Linux selection、反向同步和历史业务。

1. 按现有 Wayland selection MIME 协议，普通文本直接转发，图片同时声明真实文本时优先该文本写系统剪贴板；纯图沿已有位图传输和 PNG URI 输出路径。保留私密源过滤、现有 64KiB/16MiB 管道限制、异步工作者和焦点条件。
2. JNI 传输同一复制事件的时间及用途；公共 Host 桥在 Android 主线程写系统 ClipboardManager，图像解码及编码在 IO，使用既有 FileProvider 缓存，来源标记阻止回流和重复历史消费，按复制时间处理乱序。无额外权限或新服务。参考 [Android 剪贴板](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)。
3. 静态核对全部调用者、Debug 构建及模块边界、保留数据仅安装；不运行自动测试。待用户手测 Shared/Full 复制中文、富文本并到一体机其他应用粘贴，Linux 内保持原格式；复制纯图给可接受图片的应用；快速先图后文字，最后一项不被旧图覆盖。

## 交付状态

2026-12-10 静态差异检查、`:app:assembleDebug checkModuleBoundaries`（318项任务）及 `install-linux.sh --configuration Debug --no-launch` 成功。原生及 Kotlin 调用链完成编译，保留应用数据，未启动或执行主机、真机动态测试；系统粘贴结果待用户手测，Release 不在范围。
