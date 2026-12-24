# Linux 复制同步一体机系统剪贴板实施 Plan

[输入法与编辑](README.md)

目标及范围：[Linux 复制与系统剪贴板](../../design/desktop/shell/focus.md#linux-复制与系统剪贴板)。用户报告 Linux 内所复制内容无法在一体机其他应用粘贴；本轮仅实施 Linux→Android 系统剪贴板同步，保留原 Linux selection、反向同步和历史业务。

1. 按现有 Wayland selection MIME 协议，普通文本直接转发，图片同时声明真实文本时优先该文本写系统剪贴板；纯图沿已有位图传输和 PNG URI 输出路径。保留私密源过滤、现有 64KiB/16MiB 管道限制、异步工作者和焦点条件。
2. JNI 传输同一复制事件的时间及用途；公共 Host 桥在 Android 主线程写系统 ClipboardManager，图像解码及编码在 IO，使用既有 FileProvider 缓存，来源标记阻止回流和重复历史消费，按复制时间处理乱序。无额外权限或新服务。参考 [Android 剪贴板](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)。
3. 静态核对全部调用者、Debug 构建及模块边界、保留数据仅安装；不运行自动测试。待用户手测 Shared/Full 复制中文、富文本并到一体机其他应用粘贴，Linux 内保持原格式；复制纯图给可接受图片的应用；快速先图后文字，最后一项不被旧图覆盖。

## 交付状态

2026-12-10 静态差异检查、`:app:assembleDebug checkModuleBoundaries`（318项任务）及 `install-linux.sh --configuration Debug --no-launch` 成功。原生及 Kotlin 调用链完成编译，保留应用数据，未启动或执行主机、真机动态测试；系统粘贴结果待用户手测，Release 不在范围。

## 跨空间粘贴与 Full 鼠标

2026-12-15｜用户确认原问题已解决。用户反馈 Shared 复制后 Full 粘贴失败、Full 中 VS Code 右键无响应、Shared 可重排标签而 Full 不行。静态发现 Full 缺少粘贴前导入，空间接触状态可能提前结束实体键，普通松手未送终点。依据[剪贴板](../../design/desktop/shell/focus.md#linux-复制与系统剪贴板)与[实体鼠标](../../design/desktop/shell/focus.md#linux-正文的实体鼠标)，先统一焦点内粘贴，再让 Stage 在原正文捕获中处理[Android 按键](https://developer.android.com/reference/android/view/MotionEvent)与最终投影。模块边界、Debug 构建与仅安装后交用户手测 Android 及 Linux 来源的跨空间粘贴、右键菜单、快慢拖动、滚动模式和窗口控件。

静态追踪发现应用发起 Wayland 拖放后合成器阻止普通按键和移动，原接收端仅在 Shared 注册，Full 请求会取消。复用[拖放协议](../../../protocol/guest-drag-v1.md)，由 Full 当前捕获投递同窗移动、离开、放下与取消，按原令牌结束。参照[Shared 真机记录](../../evidence/tools/file.md#跨空间拖放系统前置与实现边界)，覆盖重排、拖出后返回及取消后的再次点击。

2026-12-15｜两空间共用键盘粘贴及剪贴板专用键处理，Full 已接入实体按键、原窗坐标及同窗 Wayland 拖放。差异静态检查、模块边界、窗口单测源码编译和 Debug 组装通过，常规 Debug 保留数据仅安装成功。用户安装后反馈原问题已解决，未逐项说明测试范围。Agent 未启动应用或执行测试。

