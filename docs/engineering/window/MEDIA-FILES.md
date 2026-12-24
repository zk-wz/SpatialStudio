# 播放器与文件选择

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/spatial-window-host/AGENTS.md)

## 播放与窗口缩放

`DevProbeReceiver` 位于 **debug 源集**（release 物理不存在）。正式 `MediaPlayerActivity` 注册独立 `media-player` 容器，持有 TextureView decoder Surface/控制 UI/容器生命周期；解码、音频焦点、状态机与指标属于 `:media-bridge`，不得退回 Wayland RGBA。

视频容器允许用户自由改变窗口比例，但视频 TextureView 的显示边界必须按媒体元数据 fit-center，剩余区域用黑边填充；解码 Surface buffer 固定为媒体源的实际尺寸，只在媒体元数据变化时更新，禁止硬编码 1920x1080 或用 `MATCH_PARENT` 把画面非等比拉伸。窗口连续缩放只改变显示边界，不得逐尺寸重配 decoder BufferQueue。诊断抓帧可为控制内存等比缩小，但必须记录实际抓帧尺寸。

内容小圆角必须消费共同 bundle 字段，同时作用于内容容器与 TextureView；由于 `clipToOutline` 对复合子 View 的设备行为不足以独立作为证据，内容容器还必须在 `dispatchDraw` 中按同一 round-rect path 裁切，保证底部控制条与顶部画面四角对称。

无源状态不创建 decoder Surface，常驻底栏且画面点击不隐藏；视频仍走原 TextureView/GPU 输出及中央透明 frame/小圆角。进度条按绝对指针坐标定位，空白按下直接定位、越界保持端点，不能用累计 delta 替代。固定面板内容可滚动，主窗口缩小时允许面板向上延伸以保持底栏可用；底栏自身仅定义上方圆角，但整个底栏必须按共同 edgePx/cornerPx 裁在主窗口内容小圆角内，不得以直角填满透明 frame 或覆盖窗口下角；浮窗仍在独立弹层，不受该裁切限制。

播放设置与控制条保留既有深色配色；文件浏览共用截图工具栏的浅色风格。Debug 测试选择只触发当前目录已显示的精确按钮；抓图注明 PixelCopy、View 树或 Texture 来源，均不代表头显最终合成。

## 文件面板复用

Host 播放器通过 SpatialActivityDelegate 与容器 DSL 承载 Spatial UI，播放设置沿用固定 360×400dp 的官方 SpatialPopup 和原底栏定位器。文件选择、字幕选择与截图保存统一调用 FileManagerPanel 及 FileManagerSubwindow，使用公开 SpatialPopup 及各调用方的固定尺寸、SDK 默认空间层级、无系统材质、不裁到小父窗；

文件选择子窗的尺寸和定位由调用方显式传入 FileManagerSubwindow，播放器使用固定 360×400dp 及右下角文件按钮锚点，截图保存使用固定 360×480dp 及保存按钮右上角锚点；不能恢复统一居中或按父窗缩小弹窗。ScreenshotEditor 的工具栏属于 SDK 子窗，按钮位置须转换为父窗坐标。

FileManagerActivity 复用 WindowScreenshot 完整输入/销毁流程；HostDragScroll 与 Linux 窗口读取同一偏好，文件管理器、播放器的右侧入口及实际列表拖动不可省略。

Host 播放器的来源校验、选片/字幕目录和 Activity 恢复共用 media-bridge 的 MediaSourceAccess，接受 Linux home 及实际可读的已挂载共享存储。源仍以相对 filesDir 的类型字段传递，不能因为出现 `..`就跳过授权根核验；PICO 层不解析 Guest 路径或 desktop，Guest 映射由 app 组合层负责。

独立 FileManagerActivity 在 file-manager Planar 容器复用同一 Panel，身份为 HOST_FILES。目录及操作由:file-manager 承担，不再维护独立媒体/截图目录扫描；截图只保留 PNG 目标策略，播放器只保留媒体选择适配。独立文件窗口默认 600×560dp，尺寸只从统一 Spec 传给注册器；单击选中、显式双击激活、未消费空白点击清选。

右键/长按使用原生 Menu，条件不符保留灰色禁用动作；打开方式用居中 420×360dp 持久对话框，失焦不取消，单击选择再打开或双击直接打开，默认复选项在确认打开时生效，图标由组合根复用应用中心解析，所有打开按精确安装 desktopId 由组合根校验。

路径、目录、常驻 BasicScrollIndicator 及导航行共用；路径栏使用标准 Foundation BasicTextField 和完整 TextFieldValue，文字、光标及选区由同一 Compose 组件实时绘制，不叠加 AndroidView 展示层或手写鼠标选区；固定文件夹图标/前往按钮，目录切换才定位末尾。全功能键盘只在公开平台输入拦截器适配原 InputConnection，不替换文本和选择模型。目录读取保留上次列表及视口，旧条目不可操作，超过两秒才显示读取提示；完成后一次替换列表。

显示隐藏文件和快捷访问由 Provider 注入统一 SettingsRepository 并在成功持久化后发布，写入在 IO 执行。

## 目录交互与默认应用

文件菜单以真实按下点的父窗像素坐标定位；空白区必须是可长按/右击的列表项，按测量行高补足自然剩余空间且至少 96dp，不让 scrollable 吞掉长按。新建文件夹、新建空文件、刷新和多选使用直接工具栏入口；多选行显示圆形标记，底部仅一个 SDK SpatialPopup 前景浮窗承载图标操作及红色删除，高度 60% 叠入内容底边以内，不抢焦点；所有共用文件弹窗由 WorkspaceAnimatedPopup 保留到退场动画完成，动画只变换内容。

常见文件后缀显示完整大写文字，无后缀或未知统一显示 FILE；新建/副本图标使用同族居中矢量资源。批量删除冻结确认范围，部分失败如实报计数，不把部分移动报成全部成功。

FilePathField 以完整圆角地址栏为 hover Responder，内部文本/图标为透明 Trigger；文字编辑仍保留原有 HostPcComposeInput 协议。地址栏、原生文件名编辑框的右键文字操作及选区菜单共用 FileTextMenus/FileManagerMenu，不另用系统原生复制粘贴皮肤；菜单不夺走编辑焦点，仅显式粘贴动作读取剪贴板文字，不在悬停或焦点回调读取。

文件操作对话框统一 16dp 边距、12dp 间距，取消和确认在右下；新建、重命名及删除宽 360dp，高度随内容确定，不用填充剩余空间的 Spacer。文件行按 path 维持同一 Lazy 列表，180ms 插入/移除及 spring 位置动画；剪切 45% 不透明度，Ctrl 剪贴快捷键不得抢文字编辑器，多选完全成功后退出，失败项保留。复制/剪切无常驻或成功提示。

打开方式按当前文件实际 MIME 查询默认 desktopId 并置顶标注，设置默认入口只修改该类型的用户级 XDG 关联并读回确认；单次打开不改默认。候选来自实际 desktop 文件，NoDisplay 文件处理器不得仅因菜单不可见被排除，Hidden、桌面环境排除、TryExec 和后端边界仍须检查。文件/目录启动复用目录层的公共启动计划，不能在 UI 按应用名称补启动参数。

## 画面与性能证据

Debug 产品 Gate 可在暂停态用 PixelCopy 读取 Linux Surface；媒体实际 decoder 画面用 `TextureView.getBitmap`、窗口透明外缘/四角用 View tree snapshot 验证，并与同时间点 reference frame 比较。这两类抓图都不能扩大为 PICO Shared Space 最终光学合成证据。

Gate 应故障注入一次 destroy/create；像素只准暂存 app cache 和本轮 `tmp/` 报告，不得进入 JSONL，脚本结束必须清理设备缓存。首个 Surface 可能晚于 Activity ticker 启动，ticker 在 controller 尚未创建时仍须继续调度。

媒体画面纯逻辑单测覆盖黑帧、二维内容、条纹误判、动态 hash 与外缘/四角 alpha；实际 TextureView 像素、reference 一致性、四角、destroy/create 后续播仍由 `scripts/test-media-player-linux.sh` 真机断言。

Debug `BackgroundVideoBenchmarkService` 只用 Android `MediaPlayer` + PRIVATE `ImageReader` 验证无窗口 Codec2/BufferQueue 基线，不得注册或打开 PICO WindowContainer，也不得把结果写成空间出图证据；重复 start、配置失败和 Service 销毁都必须释放 player、ImageReader、wake lock 与前台通知。
