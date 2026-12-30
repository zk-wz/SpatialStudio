# Chromium 特供版启动配置

当前应用中心提供 [Chromium 特供版 153.0.8010.36-8](versions/153.0.8010.36-8.json)，唯一桌面入口为 `chromium.desktop`，启动契约为 `chromium-spatial-codec-r9-v1`。包内[启动器](chromium-launcher-default-browser)以原生 Wayland、ANGLE/GLES 和 `--disable-features=Vulkan` 启动 `/usr/lib/chromium/chrome`，透传额外参数；[应用中心配置](app.json)另指定 `--use-angle=vulkan`。保留既有登录资料目录 `~/.config/chromium-host-codec-r2`，r2 为资料目录身份，不代表运行版本。

启动器固定显式`--no-sandbox`。当前UID没有可用user/PID namespace，浏览器内部沙箱关闭；网页渲染漏洞可能影响Linux home及已授权共享目录，Android UID/SELinux隔离仍有效。

Chromium解复用及Annex-B转换后，由新增VideoDecoder消费共享Host v2协议，Android硬件MediaCodec输出紧密I420并形成普通内存VideoFrame。只有真实硬件配置成功才启用硬解，失败保留内嵌FFmpeg回退。窗口仍走软件Viz及L0 wl_shm，Host最终GPU合成与视频硬解分别记录，不声称零拷贝或浏览器窗口GPU完成。

现役源码补丁只有 Host 视频解码接入和 Linux 构建头文件修正，已撤销的软件绘制实验不参与构建。版本与输入锁、完整编译及已验证产物导入方法见[补丁说明](patches/README.md)。
