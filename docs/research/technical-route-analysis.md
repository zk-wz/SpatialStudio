# 空间 Linux 应用技术路线

> 当前目标：PICO Swan / Android 16 API 36 / arm64-only。
> 执行范围见 [路线图](../progress/roadmap.md)，设备结论见 [验证索引](device-validation.md)。

## 架构

单 APK 内独立 Arch Linux ARM PRoot + guest-init + Smithay/Wayland。
Android/PICO 负责显示、容器、输入和生命周期，Linux 应用运行于单个持久 guest 会话。
真实 xdg_toplevel 映射稳定 WindowId，popup/subsurface 和明确 parent 按父树合成。
不依赖 Termux App、完整 Linux desktop/systemd 或 DRM/KMS。

模块责任、依赖方向和稳定协议分别由模块 AGENTS、Gradle checkModuleBoundaries 和
`protocol/` 定义。会话控制 v7 与 PackageService v5 分别维护，未知 wire 版本拒绝。
结构化 argv、UUID 身份、generation 和幂等关闭处理跨层异步/乱序，日志不替代状态接口。

## GPU 与窗口

Guest Vulkan 使用 Mesa 26.2.2 Turnip/KGSL，OpenGL 使用 Zink → Turnip。
Host vendor GPU 输出 PICO Surface。G3-A/B 真实像素正确性已通过 L1，G4/L2 跨驱动
导入阻断；L1 包含 mmap/上传/copy，不能称零拷贝。L0 为显式诊断回退。
版本/hash/补丁入口以 `versions/manifest.json`、`upstream/AGENTS.md` 为准。

默认 buffer 1920×1080。自然尺寸、固定窗口、自由 resize 与媒体比例分别保留，
透明 frame 和内容小圆角在所有实际消费者落实。窗口/Surface generation 失效后不得使用
陈旧资源，正常关闭允许保存/拒绝，不把容器销毁当作应用已处理 close。

## 供给与包管理

固定官方 rootfs + APK 离线 overlay 提供终端和基础运行时。
`AppCenterServer/` 保存已签目录和预编译版本的 HTTPS 直链，客户端按应用ID+版本请求直链并直接下载实际计划所需标准软件包，
核对签名/兼容/size/hash/成员后展开为固定 guest file 仓库。libalpm 准备完整升级加目标
安装事务，继续验证官方包及项目 DB 签名。来源缺失不回退外源，启动 profile 固定于 APK。
本地测试文件由独立 Python HTTPS 进程提供；生产文件宿主计划为 GitCode。

Rootfs 使用权、包锁、供给保护与停止许可各自有明确所有者。未知 writer 或提交结果
阻止新写入，不以等待超时推断成功，不提供未经验证的原子回滚。

## 当前关键验证

Mousepad 候选正常安装管理与基础 Debug smoke 通过，完整功能审核待用户反馈。
下载取消/低空间/ARM 异常恢复、多应用 stable 供给、输入/长稳、60fps 共存预算和
Release/头显验收仍开放。Host libmpv 是显式媒体能力，不是通用 L1 优化的替代。
XWayland 为可选后续兼容层，逐款应用先证明用户价值及实际 backend。
