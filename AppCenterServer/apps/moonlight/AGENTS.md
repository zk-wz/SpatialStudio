# Moonlight 运行依赖

- [配方](app.json)使用官方签名 moonlight-qt 包；qt6-wayland 随主包安装，避免 Qt 回退 X11。
- 复用 Guest Wayland、音频和 GPU 链；Linux 的 VAAPI/VDPAU 解码能力不代表 Android MediaCodec 硬解，串流与实际解码路径需单独记录。
