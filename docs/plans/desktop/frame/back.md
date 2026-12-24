# 窗口返回与边缘命中

[Full Space窗口外框与标题操作](README.md)

## 窗口返回分派

2026-11-24 用户报告 Full Space 自由窗按返回直接消失。按[窗口返回分派设计](../../../design/desktop/shell/focus.md#窗口返回分派)处理两条已定位路径。Chromium 现有返回声明漏配真机记录中的 `chromium-browser`，Linux 窗口策略也只在准备开窗时计算。内置文件管理器 Full Space 返回直接进入关闭。先补全编译入 APK 的实际窗口标识，再让合成器在映射和元数据变化时同步窗口记录，Shared 与 Full 使用同一策略。将已有文件管理器返回行为归到业务模型，两个空间的窗口入口复用该行为。

依据为 [Chromium 实际窗口标识](../../../evidence/home/windows-3.md#linux窗口旋转占位与首帧切换)及 [Wayland xdg-shell 的 set_app_id 协议](https://wayland.app/protocols/xdg-shell#xdg_toplevel:request:set_app_id)。PICO SDK 沿用锁定的 6.1.9 和已有 Stage/WindowContainer 返回入口。

静态检查晚到的窗口标识和策略、编译入 APK 的应用声明，以及文件管理器在两个空间的模型调用。Debug 打包并仅安装。头显验收使用访问过两个页面的 Chromium 自由窗和进入子目录的内置文件管理器，分别确认标题栏或手柄返回只回到上一页或上一级。无历史的已声明浏览器返回保持窗口打开，缺省策略的普通窗口按窗口级返回处理。

Debug、回归规格源码编译、模块边界、差异和 244 项 TODO 检查通过。已核对实际交付 APK 的 Chromium 两个标识及 Thunar 返回策略，保留数据仅安装。网页与目录返回待头显手测。[交付记录](../../../evidence/desktop/return.md#full-space自由窗返回分派)

### Firefox 网页返回

2026-11-24 用户报告 Firefox 在 Full Space 按返回仍关闭窗口。按[窗口返回分派设计](../../../design/desktop/shell/focus.md#窗口返回分派)，将 Firefox 配方接入已有的 Browser Back 策略。项目现有 Firefox 157.0.1 包的 `RemotingName` 为 `firefox`，上游把该名称交给 GTK，GTK Wayland 用程序名作为默认 app ID。对应版本的 GTK 按键处理将浏览器返回键转为网页历史返回。[Firefox 应用标识](https://github.com/mozilla-firefox/firefox/blob/FIREFOX_157_0_1_RELEASE/toolkit/xre/nsAppRunner.cpp#L5254) · [GTK Wayland 应用标识](https://github.com/GNOME/gtk/blob/gtk-3-24/gdk/wayland/gdkwindow-wayland.c#L2293) · [Firefox GTK 按键](https://github.com/mozilla-firefox/firefox/blob/FIREFOX_157_0_1_RELEASE/widget/gtk/nsGtkKeyUtils.cpp#L1681)

实施只修改编译入 APK 的输入能力。核对 APK 内的 Firefox 声明及既有 Linux 返回配置，Debug 仅安装。头显复验在同一个 Firefox 标签页连续打开两个页面，分别用底栏或手柄执行返回，确认只退一页。历史走到开头后继续按返回，确认窗口保持打开。

Debug 打包、模块边界、差异及 244 项 TODO 检查通过。实际交付 APK 的 Firefox、Chromium 和 Thunar 返回配置已核对，保留数据仅安装完成。[交付记录](../../../evidence/desktop/return.md#full-space-firefox-网页返回)

### Linux 返回输入统一投递

2026-11-24 用户明确要求 Linux 返回直接投递标准事件，由应用定义行为。按[窗口返回分派设计](../../../design/desktop/shell/focus.md#窗口返回分派)完成 Shared 与 Full 的纵向迁移。实体鼠标使用共用指针按钮映射，保留实际按下、抬起与 Wayland 单 seat 归属。Android 同一鼠标按键还会先合成 KEYCODE_BACK，按来源和合成扫描码消费这一份，并沿现有进程级关联消费迟到的平台回调。手柄、Android 平台返回和 Full 底栏复用同一标准 Browser Back 投递。移除窗口记录、应用目录、配方及生成产物中的逐应用返回策略，旧桌面入口即使仍带原字段也可照常打开。[Wayland 指针按钮](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_pointer) · [Android 鼠标输入](https://android.googlesource.com/platform/frameworks/native/+/e28d8aba519a41f9d1d2b04ff0fa8471a0cbee03/services/inputflinger/reader/mapper/CursorInputMapper.cpp#368)

静态覆盖标准鼠标映射、合成键识别和进程级去重，编译受影响规格和 Debug 后仅安装。头显复验以有多步历史的浏览器和普通应用为样本，分别在 Shared 和 Full 点一次鼠标后退，确认浏览器只走一步、未处理事件的窗口保持打开。另核对 Full 底栏及手柄各投递一次、显式关闭可用。

Debug 打包、窗口和应用目录回归规格源码、模块边界、差异与 244 项 TODO 检查通过。交付 APK 的应用条目和统一输入配置已核对，Debug 保留数据仅安装。[交付记录](../../../evidence/desktop/return.md#linux-返回输入统一投递)

## 正文边缘和标题栏之间的鼠标过渡

2026-11-20 用户复验发现常驻工作台正文与细柄之间会漏接鼠标。源码显示通道上缘只接触正文鼠标余量的下缘。按[外壳组件设计](../../../design/desktop/shell/attachments.md#components)将公共通道上缘延入正文下沿4毫米，以实质重叠连续承接光标，保留真实控件优先级。编译重叠几何规格、Debug打包并仅安装后，从工作台正文中央缓慢往返底栏并观察光标，复验横向远离通道后能切到后窗。

2026-11-18用户反馈鼠标稍出窗口平面即落到后方，正文走向标题栏时尤其明显。按[架构§8](../../../design/desktop/shell/attachments.md#components)，保留原正文、标题命中与焦点路径。新增窗局部4毫米指针余量和按栏宽定义的底部通道，接入原薄平面碰撞与遮挡差集。两处只承接鼠标，允许原本更近的实际可用表面命中，并保持同窗标题接近。验收核对轻微出边、正文往返展开栏和收起细柄、进一步离窗后切换到后窗，以及真实按钮与四角。Debug构建后仅安装，头显交互由用户复验。

交付：Debug、规格源码编译及模块边界共317任务通过，244项TODO与差异静态检查通过。已保留数据仅安装，头显鼠标过渡待复验。见[交付记录](../../../evidence/pointer/mouse-2.md#full鼠标边缘与标题栏间隙静态交付)。

用户明确要求删除所有Full窗口外围网格圈与最外层高亮边缘，四角和底部标题栏保持。有效产品依据为[产品§9](../../../design/desktop/experience/continuity.md#chrome)，资源职责依据为[架构§8](../../../design/desktop/shell/attachments.md#components)。2026-11-17用户进一步明确删除原装饰区域的全部透明交互，只保留标题栏/收起细柄移动和四角图标缩放；四边命中、近手发现及控制项一并退役，未增加或放宽就绪、模态、捕获、尺寸、版本及首帧校验，不改Shared窗口。

实施顺序：删除四边命中实体、候选、近手距离及组件kind，再清理已退役的边缘轮廓、点阵/线芯/halo画笔、视觉稳定跟随及参数，清理纹理预备、Debug展示和只覆盖已删除特效的规格；固定尺寸窗口不再预留边带侧向包络，最后复核四角及底栏几何/反馈，完成Debug打包、受影响规格源码编译、模块边界及TODO静态检查，仅安装不启动。无界拖角吸附网格、落点框、注视光标与业务自身边界保留。

本轮沿用锁定Spatial BOM6.1.9，没有新增SDK接口或依赖。官方中文llms与材质页面本轮读取不可达，按有界回退复用项目既有GPU控制叶实现及既有真机记录，不据此推断运行效果或性能收益。

当前实现：四边MOVE控制、edges几何、FREE_FRAME曝光与相关状态已删除；Debug查询仅枚举正文、底栏和四角，规格同步覆盖空白边缘无控制/近手发现以及标题和四角几何保持。Debug及规格源码编译、模块边界已通过，244项TODO、差异和APK静态枚举检查通过，已固定本轮Debug APK并保留数据--no-launch仅安装成功。未运行单测、未启动应用或执行设备测试。用户手测：原网格圈空白处不能拖动/缩放或截走输入；标题栏/细柄仍移动，四角仍缩放；无界拖角辅助网格保持。Release不在本轮范围。


## 管理窗与自由窗统一角标接近发现

2026-11-27 用户复验反馈：穹幕及多轨成员的四角仍难发现，鼠标或眼睛接近角标附近不会显现，须精确命中。依据[外壳设计](../../../design/desktop/shell/attachments.md#components)与[空间桌面§9](../../../design/desktop/experience/continuity.md#chrome)，删除管理成员特有的鼠标来源限定和角色显隐缓存；三个模式共用实际角标热区外9.5厘米的圆形距离发现范围，保留24厘米鼠标归属邻域、标题优先级、原8厘米角标热区、固定轴及捕获/尺寸提交。原鼠标/注视共用仲裁得到近邻角标后，即使当前射线落在正文或空白也将投影位置交给该外框反馈，真实命中优先，注视不派发按下，近手仍消费原新鲜距离。标题发现边距不变，不新增校验、热区或平台接口。

规格替换旧的管理成员屏蔽注视断言，覆盖四角在热区外7厘米的接近、范围外不发现及鼠标/手眼共用入场与退出。Debug及规格源码编译、模块边界检查后仅安装，交用户在三布局以鼠标、手眼分别从正文及角标外侧缓慢接近、离开、抓取并缩放；实际发现与显示效果待复验。

交付：本轮首次构建遇到并行修改中尚未收敛的ShellOperation符号引用；其恢复后重试成功，差异、244项TODO、模块边界、窗口规格源码编译及318项Debug组装任务通过，已保留数据仅安装。未运行单测、未启动应用或执行头显测试，接近角标的实际显现待用户手测。

## 前窗遮挡缩放角

2026-12-12 用户反馈被前窗完全挡住的缩放角会抢鼠标输入，复验时还遇到聚焦窗的可见角标点到前窗、仅角标与邻窗正文相交时无法拖动。按[外壳组件设计](../../../design/desktop/shell/attachments.md#components)及[层序与遮挡](../../../design/desktop/shell/focus.md#11-层序与遮挡)，优先选择选中窗口的角标，按显示层序裁切真实热区，普通窗正文重叠时沿用焦点优先级。绘制消费裁切结果，完全被挡时隐藏，部分被挡时保留窗口层序。复验前窗角标、后窗被挡角标、正文重叠后切换焦点、部分遮挡和拖动跨窗。

层序修订版差异检查、模块边界、窗口规格源码编译和 Debug 组装通过，保留数据仅安装成功。单测未运行，实际显示和拖拽待用户手测。

---

[上一节：标题、角标与滚轮调距](hit.md)
