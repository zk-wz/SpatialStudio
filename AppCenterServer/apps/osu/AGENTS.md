# osu! Linux ARM64

无上游ARM64安装包，按[版本锁](versions/2026.1005.json)构建self-contained程序；显式--reuse-publish仅导入本应用workspace内已验证的同版本发布目录，来源写入构建回执。程序私有LD_LIBRARY_PATH用于BASS/FFmpeg同目录依赖，不替换公共GPU或音频库。

标准alsa-plugins和pulseaudio-alsa负责接入共享Pulse，包内启动器只在framework.ini不存在时创建窗口模式默认设置；已有设置和游戏数据保留。沿用既有desktop ID，正式安装前仅将本机受管试用快捷方式移到备份目录，不能覆盖用户自建入口或删除游戏数据。
