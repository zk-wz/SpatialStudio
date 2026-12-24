# 应用目录窗口缩放属性实施 Plan

[工作区与窗口](README.md)

按[应用目录窗口缩放设计](../../design/desktop/APP-WINDOW-RESIZE.md)实施。先沿应用配方与 APK 生成的客户端目录传递窗口属性，按真实 Wayland 应用 ID 解析。保持融合版配方的原发布版本与启动参数，不重新制包。

复用[窗口等比放大与渲染分辨率](../../design/desktop/shell/presentation.md#window-aspect-and-render-resolution)契约。Linux 先接收首个自然尺寸和后续客体尺寸事件，再将显示尺寸与渲染尺寸分开。Shared 使用原生窗等比限制与 SurfaceHolder 固定尺寸，Full 改变已提交 Surface 的呈现边界，维持原输入逆变换及实际帧认证。保留现有兼容、父子和应用目录校验。

依据为项目 BOM 6.1.9 的 PICO 窗口等比限制、Android SurfaceHolder 固定像素合同、Wayland xdg-shell 及 Wine 11.21 驱动进程名。目标设备以已有融合版正常出窗证据为基线，本轮按项目约定静态检查、Debug 构建和仅安装，交用户分别验收。

2026-11-18 交付：融合版配置已写入 APK 的客户端目录，启动指令原样保留。Shared 将屏幕宽高变化与固定 Surface 像素分离，Full 通过原已提交 Surface 更新空间大小，普通应用沿原尺寸协商。Debug、模块边界和受影响规格源码编译通过，已保留数据仅安装。游戏未启动，实际交互和像素待用户手测，见[交付记录](../../research/runtime/wine/integration.md#融合版等比缩放及固定渲染分辨率)。

2026-11-18 用户操作后的真机复验通过 Shared 外框缩放这一项。外框 1049×623 至 2282×1354，实际游戏 dma-buf 始终 960×540，Host Surface 保持 968×575。Full 和缩放后点击落点仍待验证。[实测记录](../../research/runtime/wine/integration.md#shared-space-单次外框缩放实测)。

## 默认以 1080p 启动

2026-11-18 用户观察到游戏内切换 1080p 后重开恢复小分辨率。按[启动默认值设计](../../design/desktop/APP-WINDOW-RESIZE.md#融合版默认启动分辨率)，在共享启动入口使用的融合版应用配方中把 Unity 启动宽高改为 1920×1080，沿用窗口模式。核对客户端生成的 APK 目录及原发布包版本。Debug 仅安装后，由用户从 SpatialStudio 重新打开并核对实际游戏帧。记录依据见[启动分辨率默认值](../../research/runtime/wine/integration.md#融合版-1080p-启动默认值)。

## 切换空间时承接已启动的首窗

2026-11-18 用户在 Full 遇到融合版只出现 Fatal Error。现场同时有两个使用 1920×1080 的进程，首个游戏窗口的请求在模式切换期间得到 `workspace switch in progress`，此后没有对应宿主 Surface，日志仍显示首个进程运行。第二进程仅提交错误窗。按[正式设计](../../design/desktop/APP-WINDOW-RESIZE.md#融合版默认启动分辨率)修复合成器宿主对切换窗口事件的交接，仍用原请求及代际，保持 1080p。验收目标为目标空间承接同一个游戏首窗，其实际游戏帧可见，验证边界及故障证据见[真机记录](../../research/runtime/wine/integration.md#full-切换期间融合版首窗丢失)。

## Shared 固定 Surface 的可见正文

2026-11-18 用户报告 Shared 启动融合版后图像居左上，右下出现大片透明区域。按[窗口尺寸设计](../../design/desktop/APP-WINDOW-RESIZE.md#融合版默认启动分辨率)，Shared 使用既有真实帧回调取得 Surface 中的可见正文，沿实际布局投影到窗口。指针、输入法及截图处理对应画面区域，保留 Android 固定尺寸 Surface 与原 GPU 提交路径。查验 1080p 首窗、等比拖大和实际点击，见[现场证据](../../research/runtime/wine/integration.md#shared-融合版画面缩在左上角)。

最终 Debug 构建、模块边界和规格源码编译通过，已保留数据仅安装。用户实际复验待完成。

## 侧栏显示缩放档位

依据[应用窗口显示缩放档位](../../design/desktop/APP-WINDOW-RESIZE.md#应用窗口显示缩放档位)，由 Linux 窗口尺寸状态拥有基准与档位，宿主按精确 app ID 本地保存偏好；首帧取得真实基准后恢复。Shared 复用固定 Surface 与外框 resize，Full 复用固定 GPU texture 的呈现尺寸事务；侧栏共用放大镜和四档菜单。Android [SurfaceHolder](https://developer.android.com/reference/android/view/SurfaceHolder) 支持布局与 Surface 像素分离，PICO 原生窗口 resize 与现有锁比例路径保持，参照既有贴图/融合版的呈现实现。仅静态检查、Debug 编译及保留数据安装，运行由用户手测。

交付：Shared 与 Full Linux 应用侧栏新增共用放大镜及四档菜单，按当前应用 ID 保存；已选档窗口由原固定像素路径管理，Full 多轨/穹幕沿既有布局事务调整。差异静态检查、定向 SpatialUI 样式（0错误/0警告）、Debug 组装及模块边界（318任务）通过，保留数据仅安装成功。未启动应用或运行测试，待用户按设计核对实际尺寸、渲染分辨率、指针及重开恢复。

## 侧栏菜单样式与显示倍率独立性修正

用户反馈原菜单玻璃及选项样式不统一，改用窗口侧栏原来的玻璃胶囊、64dp栏宽、48dp按钮、8dp间距、蓝白状态及圆环反馈，两空间共用，不改变功能。用户实测原实现使用放大镜后普通应用拖角变为等比且固定渲染分辨率；源码确认上一版错误地写入固定分辨率策略。按[有效设计](../../design/desktop/APP-WINDOW-RESIZE.md#应用窗口显示缩放档位)分离倍率与原分辨率策略：Shared 在显示调整事务中保留 Surface，实际拖角按倍率反算并更新 Surface；Full 调整窗口物理像素密度，原逻辑尺寸及 GPU 栅格保持，后续拖角仍按原客体约束协商。管理呈现复用现有冻结像素布局事务，原配方固定策略保持。保留 app ID 档位记忆；按用户反馈的相同操作人工复验。

交付：菜单定向SpatialUI样式0错误/0警告；独立倍率改动差异、模块边界、Debug组装318项任务通过，保留数据仅安装成功。未启动或运行测试，原反馈的普通窗先放大、再自由拖宽高、再回0%，以及两空间重开待用户复验。

## Shared 系统输出像素与 Guest 渲染预算分离

用户反馈 Shared 放大后明显比 Full 模糊且菜单玻璃毛糙；源码确认旧实现把 SurfaceHolder 固定到 Guest 渲染预算，使系统合成时拉伸低像素缓冲。Android [SurfaceHolder](https://developer.android.com/reference/android/view/SurfaceHolder) 的布局跟随机制及 [ANativeWindow](https://developer.android.com/ndk/reference/group/a-native-window) 的缓冲尺寸合同明确区分窗口物理尺寸与实际缓冲。依据[正式设计](../../design/desktop/APP-WINDOW-RESIZE.md#应用窗口显示缩放档位)，Shared 菜单使用 SDK 原生玻璃，Full 材质保持；Surface 回调提交真实输出和 Guest 预算，经 JNI 与合成器分离为物理输出及逻辑配置，GPU 树合成以同一呈现尺度绘制，输入、IME、截图、重建及父子布局读取对应坐标空间。单独输出尺寸变化只重绘不发新 configure，原 preferred scale、应用属性以及拖拽分辨率协商保持。既有 FBO 分配日志及 Surface 尺寸日志可分别核对两组尺寸，无新增校验。

交付：Rust arm64原生桥、Kotlin接口及Debug组装、318项任务/模块边界、定向SpatialUI样式0错误0警告、差异静态检查并保留数据仅安装通过。未运行真机测试；验收时核对 Shared 放大前后 Surface/FBO 输出宽高与日志 render_width/render_height、实际画面清晰度、玻璃、拖角和输入，以及原固定渲染应用。

用户明确要求 Shared 放大选项与原侧栏完全相同的透明UI：关闭SDK材质，不绘制玻璃或文字阴影，沿用48dp按钮、蓝白和圆环反馈；Full原玻璃及缩放/像素逻辑保持。定向样式0错误0警告、差异、模块边界、Debug组装318任务及仅安装通过，待用户目视复验。

## Shared 重开倍率恢复与首窗自然尺寸交接

用户报告重开后外框变大、正文未填满右下区域，手动拖拽后恢复。只读本次用户操作已有日志：19:07:16 首 Surface 1712×963，客体自然目标 1139×697，保存 +25% 后外框正文输出 1424×871，但两次 Surface 回调仍保留 1712×963 的加载期渲染预算；19:08:05 拖角才更新渲染预算。证据表明原生输出已经变大，不是 Surface 回调未触发。当前处理中：自动恢复走同一自然尺寸所有者的已协商预算，避免冻结尚未完成自然尺寸交接的加载栅格；手动放大保持真实当前预算，其他行为不变。

交付：自动恢复基于当前已协商尺寸而非加载期最后 Surface 尺寸，手动放大及其他路径保持。差异、Debug组装318任务及模块边界、保留数据仅安装成功；原故障待用户重新关闭并打开同应用复验，未启动或执行运行测试。

## Shared 固定分辨率缩放振荡

2026-12-13，依据[窗口缩放设计](../../design/desktop/APP-WINDOW-RESIZE.md#融合版默认启动分辨率)，处理放大镜和系统拖角后的持续尺寸交替。真机同窗渲染尺寸持续为 2151×1243，输出在 1796×1038 和 2003×1157 等尺寸间跳变。先在合成器对同一正文计算两种坐标，更新帧去重、JNI 和宿主消费者，再以固定预算、不同输出和有内衬的正文核对投影。单窗复验倍率切换、外框变更及松手稳定性，保留截图与 Full 的物理矩形。

## 原生应用放大镜与半尺寸档

依据[应用窗口显示缩放档位](../../design/desktop/APP-WINDOW-RESIZE.md#应用窗口显示缩放档位)和[右侧功能栏](../../design/desktop/shell/presentation.md#full-space-窗口右侧功能栏)，先共用五档菜单和窗口倍率状态，再接入 Full 现有空间密度事务及 Shared 原生外框与 [Compose 密度](https://developer.android.com/reference/kotlin/androidx/compose/ui/unit/Density)。保留 Linux 应用 ID 偏好与布局拒绝回退，原生窗口按来源恢复。静态核对各入口和释放路径，Debug 组装、模块边界及保留数据安装后手测两空间的档位、拖角、指针和重开。

