# 鼠标跟随、惯性与滚动（2）

[指针、射线与窗口拖动](README.md)

## 蓝牙触控板滚动诊断

2026-10-26，按用户要求在设置的“输入”（原KEYBOARD导航身份）加入触控板滚动速度减慢/加快/恢复默认按钮，中英文显示当前百分比，范围10%～200%、步长10%，默认100%。SettingsRepository沿用schemaVersion1，以linux.touchpadScrollPercent整数存储，旧配置不改写、非法类型/越界/非步长值按100读取；单飞及Mutex串行提交，保存失败不发布新倍率，保留未知字段和其它偏好。Application通过Provider Flow注入每个存活LinuxContainerActivity，在主线程缩放finger双轴连续距离，覆盖历史样本与旧比例轴，wheel/点击/拖动及锚点不变。没有输入监听器、额外Linux会话或应用特判。

主机105项app、79项window-host JVM及模块边界/Debug构建通过，覆盖设置并发、重开、非法值、失败保持和finger/wheel换算。最终真机预算：一次单Linux窗口与既有管理页配合验证按钮和实际滚动，完整窗口/GPU矩阵0次；只对必要Debug诊断入口修订后补覆盖安装，不清数据。PICO外部设置导航无法通过宿主窗口像素/Compose树访问，需用户先打开输入页面，再由现有shell受限管理页入口实际点击按钮；产品没有新增PICO接口或依赖，官方中文llms索引本次网络读取失败，复用6.1.9既有ManagementButton及SegmentControl。最终Debug已同签覆盖安装、保留rootfs/home，设备与本地APK SHA-256一致：fb6db5593d70bf1b00fea01447316178bb62a0586329dc881835e55a38846451。设置快照及一个正常应用中心入口打开的Linux窗口均实际读取到默认100%，有效Surface画面已确认。首次应用启动在目录尚未就绪时被拒绝；目录就绪后一次重试出窗，不以此故障修改输入代码。外部设置导航在普通Window截图及Compose树均不可达，已请求用户在头显打开“设置→输入”；当前页面按钮、非默认值实时应用和实际滚动距离尚未真机验证，保持待验证。默认100%未改，不以安装、字段值或主机测试代替页面/滚动验证；无完整矩阵或Release结论。shell受限touchpad_settings仅按需读取应用/窗口已应用百分比，touchpad-scroll仅为有界单次合成滚动，无输入样本监听。设备端自有请求与捕获文件已精确清理，测试原件仅在忽略目录tmp/touchpad-speed，普通文件管理器窗口保留供后续复验。

2026-10-26，用户确认触控板滑动问题已解决，同时反馈速度偏快。当前设备使用像素距离轴，Host仅按Surface/View尺寸换算，Native再换算Linux逻辑坐标，独立速度倍率等效1.0；尚无用户可调入口。传统滚轮的8单位/格不用于该触控板路径。本轮只核对参数并记录反馈，未改速度、重装或恢复监听；单击/按住拖动/滚轮扩展验收仍按原范围保持。

2026-10-26，用户报告蓝牙键盘触控板上下滑动在Linux应用中成为长按鼠标拖动。设备为PICO Swan、Android16/API36、PICO OS6.2.0，当前Debug及Spatial SDK BOM6.1.9；按用户本轮确认暂缓开发环境迁移，沿用既有可构建工具。不涉及Android Release。

原故障已定位：Android原生调试区用户确认可滚动，记录302条原始事件和702次Android滚动位置变化，位置最终为2869；同一EK810蓝牙键盘经过PICO虚拟设备投递为SOURCE_MOUSE、TOOL_TYPE_FINGER、classification=3（TWO_FINGER_SWIPE）、buttonState=0、pointerCount=1。双指滚动的DOWN没有轴值，MOVE携带AXIS_GESTURE_SCROLL_Y_DISTANCE及历史采样，UP/CANCEL可以没有轴值。正的滚动距离对应Android内容视口向下，与Wayland同号；合成触摸坐标向上移动，不能当作真实鼠标拖动位置。

用户随后在Thunar正常窗口复现拖拽，采集到10次classification=3的DOWN及72次MOVE；其中一组DOWN的eventTime=12046386，下一条实际转发为button=272、pressed=true，同一轮没有任何轴转发。既有代码在dispatchTouchEvent中只排除SOURCE_TOUCHPAD，直接把DOWN/MOVE翻译为BTN_LEFT及鼠标移动；手势解码只在dispatchGenericMotionEvent中调用，因此遗漏触摸分支中的已分类滚动。该证据确认公共Host输入路径的根因，不需要Thunar专属规则。

修复在触摸分支优先识别明确的两指滚动分类或滚动轴，并按deviceId/downTime追踪完整手势，轴为空的开始/结束也不会生成左键；滚动目标固定在手势开始位置，逐项转发历史时间与轴，motion/frame和axis/frame仍分开发送。Android像素滚动距离直接采用内容方向并换算为当前buffer单位；旧比例手指位移轴保持反向换算，普通鼠标滚轮保持刻度策略。实体点击/拖动与其它设备事件不继承滚动状态，失焦清理状态。用户随后确认滚动修复起效，同时报告明显卡顿；点击/拖动与鼠标滚轮扩展范围未单独确认，卡顿是否由监听造成尚未证明。最终修复版Debug SHA-256为258a1b561f49f56dee23382e66a0f916eebb5366b176738cc237e8f93c6d57ac，设备base.apk逐字节摘要相同；同签覆盖安装未卸载或清数据，Thunar经正常应用中心入口重新打开并取得800×646有效Surface与文件系统实际像素。该入口命令回执为TimedOut，但实际进程及画面已确认，不将命令回执单独作为启动结果。当前固件incremental为20261022070807，系统显示版本6.2.0。

官方依据：[Android MotionEvent](https://developer.android.com/reference/android/view/MotionEvent)定义CLASSIFICATION_TWO_FINGER_SWIPE、滚动距离轴及历史采样；[InputDevice](https://developer.android.com/reference/android/view/InputDevice)明确触控板事件通常仅携带SOURCE_MOUSE，不能仅凭来源区分点击与手势。2026-10-26读取[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)与[窗口声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)，语料声明OS6.1；本轮会话未提供PICO专项skill，窗口沿用项目已有Planar自定义Activity注册方式，不从语料推导OS6.2实际输入行为。

诊断阶段曾使用独立Android原生滚动区和有界Debug监听，在主线程采集原始事件并记录实际转发；1920×1200实际PixelCopy与实体事件采集通过。诊断版SHA-256为ceec11948aa0caa895aa24ea84053e5e545ad7289b358fd1dd6c04118053fe72，含监听的修复版构建、429项Android JVM测试（含4项手势状态回归）及模块边界通过；均匹配现有1.0.47清单、tabby-profile-20261026-r1本地testing与冻结overlay，不替换应用包。

按用户要求移除监听后自行体验，已删除本轮调试Activity、容器、Provider入口、全部原始/转发观察回调，以及LinuxContainerActivity逐事件指针诊断日志；保留两指手势识别、固定滚动目标、历史采样、方向和坐标换算修复。监听具有逐事件轴枚举、JSON序列化及界面刷新开销，但未做性能归因或量化对照。无监听Debug构建、78项窗口模块JVM测试、模块边界、TODO与差异检查通过；最终DEX无诊断Activity、监听器与调试Provider方法字符串。APK SHA-256为2c643791fb45339657bb7257166fa42d7d0def0ab7c81d77a551572a37f9bfb7，设备base.apk摘要一致，同签覆盖安装并启动管理页，未卸载或清数据。本轮没有自动操作Linux窗口或进行输入/性能复测，流畅性由用户体验，不能把监听移除或主机检查写为性能通过。

本轮预算：完整窗口矩阵0次、独立调试窗口最多1个；先一次实体手势复现，定位后一次针对性复验，独立应用用例按就绪/操作/取证/清理串行进行。达到证据阈值即停止；不得以注入模拟替代蓝牙触控板原故障复验。

## 鼠标滚轮8单位与原版imv测试

2026-10-09按用户要求把公共鼠标滚轮连续距离从48改为8，轴符号保持转换，分数格不设下限，触摸板分支独立。Native同步按8连续单位换算一格120的v120计数；这项调整不保证使用格数的应用同步减速，极小分数的整数舍入仍未解决。协议依据为[Wayland指针轴说明](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_pointer)；上游没有规定一格必须为8，该值是本次用户指定的试用策略。

imv使用5.0.1-4、配方5.0.1-audit1，版本锁与构建回执的patches均为空。固定源码归档SHA-256为8949c1df4b933b1d324e02ce49f1834a4b73dd25fa8103579e0ed105149e080e；构建源码目录中的imv.c、viewport.c及wl_window.c与归档逐字节一致，未应用0.05鼠标缩放补偿。内部签名包SHA-256为29f01f9c16a57b3c29e4413dd2163fa122806f735e116b5b52f9cc25814c06b2；设备imv-wayland SHA-256为2afbe18f1c28864a677f1ee7c764e14925677e774144b34b24093a2b1867c1f2，与无补丁制品一致。无需生成新包或覆盖已发布字节。

最终Debug客户端选择1.0.15，使用本地testing供给vscode-cli-clean-r7-20261008；APK SHA-256为5d7e16a0dbb795b92def3e5a520e32f544a6844a0d2a24e5111ba5ffd1194276，安装后再次核对一致。保留原有9个Host媒体库，APK中的媒体字节与冻结的现有产物一致。窗口模块64项测试、模块边界及Debug构建通过；全库Rust格式检查存在其它既有改动的格式差异，本轮两处轴换算按格式器建议调整。覆盖安装未清数据，最终22.1秒基础smoke通过，rootfs/overlay仍READY。无补丁imv经应用中心完整签名重装事务返回Completed、已安装且索引成功；棋盘渐变测试图已按单文件方式上传。

动态验证未通过：当前应用中心空入口及显式测试图片启动均未取得有效图片Surface。最终Debug的显式图片启动已创建Wayland顶层，并收到Host的container_opened；45秒内当前Surface列表仍为空，未采集实际图片像素。清理时出现Android后台UID拒绝服务，测试脚本恢复前台后补一次检查，仍没有有效图片Surface；不能把后台拒绝、并行换装或启动的Command:TimedOut单独认定为图形故障根因。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 待查：区分后台限制与内容Activity未建Surface | 已创建容器，但当前Surface列表为空 |
| PRoot | 不改：没有错误系统调用或权限拒绝证据 | Guest已连接Wayland并创建顶层 |
| Linux公共环境 | 不改：保留无补丁签名包及原配置 | 实际二进制与原始构建摘要一致 |
| 共享平台 | 待查：核对容器请求至Activity的当前链路 | 请求成功不能代替实际Surface |
| 应用自身 | 不改：不恢复鼠标缩放补偿 | 公共滚轮参数已按请求修改 |

达到本轮停止线后结束补测；普通文本滚动未执行，整格/分数缩放、实体鼠标手感及完整输入Gate仍未验证。imv保持unverified，未证明可用或图片问题已解决；头显与Release未验，Release不在本轮范围。

本轮证据位于忽略的tmp/wheel8-imv/，包含独立测试APK、构建/安装回执、上游源码与字节码比对、当前窗口快照和启动日志。所有ADB调用经过scripts/adb-linux.sh；已对本轮两个测试顶层的精确WindowId请求正常关闭及显式强制停止，日志确认客户端断连，首个测试peer已退出；不处理其它任务的窗口。未使用的自有长文本夹具已按摘要核对后从设备与本地删除，保留已上传的标准棋盘测试图供后续测试。

## Full鼠标边缘与标题栏间隙静态交付

2026-11-18用户报告鼠标略微移出窗口平面即落到后方窗，正文与标题栏之间尤为明显。源码中正文命中止于实际边缘，标题栏或细柄的独立平面位于下方，两者之间有空档。本轮根据反馈和静态几何修订，设备指针轨迹待复验。

正文鼠标余量初始为窗局部4毫米。底部通道按正文与当前展开栏或收起细柄的水平重合范围延伸至控件中心，加入原1毫米薄碰撞处理，支撑面在原正文平面之后1毫米。当前已就绪正文、标题准入与既有可见性规则继续决定是否提供鼠标支撑。真实表面继续参与原投影差集和最近命中，支撑面只接收差集裁剪。命中通道保持标题栏接近，指针经可见按钮、标题和角标后由原交互接收。沿用SDK 6.1.9已有的碰撞API。联网核对的官方中文索引为6.2，用于核对通用碰撞与交互关系，实际版本以项目构建为准。[官方交互说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_3d-物体的基础交互.md)

Debug、窗口模块规格源码编译及模块边界共317任务通过。244项TODO及差异静态检查通过。Debug保留数据仅安装成功。单测与头显运行尚未执行。用户可用两个已有窗口，先在前窗正文各边轻微越界，再从正文缓慢穿过缝隙至展开标题和收起细柄。复验光标持续沿前窗移动，移远可切到后窗。点标题按钮时由按钮正常接收，点缝隙时不会触发应用或抓取。规格与执行范围见[实施Plan](../../plans/desktop/frame/back.md#正文边缘和标题栏之间的鼠标过渡)。

---

[前篇：鼠标跟随、惯性与滚动（1）](mouse.md) · [后篇：注视、鼠标悬停与控件反馈](hover.md)
