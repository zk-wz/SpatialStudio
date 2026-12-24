# 业务附件、输入与截图

[工程约定](../README.md) · [模块职责](../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/AGENTS.md)

## 模态命中与键盘焦点

Full 模态附件按[设计§8](../../design/desktop/shell/attachments.md#components)保留已就绪本体 FOCUS_ONLY 命中，被更深模态阻挡的父附件同样只选中所属 family；ModelUiInput/Guest 沿原单一捕获消费完整 Down/Move/Up，正文手势只选中，不投递正文、滚动或编辑。模态期间恢复主窗标题、细柄和四角的已有拖缩路径，使用原就绪、遮挡和捕获约束。

取消/返回及 Shared 保持原行为，实施与未验范围见[Plan](../../plans/desktop/FULL-MODAL-OWNER-FOCUS-PLAN.md)。

Full 所有 AttachmentPanel 声明经 ModelAttachmentContents.attach，receivesKeyboardInput 默认 false，应用正文/真实编辑面板显式启用；键盘能力独立于栅格。V2 ViewLink 与 Stage 共用根，只隔离该附件 ComposeView 的焦点与子孙焦点，严禁向共享 DecorView 回写 NOT_FOCUSABLE；Legacy 独立根才写窗口标志。

不恢复 ModelRasterScope 逐附件改根标志或全局布局抢焦点，Shared 独立键盘仍沿自身真实窗口策略。见[键盘设计§3.1](../../design/input/SPATIAL-KEYBOARD.md#31-物理键盘接管)。

Host 编辑会话已提升至窗口模块公共 HostTextInput/HostEditorContext，Full 通过 ModelEditorContent 传入真实来源附件坐标与请求帧回调；Shared 使用同一端点，不再维护 Stage 专属输入实现。Stage 保持自己的实际焦点与平台会话拦截所有权，Shared 不得接管其拦截；原 GPU/附件命中、单会话及键盘模式语义保持，公共提取不构成 Full 设备验收通过。

Full 自有键盘按用户最新要求作为置顶 family：主体/横柄共享 pin，ModelWindowStack 与 ModelOcclusionRegistry 同时登记，退出双向羽化及整窗半透明，命中复用公共置顶层序/距离例外，不另做永久最前排序。键盘拖动/滚轮/惯性最大中心距离为 ModelWindowPlacement.DISTANCE_M 减 0.5 米（当前 1.25 米），0.3 米近端、0.9 米首次打开及原距离补偿/等距召回保持；普通窗边界不改。

## 翻译与分离

Full 翻译从业务窗侧边工具栏及原 TranslationWindow 快捷键委托打开，复用同一会话和按压所有权；原生编辑器获得焦点后仍须向原 Guest 交付已按键的 Up。附属面板声明实际高度和宽度、按真实测量一次性分离，独立窗不保留源窗关系；源窗移动、隐藏和关闭均不影响独立窗。Stage 退役只 forgetEndpoint，不 release 仍存活窗口的 ViewModelStore，窗口真正关闭才释放会话；独立正文不显示额外顶部框或策略控件。完整截图/OCR 路径不因翻译入口可用而自动算通过。

Full 附属翻译按[修订Plan](../../plans/navigation/FULL-TRANSLATION-PANEL-PLAN.md)统一 320×600dp 初始尺寸、左边 20°折角、展开不随焦点/选中隐藏，沿 ShellWindowFrame 仅右上/右下两个外角缩放，左边固定、上下对称且 CenterLeft 中线不漂移，Full 面板内无缩放角；分离保留源 root scale 与正文 pixelsPerMeter 两者，标准 chrome 不可遗漏源尺度，Shared 原 Augment 行为保持。

## 截图编辑与贴图

Full 截图框选/编辑主面以 replacesBodyInput 接续原正文命中，主面不另注册竞争碰撞，操作栏继续自己的局部命中；按 owner 选择仍存活且已提交的编辑栅格，深层模态仅选中，取消/退役恢复原内容。运行待手测，见[截图设计](../../design/desktop/shell/presentation.md#full-screenshot)。

Full 截图与贴图复用[设计](../../design/desktop/shell/presentation.md#full-screenshot)及[Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md)：FullWindowScreenshot 仅拥有本次呈现，WindowScreenshot 共享选区/编辑/导出，截图期间持有原驻留保护；Linux 按 committedViewport 从原 Surface 直接 PixelCopy，Host 从原 GPU 输出复制进截图自有位图。

物理键与 Full 键盘共用原快捷键所有权；截图附件局部坐标、modal/Back 去重、保存按 WindowId 分隔，退役释放不销毁仍存活翻译业务。HOST_IMAGE 沿原 Host 路由与缓存所有权，25%～100% 缩放、Ctrl+C/S 及 Esc 保持；常规帧不读回，运行待用户手测。

截图编辑 PIN 导出通过稳定 source WindowId 请求原呈现端点的一次 screenshotPlacement，按源实际 geometry/内容栅格比、目标归一化宽及 32dp 求局部右侧不重叠位置，沿原 ShellPose 组合中心与 scale，旋转复用普通新窗 scene.spatialFacing，首帧前写原 PresentationMemory；非编辑剪贴板 F3 无源、Shared 系统放置保持，不创建跟随绑定或新位姿 owner。

默认置顶保持，真实首帧位置及旋转/缩放源窗待用户手测，见[Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md#截图导出贴图初始放到源窗右侧)。

Full 工作区非编辑键盘接收端不依赖 focused 业务窗口；原 Window.Callback/附件/内置键盘统一 dispatchKeyboardEvent，F3/关闭全部先由原 ScreenshotShortcutKeys 接收。当前截图稿或最近实际编辑/点击稿优先，失效稿不导出才回落显式剪贴板；只记录稳定 WindowId，不复制截图状态。指针 Up/Cancel 及前台/窗口焦点恢复同步一次，真实 Host 编辑、实际原生文字焦点和录入保留；不加轮询、第二窗口或系统全局 hook。

按下/抬起去重、配置和源要求保持，原故障待用户复验，见[Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md#full无选中窗口的全局贴图快捷键)。

编辑器、导出及共享边界见[窗口截图与翻译](../window/CAPTURE-TRANSLATION.md)。
