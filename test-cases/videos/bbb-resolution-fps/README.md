# Big Buck Bunny 同片源分辨率/帧率对照

目标：用真实影片对比 2560×1440（本测试称 2K/QHD）与 1920×1080、60 fps 与
30 fps 的播放体验。只提供固定素材，不宣称任何播放器或 GPU 已通过性能验收。

## 来源与加工边界

- 影片：Big Buck Bunny / Sunflower，© 2008 Blender Foundation，Sunflower 高帧率
  再渲染 Janus Bager Kristensen；CC BY 3.0。
- 项目页：https://peach.blender.org/ ；授权：https://peach.blender.org/about/ ；
  Sunflower：https://bbb3d.renderfarming.net/ 。后两站本次 HTTPS 访问失败，保留说明，
  不关闭 TLS 校验。官方影片页：https://video.blender.org/w/dmhvQNzwBnrWy1iYzVv5g7 。
- 实际下载镜像：https://mirrors.mit.edu/kodi/demo-files/BBB/ ，2026-09-06 重新下载
  155471534 字节的 `bbb_sunflower_2160p_60fps_normal.mp4`，SHA 见 `.remote-files`。
- ffprobe 实测原文件：H.264、3840×2160、60/1 fps、38072 帧，视频 634.533333 秒；
  音轨 MP3 + AC3。本次选择第一音轨并统一转成双声道 AAC。
- 后续找到直接下载的 2K60 成品：Wikimedia 的 VP9 1440P 版本，实测 2560×1440、
  60/1 fps、VP9/Opus，保存为 `bbb-online-1440p60.webm`，本地不转码。
  来源和 CC BY 3.0 署名证据：
  https://commons.wikimedia.org/wiki/File:Big_Buck_Bunny_4K.webm 。
- 另外四个 H.264 对照片段从上述 MIT 网络 4K60 原片截取 00:30～01:30 并缩小；
  它们是本地加工，不冒充直接下载成品；60 fps 不插帧，30 fps 从同源抽帧。
  直接下载的 VP9 全片和 H.264 片段不是单变量对照，必须分组观察。

|文件|视频尺寸|帧率|视频时长/帧数|来源|
|---|---|---|---|---|
|bbb-online-1440p60.webm|2560×1440|60|约 10 分 35 秒|Wikimedia 网络成品，未改动|
|bbb-source-2160p60.mp4|3840×2160|60|634.533 秒 / 38072|网络原文件，未改动|
|bbb-1440p60-60s.mp4|2560×1440|60|60 秒 / 3600|同源降采样|
|bbb-1440p30-60s.mp4|2560×1440|30|60 秒 / 1800|同源降采样、抽帧|
|bbb-1080p60-60s.mp4|1920×1080|60|60 秒 / 3600|同源降采样|
|bbb-1080p30-60s.mp4|1920×1080|30|60 秒 / 1800|同源降采样、抽帧|

四个片段统一 H.264/yuv420p、x264 veryfast/CRF 20、双声道 AAC 192k。
CRF 相同不等于码率相同；结果包含解码、缩放、合成与呈现，不是纯 GPU 算力。
播放器输出窗口应保持相同像素尺寸；源视频 1440p 不代表实际窗口也是 1440p。
每项先预热，再重复至少三次，保持音频、解码方式、温控及其它窗口条件一致。

## 初始化、生成与部署（仓库根目录，WSL/Linux Bash）

```bash
bash scripts/init-test-cases.sh
bash SpatialStudioTestCases/videos/bbb-resolution-fps/prepare.sh \
  "$PWD/tools/video-tools/ffmpeg-7.0.2-amd64-static/ffmpeg"
(cd SpatialStudioTestCases/videos/bbb-resolution-fps && sha256sum -c SHA256SUMS)
bash scripts/push-test-case-linux.sh device videos/bbb-resolution-fps
```

生成器也接受已有 `ffmpeg` 命令；不同版本生成的 hash 可能不同，必须重新记录身份，
不能称为本轮逐字节固定样本。本轮主机使用 John Van Sickle 的 FFmpeg 7.0.2 static：
https://johnvansickle.com/ffmpeg/releases/ffmpeg-release-amd64-static.tar.xz ，压缩包 SHA-256
`abda8d77ce8309141f83ab8edf0596834087c52467f6badf376a6a2a4c87cf67`，仅主机构造素材，
不部署工具或编码器到 APK/rootfs，不是 FFmpeg 官方二进制。
滤镜语义：https://ffmpeg.org/ffmpeg-filters.html （fps / scale）。

## 打开播放

设备内 Linux 终端（Guest MPV / Turnip，先播放直接下载的 2K60）：

```bash
cd /home/spatialdesktop/SpatialStudioTestCases/videos/bbb-resolution-fps
VK_DRIVER_FILES=/opt/spatial-gpu/share/vulkan/icd.d/spatial_freedreno.json /usr/bin/mpv --no-config --vo=gpu-next --gpu-api=vulkan --gpu-context=waylandvk --vulkan-swap-mode=fifo --hwdec=no --geometry=1920x1080 bbb-online-1440p60.webm
```

固定 H.264 对照时，将文件名依次换为 `bbb-1440p60-60s.mp4`、`bbb-1440p30-60s.mp4`、`bbb-1080p60-60s.mp4`、
`bbb-1080p30-60s.mp4`。按 `i` 看统计、`q` 退出；逐个播放，勿同时开四窗再称为单窗对照。
不要设置 `MESA_VK_WSI_DEBUG=sw`，也不要误用 Zink 当 MPV Vulkan 的必要条件。

WSL 仓库根目录（Host SpatialStudio 播放器，**不是 Guest GPU 性能对照**）：

```bash
bash scripts/open-media-player-linux.sh linux/home/SpatialStudioTestCases/videos/bbb-resolution-fps/bbb-online-1440p60.webm 'BBB online 1440p60'
```

这是 Debug Service 入口，等待本次 PLAYING，不代表已经证明持续帧率或最终头显画面。
Host/Guest 是不同链路，不可将硬解 Host 成绩当成 Guest Mesa 提升。

## 更新与清理

小文件、来源清单和生成器直接在 Git 追踪的 `test-cases/` 中维护。
下载与生成的视频只放在 `SpatialStudioTestCases/`；初始化会删除这个本地目录并重建。
不需要本素材时仅删除目标测试目录，不清空整个 Linux home。

素材的像素、解码和播放器体验按对应验证记录判断，本数据集不证明性能 Gate。

## SpatialStudio 播放器 4K60 软硬解对照

固定输入使用上表的 `bbb-source-2160p60.mp4`，原生3840×2160、60/1 fps、H.264 High/yuv420p；不放大、不插帧、不转码，SHA-256为`c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6`。素材已存在时只校验并上传该文件，不重建或清空其它测试集。

```bash
./scripts/push-test-case-linux.sh device videos/bbb-resolution-fps/bbb-source-2160p60.mp4
python3 scripts/video_decode_ab.py
```

对照要求已安装带诊断开关的Debug APK，使用同一Host libmpv（版本见[构建清单](../../../versions/manifest.json)的 `upstream.libmpvAndroid`）、OpenGL GPU输出、默认窗口和BALANCED质量，固定影片30秒起点、预热5秒、每模式三个30秒样本；第二组交换顺序。HARDWARE选择MediaCodec并禁止软件回退，SOFTWARE选择FFmpeg软件解码；两种模式都禁止初始化时回退到framework播放器。结果留在项目`tmp/video-decode-ab/`，保存逐秒原始事件、codec名称、热状态、JSON和Markdown汇总；未知解码总数与光学帧数记为null。

主要比较指标是TextureView接收GPU输出的更新次数/单调时间，不能称为独立视频帧、解码总数或头显光学帧。mpv的VO/decoder丢帧计数分别记录，零计数不证明源60帧全部显示。Android宿主链路结果不自动授予Guest标准硬解接口或Chromium可用性。

普通使用从应用中心“影音”打开默认内置的“SpatialStudio 播放器”，在媒体列表选择视频；列表扫描Linux主目录，保留相同空间窗口播放。播放器属于APK Host能力，无需下载Linux包；Linux mpv仍是独立应用。
