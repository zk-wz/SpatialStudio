# :media-bridge 模块约定

## 责任

Android host 压缩媒体播放：版本化控制模型、Linux home 媒体发现、framework
`MediaPlayer` 状态机、音频焦点、播放指标。视频帧直接交给调用方提供的 Android
`Surface`，不得经过 Wayland/RGBA IPC。

## 不得承担

- 不注册或操作 PICO WindowContainer；容器与 Surface generation 属于
  `:spatial-window-host`。
- 不执行 guest shell、不解析 `.desktop`、不读取 rootfs 系统树；媒体发现只允许
  调用方指定的 Linux home，且不得跟随符号链接越界。
- 不持有 Activity/全局静态播放器；每个实例必须显式 `release()`。

## 约定与测试

- `MediaBridgeProtocol.VERSION` 变更必须同步控制模型、自动化和 Phase 6 文档。
- `MediaPlayer` 只在创建它的 Looper 线程访问；错误状态、重复 release、音频焦点
  loss/gain 和 Surface detach/reattach 必须幂等。
- vendor `PersistableBundle` 的 frames/drop/playing/errors 数值可能是 `Int` 或 `Long`，
  必须按 `Number` 读取；禁止用单一 typed getter 把有效指标误报为 -1。
- 日志不得包含媒体完整路径或内容，只允许稳定 mediaId、文件名、codec/尺寸/帧数。
- 主机单测覆盖媒体扫描越界、扩展名、稳定 ID 与控制协议常量；真机通过
  `scripts/test-media-player-linux.sh` 验证硬解、音频、控制、Surface 重建和关闭。
