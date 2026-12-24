# Host libmpv 架构复核与实施边界

[应用与系统工具](README.md)

日期：2026-09-05；方向：显示与媒体。本文记录代码设计与上游依据，真机结论另见
[设备验证](../../evidence/README.md)。各引擎的结果按实际版本和路径分别验收。

## 结论与优先级

Guest mpv 当前用 `gpu-next + Vulkan/Wayland`，不是 OpenGL/Zink。因此去掉 Zink
不是该播放器卡顿的直接修复。现有 decode-only 余量与 60 fps 呈现掉帧的对照，更支持
先处理呈现/调度成本；不能据此把所有卡顿归因于软解。

Debug 媒体能力使用 Host libmpv（Release 使用 framework MediaPlayer）：同一引擎中优先 MediaCodec，不支持时由 FFmpeg
软件解码，两者都走 Android OpenGL 输出、同一 TextureView/空间窗口契约。这是绕开
视频的跨域像素运输，不是修好了所有 Linux 应用的 L1。

```text
应用中心 → media-bridge 会话 → Host libmpv → Android GL → TextureView → PICO 窗口
                                  ├ MediaCodec
                                  └ FFmpeg 软件解码

Guest /usr/bin/mpv → Turnip/Vulkan → Wayland → L1 → Host（独立兼容路径）
```

- 不修改 `/usr/bin/mpv`，不按 app_id 特判，不把 Guest mpv 包装成 Host 遥控器。
- framework MediaPlayer 保留初始化失败时的显式回退；运行中错误不得静默切换引擎。
  回退后按能力关闭字幕与画质菜单，不能假装支持。Surface 重建锁定已选引擎。
- 首版只读 app-private Linux home 媒体/字幕 FD；无网络、Lua、JavaScript、C 插件、
  任意 mpv option、shell 和用户配置。字幕 FD 有数量上限并随原生实例释放。
- PICO SurfaceRenderTexture/VideoComponent、Host-owned AHardwareBuffer、Freedreno KGSL
  是独立实验，不作为本轮依赖；不重新打开已闭死的 Guest-owned L2 Gate。

## 所有权与资源约束

1. **一个所有者线程**：文件、字体、mpv 属性/事件、MediaPlayer 和销毁均串行在
   会话 HandlerThread；UI 只读不可变快照。避免 native handle 销毁与事件线程竞态，
   不在主线程等待解码器退出。
2. **Surface 所有权完成通知**：先停止旧 producer，再回调释放 Surface/SurfaceTexture。
   mpv 0.42.0 Android EGL 在 VO 创建时读取 `wid`，其 control 返回 `VO_NOTIMPL`；
   不能靠运行中修改 `wid` 证明完成重绑。当前实际 Surface teardown 时重建原生实例，
   保留位置、暂停、音量、速度、画质、音轨和受控字幕；普通布局缩放不重建会话。
   实例重建成本与各种格式的精确续播仍需真机矩阵，不称无缝重建。
3. **构建目录独占**：libmpv JNI 的 Gradle Sync 使用独立目录，不清除 PRoot、Rust
   或 xkbcommon 的输出。锁定源归档 SHA、NDK、Meson；JNI 改动不应全量重编依赖。
4. **编译能力先于运行选项**：禁用脚本支持的 mpv 不存在部分 script/ytdl 选项；
   对这些不存在的选项强制 set 会令初始化总是失败。禁用通过编译配置核验，不靠无效选项。
5. **指标不冒充事实**：`hwdec-current=no` 表示 FFmpeg 软件解码；`mediacodec`
   只表示 API，硬件实例需另有实际 codec 证据。缺失帧数/丢帧保留未知值；
   PLAYBACK_RESTART 的轮询观察时间不叫首帧呈现时间。Texture 更新、解码帧、
   Android Surface 呈现、头显实际显示分层记录。
6. **交互能力显式化**：基础播放/进度常驻，高级控制进“更多”，按真实 backend
   capabilities 显示。永久音频焦点丢失不自动续播；临时丢失才恢复此前播放意图。

## 依赖与可复现性

版本/hash/许可证候选锁在 `versions/manifest.json: upstream.libmpvAndroid`：
mpv 0.42.0、FFmpeg 9.1、libplacebo 7.387.0、libass 0.17.5，API 35/NDK 30，
arm64-only、16 KiB ELF LOAD。mpv 0.42.0 即便只用 GL VO 也要求 libplacebo ≥ 7.387.0。
禁用 mpv 的 libcurl 流后端及 FFmpeg 网络；硬解模式用 `hwdec-software-fallback=no` 禁止软解回退。
FFmpeg 不启用 GPL/version3/nonfree，mpv `gpl=false`；这不是最终法律审核。
公开分发前仍须提供实际对应源码、修改与重链接材料，并完成依赖及字体许可审计。

构建：`bash scripts/build-libmpv-android-linux.sh`，仅由 app Debug Gradle 自动依赖。
Release 不打包 libmpv 动态库，继续 framework，直到独立新引擎发布矩阵闭合。
缓存位于 `downloads/libmpv`、`tmp/libmpv-android-build`、`tools/libmpv-android`。
不引用 mpv-android 应用代码，不把该应用 GPL 代码复制进产品。

## 验证顺序与停止线

1. 主机单测、模块边界、原生链接、APK ABI/16K、禁用功能和窗口契约检查。
2. Debug 固定 HEVC/AVC：必须确认 **LIBMPV_ANDROID**；回退可作为降级正确性，不能
   通过 libmpv Gate。验证实际帧/reference、暂停/seek/速度、Surface 重建、关闭无崩溃。
3. 补软件解码、内嵌/外置字幕、音轨、特殊比例/旋转、损坏输入和焦点生命周期矩阵。
4. 同源 1080p60 三轮、Linux checker 与其它 PICO 窗口/高质量环境共存；记录
   Surface 帧率分位、mpv drop/avsync、音频 underrun、温度与能耗，不混合不同指标算提升。
5. Release、佩戴条件下长稳、清晰度/字幕/声画同步由用户验收。编译或短时播放不是发布 Gate。

如果 Host GL 新路径不及旧 MediaPlayer 基线，保留明确失败证据，不推导应重写 Wayland
或换 Mesa。先按 decode、GPU 渲染、Texture 合成、PICO 呈现四段定位。

## 通用图形边界

Host libmpv 是显式媒体能力，不是 Linux 全系统的透明解码后端。
Guest mpv、VLC/GStreamer/浏览器需要各自明确的标准 API/帧协商与验证。
通用优化仍落在 callback 调度、L1 上传和 fence；不能伪造 wp_presentation 时间。
Mesa 当前为 26.2.2 加项目补丁，版本/hash/构建以 manifest/upstream 规则为准。
AHardwareBuffer 的共享能力不能单独证明 PICO Surface/BufferQueue 的可呈现及零拷贝。

## 上游依据

- [mpv 0.42.0 Android EGL](https://github.com/mpv-player/mpv/blob/v0.42.0/video/out/opengl/context_android.c)
  与 [Android Surface 适配](https://github.com/mpv-player/mpv/blob/v0.42.0/video/out/android_common.c)：
  直接核对锁定源码的 wid、reconfig 与 native window 引用生命周期。
- [mpv 手册](https://mpv.io/manual/stable/)：hwdec、fd://、属性/命令与 option 的编译条件；
  [构建声明](https://github.com/mpv-player/mpv/blob/v0.42.0/meson.build) 为版本化依据。
- [Android MediaCodecInfo](https://developer.android.com/reference/android/media/MediaCodecInfo)：
  API 与实际 codec 的 hardware/software 属性应分开。
- [AHardwareBuffer](https://developer.android.com/ndk/reference/group/a-hardware-buffer)
  和 [ANativeWindow](https://developer.android.com/ndk/reference/group/a-native-window)：
  共享内存能力不是目标 PICO Surface 的零拷贝呈现证明。

