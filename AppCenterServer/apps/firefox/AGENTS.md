# Firefox 启动

[配方](app.json)按用户接受范围关闭Firefox的内容、RDD、Utility、Socket和GMP内部沙箱，仅影响Firefox入口及其子进程；Android宿主隔离保持，不注入允许Utility外音频解码的偏好。此配置不提供浏览器内部进程隔离，也不授予宿主缺少的namespace权限，指定版本的应用可用性与GPU、视频解码和完整安全边界分别验证。

共享内存封印及接收检查保持，不设置MOZ_SHM_NO_SEALS；源码适配只使用真实内核能力，按[补丁说明](patches/README.md)失败关闭。PRoot继续正确投递客户端真实seccomp信号，不因Firefox启动配置变化全局吞掉陷阱或伪造内核成功。

新安装包携带公共默认浏览器初始化钩子，仅补缺，保留用户已有的有效选择；浏览器设置页沿上游GIO修改同一用户的标准默认关联，安装后不持续强制回写。

播放使用 cubeb 的 ALSA 后端，经会话的默认 PCM 接入 PipeWire。261125 初始补丁的 157.0.1-5 是从 157.0.1-4 重新封装；后者实际包内的 `libxul.so` 含 `cubeb_alsa.c`、`alsa_init` 和 `cubeb_snd_pcm_open`，不仅有 Pulse 后端。系统 `defaults/pref` 文件给 `media.cubeb.backend` 提供非锁定的 `alsa` 默认值，不写用户 profile、企业策略或解码沙箱设置。此处是编译期及配置证据，不代表已在设备听到声音。
