# 窗口身份、首帧与尺寸（3）

[首页、窗口与系统协作](README.md)

## 空间窗口应用名称

2026-10-05，B3110 / PICO OS6.2.0 / Android16/API36，Spatial SDK BOM6.0.0，
rootfs20260815、Mesa26.2.2；最终独立构建Debug APK大小835672933字节，SHA-256
`6daa3629dc030bfd44fe256d5ba8cc0cfafd09588c99ef4ff00d7f09e5f1a96b`。
正式实现见本地提交`7aebfc7`。未换签、未清除应用数据/rootfs/home，测试只删除自己的desktop/script和新建窗口。
APK为本轮窗口命名独立构建，未包含共享工作区仍在编写的拖放改动；冻结libmpv及本地公开Debug来源资产复用已有版本。

### 接口与真机事实

- [Activity.setTitle](https://developer.android.com/reference/android/app/Activity#setTitle(java.lang.CharSequence))
  与 [setTaskDescription](https://developer.android.com/reference/android/app/Activity#setTaskDescription(android.app.ActivityManager.TaskDescription))
  是Android公开接口。2026-10-05读取PICO中文官方索引（语料声明OS6.1）及
  [容器声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)，
  同版本SDK6.0.0公开接口未发现专用rename能力，不能据captionBar显隐字段推断改名。
- 实际Swan每个Linux容器为独立Task。同一终端的两个窗口分别保持`终端 · Name-A`、
  `终端 · Name-B`的TaskDescription label；焦点切换、SDK tagged restore、关闭互不覆盖。
  当前固件SystemUI实现读取TaskDescription label并处理变更；其制品只在本轮忽略目录分析，
  没有复制进Git。Task及系统实现证据仍不能代替头显导航栏最终光学显示。
- 客户端晚设置app_id、三次连续标题的最终值、用户home NoDisplay desktop的名称匹配，
  均经当前Provider及实际Task断言。Activity重建回执等待新的有效SurfaceView出现，
  随后相同WindowId、标题和Task名称保留；resize到1280×720后仍正确。
- Android侧受管PRoot peer的`/proc/<pid>/exe`实际是`libspatial_proot_loader.so`。
  该loader以首个NUL之前的argv[0]保留实际程序名；只读取这一字段并在前后校验stat starttime。
  真实peer可执行文件匹配本地Exec通过；不扫描/proc、不读取后续参数/环境，不沿进程树命名。
- Mousepad由真实StoreController启动并得到应用名；Terminal=true的Vim得到显式`Vim`名。
  终端派生且无desktop的Wayland测试程序使用自己的标题，不继承父终端名称。
  名称关联没有赋予额外关闭、parent或输入能力；这些事实不提升Vim或其它候选的兼容等级。

### 共享字段消费

|属性|定义者|传输|消费者|恢复点|证据|
|---|---|---|---|---|---|
|app_id/title/peerPid|Wayland模型与socket peer|同APK JNI回调→注册表|IO WindowNameController；标题250ms有尾更新|首次真实buffer后补发、app_id_changed与timer|晚到app_id/最终标题/实际peer Gate|
|applicationName/nameSource|本地目录、直接启动元数据、peer程序名|稳定WindowId注册表StateFlow|Linux/媒体Activity共用title与TaskDescription绑定；运行中列表|暂停态仍观察，重建重新消费快照，缩放不改名|Linux独立Task/重建/resize/restore Gate；媒体消费者代码审核，未单独做媒体名真机Gate|

### 验证与复现

隔离构建通过253项JVM单测、2项Rust元数据调度测试、模块边界与JNI导出校验。
最终APK完整Debug `--full --quick --loop-count 2` **56项通过**（144.2秒）：
包含G3 Vulkan/Turnip与OpenGL/Zink L1、方向hash/像素、geometry、parent、popup、subsurface、
关闭升级及开闭循环。本轮没有改GPU、frame或参考hash；前序其它APK曾有方向hash差异，
不能将这次通过解释为该差异根因已解决。GPU呈现没有升级为L2。
窗口命名专项 **18项通过**；本轮回归前已有2个窗口，专项保留，未批量停止既有会话。
原始报告保存在项目忽略tmp目录，不复制设备序列号或私有路径进Git。

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
python3 scripts/window_names_gate.py
# 独立构建的Debug产物可用项目内路径显式选择：
scripts/smoke-device-linux.sh --configuration Debug --apk tmp/window-names/app-debug.apk --full --quick --loop-count 2
```

专项使用现有guest-window-probe的metadata模式，首次使用前完整smoke负责stage最新probe。
头显最终导航栏名称/截断、实际系统最小化、Host媒体名称及Release尚未证明，P6-012继续开放。
当前保留Mousepad、Thunar窗口供用户查看应用名与标题。

Android Release未在该范围验证，当前实验使用Debug。



换签安装需卸载重装，`--allow-data-reset`授权脚本处理签名冲突并清除应用数据/rootfs/home，
之后重新安装离线环境。Release smoke仅做ABI/SDK、无Debug probe receiver、非DEBUGGABLE等
静态项；不会证明导航栏实际文字、头显清晰度、最小化/恢复、输入、保存、音频或长稳。

## 普通Arch桌面与空间窗口启动时序对照

2026-10-14按用户要求补充普通Arch Linux桌面基线，范围为原生Wayland应用在KDE Plasma/KWin和Sway中的映射时机，对照现有Debug1.0.29的Chromium153.0.8010.36-5启动证据。本轮仅阅读上游协议与实现并复用前次采样，没有新增设备窗口、改启动代码或构建APK；不是同硬件原生Arch速度测试，不能给出启动慢多少倍、净多多少毫秒或浏览器初始化5秒不可优化的结论。Arch发行版不单独决定窗口时机，桌面合成器与Wayland/X11路径须分别判断，不把此结论推广到X11窗口首次装饰或占位显示。

[Wayland官方xdg-shell协议镜像](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)规定：角色建立后先无buffer commit，收到并确认初次configure，之后提交buffer才满足mapped条件；映射允许显示，不保证当下可见。页面首次配置的宽高为0表示客户选择自然尺寸，并非本项目特殊等待。[KWin上游xdgshellwindow.cpp](https://raw.githubusercontent.com/KDE/kwin/master/src/xdgshellwindow.cpp)的handleCommit先核对isConfigured和surface buffer，再markAsMapped；[Sway上游xdg_shell.c](https://raw.githubusercontent.com/swaywm/sway/master/sway/desktop/xdg_shell.c)在map事件执行view_map，而非收到new_toplevel就把没有内容的窗口当作已显示。来源为访问当日上游main/master，实现对照不替代目标Arch已安装桌面版本与真实时延。官方GitLab协议入口不可读，使用协议仓库镜像；Arch Wiki的Wayland/PipeWire页被访问保护拦截，没有据其失败页面推断具体配置。

普通Arch Wayland可见内容的链为应用创建角色→初次配置/确认→应用绘制并提交首buffer→已有桌面合成器映射/绘制→输出。SpatialStudio在相同的首buffer条件之后，增加JNI上行→Android主线程→PICO容器打开→Activity/SurfaceView的Surface创建→JNI回传→Host EGL目标绑定/绘制→Android/PICO输出。普通桌面可以在收到角色时就建立窗口管理对象，这与实际内容可见是不同事件；该采样版本的SpatialStudio也在new_toplevel建立原生模型，但把PICO容器创建放在首buffer之后以取得自然尺寸和明确父子关系；后续已实现[旋转占位](#linux窗口旋转占位与首帧切换)，此处保留改动前的耗时基线。因此此前角色创建到首buffer约2秒是应用产图阶段，不能当作普通Wayland桌面已经显示而本项目额外扣住窗口的2秒。

| 阶段 | 普通Arch Wayland桌面 | 当前SpatialStudio | 优化判断 |
|---|---|---|---|
| 启动入口 | 桌面解析入口并启动进程 | 刷新包/desktop目录，重复离线文件核验 | 当前额外准备可按版本与代次复用 |
| 音频前置 | 音频由会话服务及客户端连接机制承担 | 首次音频等常驻命令Exit满3秒 | 退出等待不代表就绪，优先改实际就绪检查 |
| 进程初始化 | 原生系统调用、库/资源及图形初始化 | 额外PRoot跟踪，当前Chromium还有GPU失败回退 | 跟踪、资源和GPU成本尚未分开，不承诺倍数 |
| 可映射时机 | 初次配置确认且首buffer提交 | 同样等首buffer；不等网页加载完成 | 此门槛无凭空额外定时等待 |
| 首buffer之后 | 已有合成输出中映射并绘制 | 新建PICO/Android承载和Surface，再绑定绘制 | 当前约0.18～0.19秒整段，有并行准备候选 |
| 首窗尺寸收敛 | 首次配置与窗口管理规则决定，必要时再配置 | 自然尺寸首buffer后可能按空间预算追加resize configure | 评估更早传递建议边界，尊重客户尺寸与父子契约 |

前次普通入口首buffer到Surface约150ms、到Host首帧187ms，Linux链接入口对应147/177ms；这是当前链路整段实测，不是与普通Arch相减后的净差值，也不是PICO最终头显显示时延。典型桌面会使用已有显示输出，不需为每个Linux顶层窗另行创建Android Activity/SurfaceView，因此当前首次出图有真实新增串行承载步骤。若合法的非可见准备接口及稳定尺寸/父关系允许，可评估把容器/Surface部分准备与应用绘制并行；目前尚未证明PICO该准备方式，不能默认开启空窗、复用错误尺寸或破坏窗口身份来获得提前出窗。

另一个候选是首窗预算更早沟通：协议configure_bounds允许在初次configure之前发送建议边界，仍由应用选择适合的自然尺寸；当前new_toplevel的state.size=None，首buffer决定目标，超预算时send_resize_configure可能多一次布局和绘制。它不是每个首窗必然额外握手，也不阻止已有首buffer绘制；本次日志未量化其单独成本。只有核对Chromium/GTK实际消费及固定/父子窗行为后才决定实现，不能直接把所有首窗强行改固定大小。

目前优化顺序仍是音频固定退出等待、重复准备与链接转交、浏览器首buffer生成成本；约0.18秒的宿主承载优化属于较小项。若要比较一般Arch的绝对秒数，应使用真实原生Arch桌面，记录桌面/协议、CPU/GPU、浏览器版本与构建、配置/扩展、缓存冷热及同一测试地址，分别测角色创建、首buffer和实际呈现；本地WSLg/PRoot模拟器、跨架构浏览器或与头显不同硬件不能作为同条件净成本证明。问题P6.3-010-I11仍待定位，优化尚未实施。

## Linux窗口旋转占位与首帧切换

2026-10-14～15按用户要求实现无文字旋转占位，使用PICO Swan、Android16/API36、PICO OS6.2.0与Debug客户端清单1.0.32。保留单PRoot会话、单Smithay及既有GPU主路径；正常Chromium仍为153.0.8010.36-5，未改变其启动参数、个人配置或应用供给。占位只改善应用建立窗口后的等待反馈，不消除音频前置等待、PRoot或浏览器初始化成本，P6.3-010-I11继续待定位。已运行浏览器接收链接而未创建新toplevel时，不另建占位。

实现依据[Wayland官方xdg-shell协议镜像](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)：首个空commit可确认真实xdg_toplevel已开始配置，初次configure后客户确认并提交真实buffer才满足映射条件。窗口角色刚建立时app_id、标题、parent仍可能随后声明，因此以首个空提交请求占位，而非在点击入口或角色建立瞬间猜测未来窗口。占位是Host的等待界面，不向Guest提交假buffer，也不把它标作已映射。此前读取PICO中国大陆中文索引失败，全球中文/中国大陆英文回退也失败；全球英文[llms索引](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)声明OS6.1语料，直接容器/生命周期页面未能读取。本次复用既有open/resize/自定义Activity接口，以OS6.2真机验证行为，不宣称新增官方时序保证。

wayland-core在真实root的首个空提交经on_window_request(preparing=true)打开容器；已声明parent的窗口继续在父树内合成，不创建独立占位。Android LinuxLoadingView在原内容区域绘制深色圆角背景和浅色旋转弧，无“加载中”文字，动画只负责绘制。首buffer取得自然geometry及min/max后用同一WindowId和presentationRevision更新尺寸与约束，不关闭重开容器。应用等待或退出遵循原角色/关闭状态机，无定时模拟完成；诊断探针的10秒延迟仅用于稳定观察，未进入产品启动路径。

真实内容成功交换到当前Android Surface后，Native经独立onWindowFrameSubmitted传WindowId、不透明SurfaceHandle和presentationRevision；CompositorHost在主线程核对现存handle，再由WindowContainerRegistry核对generation/revision置contentReady。Activity根据该状态隐藏动画，同一窗口呈现真实Linux画面；Surface丢失和重建复位等待，旧端点回执不能使新端点提前完成。清屏、readback、容器OPEN与固定超时均不能代替真实首帧。Debug默认capture-window仍读取Linux Surface；新增显式capture-window-ui用Android Window PixelCopy读取等待UI，两种来源独立标记，依据[Android PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)与[SurfaceView](https://developer.android.com/reference/android/view/SurfaceView)，不可把UI截图当作Linux像素，也不可把任一截图当作PICO最终光学合成。

初验发现临时1712×963目标切到1920×1080时，逻辑尺寸已等于新尺寸，handle_window_resize提前返回导致EGL仍持有旧尺寸；现将物理目标resize与逻辑configure去重分开，首个临时Surface不反向配置客户自然尺寸。另一路并行工作补齐FBO实际尺寸校验，最终构建包含该公共修复。回归又发现客户紧接首帧从1600×900增长到1920×1080时，较早排队的自然尺寸覆盖了后来的resize；现统一在主线程按回调顺序更新/派发/清理pendingClientResizes，保留最新请求。两项均属于公共尺寸与异步请求语义，不按应用名称特判。

2026-10-14的Debug制品SHA256为2e3334396268a61cdf852221f5eaa1de639d2d9bb85cd23b809cc2b28ee527d3。该版本受控loading用例实际Android UI两帧可见不同弧角、无文字；同一WindowId从contentReady=false切至true，Linux Surface为1920×1080且四象限交界精确位于960/540，无比例失真；Activity重建后同窗恢复真实内容。loading-exit用例在未提交buffer时销毁角色，占位自动消失，窗口清单确认无残留。Chromium经应用中心正常入口实际1971×1378 Surface可见新标签页，等待UI在就绪后完全透明；保留原浏览器恢复提示，未恢复旧标签或清profile。该制品的证据不冒充后续版本全部复验。

2026-10-15回归基线制品02534b339ea3303930fdd8fb59b1add924d8a2666ae9f6855fc49409baba3483（同清单1.0.32，包含上述FBO修复）方向hash/像素、两轮全屏状态ack及前后Surface一致通过；自主几何测试确实检测到请求覆盖错误，立即停止矩阵并保留失败，不按原配置重复运行。修正后最终Debug制品SHA256为a4a2cb6a39b261002cae1c190f3b9cfe3c248d13c4cf686ab0908e71de5a6ba2，该构建含请求排序修复；安装后被并行微信会话的诊断Debug替换，因此不冒充已在a4a2制品完成全部动态复验。

后续复用并行微信会话的138793e1118d461ba68f84d511efd0638fb45964d6927aa2f8ed7820c47441b3诊断Debug，该版本包含同一占位与请求排序修正，另含显式按目标arm的临时shm源对照；本轮不设置该诊断标记、不覆盖安装或操作微信窗口。当前138793诊断Debug的loading用例再次取得两帧不同旋转弧、1920×1080四象限自然尺寸及同窗重建恢复；loading-exit在首buffer前退出后无残留，两项起止APK摘要一致，保留两个微信窗口；自主geometry resize与无反馈循环、单进程双顶层、显式parent单容器、popup真实像素变化/外点关闭、subsurface层级、stubborn显式强退及单轮多窗开闭全部通过。方向/全屏复用02534b基线证据，未在当前诊断版重复完整矩阵，不宣称同一最终制品完整smoke全绿。晚到父关系另以必要的三个测试顶层顺序完成设父、换父、清父、再设父和销毁，端点数量按3→2→2→3→2→2收敛；清父后保留相同WindowId/Guest，真实帧使重新独立的窗口退出占位，关闭后无残留。该小几何探针的640×360 Surface中，300×200圆角以外仍有buffer颜色；最小平面内的几何裁剪保持P6-007待核对，本项只通过端点/首帧状态，未宣称该截图的全部裁剪正确。

Chromium最终通过应用中心正常打开，真实app_id为chromium-browser，Surface1971×1378、contentReady=true；同一WindowId仅一次container_opened，约2.01秒后收到隐藏等待UI的事件，此数仅为单次开窗至内容回执间隔，不等于全启动耗时或保证收益。测试脚本原按chromium精确匹配而未找到目标，读取实际窗口身份后复用原窗完成检查，未重启重开。实际Surface浏览器控件截图已查看，完整页面仅在内存采样、不保留页面正文，随后正常关闭自建窗口。

主机检查：Rust格式及可在Host运行的workspace测试通过，保留一项原有ignored；Android合成器模块9项、窗口模块67项通过（含3项contentReady代次/关闭/重建测试），JNI导出、Debug构建及模块依赖检查通过。设备更新均同Debug签名覆盖安装，无卸载或清数据，rootfs/home保留；前次微信主入口恢复通过；本次更新后的恢复请求又被并行会话换装中断，当前微信窗口由该会话继续排查，不承诺文章子窗口的现场恢复。Release未安排，头显最终合成及实体操作体验仍开放。忽略目录tmp/window-loading-20261014保留本次有界测试报告、脱敏事件与像素，设备端本次截图/查询缓存按请求清理；只关闭本轮测试窗口。

---

[前篇：窗口身份、首帧与尺寸（2）](windows-2.md) · [后篇：文档保存与关闭请求](close.md)
