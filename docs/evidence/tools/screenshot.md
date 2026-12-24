# 原窗截图、标注与贴图（1）

[文件、剪贴板与截图](README.md)

## 当前应用原窗框选截图与PNG剪贴板

2026-10-17，按用户既定Ctrl+Alt+A实现共享宿主截图；QQ原生截图服务的触发与兼容状态独立记录，不以宿主能力冒充QQ原生功能修复。固定依赖沿用Android API36 PixelCopy、ClipData与AndroidX FileProvider，及项目固定Smithay0.7.0数据选择接口，没有增加桌面、PRoot会话或新空间窗口。官方依据为[PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)及[复制粘贴](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)。

WindowScreenshot在当前Activity内容范围捕获真实Surface/Window，冻结后在原树内添加按内容圆角裁切的遮罩与选区；鼠标松开以原始帧裁切PNG，不包含遮罩或操作提示。Esc、右键、失焦、尺寸变化或销毁取消；进入前释放Guest已按下输入，选区期间消费输入，保护透明frame及窗口身份。Linux应用与内置播放器均接入，外部Android应用及整个PICO空间不在捕获范围。

PNG编码与文件写入离开主线程，上限16MiB、最多2000万源像素；私有cache最多保留最近8张，以仅覆盖screenshots目录的FileProvider URI提供Android图像剪贴板。Wayland使用image/png不可变offer快照，文本与图片按请求MIME发送，所有offer共享最多4个后台写入、每次5秒超时；取消或失败关闭本次FD，不阻塞合成器，不记录像素或剪贴板正文。原有外部URI不读取与64KiB文字桥约束保持。

主机验证：窗口模块74项、合成器宿主9项检查、模块边界和窗口契约通过；有界传输4项覆盖512KiB数据、停滞读端超时、旧offer快照、MIME拒绝及并发上限。JNI37个声明与导出匹配，Debug构建通过。最终APK SHA-256为24ca0759b29ef57b59cdf951a347b0f0e455cfbeaa26a5db530b7bd96e8f85eb，使用当前blender-20261017-r1供给、客户端1.0.44及匹配冻结overlay；同签名覆盖安装保留rootfs、Linux home与应用资料，无Android Release。

已取得QQ正常入口1200×800主面板的原窗遮罩与蓝色选区实际Window像素；没有额外截图顶层，QQ进程与同一窗口保持。选区生成350×250 PNG、2239字节，SHA-256为3362b454b83699164669aeba6d264fe403cd4a4c699c7b12471cbcbc6a735297；只选取无聊天正文的主面板右侧。该次通过Debug向Activity分发组合键与拖拽，验证产品处理路径，不能替代实体键盘与头显最终光学验收。最终版正常入口复验取得相同PNG；另一GTK应用经标准image/png原始选择读取350×250、2239字节，SHA-256及全部字节与宿主PNG一致。Android剪贴板元数据确认单个URI项、无内联文字，原文字桥不误读该图片；其6项URI/文字契约检查通过。Esc取消后可再次进入并完成框选，QQ同一主窗口与进程保持。实体键鼠、QQ聊天框实际粘贴及Android跨应用粘贴仍由对应体验确认，不补写通过。

GTK验证程序的高层request_image触发既有gly-loader保护边界，不能据此认定剪贴板没有PNG；未关闭其保护，改用标准image/png原始选择读取核验传输，解码器兼容属于P6-017范围。内置播放器经正常应用中心入口创建，首次空视频区取得600×300纯黑PNG；后续两次在窗口不可见及请求恢复后均报告宿主Surface不可用，未取得控件或视频实图，不将空区域当作完整播放器截图通过，播放器路径保持待验证。此处没有新增PICO接口或窗口策略，也不推断固件缺少截图能力。独立验证窗口串行操作、最多QQ与一个探针/播放器共存；GTK与播放器自有窗口、Guest临时脚本/结果及本地QQ完整像素已精确清理，QQ留作用户体验验证，私有图片剪贴板缓存按产品有界保留。QQ原生截图审核、G0～G6及Release状态保持。

收尾快照仅保留原QQ稳定窗口与进程，当前visibility=0、Surface无效且contentReady=false；一次正常显示请求保留同一身份，但未取得恢复后的实图，不据此判定QQ退出或截图功能失败，也不补写窗口恢复通过。有效截图与跨应用传输证据来自此前该最终Debug版的活动Surface，头显重新聚焦后的实体操作仍待体验确认。

## 原窗截图编辑与独立空间贴图

2026-10-29，在当前原窗截图上增加Snipaste核心操作：Ctrl+Alt+A冻结当前内容，OpenCV识别矩形候选，悬停预选、滚轮选择包含区域或拖拽框选；松开后进入PhotoEditor，支持画笔、矩形、椭圆、直线、箭头、文字、颜色、粗细与撤销重做，再复制、保存或生成独立空间贴图。当前仅识别可见矩形边界，不宣称获取任意Linux工具包的控件树，也不截取其它Android应用或整个PICO空间。

目标设备为PICO Swan、Android16/API36、PICO OS6.2.0，固件指纹Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/20261022070807:user/release-keys；工程BOM6.1.9，沿用既有单PRoot、单Smithay及L1显示主路径。本轮使用Debug及既有本地testing供给，截图编辑/贴图及63项共享回归版本APK SHA-256为752263f77d3207c30ccbdd5c13b153731ffe05c4275ddbd5b6882eda8199988b；播放器取像修正版在本节下文单独记录。最终截图/播放器取像、Back及鼠标去重版Debug APK SHA-256为f251fcdd8b889344d13227badda60e38d470db5ed58e892dcc65b9cf119f224a，覆盖安装没有卸载或重建rootfs/home，设备与本地APK摘要完全一致，rootfs20260815保持READY；Android Release不在本轮范围。

开源复用固定为[PhotoEditor3.0.2](https://github.com/burhanrashid52/PhotoEditor/tree/v.3.0.2)与[OpenCV4.12.0](https://github.com/opencv/opencv/tree/4.12.0)。PhotoEditor提供实际绘制、文字、图层撤销重做及位图导出；捕获、工具栏、剪贴板、保存、空间窗口和生命周期由Host适配。没有安装额外Linux桌面或截图应用。两个Maven AAR的URL/hash/许可锁定在versions/manifest.json，MIT、Apache及OpenCV第三方许可随APK的screenshot-licenses资源分发。上游PhotoEditor AAR约148KB，OpenCV AAR中的arm64原生库约23.47MB、压缩约9.34MB；Android最终仍只打包arm64。OpenCV在显式截图后才加载，分析最长边1024像素的样本，最多检查4096个轮廓并保留256个区域加整窗；不连续观察屏幕，不引入常驻抓屏服务或新显示renderer。

官方依据包括[PhotoEditor构建与接口](https://github.com/burhanrashid52/PhotoEditor/tree/v.3.0.2)、[OpenCV Android接入](https://docs.opencv.org/4.12.0/d5/df8/tutorial_dev_with_OCV_on_Android.html)、[轮廓层级](https://docs.opencv.org/4.12.0/d9/d8b/tutorial_py_contours_hierarchy.html)、[Android PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)及[MediaStore](https://developer.android.com/training/data-storage/shared/media)。PICO中文索引与直接相关页面未取得可读正文，英文索引声明OS6.1；本轮复用固定SDK中已验证的Planar声明、Activity委托及带tag开闭路径，新增贴图能力以本次目标真机事实为准，不由网络失败推断系统能力。

编辑视图按原始选区像素布局，显示空间不足时只应用View显示变换；导出不包含遮罩、工具栏或缩放后分辨率。PhotoEditor的透明裁边选项会裁掉末行/末列，适配层显式禁用该裁边，保留原始RGBA尺寸。截图编码、轮廓分析、文件和MediaStore写入离开主线程；单次PNG最多16MiB、源帧最多2000万像素。复制使用最近8张私有缓存与窄FileProvider URI，并同步Wayland image/png；显式保存通过IS_PENDING事务写入共享Pictures/SpatialStudio，失败删除本次未完成行，不申请新的全盘权限。

框选失焦、尺寸变化、销毁及Esc/右键会取消；选区已进入编辑时视为未保存稿，PICO注视或IME导致的焦点切换保留内容，窗口尺寸变化或销毁仍结束本次编辑。源码既有失焦即取消在用户继续使用头显时中断了最初两次复验，未将这些中断记为通过；最终按连续手势进入编辑后，标注及输出完成。输入仅分发到本次编辑View树，Guest按键在捕获前释放；主键触摸与generic鼠标事件去重为单次完整手势，失焦或取消时清除按下状态；三项序列测试覆盖重复、非主键与取消恢复。Android Back由应用级BackInputCoordinator去重，取消截图后或关闭贴图后不把同一次平台回调传给底层应用。

贴图使用独立screenshot-pin容器、HOST_IMAGE来源、稳定WindowId与Host文件所有权。原始PNG独立于源应用窗口，显示按比例fit，支持窗口移动/resize、图片缩放、透明度、复制和保存；最多16张且合计6400万源像素。Activity配置重建恢复原WindowId、文件、缩放与透明度，迟到旧端点不能注销新端点。关闭精确清理本图，进程退出后不承诺恢复贴图；已显式保存的文件不随关闭删除。贴图复制另建剪贴板缓存，不能把即将删除的贴图文件URI交给Android剪贴板。

主机验证：完整Debug构建管线、627项JVM测试、模块边界、窗口/剪贴板/PRoot/renderer与后置JNI检查通过；最终鼠标事件去重与Back修正后，101项窗口与122项app测试及完整Debug管线再次通过。一次并行Gradle检查污染了增量DEX产物，初始APK缺少实际宿主类；隔离该缓存后串行重建，确认DEX含类定义并完成后续真机验证。OpenCV与媒体共享选定NDK的libc++，合并任务逐字节检查实际选入库，避免依赖顺序静默换掉媒体运行时。

真机专项通过：固定800×600嵌套矩形正确识别内外区域及整窗，候选数量受限；正常应用中心终端入口完成600×400框选，矩形绘制、撤销和重做后的PNG包含6068个红色标注像素，全部选区尺寸保持。另一张600×400 PNG含箭头与固定SpatialStudio文字，实际通过MediaStore写入共享目录并读取验证；没有将截图工具栏写进图像。矩形结果SHA-256为ee7fd8d10338a094b712cc709c313831b23f465beae7bbdee50d71669b3c249d。

同一源窗口创建600×400独立贴图，缩放125%、透明度50%及Activity重建后的值均保留；688×448宿主Window的PixelCopy取得真实箭头图像，外缘alpha0、内容中心alpha127。关闭源终端后贴图继续存在并可复制，关闭贴图后复制缓存仍逐字节可读。独立GTK客户端随后通过标准GdkClipboard image/png原始流读取600×400 PNG，4654字节，SHA-256为15f8f32979b87acc221c38ccec8f155805769bf12fc7a8223fd59ddc6e6e62fd；未绕过共享图片解码器保护或宣称所有应用高层粘贴均已审核。

截图编辑/贴图版本执行一次完整共享回归，63项断言通过，覆盖Turnip/Zink L1与实际驱动、方向/全屏像素、自然尺寸变化、双顶层、parent嵌入、popup、subsurface、强制退出与一轮关闭收敛。使用下列命令校验已安装APK摘要后跳过重装，保留用户正在使用的窗口；本轮未重复矩阵。

```bash
./scripts/smoke-device-linux.sh --configuration Debug --skip-install --full --quick --loop-count 1
```

播放器专项先从正常应用中心打开空播放器，再通过实际选择文件按钮、路径编辑/Go与可见列表选择既有公开Big Buck Bunny样片。第一版框选虽导出600×400 PNG，但RGBA全零，不记通过；视频位于独立TextureView，单独Window PixelCopy不能证明取得视频。修正版以原窗口像素保留控件，再通过既有TextureView.getBitmap读取实际视频帧，按真实窗口位置补在控件下方，保留黑边及内容小圆角；未有真实Surface更新或取像失败时明确失败，不生成空帧冒充成功。

修正版同一正常文件入口确认LIBMPV_ANDROID、1920×1080播放，定位公开片段后取得600×400真实视频截图，184043字节、4736种RGBA值、非空alpha，SHA-256为b0e1daa7619ec85123e7403ee47c8740a692331c88547097e2ee8fb04ed02de5。该变更只补截图读像，未替换播放、GPU或窗口模型；完整共享矩阵未重复，修正版针对播放器及Linux截图路径复验。共享smoke另补--skip-install摘要断言与探针所有权过滤：仅操作新增且实际appId为固定测试探针的根窗口及其明确嵌入子窗口，排除历史事件和用户应用；3项身份边界测试纳入主机总入口。

最终安装版本再次验证自有foot窗口的600×400标注PNG及6068个红色像素，截图Back按键与平台回调只取消编辑，源窗仍OPEN；贴图Back关闭后，将同一次平台回调投向源Linux窗口也保持源窗OPEN。同版播放器也通过Back按键/平台回调取消截图且保留播放器，随后重新框选取得600×400实帧PNG，185596字节、4881种RGBA值，SHA-256为986ca7022c3b14459fdd4eb644ad4cd1efa789e96960cf9da2674e493d64253a，人工查看为公开样片云层画面。所有测试窗口按记录的稳定ID关闭，没有遍历关闭用户应用。共享存储的本轮导出样图在读取字节验证后，按准确名称和MediaStore行ID删除；已知设备端PixelCopy捕获文件逐项删除，既有公开视频及用户文件保留。

实体键鼠手感、头显世界位置/光学观感、更多真实工具包控件吸附覆盖及QQ原生截图仍独立待验；不把本次图像边界识别、宿主像素或63项回归扩展为所有G0～G6与应用审核通过。

## 截图选区持续调整、精简贴图与快捷键设置

2026-10-29，用户反馈首次框选后及标注后都不能调整选框、常驻说明和贴图工具栏冗余、粗细滑块难操作、重做缺少反馈、文字不能调整大小或角度；要求默认F1截图、F3贴图、Shift+F3关闭全部贴图，以及设置→功能中的默认开启总开关、快捷键设置/删除/恢复默认。上述属于宿主交互与编辑模型，不归因于Guest应用或GPU；原P6-021范围按本节更新，头显观感仍单独确认。

实现保留整张冻结帧和同一PhotoEditor实例，裁切成为独立视口：蓝色选框四角及四边中点共八个手柄始终可调，选区工具可拖动范围，缩小再扩大不丢原始像素和标注。手柄重叠时选最近点，移动与边界约束由纯函数覆盖；导出时在整帧标注完成后裁最终选区。工具栏改用与管理页一致的中性浅色、深色图标与圆角，按选区定位且限制宽度，删除常驻说明；粗细改为有数值的加减档位。文字在选区中心创建，按用户补充要求直接在画面中拖动文本框四角缩放、上方圆形手柄连续旋转，不用固定角度/倍率按钮；文本本身可拖动，长按再次编辑文字，变换纳入撤销/重做；撤销与重做按有效历史启用，空历史明确变灰。

贴图保留图片与系统窗口操作，移除底部工具栏和透明度滑块；Ctrl+C直接复制并短暂提示“图片已复制”，Ctrl+S保存，Esc关闭，鼠标滚轮/双指缩放保留。编辑稿F3输出当前选区和标注，无编辑稿时F3显式读取剪贴板PNG或inline文字生成贴图；PNG URI只在该显式操作中有界读取，使用Application注入的既有HostImageDecoder隔离解码、密封输入/输出与同一保护，不在焦点回调读取文件，也不扩大为JPEG/WebP支持。关闭所有贴图只匹配正式HOST_IMAGE来源，不改变源应用窗口与用户文件。

ScreenshotPreferences经SettingsRepository原有单飞、Mutex和AtomicFile事务提交，缺省绑定为F1/F3/Shift+F3，显式null表示删除，保存成功立即生效，冲突拒绝且保留旧值；恢复默认在一次事务恢复三项快捷键并保留总开关。功能页复用Management控件，实际按键录入期间暂停产品快捷键，不记录按键正文。快捷键的修饰键精确匹配，跨窗口按下/释放由SpatialWindowHost持有同一状态，避免F3创建贴图后的抬键泄漏；主窗口通过既有bindLauncherContext委托Window.Callback并在解绑时校验所有权。

一手资料复核固定[PhotoEditor3.0.2](https://github.com/burhanrashid52/PhotoEditor/tree/v.3.0.2)的GraphicManager、DrawingView和Text实现，编辑/历史继续使用该MIT组件，未更换依赖或修改上游源码；显式读取图片剪贴板遵循[Android复制粘贴契约](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)，PNG保护沿用既有共享解码证据。没有新增PICO容器、Surface路径或Guest会话，空间主路径和SDK版本保持。

验证安排为自有foot编辑、播放器及设置页三个专项，独立用例串行，批量贴图同时最多两张，最终执行一次共享窗口矩阵。设备与固件、SDK及单PRoot/Smithay/L1主路径保持前节基线；仅Android Debug，覆盖安装没有清除数据。完整Debug管线、640项JVM测试（窗口112、app124）、模块边界与37项JNI导出通过；本轮专项及完整回归的Debug APK SHA-256为e366da6f247f7a948e753154967375cdd968b43829f24f4afb5e271c47877f44，验证时设备与本地产物完全一致，rootfs20260815保持READY。

最终编辑专项取得740×500选区：四角/四边中点的纯几何与小选区命中覆盖通过；真机在标注前拖左上角、标注后拖右下角扩大，选区外恢复的像素与原帧一致。矩形红色像素3036→撤销0→重做3036；粗细加减按钮通过。文字在画面中拖角缩放到1.299998倍、拖上方圆点连续旋转至37.50001度，撤销旋转恢复0度、重做恢复原角度，原位蓝色文本框及手柄的实际Window像素确认；导出不含选框、手柄和工具栏。F3生成740×500独立贴图，Ctrl+C输出同尺寸PNG且按钮数始终0，Esc关闭贴图。此前同实现的剪贴板F3和两张贴图Shift+F3关闭已通过；最终版再次成功从PNG剪贴板创建贴图，但第二次触发时Android明确记录UID失焦拒绝读取，保留该系统限制，不用后台权限或缓存冒充当前剪贴板。

同一最终版本正常应用中心进入LIBMPV_ANDROID、1920×1080公开样片播放；列表IO未完成和路径框失焦的尝试不算文件选择通过。截图专项随后使用既有Debug服务固定同一已授权视频来源，按Window实际蓝色边框定位右边中点，将600×400扩大为660×400。正在输入的文字无需先点添加，F3直接提交并生成贴图；从贴图Ctrl+C读取真实PNG206124字节、5545种RGBA值及文字标注，SHA-256为46a98b6a1b45343285d585481d2336fac371e78b9056ce81c00228f4005fd851。此项证明截图/编辑/输出路径，不扩大为播放器选片UI或完整媒体Gate。

设置通过正式保存导航器进入“功能”，Window PixelCopy确认总开关、截图F1、贴图F3、关闭所有贴图Shift+F3、各行删除和末尾恢复默认；检查图仅以统一浅色底呈现，原PNG不包含系统毛玻璃，不能替代头显光学合成。实际点截图快捷键，弹窗接收原生F2按键并显示F2，点确定后持久值为132:0；实际删除后为null，实际恢复默认同时恢复131:0/133:0/133:1；实际关闭再开启开关通过。最终保持开启和三项默认值。Debug导航只绑定自身View上的弱引用/回调，继续经过真实UI触摸和按键，不替换产品设置状态。

最终同版执行一轮共享窗口回归，63项通过、0失败、261.1秒，包含GPU/驱动、全屏/resize像素、双顶层、parent、popup、subsurface、强退和一轮正常开闭收敛；仅操作正式探针身份的新窗口，测试自有窗口按稳定ID精确关闭。原始临时截图与探针源码清理，不保留意外进入自有终端的输入正文；固定公开样片、用户文件、配置和其它窗口保留。实体键鼠手感、PICO世界中的最终光学观感及QQ原生入口仍独立待验；没有Android Release或应用管理员审核结论。


交接核对时，另一项同工作区任务已将本地和设备更新为02c4c7b34df0779874610c1e64e71a789f5b87a0f1047110249081449bc7b620；保留该更新，不反向覆盖。当前APK的DEX类定义及带实现方法确认仍包含ScreenshotEditor的拖拽/文本手柄/导出、连续文字变换、快捷键匹配与贴图Ctrl+C/Esc实现，设置仍为开启及F1/F3/Shift+F3；窗口模块编译产物与本轮验证时保持同一构建时间。该项是组件和设置核对，本会话没有对后来更新的包再次执行整套回归；上述640项与63项结果严格归属于本轮验证版本。

## 主页面排除截图与选区下方独立工具浮层

2026-10-29，用户要求主页面排除截图，并将编辑控制栏放到选区下方的SDK独立浮层，略高于目标图层，避免大选区时控制栏遮挡图片；随后明确组件应与内置播放器文件选择相同，不必名为Subwindow。问题和停止线为：默认/自定义截图键不能捕获管理页，Linux及播放器编辑工具始终跟随选区下沿且可越过父窗，文字、历史和关闭路径保持可用；不扩展任意PICO应用截图，不重复演示图片/视频和完整共享矩阵。

固定Spatial BOM6.1.9与项目知识选择6.1，使用spatial-sdk-guideline及现有窗口证据；当前会话没有可用PICO知识MCP。官方中文llms未取得有效正文，按有界回退使用官方精确版本API和本地同版制品核对。[Subwindow6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-subwindow.html)仅提供左右侧栏；[SpatialPopup6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)支持相对锚点定位并使用固定空间前景偏移，正是现有播放器文件选择的组件。本轮复用该组件和SDK默认层级，不声称另设了可调景深或已经证明头显中的最终层距。

管理窗bindLauncherContext只保留贴图/关闭贴图的按键委托，不创建WindowScreenshot；捕获动作按调用方能力过滤，默认和自定义绑定均拒绝，录入快捷键仍走原暂停机制。Linux和播放器通过Compose状态持有编辑稿，工具与文字输入移至独立SpatialPopup；位置使用同一父窗口像素坐标，锚定选区下沿加8dp，clippingEnabled=false，选区触底时不翻转到图像上方。浮层按工具/文字行调整高度，非文字时不抢键盘焦点；文字输入使用自身窗口令牌管理IME，按精确编辑稿所有者路由按键，取消、resize及源窗销毁同时退役浮层，不改变单PRoot/Smithay或GPU读像路径。

完整Debug构建、模块边界及后置37项JNI检查通过；最终增量构建再次通过126项窗口和126项app JVM测试。新增纯函数覆盖整窗选区下方越界、选区扩大跟随、窄窗宽度及文字行向下增长；快捷键测试覆盖无捕获能力时默认/自定义排除。最终Debug保留数据覆盖安装，本地和设备APK SHA-256均为8cc5ef1941bd2846ab0f591c551d17dfe7046e75e4aae659ae78eb7d8c7ce63c，应用数据未清除。前节640项/63项共享矩阵保持各自APK范围，本轮没有重复完整矩阵或播放演示素材。

真机主页面通过正式设置导航进入功能页，默认F1及临时自定义F2均未产生SelectionView或ScreenshotEditor，随后恢复原快捷键。自有空白foot通过正常Guest启动链取得600×400编辑稿，工具栏1192×112px，实际原生根与源窗不同，位置(104,520)等于预期；矩形工具扩展后1192×208px。拖蓝色左上/右下手柄扩大为2148×1200整帧，浮层位置更新为(24,1240)，实际WindowManager坐标与预期相同，已超出源图下沿。源窗口实际PixelCopy人工查看保留选框和矩形标注，控制栏没有嵌入图像；排除选框边缘后的下部内容区域浅色控制像素为0。

随后只从正常应用中心打开一个空播放器，不加载图片或视频；同类浮层独立根、实际(80,496)与预期位置一致。点击浮层按钮完成矩形、撤销后重做可用、重做后历史恢复；打开文字行后高度112→224px且锚点不变，固定文字经实际输入框与添加按钮进入画面。Esc取消后编辑稿结束，原生浮层rootId也从已附着根集合消失，源播放器保留，随后仅关闭本轮播放器。

诊断中首次检查因Debug工具仍反射旧screenshot字段而触发NoSuchFieldException，已改为带Debug门控的类型化访问，并在上述最终版复验；没有将这次崩溃记为通过。另一次编辑在检查前被复制结束，未记为浮层完成证据；后续不再主动show-window，以减少和用户并行使用输入相互影响。像素检查初版把选框底边手柄的100个白色内部像素计入工具栏，实际位置均位于最后5行；改为排除边框后在同一已保存图像复核为0，没有重开窗口重跑已通过的整帧用例。

所有本轮自有源窗口按稳定ID关闭，源窗口PixelCopy缓存和临时探针/图像逐项清理；原有用户窗口和文件保留。最终设置保持开启及F1/F3/Shift+F3，恢复前后值一致。实体键鼠、头显中具体层距/触达观感、QQ原生截图入口和Android Release不在本轮通过范围；G0～G6及应用审核不扩大。

---

[前篇：文件关联、多选与软链接](links.md) · [后篇：原窗截图、标注与贴图（2）](screenshot-2.md)
