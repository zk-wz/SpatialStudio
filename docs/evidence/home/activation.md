# 快捷方式、托盘与最小化（1）

[首页、窗口与系统协作](README.md)

## PICO 系统应用库固定快捷方式

2026-12-16，Swan 6.3.2，SpatialStudio Debug。用户在应用详情点添加，未出现系统确认或新图标。经 scripts/adb-linux.sh 一轮只读查询 HOME、CONFIRM_PIN_SHORTCUT、快捷服务及对应组件，未启动应用、未重新发请求、未改变设置。默认桌面为 com.picoxr.launcher，固定确认由 com.picoxr.systemui 1.6.17（1039473532）的 ShortcutConfirmActivity 处理。系统快捷服务中工作台没有快捷条目。未捕获此次点击的确认日志，无法断言本次点击走到了哪个分支。

定向静态核对当前固件组件。确认页在有效请求中读取 ShortcutInfo 的发布包名，只有 tech.sanway.store 进入后续处理，其余直接结束。即使系统报告支持，工作台也无法经此确认页固定。应用库的快捷方式同步只保留已固定项，发布动态项本身不能替代固定。[Android 接口](https://developer.android.com/reference/android/content/pm/ShortcutManager)返回 true 也不代表固定成功。

应用库对 MAIN/LAUNCHER 入口按包名、类名和来源去重，逐项构造指定组件的普通应用入口。当前组件中的 ak.h、ak.f 对应扫描与构造，xj.a2、ak.g 的普通应用卸载分支以包名删除。由此推断[同包别名](https://developer.android.com/guide/topics/manifest/activity-alias-element)有机会展示多个图标，但不能保证从系统卸载入口时保留工作台。独立包名的启动器可分离卸载范围，用户已选择独立启动器方案。未执行卸载。此次只读结论限该版本，未验证 Release。系统 APK 及临时分析文件不入库。

2026-12-16 独立启动器随工作台 Debug 交付后，用户手测确认功能有效。未逐项反馈冷启动、窗口召回、卸载及重新添加结果，未执行 Agent 动态测试。

## 系统Dock召回窗口的实际路径与权限

2026-10-31，目标只读复核为PICO Swan、ro.build.display.id=6.2.0、Android16/API36；项目BOM6.1.9保持。本轮不构建/安装APK、不启动或关闭窗口、不模拟点击、不改系统设置、权限或调试属性，窗口预算0；Android Release、G0～G6和应用审核不在本轮范围。问题是查明系统导航栏召回已运行应用与SDK复用开窗为何不同，成功证据为当前固件的调用链、选项传递和服务端权限边界；最终空间重算条件单独区分。

只读读取当前SystemUI及相关系统JAR，在项目tmp内作定向DEX检查。SystemUI为com.picoxr.systemui、versionName=1.6.17、versionCode=1035919219；导航栏Dock属于此组件，不是单凭Launcher包名判断。仅保存独立事实和校验摘要，不把系统APK/JAR、反编译源码或机器枚举入Git。

| 当前文件 | SHA-256 |
| --- | --- |
| SystemUI APK | b5166107216629a1bae9f9645ebb1389bf01906098b896fb7f03584ce947e5fc |
| pico-ext-framework.jar | 37ba0238235440fb42720930bf938d18d74d19c65e0266f0deb443220010e6d7 |
| pico-ext-services.jar | 31e96f9d8860a0b19aca3efc99863708109a1648a0c30ab9aefcfd8b51bdfb40 |
| services.jar | d3b5128eb638eeffa545668408711ffbae236b7a753bbb09d5ee3ad9c2773c87 |

已确认的调用链：DockViewModel在应用有既存容器时，从运行容器信息选中实例，读取其taskInfo.taskId，创建ActivityOptions.makeBasic，使用android.app.SpaceActivityOptions.setCallerTaskId写入Dock自己的Activity任务ID，再调用android.app.SpaceActivityManager.startActivityFromRecents(targetTaskId, options)。长按菜单打开指定容器共用此入口。没有既存容器或该调用失败时才回退普通启动Intent；因此不能把新启动分支的enter_from=click_dock当作已运行窗口召回的通用开关。当前APK混淆后的关键定位分别为ci.l0（应用打开）、ci.m0（指定容器打开）、ch.e.f（容器调起）；仅作本文件hash范围内的查找线索。

系统扩展SpaceActivityManager把options.toBundle传给ActivityTaskManager的startActivityFromRecents Binder入口。当前services.jar的ActivityTaskManagerService.startActivityFromRecents在操作任务之前强制检查android.permission.START_TASKS_FROM_RECENTS；当前设备dumpsys package permissions报告该权限保护级别为signature|privileged|recents。只读UID分类确认SystemUI运行在系统UID，SpatialStudio为普通应用UID，项目没有该权限授予；普通APK添加uses-permission不会自动得到此授权。本轮没有尝试调用受保护入口、申请系统角色或绕过权限，不能声称已获得普通UID调用的运行成功或拒绝回执。

2026-10-31按用户“普通应用可用才实施”的条件继续确认实际权限：先由dumpsys package -h发现正式check-permission入口，再执行下列只读查询。SpatialStudio的START_TASKS_FROM_RECENTS返回-1（PERMISSION_DENIED），同一包的INTERNET正对照返回0（PERMISSION_GRANTED），证明查询链有效；包状态为普通应用、非SYSTEM/PRIVILEGED且没有该权限授予。Android16[权限定义](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/res/AndroidManifest.xml)也标为signature|privileged|recents及隐藏SystemApi；缺少平台签名、受信任特权安装或系统Recents身份时，普通用户安装APK不能通过uses-permission或运行时弹窗取得。条件不成立，不改Manifest、不实现该系统调用，不为权限查询重装/启动应用或创建窗口，结果保留tmp/dock-permission-check.json。

```bash
./scripts/adb-linux.sh shell dumpsys package check-permission android.permission.START_TASKS_FROM_RECENTS com.zkwz.spatialstudio 0
./scripts/adb-linux.sh shell dumpsys package check-permission android.permission.INTERNET com.zkwz.spatialstudio 0
```

SystemUI/Launcher的包级check-permission也返回-1；不能把此包级授予结果解释为系统UID不能调用。前述Dock路径与系统UID身份已独立核实；包权限授予、Binder调用者身份检查和Recents特殊授权属于不同判断。本轮不使用shell权限身份冒充应用调用结果，不以adb查询成功声称普通APK能调用受保护入口。

服务端任务恢复路径在moveTaskToFrontLocked前调用扩展updateContainerCaller。SpaceActivityTaskSupervisorImpl读取选项内callerTaskId，找到真实调用任务，再由SpaceTaskImpl/SpatialContainer.updateCaller将其转成callerContainerId与callerPkg，随容器信息传递。因此Dock路径确实附带调用来源，区别于仅凭目标ID及tag复用开窗。定向方法中已确认上述操作；ActivityTaskSupervisor的常规反编译未完整重建复杂控制流，补用simple模式核对调用顺序，不以错误输出的伪方法体作运行证据。

本轮日志缓冲区没有匹配的RecalcTransform/NormalContainerRecenterNeeded点击事件，未要求用户重新点击；实际移动差异仍引用[既有管理页对照](manage-2.md#spatialstudio管理页面)：Dock触发RecalcTransform=true、NormalContainerRecenterNeeded=true，普通任务调前保留原坐标。当前静态结果证明调用及权限不同，没有证明callerTaskId是重算的唯一条件，也没有定位最终引擎的全部视野/遮挡/距离判断。需精确对应一次操作时，可围绕用户对同一既存窗口的一次Dock点击采集DockViewModel、ContainerMgr、任务调前、callerContainerId/callerPkg及重算标志，并比较窗口身份、尺寸和实际空间位置；没有新证据时不重跑普通调前变体或开窗矩阵。

当前停止线已达到：Dock使用受保护的系统任务恢复入口，当前普通APK不能直接套用，Shared Space公开召回能力仍受限。公开SDK边界及后续所需PICO支持见[桌面集成调研](../../research/runtime/desktop-integration.md#shared-space窗口召回视野的sdk边界)。结束清理本轮系统APK/JAR、临时源码及工具下载，保留脱敏调查摘要；系统与产品运行状态没有更改。

## 原生最小化转接系统窗口

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9、客户端清单1.0.56，使用Android Debug及既有本地testing供给；未清应用数据、rootfs、Linux home或Tabby配置，Android Release不在本轮范围，G0～G6及应用审核状态不变。

用户报告应用原生最小化后窗口残留且无法点击，随后明确为Tabby，并报告后续打开持续加载。共享合成器原先未覆盖Smithay的minimize_request，标准xdg_toplevel.set_minimized被默认忽略；这确认了协议桥缺口，不能独自证明Tabby后续加载故障的根因。临时GTK标准标题栏旧版对照中，“−”按钮未收起PICO窗口；Mousepad空白窗口只有关闭按钮，未作为原故障复现证据，两者均无私人内容。

实现通过wayland-core→native-bridge→CompositorListener→CompositorHost→SpatialWindowHost传输已提交显示根的WindowId及presentationRevision，回到同一主线程队列核对仍存活的Linux端点；嵌入对话框归实际父根，其它独立窗口保持各自身份。Shared Space使用对应独立任务根Activity的moveTaskToBack(false)，不缩小Guest geometry/buffer、不发close、不销毁Guest；生命周期和容器真实回调负责失焦、Surface与渲染节流，恢复复用原非空tag。未知WindowId、关闭中、恢复中、旧显示版本及失效Activity拒绝；最小化返回值只代表系统请求结果，不提前伪造隐藏状态。

官方[6.1.9最小化API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/minimize-window-container.html)要求已有Stage，固定SDK实现亦检查该条件；不能用于本项目Shared Space。Android[任务后台接口](https://developer.android.com/reference/android/app/Activity#moveTaskToBack(boolean))保留任务内Activity顺序；[Wayland协议](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)将set_minimized交给合成器，客户端没有对应的unset_minimized请求。中文llms.txt入口本次返回HTML，直接相关中文Markdown和6.1.9 API已核对；未复制动态语料。宿主最近任务列表不能稳定枚举每个PICO独立任务，最初加入的appTasks查找已移除，保留精确端点和isTaskRoot校验。

最终固定Debug APK SHA-256为b038ba14bf6b799a2c240e0707960faf9c5786a752d2ebc350efb9a55ba6f72d，覆盖安装保留数据。GTK真实“−”按钮经实际Wayland请求成功触发系统后台：目标Activity由RESUMED进入CREATED，可见性2→0，未退出；管理页显示入口恢复原WindowId/tag/generation/peer及同一Android任务，尺寸800×509不变，真实Surface已重新创建。恢复后点击固定测试按钮，客户端回执及PixelCopy实际图像均确认文字变为Restored input works；旧显示版本及未知WindowId拒绝。早期检查被另一instrumentation结束时的系统进程重启打断，未计为功能通过；后续按用户要求间隔两分钟再补受影响项，不操作其它会话或运行整套开窗矩阵。临时GTK源码、标记及自有窗口已清理。

Tabby原位及普通入口诊断中，Host记录OPEN但contentReady=false，Android Window截图为宿主旋转占位，Guest Surface截图全透明；“显示窗口”请求复用原端点并取得真实焦点，仍未取得内容帧。新增无标题正文的原生拓扑事实确认configure_acked=true、surface_ready=true、has_buffer=false、presented=false、lifecycle=Creating、visibility=Focused。原串口serial黑名单仍存在，窗口配置的保存尺寸有效且无minimized字段；官方固定版本只保存边界及maximized，尚无依据重置配置或归因于最小化持久状态。最小化桥不能自行补造客户端尚未提交的内容帧。

限定诊断只在当前Tabby1.0.238-5的普通参数后追加一次--disable-gpu，保留原profile与全部保护配置，实际很快取得1414×959内容帧；在该诊断实例的真实Tabby“−”按钮验证系统隐藏及同WindowId/tag/generation/peer恢复后继续有内容帧。仅截取右上窗口控件，未保存终端正文。该结果说明首帧等待与图形启动路径相关，不证明GPU驱动的具体失败点，也不把软件模式作为GPU Gate通过或自动写入产品默认值。

为区分图形缓存与图形执行路径，停止诊断实例后，将GPUCache、DawnGraphiteCache、DawnWebGPUCache原目录原位移至本轮私有备份，保持其它配置不动；普通入口在30秒观察内仍无首帧。停止该实例后删除本轮新缓存并精确移回三个原目录，备份目录已移除，原配置未改。官方构建未开放--inspect本机端口，限定调试未取得应用内部状态；对应实例已结束，临时ADB forward已移除。普通入口已按上节修正ANGLE后端并复验，未将软件设置写入默认值；I02与I06的已解决结论来自最终普通入口，包内CLI更新及审核独立开放。

主机完整scripts/build-linux.sh --skip-bootstrap已通过（含Rust/JVM、Debug、模块边界、JNI导出、包分页与19项Mesa等待边界），相关窗口/合成器182项JVM通过。后续移除不可靠任务枚举及补充无标题正文的原生拓扑事实后，相关Debug构建、格式与模块检查通过；固定副本经ZIP全量校验，规避共享APK被并发重写时的一次安装解析失败，失败时未清数据。最终冻结APK与设备base.apk摘要一致，专项后crash buffer为空；最终普通Tabby实例的原生按钮收起/同身份恢复/设置点击也已通过，见上节；系统自身最小化/恢复入口的佩戴体验、嵌入子窗及其它应用完整矩阵仍未证明。

## 浏览器安装后的默认关联与设置页切换

2026-10-15，PICO Swan、Android16/API36，固件增量20261013025840、Arch Linux ARM20260815，保持单PRoot与Smithay。用户要求当前及未来浏览器安装包自带缺省默认浏览器初始化，并允许浏览器设置页重新选择。当前最终供给Chromium153.0.8010.36-7、Firefox157.0.1-4、客户端1.0.35；供给、输入锁及规则见[安装后策略](../../../AppCenterServer/docs/validation/browser-defaults-validation.md)。两款主ELF与既有版本一致，未扩大既有内部沙箱降级。

### 安装身份与明确默认项

两款新包携带各自的标准PostTransaction钩子，公共算法检查XDG明确默认项，缺省才初始化，不把临时回退到ChatGPT当作用户选择。HTTP、HTTPS与HTML已有有效项保留，仅补缺；专用协议不改。Chromium包装设置CHROME_DESKTOP=chromium.desktop，修正上游chromium-browser.desktop与实际Arch入口不一致，依据为[匹配版本源码](https://github.com/chromium/chromium/blob/153.0.8010.36/chrome/common/channel_info_posix.cc)。

Debug1.0.34的真实签名升级完成，两款版本6/3及两个ALPM钩子执行记录均核实，当前用户Chrome默认保持；但独立复验发现钩子按UID反查先命中Arch的alarm账户，错误HOME写入失败。此前只检查切换后UID1000，不能证明用户和HOME正确。修订7/4改为按spatialdesktop查询并核对UID1000、/home/spatialdesktop，再runuser执行；修复源码的真机root入口返回preserved，实际桌面用户Firefox选择保持。最终Debug1.0.35已完成真实签名升级，实际版本为7/4；两项ALPM安装后钩子执行记录已取得。复验实际已安装的两个root入口均返回preserved及成功终态，用户名、UID与HOME为spatialdesktop:1000:/home/spatialdesktop，原Chrome默认与codex关联保留。

### 功能与原生改选

Arch构建域11项检查通过，使用真实xdg-utils覆盖空默认、已有选择、部分配置、失效入口、系统默认、GIO关联和手动改选后的保留；包内钩子生成与锁定亦通过。设备独立配置中，Chromium和Firefox各自初始化HTTP/HTTPS/HTML成功；随后调用另一款规则仍保留原选择，codex专用关联不变。普通用户配置检查与root安装入口分别取证，不互相替代。

Debug1.0.34正常入口取得Firefox画面；用户开始使用该窗口后予以保留。独立Firefox临时profile打开设置页，实际点击Make default后，桌面用户三项默认均变为firefox.desktop。设置页前后1600×1215 PixelCopy SHA-256分别为`e5d10d89259e75e80cabf0b80c07b04dfacc7505e176ba8f03e5f7143968fb68`与`c1ec3cd318e71bb97366e20e5c06237531d69d0783111d348f201faf06580c67`。临时窗口已正常关闭，图形检查期间保留用户正在使用的原窗口；后续必要Debug覆盖重启会话，HOME及个人资料保留。

Chromium独立配置取得正常画面及原生设置页，随后当前全部窗口Surface暂不可用，按钮目视操作停止。改用Chromium自身make-default-browser入口，返回0，HTTP/HTTPS/HTML实际恢复为chromium.desktop，codex仍为chatgpt.desktop；原生入口直接调用SetAsDefaultBrowser，依据为[同版本实现](https://github.com/chromium/chromium/blob/153.0.8010.36/chrome/browser/chrome_browser_main.cc)。此项证明原生设置默认动作，不能写成Chromium按钮目视验收；最终修订的主程序与包装相同，安装路径另行验证。

最终本地供给browser-defaults-20261015-r2包含375固定包、20下载入口及18完整合集；全体公开合集的签名、整体/成员、数据库与基线核验通过，目录与文件服务均ready=true。Debug1.0.35构建、模块依赖及183项应用/目录测试通过，同签名覆盖dataReset=false，rootfs20260815与HOME保留；原生设置动作证据来自相同主ELF及包装的1.0.34，最终安装策略在1.0.35单独复验。最终已安装版本的两款空配置初始化与交叉保留再次通过；临时profile、脚本与本轮查询缓存已精确清理。Chromium按钮目视仍未完成，Android Release与完整GPU/媒体矩阵不在范围。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：沿用当前UID与权限 | 标准用户默认配置可正常读写 |
| PRoot | 不改：保留原进程和路径语义 | 按明确桌面用户切换已实际通过 |
| Linux公共环境 | 修复：包内仅补缺，并使用正确桌面HOME | 原始alarm与桌面用户共享UID1000 |
| 共享平台 | 不改：沿用统一签名包事务 | 包内标准安装后钩子承担安装策略 |
| 应用自身 | 修复：Chromium声明实际desktop身份 | 原生设置动作已选中正确入口 |

---

[前篇：应用列表、设置与管理页（2）](manage-2.md) · [后篇：快捷方式、托盘与最小化（2）](activation-2.md)
