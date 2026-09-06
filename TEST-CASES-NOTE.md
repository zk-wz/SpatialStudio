# SpatialStudio 测试集 Note

本文件只管理数据集。首次使用项目仍应先按 [README.md](README.md) 复制并校验本机 config；单纯初始化/打包数据集不访问设备，但 `push-test-case-linux.sh` 会从 config 读取 ADB 与默认设备。

初始化测试集：

```bash
./scripts/init-test-cases.sh
```

- `test-cases/`：日常测试目录，可以加入临时文件。
- `test-cases-source/`：需要上传远程的测试集源。

持久化普通文件时，将文件复制到 `test-cases-source/` 的对应位置，然后重新打包：

```bash
./scripts/pack-test-cases.sh
```

大文件不放入压缩包。在对应目录创建 `.remote-files`，每行填写：

```text
文件名<TAB>字节数<TAB>SHA-256<TAB>固定 HTTPS 地址
```

打包成功后提交 `scripts/assets/test-cases.tar.gz` 和校验文件。压缩包超过 50 MiB 时不会替换旧文件。

## 真实视频：2K60 与同片源对照

新增 `videos/bbb-resolution-fps/`：直接从 Wikimedia 下载的《Big Buck Bunny》
2560×1440@60 VP9/Opus 全片，以及网络 4K60 原片生成的 60 秒 H.264
1440p60、1440p30、1080p60、1080p30。两种编码分组观察，不能混作单变量比较。
详细来源、许可证、校验与生成参数随测试集内 `README.md` 分发。

```bash
bash scripts/init-test-cases.sh
# 本轮已生成；其它机器可传入自己的 ffmpeg（含 libx264），不同版本 hash 可能不同。
bash test-cases/videos/bbb-resolution-fps/prepare.sh "$PWD/tools/video-tools/ffmpeg-7.0.2-amd64-static/ffmpeg"
bash scripts/push-test-case-linux.sh test-cases/videos/bbb-resolution-fps
```

在**设备 Linux 终端**播放直接下载的 2K60：

```bash
cd /home/spatialdesktop/SpatialStudioTestCases/videos/bbb-resolution-fps
VK_DRIVER_FILES=/opt/spatial-gpu/share/vulkan/icd.d/spatial_freedreno.json /usr/bin/mpv --no-config --vo=gpu-next --gpu-api=vulkan --gpu-context=waylandvk --vulkan-swap-mode=fifo --hwdec=no --geometry=1920x1080 bbb-online-1440p60.webm
```

逐次替换文件名为 `bbb-1440p60-60s.mp4`、`bbb-1440p30-60s.mp4`、
`bbb-1080p60-60s.mp4`、`bbb-1080p30-60s.mp4` 做同片段对照；按 `i` 看统计、`q` 退出。
固定输出窗口尺寸和解码方式；源视频 1440p 不代表输出 Surface 也是 1440p。

在 **WSL 仓库根目录**打开 Host 播放器（Debug，独立链路，不代表 Guest Mesa 性能）：

```bash
bash scripts/open-media-player-linux.sh linux/home/SpatialStudioTestCases/videos/bbb-resolution-fps/bbb-online-1440p60.webm 'BBB online 1440p60'
```
