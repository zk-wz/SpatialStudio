# :media-bridge 模块约定

## 责任

Android host 压缩媒体播放：版本化控制模型、Linux home 媒体发现、framework
libmpv/FFmpeg/MediaCodec 与 framework `MediaPlayer` 状态机、音频焦点、播放指标。
Debug 验证 libmpv；Release 在新引擎真机 Gate 前保留 framework，不继承旧引擎成绩。
视频帧直接交给调用方提供的 Android
`Surface`，不得经过 Wayland/RGBA IPC。

## 不得承担

- 不注册或操作 PICO WindowContainer；容器与 Surface generation 属于
  `:spatial-window-host`。
- 不执行 guest shell、不解析 `.desktop`、不读取 rootfs 系统树；媒体库扫描只允许
  调用方指定的 Linux home；明确打开的媒体及字幕还可来自系统已挂载共享存储，统一由MediaSourceAccess按根及实际可读权限验证，目录浏览不得跟随符号链接越界。
- 不持有 Activity/全局静态播放器；每个实例必须显式 `release()`。

## 约定与测试

- `MediaBridgeProtocol.VERSION` 变更必须同步控制模型、自动化和 Phase 6 文档。
- 会话单一 HandlerThread 拥有 native handle、事件轮询、文件/字体 I/O、MediaPlayer
  和销毁；UI 只读不可变快照，不等待 native 销毁。不得新增竞争事件线程。
- Surface 完成回调只能在 producer 停止后发出。mpv Android EGL 不支持以运行中修改
  wid 代替重绑；重建实例需保留会话状态，且不能悄悄切换 backend。
- `hwdec-current` 只报告 API，不能冒充实际硬件 codec；未知帧数/丢帧不得记为零。
  Texture 更新、mpv drop、解码帧与 PICO 最终呈现不是同一指标。
- 对外只提供版本化类型命令，不提供任意 mpv options、脚本/插件、网络或 shell。
  初始化回退必须可观测，运行时失败不得用换引擎掩盖。菜单遵守实际能力集合。
- vendor `PersistableBundle` 的 frames/drop/playing/errors 数值可能是 `Int` 或 `Long`，
  必须按 `Number` 读取；禁止用单一 typed getter 把有效指标误报为 -1。
- 日志不得包含媒体完整路径或内容，只允许稳定 mediaId、文件名、codec/尺寸/帧数。
- 主机单测覆盖媒体扫描越界、扩展名、稳定 ID 与控制协议常量；真机通过
  `scripts/test-media-player-linux.sh` 验证硬解、音频、控制、Surface 重建和关闭。

Debug诊断使用类型化MediaBenchmarkDecode固定硬解或软解，同一OpenGL输出；硬解禁止软件回退，两种模式禁止初始化换引擎。默认产品选项不受诊断覆盖影响，Surface重建保留模式；计数器未知使用-1，新增VO与decoder丢帧分别报告。

控制协议v3包含解码模式、音频偏移与字幕开关，能力依实际backend报告；UI不得注入任意mpv属性。渲染质量使用省电/标准/高质量预设，解码请求与实际decodePath分别报告。字幕默认开启并按视频同目录、同名优先加载；外部字幕仅通过有界文件浏览、无符号链接的授权相对路径载入。Surface恢复保留位置、暂停、音量、倍速、质量、解码、音轨和字幕状态。

Guest文件关联与原媒体库入口共用MediaSourceAccess及两种引擎的实际只读FD打开；共享存储根来自Android StorageManager/Environment，不因目录存在而提升权限，不支持网络URI或任意Host私有路径。选中文件的浏览/字幕/保存恢复使用同一来源根，失败不得复制回home或偷偷切换引擎；共享存储与home须分别真机复验。

MediaFileBrowser将导航命名空间与实际授权根分离：`/`只列可访问来源的入口及祖先，主目录使用`/home/spatialdesktop`，共享存储兼容`/mnt/shared`、`/sdcard`及系统已挂载路径。目录由:file-manager的FileRepository统一有界读取并拒绝符号链接；导航至祖先不授予根文件系统或其它Host私有目录读取权，文件选择最终统一交给MediaSourceAccess验证，不能以打开前的来源根限制下一次选择。
