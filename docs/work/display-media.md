# GPU 呈现、音视频与图像解码

[维护事项](README.md) · [清单格式](../progress/todo-format.md)

> 更新：2026-12-30
> 专题状态：进行中

区分 GPU 交接、Host 原生播放器和 Linux 标准解码接口。Guest 硬解须有真实最小链路，或基于具体能力限制给出可行性结论，再决定标准适配与应用接入；播放器成绩不能代替 Guest 证据。逐款应用的功能审核见[媒体与创作](apps/media.md)，多窗口长稳另见[共存性能](performance.md)。

## GPU 等待与故障隔离

- [ ] `P6-008` 通用 GPU 等待与呈现改善
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-007
  - 验收：定位 Guest submit/fence 和 Host wait/upload/swap；相同场景比较，办公共存 1440p60 不靠临时播放器参数通过；GPU故障隔离必须以实际应用故障后系统空间栈保持为证，进程提前退出或短时DropBox不变不能单独通过。
  - 进展：2026-12-30｜受控分配可让 Turnip 与 Android 共享图像，普通客户端仍受交换链接口限制，手工缩放代价较高。已合并完整覆盖的单层窗口绘制，局部主机耗时改善，未测得独立 App FPS。2026-10-18 Blender 实测用户态早停不能阻止 GMU 抢占故障与平台全局恢复，实验改动已撤销，不再设计按推断关窗的看门狗。共存帧率和平台故障隔离仍独立开放。
  - 证据：[跨驱动交接实测](../evidence/baseline/gpu.md#同一图像的跨驱动交接)；[单层窗口对照](../evidence/baseline/gpu.md#单层窗口合并绘制)；[应用中心下架与普通路径恢复](../evidence/office/replay.md#blender应用中心下架与普通运行路径恢复)；[构建与故障记录](../../AppCenterServer/docs/validation/blender-validation.md)

## 音频、播放与实际画面

- [ ] `P6-006` 通用音频可用
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002
  - 验收：每个 SRT 会话只准备一个 [PipeWire 音频图](../engineering/runtime/LAUNCH.md)。分别核对原生和 ALSA 输入到 Android 输出、会话切换和退出后的回收；播放器与浏览器应实际出声，由用户确认听感和基础同步。
  - 进展：2026-10-03｜PCM→Android 自动 Gate 通过；头显实听未证。
  - 证据：[真机验证索引](../evidence/README.md)

- [ ] `P6-009` Host 媒体能力的发布边界
  - 状态：进行中
  - 优先级：P2
  - 依赖：P6-006
  - 验收：Debug libmpv 与 Release MediaPlayer 分开验证，真实帧、字幕、比例、重建、音轨和软硬解回退明确。
  - 进展：2026-10-27｜内置播放器新增标准Linux文件关联及实际Host启动桥，Debug保留数据部署；Thunar与home/共享视频实帧、350项JVM及37项原生检查通过。既有4K60软硬解证据保留，完整媒体矩阵、Release与佩戴长稳未证。
  - 证据：[Linux文件关联](../evidence/media/player-2.md#内置播放器的linux文件关联)；[4K60对照](../evidence/media/player.md#spatialstudio播放器4k60软硬解对照与默认内置)、[最新复测](../evidence/browsers/frames.md#最新r9与host播放器4k60软硬解复测)

- [ ] `P6-020` 内置播放器Spatial UI与媒体设置
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-009
  - 验收：文件选择与更多共用固定360×400dp深色浮窗，右侧外凸24dp且下沿避让底栏，缩放不改尺寸与距离；默认隐藏点文件；底栏自身仅上方圆角且整体按主窗口小圆角裁切，无源常驻、播放渐隐及点击切换，绝对进度条越界及空白起拖正确；三页设置含倍速/渲染质量/解码、默认同名字幕/同目录下拉/长名悬停/其它目录、音轨/偏移；最终Debug真实播放与重建及头显体验通过。
  - 进展：2026-11-18｜Full选文件后本体不可选已修订公共模态选中路径；Debug及规格源码编译、模块边界通过，已保留数据仅安装，原故障和头显体验待用户复验。
  - 证据：[Full模态本体选中修订](../evidence/scene/focus.md#full模态附件本体选中修订)；[控制与解码验证](../evidence/media/player.md#播放器spatial-ui与绝对定位进度条)；[固定深色浮窗](../evidence/media/player-2.md#播放器固定深色浮窗与初始控制栏)；[底栏边界裁切](../evidence/media/player-2.md#播放器底栏继承主窗口小圆角裁切)

## 图片隔离与 Linux 硬解接口

- [ ] `P6-017` 共享图像解码的真实隔离与陷阱语义
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-002
  - 验收：明确宿主能力和隔离合同；SRT 保留应用过滤器的拒绝和终止语义，不吞掉客户端陷阱。共享解码后端限制文件及元数据、网络与 IPC、信号和继承 FD，保留封印及接收检查；验证 PNG、SVG 合同及支持范围内的正常入口。原 namespace 及超出格式合同的能力标受限，不强制应用启动，不增加 Linux 会话。
  - 进展：2026-10-26｜共享PNG补齐有界Exif方向/sRGB元数据、正式Binder状态及32项拒绝缓存；最终Debug主机检查、33项真机保护/像素Gate及根目录原场景通过；其它格式及原namespace仍受限。
  - 证据：[公共隔离证据](../evidence/office/libreoffice.md#公共图像隔离实现与验证)；[共享PNG修复](../evidence/office/images.md#共享png拒绝缓存与元数据支持修复)

- [ ] `P6-019` Host-backed Linux标准硬解适配的可行性与最小链路
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002、P6-009
  - 验收：核对固定官方包真实标准接口及合法设备/帧内存条件；单一Host到Guest探针取得真实帧、同步与性能证据，选择一条标准接口或明确具体受限条件，不用原生播放器成绩替代Guest验收。
  - 进展：2026-10-11｜标准FFmpeg硬解/FD恢复与GPU证据保持；原版Chromium的DRM/EGL前置受限；r9专用源码后端已完成真实硬解，通用设备、跨进程FD及其它消费栈仍开放。
  - 证据：[标准硬解规划](../research/apps/linux-standard-video-decode-plan.md)；[标准消费者与GPU证据](../evidence/media/video.md#普通libc调用与ffmpeg标准后端硬解)；[初始stateful与SharedImage](../evidence/media/video.md#初始stateful硬解与sharedimage边界)；[同FD恢复](../evidence/media/video-2.md#同fd播放恢复与标准控制查询)；[FD替换](../evidence/media/video-2.md#媒体fd替换与活动会话保留)；[原版Chromium实测](../evidence/browsers/decoding.md#原版chromium硬解实测与链接边界)
