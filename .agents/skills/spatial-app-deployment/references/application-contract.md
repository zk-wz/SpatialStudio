# 应用共同契约

本契约用于任何准备安装、收录或产品化的应用。先确定应用属于 guest Linux Wayland、未来
rootless XWayland、Android Host原生能力、预装终端命令，还是仅测试/诊断软件，
再应用相应条目。预装终端命令不另建应用中心供给条目。

## 1. 供给、来源与状态

|项目|共同要求|
|---|---|
|来源|记录上游/Arch Linux ARM 包、版本、架构、许可证和维护状态；不把仓库存在等同兼容。|
|产品价值|说明为何进入测试配方、精选目录或 APK；依赖、安装体积和常驻开销与价值相称。|
|审核|客户端validation记录管理员对指定版本与有效配置的可用性确认；供给channel、实现类型和APK构建类型分别记录。|
|事务|Arch 安装保持签名并遵守完整升级语义；禁止 `pacman -Sy <pkg>` 和后台静默 Syu。|
|隔离|测试专用包、shim、probe 和文件不进入默认产品资产；产品 wrapper 必须可审查、可限定、可回退。|
|供应链|随 APK 的二进制/源码固定版本、来源、hash 和许可证；动态安装由受控 PackageService 处理。|

当前应用中心由本地目录服务与独立HTTPS文件服务提供签名直链，每应用或套件一个完整依赖tar.gz，客户端下载一个合集、校验并本地解包后，PackageService按实际计划安装；不提供主包/依赖/DB分离直链。
审核记录注明包版本、runtime、profile与验证来源；管理员确认后完成当前服务和客户端收录。
自动矩阵、GPU/安全/性能与APK Release分别记录。AUR/yay属于高级终端边界。

## 2. 发现与启动

Vim、GCC、SSH、Make等终端命令由rootfs/guest-base提供，用户在终端自行管理，不作为应用中心的下载或仅包管理条目；不为其编写专门展示、分类、图标或禁用打开规则。未被官方供给收录的有效本地desktop入口统一归“其他应用”，由实际desktop解析启动，不借用同包其它入口的分类或审核。

“全部”只汇总应用中心官方可下载入口；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，不计入“全部”。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。

imv与普通GUI应用一致，已安装且入口有效时允许应用中心直接打开，未安装时提供安装操作，并保留文件关联启动。
APK本地storeOpenPolicies按desktopId与包身份控制明确的中心动作限制；不能据此隐藏文件关联或窗口身份。
recommendationOrder将文件管理器/主浏览器置前、低频社交/远程串流和VNC工具置后。
GTK/Electron等文件选择对话框不是独立文件管理器，无独立应用身份时不另建卡片。

- `.desktop` 按 Desktop Entry 子集解析，`Exec` 转成 argv；拒绝路径穿越、超长字段、管道、
  重定向和未受控 shell 元字符。`Terminal=true` 使用受控终端 argv 包装。
- 明确实际 backend：原生 Wayland、XWayland-required、Host Android 或 unsupported。
  未完成 XWayland 时不得让 X11-only 应用静默回退成伪兼容。
- 每次普通 GUI 启动获得新 `launchId`；应用、launch、process、toplevel 和 PICO container
  是不同对象。一个应用可多 launch，一个 launch 可多窗口。
- 统一 launcher 提供清洁 HOME/PATH、Wayland、GPU 和共享音频环境；应用调用方不得分别
  启动另一套 PRoot/compositor/Pulse。兼容环境只按能力/argv0 精确注入。
- 成功后置条件至少是本轮新进程/窗口状态，而不是 `startservice`、broadcast 或 shell
  命令返回文本。Host 媒体还要进入匹配 mediaId 的可播放状态。

应用中心使用全部/办公/图像/影音/工具/社交/开发分类，社交位于开发上方。
每个供给、内置及本机已安装入口至少归属一个具体分类，全部仅汇总、不计入归属；
未识别入口归工具，客户端固定分类策略须同时作用于发现和已安装入口。

## 3. 空间窗口与视觉一致性

### 3.1 所有非 launcher 内容窗口

- 复用 `ChildWindowFrameConfig` 的中央透明外缘与内容小圆角；当前默认值由产品配置读取，
  不在应用中复制常量。PICO container 尺寸含 frame，内容布局、Wayland configure 和输入
  坐标不含 frame。
- 对每条呈现路径检查圆角参数的**实际消费**。Linux RGBA 由 renderer 对真实
  `content_rect` 做四向对称 alpha cutout；Android Host/媒体必须在自己的最终内容层实现
  等价裁切。只把参数放入 Bundle、只设圆角背景或只留 margin 都不算完成。
- PICO 系统外圆角与内容小圆角是两层概念；不得恢复 GTK CSD 阴影冒充透明 frame，也不得
  用“系统圆角减 inset”推导出接近系统大圆角的内容半径。
- Surface/geometry、输入变换和 resize 使用同一 content origin。四个角、四边、透明区命中
  与可见内容必须一致，不能只修上角或只修截图层。

### 3.2 尺寸与缩放

- 首窗采用应用真实 `xdg_surface.window_geometry`/Host 内容需求，不统一硬编码 1920×1080。
  PICO 物理边界只扩展透明承载面，不拉伸小窗口内容。
- `min/max` 与 `min=max` 约束必须生效。固定对话框居中且不可被用户自由拉伸；自由窗口可
  改长宽比，并由 client configure 后重排，而不是缩放旧贴图。
- 已映射 client 自主改变 geometry 时，Host container 跟随且抑制 configure 回流；不得形成
  resize 反馈环或持续抖动。
- 图片和视频按内容比例 fit-center/适当滚动；视频 decoder buffer 取媒体真实尺寸，连续
  resize 只改显示边界，不逐尺寸重建 BufferQueue。

### 3.3 层级与短命窗口

- `xdg_popup`、subsurface 和明确 `xdg_toplevel.set_parent` 的 transient 在父容器内按
  top-first 合成与命中；modal 未关闭前不穿透父窗口。
- 只相信协议 parent。禁止用 PID、进程树、appId、标题、尺寸或创建时序猜父子关系；终端
  启动的新程序仍是独立窗口。
- transient 初始相对 immediate parent 居中，可按合法 move serial 拖动；小于 PICO floor
  时内容居中，超过父画布时只临时扩展对应 root，关闭后恢复。

## 4. 输入与桌面集成

- pointer hit-test 使用与渲染完全相同的 surface tree/origin；点击先完成同步 keyboard
  focus，再投递 button。失焦、pause 和窗口销毁释放所有按键与 pointer 状态。
- Android `ACTION_SCROLL` 使用事件坐标先提交 motion + frame，再单独 axis + frame；传统
  wheel 与 touchpad finger 保留各自 source/连续值，不能把滚动变成拖选。
- popup/menu、modal child、窗口边缘、透明 frame 和居中小窗都要验证点击目标；不能只在
  root surface 中央注入事件。
- 支持 text-input 的应用验证 Android IME；不支持时记录 fallback。剪贴板只传允许的 MIME/
  大小，日志不记录正文。快捷键保留物理 keycode/modifier，不通过 IME 重写。

## 5. 渲染、媒体与 Surface

- 每个 Linux surface 报告实际 L0/L1/L2，不把 CPU copy/readback 冒充零拷贝。方向、格式、
  stride、持续更新和 resize 后新 buffer 都要用真实内容验证。
- Android Host 专用 `SurfaceView`、MediaCodec、ImageReader 或其它独立 Surface 是单独合成
  层。必须审计父 View 的透明、裁剪、z-order、Surface generation 和 PixelCopy 目标是否
  真正覆盖该层；不得从普通 View 行为推断 Surface 行为。
- Surface destroy/create 后恢复内容、比例、圆角、控制状态和指标；重复 release 幂等。
  硬解路径不得为了 UI 裁角静默回退成高开销 RGBA IPC 或软件解码。
- PixelCopy/renderer readback 证明的是具体 Android Surface 像素；PICO system frame、
  空间位置、光学清晰度和透明外缘最终合成必须另做头显目视。

## 6. 生命周期、关闭与资源

- PICO close、guest close、Activity/Surface 销毁和 process exit 允许异步、乱序、重复；最终
  必须收敛，不留下孤儿 container、window ticket、buffer、音频焦点或进程。
- 正常关闭先给应用处理未保存 dialog；关闭一个窗口不杀死同 launch 的其它窗口。停止实例
  才按 normal close → grace → TERM → KILL 处理受监管故障域。
- 明确 `backgroundAllowed` 才能无窗口存活，并继续在运行中可见。暂停、遮挡、隐藏和睡眠
  恢复时正确节流/恢复，不用重复打开容器抢焦点。
- 临时媒体、测试文档、probe cache、设备 `/tmp` 文件与 ADB forward 有精确清理；用户
  home 配置和文档不因普通卸载卡片/关闭窗口被删除。

## 7. 安全、日志和兼容声明

- 不记录凭据、键盘/IME/剪贴板/文件正文、媒体内容或不必要的完整私有路径。用稳定 appId、
  launchId、windowId、mediaId、requestId 和错误码关联证据。
- 产品wrapper、shim及兼容环境先按[故障处理流程](application-troubleshooting.md)确定实机支持范围和具体错误机制；范围内共享缺陷由责任层统一修复，能力缺失列受限，不按应用名称或单个现象强行兼容。通常不允许关闭保护、跳过检查或伪造成功来换取兼容，临时因果干预不进入产品默认配置；产品降级须先评估根因与替代方案，并由用户明确接受具体影响，不能宣称缺失能力已修复。应用可用性与安全Gate分别判断，临时探针与profile精确清理。
- 兼容声明写清应用版本、backend、验证功能、渲染路径、已知差异和未证明项。窗口出现、
  编译成功、包安装成功或模拟器成功都不是产品兼容结论。

## 8. 跨层消费追踪表

任何新增共享属性都填写以下表；审查时逐行找实际代码和设备证据：

|属性/行为|定义者|传输|消费者|重建/缩放恢复点|证据|
|---|---|---|---|---|---|
|示例：内容小圆角|中央 frame config|container Bundle/JNI|Linux renderer、每个 Host Activity 的最终 Surface|Surface recreate、window resize|四角 alpha + 头显目视|

如果某个消费者栏为空，或者证据只覆盖参数值而没有覆盖最终画面/行为，该共同契约未完成。
