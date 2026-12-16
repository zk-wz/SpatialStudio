# Chromium 特供版适配

应用中心唯一 Chromium 入口使用[153.0.8010.36-8](versions/153.0.8010.36-8.json)，复用修订 7 的程序并更新浏览器启动器，名称为Chromium特供版；补丁、固定输入及构建步骤见[补丁说明](patches/README.md)。保留官方153.0.8010.36-1版本锁作为源码包装基包，不再向当前客户端提供原版卡片。

使用原生Wayland、ANGLE/GLES及明确接受的`--no-sandbox`。当前UID没有可用user/PID namespace，浏览器内部沙箱关闭，Android UID/SELinux隔离保持。该支持边界不得写成完整浏览器隔离；不通过伪造DRM/GBM或驱动枚举宣称浏览器GPU合成。

共享Host Codec桥负责真实Android硬件解码，浏览器媒体层负责消费v2协议、背压、EOS、seek/generation及CPU VideoFrame。不修改Skia/Viz/Blink绘制，不改变空间窗口架构；仅保留硬解消费合同与必要编译修复。硬编码、通用VA-API/V4L2设备、零拷贝、稳定60fps及Release验收不属于本配方的完成声明。

Linux ARM64 源码构建显式选择 [ALSA、关闭 Pulse 后端](https://chromium.googlesource.com/chromium/src/+/main/media/media_options.gni)。已发布双后端包不重制；其中 [AudioManager](https://chromium.googlesource.com/chromium/src/+/main/media/audio/linux/audio_manager_linux.cc) 在 Pulse 连接失败后选择 ALSA。两者的默认 PCM 均经 PipeWire 插件播放。`rtc_use_pipewire` 是桌面捕获开关，不选择音频输出；不对只编入 Pulse 的第三方 Electron 包承诺出声。
