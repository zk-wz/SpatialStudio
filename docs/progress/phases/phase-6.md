# Phase 6：可用 Linux 应用功能底座

> 更新：2026-11-15；TODO 格式版本：1
> 阶段状态：进行中

## 目标与边界

先保证现有共享 Wayland 会话、启动、输入、音频、文件和正常关闭可实际使用。SpatialStudio管理页提供应用中心子模块（Phase 6.1）、窗口管理及精简设置；启动忙碌、APK静态图标和整体界面三档/首窗上限维持统一契约。包来源与应用审核分别交给 Phase 6.1/6.3。

[维护格式](../todo-format.md)；[总路线图](../roadmap.md)。状态只在本文件维护。

## TODO List

- [x] `P6-001` 内置 foot/字体与离线基础资产
  - 状态：已完成
  - 优先级：P0
  - 依赖：P5-004
  - 验收：APK 自带 foot/字体，基础 rootfs+overlay READY，开终端无需联网安装。
  - 进展：2026-10-27｜安装READY前及旧环境会话启动已补标准Fontconfig规则迁移；143项模块测试、Debug保留数据升级及34条规则、九组实际等宽、VS Code终端画面通过。新rootfs安装由单测覆盖，头显及全字符范围未覆盖。
  - 证据：[字体规则初始化与升级](../../research/device-validation-phase6.md#vs-code-集成终端字体诊断)；[初始字体扩展](../../research/device-validation-phase6.md#扩展初始中文与符号字体供给)；[Emoji自动供给](../../research/device-validation-phase6.md#共享emoji字体自动供给与复验)

- [x] `P6-002` 统一结构化 launcher 和共享环境
  - 状态：已完成
  - 优先级：P0
  - 依赖：P6-001
  - 验收：普通 GUI/终端走单 session 与统一干净 Wayland/GPU/音频环境，不为每个窗口重复 PRoot。
  - 进展：2026-10-03｜结构化 launcher 和共享环境通过基线验证；Mousepad profile 已接入，多应用注册在 P6.1-002 验收。
  - 证据：[真机验证索引](../../research/device-validation.md)

- [ ] `P6-003` 当前版本正常关闭与文档保存
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-002
  - 验收：编辑器/办公应用可保存、不保存、取消关闭、取消文件选择与正常退出，等待用户期间不触发强制退出；系统X路径按真机证据明确拦截或重新承载边界；强制退出无保存残窗且真实退出可观测，首次重启成功；PICO/guest乱序回调不丢文档或误杀共享client。
  - 进展：2026-10-17｜既有Mousepad与Writer保存/取消关闭证据保持；新增QQ关闭后透明容器问题，已确认公共解除映射缺口，具体提交与修复复验待补。
  - 证据：[关闭与保存诊断](../../research/device-validation-phase6.md#容器关闭与未保存文档)；[QQ关闭诊断](../../research/device-validation-phase6.md#qq关闭后的透明窗口诊断)

- [x] `P6-004` 中文 IME 与键鼠组合输入
  - 状态：已完成
  - 优先级：P0
  - 依赖：P6-002
  - 验收：代表性编辑器/终端完成中文输入、候选选择、快捷键、拖动、滚轮、失焦释放；记录不支持 text-input 的回退。
  - 进展：2026-10-06｜统一Android IME组合/选区/extracted反馈、稳定连接及跨层光标锚点已装Debug；337项JVM、主机Rust、窗口契约及真实连接16项通过，无清数据，用户确认Writer候选恢复可见。管理员按当前实现与已确认范围决定完成本条阶段任务；系统PicoIME不变，完整共享回归与popup归P6-011，未覆盖的候选选择/切窗/缩放/密码与拖放专项保留验证范围，不补记通过。
  - 证据：[真机验证索引](../../research/device-validation.md)

- [ ] `P6-005` 剪贴板与文件访问
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002
  - 验收：文本剪贴板不记录正文；Linux固定入口访问APK实际有权访问的本机目录，系统授权/拒绝/撤销可见，双向读写/复制/重命名/删除、软链接和会话重启通过；不提升Android权限，受限及只读目录保持实际边界。
  - 进展：2026-10-06｜已有共享目录双向读写/授权/软链接/重启证据保留；新报告的复制文件后多窗口ANR由焦点回调coerceToText无界读URI触发，已改为仅inline文字、64KiB UTF-8及复制前限长。354项JVM、6项真机ClipData契约及基础smoke17.8秒通过，无清数据；原文件复制后的实体点击待用户复验，文件管理器头显/外接卷/Release开放。
  - 进展：2026-12-10｜Linux 复制不写系统剪贴板，补公共 Guest→Android 复制事件桥，保留既有反向入口、原始格式及敏感源约束；运行待手测。[实施 Plan](../GUEST-CLIPBOARD-PLAN.md)
  - 证据：[Phase 6 真机验证](../../research/device-validation-phase6.md)

- [ ] `P6-006` 通用音频可用
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002
  - 验收：共享 Pulse→Android 音频跨 session 收敛，播放器/浏览器出声，用户确认实听与基础同步。
  - 进展：2026-10-03｜PCM→Android 自动 Gate 通过；头显实听未证。
  - 证据：[真机验证索引](../../research/device-validation.md)

- [ ] `P6-007` 内容窗口的统一正确性
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-002
  - 验收：自然尺寸/固定对话框/resize/输入逆变换/中央透明 frame 与小圆角覆盖全部消费者和 Surface 重建；真实窗口首个空提交后显示无文字旋转占位，真实首帧后同窗切换，覆盖失败关闭、父子关系与重建。
  - 进展：2026-10-30｜共享Activated及既有66项证据保留；新增共享Gecko上下文使原插件/设置首映前归父，独立主窗隔离用例通过；旋转占位/圆角及Thunar证据保留，原实体缩放、操作卡顿、最小平面裁剪及头显/Release开放。
  - 证据：[圆角抗锯齿](../../research/device-validation-phase6.md#linux内容圆角抗锯齿)、[旋转占位验证](../../research/device-validation-phase6.md#linux窗口旋转占位与首帧切换)、[Thunar尺寸观察](../../research/device-validation-phase6.md#thunar窗口宽高反复变化)、[共享激活与辅助窗](../../research/device-validation-phase6.md#zotero辅助窗口归属复查)

- [ ] `P6-008` 通用 GPU 等待与呈现改善
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-007
  - 验收：定位 Guest submit/fence 和 Host wait/upload/swap；相同场景比较，办公共存 1440p60 不靠临时播放器参数通过；GPU故障隔离必须以实际应用故障后系统空间栈保持为证，进程提前退出或短时DropBox不变不能单独通过。
  - 进展：2026-10-18｜实际Blender入口证明用户态早停不能阻止GMU抢占故障与平台全局恢复；实验源码、制品、配置及运行器环境过滤已全部撤销，SpatialStudio不再设计GPU进度看门狗或按判断关闭Guest应用。按应用GPU故障隔离等待Turnip/KGSL/固件或PICO平台能力，性能Gate仍独立开放。
  - 证据：[应用中心下架与普通路径恢复](../../research/device-validation-phase6.md#blender应用中心下架与普通运行路径恢复)；[构建与故障记录](../../../AppCenterServer/docs/blender-validation.md)

- [ ] `P6-009` Host 媒体能力的发布边界
  - 状态：进行中
  - 优先级：P2
  - 依赖：P6-006
  - 验收：Debug libmpv 与 Release MediaPlayer 分开验证，真实帧、字幕、比例、重建、音轨和软硬解回退明确。
  - 进展：2026-10-27｜内置播放器新增标准Linux文件关联及实际Host启动桥，Debug保留数据部署；Thunar与home/共享视频实帧、350项JVM及37项原生检查通过。既有4K60软硬解证据保留，完整媒体矩阵、Release与佩戴长稳未证。
  - 证据：[Linux文件关联](../../research/device-validation-phase6.md#内置播放器的linux文件关联)；[4K60对照](../../research/device-validation-phase6.md#spatialstudio播放器4k60软硬解对照与默认内置)、[最新复测](../../research/device-validation-phase6.md#最新r9与host播放器4k60软硬解复测)

- [ ] `P6-010` 复现基准使用准确资产
  - 状态：进行中
  - 优先级：P2
  - 依赖：P6-001
  - 验收：可移植基准匹配冻结 manifest 和所选 APK，QEMU 数据不当成真机性能结论。
  - 进展：2026-10-05｜本地GUI默认优先Wayland，用户对照确认点击/跨窗/拖拽正常；主机配置及三后端foot smoke通过。冻结 overlay exact Gate 与完整人工图形确认仍待补，宿主软件渲染不作为真机性能证据。
  - 证据：[宿主输入对照](../../research/development-environment.md#本地-gui-输入验证)、[真机验证索引](../../research/device-validation.md)

- [ ] `P6-011` 最新 Debug 真机基础回归
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-002
  - 验收：最新Debug执行只读APK/ABI及离线环境检查；窗口/GPU仅按当前改动执行最小专项并记录实际证据，取消批量开窗矩阵。
  - 进展：2026-10-30｜按用户要求移除smoke批量图形/开闭循环，全部模式只读且不启动应用；11项主机契约及真机12项只读检查通过、6.8秒，旧整套矩阵已停止；现有专项证据保留，未测行为及头显体验不补记通过。
  - 证据：[限流修复与共享回归](../../research/device-validation-phase6.md#foot终端提交限流导致退出)；[Phase 6 真机验证](../../research/device-validation-phase6.md)

- [ ] `P6-012` 空间窗口应用名称识别
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-007
  - 验收：应用中心、自装 desktop、终端派生及无 desktop 窗口使用通用身份解析；不同 Task 名称独立，晚到 app_id/连续标题更新、resize/重建/恢复/关闭通过；PICO导航栏头显显示及Release交接闭合。
  - 进展：2026-10-05｜统一命名与Task label绑定已实现；253项JVM、2项Rust、18项真机专项与最终APK完整56项通过，无清数据。最终导航栏目视、最小化、媒体命名与Release开放。
  - 证据：[Phase 6 真机验证](../../research/device-validation-phase6.md)

- [ ] `P6-013` 整体界面缩放与首窗尺寸上限
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002、P6-007
  - 验收：大150%/中125%/小100%整体缩放文字、图标、按钮及侧栏，旧值兼容与偏好保留；统一Wayland逻辑/物理坐标、高清buffer、popup/parent/IME与输入逆变换一致；普通应用首窗外沿上限小880×600dp、中1100×750dp、大1320×900dp，使用实际Spatial density、先等比放大外沿再扣除固定透明frame，管理主窗口默认880×600dp、可调范围780×480～1920×1080dp，普通Linux应用之后可手动放大，保留client min/max及固定窗口；保存确认后立即重启，取消保留窗口、确认关闭全部Linux/媒体窗口并重开主界面，设置写入/维护忙/重复请求边界可靠；主机、Debug实际像素与头显验证闭合。
  - 进展：2026-10-07｜首窗外沿上限小880×600dp、中1100×750dp、大1320×900dp已装Debug；447项JVM、63项window-model及模块边界通过，foot三档实际尺寸和3000×2000手动resize/重建/显示/像素通过，偏好恢复中档。通用输出初始化、首绑密度/Qt GPU及popup专项证据保留；完整矩阵51/54，EGL中心像素与关闭收敛三项失败。换签后rootfs/overlay、GPU与GIMP恢复；当前1.0.6安装包补查GIMP中档正式启动及150%独立进程，外沿宽1099.5/1320dp，欢迎页像素通过；管理员确认当前比例正常；头显三档/远近、fence超时/闪屏及Release仍开放。
  - 证据：[Phase 6 真机验证](../../research/device-validation-phase6.md)

- [x] `P6-014` 简化测试集与统一上传
  - 状态：已完成
  - 优先级：P1
  - 依赖：P6-001
  - 验收：Git直接保存分类小文件及大文件直连；初始化删除旧生成目录后复制下载；Debug设备和本地模拟器支持整体替换、按名称补缺及指定路径替换，补缺保留同名和目标独有文件；旧归档维护机制及操作说明全部替换，主机/两端复制验证通过。
  - 进展：2026-10-17｜原有三模式及两端复制证据保持；新增3个CC0模型与内嵌贴图的Blender工程，主机导入保存重开通过，真机12个新增素材文件逐项SHA-256一致；不重建旧生成目录、不改APK或应用审核。
  - 证据：[测试集上传验证](../../research/device-validation-phase6.md#测试集上传验证)

- [ ] `P6-015` 管理页多语言与Guest跟随系统语言
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002
  - 验收：首页/应用中心/窗口管理/下载更新/设置提供中文与英文资源和可扩展翻译入口；设置语言持久保存并即时切换，可恢复跟随系统，所有zh脚本/地区缺省中文，其余英文；Linux GUI/终端独立使用系统语言，UTF-8与子进程继承可观测；主机、Debug及头显/Release范围分别闭合。
  - 进展：2026-10-07｜语言偏好、Android资源与目录翻译已接入；英文搜索占位缩短为Search。主机、附着Compose实际导航/页面/中英切换/偏好重启与Guest系统中文隔离通过，最终Debug基础smoke17.4秒通过，无清数据。系统实际切为英文/繁体、应用自身语言包、头显排版与Release开放；临时语言验证入口已删除。
  - 证据：[语言验证](../../research/device-validation-phase6.md#管理页语言与guest系统语言)

- [x] `P6-016` Linux软键盘入口设置
  - 状态：已完成
  - 优先级：P1
  - 依赖：P6-004
  - 验收：常规设置可显示或隐藏点击Linux应用时的软键盘入口，偏好持久保存并即时应用至现有及重建窗口；关闭仍保留中文组合/提交连接和物理键盘中文候选，重复点击不重建连接或清组合；主机、Debug真机与头显分别记录。
  - 进展：2026-10-07｜设置说明缩短为一句，按钮改为显示/隐藏虚拟键盘入口，缺省及非法类型回退隐藏、已有选择保留；偏好及即时窗口策略已实现；370项Debug JVM及模块边界通过，真实Android输入连接19项通过；真实终端开关即时生效、编辑焦点保留及Activity重建恢复通过，最终基础smoke17.5秒通过，无清数据；用户头显确认键盘图标不出现且中文候选正常，并测试采纳简短文案及默认隐藏，本条完成；完整矩阵39/46、GPU供给相关7项失败，候选选择/切窗/缩放扩展及Release独立待验。
  - 证据：[软键盘入口设置](../../research/device-validation-phase6.md#linux软键盘入口设置)；[全功能模式独立调研及P6-028产品接入](../../research/device-validation-phase6.md#系统全功能键盘接入与静默检查)独立维护，不扩大本条既有验收范围。

- [ ] `P6-017` 共享图像解码的真实隔离与陷阱语义
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-002
  - 验收：明确宿主能力和隔离合同；原始过滤器在PRoot内保持拒绝或终止语义，不吞掉客户端陷阱；共享解码后端限制文件及元数据、网络/IPC、信号和继承FD，保留封印及接收检查；验证现有PNG/SVG合同及支持范围内正常入口实际行为；原namespace及超出格式合同标受限并停止，不强制应用启动，不增加PRoot会话。
  - 进展：2026-10-26｜共享PNG补齐有界Exif方向/sRGB元数据、正式Binder状态及32项拒绝缓存；最终Debug主机检查、33项真机保护/像素Gate及根目录原场景通过；其它格式及原namespace仍受限。
  - 证据：[公共隔离证据](../../research/device-validation-phase6.md#公共图像隔离实现与验证)；[共享PNG修复](../../research/device-validation-phase6.md#共享png拒绝缓存与元数据支持修复)

- [ ] `P6-018` 系统关闭后恢复窗口的空间位置
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-003
  - 验收：核实Shared Space当前UID支持的位姿读取与恢复接口；在支持范围内恢复关闭前空间位置、尺寸及原文档，保存确认继续有效，旧回调不覆盖新端点；不能恢复时明确宿主边界，不伪造完成。
  - 进展：2026-10-09｜确认恢复仅保存身份、尺寸和父关系；冻结SDK及目标设备没有普通UID可用的绝对位姿读写接口，标受限并停止本范围兼容，不伪造位置协议。
  - 证据：[空间恢复诊断](../../research/device-validation-phase6.md#系统关闭后恢复窗口的空间位置)

- [ ] `P6-019` Host-backed Linux标准硬解适配的可行性与最小链路
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002、P6-009
  - 验收：核对固定官方包真实标准接口及合法设备/帧内存条件；单一Host到Guest探针取得真实帧、同步与性能证据，选择一条标准接口或明确具体受限条件，不用原生播放器成绩替代Guest验收。
  - 进展：2026-10-11｜标准FFmpeg硬解/FD恢复与GPU证据保持；原版Chromium的DRM/EGL前置受限；r9专用源码后端已完成真实硬解，通用设备、跨进程FD及其它消费栈仍开放。
  - 证据：[标准硬解规划](../../research/linux-standard-video-decode-plan.md)；[标准消费者与GPU证据](../../research/device-validation-phase6.md#普通libc调用与ffmpeg标准后端硬解)；[初始stateful与SharedImage](../../research/device-validation-phase6.md#初始stateful硬解与sharedimage边界)；[同FD恢复](../../research/device-validation-phase6.md#同fd播放恢复与标准控制查询)；[FD替换](../../research/device-validation-phase6.md#媒体fd替换与活动会话保留)；[原版Chromium实测](../../research/device-validation-phase6.md#原版chromium硬解实测与链接边界)

- [ ] `P6-020` 内置播放器Spatial UI与媒体设置
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-009
  - 验收：文件选择与更多共用固定360×400dp深色浮窗，右侧外凸24dp且下沿避让底栏，缩放不改尺寸与距离；默认隐藏点文件；底栏自身仅上方圆角且整体按主窗口小圆角裁切，无源常驻、播放渐隐及点击切换，绝对进度条越界及空白起拖正确；三页设置含倍速/渲染质量/解码、默认同名字幕/同目录下拉/长名悬停/其它目录、音轨/偏移；最终Debug真实播放与重建及头显体验通过。
  - 进展：2026-11-18｜Full选文件后本体不可选已修订公共模态选中路径；Debug及规格源码编译、模块边界通过，已保留数据仅安装，原故障和头显体验待用户复验。
  - 证据：[Full模态本体选中修订](../../research/device-validation-phase6.md#full模态附件本体选中修订)；[控制与解码验证](../../research/device-validation-phase6.md#播放器spatial-ui与绝对定位进度条)；[固定深色浮窗](../../research/device-validation-phase6.md#播放器固定深色浮窗与初始控制栏)；[底栏边界裁切](../../research/device-validation-phase6.md#播放器底栏继承主窗口小圆角裁切)

- [ ] `P6-021` 当前窗口截图编辑、图片剪贴板与空间贴图
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-004、P6-005
  - 验收：按路线图完成当前窗框选/编辑/剪贴板、贴图和可配快捷键；空间保存可选路径文件名且高于控制栏，取消保留稿；最终Debug真机与头显体验通过。
  - 进展：2026-11-18｜用户复验拖框后 F3 仍需补点，贴图偏后。已修订截图原生键盘和贴图接缝，Debug 与静态通过并仅安装，原操作待复验。见[Full Plan](../FULL-SCREENSHOT-PLAN.md)。
  - 证据：[框选后F3与接缝](../../research/device-validation-phase6.md#full框选后f3与贴图接缝修订)、[截图关闭恢复焦点](../../research/device-validation-phase6.md#full关闭截图后恢复源窗焦点)、[全局F3修订](../../research/device-validation-phase6.md#full空白点击后f3与截图稿全局路由修订)、[框选后本体选中](../../research/device-validation-phase6.md#full截图框选后本体选中修订)、[普通新窗朝向](../../research/device-validation-phase6.md#full右侧截图贴图普通新窗朝向修订)、[右侧位置交付](../../research/device-validation-phase6.md#full截图贴图源窗右侧初始位置静态交付)、[置顶与提示修订](../../research/device-validation-phase6.md#full贴图默认置顶与复制提示修订)、[Full静态交付](../../research/device-validation-phase6.md#full截图与独立贴图静态交付)、[截图编辑与空间贴图](../../research/device-validation-phase6.md#原窗截图编辑与独立空间贴图)、[主页面排除与独立浮层](../../research/device-validation-phase6.md#主页面排除截图与选区下方独立工具浮层)、[灰色反馈与快速复制](../../research/device-validation-phase6.md#截图模式灰色反馈双击复制与贴图缩放上限)、[浮层定位与命中](../../research/device-validation-phase6.md#截图浮层左端锚定与精确拖拽命中)、[尺寸浮层](../../research/device-validation-phase6.md#截图尺寸提示覆盖吸附拖拽与编辑)、[提示与原位输入](../../research/device-validation-phase6.md#截图提示气泡层级越界与画面内文字输入)、[空间保存与启动回归](../../research/device-validation-phase6.md#截图导出响应与空间另存为)、[共享保存组件](../../research/device-validation-phase6.md#共享文件管理组件与默认文件管理器)、[工具栏尺寸](../../research/device-validation-phase6.md#截图工具栏适度缩小)、[缩小与提示上移](../../research/device-validation-phase6.md#截图工具栏再次缩小与尺寸提示上移)


- [ ] `P6-022` 蓝牙触控板滚动正确转发
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-004
  - 验收：真机两指上下滚动不成为左键拖动，方向与目标正确；移除诊断监听后流畅性通过用户体验，单击、按住拖动和鼠标滚轮保持正常；设置输入页可调整触控板速度10%～200%、步长10%，保存后运行窗口立即生效，重启保留。
  - 进展：2026-10-26｜用户确认无监听版本滑动问题已解决；输入设置已加入减慢/加快/恢复默认及持久化即时倍率，184项JVM与Debug构建通过；最终Debug保留数据安装，真机设置与运行窗口均读取100%；外部导航需用户打开输入页，页面按钮及非默认倍率/滚动待验证，点击/拖动扩展保持开放。
  - 证据：[触控板诊断](../../research/device-validation-phase6.md#蓝牙触控板滚动诊断)

- [x] `P6-023` PRoot statx内核结果与目录FD语义
  - 状态：已完成
  - 优先级：P1
  - 依赖：P6-002
  - 验收：保留原生错误和真实字段，正确处理目录/当前目录空路径及虚拟身份、软硬链接；主机保护回归和最终Debug真机契约通过，应用程序保持原样。
  - 进展：2026-10-27｜PRoot补丁9已同签部署，61项主机及16项ARM契约通过，原4项失败消失；Tabby扫描延迟和宿主设备权限独立开放。
  - 证据：[共享statx修复](../../research/device-validation-phase6.md#proot-statx结果保留与重复路径查询修复)

- [x] `P6-024` PRoot目录FD祖先路径错误恢复
  - 状态：已完成
  - 优先级：P1
  - 依赖：P6-023
  - 验收：完整翻译因祖先路径错误阻止合法目录FD操作时，按真实内核语义恢复受控单叶项调用；符号链接、绑定与保护检查正确，最终Debug真机失败消失；原应用及用户数据保持，性能问题独立记录。
  - 进展：2026-10-27｜最终Debug仅恢复因祖先路径误判而失败的受控FD调用；59项主机、15项真机及原应用摘要通过，旧失败消失。通用快路径撤回，原扫描仍20.4秒，卡顿与审核独立开放。
  - 证据：[目录FD修复与验证](../../research/device-validation-phase6.md#proot目录fd单叶项原生打开)

- [x] `P6-025` PRoot退出对象回收热路径
  - 状态：已完成
  - 优先级：P1
  - 依赖：P6-024
  - 验收：没有退出对象时跳过全表扫描，保留安全点回收、析构重入和Guest ptrace通知；主机保护与生命周期回归、最终Debug真机通过，原应用不变；原卡顿独立判断。
  - 进展：2026-10-27｜补丁11已同签部署，主机三种模式各50项及最终ARM50项生命周期、完整主机保护回归通过；原应用摘要不变。无其它udevadm时原扫描仍22.16秒，卡顿未解决，按I05继续跟踪。
  - 证据：[逐进程计数与回收优化](../../research/device-validation-phase6.md#proot逐进程计数与退出对象回收优化)

- [ ] `P6-026` PRoot高频停点与调度成本
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-025
  - 验收：以真机分层计数定位原查询成本，实现不改应用包、不伪造原生结果或绕过保护的共享修复；覆盖受影响契约及原操作，不以局部提速代替完整修复。
  - 进展：2026-10-27｜原查询约54.2万停点，现追到全设备枚举逐段解析路径、父设备与uevent；125155次查询涉及11211个目标，92%停点来自打开/查询/关闭。一次按钮对应的扫描轮数待实测，正式修复与原卡顿开放。
  - 证据：[设备枚举调用数量来源](../../research/device-validation-phase6.md#设备枚举调用数量来源)

- [x] `P6-027` 启动恢复不清理当前进程新建会话
  - 状态：已完成
  - 优先级：P1
  - 依赖：P6-002
  - 验收：首次启动前完成旧状态恢复；迟到与重复回调不改变已拥有的新会话、控制socket或进程，默认环境准备及正常应用入口真机通过。
  - 进展：2026-10-27｜恢复已改为actor内首次启动前执行且每进程一次；90项JVM通过，最终正常Debug准备成功、原Tabby入口通过，两次迟到回调保持同一进程/socket/RUNNING，rootfs/home及应用摘要不变。
  - 证据：[启动恢复竞态](../../research/device-validation-phase6.md#启动恢复误清理新建会话)

- [ ] `P6-028` 系统全功能键盘与静默可用性检查
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-004、P6-016
  - 验收：设置静默核对选中且启用的IME，允许请求全功能键盘，真实能力由当前输入连接成功投递的按下/释放配对核验；Shared Linux按统一输入设计§1.1同时保留光标直接入口与工具栏键盘按钮，Host播放器保持侧栏入口；Shared光标按钮只负责打开，真实连接且IME展开后移除按钮及点击区、收起后按本轮输入方式恢复，无选中状态；实际物理输入后隐藏到再次主键放置光标/新编辑代际，候选刷新不恢复；工具栏及Host原入口保留蓝色开关语义，工具栏键盘按钮不受光标存在或显隐影响；关闭取消待执行打开请求并释放修饰键，侧栏背景透明，光标按钮沿组件暗色容器；旧连接与修饰键释放、焦点、模式切换及重建正确。
  - 进展：2026-11-17用户明确Shared Ctrl锁亮/Firefox Ctrl+A仍失败而Full可用，已修Guest应用按键目标错误依赖文本启用及无目标取消，Debug/静态/仅安装完成，原故障仍待复验，见[应用按键修订](../../research/device-validation-phase6.md#shared-firefox-ctrla复验失败后的应用按键目标修订)。2026-11-17Shared修饰键本地预选与端点投递分离，首次绑定保留意图、整组固定来源；Debug/规格源码/静态/仅安装通过，原操作待手测，见[预选修订](../../research/device-validation-phase6.md#shared全功能修饰键预选与组合投递静态修订)。2026-11-17Shared键盘首次展开裁半/长等待已按真实窗口硬件帧分段交接修订，Debug/静态/仅安装通过，实际显示与速度待手测，见[尺寸交接](../../research/device-validation-phase6.md#shared键盘布局扩展尺寸交接静态修订)。2026-11-17Shared独立键盘恢复普通空间激活，来源编辑租约与前景分离，物理回输后收起及一次恢复已Debug/静态/仅安装，实际羽化与输入待手测，见[前景修订](../../research/device-validation-phase6.md#shared键盘前景激活与源编辑保留静态交付)。2026-11-17Shared四类键盘与固定侧边内置入口已交付，保存选择保持、临时内置路径关闭恢复，Debug/静态/仅安装成功，实际输入待手测，见[四类设置交付](../../research/device-validation-phase6.md#shared四类键盘设置与固定侧边入口静态交付)。2026-11-17Shared自有键盘按用户纠正改为独立、唯一窗口，统一显示及当前光标端点，删除应用附件与每窗展开状态；Debug/规格源码/静态/仅安装完成，实际单窗与跨应用回输待手测，见[独立窗口交付](../../research/device-validation-phase6.md#shared独立键盘窗口与唯一编辑目标静态交付)。2026-11-17用户进一步确认入口关闭英文正常、图标出现即断流；已将模型默认不接键盘属性落实到整个原生附件，应用/编辑面板显式启用，Debug/静态/仅安装完成，原对照待用户手测，见[附件焦点隔离](../../research/device-validation-phase6.md#full入口出现导致物理断流的附件焦点隔离)。2026-11-17上一版物理修订用户复验仍失败，英文也随光标点击间歇中断；已补原生非编辑物理焦点端点、同窗Host→Guest编辑恢复及候选自身GPU帧请求，原故障仍待复验，见[再次修订](../../research/device-validation-phase6.md#full物理键盘复验失败后的焦点与候选刷新修订)。2026-11-17用户确认当前Full虚拟键盘相关行为验收；物理键盘另报首字候选冻结。统一主Window/附件按键分流及实际物理按下自动收起已构建/静态/仅安装，无运行测试，物理原故障待用户复验，见[记录](../../research/device-validation-phase6.md#full虚拟键盘用户验收与物理键盘输入反馈)。2026-11-16键盘上限7→1.25米（普通新窗默认前0.5米），整组复用自由窗口置顶/退出双向羽化及原近距例外；Debug/静态/仅安装成功，用户目视及输入待验，见[交付](../../research/device-validation-phase6.md#full键盘距离上限与公共置顶静态交付)。2026-11-16Full设置仅显示/关闭入口及内置/英文两个输入法选项，独立持久化并统一撤除Linux/Host图标；Debug/静态/仅安装成功，运行待用户复验，见[交付](../../research/device-validation-phase6.md#full键盘入口与输入法设置收口静态交付)。2026-11-16已按用户新要求复制固件原始按键音效、接顶部全功能布局切换/持久记忆及多修饰键预选组合，修正标准PC键码；Debug/静态/仅安装成功，音效/布局/真实组合待用户复验，见[交付](../../research/device-validation-phase6.md#full键盘原生音效与记忆全功能布局静态交付)。2026-11-16已按要求再缩小20%、68dp半键错列、8dp键角及复用16dp内置面板外角，距离补偿/音效保持；Debug/静态/仅安装通过，未运行测试，大小/错列/圆角待用户复验，见[新交付](../../research/device-validation-phase6.md#full键盘缩小半键错列与圆角修订静态交付)。2026-11-16首次距离改0.9米并保留原距离补偿；用户确认总FOV80°×70°，真实编辑交互/显式展开时超范围等距召回，范围内保留位置，纯转头不跟随。Debug/几何规格源码/静态及仅安装通过，无运行测试，首次/两种召回/距离保持待复验，见[新交付](../../research/device-validation-phase6.md#full键盘首次距离与等距视角召回静态交付)。2026-11-16用户改用自有平面键盘，Full系统键盘路线被替代，普通/全功能入口已转自有平面键面及原输入桥；专用固件拖拽参数已接，静态/Debug交付与运行验收分开，见[新Plan](../SPATIAL-KEYBOARD-PLAN.md)。 2026-11-16新增只读证据：全功能仍仅瞬现，系统焦点转同Activity原生Sys2996附件后关闭旧连接并启动TYPE0；普通完整布局仍未确认，下一步先做真实编辑附件基线，本轮仅分析，见[研究§15](../../research/full-space-system-ime.md#15-full键盘瞬现后的实际连接切换与支持边界)。 2026-11-16｜用户仍未见Full虚拟键盘；已有操作只读历史证实show后约0.18秒hide，原时刻隐藏发起者尚不确定。已修订Host面板重复模式写入和未拥有Guest却隐藏的源码路径，Debug/静态及仅安装通过，无运行测试，实际弹出仍待复验，见[分析§14](../../research/full-space-system-ime.md#14-再次未见键盘已有操作的只读证据与关闭所有权)。 2026-11-16｜Full稳定端点基础上补齐连接就绪后单次show，失败旧请求不随焦点重发。接口冲突等待收敛后最终Debug/静态及仅安装交付，无运行测试，普通与PC保持/回输待复验，见[记录](../../research/device-validation-phase6.md#full显式键盘请求单次交接静态交付)。
  - 证据：[Full灰显及固件链路](../../research/device-validation-phase6.md#full禁用pico输入法与指定固件键盘链路静态交付)；[候选复验与能力划界](../../research/device-validation-phase6.md#full系统候选再次失败与键盘能力划界)；[Full Linux浏览器定位](../../research/device-validation-phase6.md#full-linux浏览器系统键盘未弹出反馈与定位)；[Full原生静态交付](../../research/device-validation-phase6.md#full-space原生系统输入与全功能键盘静态交付)；[Full系统输入可行性](../../research/full-space-system-ime.md)；[Shared用户确认](../../research/device-validation-phase6.md#shared-space键盘适配用户确认通过)；[物理输入隐藏入口](../../research/device-validation-phase6.md#shared-linux物理输入隐藏光标键盘入口)；[工具栏保留与激活修正](../../research/device-validation-phase6.md#shared工具栏键盘按钮保留与激活修正)；[展开后隐藏修订](../../research/device-validation-phase6.md#shared键盘展开后隐藏光标图标)；[光标入口实施](../../research/device-validation-phase6.md#shared光标旁全功能键盘入口实施)；[光标键盘入口设计](../../design/UNIFIED-INPUT-METHOD.md#11-全功能键盘的光标悬浮入口)及[Plan](../UNIFIED-INPUT-METHOD-PLAN.md#2-优先切片shared光标键盘入口)；[入口只读排查](../../research/device-validation-phase6.md#全功能键盘入口未见的只读排查)；[系统全功能键盘实施与验证](../../research/device-validation-phase6.md#系统全功能键盘接入与静默检查)；[透明侧栏与键盘开关](../../research/device-validation-phase6.md#侧栏透明底移出防反弹与键盘开关)；[系统更新后定位](../../research/device-validation-phase6.md#系统更新后全功能键盘不可用定位)

- [ ] `P6-029` 全功能键盘中文输入与光标候选浮层
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-004、P6-028
  - 验收：全功能键盘接入真实拼音引擎，候选以不抢编辑焦点的空间弹层附属于当前应用、在空间中浮于应用前面并贴近真实光标，支持按键与点击选词；切窗、编辑区切换、关闭与旧回调隔离，用户可在头显观察候选效果。
  - 进展：2026-11-16｜Full Linux真实光标面板已复用同一候选行及键盘入口，英文无候选也可显示，连接/可见及物理输入决定隐藏；Debug/静态及仅安装通过。Full显示/回输仍待浏览器手测，Shared用户确认范围保持。
    2026-12-09｜内置Fcitx首键冷启动、逐键状态传输和Full候选绘制资源优化已静态交付，Debug保留数据仅安装通过；首键、连续输入、候选选词和切换待用户手测。见[实施Plan](../UNIFIED-INPUT-METHOD-PLAN.md#13-内置输入法响应延迟优化)。
    2026-12-09｜用户确认连续候选明显改善，清空后再出现仍慢。同编辑代际保留候选层、隐态无显示命中及占位，Debug静态交付并保留数据仅安装；复现再出现体验待用户复验。见[交付](../../research/device-validation-phase6.md#内置输入法候选窗再次出现优化)。
    2026-12-10｜用户确认Linux输入响应非常快，原生翻译仍慢且光标不可见；Host编辑事务、候选独立订阅、翻译提交同步和实际Stage原生光标修订已Debug仅安装，运行待用户复验。见[交付](../../research/device-validation-phase6.md#原生输入响应及翻译光标优化)。
    2026-12-10｜用户确认Linux输入快且原生大幅改善；补热Host准备/订阅优化及Shared物理退格重复，Debug仅安装通过，用户随后整体认可效果；逐项计时未测。见[交付](../../research/device-validation-phase6.md#热原生输入及shared长按退格修订)。
  - 证据：[Full Linux浏览器修订](../../research/device-validation-phase6.md#full-linux浏览器系统键盘未弹出反馈与定位)；[Full原生静态交付](../../research/device-validation-phase6.md#full-space原生系统输入与全功能键盘静态交付)；[Shared用户确认](../../research/device-validation-phase6.md#shared-space键盘适配用户确认通过)；[Shared英文与1/2层距](../../research/device-validation-phase6.md#shared英文选项直通与候选层距改为二分之一)；[Shared候选层距](../../research/device-validation-phase6.md#shared中文候选浮起距离缩至三分之一)；[Full编辑与候选修复](../../research/device-validation-phase6.md#沉浸模式文件编辑与中文候选缺失)；[中文候选浮层实施](../../research/device-validation-phase6.md#全功能键盘中文候选浮层)

- [ ] `P6-030` 输入法选择、中英文切换与候选大小
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-028、P6-029
  - 验收：设置提供默认系统、含实际名称的内置和英文输入法，支持发现已安装Fcitx引擎；显示普通入口仅系统可选并自动切系统，隐藏入口三者可选，全功能键盘禁选系统并默认内置；联动在UI/保存/读取一致，候选大小以缩小/放大/恢复默认调节，大小与Tips只在内置输入法出现，中英文切换实际有效；Full仅提供内置Fcitx5拼音和英文两个选项，不显示PICO；进入默认拼音，退出恢复Shared输入法选择。
  - 进展：2026-11-16｜按用户最新要求Full仅列内置拼音/英文，PICO入口已移除；设置与实际路由共用工作区选择、不写Shared输入法，键盘入口显隐独立保存。Debug/静态及仅安装通过，选项显隐/输入/恢复待用户手测。
    2026-11-18｜修订侧栏关闭翻译后源 Linux 窗口绕过 Fcitx 的问题。Debug 与保留数据仅安装完成，拼音与 Shift 切换待用户复验。见[交付记录](../../research/device-validation-phase6.md#关闭附属翻译后恢复-linux-输入法)。
    2026-11-18｜修订 Linux 与原生窗口之间的输入交接。Debug 已保留数据仅安装，原操作待复验。见[交付记录](../../research/device-validation-phase6.md#原生窗口与-linux-窗口之间的输入交接)。
  - 证据：[Full灰显及固件链路](../../research/device-validation-phase6.md#full禁用pico输入法与指定固件键盘链路静态交付)；[候选复验与能力划界](../../research/device-validation-phase6.md#full系统候选再次失败与键盘能力划界)；[Full Linux浏览器定位](../../research/device-validation-phase6.md#full-linux浏览器系统键盘未弹出反馈与定位)；[Full原生静态交付](../../research/device-validation-phase6.md#full-space原生系统输入与全功能键盘静态交付)；[Shared用户确认](../../research/device-validation-phase6.md#shared-space键盘适配用户确认通过)；[Shared原生编辑器统一输入](../../research/device-validation-phase6.md#shared原生编辑器统一输入静态交付)；[Shared英文直通](../../research/device-validation-phase6.md#shared英文选项直通与候选层距改为二分之一)；[Shared系统候选残留](../../research/device-validation-phase6.md#shared内置输入法仍出现pico候选)；[Full输入法生效规则](../../research/device-validation-phase6.md#沉浸模式文件编辑与中文候选缺失)；[PICO互斥修复](../../research/device-validation-phase6.md#pico输入法与fcitx侧车互斥)；[键盘输入法联动](../../research/device-validation-phase6.md#设置紧凑侧栏与键盘联动)；[输入法设置与候选验证](../../research/device-validation-phase6.md#全功能键盘中文候选浮层)

- [ ] `P6-031` 窗口防误触与侧边按钮分组
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-028
  - 验收：单透明Adaptive附属窗口，收起真实24×40dp且箭头原生注视高亮、可点击；鼠标移入自动展开，眼手捏合一次真实展开为64dp宽及功能按钮自然高度，无额外收起按钮或占位。点击展开不由悬停Exit收回，改为从展开点击起最长5秒自动收起；功能按钮触发后截止缩短到不晚于该次点击后1秒，连续点击不得延后或突破5秒上限。鼠标悬停路径移出收回且无计时；移位/退役清理计时，旧任务不影响新一轮展开。左边和纵向中心固定，扩/缩两侧透明硬件帧提交、箭头独立显隐、布局/动画到位才挂载按键和独立圆环、早按晚放拒绝及鼠标新移动重开保持。功能/IME状态准确，无大画布裁切或被动目光监听；实际计时、真实尺寸及实体眼手/头显体验分别取证。
  - 进展：2026-11-02｜按用户要求移除额外收起入口及高度，点击展开改为5秒上限/功能点击后1秒截止，重复操作不延长。窗口201项JVM、Debug构建及样式通过并保留数据安装；最终设备计时与缩窗待验证，实体眼手及圆环待用户确认。
  - 证据：[点击展开与手眼入口](../../research/device-validation-phase6.md#侧栏箭头点击展开与手眼入口)；[独立剪裁实验](../../research/device-validation-phase6.md#侧栏原生剪裁独立实验)；[单窗口基础重写](../../research/device-validation-phase6.md#侧栏单窗口基础重写)；[鼠标拖动与应用记忆](../../research/device-validation-phase6.md#鼠标拖动与统一窗口工具)；[箭头与帧提交](../../research/device-validation-phase6.md#侧栏箭头与缩窗帧提交)

- [ ] `P6-032` 普通用户HOME与账户数据库统一
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-002
  - 验收：新rootfs安装及已有环境启动时，alarm与spatialdesktop的passwd HOME、UID1000查询、环境变量和PRoot持久目录统一为/home/spatialdesktop；保留其它账户字段和文件，模拟器初始化同步，最终Debug真机复验。
  - 进展：2026-10-29｜已统一安装与启动身份供给，165项模块测试及模拟器实际初始化代码检查通过；归档仅官方passwd含旧引用，未改冻结物。完整Debug构建及后置Gate通过；ADB服务不可达，设备升级与运行待验。
  - 证据：[普通用户HOME统一](../../research/device-validation-phase6.md#普通用户home与账户数据库统一)

- [ ] `P6-033` 拖动滚动全局设置
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-004、P6-031
  - 验收：设置统一控制全局模式（每次应用进程启动关闭，同进程保留），Shared窗口不设单独按钮，Full保留导航快捷项；不保存应用模式记忆。开启模式后眼手、手柄及鼠标主键拖动均滚动，轻点保持点击，双通道去重、触控板及滚轮正常；重建/关闭/重开及实际应用通过，头显体验单列。
  - 进展：2026-10-29｜鼠标拖动滚动且无选区、关闭恢复拖选、重开应用恢复记录、未知应用默认值、全局开关及重建已取得Debug证据；提供默认开、启动/记忆默认关，用户实测空间问题修正后待复验。
  - 进展：2026-12-10｜Shared窗口侧栏撤除滚动按钮，只通过设置统一管理，Full导航快捷项保持；同日按用户反馈取消滚动模式跨启动恢复，更新两个眼手控制提示；Debug静态、规格源码编译及保留数据仅安装通过，新版交互待用户手测。
  - 证据：[滑动滚动调研与验证](../../research/device-validation-phase6.md#眼手与手柄滑动滚动)；[鼠标/应用记忆](../../research/device-validation-phase6.md#鼠标拖动与统一窗口工具)

- [ ] `P6-034` 内置全局翻译与窗口附属面板
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-004、P6-021
  - 验收：四组可配置快捷键、仅内容窗的右侧紧凑/垂直居中连续拖拽面板、折角与不遮挡的右缘开关按钮、默认折叠卡片/右侧滚动条/圆角高亮、主面板顶部留白内左分离/右关闭且无按钮专用subwindow及主体无透明扩展、主体内缩放绘制/命中/输入且无独立缩放子窗、以源窗竖直中点上下对称稳定缩放、分离使用系统默认摆放、源应用再次快捷键只复用自己的附属面板或新建自身附属面板、不搜索或修改独立窗及独立会话存活、Alt+2未开则开/已开则关，Alt+1/3/4复用保留尺寸与居中、退出后原生子窗实际脱离才恢复箭头且不需额外点击、朗读/复制、Enter提交/Ctrl+Enter换行、当前选区与框选OCR/按需展开翻译、自动及20种语言、可配置默认方向（缺省中英互译）、三服务选择、Key只做最大输入限制/脱敏安全保存、仅翻译鉴权、设置独立风格锚定下拉并高亮当前值、点外关闭、首帧后滑入及卡片/结果/预览收展动画、图片显式粘贴立即识字/Enter才翻译、识别中及空结果不翻译、空结果显示“未识别到文字”、预览可清除、缩放期真实卸载正文/编辑器/顶部按键/角标/hover及工具栏、单叶纯色面板随真实尺寸变化、最终尺寸帧后重建渐显并恢复工具栏、主窗点击/原生Window失焦取消光标与待请求及取消/销毁隔离在最终Debug真机通过。
  - 进展：2026-11-01｜最大宽度900→450dp，拖动公式、ViewModel保存及独立窗口SDK约束统一用translationMaxWidthDp，默认320dp和高度边界保持。20°折角、纯色真实卸载/最终帧恢复和官方Adaptive保留；用户确认0°同样跳动，对照结束，原故障未解决。626项相关JVM及Debug构建/模块边界等检查通过，主Debug已保留数据安装且摘要一致；未动态测试或开窗。
  - 进展：2026-12-10｜修正服务卡片内外重复收展高度动画及Full实际画面提交，Debug/模块边界与定向样式静态通过并保留数据仅安装；点击停顿待用户手测，见[收展响应Plan](../FULL-TRANSLATION-PANEL-PLAN.md#翻译服务卡片收展响应)。同日设置改用独立管理样式语言下拉，静态、Debug及仅安装通过，实际选择待手测。
  - 证据：[宽度减半及全项目整理](../../research/device-validation-phase6.md#翻译最大宽度减半与全项目待上传改动整理)；[结束对照并恢复20°](../../research/device-validation-phase6.md#平面对照结束与恢复20度折角)；[0度平面对照](../../research/device-validation-phase6.md#翻译0度平面对照)；[官方Adaptive纯色与UI卸载](../../research/device-validation-phase6.md#官方adaptive缩放期纯色与真实ui卸载)；[官方Adaptive内容尺寸](../../research/device-validation-phase6.md#翻译恢复官方adaptive内容尺寸路径)；[目标布局与绘制门控](../../research/device-validation-phase6.md#翻译瞬间越界的目标布局与绘制门控)；[左缘固定与证据边界](../../research/device-validation-phase6.md#翻译左缘固定要求与定位证据边界)；[原生尺寸统一提交](../../research/device-validation-phase6.md#翻译原生窗口尺寸统一提交)；[横向快速缩放串行提交](../../research/device-validation-phase6.md#翻译横向快速缩放的串行提交)；[恢复完整UI实时缩放](../../research/device-validation-phase6.md#翻译恢复完整ui实时缩放)；[横向左缘原点修订](../../research/device-validation-phase6.md#翻译左边缘横向缩放原点一致性)；[纵向停鼠反馈修正](../../research/device-validation-phase6.md#翻译纵向停鼠持续增高的边缘约束修正)；[固定输入平面与松手提交（已被用户否决）](../../research/device-validation-phase6.md#翻译缩放固定输入平面与松手提交)；[始终垂直居中](../../research/device-validation-phase6.md#翻译面板缩放始终垂直居中)；[独立窗快捷键与光标](../../research/device-validation-phase6.md#独立翻译窗口四项快捷键与输入焦点)；[再次呼出与默认摆放](../../research/device-validation-phase6.md#翻译分离后再次呼出与恢复默认摆放)；[分离初始摆放](../../research/device-validation-phase6.md#翻译分离窗口相对源窗右侧摆放)；[顶部左右按钮及聚焦失败](../../research/device-validation-phase6.md#翻译主面板顶部左右按钮)；[独立按钮条与移除扩展](../../research/device-validation-phase6.md#翻译右上按钮条独立抬高与移除透明扩展)；[主体内缩放](../../research/device-validation-phase6.md#翻译右下缩放输入并入主体)；[顶边齐平](../../research/device-validation-phase6.md#翻译右上凸出区域顶边齐平)；[主体透明扩展与内嵌按键](../../research/device-validation-phase6.md#翻译主体扩展透明区与内嵌按键)；[复用/按键/语言](../../research/device-validation-phase6.md#翻译快捷键复用贴边按键与语言默认值)；[缩放反馈与控件修正](../../research/device-validation-phase6.md#翻译面板缩放反馈与紧凑控件修正)；[紧凑与独立窗口](../../research/device-validation-phase6.md#紧凑翻译面板外置按钮与独立窗口)；[折角与侧栏验证](../../research/device-validation-phase6.md#翻译面板折角与侧栏跟随)；[原样式与服务验证](../../research/device-validation-phase6.md#翻译面板样式与缩放修订)；[实现边界](../../research/translation.md)







- [ ] `P6-035` 原生最小化转接系统窗口
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-007
  - 验收：应用原生最小化只收起对应PICO窗口，保留Guest、文档和尺寸；系统及管理页恢复后实际画面与输入正常，其它独立窗口不受影响，乱序/失效请求不能操作新端点。
  - 进展：2026-10-31｜共享请求已接到系统任务后台，最终Debug的GTK及普通Tabby隐藏/同身份恢复/输入实图通过；ANGLE后端错误已修复，头显与其它窗口矩阵开放。
  - 证据：[最小化与首帧诊断](../../research/device-validation-phase6.md#原生最小化转接系统窗口)

- [ ] `P6-036` 凭据密钥环初始化与自动解锁
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6-002
  - 验收：默认离线环境在应用首次访问前创建独立加密密钥环，宿主保护随机密钥并跨会话自动解锁；旧凭据保留、迁移失败不切换默认，不设空密码或记录秘密。
  - 进展：2026-11-01｜105项JVM、真实Keystore及16项凭据设备检查通过，空保险箱准备恢复和用户旧凭据迁移通过；最终原Zotero复开被并行仪器测试中断，按用户要求交手动确认。
  - 证据：[凭据密钥环](../../research/credential-keyring.md)

- [x] `P6-037` 自有模型窗口的共享空间与无系统控件调研
  - 状态：已完成
  - 优先级：P1
  - 依赖：—
  - 验收：核对当前SDK下模型呈现、普通应用共存及永久无系统按钮能否同时满足，完成最小Debug证据并明确限制和清理；不替换生产架构。
  - 进展：2026-11-01｜Stage点击/拖动确认但不共存；Volumetric实测共享模式和GPU呈现，但单体积或大体积仍有系统按钮，用户不接受。未找到满足全部条件的公开入口，调研停止，两个探针均已清理；生产架构保持。
  - 证据：[模型窗口可行性](../../research/model-window-feasibility.md)；[最小真机证据](../../research/device-validation-phase6.md#自有模型窗口最小探针)

- [ ] `P6-038` 默认共享与可选Full Space的真实窗口迁移调研
  - 状态：延期
  - 优先级：P1
  - 依赖：P6-037
  - 验收：保持默认Shared窗口，评估可选Stage模型模式；最小Debug验证Full Stage直接承载真实Linux内容且无源PICO窗口、模型单击/拖动与尺寸一致性、附属UI迁移边界及模式恢复，不实现正式设置或宣称完整迁移。
  - 进展：2026-11-01｜Demo与总结完成，用户明确停止实验，普通Debug已保留数据回装及精确清理。纯Stage直接Linux且零源PICO窗口/SurfaceView；两步位置逆变换修复光标偏移并获用户确认；Mousepad/About依附父窗、启动面板及4个独立模型已有证据，6项JVM与构建/依赖检查通过。正式模式切换/恢复、IME、业务Augment及完整稳定性未证明；保留未闭合验收，用户现已安排正式组件迁移，后续以P6-039的销毁式切换及用户手测为准，不恢复旧无损切换实验。
  - 证据：[全沉浸总结与迁移计划](../../research/model-window-feasibility.md)；[Demo最终结论](../../research/device-validation-phase6.md#全沉浸模型demo结束与最终结论)；[两步坐标修复](../../research/device-validation-phase6.md#纯full-stage直接linux输出与画板定位)

- [ ] `P6-039` Shared与沉浸工作区切换及可复用模型组件
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-037
  - 验收：确认销毁旧窗后切换；模型直接显示应用，导航/拖缩正确，原生鼠标落点、命中平面与点击所属主体一致，柄旁最小化/关闭及常驻恢复列表可用；遮挡按整组面积透明/低优先级前方遮挡者局部羽化处理，主体持久排序，正文与全部附件共享遮罩，窗口及Augment复用关系注册并排除父子同组；保留Shared默认及单会话，行为由用户手测。 独立环境Demo先确认虚拟环境、系统渐进沉浸及退出恢复可行性。
  - 进展：2026-11-05｜用户将最远距离调整为15m，统一修改拖动/手势/惯性/恢复及尺寸补偿共用上限，保留默认1.75m、最小.45m及切向惯性；本轮静态交付与手测边界见[15米修订](../../research/device-validation-phase6.md#full-stage最远距离调整为15米静态修订)。此前两轮授权单窗动态确认：旧版保留9个End均启动、6个随后因硬边界全速清零，且存在释放后重组/布局长帧。现触界只去越界法向速度、保留切向衰减并隔离指针状态读取，用户拖动条样式保持；28项定向JVM及Debug/模块检查、保留数据安装通过，用户连续十几次复验均有效后停止。后版保留8个End，7个释放帧约6.7～7.1ms，另1个70ms；未实际触界及环形覆盖早段保持限制，多窗/长稳及Shared全链路仍待验。应用级窗口/组逻辑与Stage呈现分离的重构沿[P6-100～P6-105](phase-6-shell.md)管理，本项继续负责销毁式模式切换与内容组件。
  - 证据：[鼠标动态修复](../../research/device-validation-phase6.md#full-stage鼠标边界惯性与松手长帧动态修复)；[渲染优化专项TODO](phase-6-rendering.md)；[鼠标底柄依据](../../research/full-stage-mouse-native-motion.md)；[持续透明与路径恢复](../../research/device-validation-phase6.md#full-stage持续透明与呈现路径恢复)；[面板透明静态修订](../../research/device-validation-phase6.md#full-stage首页与控制面板透明静态修订)；[动画帧管线与路线评估](../../research/full-stage-frame-pipeline.md)；[默认位置与尺寸](../../research/full-stage-initial-placement.md)；[原生距离尺寸曲线](../../research/full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)；[系统底柄轨迹与惯性](../../research/full-stage-native-motion.md)；[组件与手测清单](../../research/immersive-workspace.md)；[拖动与缩放修订](../../research/device-validation-phase6.md#full-stage拖动随动与缩放透明修订)；[遮挡固件静态依据](../../research/full-stage-native-occlusion.md)；[球面与投影修订](../../research/full-stage-orbit-projection.md)；[整组优先级与手势增益](../../research/full-stage-family-priority.md)；[轮廓、急停及Host适配](../../research/full-stage-contour-feather.md)；[8米、随帧及Host材质](../../research/full-stage-eight-frame-host.md)；[优先输入与Host图层](../../research/full-stage-priority-input-host.md)；[原生命中平面](../../research/full-stage-native-hit-plane.md)；[羽化过渡与角标显示](../../research/full-stage-feather-transitions.md)；[原生导航对照](../../research/full-stage-native-tabbar.md)；[离屏配色与动画提交](../../research/full-stage-raster-colors-animation.md)；[控件与被动输入覆盖](../../research/full-stage-control-input-coverage.md)；[虚拟环境与沉浸度Demo](../../research/full-stage-environment-demo.md)；[固件系统环境提取与Stage验证](../../research/full-stage-system-environments.md)；[切换清理线程崩溃](../../research/device-validation-phase6.md#full-stage切换清理线程导致闪退静态修订)；[持续使用原生崩溃](../../research/device-validation-phase6.md#full-stage持续使用后原生绘制崩溃静态修订)；[系统玻璃调查](../../research/full-stage-system-glass.md)；[轻透材质交付](../../research/device-validation-phase6.md#full面板轻透材质静态交付)；[统一样式增强交付](../../research/device-validation-phase6.md#full统一面板样式增强静态交付)；[重复拖动惯性](../../research/device-validation-phase6.md#full-stage鼠标重复拖动惯性静态修订)；[原生释放边界](../../research/device-validation-phase6.md#full-stage鼠标原生释放边界静态修订)

- [ ] `P6-051` Full底部标题操作条与窗口置顶
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-039
  - 验收：默认细柄按系统模式互斥：鼠标仅响应鼠标、眼手获权后注视无需点击展开，两种输入共用较慢展开动画，细柄/过渡/展开标题均能连续抓取，首页切页不误展开；置顶及附件隔离羽化，通常稳定位于普通窗之上；仅普通窗明显更近时按双阈值滞回跨层，多个置顶仍按最近聚焦且双向交换平滑，命中一致，取消后恢复普通效果。
  - 进展：2026-11-15｜按用户要求标题栏共同中心下移约14.4mm，与距正文50mm的网格外缘线对齐，细柄/展开条、热区、附件及占用共用基准。保留标题优先与实际命中退出/重复包修订，Debug/规格源码编译和模块检查通过；对齐、静止悬停不循环及真正离开收起仍待用户手测，未据本次样式调整补记原故障通过。
  - 证据：[收起细柄对齐](../../research/full-stage-control-input-coverage.md#2026-11-15-收起细柄与网格外缘对齐)；[静止悬停循环](../../research/full-stage-control-input-coverage.md#2026-11-15-静止标题悬停展开收起循环)；[标题覆盖区优先](../../research/full-stage-control-input-coverage.md#2026-11-15-展开标题覆盖区优先于网格)；[离开后悬停残留](../../research/full-stage-control-input-coverage.md#2026-11-15-标题栏离开后悬停残留)；[覆盖网格与捕获端点](../../research/full-stage-control-input-coverage.md#2026-11-15-标题栏覆盖网格与捕获端点锁定)；[底栏悬停与细柄修订](../../research/full-stage-control-input-coverage.md#2026-11-15-标题栏悬停收起与细柄闪烁)；[角标进入归属](../../research/full-stage-control-input-coverage.md#拖动条优先与重叠角标的进入归属)；[角标交付](../../research/device-validation-phase6.md#full-stage重叠角标与拖动条优先静态修订)；[统一层序与距离例外](../../research/full-stage-window-stacking.md)；[组件设计](../../research/immersive-workspace.md#底部标题条与置顶)；[层序交付](../../research/device-validation-phase6.md#full-stage置顶统一层序与近距离例外静态修订)；[底条交付](../../research/device-validation-phase6.md#full-stage底条统一动画与连续抓取静态修订)
- [ ] `P6-040` Full常驻面板的官方沉浸场景选择与缓存恢复
  - 状态：进行中
  - 优先级：P1
  - 依赖：P6-039
  - 验收：保持纯Stage自建工作区，窗口及拖动/缩放控制不挂WindowContainer或依赖系统底柄。返回透视时目标系统当前沉浸度重置100%；当前SDK6.1.9无公开运行时比例写入入口，I09受限且未实现，不能把打开时default=100当成切换时重置。动态锁定尝试已停止。系统0%仍影响全部Stage实体，不将应用过渡当作窗口豁免。APK只固定九景GitCode目录及大小，摘要保留为来源记录，不作资源准入，资源用统一缓存；常驻面板首项透视可取消/清除保存，环境独立渐隐到真实透视、完整加载挂载后渐显，成功选择跨退出恢复。选景/清除不关闭或重开Stage、不显示管理窗口，窗口和输入保留；环境及Portal位于所有窗口、附属面板和控件之后，窗口间既有层序/羽化保持。取消或加载失败恢复旧景，部分显示候选先渐隐后释放，保存失败明确未记忆；不增加Guest或窗口容器，实验透视/IBL及最终画面由用户验收，缓存管理见P8-011。
  - 进展：2026-11-15｜从指定6.3.0固件提取九景，七景完整Bundle摘要未变且保留旧链接；海滩剧院新增、夏塔古道更新为261113-1，源场景名及模型/环境光数同步。Debug构建、模块边界、九景APK目录静态检查及保留数据--no-launch安装通过；未启动或执行动态测试，新两景加载/画面/恢复待用户手测。用户停止动态锁定的决定保持；I09受限且自动重置未实现，650ms渐变、I07/I06/I05及原黑屏/高度、Portal层序仍待验。
  - 证据：[系统环境来源与接入边界](../../research/full-stage-system-environments.md)；[用户操作与供给](../../guides/SPATIAL-ENVIRONMENTS.md)；[全黑与首帧修订](../../research/device-validation-phase6.md#full-stage全黑与面板首帧修订)；[未选场景默认透视](../../research/device-validation-phase6.md#full未选择场景时默认透视修订)；[Mixed入口静态修订](../../research/device-validation-phase6.md#full未选场景恢复mixed入口静态修订)；[环境与窗口分离Demo](../../research/full-space-container-immersion-demo.md)；[环境观察点高度](../../research/full-stage-environment-placement.md)；[环境与窗口层序](../../research/full-stage-environment-layering.md)；[加载与画面保留](../../research/full-stage-environment-loading.md)；[常驻Stage与渐变](../../research/full-stage-environment-mode.md)


Full Stage渲染专项P6-041～P6-050及P6-052/053集中在[优化专项TODO](phase-6-rendering.md)，按用户确认基线及两类对照应用逐项实施。Spatial Shell应用级窗口管理由[P6-100～P6-105](phase-6-shell.md)维护，渲染专项不重复窗口、分组、任务架与附件任务。

## 退出条件

P6-001～P6-040、P6-051及渲染专项的必需验收须闭合，P6-100～P6-105（Spatial Shell重构专项，退出条件见该清单）亦须闭合；Phase 6.1/6.2 与首批 Phase 6.3 也有相应功能证据。P6-019须给出真实最小链路或明确受限条件的可行性结论，不要求以假成功满足硬解；完整标准适配与应用接入按该结论安排后续任务。服务端完成不能替代输入/窗口/性能验证，Phase 6 整体仍未完成。
