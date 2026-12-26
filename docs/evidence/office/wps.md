# WPS 启动、中文、滚轮与弹窗

[办公、文献与桌面工具](README.md)

## WPS 启动无窗口

2026-12-22，PICO OS 6.4.0（20261221031107），Debug 1.1.2，测试清单 1.0.69，WPS Office 12.1.2.26885-1。用户在应用中心点击打开后无窗口。通过仓库 ADB 入口读取已有事件、进程和会话日志。20:37:07 和 20:37:41 两次 /usr/bin/wps 分别在 161 和 98 毫秒后结束。xwayland-satellite 0.8.3 已连接 Xwayland 26.1.0，进程仍在，未见 WPS 主进程。Xwayland 报告 GBM 初始化失败并回退到软件加速，无法据此归因，G6 未通过。

20:39:06 通过 Debug RuntimeProbeService 的 LAUNCH_ARGV 沿用套件启动器和现有显示，临时在管道中去除厂商 Bash 脚本对启动命令的输出重定向。128 毫秒后脚本返回 0，无主程序错误信息，未观察到 WPS 进程留存。原脚本固定 exit 0，不能反映实际程序结果。

20:42 使用同一 Debug 服务进行一次主程序诊断。沿用套件启动器的显示、认证及厂商脚本的模式选择，直接运行 wpsoffice /prometheus，临时设置 LD_DEBUG 的 libs、versions 和 files。退出码 255，加载器在进入主程序后尝试打开 /libkbaseconfigcenter.so，返回 no such file。设备上该库实际位于 /opt/kingsoft/wps-office/office6。对照同一版本 ARM64 ELF，getpid、sprintf 和 readlink 调用使用 /proc/%d/exe。SRT 仅对 /proc/self/exe 返回 Guest 程序路径，当前 PID 的数字形式走宿主链接。临时诊断目录已删除。SRT 已统一当前数字 PID 与 self 的 exe 链接读取，其他进程仍走内核路径。SBK 本机 Debug 与 checkModuleBoundaries 通过，20:44 保留数据覆盖安装，回读头显 APK 确认清单 1.0.69 及 WPS 入口。未再次启动，待复验应用中心打开，未证明后续加载和出窗。

20:47:13 用户在上述 Debug 再次点击打开。应用启动器 226 毫秒后退出，报告 0。Xwayland 与 xwayland-satellite 仍运行，合成器记录适配器连接，未见 WPS 顶层窗口或持续运行的主程序。启动器仍隐藏子进程状态，无法从本次点击判断是否仍是同一加载错误。

20:48 加载器已从 office6 目录加载 libkbaseconfigcenter.so。系统 libfontconfig 使用的 FT_Done_MM_Var 在套件 FreeType 中缺失，套件 CEF 的 libm 符号版本低于系统库需求。临时预加载系统 libm 和 FreeType 后出现 1049×635 首帧，随后退出 139。切换 GDK 会话类型未改善。GDB 在 vfork 停滞，清理后改由临时父进程跟踪本次启动。SIGSEGV 落在 libkccservice.so 调用 if_nameindex 后读取返回指针偏移 8 的指令。相同普通用户单独调用返回 EACCES。沿用本机旧有 RTM_GETADDR 与 SIOCGIFNAME 证据，网络观察库在该错误下提供有地址的真实接口。临时脚本和设备诊断输出已移除。

20:56 未显式传入清单的本机 SBK Debug 构建和模块边界检查通过，覆盖安装并回读头显 APK，确认清单 1.0.69。通过 Debug LAUNCH_ARGV 将该 APK 中 WPS 主入口的完整 execOverride 交给普通 GUI 启动器，使用原已安装包。首次启动窗口 OPEN，Surface 有效，contentReady 为真，定向截图确认中文正文、勾选框及按钮均已绘制，超过 30 秒未复现退出。该次验证覆盖首次启动页。

## WPS 输入及云文档

2026-12-22 同台 Swan 6.4.0（20261221031107），Debug 1.1.2，1.0.69，WPS 12.1.2.26885-1。用户已进入 WPS 并登录，反馈只能输入英文，其他应用正常。用户报告云文档下载后打开提示退出登录。只读检查已有进程加载模块和会话环境，主程序、云服务及演示均使用同一 X 显示、D-Bus 会话和预加载库，均加载 Qt Compose 插件。厂商 Qt 同时携带支持 Fcitx 5 协议的插件。内置 Fcitx5 运行在独立 dbus-run-session。观察到账号 SDK 的本地通信端点和 Qt 共享内存键文件，不能由存在性证明登录状态传递成功。

21:15 覆盖后再次显示首次启动页，Office.conf 自首次启动以来仍为 71 字节。以同一普通用户在配置目录使用独立样本，调用厂商 Qt 5.12.12 Kso 的 QSaveFile。匿名文件可创建，经 /proc/self/fd 发布时 EXDEV。Qt 打开、写入 4 字节成功，commit 返回假并保留空文件。SRT 根及持久主目录的名称事务挂载改为对需要发布的匿名临时文件报告 EOPNOTSUPP，禁止发布的 O_EXCL 行为保留。21:17 同一 Qt 操作提交成功，目标为 4 字节，样本已删除。随后配置开始更新，多次覆盖安装后仍能进入已显示登录头像的编辑器。

21:19 空白 RTF 编辑器内同时出现两个模态弹窗。Smithay 收到成对点击，X11 指针落在更新弹窗，主线程处于 poll。对更新弹窗操作无效，先关闭后层弹窗露出的右上角关闭按钮，再点更新弹窗的“下次再说”，两层均消失，编辑区可重新聚焦。复验重叠情况下同序可解除。未改变更新偏好，叠放时的可操作性仍待解决。

21:30 本机 SBK Debug、checkModuleBoundaries 和覆盖安装通过。Qt 使用套件自带 fcitx5 插件，应用总线的前端按发送端 DISPLAY 和卫星持有的显示文件关联空间焦点。空白 RTF 用 Debug 固定按键经 CompositorHost.onKey 输入拼音，观察到 7 个候选和有效光标，空格选词后组合清空，定向画面证实两个汉字已落入文档。测试时 Android 窗口未持有系统焦点，候选浮层未挂载，未验收候选点选、PICO 系统键盘或 Full。测试文档未保存。

21:33 至 21:36 在同一 WPS 首页分别从我的云文档和最近的演示分类打开一份云端 XLSX 和一份云端 PPTX，均进入对应编辑器，表格可见行号，演示可见幻灯片页数。没有复现已退出登录提示。窗口类型、工具栏和状态栏符合预期，演示文稿已渲染。复查弹窗时弹窗已消失，未改变更新偏好。已关闭两份云文档，没有编辑或保存，首页恢复全部类型，已清理临时文件与截图。不能据此确认与首次报错为同一文件，未验证上传、协作、保存或账号过期后的行为。

## WPS 滚轮与图片预览

2026-12-22，Swan 6.4.0（20261221031107），Debug 1.1.2，清单 1.0.69，WPS 12.1.2.26885-1，Qt 5.12.12 Kso，Xwayland 26.1.0，xwayland-satellite 0.8.3。用户反馈鼠标滚轮在 WPS 无效，演示中图片预览成为独立浮窗。原显示上以套件 Qt 建立独立滚动条，通过 RuntimeProbeService 发送指针定位和 WHEEL，数值 250 → 253 → 247，证实链路能向普通 Qt 控件投递。演示正文同一路径发送 8 和 32 单位均停在第 4 页，X11 测试按钮 5 和 4 则从第 4 页到第 5 页再返回。临时仅在 WPS 入口设置 QT_XCB_NO_XI2=1，以套件空白模板和应用图标制作 12 页临时演示，原 WHEEL 接口正负一格在正文完成第 1 页 → 第 2 页 → 第 1 页。对照 [Qt 5.12.12 XI2 处理](https://github.com/qt/qtbase/blob/v5.12.12/src/plugins/platforms/xcb/qxcbconnection_xi2.cpp)和[核心按钮处理](https://github.com/qt/qtbase/blob/v5.12.12/src/plugins/platforms/xcb/qxcbwindow.cpp)，XI2 平滑轴与核心按钮不是相同路径。尚未确认套件内部丢弃事件的具体函数。测试通过 Debug 正常指针下游路径，未物理拨动鼠标。

同日同版本单独临时启动 WPS，保留上述 QT_XCB_NO_XI2=1，仅打开 12 页空白测试演示。经 Debug touchpad-scroll 在演示正文模拟触控板双指纵向滚动，距离 +40、−40，页码 1 → 4 → 1。该测试覆盖 Android 手势事件到编辑器的传递，未验证实体触控板的细微滚动、惯性或缩放。已关闭测试窗口并删除临时文件，默认启动配置未变。

2026-12-22 同设备与版本继续定位。保持 XI2，临时在演示进程观察 XCB 指针事件与 Qt 轮事件，使用 XIQueryDevice 确认 6 为 xwayland-pointer、7 为 xwayland-relative-pointer。初次移动与滚动均来自 7，Qt 上报纵轴 −120，第 1 页到第 2 页。再次定位同坐标来自 6，紧接的滚动来自 7，XCB 收到纵轴和兼容按钮，Qt 没有交付滚轮事件，页码不变。只发下一格则恢复 −120 并到第 3 页。原独立滚动条的结果无法覆盖每格前重新定位的情况。

[上游 XWayland 输入分派](https://github.com/mirror/xserver/blob/master/hw/xwayland/xwayland-input.c#L616-L697)在缺少同帧相对运动时将绝对运动送往普通指针，滚轮优先使用相对指针。[Qt 5.12.12](https://github.com/qt/qtbase/blob/v5.12.12/src/plugins/platforms/xcb/qxcbconnection_xi2.cpp)在 XI2 从设备切换后重新查询并刷新滚动基准，若已包含本次输入，差值为零。基准变化按上游源码推断，真机直接观察到的是来源切换、轮事件消失及消除切换后的恢复。

Debug 通过本地 SBK 构建、模块检查和覆盖安装。Smithay 提供[相对指针协议](https://wayland.app/protocols/relative-pointer-unstable-v1)，同一表面内在绝对运动帧附带逻辑坐标差，切换表面不跨坐标系相减。滚轮单位、分帧及 WPS 启动配方保持不变。移除临时观测库后通过 RuntimeProbeService 调用清单原始启动参数加临时演示路径，按原顺序定位再发 WHEEL。第 1 → 2 页，重复同点定位时 XIQueryDevice 主指针类来源为 7，再滚到第 3 页，移到另一坐标反向一格回第 2 页，来源仍为 7。Debug touchpad-scroll +40、−40 得到第 2 → 5 → 2 页。测试窗口已关闭，探针、截图、日志与临时演示已清理。未物理操作鼠标与触控板，未覆盖其余应用及 Release。

同一演示第 1 页选中图片，点击图片右侧放大镜，出现 825×550 独立 wpp 窗口。XQueryTree、XGetTransientForHint 与 X11 属性查询显示，预览的 WM_TRANSIENT_FOR 和 WM_CLIENT_LEADER 指向同一未映射的 1×1 分组窗口，卫星记录父项不是活动顶层。相同 WM_CLIENT_LEADER 的可见编辑区域是 wpsoffice 主窗之下的 X11 子窗口。主窗和编辑区的进程与分组不同。对照[卫星的父窗转换](https://github.com/Supreeeme/xwayland-satellite/blob/v0.8.3/src/server/mod.rs)，仅当声明的父项是活动顶层时设置 xdg_toplevel 父关系。既有真机记录中声明实际可见父项的确认框已进入 Smithay 嵌入路径。关闭本次预览后主窗仍在。

可选方案为在 X11 窗口管理层解析隐藏分组父项，沿同组可见编辑区的 X11 父链寻找唯一活动顶层，仅在无歧义时交给既有对话框合成。未声明父关系、多个候选、放映、独立顶层及外部查看器保持原行为。错误归属会改变焦点、层叠、拖动、父窗关闭联动和大图可用尺寸。该方案未实施，未把全部 WPS 弹窗强制合并。Release 不在范围。

## WPS 右键菜单与迷你工具栏

2026-12-22，Swan 6.4.0（20261221031107），Debug 1.1.2，USB 清单 1.0.69，WPS 12.1.2.26885-1，Qt 5.12.12 Kso，Xwayland 26.1.0，xwayland-satellite 0.8.3。用户报告演示中右键出现独立窗。临时空白 PPT 正文通过 RuntimeProbeService 投递 BTN_RIGHT，窗口抓图显示主窗已经合成菜单，另有一个 640×360 的空间窗单独显示格式工具栏。XQueryTree、XGetWindowAttributes 和窗口属性表明菜单的 override_redirect 为真，伴随的 405×76 工具栏为假、类型 NORMAL 且没有 WM_TRANSIENT_FOR。临时观察映射前的 Qt 控件，分别为 KMenuPopupWidget 与 KxMiniToolBarPopupWidget。按[卫星窗口类型处理](https://github.com/Supreeeme/xwayland-satellite/blob/v0.8.3/src/xstate/mod.rs#L1155-L1222)，后者会成为普通顶层，合成器无法从该声明还原其用途。

配方选择独立的 wps-popup.so，按当前 Kso Qt ABI 在 xcb_map_window 前仅给迷你工具栏设置 override_redirect，维持原位置和应用自己的输入语义。未改共享依赖或 WPS 文件。版本升级时复核 Qt 命名空间、QWidget::find、元对象布局和控件类型。仅覆盖使用该配方启动的进程，未验从终端直启。

临时干预和最终 Debug 覆盖安装后均在原位置复验。最终从 APK 读取清单入口并附加临时演示路径，右击后主窗截图可见菜单及上方工具栏，窗口列表仅一项。第一次点击字号箭头收起右键菜单，第二次打开字号列表。Esc 后点正文，工具栏消失。此时曾短暂列出 640×1451 的 wpp 窗，复查已消失且 X11 只余主窗，未确定短暂窗口用途。测试窗口、临时文档、观察库、脚本、日志和截图已清理。图片预览、其他弹窗和 Release 未验。

## WPS 弹出控件和分组对话框

2026-12-22，同一 Swan 6.4.0（20261221031107），Debug 1.1.2、清单 1.0.69、WPS 12.1.2.26885-1。用户报告字体列表仍独立。使用临时 12 页演示和套件图标，按正文编辑、字体、字号、右击和预览分别对照。映射前观察 Qt 窗口标志、模态和活动编辑器，映射后通过 XQueryTree、XGetWindowAttributes 和窗口属性核对。字体下拉请求 362×1982，X11 根为 3840×2160，主窗为 2151×1210。未适配时下拉留下的 X11 几何为 640×1451，与上次短暂空间窗相符。它和迷你工具栏均为 Qt Window + Frameless、非模态、跳过任务栏，与可见活动编辑器同组。字号自身已是 Qt Popup。图片预览为 Dialog，WM_TRANSIENT_FOR 指向不可见的 WM_CLIENT_LEADER。

套件适配库去掉单一控件类名识别，使用 Qt 窗口类型与模态、[EWMH 窗口属性](https://specifications.freedesktop.org/wm-spec/latest/ar01s05.html)、同组可见活动编辑器及 X11 父链。无边框非模态临时窗口还须声明跳过任务栏才进入弹出路径，超大浮层在映射前按主窗空间约束实际尺寸。对已声明分组或编辑器父项的对话框，把父项解析至编辑器所属顶层。无归属证据、已有其他明确父项和普通窗口保留声明。共享 XWayland 包和合成器未改。

本地 SBK Debug 与模块边界检查通过，覆盖安装后从 APK 清单入口附加测试文件参数，使用 Debug 指针事件、X11 属性、空间窗口列表和主窗像素复验。主工具栏字体列表为 361×1037，第一次滚动无变化，查询显示指针已在列表外。点击搜索区并移入列表，XQueryPointer 确认命中列表，滚动后字体行变化并能看到末项。字号为 75×703。右键菜单与伴随工具栏同时在主窗内，首次点击字体箭头收起菜单，再点打开 361×626 列表。预览父项为可见主窗，825×550 预览居中合成，点击其关闭按钮后返回正文，滚轮从第 1 页到第 2 页。各项打开时只有一个空间窗口。测试窗口、探针、临时 PPT、抓图与日志已清理。仅覆盖演示及当前版本的套件入口，未验证多文档跨窗、其他组件、终端直接启动或 Release。

---

[后篇：LibreOffice 恢复与图像解码（1）](libreoffice.md)

## 新建文稿的重叠弹窗

2026-12-25，Swan 6.4.0（20261221031107），独立 Debug 1.3.0，临时 HTTPS 目录，WPS 12.1.2.26885-2。用户新建文稿后无法点击。编辑器进程仍在，已加载包内 wps-popup.so。主窗口收到指针按下和释放，原生记录相隔 227 毫秒配置 592×233、500×329 两层弹窗。窗口捕获确认更新提示盖住前一个对话框。先关闭后层露出的关闭按钮，再选择更新提示的“下次再说”，两个弹窗依次销毁，用户确认恢复使用。未改偏好或文稿。未采集当时的 Qt 内部阻塞状态，不能仅凭弹窗顺序判定两者是否属于同一 Qt 进程。

同日，另一个全新 Debug 1.3.0 独立实例使用临时 HTTPS 目录和测试清单 1.0.71。WPS 12.1.2.26885-3 安装事务完成，主入口及四个组件均为修订 3。主窗口已显示首次使用许可协议。此时尚未验证新建文稿和提示交互。

2026-12-26，用户报告自用版弹窗遮挡后无法点击。当时公开目录仍分发修订 1，未读取设备上的安装版本。复用测试清单 1.0.71 的[修订 3 合集](../../../AppCenterServer/bootstrap/gitcode-apps-2026-12-26.json)，GitCode 匿名范围请求通过，工作台 1.3.0 目录保留旧版启动参数并更新 WPS。带旧 ETag 回读返回 200，入口与归档均为 12.1.2.26885-3，带新 ETag 返回 304。未在自用版重装或验证交互。
