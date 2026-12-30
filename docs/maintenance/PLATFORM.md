# 平台、产品与隐私约定

[协作与维护](README.md)

总体责任见[四层架构](../design/ARCHITECTURE.md)。下文的 Shared / Full 为平台空间状态，分别对应本项目的共享空间（Spatial Window）与沉浸空间（Spatial Shell）。模块细则按[工程约定](../engineering/README.md)查找。

## 1. 项目定位

SpatialStudio 在 [PICO Space Pro](../../README.zh-CN.md#当前版本与兼容性)（Android 16 / API 36，仅 ARM64）上运行 Linux 空间应用。最低固件为 PICO OS 6.3。按[验证索引](../evidence/README.md)区分各次实验的固件，不把历史测试机型、固件和 Spatial SDK 版本混为一谈。Android/PICO 承担宿主显示、输入和生命周期。Linux 运行底座（Spatial Runtime）承载 Arch Linux ARM，窗口经空间图形系统（Spatial Graphics）分别呈现在独立容器或沉浸场景中。空间交互系统（Spatial Interaction）对接输入，基础服务（Spatial Services）和空间能力底座（PICO Spatial SDK）共同支撑应用生态（Application Ecosystem）。

默认技术基线：

- `SpatialStudio/` 是唯一 Android/PICO Gradle 根工程。APK 版本以[项目清单](../../versions/manifest.json)为准，Spatial SDK BOM 与[版本目录](../../SpatialStudio/gradle/libs.versions.toml)保持一致。
- 单APK，使用 [Spatial Runtime](../design/platform/runtime/README.md) 作为唯一 Linux 运行时；基础rootfs永久固定为versions/manifest.json中的Arch Linux ARM AArch64 20260815及其原始摘要。APK仅携带国内镜像和补丁成品下载清单；设备只对补丁下载字节比较 APK 固定摘要，应用合集与分卷核对服务随直链返回的 SHA-256，其他资源按[制品规则](../guides/ARTIFACT-VALIDATION.md)处理。
- Smithay/Wayland 为显示主线，X11 仅通过按需 rootless Xwayland 兼容。
- Guest Vulkan 使用 Turnip/KGSL，OpenGL 使用 Zink→Turnip；Host 使用 Android vendor GPU 输出 PICO Surface。
- 默认 Linux buffer 为 1920×1080；主窗口开启毛玻璃，Linux 内容窗口关闭。
- Android Studio、PICO Spatial Editor/Emulator 均为可选工具，不作为命令行构建、CI 或真机 Gate 的硬依赖。

| 术语 | 含义 |
|---|---|
| Host / 宿主 | Android/PICO 一侧 |
| Guest / 客体 | SRT 中的 Arch Linux ARM 及应用 |
| Gate | 特定结论必须满足的验证条件 |
| Smoke | 发现基础故障的快速检查 |
| Probe / 探针 | 回答特定技术问题的诊断工具 |

## 5. 架构与产品约定

### 5.1 模块与窗口模型

- 保持 `app-shell`、`spatial-window-host`、`runtime-supervisor/rootfs-manager`、`app-catalog/package-manager`、`wayland-core/window-model`、`buffer-bridge/host-renderer`、`input-bridge`、`xwayland-bridge`、`diagnostics` 的责任分离。
- 模块间使用版本化接口和稳定 ID，不用全局单例、裸地址、PICO 临时 container ID 或日志解析代替正式状态/IPC。
- 单 SRT session、单 Smithay 承载多个 guest process/toplevel，不为每个空间窗口重复 Linux 会话。
- 首次安装前创建自定义普通用户（唯一 UID 1000），Guest passwd/group/shadow 为唯一权威源，Host 会话共享身份快照，持久 home 树绑定 `/home`；不保存明文密码或固定默认密码，受管包安装与普通用户交互提权分离。见[Guest 用户身份](../design/platform/GUEST-IDENTITY.md)。
- `xdg_toplevel` 映射空间窗口；popup/subsurface 留在父容器合成，parent/dialog 使用统一 `ToplevelModel`。
- 跨 Activity、PICO container、Surface generation、Wayland object 和 GPU buffer 的操作处理异步、乱序、重复回调与幂等关闭。
- 非 launcher 窗口使用中央透明 frame 和内容小圆角，尊重自然尺寸、固定窗口、自由 resize 和媒体比例。
- Full 小组件贴面只以用户摆放的内置道具为目标；桌子和黑板自身可在彩透下接触识别到的真实地面和墙面，在 PICO 三维场景中接触可查询网格，在环境贴图中悬浮。只记最终摆位，不把扫描或环境几何写入世界存档。窗口间吸附及管理布局仍由原路径负责，详见[物品摆位](../design/desktop/objects/placement.md#6-位姿吸附与再次找回)。
- 新增共享窗口字段或独立 Surface 路径时，覆盖定义者、传输、每个消费者、resize/recreate 恢复及实际像素/头显证据，不能只验证 Bundle/JNI 传参。
- 正确性、清晰度、输入和稳定体验优先于性能优化。不默认引入完整 desktop/systemd/Xorg；依赖须说明用户价值、体积、常驻开销、许可证和回退。

### 5.2 GPU 与性能

- Guest/Host渲染与空间输出保持GPU主路径；DRM/MSM render node已被目标真机SELinux拒绝，不作为主路线，目标固件L2 dma-buf导入不可用的事实见[GPU 导入真机证据](../evidence/baseline/gpu.md)。当前源码的L1导入含CPU mmap/纹理上传，之后GPU合成与输出；L1名称不能作为GPU-only或零拷贝证据，机制核对见[桌面审计](../evidence/desktop/usability.md#空间桌面可用性反馈与重构审计)。
- BufferBridge按实际报告L2 dma-buf、L1导入/上传或L0 `wl_shm`，记录format/modifier/fence/fallback reason；GPU readback/CPU上传不能标成零拷贝，软件renderer仅用于诊断/安全模式，不能通过GPU Gate。新冻结缩略图从现有合成结果一次GPU降采样，不再读回全分辨率像素或重走Guest上传。
- Mesa 源码只通过 `upstream/patches/mesa/` 修改，禁止在构建脚本中 sed 源码。ICD/EGL JSON 与 `$ORIGIN` RUNPATH 调整属于 reshape；驱动负载变化时同步[供给版本与标记](../engineering/runtime/PROVISION.md#gpu-供给)，构建并仅安装后将受影响真机回归交用户手动执行，当前会话明确授权 Agent 测试时才自行回归，流程见 [upstream/AGENTS.md](../../upstream/AGENTS.md)。
- 性能测试包含其它 PICO 窗口和高质量虚拟环境共存。动态降分辨率/帧率须可观测、平滑并有真机体验依据；静止、遮挡和后台窗口按 damage、frame callback 与 PICO 生命周期节流。

### 5.3 Linux 应用返回约定

Wayland 没有输入是否被处理的回执。Host 不根据超时、窗口标题、工具包或画面变化猜测应用处理结果；历史为空时没有可见变化，也不能据此关闭窗口。

- Shared Space 与 Full Space 对 Linux 窗口使用相同输入。鼠标后退和前进按标准 evdev `BTN_SIDE` 与 `BTN_EXTRA` 原样投递给指针目标，手柄 B、Android 平台返回和 Full Space 的窗口底栏返回发送一次标准 Linux Browser Back 键。应用自行决定事件含义，独立关闭按钮执行窗口关闭。
- 在 PICO Space Pro 上，同一次输入产生的 `KEYCODE_BACK` 和 Android 平台 Back 在整个进程去重。实体鼠标以指针按键事件为准，Android 从鼠标侧键合成的系统返回副本由 Host 消费。未知鼠标按钮不能伪装成左键。

### 5.4 应用中心

- 每个上架入口的名称、图标、翻译和行为属性集中在应用配方，专属 Guest 适配写在同一配方。上架与更新按[应用属性协作说明](../../AppCenterServer/apps/APP-ATTRIBUTES.md)填写。有效设计、指南和 Agent 指令直接写适用范围、配置位置、操作及验收，不用迁移回顾解释当前规则。

- 文件浏览由APK内置共享组件提供，截图保存、播放器选片/字幕及独立文件管理器共用浅色工具栏风格和授权路径；系统应用通过依附调用方的SDK空间子窗调用，不另开Guest文件管理器。内置文件管理器为默认目录入口，Thunar仅保留可选下载，不再预装；已有安装与用户明确关联保留。
- Shared 主窗口包含首页、应用中心、窗口管理和设置；高级说明由「设置 → 关于 → 高级」进入。仅两种空间的应用中心列表顶部提供「检查更新」按钮，Debug 和正式版均冷却 30 秒，期间按钮置灰且不可点击、不显示倒计时，到期自动恢复。目录变化时，同一次条件请求取得完整目录，客户端核对正文摘要，用户确认后应用。 默认安装直接消费 APK 或已应用 OTA 目录的 GitCode 直链；仅 Debug 编译配置 appcenter.debug_packages 标记的合集可走 USB，检查及恢复 OTA 时保留标记合集的本地入口和版本，其余使用公开目录。详见[应用中心目录 OTA](../design/platform/APP-CENTER-OTA.md)。
- 小组件、空间物体和「空间组件」页只属 Full。导航球右侧默认第一页为应用快捷启动，第二页用带名称的矢量图标放置小组件；已保存的便签从便签本展开后的左侧历史面板找回，下方一行放置空间物体。空间物体可拖动和支撑物品，不弹业务面板。左栏及应用中心不重复提供入口；桌面物品和便签不注册为 Guest 应用。Shared 不注册物品窗口或维护其专属状态，不得清除 Full 仍用的便签、剪贴板历史、时钟状态、声环偏好或世界存档。环绕编辑器不在当前范围。
- Full 普通「环境」页管理环境存档、场景选择、环境物体、小组件和透视窗口；环境物体及小组件以独立三维资产渲染预览图呈现内置项并共用导航放置行为，仅环境物体支持 GLB、USDZ、STL 单文件导入及目录删除，保留历史引用。导航球右侧「空间组件」的道具行只负责放置；已放置物体在本体正上方的玻璃工具里旋转、锁定及移除，不设实例列表。旧存档、引用模型及空间内实例操作保留。环境课程的长方体练习只在教学面板放置步骤提供。
- Vim、GCC、SSH、Make 等终端命令由 rootfs/guest-base 提供，用户在终端管理，不建立应用中心下载、展示、分类、图标或禁用打开规则。
- “全部”汇总所有官方可下载入口及显式注册的内置应用（含SpatialStudio播放器）；分类依据精确 desktopId 和真实包身份。内置终端归开发，在首页可打开，并列于“全部”末尾。
- 未收录的有效本地 desktop entry 只归“其他应用”，按实际入口启动，不借用同包其它入口的分类或审核；来源不按名称、安装方式或是否预装推断，目录离线时保持 APK 收录身份。
- APK可通过localLaunchers显式注册仅打开的本地入口，包含精确desktopId、本地化名称/简介、版本和分类，不包含argv、安装源或包事务。只有实际有效且无包所有权的本地desktop才授予OPEN，仍按标准Guest入口启动；文件缺失时保留不可用卡片，不提供安装或卸载，也不转授verified。注册项进入全部及指定分类，未注册本地入口仍归其他应用。游戏使用标准Game类别，界面显示“游戏”。
- 可下载应用的最低通用环境/组件版本由APK按应用硬编码，可缺省；缺省不设该项限制，已声明项只比较当前版本是否大于或等于最低要求。低于要求时引导现有补丁/扩展包安装，成功后重新检测并自动继续原应用安装；没有满足要求的升级路径时提示前往PICO商城安装最新版SpatialStudio，不要求更新服务目录。融合版当前最低Wine设计值为261112-3，不随APK补丁目标自动抬升。此规则已实施，Debug交付与运行验证分别记录，见[正式设计](../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md)与[实施Plan](../plans/distribution/APP-CENTER-INSTALL-REQUIREMENTS-PLAN.md)；前置属性不授予审核或下载信任。
- imv 允许中心直接打开并保留文件关联；中心打开策略与文件/窗口身份独立配置。列表优先文件管理器和主浏览器，低频社交与远程工具靠后；文件选择对话框不单独建立应用卡片。
- 应用中心只提供普通卸载，使用固定包服务的标准删除事务；不提供清除应用数据、卸载并清除数据或重置入口，不增加用户数据删除脚本，不对卸载后数据是否残留作产品承诺。

## 6. 日志、安全与隐私

- Kotlin、Rust、SRT supervisor、guest launcher 和 Mesa/GPU 使用统一日志 schema、session/window/launch/process ID 与错误码。
- Release 提供 Logcat 摘要、私有 rolling JSONL 和脱敏导出，设置容量与速率上限。`StructuredLog` 统一门控：Debug 放行 DEBUG，Release 放行 INFO 及以上，业务代码不散落 `BuildConfig.DEBUG` 守卫。
- 真机 `persist.log.tag=I`，DEBUG 事件只在 JSONL 可见；logcat 断言只用 INFO+。
- 禁止记录密码、私钥/token、按键正文、IME 正文、剪贴板正文、文件正文和不必要的完整私有路径。
- SSH 调研优先临时 key，不保存密码；结束后停止 sshd，移除 ADB forward 与本地 known-host/askpass 临时文件。
- `.desktop Exec` 结构化解析为 argv，不将未知字符串交给 `sh -c`。
- Release 不默认暴露 SSH/VNC/X11 TCP/调试 Activity；IPC 校验 peer UID、长度、FD 和协议版本。
