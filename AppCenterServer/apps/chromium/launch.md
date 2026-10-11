# Chromium 特供版启动配置

当前应用中心提供Chromium特供版153.0.8010.36-2，唯一desktopId为`chromium.desktop`，启动契约为`chromium-spatial-codec-r9-v1`。入口`/usr/bin/chromium`是包内启动器，执行`/usr/lib/chromium/chrome`；开启`SPATIAL_VIDEO_SOFTWARE_PRESCALE=1`、原生Wayland、ANGLE/GLES和`--disable-features=Vulkan`。保留既有登录资料目录`~/.config/chromium-host-codec-r2`，r2为资料目录身份，不代表运行版本。

启动器固定显式`--no-sandbox`。当前UID没有可用user/PID namespace，浏览器内部沙箱关闭；网页渲染漏洞可能影响Linux home及已授权共享目录，Android UID/SELinux隔离仍有效。

Chromium解复用及Annex-B转换后，由新增VideoDecoder消费共享Host v2协议，Android硬件MediaCodec输出紧密I420并形成普通内存VideoFrame。只有真实硬件配置成功才启用硬解，失败保留内嵌FFmpeg回退。窗口仍走软件Viz及L0 wl_shm，Host最终GPU合成与视频硬解分别记录，不声称零拷贝或浏览器窗口GPU完成。

当前供给包含0001至0004补丁及r9有界重采样；可选0005只用于延迟诊断，不在默认构建中。版本与输入锁、完整编译及已验证产物导入方法见[补丁说明](patches/README.md)。旧独立候选入口在正式Debug商城事务安装并复验后清理；用户资料不删除。
