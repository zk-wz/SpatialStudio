# osu! Linux ARM64

无上游ARM64安装包，按[源码配方](versions/2026.1005.json)构建 self-contained 程序。[修订 3](versions/2026.1005-3.json) 复用该程序并补齐 osu 协议与谱面、皮肤、回放关联；显式--reuse-publish仅导入本应用workspace内已验证的同版本发布目录，来源写入构建回执。程序私有LD_LIBRARY_PATH用于BASS/FFmpeg同目录依赖，不替换公共GPU或音频库。

游戏音频由 BASS 而非 SDL 混音。已发布的 2026.1005-2 中 `libbass.so` 加载 `libasound.so.2` 并调用 `snd_pcm_open`；默认 ALSA 设备由共享会话提供的 PipeWire PCM 接管。旧归档的 Pulse 相关包依赖保留为原始包元数据，不用于播放，不改写已发布的包或包事务。

包内启动器只在 framework.ini 不存在时创建窗口模式默认设置；已有设置和游戏数据保留。沿用既有 desktop ID，正式安装前仅将本机受管试用快捷方式移到备份目录，不能覆盖用户自建入口或删除游戏数据。
