# 系统返回与浏览器后退

[桌面引擎、窗口管理与导航](README.md)

## Full Space自由窗返回分派

2026-11-24 用户报告自由窗按返回直接消失。源码定位 Chromium 的 `chromium-browser` 未匹配已声明策略，以及 Full 内置文件管理器直接执行关窗。既有真机只确认过 Chromium 的实际窗口标识。此次补充精确标识，按开窗映射与元数据更新策略，内置文件管理器复用 Shared 的目录行为。[既有窗口证据](../home/windows-3.md#linux窗口旋转占位与首帧切换) · [实施 Plan](../../plans/desktop/frame/back.md#窗口返回分派)

Debug 构建、回归规格源码编译、模块边界共 317 项 Gradle 任务通过，244 项 TODO 和差异检查通过。交付 APK 内 `chromium-browser` 与 `chromium` 对应 Browser Back，`thunar` 对应 Alt+左。保留数据仅安装成功，沿用 testing 供给。头显未启动，待用户在 Chromium 有历史的页面和文件管理器子目录手测自由窗返回，Release 不在本轮范围。

## Full Space Firefox 网页返回

2026-11-24 用户报告 Firefox 自由窗按返回依旧关闭。源码确认 Firefox 配方未启用应用内返回。已有 Firefox 157.0.1 包的 `RemotingName` 与上游 GTK Wayland 的标识选择一致，固定版本源码将 GTK Browser Back 分派到 Firefox 的网页历史命令。已将精确标识 `firefox` 写入共用返回能力配置。[实施 Plan 和上游依据](../../plans/desktop/frame/back.md#firefox-网页返回)

Debug 构建和模块边界通过，244 项 TODO 与差异检查通过，交付 APK 已核对 Firefox、Chromium 和 Thunar 返回映射。Debug 保留数据仅安装成功，沿用既有 testing 供给。未启动应用，待头显复验 Firefox 底栏返回、手柄返回及历史走完后窗口保持打开。

## Linux 返回输入统一投递

2026-11-24 用户要求按普通 Linux 输入行为统一透传。Shared 与 Full 均使用 evdev `BTN_SIDE` 和 `BTN_EXTRA` 投递实体鼠标侧键，窗口底栏与手柄发送标准 Browser Back。保留单 seat 按键所有权与 Android 回调去重，移除 Linux 按应用选快捷键或自动关窗的配置。[实施 Plan](../../plans/desktop/frame/back.md#linux-返回输入统一投递)

Debug 构建、窗口和目录回归规格源码编译及模块边界共 318 项 Gradle 任务通过，244 项 TODO 和差异检查通过。交付 APK 已核对旧输入能力字段退出以及 Firefox、Chromium、Thunar 应用条目保留。保留数据仅安装成功，沿用 testing 供给。未执行动态验证，待头显复验实体鼠标只触发一次、底栏与手柄返回、普通应用保持打开以及独立关闭按钮。

---

[前篇：聚焦收纳、首次操作与调试](focus-tools.md) · [后篇：外壳重构、主线与输入租期（1）](shell.md)
